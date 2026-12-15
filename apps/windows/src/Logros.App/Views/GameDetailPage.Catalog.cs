using System.Globalization;
using System.Text.Json;
using Logros.App.Controls;
using Logros.App.Navigation;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Presentation.Games;
using Logros.Presentation.Navigation;
using Logros.Presentation.Profile;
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
    private const string CargandoIgdb = "Cargando información de IGDB…";
    private const string ErrorAlConsultarIgdb = "No se pudieron consultar los datos de IGDB.";
    private readonly CancellationTokenSource _vidaCatálogo = new();
    private readonly EstadoArteEditorial _estadoArteEditorial = new();
    private PageVisit? _visita;
    private bool _consultóIgdb;
    private string[] _capturas = [];
    private ProfileConsoleBadgeUi[] _consolas = [];
    private GameMetadata? _fuenteResumen;

    private void ActualizarCatálogo(DetailHeader cabecera, GameMetadata? nativo, GameMetadata? igdb)
    {
        var (principal, complemento) = _modelo?.PreferIgdb == true ? (igdb, nativo) : (nativo, igdb);
        var fuenteResumen = !string.IsNullOrWhiteSpace(principal?.Summary) ? principal : complemento;
        var fecha = Primero(principal?.ReleaseDate, complemento?.ReleaseDate);
        var géneros = Preferir(principal?.Genres, complemento?.Genres);
        var estudios = Preferir(principal?.Developers, complemento?.Developers);
        var editores = Preferir(principal?.Publishers, complemento?.Publishers);
        var capturas = (principal?.Screenshots ?? []).Concat(complemento?.Screenshots ?? [])
            .Where(EsImagenHttps)
            .Distinct(StringComparer.Ordinal).Take(24).ToArray();
        if (!_capturas.SequenceEqual(capturas))
        {
            _capturas = capturas;
            Capturas.ItemsSource = capturas;
        }
        Galería.Visibility = Mostrar(_capturas.Length > 0);
        ActualizarResumenEditorial(fuenteResumen);
        MostrarTexto(LanzamientoEditorial, fecha is null ? null : $"Lanzamiento · {FechaEditorial(fecha)}");
        MostrarTexto(GénerosEditoriales, CampoEditorial("Géneros", géneros));
        MostrarTexto(DesarrolloEditorial, CampoEditorial("Desarrollo", estudios));
        MostrarTexto(PublicaciónEditorial, CampoEditorial("Publicación", editores));
        ActualizarConsolas(cabecera);
        var conectado = _visita?.Services.Igdb.IsConfigured == true;
        VincularIgdb.Visibility = Mostrar(conectado);
        BannerDeOtroJuego.Visibility = Mostrar(conectado);
        var limpiarErrorArte = _estadoArteEditorial.DebeLimpiarError(
            EstadoEditorial.Text, cabecera.CoverArtUrl, cabecera.HeroUrl);
        if (limpiarErrorArte || (igdb is not null && EstadoEditorial.Text is CargandoIgdb or ErrorAlConsultarIgdb))
            MostrarTexto(EstadoEditorial, null);
        DistribuirVistaGeneral();

        if (conectado && !_consultóIgdb && igdb is null && _visita is { Destination: Dest.GameDetail { Key: var clave } } visita)
        {
            _consultóIgdb = true;
            _ = CompletarCatálogoAsync(visita, clave, cabecera, _vidaCatálogo.Token);
        }
    }

    private void ActualizarResumenEditorial(GameMetadata? fuente)
    {
        if (_fuenteResumen?.Summary == fuente?.Summary && _fuenteResumen?.IgdbId == fuente?.IgdbId)
            return;

        _fuenteResumen = fuente;
        var texto = fuente?.Summary;
        var traducir = !string.IsNullOrWhiteSpace(texto) && fuente?.IgdbId is not null && _visita is not null;
        MostrarTexto(ResumenEditorial, texto);
        DescripciónEditorial.Visibility = ResumenEditorial.Visibility;
        if (traducir && _visita is { } visita)
            _ = TraducirResumenAsync(visita.Services.Catalog.Descriptions, texto!, _vidaCatálogo.Token);
    }

    private async Task TraducirResumenAsync(GameDescriptionTranslator traductor, string original, CancellationToken cancelación)
    {
        try
        {
            var texto = await traductor.GetSpanishAsync(original, cancelación);
            if (!cancelación.IsCancellationRequested && _fuenteResumen is { IgdbId: not null } fuente && fuente.Summary == original)
                MostrarTexto(ResumenEditorial, texto);
        }
        catch (Exception error) when (error is HttpRequestException or JsonException or IOException or CoreException or OperationCanceledException) { }
    }

    private void ActualizarConsolas(DetailHeader cabecera)
    {
        var consolas = ProfileLogic.ConsoleBadges(cabecera.Platform, cabecera.SubPlatform).ToArray();
        if (!_consolas.SequenceEqual(consolas))
        {
            _consolas = consolas;
            ConsolasDelJuego.Children.Clear();
            foreach (var consola in consolas)
            {
                var contenido = new StackPanel
                {
                    Orientation = Orientation.Horizontal,
                    Spacing = 7,
                    VerticalAlignment = VerticalAlignment.Center,
                };
                if (PlatformAssets.ConsoleIcon(consola.IconKey) is { } imagen)
                {
                    var icono = new Image
                    {
                        Source = imagen,
                        Width = 18,
                        Height = 18,
                        Stretch = Stretch.Uniform,
                        VerticalAlignment = VerticalAlignment.Center,
                    };
                    AutomationProperties.SetAccessibilityView(icono, AccessibilityView.Raw);
                    contenido.Children.Add(icono);
                }
                else
                {
                    var icono = new FontIcon
                    {
                        Glyph = "\uE7FC",
                        FontSize = 14,
                        VerticalAlignment = VerticalAlignment.Center,
                    };
                    AutomationProperties.SetAccessibilityView(icono, AccessibilityView.Raw);
                    contenido.Children.Add(icono);
                }

                contenido.Children.Add(new TextBlock
                {
                    Text = consola.Label,
                    Style = (Style)Resources["EtiquetaChipConsola"],
                });

                var chip = new Border
                {
                    Style = (Style)Resources["ChipConsola"],
                    Child = contenido,
                };
                ToolTipService.SetToolTip(chip, consola.Label);
                ConsolasDelJuego.Children.Add(chip);
            }
        }
        TarjetaConsolas.Visibility = Mostrar(ConsolasDelJuego.Children.Count > 0);
    }

    private void DistribuirVistaGeneral()
    {
        var presentación = Galería.Visibility == Visibility.Visible || DescripciónEditorial.Visibility == Visibility.Visible;
        var datos = LanzamientoEditorial.Visibility == Visibility.Visible ||
            GénerosEditoriales.Visibility == Visibility.Visible || DesarrolloEditorial.Visibility == Visibility.Visible ||
            PublicaciónEditorial.Visibility == Visibility.Visible || EstadoEditorial.Visibility == Visibility.Visible;
        var lateral = datos || TarjetaConsolas.Visibility == Visibility.Visible || TarjetaGuías.Visibility == Visibility.Visible;
        var enColumnas = _ancho >= 790 && presentación && lateral;
        PresentaciónPrincipal.Visibility = Mostrar(presentación);
        FichaEditorial.Visibility = Mostrar(datos);
        ColumnaEditorial.Visibility = Mostrar(lateral);
        VistaGeneral.Visibility = Mostrar(presentación || lateral);
        Grid.SetColumn(ColumnaEditorial, enColumnas ? 1 : 0);
        Grid.SetRow(ColumnaEditorial, presentación && !enColumnas ? 1 : 0);
        VistaGeneral.ColumnDefinitions[0].Width = new GridLength(enColumnas ? 2 : 1, GridUnitType.Star);
        VistaGeneral.ColumnDefinitions[1].Width = enColumnas ? new GridLength(1, GridUnitType.Star) : new GridLength(0);
        VistaGeneral.ColumnSpacing = enColumnas ? 16 : 0;
        VistaGeneral.RowSpacing = !enColumnas && presentación && lateral ? 12 : 0;
    }

    private void MostrarEstadoEditorial(string? estado)
    {
        MostrarTexto(EstadoEditorial, estado);
        DistribuirVistaGeneral();
    }

    private async Task CompletarCatálogoAsync(PageVisit visita, GameKey clave, DetailHeader cabecera, CancellationToken cancelación)
    {
        MostrarEstadoEditorial(CargandoIgdb);
        try
        {
            await visita.Services.Catalog.GetMetadataAsync(clave, cabecera.Title, cabecera.SubPlatform, cancelación);
            if (!cancelación.IsCancellationRequested && EstadoEditorial.Text == CargandoIgdb)
                MostrarEstadoEditorial(null);
        }
        catch (Exception error) when (error is HttpRequestException or JsonException or InvalidOperationException
            or OperationCanceledException or CoreException)
        {
            if (!cancelación.IsCancellationRequested && EstadoEditorial.Text == CargandoIgdb && _modelo?.IgdbMetadata is null)
                MostrarEstadoEditorial(ErrorAlConsultarIgdb);
        }
    }

    private async void AlVincularIgdb(object sender, RoutedEventArgs args)
    {
        if (_visita is not { Destination: Dest.GameDetail { Key: var clave } } visita || _modelo?.State is not { } estado)
            return;

        var cancelación = _vidaCatálogo.Token;
        var fichaGuardada = false;
        VincularIgdb.IsEnabled = false;
        try
        {
            var coincidencia = await ElegirJuegoIgdbAsync(visita.Services.Igdb, estado.Header.Title, cancelación);
            if (coincidencia is null || cancelación.IsCancellationRequested)
                return;

            await visita.Services.Catalog.SaveManualMatchAsync(clave, coincidencia.Metadata, cancelación);
            fichaGuardada = true;
            if (!cancelación.IsCancellationRequested)
                MostrarEstadoEditorial(EstadoArteEditorial.Buscando);
            await visita.Services.Catalog.RefreshArtAsync(clave, coincidencia.Name, cancelación);
            if (!cancelación.IsCancellationRequested)
                MostrarEstadoEditorial(null);
        }
        catch (Exception error) when (error is CoreException or OperationCanceledException)
        {
            if (!cancelación.IsCancellationRequested)
                MostrarEstadoEditorial(fichaGuardada ? EstadoArteEditorial.Error : "No se pudo guardar la coincidencia de IGDB.");
        }
        finally
        {
            if (!cancelación.IsCancellationRequested)
                VincularIgdb.IsEnabled = true;
        }
    }

    private void ActualizarBanner()
    {
        if (_modelo?.State is not { } estado)
            return;

        var automático = estado.Header.HeroUrl ?? _modelo.NativeMetadata?.HeroUrl ?? _modelo.IgdbMetadata?.HeroUrl;
        Arte.Url = _modelo.BannerOverride ?? automático;
        Arte.FallbackUrl = _modelo.BannerOverride is not null ? automático
            : PrimeroDistinto(automático, _modelo.NativeMetadata?.HeroUrl, _modelo.IgdbMetadata?.HeroUrl);
        RestablecerBanner.Visibility = Mostrar(_modelo.BannerOverride is not null);
        ActualizarVisibilidadDelArte();
    }

    private async void AlCambiarBanner(object sender, RoutedEventArgs args)
    {
        if (_visita is not { Destination: Dest.GameDetail { Key: var clave } } visita ||
            _modelo?.State is not { } estado)
            return;

        var origen = new ComboBox { Header = "Imágenes disponibles", HorizontalAlignment = HorizontalAlignment.Stretch };
        var enlace = new TextBox { Header = "URL de otra imagen (opcional)", PlaceholderText = "https://…" };
        var vista = new CoverImage { Height = 132, ShowPlaceholder = false };
        var disponibles = new HashSet<string>(StringComparer.Ordinal);
        Agregar("Banner personalizado", _modelo.BannerOverride);
        Agregar("Banner de SteamGridDB", estado.Header.HeroUrl);
        Agregar("Banner de la plataforma", _modelo.NativeMetadata?.HeroUrl);
        Agregar("Banner de IGDB", _modelo.IgdbMetadata?.HeroUrl);
        for (var i = 0; i < _capturas.Length; i++)
            Agregar($"Captura {i + 1}", _capturas[i]);
        origen.Visibility = Mostrar(origen.Items.Count > 0);

        var diálogo = new ContentDialog
        {
            Title = "Cambiar banner",
            Content = new StackPanel { Spacing = 10, Children = { vista, origen, enlace } },
            PrimaryButtonText = "Usar banner",
            CloseButtonText = "Cancelar",
            XamlRoot = XamlRoot,
            RequestedTheme = ActualTheme,
        };
        origen.SelectionChanged += (_, _) => ActualizarSelección();
        enlace.TextChanged += (_, _) => diálogo.IsPrimaryButtonEnabled = Elegido() is not null;
        origen.SelectedIndex = origen.Items.Count > 0 ? 0 : -1;
        ActualizarSelección();
        if (await diálogo.ShowAsync() == ContentDialogResult.Primary && Elegido() is { } url && _visita == visita)
            await GuardarBannerAsync(visita, clave, url);

        void Agregar(string etiqueta, string? url)
        {
            if (EsImagenHttps(url) && disponibles.Add(url!))
                origen.Items.Add(new ComboBoxItem { Content = etiqueta, Tag = url });
        }

        string? Elegido()
        {
            var url = enlace.Text.Trim();
            return url.Length == 0 ? (origen.SelectedItem as ComboBoxItem)?.Tag as string : EsImagenHttps(url) ? url : null;
        }

        void ActualizarSelección()
        {
            vista.Url = (origen.SelectedItem as ComboBoxItem)?.Tag as string;
            vista.Visibility = Mostrar(vista.Url is not null);
            diálogo.IsPrimaryButtonEnabled = Elegido() is not null;
        }
    }

    private async void AlRestablecerBanner(object sender, RoutedEventArgs args)
    {
        if (_visita is { Destination: Dest.GameDetail { Key: var clave } } visita)
            await GuardarBannerAsync(visita, clave, null);
    }

    private async void AlCambiarBannerDesdeIgdb(object sender, RoutedEventArgs args)
    {
        if (_visita is not { Destination: Dest.GameDetail { Key: var clave } } visita ||
            _modelo?.State is not { } estado)
            return;

        var juego = await ElegirJuegoIgdbAsync(visita.Services.Igdb, estado.Header.Title, _vidaCatálogo.Token, soloConBanner: true);
        if (juego is not null && ImagenDeIgdb(juego) is { } url && _visita == visita)
            await GuardarBannerAsync(visita, clave, url);
    }

    private static string? ImagenDeIgdb(IgdbGame juego) =>
        juego.Metadata.HeroUrl ?? juego.Metadata.Screenshots.FirstOrDefault();

    private async Task GuardarBannerAsync(PageVisit visita, GameKey clave, string? url)
    {
        try
        {
            await visita.Services.SaveGameBannerAsync(clave, url);
        }
        catch (CoreException)
        {
            if (_visita == visita)
                MostrarEstadoEditorial("No se pudo guardar el banner.");
        }
    }

    private async Task<IgdbGame?> ElegirJuegoIgdbAsync(IgdbCatalog igdb, string título, CancellationToken cancelación,
        bool soloConBanner = false)
    {
        using var vida = CancellationTokenSource.CreateLinkedTokenSource(cancelación);
        var campo = new TextBox { Header = "Título", Text = título, MaxLength = Math.Max(título.Length, 180) };
        var buscar = new Button { Content = "Buscar" };
        var resultados = new ComboBox
        {
            Header = "Coincidencias", PlaceholderText = "Selecciona la edición", HorizontalAlignment = HorizontalAlignment.Stretch,
        };
        var estado = new TextBlock { TextWrapping = TextWrapping.Wrap };
        var diálogo = new ContentDialog
        {
            Title = soloConBanner ? "Buscar otro banner en IGDB" : "Vincular ficha de IGDB",
            Content = new StackPanel { Spacing = 10, Children = { campo, buscar, resultados, estado } },
            PrimaryButtonText = soloConBanner ? "Usar su banner" : "Usar esta ficha",
            CloseButtonText = "Cancelar",
            IsPrimaryButtonEnabled = false,
            XamlRoot = XamlRoot,
            RequestedTheme = ActualTheme,
        };

        resultados.SelectionChanged += (_, _) => diálogo.IsPrimaryButtonEnabled = resultados.SelectedItem is ComboBoxItem;
        buscar.Click += async (_, _) => await BuscarAsync();
        diálogo.Opened += async (_, _) => await BuscarAsync();
        try
        {
            var respuesta = await diálogo.ShowAsync();
            return respuesta == ContentDialogResult.Primary ? (resultados.SelectedItem as ComboBoxItem)?.Tag as IgdbGame : null;
        }
        finally
        {
            vida.Cancel();
        }

        async Task BuscarAsync()
        {
            if (!buscar.IsEnabled)
                return;

            buscar.IsEnabled = false;
            resultados.Items.Clear();
            estado.Text = "Buscando…";
            try
            {
                var coincidencias = await igdb.SearchAsync(campo.Text, vida.Token);
                vida.Token.ThrowIfCancellationRequested();
                foreach (var juego in coincidencias.Where(juego => !soloConBanner || ImagenDeIgdb(juego) is not null))
                    resultados.Items.Add(new ComboBoxItem { Content = Unir(juego.Name, juego.Details), Tag = juego });
                estado.Text = resultados.Items.Count == 0 ? "No se encontraron coincidencias. Prueba otro título." : "";
            }
            catch (OperationCanceledException) when (vida.IsCancellationRequested) { }
            catch (Exception error) when (error is HttpRequestException or JsonException
                or InvalidOperationException or OperationCanceledException)
            {
                estado.Text = "No se pudieron consultar las coincidencias. Revisa la conexión con IGDB.";
            }
            finally
            {
                buscar.IsEnabled = true;
            }
        }
    }

    private async void AlAbrirCaptura(object sender, RoutedEventArgs args)
    {
        if (sender is not Button { Content: CoverImage { Url: string url } miniatura } ||
            XamlRoot is not { } raíz)
            return;

        var capturas = _capturas;
        var posición = Array.IndexOf(capturas, url);
        if (posición < 0)
            return;

        var hayVarias = capturas.Length > 1;
        var alturaDisponible = Math.Max(100, raíz.Size.Height - (hayVarias ? 230 : 190));
        var ancho = Math.Min(Math.Clamp(raíz.Size.Width - 88, 160, 940), alturaDisponible * 16 / 9);
        var vistaPrevia = new Image { Stretch = Stretch.Uniform };
        var captura = new Image { Stretch = Stretch.Uniform };
        var estado = new TextBlock
        {
            TextWrapping = TextWrapping.Wrap,
            HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center,
        };
        var imagenGrande = new Grid { Height = ancho * 9 / 16, Children = { vistaPrevia, captura, estado } };
        var contador = new TextBlock
        {
            VerticalAlignment = VerticalAlignment.Center, TextAlignment = TextAlignment.Center, MinWidth = 60,
        };
        AutomationProperties.SetLiveSetting(contador, AutomationLiveSetting.Polite);
        var navegación = new StackPanel
        {
            Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Center,
            Spacing = 8, Visibility = Mostrar(hayVarias),
        };
        var diálogo = new ContentDialog
        {
            Title = "Captura del juego",
            Content = new StackPanel { Width = ancho, Spacing = 8, Children = { imagenGrande, navegación } },
            CloseButtonText = "Cerrar",
            XamlRoot = raíz,
            RequestedTheme = ActualTheme,
        };
        diálogo.Resources["ContentDialogMaxWidth"] = ancho + 52;
        if (hayVarias)
        {
            navegación.Children.Add(CrearFlecha("Captura anterior", "\uE76B", -1));
            navegación.Children.Add(contador);
            navegación.Children.Add(CrearFlecha("Captura siguiente", "\uE76C", 1));
            diálogo.PreviewKeyDown += (_, evento) =>
            {
                if (evento.Key is not (VirtualKey.Left or VirtualKey.Right))
                    return;

                Avanzar(evento.Key == VirtualKey.Left ? -1 : 1);
                evento.Handled = true;
            };
        }
        diálogo.Opened += (_, _) => MostrarCaptura();
        await diálogo.ShowAsync();

        Button CrearFlecha(string nombre, string glifo, int paso)
        {
            var botón = new Button
            {
                Content = new FontIcon { Glyph = glifo, FontSize = 14 },
                Style = (Style)Resources["FlechaDelVisor"],
            };
            AutomationProperties.SetName(botón, nombre);
            ToolTipService.SetToolTip(botón, nombre);
            botón.Click += (_, _) => Avanzar(paso);
            return botón;
        }

        void Avanzar(int paso)
        {
            posición = (posición + paso + capturas.Length) % capturas.Length;
            MostrarCaptura();
        }

        void MostrarCaptura()
        {
            var selección = capturas[posición];
            contador.Text = $"{posición + 1} de {capturas.Length}";
            var origen = selección == url ? miniatura : null;
            if (origen is null && Capturas.ContainerFromItem(selección) is { } contenedor &&
                VisualTreeHelper.GetChildrenCount(contenedor) > 0 &&
                VisualTreeHelper.GetChild(contenedor, 0) is Button { Content: CoverImage otraMiniatura })
                origen = otraMiniatura;
            vistaPrevia.Source = origen?.LoadedSource;
            estado.Text = "Cargando captura…";
            estado.Visibility = Mostrar(vistaPrevia.Source is null);

            var imagen = new BitmapImage { DecodePixelWidth = (int)Math.Ceiling(ancho * raíz.RasterizationScale) };
            imagen.ImageOpened += (_, _) =>
            {
                if (captura.Source == imagen)
                {
                    vistaPrevia.Source = null;
                    estado.Visibility = Visibility.Collapsed;
                }
            };
            imagen.ImageFailed += (_, _) =>
            {
                if (captura.Source == imagen)
                    estado.Text = "No se pudo abrir la captura.";
            };
            captura.Source = imagen;
            imagen.UriSource = new Uri(selección);
        }
    }

    private static string? Primero(string? valor, string? respaldo) =>
        string.IsNullOrWhiteSpace(valor) ? respaldo : valor;

    private static bool EsImagenHttps(string? url) =>
        Uri.TryCreate(url, UriKind.Absolute, out var uri) && uri.Scheme == "https" && uri.UserInfo.Length == 0;

    private static string? PrimeroDistinto(string? excepto, params string?[] imágenes) =>
        imágenes.FirstOrDefault(imagen => imagen is not null && imagen != excepto);

    private static IReadOnlyList<string> Preferir(IReadOnlyList<string>? primera, IReadOnlyList<string>? segunda) =>
        primera is { Count: > 0 } ? primera : segunda ?? [];

    private static string? CampoEditorial(string nombre, IReadOnlyList<string> valores) =>
        valores.Count == 0 ? null : $"{nombre} · {string.Join(", ", valores)}";

    private static string FechaEditorial(string fecha) =>
        DateOnly.TryParseExact(fecha, "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out var día)
            ? día.ToString("d/M/yyyy", CultureInfo.InvariantCulture) : fecha;
}
