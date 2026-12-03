// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/settings/SettingsScreen.kt,
// apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/accounts/AccountsScreen.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/AppRoot.kt.
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Common;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Sync;

namespace Logros.Presentation.Settings;

public sealed class SettingsViewModel : ObservableObject, IDisposable
{
    public const string LogLevelSettingKey = "log.level";
    private const string ClaveEstadoSgdb = "sgdb.status";

    private readonly CoreHost _host;
    private readonly ISyncService _sync;
    private readonly IAccountService _accounts;
    private readonly SecretStore _secretos;
    private readonly SyncController _controller;
    private readonly AppearanceSettings _apariencia;
    private readonly IUiDispatcher _ui;
    private readonly Action<bool> _aplicarNivelRegistro;
    private readonly Func<string, Task> _escribirNivelRegistro;
    private readonly IDisposable[] _recargas;
    private readonly LiveReload<Platform[]> _recargaVinculadas;
    private readonly LiveReload<(SyncInterval Intervalo, bool ClaveInválida, bool RegistroDetallado, long VersiónRegistro, int PendientesAlLeer)> _recargaAjustes;
    private readonly SemaphoreSlim _operacionesClave = new(1);
    private readonly SemaphoreSlim _operacionesRegistro = new(1);

    private IReadOnlyList<Account> _cuentas = [];
    private IReadOnlyList<Platform> _vinculadas = [];
    private IReadOnlyList<PlatformSyncError> _erroresSync = [];
    private SyncInterval _intervalo = SyncInterval.Hours2;
    private SyncRunSnapshot _ejecución;
    private bool _sincronizando;
    private long? _últimaSync;
    private DatabaseStats? _estadísticas;
    private string? _error;
    private bool _tieneClave;
    private bool _claveInválida;
    private bool _registroDetallado;
    private bool _registroPersistido;
    private long _versiónClave;
    private long _versiónRegistro;
    private int _escriturasRegistroPendientes;
    private long _versiónDesvinculación;
    private int _desvinculando;
    private int _cerrado;

    public SettingsViewModel(CoreHost host, ISyncService sync, IAccountService accounts, SecretStore secrets,
        SyncController controller, AppearanceSettings appearance, IUiDispatcher ui, ILogsFolder logsFolder)
        : this(host, sync, accounts, secrets, controller, appearance, ui, logsFolder, null, null)
    {
    }

    internal SettingsViewModel(CoreHost host, ISyncService sync, IAccountService accounts, SecretStore secrets,
        SyncController controller, AppearanceSettings appearance, IUiDispatcher ui, ILogsFolder logsFolder,
        Action<bool>? setVerbose, Func<string, Task>? writeLogLevel)
    {
        _host = host;
        _sync = sync;
        _accounts = accounts;
        _secretos = secrets;
        _controller = controller;
        _apariencia = appearance;
        _ui = ui;
        _aplicarNivelRegistro = setVerbose ?? Log.SetVerbose;
        _escribirNivelRegistro = writeLogLevel ?? (valor => _host.WriteAsync(core => core.PutSetting(LogLevelSettingKey, valor)));
        OpenLogsFolderCommand = new RelayCommand(logsFolder.Open);
        var estado = sync.State;
        _ejecución = estado.Snapshot;
        _sincronizando = estado.IsSyncing;
        sync.StateChanged += EstadoCambiado;
        EstadoCambiado(sync.State);
        appearance.Changed += AparienciaCambió;
        _recargaVinculadas = new(host, ui, [DataTopic.Accounts], _ => LeerVinculadas(), plataformas =>
        {
            _vinculadas = plataformas;
            OnPropertyChanged(nameof(Linked));
        });
        _recargaAjustes = new(host, ui, [DataTopic.Settings],
            core =>
            {
                // Orden inverso al setter (pendientes -> versión): si versión ya reflejó un cambio
                // en curso, pendientesAlLeer será > 0 hasta que su escritura haya terminado en BD.
                var versión = Volatile.Read(ref _versiónRegistro);
                var pendientes = Volatile.Read(ref _escriturasRegistroPendientes);
                return (core.UserPreferences().SyncInterval, core.Setting(ClaveEstadoSgdb) == "INVALID_KEY",
                    IsVerboseLevel(core.Setting(LogLevelSettingKey)), versión, pendientes);
            },
            ajustes =>
            {
                SetProperty(ref _intervalo, ajustes.Intervalo, nameof(SyncInterval));
                SetProperty(ref _claveInválida, ajustes.ClaveInválida, nameof(HasInvalidSgdbKey));
                if (ajustes.PendientesAlLeer == 0 &&
                    ajustes.VersiónRegistro == Volatile.Read(ref _versiónRegistro) &&
                    Volatile.Read(ref _escriturasRegistroPendientes) == 0)
                {
                    Volatile.Write(ref _registroPersistido, ajustes.RegistroDetallado);
                    if (SetProperty(ref _registroDetallado, ajustes.RegistroDetallado, nameof(VerboseLogging)))
                        _aplicarNivelRegistro(ajustes.RegistroDetallado);
                }
            });
        _recargas =
        [
            _recargaVinculadas,
            new LiveReload<Account[]>(host, ui, [DataTopic.Accounts], core => core.Accounts(), AplicarCuentas),
            new LiveReload<PlatformSyncError[]>(host, ui, [DataTopic.SyncErrors], core => core.SyncErrors(), errores =>
            {
                _erroresSync = errores;
                OnPropertyChanged(nameof(SyncErrors));
            }),
            new LiveReload<long?>(host, ui, [DataTopic.SyncState],
                core => core.SyncStates().Select(fecha => (long?)fecha.AtMs).Max(),
                última => SetProperty(ref _últimaSync, última, nameof(LastSyncMs))),
            _recargaAjustes,
            new LiveReload<DatabaseStats>(host, ui,
                [DataTopic.Accounts, DataTopic.Games, DataTopic.Achievements, DataTopic.GameArt],
                core => core.DatabaseStats(), datos => SetProperty(ref _estadísticas, datos, nameof(Stats))),
        ];
        _ = LeerClaveAsync();
    }

