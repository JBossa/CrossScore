// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/components/ProgressRing.kt.
using Logros.Presentation.Sync;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Windows.Foundation;

namespace Logros.App.Controls;

public sealed partial class ProgressRing : UserControl
{
    public static readonly DependencyProperty PercentProperty =
        DependencyProperty.Register(nameof(Percent), typeof(double), typeof(ProgressRing),
            new PropertyMetadata(double.NaN, AlCambiarPorcentaje));

    public ProgressRing()
    {
        InitializeComponent();
        Dibujar();
    }

    public double Percent
    {
        get => (double)GetValue(PercentProperty);
        set => SetValue(PercentProperty, value);
    }

    private static void AlCambiarPorcentaje(DependencyObject objeto, DependencyPropertyChangedEventArgs args) =>
        ((ProgressRing)objeto).Dibujar();

    private void Dibujar()
    {
        var valor = double.IsFinite(Percent) ? Math.Clamp(Percent, 0, 100) : (double?)null;
        Etiqueta.Text = SyncTexts.PercentLabel(valor);
        Completo.Visibility = valor == 100 ? Visibility.Visible : Visibility.Collapsed;
        Arco.Data = null;
        if (valor is not (> 0 and < 100))
            return;

        const double centro = 36;
        const double radio = 30.5;
        var ángulo = valor.Value / 100 * Math.Tau;
        var figura = new PathFigure { StartPoint = new Point(centro, centro - radio) };
        figura.Segments.Add(new ArcSegment
        {
            Point = new Point(centro + radio * Math.Sin(ángulo), centro - radio * Math.Cos(ángulo)),
            Size = new Size(radio, radio),
            IsLargeArc = valor > 50,
            SweepDirection = SweepDirection.Clockwise,
        });
        Arco.Data = new PathGeometry { Figures = { figura } };
    }
}
