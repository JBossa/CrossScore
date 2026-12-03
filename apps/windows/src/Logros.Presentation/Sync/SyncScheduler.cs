// Puerto de apps/android/desktopApp/src/jvmMain/kotlin/dev/logros/desktop/Main.kt
// y apps/android/core-bindings/src/commonMain/kotlin/dev/logros/data/settings/UserPreferences.kt.
using System.Diagnostics;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Infrastructure;

namespace Logros.Presentation.Sync;

public sealed class SyncScheduler(ISyncService sync, CoreHost host, TimeProvider time)
{
    private readonly Lock _cerrojo = new();
    private LiveReload<SyncInterval>? _recarga;
    private object? _sesión;
    private SyncInterval? _intervalo;
    private CancellationTokenSource? _cancelación;
    private Task _ciclo = Task.CompletedTask;

    public void Start()
    {
        lock (_cerrojo)
        {
            if (_recarga is not null)
                return;

            var sesión = new object();
            _sesión = sesión;
            _intervalo = null;
            _recarga = new(host, new ImmediateDispatcher(), [DataTopic.Settings],
                core => core.UserPreferences().SyncInterval, intervalo => Programar(sesión, intervalo));
        }
    }

    public void Stop()
    {
        lock (_cerrojo)
        {
            _recarga?.Dispose();
            _recarga = null;
            _sesión = null;
            CancelarCiclo();
        }
    }

    private void Programar(object sesión, SyncInterval intervalo)
    {
        lock (_cerrojo)
        {
            if (_sesión != sesión || _intervalo == intervalo)
                return;

            var inicial = _intervalo is null;
            _intervalo = intervalo;
            CancelarCiclo();
            var minutos = intervalo switch
            {
                SyncInterval.Minutes30 => 30,
                SyncInterval.Hours1 => 60,
                SyncInterval.Hours2 => 120,
                SyncInterval.Hours6 => 360,
                SyncInterval.Hours12 => 720,
                _ => 0,
            };
            if (minutos == 0)
                return;

            _cancelación = new CancellationTokenSource();
            var anterior = _ciclo;
            var ct = _cancelación.Token;
            _ciclo = Task.Run(() => EjecutarAsync(anterior, inicial, TimeSpan.FromMinutes(minutos), ct));
        }
    }

    private void CancelarCiclo()
    {
        if (_cancelación is not { } cancelación)
            return;

        _cancelación = null;
        _ciclo = CancelarAsync(cancelación, _ciclo);
    }

    private static async Task CancelarAsync(CancellationTokenSource cancelación, Task ciclo)
    {
        using (cancelación)
        {
            try { await cancelación.CancelAsync().ConfigureAwait(false); }
            catch (Exception) { Debug.WriteLine("logros: no se pudo cancelar la sincronización programada."); }
            await ciclo.ConfigureAwait(false);
        }
    }

    private async Task EjecutarAsync(Task anterior, bool inicial, TimeSpan intervalo, CancellationToken ct)
    {
        try
        {
            // collectLatest cancela el ciclo anterior antes de empezar a esperar el intervalo nuevo.
            await anterior.ConfigureAwait(false);
            if (inicial)
                await SincronizarAsync(ct).ConfigureAwait(false);

            while (true)
            {
                await Task.Delay(intervalo, time, ct).ConfigureAwait(false);
                await SincronizarAsync(ct).ConfigureAwait(false);
            }
        }
        catch (OperationCanceledException) when (ct.IsCancellationRequested) { }
        catch (CoreException.Closed) { }
        catch (Exception) { Debug.WriteLine("logros: falló el temporizador de sincronización."); }
    }

    private async Task SincronizarAsync(CancellationToken ct)
    {
        ct.ThrowIfCancellationRequested();
        try { await sync.SyncAllAsync(ct).ConfigureAwait(false); }
        catch (OperationCanceledException) when (ct.IsCancellationRequested) { throw; }
        catch (CoreException.Closed) { throw; }
        catch (Exception) { Debug.WriteLine("logros: falló la sincronización programada."); }
    }
}
