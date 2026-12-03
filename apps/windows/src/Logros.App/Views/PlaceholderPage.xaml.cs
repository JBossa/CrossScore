// Destinos de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/AppRoot.kt.
using Logros.App.Navigation;
using Logros.Presentation.Common;
using Logros.Presentation.Navigation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;

namespace Logros.App.Views;

public sealed partial class PlaceholderPage : Page
{
    public PlaceholderPage() => InitializeComponent();

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        var destino = ((PageVisit)e.Parameter).Destination;
        Encabezado.Text = destino switch
        {
            Dest.Profile perfil => $"Perfil · {Labels.PlatformLabel(perfil.Platform)}",
            Dest.GameDetail => "Detalle del juego",
            Dest.LinkRa => "Vincular RetroAchievements",
            Dest.LinkSteam => "Vincular Steam",
            Dest.LinkPsn => "Vincular PlayStation",
            Dest.LinkXbox => "Vincular Xbox",
            _ => Labels.SectionLabel(Navigator.SectionOf(destino)),
        };
    }
}
