using System.Text.Json;
using Logros.App.Navigation;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Presentation.Games;
using Logros.Presentation.Navigation;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.System;

namespace Logros.App.Views;

public sealed partial class GameDetailPage
{
    private CancellationTokenSource? _consultaGuías;
    private (GameKey Clave, string Título, long? IgdbId)? _últimaConsultaGuías;
    private GameGuides _guíasAuto = GameGuides.Empty;
    private GameGuides? _guíasMostradas;
    private bool _cargandoGuías;

    private void CancelarConsultaGuías()
    {
        var anterior = Interlocked.Exchange(ref _consultaGuías, null);
        if (anterior is null)
            return;
        anterior.Cancel();
        anterior.Dispose();
    }

    private void ActualizarGuías(DetailHeader cabecera, long? igdbId)
    {
        if (_visita is not { Destination: Dest.GameDetail { Key: var clave } } visita)
            return;

        var solicitud = (clave, cabecera.Title, igdbId);
        if (_últimaConsultaGuías == solicitud)
        {
            AplicarEnlacePsnProfilesPersonalizado();
            return;
        }

        _últimaConsultaGuías = solicitud;
        if (_guíasMostradas is null)
            _guíasAuto = GameGuidesCatalog.BuildImmediate(clave, cabecera.Title, null);

        _cargandoGuías = true;
        PintarGuías();

        CancelarConsultaGuías();
        var consulta = CancellationTokenSource.CreateLinkedTokenSource(_vidaCatálogo.Token);
        _consultaGuías = consulta;
        _ = CargarGuíasAsync(visita, clave, cabecera.Title, igdbId, consulta);
    }

    private void AplicarEnlacePsnProfilesPersonalizado()
    {
        PintarGuías();
    }

    private async Task CargarGuíasAsync(PageVisit visita, GameKey clave, string título, long? igdbId,
        CancellationTokenSource consulta)
    {
        try
        {
            var resultado = await visita.Services.Guides.GetGuidesAsync(clave, título, igdbId, null, consulta.Token);
            if (consulta.IsCancellationRequested || _visita != visita || _últimaConsultaGuías != (clave, título, igdbId))
                return;

            _guíasAuto = resultado;
            _cargandoGuías = false;
            PintarGuías();
        }
        catch (OperationCanceledException) when (consulta.IsCancellationRequested) { }
        catch (Exception error) when (error is HttpRequestException or JsonException or IOException
            or InvalidOperationException or CoreException)
        {
            if (consulta.IsCancellationRequested || _visita != visita)
                return;

            _cargandoGuías = false;
            PintarGuías();
        }
    }

    private void PintarGuías()
    {
        var personalizado = GameGuideRules.TryNormalizePsnProfilesUrl(_modelo?.CustomPsnProfilesGuideUrl);
        var acciónGuía = personalizado is not null
            ? "Editar URL directa de PSNProfiles"
            : "Enlazar URL directa de PSNProfiles";
        ToolTipService.SetToolTip(EditarGuíaPsnProfiles, acciónGuía);
        AutomationProperties.SetName(EditarGuíaPsnProfiles, acciónGuía);

        var psn = personalizado is not null
            ? new PsnProfilesGuideLink(personalizado, IsCustomDirectUrl: true)
            : _guíasAuto.PsnProfiles;
        var actuales = _guíasAuto with { PsnProfiles = psn };

        var mostrarTarjeta = actuales.HasAny || _cargandoGuías;
        var mostrarEstado = _cargandoGuías && !actuales.HasAny;
        EstadoGuías.Text = mostrarEstado ? "Buscando guías disponibles…" : "";
        EstadoGuías.Visibility = Mostrar(mostrarEstado);

        if (_guíasMostradas != actuales)
        {
            _guíasMostradas = actuales;
            BotonesGuías.Children.Clear();
            if (actuales.PsnProfiles is { } guíaPsn)
                BotonesGuías.Children.Add(CrearBotónGuía(PlatformAssets.Logo(Platform.Psn), "PSNProfiles", guíaPsn.Subtitle, guíaPsn.Url));
            if (actuales.Steam is { } guíaSteam)
                BotonesGuías.Children.Add(CrearBotónGuía(PlatformAssets.Logo(Platform.Steam), "Guías de Steam", guíaSteam.Subtitle, guíaSteam.Url));
            if (actuales.PowerPyx is { } guíaPowerPyx)
                BotonesGuías.Children.Add(CrearBotónGuía(PlatformAssets.PowerPyxLogo(), "PowerPyx", guíaPowerPyx.Subtitle, guíaPowerPyx.Url));
        }

        var cambióVisibilidad = TarjetaGuías.Visibility != Mostrar(mostrarTarjeta);
        TarjetaGuías.Visibility = Mostrar(mostrarTarjeta);
        if (cambióVisibilidad)
            DistribuirVistaGeneral();
    }

