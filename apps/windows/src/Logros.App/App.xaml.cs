// Puerto de apps/android/desktopApp/src/jvmMain/kotlin/dev/logros/desktop/Main.kt
// y apps/android/core-bindings/src/commonMain/kotlin/dev/logros/core/rust/CoreCalls.kt.
using Logros.App.Composition;
using Logros.App.Views.Link;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;

namespace Logros.App;

public partial class App : Application
{
    private readonly DispatcherQueue _colaUi;
    private MainWindow? _ventana;

    public App()
    {
        InitializeComponent();
        _colaUi = DispatcherQueue.GetForCurrentThread();
        UnhandledException += AlOcurrirExcepciónDeInterfaz;
        AppDomain.CurrentDomain.UnhandledException += AlOcurrirExcepciónDelDominio;
        TaskScheduler.UnobservedTaskException += AlOcurrirExcepciónDeTarea;
    }

    internal void TraerAlFrente() => _colaUi.TryEnqueue(() => _ventana?.TraerAlFrente());

    protected override async void OnLaunched(LaunchActivatedEventArgs args)
    {
        try
        {
            await Task.Run(PsnWebLoginControl.LimpiarPerfilesHuérfanos);
        }
        catch (Exception error)
        {
            // Limpieza de cortesía: nunca debe impedir el arranque (estamos en un async void).
            Log.Warn("psn", $"No se pudieron limpiar los perfiles temporales de PlayStation ({error.GetType().Name}).");
        }

        var ventana = new MainWindow();
        _ventana = ventana;
        if (ventana.FinDeSesión)
            return;

        var cierreInesperado = Log.BeginSession();

        AppServices servicios;
        try
        {
            servicios = await ventana.AbrirServiciosAsync(cierreInesperado);
        }
        catch (CoreException.UnsupportedDatabaseVersion error)
        {
            Log.Error("app", "Versión de base de datos no soportada.", error);
            SystemSessionEnd.FinishSession();
            if (!ventana.FinDeSesión)
                await ventana.MostrarErrorDeAperturaAsync("Versión de base de datos no soportada");
            return;
        }
        catch (Exception error)
        {
            Log.Error("app", "No se pudo abrir la base de datos local.", error);
            SystemSessionEnd.FinishSession();
            if (!ventana.FinDeSesión)
                await ventana.MostrarErrorDeAperturaAsync("No se pudo abrir la base de datos local.");
            return;
        }

        if (ventana.FinDeSesión)
            return;

        ventana.Conectar(servicios);
        servicios.StartUpdateChecks();
        ventana.Activate();
    }

    private static void AlOcurrirExcepciónDeInterfaz(object sender, Microsoft.UI.Xaml.UnhandledExceptionEventArgs args)
    {
        Log.Error("app", "Excepción no controlada en la interfaz.", args.Exception);
        Log.Flush();
    }

    private static void AlOcurrirExcepciónDelDominio(object sender, System.UnhandledExceptionEventArgs args)
    {
        if (args.ExceptionObject is Exception error)
            Log.Error("app", "Excepción no controlada en el proceso.", error);
        else
            Log.Error("app", $"Excepción no controlada en el proceso ({args.ExceptionObject?.GetType().Name ?? "desconocida"}).");
        Log.Flush();
    }

    private static void AlOcurrirExcepciónDeTarea(object? sender, UnobservedTaskExceptionEventArgs args)
    {
        Log.Error("app", "Excepción no observada en una tarea.", args.Exception);
        Log.Flush();
    }
}
