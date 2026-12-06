using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Presentation.Games;
using Logros.Presentation.Stats;
using Microsoft.UI;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Windows.UI;
using static System.FormattableString;

namespace Logros.App.Controls;

public sealed class SubsetProgressBar : Grid
{
    public static readonly DependencyProperty SegmentsProperty =
        DependencyProperty.Register(nameof(Segments), typeof(GameProgressBarUi), typeof(SubsetProgressBar),
            new PropertyMetadata(null, AlCambiar));

    public static readonly DependencyProperty PlatformProperty =
        DependencyProperty.Register(nameof(Platform), typeof(Platform), typeof(SubsetProgressBar),
            new PropertyMetadata(Platform.Steam, AlCambiar));

    private readonly SolidColorBrush _pincelBase = new();
    private readonly SolidColorBrush _pincelPistaBase = new();
    private readonly SolidColorBrush _pincelSubsets = new();
    private readonly SolidColorBrush _pincelPistaSubsets = new();
    private readonly SolidColorBrush _pincelMarcador = new();

    private readonly List<SegmentoVisual> _segmentos = [];
    private readonly List<ColumnDefinition> _columnasSeparadoras = [];

    public SubsetProgressBar()
    {
        Height = 10;
        Background = new SolidColorBrush(Colors.Transparent);
        ActualThemeChanged += (_, _) => AplicarColores();
        Actualizar();
    }

    public GameProgressBarUi? Segments
    {
        get => (GameProgressBarUi?)GetValue(SegmentsProperty);
        set => SetValue(SegmentsProperty, value);
    }

    public Platform Platform
    {
        get => (Platform)GetValue(PlatformProperty);
        set => SetValue(PlatformProperty, value);
    }

    private static void AlCambiar(DependencyObject objeto, DependencyPropertyChangedEventArgs args) =>
        ((SubsetProgressBar)objeto).Actualizar();

    private void Actualizar()
    {
        AplicarColores();
        if (Segments is not { Total: > 0, Segments.Count: > 0 } datos)
        {
            Visibility = Visibility.Collapsed;
            ToolTipService.SetToolTip(this, null);
            AutomationProperties.SetName(this, "");
            return;
        }

        Visibility = Visibility.Visible;
        var cantidad = datos.Segments.Count;
        AsegurarEstructura(cantidad);

        var anchoSeparador = cantidad <= 6 ? 7 : 5;
        var anchoMínimo = cantidad == 1 ? 0 : (cantidad <= 6 ? 8 : 3);
        foreach (var separador in _columnasSeparadoras)
            separador.Width = new GridLength(anchoSeparador);

        for (var i = 0; i < cantidad; i++)
        {
            var segmento = datos.Segments[i];
            var visual = _segmentos[i];
            visual.Columna.Width = new GridLength(Math.Max(1, segmento.Total), GridUnitType.Star);
            visual.Columna.MinWidth = anchoMínimo;
            visual.Pista.Background = segmento.IsBase ? _pincelPistaBase : _pincelPistaSubsets;
            visual.Relleno.Background = segmento.IsBase ? _pincelBase : _pincelSubsets;

            var total = Math.Max(1, segmento.Total);
            var ganados = Math.Clamp(segmento.Earned, 0, total);
            visual.ColGanado.Width = new GridLength(ganados, GridUnitType.Star);
            visual.ColPendiente.Width = new GridLength(total - ganados, GridUnitType.Star);
            visual.Relleno.Visibility = ganados > 0 ? Visibility.Visible : Visibility.Collapsed;
        }

        var desglose = datos.BreakdownTooltip;
        ToolTipService.SetToolTip(this, desglose);
        AutomationProperties.SetName(this, desglose ?? Invariant($"Progreso {datos.TotalEarned} de {datos.Total}"));
    }

    private void AsegurarEstructura(int cantidad)
    {
        if (_segmentos.Count == cantidad)
            return;

        Children.Clear();
        ColumnDefinitions.Clear();
        _segmentos.Clear();
        _columnasSeparadoras.Clear();

        for (var i = 0; i < cantidad; i++)
        {
            var colSegmento = new ColumnDefinition();
            ColumnDefinitions.Add(colSegmento);

            var colGanado = new ColumnDefinition();
            var colPendiente = new ColumnDefinition();
            var relleno = new Border
            {
                CornerRadius = new CornerRadius(2),
                Visibility = Visibility.Collapsed,
            };
            var interior = new Grid();
            interior.ColumnDefinitions.Add(colGanado);
            interior.ColumnDefinitions.Add(colPendiente);
            interior.Children.Add(relleno);

            var pista = new Border
            {
                Height = 4,
                CornerRadius = new CornerRadius(2),
                VerticalAlignment = VerticalAlignment.Center,
                Child = interior,
            };
            SetColumn(pista, ColumnDefinitions.Count - 1);
            Children.Add(pista);
            _segmentos.Add(new(colSegmento, pista, relleno, colGanado, colPendiente));

            if (i < cantidad - 1)
            {
                var colSeparador = new ColumnDefinition();
                ColumnDefinitions.Add(colSeparador);
                _columnasSeparadoras.Add(colSeparador);

                var marcador = new Border
                {
                    Width = 2,
                    Height = 10,
                    CornerRadius = new CornerRadius(1),
                    HorizontalAlignment = HorizontalAlignment.Center,
                    VerticalAlignment = VerticalAlignment.Center,
                    Background = _pincelMarcador,
                };
                SetColumn(marcador, ColumnDefinitions.Count - 1);
                Children.Add(marcador);
            }
        }
    }

    private void AplicarColores()
    {
        var oscuro = ActualTheme == ElementTheme.Dark;
        _pincelBase.Color = ThemeApplier.ColorArgb(StatsFormat.PlatformColor(Platform, oscuro));
        _pincelPistaBase.Color = oscuro
            ? Color.FromArgb(0x38, 0xFF, 0xFF, 0xFF)
            : Color.FromArgb(0x28, 0x00, 0x00, 0x00);

        var colorSubsets = Platform == Platform.RetroAchievements
            ? (oscuro ? Color.FromArgb(0xFF, 0x7B, 0xCB, 0xEE) : Color.FromArgb(0xFF, 0x17, 0x65, 0x82))
            : (oscuro ? Color.FromArgb(0xFF, 0xF0, 0xB8, 0x4D) : Color.FromArgb(0xFF, 0xB2, 0x76, 0x00));
        _pincelSubsets.Color = colorSubsets;
        _pincelPistaSubsets.Color = Color.FromArgb(oscuro ? (byte)0x42 : (byte)0x33,
            colorSubsets.R, colorSubsets.G, colorSubsets.B);
        _pincelMarcador.Color = oscuro
            ? Color.FromArgb(0xA6, 0xFF, 0xFF, 0xFF)
            : Color.FromArgb(0x8A, 0x00, 0x00, 0x00);
    }

    private sealed record SegmentoVisual(
        ColumnDefinition Columna,
        Border Pista,
        Border Relleno,
        ColumnDefinition ColGanado,
        ColumnDefinition ColPendiente);
}
