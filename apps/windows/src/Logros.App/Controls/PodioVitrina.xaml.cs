using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace Logros.App.Controls;

/// <summary>El podio que encabeza la Vitrina: juegos al 100 % y subsets de todas las plataformas.</summary>
public sealed partial class PodioVitrina : UserControl
{
    public PodioVitrina()
    {
        InitializeComponent();
        Visibility = Visibility.Collapsed;
    }

    internal void Mostrar(PodioUi? podio)
    {
        Visibility = podio is null or { Vacío: true } ? Visibility.Collapsed : Visibility.Visible;
        if (podio is null)
            return;

        Juegos.Text = Format.FormatThousands(podio.Juegos);
        Subsets.Text = Format.FormatThousands(podio.Subsets);
    }
}
