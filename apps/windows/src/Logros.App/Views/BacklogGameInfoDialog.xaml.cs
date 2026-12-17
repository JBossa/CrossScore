using System.Globalization;
using System.Text.Json;
using Logros.App.Controls;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Games;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Windows.System;

namespace Logros.App.Views;

public sealed partial class BacklogGameInfoDialog : ContentDialog
{
    private readonly IgdbCatalog _igdb;
    private readonly GameDescriptionTranslator _translator;
    private readonly GameGuidesCatalog _guides;
    private readonly BacklogTitle _title;
    private readonly BacklogTrackedGame? _tracked;
    private readonly CancellationTokenSource _closed = new();
    private readonly List<Border> _marcosMiniaturas = [];
    private Uri? _igdbUri;
    private Uri? _steamUri;
    private string[] _imágenes = [];
    private int _índiceImagen;

    internal BacklogGameInfoDialog(
        IgdbCatalog igdb,
        GameDescriptionTranslator translator,
        GameGuidesCatalog guides,
        BacklogTitle title,
        bool inBacklog,
        BacklogTrackedGame? tracked = null)
    {
        InitializeComponent();
        _igdb = igdb;
        _translator = translator;
        _guides = guides;
        _title = title;
        _tracked = tracked;

        Nombre.Text = title.Name;
        Carátula.Url = title.CoverUrl;
        MostrarTexto(Lanzamiento, title.Year is not null ? $"Año · {title.Year}" : null);
        PintarPlataformas(title.Platforms);
        ConfigurarEnlaces(title.IgdbPage, title.SteamPage);
        PrimaryButtonText = inBacklog ? "Planear en mi lista" : "Añadir a mi lista";
    }

    internal bool OpenEditor { get; private set; }
    internal GameKey? OpenGameKey { get; private set; }

    private async void AlAbrir(ContentDialog sender, ContentDialogOpenedEventArgs args)
    {
        var anchoContenido = Math.Clamp(XamlRoot.Size.Width - 120, 320, 640);
        Contenido.Width = anchoContenido;
        ImagenPrincipal.Height = Math.Clamp(anchoContenido * 9 / 16 * 0.85, 180, 310);
        // Alto fijo: el diálogo no crece a medida que llegan la descripción, las imágenes y las guías.
        Desplazamiento.Height = Controls.DialogSize.ScrollHeight(XamlRoot, 620, 180);

        SecciónGuías.Cargar(_guides, _title, _closed.Token);

        if (!_igdb.IsConfigured)
        {
            MostrarAviso("Conecta IGDB en Ajustes para ver la descripción, géneros y capturas del juego.");
            return;
        }

        CargandoPanel.Visibility = Visibility.Visible;
        Cargando.IsActive = true;
        var cancelación = _closed.Token;
        try
        {
            var detalles = await _igdb.GetBacklogDetailsAsync(_title.Id, cancelación);
            if (cancelación.IsCancellationRequested)
                return;

            Cargando.IsActive = false;
            CargandoPanel.Visibility = Visibility.Collapsed;
            if (detalles is null)
            {
                MostrarAviso("No se encontró información adicional en IGDB para este juego.");
                return;
            }

            AplicarDetalles(detalles, cancelación);
        }
        catch (Exception error) when (error is HttpRequestException or JsonException or IOException
            or OperationCanceledException or InvalidOperationException)
        {
            if (cancelación.IsCancellationRequested)
                return;

            Cargando.IsActive = false;
            CargandoPanel.Visibility = Visibility.Collapsed;
            Log.Info("backlog", $"No se pudo cargar la información del juego desde IGDB ({error.GetType().Name}).");
            MostrarAviso("No se pudo cargar la descripción y las imágenes desde IGDB.");
        }
    }

