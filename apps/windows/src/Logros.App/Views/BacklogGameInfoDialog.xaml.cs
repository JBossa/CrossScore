using System.Globalization;
using System.Text.Json;
using Logros.App.Controls;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Games;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Windows.System;

namespace Logros.App.Views;

public sealed partial class BacklogGameInfoDialog : ContentDialog
{
    private readonly IgdbCatalog _igdb;
    private readonly GameDescriptionTranslator _translator;
    private readonly GameGuidesCatalog _guides;
    private readonly BacklogTitle _title;
    private readonly CancellationTokenSource _closed = new();
    private string[] _imágenes = [];
    private int _índiceImagen;

    internal BacklogGameInfoDialog(IgdbCatalog igdb, GameDescriptionTranslator translator, GameGuidesCatalog guides,
        BacklogTitle title, bool inBacklog)
    {
        InitializeComponent();
        _igdb = igdb;
        _translator = translator;
        _guides = guides;
        _title = title;

        Nombre.Text = title.Name;
        Carátula.Url = title.CoverUrl;
        MostrarTexto(Lanzamiento, title.Year is not null ? $"Año · {title.Year}" : null);
        Consolas.Text = title.PlatformsText;
        ConfigurarEnlaces(title.IgdbPage, title.SteamPage);
        PrimaryButtonText = inBacklog ? "Editar en mi lista" : "Añadir a mi lista";
    }

    internal bool OpenEditor { get; private set; }

    private async void AlAbrir(ContentDialog sender, ContentDialogOpenedEventArgs args)
    {
        var anchoContenido = Math.Clamp(XamlRoot.Size.Width - 120, 320, 624);
        Contenido.Width = anchoContenido;
        ImagenPrincipal.Height = Math.Clamp(anchoContenido * 9 / 16 * 0.85, 180, 310);
        // Alto fijo: el diálogo no crece a medida que llegan la descripción, las imágenes y las guías.
        Desplazamiento.Height = Controls.DialogSize.ScrollHeight(XamlRoot, 620, 180);

        SecciónGuías.Cargar(_guides, _title, _closed.Token);

        if (!_igdb.IsConfigured)
        {
            MostrarAviso("Conecta IGDB en Ajustes para ver la descripción y las imágenes del juego.");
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
        MostrarTexto(Géneros, Campo("Géneros", detalles.Genres));
        MostrarTexto(Estudios, Campo("Desarrollo", detalles.Developers));
        MostrarTexto(Editores, Campo("Publicación", detalles.Publishers));

        if (detalles.Platforms.Length > 0)
            Consolas.Text = detalles.PlatformsText;

        ConfigurarEnlaces(detalles.IgdbPage ?? _title.IgdbPage, detalles.SteamPage ?? _title.SteamPage);
        SecciónGuías.ActualizarConDetalles(detalles);

        _imágenes = detalles.Images;
        if (_imágenes.Length > 0)
        {
            _índiceImagen = 0;
            SecciónImágenes.Visibility = Visibility.Visible;
            NavegaciónImágenes.Visibility = Mostrar(_imágenes.Length > 1);
            TiraMiniaturas.Visibility = Mostrar(_imágenes.Length > 1);
            Miniaturas.ItemsSource = _imágenes;
            MostrarImagenActual();
        }

        if (!string.IsNullOrWhiteSpace(detalles.Summary))
        {
            Descripción.Text = detalles.Summary;
            SecciónDescripción.Visibility = Visibility.Visible;
            _ = TraducirDescripciónAsync(detalles.Summary, cancelación);
        }

        if (_imágenes.Length == 0 && string.IsNullOrWhiteSpace(detalles.Summary))
            MostrarAviso("IGDB no tiene descripción ni imágenes registradas para este juego.");
    }

    private async Task TraducirDescripciónAsync(string original, CancellationToken cancelación)
    {
        try
        {
            var traducido = await _translator.GetSpanishAsync(original, cancelación);
            if (!cancelación.IsCancellationRequested && !string.IsNullOrWhiteSpace(traducido))
                Descripción.Text = traducido;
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
        ContadorImágenes.Text = $"{_índiceImagen + 1} de {_imágenes.Length}";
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

    private void AlElegirMiniatura(object sender, RoutedEventArgs args)
    {
        if (sender is Button { Content: CoverImage { Url: string url } })
        {
            var índice = Array.IndexOf(_imágenes, url);
            if (índice >= 0)
            {
                _índiceImagen = índice;
                MostrarImagenActual();
            }
        }
    }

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

    private void AlCerrar(ContentDialog sender, ContentDialogClosedEventArgs args)
    {
        SecciónGuías.Cancelar();
        _closed.Cancel();
        _closed.Dispose();
    }

    private void ConfigurarEnlaces(Uri? igdb, Uri? steam)
    {
        FichaIgdb.NavigateUri = igdb;
        FichaIgdb.Visibility = Mostrar(igdb is not null);
        FichaSteam.NavigateUri = steam;
        FichaSteam.Visibility = Mostrar(steam is not null);
        Enlaces.Visibility = Mostrar(igdb is not null || steam is not null);
    }

    private void MostrarAviso(string texto)
    {
        EstadoAviso.Text = texto;
        EstadoAviso.Visibility = Visibility.Visible;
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
