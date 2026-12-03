using Logros.Core.Hosting;

namespace Logros.App.Composition;

internal static class SystemSessionEnd
{
    private const uint WmEndSession = 0x0016;
    private static readonly TimeSpan PlazoParaElCore = TimeSpan.FromSeconds(2);
    private static readonly TimeSpan PlazoParaElMarcador = TimeSpan.FromMilliseconds(500);

    internal static bool IsConfirmed(uint message, nuint wParam) => message == WmEndSession && wParam != 0;

    internal static void WaitForShutdown(Func<Task> shutdown, TimeSpan? shutdownTimeout = null)
    {
        var cierre = Task.Run(async () =>
        {
            try { await shutdown().ConfigureAwait(false); }
            catch (Exception error)
            {
                FinishSession();
                Log.Warn("app", $"Error durante el fin de sesión de Windows ({error.GetType().Name}).");
                Log.Flush();
            }
        });

        if (cierre.Wait(shutdownTimeout ?? PlazoParaElCore))
            return;

        // Windows ya confirmó el cierre. El drenaje de Rust puede continuar después del plazo.
        // Quitamos el marcador antes de intentar vaciar el registro, que puede seguir ocupado.
        var marcador = Task.Run(() =>
        {
            Log.EndSession();
            Log.Warn("app", "Windows está cerrando la sesión y el core sigue drenando.");
            Log.Flush();
        });
        _ = marcador.Wait(PlazoParaElMarcador);
    }

    internal static void FinishSession()
    {
        Log.Flush();
        Log.EndSession();
    }
}
