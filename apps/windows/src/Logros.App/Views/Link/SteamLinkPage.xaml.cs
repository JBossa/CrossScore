// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/link/SteamLinkScreen.kt.
using Logros.App.Composition;
using Logros.Presentation.Link;
using Microsoft.UI.Xaml;

namespace Logros.App.Views.Link;

public sealed partial class SteamLinkPage : LinkPage
{
    public SteamLinkPage()
    {
        InitializeComponent();
        ObtenerClave.NavigateUri = new Uri(LinkTexts.SteamApiKeyUrl);
    }

    internal override SteamLinkViewModel CrearModelo(AppServices servicios) => servicios.CreateSteamLink(AlVincularAsync);

    protected override void ActualizarFormulario()
    {
        Vincular.IsEnabled = Modelo is { IsBusy: false };
        MostrarError(Aviso, Modelo?.Error);
    }

    protected override void LimpiarFormulario()
    {
        Perfil.Text = "";
        Clave.Password = "";
    }

    private async void AlVincular(object sender, RoutedEventArgs args)
    {
        if (Modelo is SteamLinkViewModel modelo)
            await EjecutarAsync(ct => modelo.LinkAsync(Perfil.Text, Clave.Password, ct));
    }
}
