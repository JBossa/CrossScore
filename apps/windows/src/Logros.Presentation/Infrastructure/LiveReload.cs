// Puerto de apps/android/core-bindings/src/commonMain/kotlin/dev/logros/core/rust/LiveQueries.kt.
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
    private int _enCurso;
    private bool _pendiente;
    private bool _cerrado;

    public LiveReload(CoreHost host, IUiDispatcher ui, IReadOnlyCollection<DataTopic> topics,
        Func<LogrosCore, T> query, Action<T> apply)
    {
        _host = host;
        _ui = ui;
        _temas = [.. topics];
        _consulta = query;
        _aplicar = apply;
        lock (_programación)
        {
            host.DataChanged += DatosCambiados;
            IniciarConsulta(_versión);
        }
    }

    /// <summary>Última consulta programada. Termina cuando su resultado se ha publicado al dispatcher.</summary>
    public Task? Current => Volatile.Read(ref _actual);

    public Task RefreshAsync()
    {
        lock (_programación)
        {
            if (_cerrado)
                return Task.CompletedTask;

            return IniciarConsulta(Interlocked.Increment(ref _versión));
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
        if (!_temas.Overlaps(temas))
            return;

        lock (_programación)
        {
            if (_cerrado)
                return;

            if (_enCurso > 0)
                _pendiente = true;
            else
                IniciarConsulta(_versión);
        }
    }

    private Task IniciarConsulta(long versión)
    {
        _enCurso++;
        // Aun con un dispatcher inmediato, el lector de avisos solo programa la recarga.
        var tarea = Task.Run(async () =>
        {
            try
            {
                await CargarAsync(versión).ConfigureAwait(false);
            }
            finally
            {
                lock (_programación)
                {
                    if (--_enCurso == 0 && _pendiente && !_cerrado)
                    {
                        _pendiente = false;
                        IniciarConsulta(_versión);
                    }
                }
            }
        });
        Volatile.Write(ref _actual, tarea);
        return tarea;
    }

    private async Task CargarAsync(long versión)
    {
        T resultado;
        try
        {
            resultado = await _host.ReadAsync(_consulta).ConfigureAwait(false);
        }
        catch (CoreException.Closed)
        {
            return;
        }
        catch (Exception error)
        {
            Log.Error("ui", "No se pudo recargar la vista.", error);
            return;
        }

        _ui.Post(() =>
        {
            // Con el dispatcher inmediato, dos resultados pueden llegar desde hilos distintos.
            lock (_aplicación)
            {
                // Los avisos publican en orden. Solo una recarga explícita o el cierre invalidan un resultado pendiente de aplicar.
                if (versión != Volatile.Read(ref _versión))
                    return;
                try
                {
                    _aplicar(resultado);
                }
                catch (Exception error)
                {
                    Log.Error("ui", "No se pudo aplicar la recarga de la vista.", error);
                }
            }
        });
    }
}