    public static bool IsVerboseLevel(string? value) => string.Equals(value, "debug", StringComparison.Ordinal);

    public ThemeMode Mode => _apariencia.Mode;
    public AccentColor Accent => _apariencia.Accent;
    public IReadOnlyList<Account> Accounts => _cuentas;
    public IReadOnlyList<Platform> Linked => _vinculadas;
    public IReadOnlyList<PlatformSyncError> SyncErrors => _erroresSync;
    public SyncInterval SyncInterval => _intervalo;
    public SyncRunSnapshot RunSnapshot => _ejecución;
    public IReadOnlyList<PlatformRunProgress> PlatformProgress => _ejecución.Platforms;
    public bool IsSyncing => _sincronizando;
    public long? LastSyncMs => _últimaSync;
    public DatabaseStats? Stats => _estadísticas;
    public bool HasSgdbKey => _tieneClave;
    public bool HasInvalidSgdbKey => _claveInválida;
    public string? Error => _error;
    public bool IsUnlinking => Volatile.Read(ref _desvinculando) != 0;
    public IRelayCommand OpenLogsFolderCommand { get; }

    public bool VerboseLogging
    {
        get => _registroDetallado;
        set
        {
            if (!SetProperty(ref _registroDetallado, value))
                return;

            _aplicarNivelRegistro(value);
            Interlocked.Increment(ref _escriturasRegistroPendientes);
            var versión = Interlocked.Increment(ref _versiónRegistro);
            _ = PersistirNivelRegistroAsync(value, versión);
        }
    }

    public Task SetModeAsync(ThemeMode mode) => _apariencia.SetModeAsync(mode);
    public Task SetAccentAsync(AccentColor accent) => _apariencia.SetAccentAsync(accent);
    public Task SetSyncIntervalAsync(SyncInterval interval) => _host.WriteAsync(core => core.SetSyncInterval(interval));
    public void SyncNow() => _controller.SyncNow();
    public void SyncArtNow() => _controller.SyncArtNow();

    public async Task<LinkResult> UnlinkAsync(Platform platform)
    {
        var versión = Interlocked.Increment(ref _versiónDesvinculación);
        if (Interlocked.Increment(ref _desvinculando) == 1)
            EnUi(() => OnPropertyChanged(nameof(IsUnlinking)));
        try
        {
            PublicarError(null);
            var resultado = await _accounts.UnlinkAsync(platform).ConfigureAwait(false);
            PublicarError((resultado as LinkResult.Error)?.Message);
            await _recargaVinculadas.RefreshAsync().ConfigureAwait(false);
            return resultado;
        }
        finally
        {
            if (Interlocked.Decrement(ref _desvinculando) == 0)
                EnUi(() => OnPropertyChanged(nameof(IsUnlinking)));
        }

        void PublicarError(string? error) => EnUi(() =>
        {
            if (versión == Volatile.Read(ref _versiónDesvinculación))
                SetProperty(ref _error, error, nameof(Error));
        });
    }

    public Task SaveSgdbKeyAsync(string key) =>
        string.IsNullOrWhiteSpace(key) ? Task.CompletedTask : CambiarClaveAsync(key.Trim());

    public Task RemoveSgdbKeyAsync() => CambiarClaveAsync(null);

    public void Dispose()
    {
        if (Interlocked.Exchange(ref _cerrado, 1) != 0)
            return;

        _sync.StateChanged -= EstadoCambiado;
        _apariencia.Changed -= AparienciaCambió;
        foreach (var recarga in _recargas)
            recarga.Dispose();
    }

    private void AplicarCuentas(Account[] cuentas)
    {
        _cuentas = cuentas;
        OnPropertyChanged(nameof(Accounts));
    }

