// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/link/PsnLinkScreen.kt.
using Logros.App.Composition;
using Logros.Core.Ffi;
using Logros.Presentation.Link;
using Microsoft.UI.Xaml;

namespace Logros.App.Views.Link;

public sealed partial class PsnLinkPage : LinkPage
{
    private PsnWebLoginControl? _loginWeb;
    private bool _loginWebDisponible;
    private string? _errorWeb;

    public PsnLinkPage()
    {
        InitializeComponent();
        AbrirPlayStation.NavigateUri = new Uri(LogrosFfiMethods.PsnWebLoginUrl());
        AbrirCódigo.NavigateUri = new Uri(LogrosFfiMethods.PsnNpssoPageUrl());
        _loginWebDisponible = PsnWebLoginControl.EstáDisponible();
    }

    internal override PsnLinkViewModel CrearModelo(AppServices servicios) => servicios.CreatePsnLink(AlVincularAsync);

    protected override void ActualizarFormulario()
    {
        AccesoWeb.Visibility = Mostrar(_loginWebDisponible);
        IniciarSesión.IsEnabled = Vincular.IsEnabled = Modelo is { IsBusy: false };
        MostrarError(Aviso, _errorWeb ?? Modelo?.Error);
    }

    protected override void LimpiarFormulario()
    {
        CerrarLoginWeb();
        Npsso.Password = "";
        _errorWeb = null;
    }

    private async void AlVincular(object sender, RoutedEventArgs args)
    {
        if (Modelo is PsnLinkViewModel modelo)
        {
            _errorWeb = null;
            await EjecutarAsync(ct => modelo.LinkWithNpssoAsync(Npsso.Password, ct));
        }
    }

    private async void AlIniciarSesión(object sender, RoutedEventArgs args)
    {
        if (!_loginWebDisponible || _loginWeb is not null || Modelo is not { IsBusy: false })
            return;

        var login = new PsnWebLoginControl();
        _loginWeb = login;
        login.Cancelado += CerrarLoginWeb;
        login.RedirecciónRecibida += AlRecibirRedirección;
        Formulario.Visibility = Visibility.Collapsed;
        VisorWeb.Content = login;
        VisorWeb.Visibility = Visibility.Visible;

        if (!await login.IniciarAsync() && _loginWeb == login)
        {
            _loginWebDisponible = false;
            CerrarLoginWeb();
            ActualizarFormulario();
        }
    }

    private async void AlRecibirRedirección(string? código)
    {
        CerrarLoginWeb();
        if (código is null)
        {
            _errorWeb = LinkTexts.PsnWebLoginIncompleteMessage;
            ActualizarFormulario();
        }
        else if (Modelo is PsnLinkViewModel modelo)
        {
            _errorWeb = null;
            await EjecutarAsync(ct => modelo.LinkWithCodeAsync(código, ct));
        }
    }

    private void CerrarLoginWeb()
    {
        if (_loginWeb is not { } login)
            return;

        _loginWeb = null;
        login.Cancelado -= CerrarLoginWeb;
        login.RedirecciónRecibida -= AlRecibirRedirección;
        login.Dispose();
        VisorWeb.Content = null;
        VisorWeb.Visibility = Visibility.Collapsed;
        Formulario.Visibility = Visibility.Visible;
    }
}
