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

    private BitmapImage? _imagen;
    private bool _respaldo;
    private int _anchoEnPíxeles;

    public CoverImage()
    {
        InitializeComponent();
        Loaded += (_, _) => ActualizarTamaño();
        SizeChanged += (_, _) => ActualizarTamaño();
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
    public event EventHandler? ImageUnavailable;

    public Stretch ImageStretch
    {
        get => (Stretch)GetValue(ImageStretchProperty);
        set => SetValue(ImageStretchProperty, value);
    }

    private static void AlCambiarUrl(DependencyObject objeto, DependencyPropertyChangedEventArgs args) =>
        ((CoverImage)objeto).Cargar();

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
        _respaldo = false;
        MostrarMarcador();
        if (_anchoEnPíxeles > 0 && !IntentarCargar(Url))
            CargarRespaldo();
    }

    private bool IntentarCargar(string? url)
    {
        if (!Uri.TryCreate(url, UriKind.Absolute, out var uri) || uri.Scheme is not ("http" or "https"))
            return false;

        var imagen = new BitmapImage { DecodePixelWidth = _anchoEnPíxeles };
        imagen.ImageOpened += AlAbrirImagen;
        imagen.ImageFailed += AlFallarImagen;
        _imagen = imagen;
        Imagen.Source = imagen;
        imagen.UriSource = uri;
        return true;
    }

    private void CargarRespaldo()
    {
        if (_respaldo || FallbackUrl == Url)
        {
            ImageUnavailable?.Invoke(this, EventArgs.Empty);
            return;
        }

        _respaldo = true;
        if (!IntentarCargar(FallbackUrl))
            ImageUnavailable?.Invoke(this, EventArgs.Empty);
    }

    private void MostrarMarcador()
    {
        if (_imagen is { } anterior)
        {
            anterior.ImageOpened -= AlAbrirImagen;
            anterior.ImageFailed -= AlFallarImagen;
        }
        _imagen = null;
        Imagen.Source = null;
        Imagen.Opacity = 0;
        Marcador.Visibility = ShowPlaceholder ? Visibility.Visible : Visibility.Collapsed;
    }

    private void AlAbrirImagen(object sender, RoutedEventArgs args)
    {
        if (sender is BitmapImage imagen && imagen == _imagen)
        {
            Imagen.Opacity = 1;
            Marcador.Visibility = Visibility.Collapsed;
        }
    }

    private void AlFallarImagen(object sender, ExceptionRoutedEventArgs args)
    {
        if (sender is not BitmapImage imagen || imagen != _imagen)
            return;

        MostrarMarcador();
        CargarRespaldo();
    }
}
