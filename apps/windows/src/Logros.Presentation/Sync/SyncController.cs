// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/sync/SyncController.kt.
using System.Diagnostics;
using System.Threading.Channels;
using CommunityToolkit.Mvvm.ComponentModel;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Infrastructure;
using static Logros.Presentation.Sync.SyncTexts;
using static System.FormattableString;

namespace Logros.Presentation.Sync;

public sealed class SyncController : ObservableObject, IDisposable
{
    private readonly ISyncService _sync;
    private readonly CoreHost _host;
    private readonly IUiDispatcher _ui;
    private readonly CancellationTokenSource _cierre = new();
    private readonly CancellationToken _token;
    private SyncNotice? _aviso;
    private int _ocupado;
    private int _cerrado;

    public SyncController(ISyncService sync, CoreHost host, IUiDispatcher ui)
    {
        _sync = sync;
        _host = host;
        _ui = ui;
        _token = _cierre.Token;
    }

    public SyncNotice? Status => Volatile.Read(ref _aviso);
    public bool Busy => !Cerrado && Volatile.Read(ref _ocupado) != 0;

    public void SyncNow() => Iniciar(soloArte: false);
    public void SyncArtNow() => Iniciar(soloArte: true);

    // Los cambios de clave pueden esperar a que acabe otra sincronización.
    internal async Task SyncArtWhenIdleAsync(Func<Task<bool>> sigueVigente)
    {
        while (true)
        {
            await EsperarHastaLibreAsync().ConfigureAwait(false);
            _token.ThrowIfCancellationRequested();
            if (!await sigueVigente().ConfigureAwait(false))
                return;

            var inicio = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
            Iniciar(soloArte: true, inicio);
            if (await inicio.Task.WaitAsync(_token).ConfigureAwait(false))
                return;
        }
    }

    private async Task EsperarHastaLibreAsync()
    {
        var libre = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        void Comprobar()
        {
            if (!Busy && !_sync.State.IsSyncing)
                libre.TrySetResult();
        }

        void CambioDelMotor(SyncState _) => Comprobar();
        void CambioDelController(object? _, System.ComponentModel.PropertyChangedEventArgs cambio)
        {
            if (cambio.PropertyName == nameof(Busy))
                Comprobar();
        }

        _sync.StateChanged += CambioDelMotor;
        PropertyChanged += CambioDelController;
        try
        {
            Comprobar();
            await libre.Task.WaitAsync(_token).ConfigureAwait(false);
        }
        finally
        {
            _sync.StateChanged -= CambioDelMotor;
            PropertyChanged -= CambioDelController;
        }
    }

    public void Dispose()
    {
        if (Interlocked.Exchange(ref _cerrado, 1) == 0)
        {
            Volatile.Write(ref _ocupado, 0);
            _ = CancelarAsync();
        }
    }

    private async Task CancelarAsync()
    {
        using (_cierre)
        {
            try { await _cierre.CancelAsync().ConfigureAwait(false); }
            catch (Exception) { Debug.WriteLine("logros: no se pudo cancelar la sincronización."); }
        }
    }

    private bool Cerrado => Volatile.Read(ref _cerrado) != 0;

    private void Iniciar(bool soloArte, TaskCompletionSource<bool>? inicio = null)
    {
        if (Cerrado || _sync.State.IsSyncing || Interlocked.CompareExchange(ref _ocupado, 1, 0) != 0)
        {
            inicio?.TrySetResult(false);
            return;
        }

        _ui.Post(() =>
        {
            var estado = _sync.State;
            if (Cerrado || estado.IsSyncing)
            {
                Liberar();
                inicio?.TrySetResult(false);
                return;
            }

            OnPropertyChanged(nameof(Busy));
            Publicar(new(soloArte ? "Buscando carátulas…" : SyncProgressText(estado.Progress)));
            _ = EjecutarAsync(soloArte, estado, _token);
            inicio?.TrySetResult(true);
        });
    }