    private Button CrearBotónGuía(Uri iconoUri, string título, string subtítulo, string url)
    {
        var icono = new Image
        {
            Source = new BitmapImage(iconoUri),
            Width = 20,
            Height = 20,
            Stretch = Stretch.Uniform,
            VerticalAlignment = VerticalAlignment.Center,
        };
        AutomationProperties.SetAccessibilityView(icono, AccessibilityView.Raw);

        var textos = new StackPanel
        {
            Spacing = 2,
            VerticalAlignment = VerticalAlignment.Center,
            Children =
            {
                new TextBlock { Text = título, Style = (Style)Resources["TítuloSubset"] },
                new TextBlock
                {
                    Text = subtítulo,
                    Style = (Style)Resources["EstadoPendiente"],
                },
            },
        };

        var abrir = new FontIcon
        {
            Style = (Style)Resources["IconoEnlaceExterno"],
        };
        AutomationProperties.SetAccessibilityView(abrir, AccessibilityView.Raw);

        var contenido = new Grid { ColumnSpacing = 12 };
        contenido.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        contenido.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        contenido.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        contenido.Children.Add(icono);
        Grid.SetColumn(textos, 1);
        contenido.Children.Add(textos);
        Grid.SetColumn(abrir, 2);
        contenido.Children.Add(abrir);

        var botón = new Button
        {
            Style = (Style)Resources["BotónGuía"],
            Content = contenido,
        };
        var descripción = $"{título} · {subtítulo}";
        ToolTipService.SetToolTip(botón, url);
        AutomationProperties.SetName(botón, descripción);
        botón.Click += async (_, _) =>
        {
            if (Uri.TryCreate(url, UriKind.Absolute, out var destino) && destino.Scheme == Uri.UriSchemeHttps)
                await Launcher.LaunchUriAsync(destino);
        };
        return botón;
    }

    private async void AlConfigurarGuíaPsnProfiles(object sender, RoutedEventArgs args)
    {
        if (_visita is not { Destination: Dest.GameDetail { Key: var clave } } visita || XamlRoot is not { } raíz)
            return;

        var actual = GameGuideRules.TryNormalizePsnProfilesUrl(_modelo?.CustomPsnProfilesGuideUrl);
        var campo = new TextBox
        {
            Header = "Enlace directo de PSNProfiles",
            PlaceholderText = "https://psnprofiles.com/guides/…",
            Text = actual ?? "",
        };
        var ayuda = new TextBlock
        {
            Text = "Pega la URL de la guía en psnprofiles.com para abrirla directamente desde esta ficha.",
            Style = (Style)Resources["Secundario"],
        };
        // El aviso ocupa siempre su espacio para que el diálogo no cambie de alto al escribir.
        var aviso = new TextBlock
        {
            Style = (Style)Resources["Secundario"],
            MaxLines = 2,
            MinHeight = 40,
        };

        var diálogo = new ContentDialog
        {
            Title = "Guía de PSNProfiles",
            Content = new StackPanel { Width = Controls.DialogSize.FormWidth, Spacing = 10, Children = { ayuda, campo, aviso } },
            PrimaryButtonText = "Guardar enlace",
            SecondaryButtonText = actual is not null ? "Volver a búsqueda automática" : "",
            CloseButtonText = "Cancelar",
            IsPrimaryButtonEnabled = GameGuideRules.TryNormalizePsnProfilesUrl(campo.Text) is not null,
            XamlRoot = raíz,
            RequestedTheme = ActualTheme,
        };

        campo.TextChanged += (_, _) =>
        {
            var texto = campo.Text.Trim();
            var válida = GameGuideRules.TryNormalizePsnProfilesUrl(texto) is not null;
            diálogo.IsPrimaryButtonEnabled = válida;
            aviso.Text = texto.Length > 0 && !válida
                ? "Usa una dirección válida de psnprofiles.com (por ejemplo, https://psnprofiles.com/guides/35693-…)."
                : "";
        };

        var respuesta = await diálogo.ShowAsync();
        if (_visita != visita)
            return;

        string? nuevoEnlace;
        if (respuesta == ContentDialogResult.Primary)
        {
            nuevoEnlace = GameGuideRules.TryNormalizePsnProfilesUrl(campo.Text);
            if (nuevoEnlace is null)
                return;
        }
        else if (respuesta == ContentDialogResult.Secondary && actual is not null)
        {
            nuevoEnlace = null;
        }
        else
        {
            return;
        }

        try
        {
            await visita.Services.Guides.SaveCustomPsnProfilesUrlAsync(clave, nuevoEnlace, _vidaCatálogo.Token);
        }
        catch (OperationCanceledException) when (_vidaCatálogo.IsCancellationRequested) { }
        catch (Exception error) when (error is CoreException or ArgumentException)
        {
            if (_visita == visita)
                MostrarEstadoEditorial("No se pudo guardar el enlace de PSNProfiles.");
        }
    }
}
