// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/AppRoot.kt,
// apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/shell/AppShell.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/shell/SyncStatus.kt.
using System.ComponentModel;
using CommunityToolkit.Mvvm.ComponentModel;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Sync;

namespace Logros.Presentation.Shell;

public sealed class ShellViewModel : ObservableObject, IDisposable
{
    private readonly ISyncService _sync;
    private readonly SyncController _controller;
    private readonly IUiDispatcher _ui;
    private readonly TimeProvider _reloj;
    private readonly IDisposable[] _recargas;
    private readonly ITimer _minuto;
    private readonly ITimer _caducidad;
    private readonly Lock _estadoSync = new();
    private IReadOnlyList<SidebarProfile> _perfiles = [];
    private IReadOnlyList<Platform> _vinculadas = [];
    private DatabaseStats? _estadísticas;
    private SidebarSync _barra = new(ShellLogic.NeverSyncedText, SyncDot.Never);
    private bool _errores;
    private bool _sincronizando;
    private long? _últimaSync;
    private SyncNotice? _aviso;
    private string? _avisoMostrado;
    private long _avisoCambióEn;
    // Por identidad, como `expired` de rememberShownNotice (shell/SyncStatus.kt): un aviso caducado no vuelve a
    // mostrarse aunque empiece otra sincronización; solo un aviso nuevo lo sustituye.
    private SyncNotice? _caducado;
    private bool _avisoDeFallo;
    private int _cerrado;

    public const string CrashNoticeMessage =
        "La app se cerró inesperadamente la última vez. Los registros están en Ajustes → Registros.";

    public ShellViewModel(CoreHost host, ISyncService sync, SyncController controller, IUiDispatcher ui, TimeProvider time,
        bool previousSessionCrashed = false)
    {
        _sync = sync;
        _controller = controller;
        _ui = ui;
        _reloj = time;
        _avisoDeFallo = previousSessionCrashed;
        _caducidad = time.CreateTimer(_ => ActualizarPorTiempo(), null,
            Timeout.InfiniteTimeSpan, Timeout.InfiniteTimeSpan);
        var minuto = TimeSpan.FromMinutes(1);
        _minuto = time.CreateTimer(_ => ActualizarPorTiempo(), null, minuto, minuto);

        lock (_estadoSync)
        {
            sync.StateChanged += EstadoCambiado;
            controller.PropertyChanged += ControllerCambió;
            _sincronizando = sync.State.IsSyncing;
            _aviso = controller.Status;
            _avisoCambióEn = Ahora();
            ProgramarCaducidad();
            ActualizarSync();
        }

        _recargas =
        [
            new LiveReload<Account[]>(host, ui, [DataTopic.Accounts],
                core => core.Accounts(), AplicarCuentas),
            new LiveReload<(long? Última, bool Errores)>(host, ui, [DataTopic.SyncState, DataTopic.SyncErrors],
                core => (core.SyncStates().Select(fecha => (long?)fecha.AtMs).Max(), core.SyncErrors().Length > 0),
                AplicarResumen),
            new LiveReload<DatabaseStats>(host, ui,
                [DataTopic.Accounts, DataTopic.Games, DataTopic.Achievements, DataTopic.GameArt],
                core => core.DatabaseStats(), datos => SetProperty(ref _estadísticas, datos, nameof(Stats))),
        ];
    }

    public IReadOnlyList<SidebarProfile> Profiles => _perfiles;
    public IReadOnlyList<Platform> Linked => _vinculadas;
    public SidebarSync Sync => _barra;
    public string? ShownNotice => _avisoMostrado;
    public bool HasSyncErrors => _errores;
    public bool IsSyncing => _sincronizando;
    public DatabaseStats? Stats => _estadísticas;
    public bool ShowCrashNotice => _avisoDeFallo;
    public string CrashNoticeText => CrashNoticeMessage;

    public void DismissCrashNotice() => SetProperty(ref _avisoDeFallo, false, nameof(ShowCrashNotice));

    public void Dispose()
    {
        if (Interlocked.Exchange(ref _cerrado, 1) != 0)
            return;

        _sync.StateChanged -= EstadoCambiado;
        _controller.PropertyChanged -= ControllerCambió;
        foreach (var recarga in _recargas)
            recarga.Dispose();
        lock (_estadoSync)
        {
            _minuto.Dispose();
            _caducidad.Dispose();
        }
    }

    private void AplicarCuentas(Account[] cuentas)
    {
        var perfiles = ShellLogic.SidebarProfiles(cuentas);
        _perfiles = perfiles;
        _vinculadas = perfiles.Select(perfil => perfil.Platform).ToArray();
        OnPropertyChanged(nameof(Profiles));
        OnPropertyChanged(nameof(Linked));
    }

    private void AplicarResumen((long? Última, bool Errores) estado) => CambiarSync(() =>
    {
        _últimaSync = estado.Última;
        SetProperty(ref _errores, estado.Errores, nameof(HasSyncErrors));
    });

    private void EstadoCambiado(SyncState estado) => _ui.Post(() => CambiarSync(() =>
    {
        if (_sincronizando == estado.IsSyncing)
            return;

        if (!estado.IsSyncing)
            _avisoCambióEn = Ahora();
        SetProperty(ref _sincronizando, estado.IsSyncing, nameof(IsSyncing));
        ProgramarCaducidad();
    }));

    private void ControllerCambió(object? sender, PropertyChangedEventArgs cambio)
    {
        if (cambio.PropertyName != nameof(SyncController.Status))
            return;

        var aviso = _controller.Status;
        _ui.Post(() => CambiarSync(() =>
        {
            if (ReferenceEquals(_aviso, aviso))
                return;

            _aviso = aviso;
            _avisoCambióEn = Ahora();
            ProgramarCaducidad();
        }));
    }

    private void ActualizarPorTiempo() => _ui.Post(() => CambiarSync());

    private void CambiarSync(Action? cambiar = null)
    {
        lock (_estadoSync)
        {
            if (Volatile.Read(ref _cerrado) != 0)
                return;

            MarcarCaducado();
            cambiar?.Invoke();
            ActualizarSync();
        }
    }

    private long Ahora() => _reloj.GetUtcNow().ToUnixTimeMilliseconds();

    private void ProgramarCaducidad()
    {
        var espera = _aviso is { IsError: false } && !_sincronizando
            ? TimeSpan.FromMilliseconds(ShellLogic.NoticeLingerMs)
            : Timeout.InfiniteTimeSpan;
        _caducidad.Change(espera, Timeout.InfiniteTimeSpan);
    }

    private void MarcarCaducado()
    {
        if (_aviso is { IsError: false } && !_sincronizando && Ahora() - _avisoCambióEn >= ShellLogic.NoticeLingerMs)
            _caducado = _aviso;
    }

    private void ActualizarSync()
    {
        MarcarCaducado();
        var ahora = Ahora();
        var aviso = ReferenceEquals(_aviso, _caducado)
            ? null
            : ShellLogic.ShownNotice(_aviso, _sincronizando, _avisoCambióEn, ahora);
        var texto = ShellLogic.ShellStatus(aviso, _últimaSync, ahora) ?? ShellLogic.NeverSyncedText;
        var punto = ShellLogic.SyncDotOf(_sincronizando, _errores, _últimaSync);
        SetProperty(ref _avisoMostrado, aviso, nameof(ShownNotice));
        SetProperty(ref _barra, new SidebarSync(texto, punto), nameof(Sync));
    }
}