    private void AplicarDetalles(BacklogGameDetails detalles, CancellationToken cancelación)
    {
        if (detalles.CoverUrl is not null)
            Carátula.Url = detalles.CoverUrl;

        var lanzamiento = detalles.ReleaseDate is not null
            ? $"Lanzamiento · {FechaEditorial(detalles.ReleaseDate)}"
            : detalles.Year is not null ? $"Año · {detalles.Year}" : null;
        MostrarTexto(Lanzamiento, lanzamiento);
        MostrarTexto(Estudios, Campo("Desarrollo", detalles.Developers));
        MostrarTexto(Editores, Campo("Publicación", detalles.Publishers));
        PintarGéneros(detalles.Genres);

        if (detalles.Platforms.Length > 0)
            PintarPlataformas(detalles.Platforms);

        ConfigurarEnlaces(detalles.IgdbPage ?? _title.IgdbPage, detalles.SteamPage ?? _title.SteamPage);
        SecciónGuías.ActualizarConDetalles(detalles);

        _imágenes = detalles.Images;
        if (_imágenes.Length > 0)
        {
            _índiceImagen = 0;
            SecciónImágenes.Visibility = Visibility.Visible;
            NavegaciónImágenes.Visibility = Mostrar(_imágenes.Length > 1);
            TiraMiniaturas.Visibility = Mostrar(_imágenes.Length > 1);
            ConstruirMiniaturas();
            MostrarImagenActual();
        }

        if (!string.IsNullOrWhiteSpace(detalles.Summary))
        {
            Descripción.Text = detalles.Summary;
            SecciónDescripción.Visibility = Visibility.Visible;
            _ = TraducirDescripciónAsync(detalles.Summary, cancelación);
        }

        if (_imágenes.Length == 0 && string.IsNullOrWhiteSpace(detalles.Summary))
            MostrarAviso("IGDB no tiene descripción ni capturas registradas para este juego.");
    }

    private void PintarGéneros(string[] géneros)
    {
        ChipsGéneros.Children.Clear();
        if (géneros.Length == 0)
        {
            ChipsGéneros.Visibility = Visibility.Collapsed;
            return;
        }

        foreach (var género in géneros)
            ChipsGéneros.Children.Add(CrearChip(género));
        ChipsGéneros.Visibility = Visibility.Visible;
    }

    private void PintarPlataformas(string[] plataformas)
    {
        ChipsPlataformas.Children.Clear();
        if (plataformas.Length == 0)
        {
            ChipsPlataformas.Children.Add(CrearChip("Plataformas por confirmar"));
            return;
        }

        foreach (var plataforma in plataformas)
            ChipsPlataformas.Children.Add(CrearChip(plataforma));
    }

    private Border CrearChip(string texto) => new()
    {
        Style = (Style)Resources["ChipMetadato"],
        Child = new TextBlock
        {
            Text = texto,
            Style = (Style)Resources["TextoChipMetadato"],
        },
    };

    private void ConstruirMiniaturas()
    {
        Miniaturas.Children.Clear();
        _marcosMiniaturas.Clear();
        var estiloNormal = (Style)Resources["MarcoMiniaturaNormal"];
        for (var i = 0; i < _imágenes.Length; i++)
        {
            var índice = i;
            var marco = new Border
            {
                Style = estiloNormal,
                Child = new CoverImage { Width = 112, Height = 63, Url = _imágenes[i] },
            };
            var botón = new Button
            {
                Padding = new Thickness(0),
                CornerRadius = new CornerRadius(8),
                BorderThickness = new Thickness(0),
                Background = new SolidColorBrush(Microsoft.UI.Colors.Transparent),
                Content = marco,
            };
            AutomationProperties.SetName(botón, $"Ver captura {i + 1} de {_imágenes.Length}");
            botón.Click += (_, _) =>
            {
                _índiceImagen = índice;
                MostrarImagenActual();
            };

            _marcosMiniaturas.Add(marco);
            Miniaturas.Children.Add(botón);
        }
    }