    private async Task EjecutarAsync(bool soloArte, SyncState inicial, CancellationToken ct)
    {
        var publicación = new Lock();
        var terminado = false;
        var cambiosDeArte = soloArte ? Channel.CreateBounded<bool>(new BoundedChannelOptions(1)
        {
            SingleReader = true,
            FullMode = BoundedChannelFullMode.DropOldest,
        }) : null;

        void EstadoCambiado(SyncState estado)
        {
            cambiosDeArte?.Writer.TryWrite(true);
            if (!estado.IsSyncing)
                return;

            var texto = soloArte ? ArtRunProgressText(estado.Snapshot.Art) : SyncProgressText(estado.Progress);
            if (texto is null)
                return;

            _ui.Post(() =>
            {
                lock (publicación)
                {
                    if (!terminado && !Cerrado)
                        Publicar(new(texto));
                }
            });
        }

        _sync.StateChanged += EstadoCambiado;
        SyncNotice? aviso = null;
        var publicar = false;
        try
        {
            ct.ThrowIfCancellationRequested();
            aviso = cambiosDeArte is not null
                ? await DescargarArteAsync(inicial, cambiosDeArte.Reader, ct).ConfigureAwait(false)
                : await SincronizarAsync(ct).ConfigureAwait(false);
            publicar = true;
        }
        catch (Exception error) when (error is OperationCanceledException or CoreException.Closed) { }
        catch (Exception error)
        {
            aviso = new(error switch
            {
                CoreException.Unauthorized noAutorizado => noAutorizado.message,
                CoreException.Network => NetworkErrorMessage,
                _ => SyncErrorMessage(new ConnectorFailure.Unexpected()),
            }, IsError: true);
            publicar = true;
        }
        finally
        {
            _sync.StateChanged -= EstadoCambiado;
            _ui.Post(() =>
            {
                lock (publicación)
                {
                    terminado = true;
                    if (!Cerrado && publicar)
                        Publicar(aviso);
                    Liberar();
                }
            });
        }
    }

    private async Task<SyncNotice?> SincronizarAsync(CancellationToken ct)
    {
        var resultados = await _sync.SyncAllAsync(ct).ConfigureAwait(false);
        var juegos = await _host.ReadAsync(core => core.Games(null, null).Length).ConfigureAwait(false);
        if (SyncStatus(resultados, juegos) is { } texto)
            return new(texto);

        return SyncMessages(resultados).FirstOrDefault() is { } error ? new(error, IsError: true) : null;
    }

    private async Task<SyncNotice> DescargarArteAsync(SyncState inicial, ChannelReader<bool> cambios,
        CancellationToken ct)
    {
        await _sync.SyncArtOnlyAsync(ct: ct).ConfigureAwait(false);
        var huboAviso = cambios.TryRead(out _);
        var estado = _sync.State;
        // Al retornar aún puede faltar el estado final. Un aviso encolado solo señala
        // que conviene releer State, pues otro estado más reciente pudo reemplazarlo.
        while ((!huboAviso && ReferenceEquals(estado, inicial)) || estado.IsSyncing ||
            estado.Snapshot.Running || estado.Snapshot.Art.Active)
        {
            await cambios.ReadAsync(ct).ConfigureAwait(false);
            huboAviso = true;
            estado = _sync.State;
        }

        var arte = estado.Snapshot.Art;
        return new(arte switch
        {
            { Total: 0 } => "Todas las carátulas están al día.",
            { Done: 1 } => "Carátula actualizada (1/1)",
            _ => Invariant($"Carátulas actualizadas ({arte.Done}/{arte.Total})"),
        });
    }

    private void Publicar(SyncNotice? aviso)
    {
        // Dos avisos con el mismo texto conservan identidades distintas para la barra lateral.
        Volatile.Write(ref _aviso, aviso);
        OnPropertyChanged(nameof(Status));
    }

    private void Liberar()
    {
        Volatile.Write(ref _ocupado, 0);
        if (!Cerrado)
            OnPropertyChanged(nameof(Busy));
    }
}
