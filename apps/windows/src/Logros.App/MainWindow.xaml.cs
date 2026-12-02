using Logros.Core.Ffi;
using Microsoft.UI.Xaml;

namespace Logros.App;

public sealed partial class MainWindow : Window
{
    public MainWindow()
    {
        InitializeComponent();
        Title = "Logros";
        // Fase 1 de la migración: comprueba que el core en Rust carga.
        CoreVersionText.Text = $"Core {LogrosFfiMethods.CoreVersion()}";
    }
}
