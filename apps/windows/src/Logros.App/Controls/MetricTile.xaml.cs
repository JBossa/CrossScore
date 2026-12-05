using Logros.App.Theming;
using Logros.Core.Ffi;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;

namespace Logros.App.Controls;

public sealed partial class MetricTile : UserControl
{
    internal MetricTile(string glifo, string etiqueta, string valor, Platform? plataforma = null, ImageSource? imagen = null)
    {
        InitializeComponent();
        Icono.Glyph = glifo;
        if (plataforma.HasValue)
            PlatformTint.SetPlatform(Icono, plataforma.Value);
        if (imagen is not null)
        {
            Icono.Visibility = Visibility.Collapsed;
            Imagen.Source = imagen;
            Imagen.Visibility = Visibility.Visible;
        }
        Etiqueta.Text = etiqueta;
        Valor.Text = valor;
    }
}
