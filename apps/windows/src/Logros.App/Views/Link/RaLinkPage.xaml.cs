// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/link/RaLinkScreen.kt.
using Logros.App.Composition;
using Logros.Presentation.Link;
using Microsoft.UI.Xaml;

namespace Logros.App.Views.Link;

public sealed partial class RaLinkPage : LinkPage
{
    public RaLinkPage()
    {
        InitializeComponent();
        AbrirConfiguración.NavigateUri = new Uri(LinkTexts.RaSettingsUrl);
    }

    internal override RaLinkViewModel CrearModelo(AppServices servicios) => servicios.CreateRaLink(AlVincularAsync);

    protected override void ActualizarFormulario()
    {
        Vincular.IsEnabled = Modelo is { IsBusy: false };
        MostrarError(Aviso, Modelo?.Error);
    }

    protected override void LimpiarFormulario()
    {
        Usuario.Text = "";
        Clave.Password = "";
    }

    private async void AlVincular(object sender, RoutedEventArgs args)
    {
        if (Modelo is RaLinkViewModel modelo)
            await EjecutarAsync(ct => modelo.LinkAsync(Usuario.Text, Clave.Password, ct));
    }
}
