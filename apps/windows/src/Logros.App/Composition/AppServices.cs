// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/AppRoot.kt
// y apps/android/desktopApp/src/jvmMain/kotlin/dev/logros/desktop/Main.kt.
using System.Diagnostics;
using Logros.App.Updates;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Games;
using Logros.Presentation.Home;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Link;
using Logros.Presentation.Profile;
using Logros.Presentation.Settings;
using Logros.Presentation.Shell;
using Logros.Presentation.Stats;
using Logros.Presentation.Sync;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;

namespace Logros.App.Composition;

internal sealed class AppServices : IDisposable
{
    private readonly CoreHost _host;
    private readonly DpapiSecretStore _secretos;
    private readonly IUiDispatcher _ui;
    private readonly TimeProvider _reloj = TimeProvider.System;
    private readonly GameDetailMemory _memoriaDeJuegos = new();
    private readonly ILogsFolder _carpetaRegistros = new CarpetaRegistros();
    private readonly Lock _cerrojoCierre = new();
    private readonly SemaphoreSlim _escrituraIgdb = new(1);
    private bool _actualizacionesIniciadas;
    private Task? _tareaCierre;

    private AppServices(CoreHost host, DpapiSecretStore secretos, IUiDispatcher ui, bool previousSessionCrashed,
        IUpdateService? updateService)
    {
        _host = host;
        _secretos = secretos;
        _ui = ui;
        Igdb = new IgdbCatalog(secretos);
        Descriptions = new GameDescriptionTranslator(host);
        Sync = new SyncController(host, host, ui);
        Scheduler = new SyncScheduler(host, host, _reloj);
        Appearance = new AppearanceSettings(host, ui);
        Shell = new ShellViewModel(host, host, Sync, ui, _reloj, previousSessionCrashed,
            updateService, ShutdownCleanAsync, () => Application.Current.Exit());
    }

    public static async Task<AppServices> OpenAsync(DispatcherQueue dispatcher, bool previousSessionCrashed)
    {
        // El fin de sesión puede esperar la apertura desde el hilo de la ventana.
        var secretos = new DpapiSecretStore();
        var host = await Task.Run(() => CoreHost.Open(CorePaths.DatabasePath(), secretos)).ConfigureAwait(false);
        try
        {
            var nivel = await host.ReadAsync(core => core.Setting(SettingsViewModel.LogLevelSettingKey)).ConfigureAwait(false);
            Log.SetVerbose(SettingsViewModel.IsVerboseLevel(nivel));
        }
        catch
        {
            host.Shutdown();
            throw;
        }

        // Un fallo al inicializar Velopack nunca debe presentarse como error de apertura de BD.
        var actualizaciones = VelopackUpdateService.CreateOrFallback();
        return new AppServices(host, secretos, new WinUiDispatcher(dispatcher), previousSessionCrashed, actualizaciones);
    }

    public SyncController Sync { get; }
    public SyncScheduler Scheduler { get; }
    public AppearanceSettings Appearance { get; }
    public ShellViewModel Shell { get; }
    public IgdbCatalog Igdb { get; }
    public GameDescriptionTranslator Descriptions { get; }

    public SettingsViewModel CreateSettings() => new(_host, _host, _host, _secretos, Sync, Appearance, _ui, _carpetaRegistros);
    public HomeViewModel CreateHome() => new(_host, _ui, _reloj);
    public GameListViewModel CreateGameList() => new(_host, _ui, _reloj);
    public GameDetailViewModel CreateGameDetail(GameKey clave) => new(_host, _ui, _reloj, clave, memory: _memoriaDeJuegos);
    public async Task SaveIgdbMetadataAsync(GameKey key, GameMetadata metadata, bool overwrite = true,
        CancellationToken cancellationToken = default)
    {
        await _escrituraIgdb.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            await _host.WriteAsync(core =>
            {
                cancellationToken.ThrowIfCancellationRequested();
                if (!overwrite && core.GameCatalogMetadata(key, true) is not null)
                    return;

                core.SaveIgdbMetadata(key, metadata);
                core.PutSetting(GameDetailViewModel.IgdbPreferenceSetting(key), overwrite ? "manual" : null);
            }).ConfigureAwait(false);
        }
        finally
        {
            _escrituraIgdb.Release();
        }
    }
    public Task SaveGameBannerAsync(GameKey key, string? url) =>
        _host.WriteAsync(core => core.PutSetting(GameDetailViewModel.BannerSetting(key), url));
    public ProfileViewModel CreateProfile(Platform plataforma) => new(_host, _ui, _reloj, plataforma);
    public StatsViewModel CreateStats() => new(_host, _ui, _reloj);
    public RaLinkViewModel CreateRaLink(Func<Task> alVincular) => new(_host, alVincular);
    public SteamLinkViewModel CreateSteamLink(Func<Task> alVincular) => new(_host, alVincular);
    public PsnLinkViewModel CreatePsnLink(Func<Task> alVincular) => new(_host, alVincular);
    public XboxLinkViewModel CreateXboxLink(Func<Task> alVincular) => new(_host, alVincular);

    // Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/link/OnLinked.kt.
    public async Task SyncAfterLinkAsync()
    {
        try { await _host.SyncAllAsync().ConfigureAwait(false); }
        catch (Exception error) when (error is OperationCanceledException or CoreException.Closed) { }
        catch (Exception error) { Log.Error("sync", "Falló la sincronización tras vincular.", error); }
    }

    public void StartUpdateChecks()
    {
        lock (_cerrojoCierre)
        {
            if (_tareaCierre is not null || _actualizacionesIniciadas)
                return;
            _actualizacionesIniciadas = true;
        }

        _ = EjecutarComprobacionesAsync();
    }

    public Task ShutdownCleanAsync()
    {
        lock (_cerrojoCierre)
        {
            return _tareaCierre ??= Task.Run(EjecutarCierreLimpio);
        }
    }

    public void ShutdownClean() => ShutdownCleanAsync().GetAwaiter().GetResult();

    public void Dispose() => ShutdownClean();

    private void EjecutarCierreLimpio()
    {
        try
        {
            Scheduler.Stop();
            Shell.Dispose();
            Appearance.Dispose();
            Sync.Dispose();
        }
        finally
        {
            try
            {
                _host.Shutdown();
            }
            finally
            {
                SystemSessionEnd.FinishSession();
            }
        }
    }

    private async Task EjecutarComprobacionesAsync()
    {
        try
        {
            // Shell cancela sus comprobaciones al cerrar.
            await Shell.StartUpdateChecksAsync(
                ShellViewModel.DefaultUpdateFirstDelay,
                ShellViewModel.DefaultUpdateInterval,
                CancellationToken.None).ConfigureAwait(false);
        }
        catch (Exception error)
        {
            Log.Info("update", $"comprobación fallida {error.GetType().Name}");
        }
    }

    private sealed class CarpetaRegistros : ILogsFolder
    {
        public void Open()
        {
            var dir = Log.Dir;
            if (string.IsNullOrWhiteSpace(dir))
                dir = CorePaths.LogsDir();

            try
            {
                Directory.CreateDirectory(dir);
                var inicio = new ProcessStartInfo("explorer.exe");
                inicio.ArgumentList.Add(dir);
                using var _ = Process.Start(inicio);
            }
            catch (Exception error)
            {
                Log.Error("settings", "No se pudo abrir la carpeta de registros.", error);
            }
        }
    }
}
