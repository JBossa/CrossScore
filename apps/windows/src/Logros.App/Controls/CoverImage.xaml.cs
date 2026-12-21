// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/design/CoverCard.kt.
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;

namespace Logros.App.Controls;

public sealed partial class CoverImage : UserControl
{
    public static readonly DependencyProperty UrlProperty =
        DependencyProperty.Register(nameof(Url), typeof(string), typeof(CoverImage), new PropertyMetadata(null, AlCambiarUrl));

    public static readonly DependencyProperty FallbackUrlProperty =
        DependencyProperty.Register(nameof(FallbackUrl), typeof(string), typeof(CoverImage), new PropertyMetadata(null, AlCambiarUrl));

    public static readonly DependencyProperty ImageStretchProperty =
        DependencyProperty.Register(nameof(ImageStretch), typeof(Stretch), typeof(CoverImage),
            new PropertyMetadata(Stretch.UniformToFill));

    public static readonly DependencyProperty IsCompletedProperty =
        DependencyProperty.Register(nameof(IsCompleted), typeof(bool), typeof(CoverImage), new PropertyMetadata(false));

    public static readonly DependencyProperty SealSizeProperty =
        DependencyProperty.Register(nameof(SealSize), typeof(double), typeof(CoverImage), new PropertyMetadata(36.0));

    private BitmapImage? _imagen;
    private Uri[] _orígenes = [];
    private int _siguienteOrigen;
    private int _anchoEnPíxeles;

    public CoverImage()
    {
        InitializeComponent();
        Loaded += (_, _) =>
        {
            ActualizarTamaño();
            MostrarSiDecodificada();
        };
        SizeChanged += (_, _) =>
        {
            ActualizarTamaño();
            // Un tercio del ancho, entre 20 y 36 px: en la miniatura de 56 px de la lista no tapa media portada.
            SealSize = Math.Clamp(ActualWidth / 3, 20, 36);
        };
        Imagen.ImageOpened += (_, _) => MostrarSiDecodificada();
    }

    public string? Url
    {
        get => (string?)GetValue(UrlProperty);
        set => SetValue(UrlProperty, value);
    }

    public string? FallbackUrl
    {
        get => (string?)GetValue(FallbackUrlProperty);
        set => SetValue(FallbackUrlProperty, value);
    }

    public bool ShowPlaceholder { get; set; } = true;
    internal ImageSource? LoadedSource => Imagen.Opacity == 1 ? Imagen.Source : null;
    internal event EventHandler? ImageAvailable;
    public event EventHandler? ImageUnavailable;

    public Stretch ImageStretch
    {
        get => (Stretch)GetValue(ImageStretchProperty);
        set => SetValue(ImageStretchProperty, value);
    }

    public bool IsCompleted
    {
        get => (bool)GetValue(IsCompletedProperty);
        set => SetValue(IsCompletedProperty, value);
    }

    public double SealSize
    {
        get => (double)GetValue(SealSizeProperty);
        private set => SetValue(SealSizeProperty, value);
    }

    private static void AlCambiarUrl(DependencyObject objeto, DependencyPropertyChangedEventArgs args) =>
        ((CoverImage)objeto).CargarPropiedades();

    private void CargarPropiedades() => SetSources(Url, FallbackUrl);

    internal bool SetSources(params string?[] urls)
    {
        var orígenes = urls.Select(url =>
                Uri.TryCreate(url, UriKind.Absolute, out var uri) && uri.Scheme is "http" or "https" ? uri : null)
            .OfType<Uri>().Distinct().ToArray();
        if (!_orígenes.SequenceEqual(orígenes))
        {
            var conservar = _imagen is not null && _siguienteOrigen <= orígenes.Length &&
                _orígenes.AsSpan(0, _siguienteOrigen).SequenceEqual(orígenes.AsSpan(0, _siguienteOrigen));
            _orígenes = orígenes;
            if (!conservar)
                Cargar();
        }
        return orígenes.Length > 0;
    }

    private void ActualizarTamaño()
    {
        if (XamlRoot is null || ActualWidth <= 0)
            return;

        var ancho = (int)Math.Ceiling(ActualWidth * XamlRoot.RasterizationScale);
        if (ancho == _anchoEnPíxeles)
            return;

        _anchoEnPíxeles = ancho;
        if (_imagen is { } imagen)
            imagen.DecodePixelWidth = ancho;
        else
            Cargar();
    }

    private void Cargar()
    {
        _siguienteOrigen = 0;
        MostrarMarcador();
        if (_anchoEnPíxeles > 0)
            CargarSiguiente();
    }

    private void CargarSiguiente()
    {
        if (_siguienteOrigen >= _orígenes.Length)
        {
            ImageUnavailable?.Invoke(this, EventArgs.Empty);
            return;
        }

        var uri = _orígenes[_siguienteOrigen++];
        var imagen = new BitmapImage { DecodePixelWidth = _anchoEnPíxeles };
        _imagen = imagen;
        if (ScreenshotCache.TryGet(uri, out var datos) && datos is not null)
            _ = CargarCapturaAsync(imagen, uri, datos);
        else
            CargarUri(imagen, uri);
    }

    private void CargarUri(BitmapImage imagen, Uri uri)
    {
        imagen.ImageFailed += AlFallarImagen;
        Imagen.Source = imagen;
        imagen.UriSource = uri;
        MostrarSiDecodificada();
    }

    private async Task CargarCapturaAsync(BitmapImage imagen, Uri uri, byte[] datos)
    {
        try
        {
            using var stream = new MemoryStream(datos, writable: false).AsRandomAccessStream();
            await imagen.SetSourceAsync(stream);
            if (imagen == _imagen)
            {
                Imagen.Source = imagen;
                MostrarImagen();
            }
        }
        catch (Exception error) when (error is IOException or ArgumentException or System.Runtime.InteropServices.COMException)
        {
            ScreenshotCache.Remove(uri);
            if (imagen == _imagen)
                CargarUri(imagen, uri);
        }
    }

    private void MostrarMarcador()
    {
        if (_imagen is { } anterior)
            anterior.ImageFailed -= AlFallarImagen;
        _imagen = null;
        Imagen.Source = null;
        Imagen.Opacity = 0;
        Marcador.Visibility = ShowPlaceholder ? Visibility.Visible : Visibility.Collapsed;
    }

    private void MostrarSiDecodificada()
    {
        // Una imagen en caché puede tener dimensiones antes de que se cargue el encabezado.
        if (_imagen is { PixelWidth: > 0, PixelHeight: > 0 } imagen && Imagen.Source == imagen)
            MostrarImagen();
    }

    private void MostrarImagen()
    {
        if (Imagen.Opacity == 1)
            return;
        Imagen.Opacity = 1;
        Marcador.Visibility = Visibility.Collapsed;
        ImageAvailable?.Invoke(this, EventArgs.Empty);
    }

    private void AlFallarImagen(object sender, ExceptionRoutedEventArgs args)
    {
        if (sender is not BitmapImage imagen || imagen != _imagen)
            return;

        MostrarMarcador();
        CargarSiguiente();
    }
}
