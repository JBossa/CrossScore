// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/AppRoot.kt
// y apps/android/desktopApp/src/jvmMain/kotlin/dev/logros/desktop/Main.kt.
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

namespace Logros.App.Composition;

internal sealed class AppServices : IDisposable
{
    private readonly CoreHost _host;
    private readonly DpapiSecretStore _secretos;
    private readonly IUiDispatcher _ui;
    private readonly TimeProvider _reloj = TimeProvider.System;
    private readonly GameDetailMemory _memoriaDeJuegos = new();

    private AppServices(CoreHost host, DpapiSecretStore secretos, IUiDispatcher ui)
    {
        _host = host;
        _secretos = secretos;
        _ui = ui;
        Sync = new SyncController(host, host, ui);
        Scheduler = new SyncScheduler(host, host, _reloj);
        Appearance = new AppearanceSettings(host, ui);
        Shell = new ShellViewModel(host, host, Sync, ui, _reloj);
    }

    public static async Task<AppServices> OpenAsync(DispatcherQueue dispatcher)
    {
        var secretos = new DpapiSecretStore();
        var host = await Task.Run(() => CoreHost.Open(CorePaths.DatabasePath(), secretos));
        try
        {
            return new AppServices(host, secretos, new WinUiDispatcher(dispatcher));
        }
        catch
        {
            host.Shutdown();
            throw;
        }
    }

    public SyncController Sync { get; }
    public SyncScheduler Scheduler { get; }
    public AppearanceSettings Appearance { get; }
    public ShellViewModel Shell { get; }

    public SettingsViewModel CreateSettings() => new(_host, _host, _host, _secretos, Sync, Appearance, _ui);
    public HomeViewModel CreateHome() => new(_host, _ui, _reloj);
    public GameListViewModel CreateGameList() => new(_host, _ui, _reloj);
    public GameDetailViewModel CreateGameDetail(GameKey clave) => new(_host, _ui, _reloj, clave, memory: _memoriaDeJuegos);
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
        catch (Exception) { System.Diagnostics.Debug.WriteLine("logros: falló la sincronización tras vincular."); }
    }

    public void Dispose()
    {
        try
        {
            Shell.Dispose();
            Appearance.Dispose();
            Sync.Dispose();
        }
        finally
        {
            _host.Shutdown();
        }
    }
}