    private Platform[] LeerVinculadas()
    {
        var plataformas = new List<Platform>();
        if (TieneSecreto(SecretKeys.RaUsername) && TieneSecreto(SecretKeys.RaApiKey))
            plataformas.Add(Platform.RetroAchievements);
        if (TieneSecreto(SecretKeys.SteamId) && TieneSecreto(SecretKeys.SteamApiKey))
            plataformas.Add(Platform.Steam);
        if (TieneSecreto(SecretKeys.PsnTokens))
            plataformas.Add(Platform.Psn);
        if (TieneSecreto(SecretKeys.XboxTokens))
            plataformas.Add(Platform.Xbox);
        return plataformas.ToArray();
    }

    private bool TieneSecreto(string clave) => !string.IsNullOrWhiteSpace(_secretos.Get(clave));

    private void EstadoCambiado(SyncState estado) => EnUi(() =>
    {
        _ejecución = estado.Snapshot;
        SetProperty(ref _sincronizando, estado.IsSyncing, nameof(IsSyncing));
        OnPropertyChanged(nameof(RunSnapshot));
        OnPropertyChanged(nameof(PlatformProgress));
    });

    private void AparienciaCambió() => EnUi(() =>
    {
        OnPropertyChanged(nameof(Mode));
        OnPropertyChanged(nameof(Accent));
    });

    private void EnUi(Action aplicar) => _ui.Post(() =>
    {
        if (Volatile.Read(ref _cerrado) == 0)
            aplicar();
    });

    private async Task LeerClaveAsync()
    {
        await _operacionesClave.WaitAsync().ConfigureAwait(false);
        try
        {
            var guardada = await Task.Run(() => TieneSecreto(SecretKeys.SgdbApiKey)).ConfigureAwait(false);
            EnUi(() => SetProperty(ref _tieneClave, guardada, nameof(HasSgdbKey)));
        }
        catch (Exception error) { Log.Error("settings", "No se pudo leer la clave de SteamGridDB.", error); }
        finally { _operacionesClave.Release(); }
    }

    private async Task CambiarClaveAsync(string? clave)
    {
        await _operacionesClave.WaitAsync().ConfigureAwait(false);
        try
        {
            await Task.Run(() =>
            {
                if (clave is null)
                    _secretos.Remove(SecretKeys.SgdbApiKey);
                else
                    _secretos.Put(SecretKeys.SgdbApiKey, clave);
            }).ConfigureAwait(false);
            var versión = Interlocked.Increment(ref _versiónClave);
            EnUi(() => SetProperty(ref _tieneClave, clave is not null, nameof(HasSgdbKey)));
            try { await _host.WriteAsync(core => core.PutSetting(ClaveEstadoSgdb, null)).ConfigureAwait(false); }
            catch (Exception error) { Log.Error("settings", "No se pudo limpiar el estado de SteamGridDB.", error); }
            if (clave is not null)
                _ = DescargarAlQuedarLibreAsync(versión);
        }
        finally { _operacionesClave.Release(); }
    }

    private async Task DescargarAlQuedarLibreAsync(long versión)
    {
        try
        {
            await _controller.SyncArtWhenIdleAsync(() => Task.Run(() =>
                TieneSecreto(SecretKeys.SgdbApiKey) && versión == Volatile.Read(ref _versiónClave))).ConfigureAwait(false);
        }
        catch (OperationCanceledException) { }
        catch (Exception error) { Log.Error("settings", "No se pudo preparar la descarga de carátulas.", error); }
    }

    private async Task PersistirNivelRegistroAsync(bool detallado, long versión)
    {
        var falló = false;
        await _operacionesRegistro.WaitAsync().ConfigureAwait(false);
        try
        {
            if (Volatile.Read(ref _cerrado) != 0)
                return;

            if (versión == Volatile.Read(ref _versiónRegistro))
            {
                var valor = detallado ? "debug" : "info";
                await _escribirNivelRegistro(valor).ConfigureAwait(false);
                Volatile.Write(ref _registroPersistido, detallado);
            }
        }
        catch (CoreException.Closed)
        {
            falló = true;
        }
        catch (Exception error)
        {
            falló = true;
            Log.Error("settings", "No se pudo guardar el nivel de registro.", error);
        }
        finally
        {
            _operacionesRegistro.Release();
            if (Interlocked.Decrement(ref _escriturasRegistroPendientes) == 0 && falló && Volatile.Read(ref _cerrado) == 0)
            {
                var restaurar = Volatile.Read(ref _registroPersistido);
                EnUi(() =>
                {
                    if (Volatile.Read(ref _escriturasRegistroPendientes) == 0 &&
                        SetProperty(ref _registroDetallado, restaurar, nameof(VerboseLogging)))
                    {
                        _aplicarNivelRegistro(restaurar);
                    }
                });
                _ = _recargaAjustes.RefreshAsync();
            }
        }
    }
}
