using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Presentation.Stats;
using Microsoft.UI;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Windows.UI;

namespace Logros.App.Controls;

/// <summary>
/// Barra de progreso horizontal con color de plataforma y efecto tornasol animado (<see cref="ChromeShine"/>)
/// cuando alcanza el estado completado al 100 %.
/// </summary>
public sealed class FoilProgressBar : Grid
{
    public static readonly DependencyProperty PercentProperty =
        DependencyProperty.Register(nameof(Percent), typeof(double), typeof(FoilProgressBar),
            new PropertyMetadata(0d, AlCambiar));

    public static readonly DependencyProperty PlatformProperty =
        DependencyProperty.Register(nameof(Platform), typeof(Platform), typeof(FoilProgressBar),
            new PropertyMetadata(Platform.Steam, AlCambiar));

    public static readonly DependencyProperty IsCompletedProperty =
        DependencyProperty.Register(nameof(IsCompleted), typeof(bool), typeof(FoilProgressBar),
            new PropertyMetadata(false, AlCambiar));

    public static readonly DependencyProperty BarHeightProperty =
        DependencyProperty.Register(nameof(BarHeight), typeof(double), typeof(FoilProgressBar),
            new PropertyMetadata(4d, AlCambiar));

    private readonly SolidColorBrush _pincelPlataforma = new();
    private readonly SolidColorBrush _pincelPista = new();
    private readonly Border _pista;
    private readonly Border _relleno;
    private readonly ColumnDefinition _colGanado = new();
    private readonly ColumnDefinition _colPendiente = new();

    public FoilProgressBar()
    {
        Background = new SolidColorBrush(Colors.Transparent);
        VerticalAlignment = VerticalAlignment.Center;
        AutomationProperties.SetAccessibilityView(this, AccessibilityView.Raw);

        _relleno = new Border
        {
            HorizontalAlignment = HorizontalAlignment.Stretch,
            VerticalAlignment = VerticalAlignment.Stretch,
            Visibility = Visibility.Collapsed,
        };

        var interior = new Grid();
        interior.ColumnDefinitions.Add(_colGanado);
        interior.ColumnDefinitions.Add(_colPendiente);
        interior.Children.Add(_relleno);

        _pista = new Border
        {
            VerticalAlignment = VerticalAlignment.Center,
            Child = interior,
        };
        Children.Add(_pista);

        ActualThemeChanged += (_, _) => AplicarColores();
        Actualizar();
    }

    public double Percent
    {
        get => (double)GetValue(PercentProperty);
        set => SetValue(PercentProperty, value);
    }

    public Platform Platform
    {
        get => (Platform)GetValue(PlatformProperty);
        set => SetValue(PlatformProperty, value);
    }

    public bool IsCompleted
    {
        get => (bool)GetValue(IsCompletedProperty);
        set => SetValue(IsCompletedProperty, value);
    }

    public double BarHeight
    {
        get => (double)GetValue(BarHeightProperty);
        set => SetValue(BarHeightProperty, value);
    }

    private static void AlCambiar(DependencyObject objeto, DependencyPropertyChangedEventArgs args) =>
        ((FoilProgressBar)objeto).Actualizar();

    private void Actualizar()
    {
        var alto = Math.Max(2d, BarHeight);
        var radio = new CornerRadius(alto / 2d);
        Height = alto;
        _pista.Height = alto;
        _pista.CornerRadius = radio;
        _relleno.CornerRadius = radio;

        var pct = double.IsFinite(Percent) ? Math.Clamp(Percent, 0d, 100d) : 0d;
        var mostrarRelleno = IsCompleted || pct > 0d;
        var ganado = IsCompleted ? 100d : pct;
        _colGanado.Width = new GridLength(ganado, GridUnitType.Star);
        _colPendiente.Width = new GridLength(Math.Max(0d, 100d - ganado), GridUnitType.Star);
        _relleno.Visibility = mostrarRelleno ? Visibility.Visible : Visibility.Collapsed;

        AplicarColores();
    }

    private void AplicarColores()
    {
        var oscuro = ActualTheme == ElementTheme.Dark;
        _pincelPlataforma.Color = ThemeApplier.ColorArgb(StatsFormat.PlatformColor(Platform, oscuro));
        _pincelPista.Color = oscuro
            ? Color.FromArgb(0x30, 0xFF, 0xFF, 0xFF)
            : Color.FromArgb(0x22, 0x00, 0x00, 0x00);
        _pista.Background = _pincelPista;

        if (IsCompleted)
        {
            _relleno.Background = null;
            ChromeShine.SetKind(_relleno, "Fill");
        }
        else
        {
            ChromeShine.SetKind(_relleno, null);
            _relleno.Background = _pincelPlataforma;
        }
    }
}
