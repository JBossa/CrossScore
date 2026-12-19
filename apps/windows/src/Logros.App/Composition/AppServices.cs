// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/AppRoot.kt
// y apps/android/desktopApp/src/jvmMain/kotlin/dev/logros/desktop/Main.kt.
using System.Diagnostics;
using Logros.App.Controls;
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
using Logros.Presentation.TierLists;
using Logros.Presentation.Widgets;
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
    private bool _actualizacionesIniciadas;
    private Task? _tareaCierre;

    private AppServices(CoreHost host, DpapiSecretStore secretos, IUiDispatcher ui, bool previousSessionCrashed,
        IUpdateService? updateService)
    {
        _host = host;
        _secretos = secretos;
        _ui = ui;
        Igdb = new IgdbCatalog(secretos);
        Backlog = new BacklogStore(host);
        Widgets = new WidgetLayoutStore(host);
        Catalog = new GameCatalogLoader(host, Igdb, ScreenshotCache.PrefetchAsync);
        Guides = new GameGuidesCatalog(host, Igdb);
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
    public BacklogStore Backlog { get; }
    public WidgetLayoutStore Widgets { get; }
    public SteamAchievementCatalog SteamCatalog { get; } = new();
    public GameCatalogLoader Catalog { get; }
    public GameGuidesCatalog Guides { get; }

    public SettingsViewModel CreateSettings() => new(_host, _host, _host, _secretos, Sync, Appearance, _ui, _carpetaRegistros);
    public HomeViewModel CreateHome() => new(_host, _ui, _reloj);
    public TierListsViewModel CreateTierLists() => new(_host, _ui);
    public Task<string?> ReadTierListNameAsync(long id) => _host.ReadAsync(core => core.TierList(id)?.Name);
    public GameListViewModel CreateGameList(bool hallOfFame = false) => new(_host, _ui, _reloj, hallOfFame);
    public GameDetailViewModel CreateGameDetail(GameKey clave) => new(_host, _ui, _reloj, clave, memory: _memoriaDeJuegos);
    public Task<(GameDetailData? Datos, GameArt? Arte)> ReadGameDetailAsync(GameKey clave) =>
        _host.ReadAsync(core => (core.GameDetail(clave), core.FoundArt().FirstOrDefault(entrada => entrada.Key == clave)?.Art));
    public Task SaveGameBannerAsync(GameKey key, string? url) =>
        _host.WriteAsync(core => core.PutSetting(GameDetailViewModel.BannerSetting(key), url));
    public ProfileViewModel CreateProfile(Platform plataforma) => new(_host, _ui, _reloj, plataforma);
    public StatsViewModel CreateStats() => new(_host, _ui, _reloj);
    public LiveReload<ShowcaseWidget> ObserveStats(Action<ShowcaseWidget> update) => new(_host, _ui,
        new[] { DataTopic.Accounts, DataTopic.Games, DataTopic.Achievements }, core => ShowcaseWidget.Read(core, _reloj), update);
    public LiveReload<ShowcaseWidget> ObserveShowcase(Action<ShowcaseWidget> update) => new(_host, _ui,
        new[] { DataTopic.Accounts, DataTopic.Games, DataTopic.Achievements, DataTopic.GameArt }, ShowcaseWidget.ReadShowcase, update);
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
            Catalog.Dispose();
            Guides.Dispose();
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
