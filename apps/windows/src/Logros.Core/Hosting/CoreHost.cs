// Port de apps/android/core-bindings/src/commonMain/kotlin/dev/logros/core/rust/RustCore.kt.
using System.Threading.Channels;
using Logros.Core.Ffi;

namespace Logros.Core.Hosting;

public sealed partial class CoreHost : ISyncService, IAccountService, IDisposable
{
    private readonly CancellationTokenSource _cierre = new();
    private readonly Channel<Action> _avisos = Channel.CreateUnbounded<Action>(
        new UnboundedChannelOptions { SingleReader = true });
    private readonly LogrosCore _core;
    private readonly Action? _alCerrar;
    private int _cerrado;
    private SyncState _estado;

    private CoreHost(string databasePath, SecretStore secrets, Action? alCerrar)
    {
        _alCerrar = alCerrar;
        _core = new LogrosCore(new CoreConfig(databasePath), new SecretStoreBridge(secrets), new Escucha(this));
        try
        {
            _estado = _core.SyncState();
        }
        catch
        {
            try { _core.Shutdown(); }
            finally { _core.Dispose(); }
            throw;
        }
        _ = Task.Run(ProcesarAvisosAsync);
    }

    public static CoreHost Open(string databasePath, SecretStore secrets) => new(databasePath, secrets, null);

    internal static CoreHost Open(string databasePath, SecretStore secrets, Action alCerrar) =>
        new(databasePath, secrets, alCerrar);

    public event Action<IReadOnlyList<DataTopic>>? DataChanged;
    public event Action<SyncState>? StateChanged;
    public SyncState State => Volatile.Read(ref _estado);

    private bool Cerrado => Volatile.Read(ref _cerrado) != 0;

    public Task<T> ReadAsync<T>(Func<LogrosCore, T> read) => EjecutarAsync(read);

    public Task WriteAsync(Action<LogrosCore> write) => EjecutarAsync(core =>
    {
        write(core);
        return true;
    });

    public void Shutdown()
    {
        if (Interlocked.Exchange(ref _cerrado, 1) != 0)
            return;

        _avisos.Writer.TryComplete();
        try
        {
            try { _cierre.Cancel(); }
            finally { _core.Shutdown(); }
        }
        finally
        {
            try { _core.Dispose(); }
            finally { _alCerrar?.Invoke(); }
        }
    }

    public void Dispose() => Shutdown();

    private Task<T> EjecutarAsync<T>(Func<LogrosCore, T> operacion, CancellationToken ct = default) =>
        Task.Run(() =>
        {
            if (Cerrado)
                throw new CoreException.Closed();

            try
            {
                return operacion(_core);
            }
            catch (ObjectDisposedException) when (Cerrado)
            {
                // UniFFI puede liberar su handle entre la comprobación y la llamada.
                throw new CoreException.Closed();
            }
        }, ct);

    private async Task ProcesarAvisosAsync()
    {
        // Conserva el orden de Rust y permite que un manejador consulte o cierre el core.
        await foreach (var aviso in _avisos.Reader.ReadAllAsync().ConfigureAwait(false))
        {
            if (Cerrado)
                continue;
            try { aviso(); }
            catch (Exception)
            {
                // Un manejador que falla no interrumpe la entrega de los siguientes avisos.
            }
        }
    }

    private sealed class Escucha(CoreHost host) : CoreListener
    {
        public void OnDataChanged(DataTopic[] topics)
        {
            if (!host.Cerrado)
                host._avisos.Writer.TryWrite(() => host.DataChanged?.Invoke(topics));
        }

        public void OnSyncState(SyncState state)
        {
            if (host.Cerrado)
                return;
            Volatile.Write(ref host._estado, state);
            host._avisos.Writer.TryWrite(() => host.StateChanged?.Invoke(state));
        }
    }
}
