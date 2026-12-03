// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/link/XboxLinkScreen.kt.
using Logros.App.Composition;
using Logros.Core.Ffi;
using Logros.Presentation.Link;
using Microsoft.UI.Xaml;
using Windows.ApplicationModel.DataTransfer;
using Windows.System;

namespace Logros.App.Views.Link;

public sealed partial class XboxLinkPage : LinkPage
{
    private XboxLinkStep.ShowCode? _código;

    public XboxLinkPage() => InitializeComponent();

    internal override XboxLinkViewModel CrearModelo(AppServices servicios) => servicios.CreateXboxLink(AlVincularAsync);

    protected override void ActualizarFormulario()
    {
        Inicio.Visibility = Volver.Visibility = Mostrar(_código is null);
        Confirmación.Visibility = Cancelar.Visibility = Mostrar(_código is not null);
        Código.Text = _código?.UserCode ?? "";
        Url.Text = _código?.Uri ?? "";
        IniciarSesión.IsEnabled = Modelo is { IsBusy: false };
        PidiendoCódigo.Visibility = Mostrar(Modelo is { IsBusy: true });
        MostrarError(Aviso, Modelo?.Error);
    }

    protected override void LimpiarFormulario()
    {
        _código = null;
        ActualizarFormulario();
    }

    private async void AlIniciarSesión(object sender, RoutedEventArgs args)
    {
        if (Modelo is not XboxLinkViewModel modelo)
            return;

        Cancelar.IsEnabled = true;
        Copiar.Content = LinkTexts.XboxCopyCode;
        await EjecutarAsync(async ct =>
        {
            if (await modelo.StartAsync(ct) is not XboxLinkStep.ShowCode código || ct.IsCancellationRequested)
                return;

            _código = código;
            ActualizarFormulario();
            await modelo.FinishAsync(ct);
        });
        _código = null;
        ActualizarFormulario();
    }

    private async void AlAbrirNavegador(object sender, RoutedEventArgs args)
    {
        if (_código is not { } código)
            return;

        try { await Launcher.LaunchUriAsync(new Uri(código.PrefilledUri)); }
        catch (Exception) { }
    }

    private void AlCopiar(object sender, RoutedEventArgs args)
    {
        if (_código is not { } código)
            return;

        try
        {
            var datos = new DataPackage();
            datos.SetText(código.UserCode);
            Clipboard.SetContent(datos);
            Copiar.Content = LinkTexts.XboxCodeCopied;
        }
        catch (Exception) { }
    }

    private void AlCancelar(object sender, RoutedEventArgs args)
    {
        Cancelar.IsEnabled = false;
        CancelarIntento();
    }
}
