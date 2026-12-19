using Logros.App.Navigation;
using Logros.Core.Hosting;
using Logros.Presentation.Navigation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;

namespace Logros.App.Views;

public sealed partial class TierListEditorPage : Page
{
    public TierListEditorPage() => InitializeComponent();

    protected override async void OnNavigatedTo(NavigationEventArgs e)
    {
        var visita = (PageVisit)e.Parameter;
        var destino = (Dest.TierListEditor)visita.Destination;
        try
        {
            Título.Text = await visita.Services.ReadTierListNameAsync(destino.Id) ?? "La tier list ya no existe.";
        }
        catch (Exception error)
        {
            Log.Error("ui", "No se pudo abrir la tier list.", error);
            Título.Text = "No se pudo abrir la tier list.";
        }
    }
}
