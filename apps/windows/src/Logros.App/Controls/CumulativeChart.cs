// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/ProgressChart.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/stats/parts/{CumulativeLineChart,PsnTimelineCard}.kt.
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using Windows.Foundation;
using static System.FormattableString;

namespace Logros.App.Controls;

public sealed class CumulativeChart : UserControl
{
    private readonly Canvas _lienzo = new();
    private IReadOnlyList<ChartPoint> _puntos = [];
    private int _máximo;
    private int _mínimo;

    public CumulativeChart()
    {
        Content = _lienzo;
        _lienzo.SizeChanged += (_, _) => Dibujar();
        ActualThemeChanged += (_, _) => DispatcherQueue.TryEnqueue(Dibujar);
    }

    public void SetPoints(IReadOnlyList<ChartPoint> puntos, int máximo)
    {
        var descripción = puntos.Count == 1 ? "1 logro con fecha" : Invariant($"{puntos.Count} logros con fecha");
        SetSeries(puntos, 0, máximo, descripción);
    }

    internal void SetSeries(IReadOnlyList<ChartPoint> puntos, int mínimo, int máximo, string descripción)
    {
        AutomationProperties.SetName(this, descripción);
        if (_mínimo == mínimo && _máximo == máximo && _puntos.SequenceEqual(puntos))
            return;

        _puntos = puntos;
        _mínimo = mínimo;
        _máximo = máximo;
        Dibujar();
    }

    private void Dibujar()
    {
        _lienzo.Children.Clear();
        const double izquierda = 42;
        const double arriba = 8;
        var ancho = _lienzo.ActualWidth - izquierda - 8;
        var alto = _lienzo.ActualHeight - 2 * arriba;
        if (_puntos.Count == 0 || ancho <= 0 || alto <= 0)
            return;

        var máximo = Math.Max(_mínimo + 1, Math.Max(_puntos.Max(p => p.Cumulative), _máximo));
        var medio = _mínimo + (máximo - _mínimo) / 2;
        Guía(_mínimo, false);
        if (medio > _mínimo)
            Guía(medio, true);
        Guía(máximo, true);
        _lienzo.Children.Add(new Line
        {
            X1 = izquierda, X2 = izquierda, Y1 = arriba, Y2 = arriba + alto,
            Stroke = BorderBrush, StrokeThickness = 1,
        });

        var inicio = _puntos[0].AtMs;
        var tramo = _puntos[^1].AtMs - inicio;
        var polilínea = new Polyline
        {
            Stroke = Foreground,
            StrokeThickness = 2,
            StrokeLineJoin = PenLineJoin.Round,
        };
        for (var i = 0; i < _puntos.Count; i++)
        {
            var punto = _puntos[i];
            var x = _puntos.Count == 1 ? 0.5
                : tramo > 0 ? (punto.AtMs - inicio) / (double)tramo
                : i / (double)(_puntos.Count - 1);
            polilínea.Points.Add(new Point(izquierda + x * ancho, Altura(punto.Cumulative)));
        }

        if (_puntos.Count > 1)
            _lienzo.Children.Add(polilínea);

        var final = polilínea.Points[^1];
        var marcador = new Ellipse { Width = 8, Height = 8, Fill = Foreground };
        Canvas.SetLeft(marcador, final.X - 4);
        Canvas.SetTop(marcador, final.Y - 4);
        _lienzo.Children.Add(marcador);

        double Altura(int acumulado) => arriba + (1 - (acumulado - _mínimo) / (double)(máximo - _mínimo)) * alto;

        void Guía(int valor, bool punteada)
        {
            var y = Altura(valor);
            var línea = new Line
            {
                X1 = izquierda, X2 = izquierda + ancho, Y1 = y, Y2 = y,
                Stroke = BorderBrush, StrokeThickness = 1,
            };
            if (punteada)
                línea.StrokeDashArray = [5, 5];
            _lienzo.Children.Add(línea);

            var etiqueta = new TextBlock
            {
                Width = izquierda - 6, TextAlignment = TextAlignment.Right,
                Text = Format.FormatThousands(valor), FontSize = 11, Opacity = 0.75,
            };
            Canvas.SetTop(etiqueta, y - 8);
            _lienzo.Children.Add(etiqueta);
        }
    }
}
