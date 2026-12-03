// Puerto de apps/android/core-bindings/src/commonMain/kotlin/dev/logros/core/rust/LiveQueries.kt.
using System.Diagnostics;
using Logros.Core.Ffi;
using Logros.Core.Hosting;

namespace Logros.Presentation.Infrastructure;

public sealed class LiveReload<T> : IDisposable
{
    private readonly CoreHost _host;
    private readonly IUiDispatcher _ui;
    private readonly HashSet<DataTopic> _temas;
    private readonly Func<LogrosCore, T> _consulta;
    private readonly Action<T> _aplicar;
    private readonly Lock _programación = new();
    private readonly Lock _aplicación = new();
    private Task? _actual;
    private long _versión;
    private bool _cerrado;

    public LiveReload(CoreHost host, IUiDispatcher ui, IReadOnlyCollection<DataTopic> topics,
        Func<LogrosCore, T> query, Action<T> apply)
    {
        _host = host;
        _ui = ui;
        _temas = [.. topics];
        _consulta = query;
        _aplicar = apply;
        host.DataChanged += DatosCambiados;
        _ = RefreshAsync();
    }

    /// <summary>Última consulta programada. Termina cuando su resultado se ha publicado al dispatcher.</summary>
    public Task? Current => Volatile.Read(ref _actual);

    public Task RefreshAsync()
    {
        lock (_programación)
        {
            if (_cerrado)
                return Task.CompletedTask;

            var versión = Interlocked.Increment(ref _versión);
            // Aun con un dispatcher inmediato, el lector de avisos solo programa la recarga.
            var tarea = Task.Run(() => CargarAsync(versión));
            Volatile.Write(ref _actual, tarea);
            return tarea;
        }
    }

    public void Dispose()
    {
        lock (_programación)
        {
            if (_cerrado)
                return;

            _cerrado = true;
            Interlocked.Increment(ref _versión);
            _host.DataChanged -= DatosCambiados;
        }
    }

    private void DatosCambiados(IReadOnlyList<DataTopic> temas)
    {
        if (_temas.Overlaps(temas))
            _ = RefreshAsync();
    }

    private async Task CargarAsync(long versión)
    {
        T resultado;
        try
        {
            resultado = await _host.ReadAsync(_consulta).ConfigureAwait(false);
        }
        catch (Exception)
        {
            Debug.WriteLine("logros: no se pudo recargar la vista.");
            return;
        }

        _ui.Post(() =>
        {
            // Con el dispatcher inmediato, dos resultados pueden llegar desde hilos distintos.
            lock (_aplicación)
            {
                if (versión != Volatile.Read(ref _versión))
                    return;
                try
                {
                    _aplicar(resultado);
                }
                catch (Exception)
                {
                    Debug.WriteLine("logros: no se pudo aplicar la recarga de la vista.");
                }
            }
        });
    }
}