    private async Task TraducirDescripciónAsync(string original, CancellationToken cancelación)
    {
        try
        {
            var traducido = await _translator.GetSpanishAsync(original, cancelación);
            if (!cancelación.IsCancellationRequested && !string.IsNullOrWhiteSpace(traducido)
                && !string.Equals(traducido.Trim(), original.Trim(), StringComparison.Ordinal))
            {
                Descripción.Text = traducido;
                PíldoraTraducida.Visibility = Visibility.Visible;
            }
        }
        catch (Exception error) when (error is HttpRequestException or JsonException or IOException
            or CoreException or OperationCanceledException)
        {
            // Se conserva la descripción original si la traducción no está disponible.
        }
    }

    private void MostrarImagenActual()
    {
        if (_imágenes.Length == 0)
            return;

        ImagenPrincipal.Url = _imágenes[_índiceImagen];
        ContadorImágenes.Text = $"{_índiceImagen + 1} / {_imágenes.Length}";

        var activa = (Style)Resources["MarcoMiniaturaActiva"];
        var normal = (Style)Resources["MarcoMiniaturaNormal"];
        for (var i = 0; i < _marcosMiniaturas.Count; i++)
            _marcosMiniaturas[i].Style = i == _índiceImagen ? activa : normal;
    }

    private void AvanzarImagen(int paso)
    {
        if (_imágenes.Length <= 1)
            return;

        _índiceImagen = (_índiceImagen + paso + _imágenes.Length) % _imágenes.Length;
        MostrarImagenActual();
    }

    private void AlImagenAnterior(object sender, RoutedEventArgs args) => AvanzarImagen(-1);
    private void AlImagenSiguiente(object sender, RoutedEventArgs args) => AvanzarImagen(1);

    private void AlPulsarTecla(object sender, KeyRoutedEventArgs args)
    {
        if (SecciónGuías.IsEditingLink || args.OriginalSource is TextBox)
            return;
        if (_imágenes.Length <= 1 || args.Key is not (VirtualKey.Left or VirtualKey.Right))
            return;

        AvanzarImagen(args.Key == VirtualKey.Left ? -1 : 1);
        args.Handled = true;
    }

    private void AlPlanear(ContentDialog sender, ContentDialogButtonClickEventArgs args) => OpenEditor = true;

    private void AlAbrirEnBiblioteca(object sender, RoutedEventArgs args)
    {
        if (_tracked is null)
            return;
        OpenGameKey = _tracked.Key;
        Hide();
    }

    private async void AlAbrirIgdb(object sender, RoutedEventArgs args)
    {
        if (_igdbUri is not null)
            await Launcher.LaunchUriAsync(_igdbUri);
    }

    private async void AlAbrirSteam(object sender, RoutedEventArgs args)
    {
        if (_steamUri is not null)
            await Launcher.LaunchUriAsync(_steamUri);
    }

    private void AlCerrar(ContentDialog sender, ContentDialogClosedEventArgs args)
    {
        SecciónGuías.Cancelar();
        _closed.Cancel();
        _closed.Dispose();
    }

    private void ConfigurarEnlaces(Uri? igdb, Uri? steam)
    {
        _igdbUri = igdb;
        _steamUri = steam;
        BotónBiblioteca.Visibility = Mostrar(_tracked is not null);
        FichaIgdb.Visibility = Mostrar(igdb is not null);
        FichaSteam.Visibility = Mostrar(steam is not null);
        Enlaces.Visibility = Mostrar(_tracked is not null || igdb is not null || steam is not null);
    }

    private void MostrarAviso(string texto)
    {
        EstadoAviso.Message = texto;
        EstadoAviso.IsOpen = true;
    }

    private static void MostrarTexto(TextBlock control, string? texto)
    {
        control.Text = texto ?? "";
        control.Visibility = Mostrar(!string.IsNullOrWhiteSpace(texto));
    }

    private static string? Campo(string nombre, IReadOnlyList<string> valores) =>
        valores.Count == 0 ? null : $"{nombre} · {string.Join(", ", valores)}";

    private static string FechaEditorial(string fecha) =>
        DateOnly.TryParseExact(fecha, "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out var día)
            ? día.ToString("d/M/yyyy", CultureInfo.InvariantCulture) : fecha;

    private static Visibility Mostrar(bool value) => value ? Visibility.Visible : Visibility.Collapsed;
}
