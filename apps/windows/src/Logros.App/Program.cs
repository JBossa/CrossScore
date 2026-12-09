using System.Runtime.InteropServices;
using Logros.App.Composition;
using Logros.App.Updates;
using Logros.Core.Hosting;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.Windows.AppLifecycle;
using Velopack;
using WinRT;

namespace Logros.App;

public static class Program
{
    private const string ClaveInstancia = "crossscore-main";

    [STAThread]
    public static int Main(string[] args)
    {
        VelopackApp.Build()
            .SetAutoApplyOnStartup(false)
            .OnBeforeUninstallFastCallback(_ => WidgetStartup.RemoveForUninstall())
            .Run();

        var widget = args.Contains(WidgetStartup.Argument, StringComparer.OrdinalIgnoreCase);

        ComWrappersSupport.InitializeComWrappers();

        var instancia = AppInstance.FindOrRegisterForKey(ClaveInstancia);
        if (!instancia.IsCurrent)
        {
            RedirigirActivación(instancia, AppInstance.GetCurrent().GetActivatedEventArgs());
            return 0;
        }

        Log.Init(CorePaths.LogsDir());

        // En este punto solo la instancia principal puede aplicar un paquete pendiente.
        try
        {
            VelopackUpdateService.ApplyPendingOnStartup(widget ? [WidgetStartup.Argument] : []);
        }
        catch (Exception error)
        {
            Log.Warn("update", $"No se pudo aplicar la actualización al iniciar ({error.GetType().Name}).");
        }

        var abierta = new TaskCompletionSource<App>(TaskCreationOptions.RunContinuationsAsynchronously);
        async void AlActivarOtraInstancia(object? sender, AppActivationArguments argumentos)
        {
            var widgetSolicitado = argumentos.Data is Windows.ApplicationModel.Activation.ILaunchActivatedEventArgs launch &&
                launch.Arguments.Split(' ', StringSplitOptions.RemoveEmptyEntries)
                    .Contains(WidgetStartup.Argument, StringComparer.OrdinalIgnoreCase);
            Log.Info("app", "Activación recibida de otra instancia.");
            var app = await abierta.Task.ConfigureAwait(false);
            app.RequestActivation(widgetSolicitado);
        }

        instancia.Activated += AlActivarOtraInstancia;
        try
        {
            Application.Start(_ =>
            {
                var contexto = new DispatcherQueueSynchronizationContext(DispatcherQueue.GetForCurrentThread());
                SynchronizationContext.SetSynchronizationContext(contexto);
                abierta.SetResult(new App(widget));
            });
        }
        finally
        {
            instancia.Activated -= AlActivarOtraInstancia;
        }

        return 0;
    }

    private static void RedirigirActivación(AppInstance destino, AppActivationArguments argumentos)
    {
        // Cede el derecho de primer plano al proceso principal para que SetForegroundWindow funcione
        // incluso cuando su ventana está tapada (sin minimizar) por otra aplicación.
        _ = AllowSetForegroundWindow(unchecked((int)destino.ProcessId));

        var completado = new ManualResetEvent(false);
        var redirección = Task.Run(() =>
        {
            try
            {
                destino.RedirectActivationToAsync(argumentos).AsTask().Wait();
            }
            catch (Exception)
            {
                // Si la instancia principal cerró durante la redirección, esta sale sin bloquearse.
            }
            finally
            {
                completado.Set();
            }
        });

        var manejador = completado.SafeWaitHandle;
        var referencia = false;
        manejador.DangerousAddRef(ref referencia);
        try
        {
            const uint CwmoDefault = 0;
            const uint TiempoEsperaMs = 10_000;
            var hr = CoWaitForMultipleObjects(CwmoDefault, TiempoEsperaMs, 1, [manejador.DangerousGetHandle()], out _);
            if (hr != 0)
                completado.WaitOne((int)TiempoEsperaMs);
        }
        finally
        {
            if (referencia)
                manejador.DangerousRelease();
        }

        // Solo libera el evento si la tarea ya terminó; si expiró el tiempo de espera, un Set()
        // tardío sobre un evento liberado lanzaría ObjectDisposedException antes de salir del proceso.
        if (redirección.IsCompleted)
            completado.Dispose();
    }

    [DllImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool AllowSetForegroundWindow(int dwProcessId);

    [DllImport("ole32.dll")]
    private static extern int CoWaitForMultipleObjects(
        uint dwFlags,
        uint dwTimeout,
        int cHandles,
        IntPtr[] pHandles,
        out uint lpdwindex);
}
