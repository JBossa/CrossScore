// Puerto de apps/android/desktopApp/src/jvmMain/kotlin/dev/logros/desktop/Main.kt
// y apps/android/core-bindings/src/commonMain/kotlin/dev/logros/core/rust/CoreCalls.kt.
using System.Diagnostics;
using Logros.App.Composition;
using Logros.App.Views.Link;
using Logros.Core.Ffi;
using Microsoft.UI.Xaml;

namespace Logros.App;

public partial class App : Application
{
    private MainWindow? _ventana;

    public App()
    {
        InitializeComponent();
        UnhandledException += AlOcurrirExcepciónNoControlada;
    }

    protected override async void OnLaunched(LaunchActivatedEventArgs args)
    {
        try
        {
            await Task.Run(PsnWebLoginControl.LimpiarPerfilesHuérfanos);
        }
        catch (Exception error)
        {
            // Limpieza de cortesía: nunca debe impedir el arranque (estamos en un async void).
            Debug.WriteLine($"No se pudieron limpiar los perfiles temporales de PlayStation ({error.GetType().Name}).");
        }
        var ventana = new MainWindow();
        _ventana = ventana;

        AppServices servicios;
        try
        {
            servicios = await AppServices.OpenAsync(ventana.DispatcherQueue);
        }
        catch (CoreException.UnsupportedDatabaseVersion)
        {
            await ventana.MostrarErrorDeAperturaAsync("Versión de base de datos no soportada");
            return;
        }
        catch (Exception error)
        {
            RegistrarExcepción(error);
            await ventana.MostrarErrorDeAperturaAsync("No se pudo abrir la base de datos local.");
            return;
        }

        ventana.Conectar(servicios);
        ventana.Activate();
    }

    private static void AlOcurrirExcepciónNoControlada(object sender, Microsoft.UI.Xaml.UnhandledExceptionEventArgs args) =>
        RegistrarExcepción(args.Exception);

    private static void RegistrarExcepción(Exception error) =>
        Debug.WriteLine($"logros: excepción de la aplicación ({error.GetType().Name}).");
}
