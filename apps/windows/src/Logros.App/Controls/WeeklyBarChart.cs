// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/home/parts/ActivityChart.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/home/parts/ProgressCard.kt.
using Logros.Presentation.Common;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using static System.FormattableString;

namespace Logros.App.Controls;

public sealed class WeeklyBarChart : UserControl
{
    private readonly Canvas _lienzo = new();
    private readonly TextBlock _resumen = new();
    private readonly List<Rectangle> _barras = [];
    private IReadOnlyList<int> _semanas = [];
    private int? _seleccionada;

    public WeeklyBarChart()
    {
        var cuadrícula = new Grid { RowSpacing = 4 };
        cuadrícula.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        cuadrícula.RowDefinitions.Add(new RowDefinition());
        cuadrícula.Children.Add(_resumen);
        Grid.SetRow(_lienzo, 1);
        cuadrícula.Children.Add(_lienzo);
        Content = cuadrícula;
        AutomationProperties.SetName(this, "Actividad (12 semanas)");
        _lienzo.SizeChanged += (_, _) => Dibujar();
        ActualThemeChanged += (_, _) => DispatcherQueue.TryEnqueue(Dibujar);
    }

    public void SetCounts(IReadOnlyList<int> semanas)
    {
        if (_semanas.SequenceEqual(semanas))
            return;

        _semanas = semanas;
        _seleccionada = null;
        Dibujar();
    }

    private void Dibujar()
    {
        _lienzo.Children.Clear();
        _barras.Clear();
        var ancho = _lienzo.ActualWidth - 36;
        var alto = _lienzo.ActualHeight - 28;
        if (ancho <= 0 || alto <= 0 || _semanas.Count == 0)
            return;

        const double arriba = 8;
        var máximo = _semanas.Max();
        var escala = Math.Max(1, máximo);
        var promedio = _semanas.Average();
        Guía(arriba, ancho, BorderBrush);
        Guía(arriba + alto, ancho, BorderBrush);
        if (promedio > 0)
            Guía(arriba + alto * (1 - promedio / escala), ancho, Foreground, punteada: true);

        var paso = ancho / _semanas.Count;
        for (var i = 0; i < _semanas.Count; i++)
        {
            var índice = i;
            var cantidad = _semanas[i];
            var barra = new Rectangle
            {
                Width = paso * 0.44,
                Height = Math.Max(3, cantidad * alto / escala),
                RadiusX = 2,
                RadiusY = 2,
                Fill = cantidad == 0 ? BorderBrush : Foreground,
                VerticalAlignment = VerticalAlignment.Bottom,
            };
            _barras.Add(barra);

            var botón = new Button
            {
                Width = paso,
                Height = alto,
                MinWidth = 0,
                MinHeight = 0,
                Padding = new Thickness(0),
                BorderThickness = new Thickness(0),
                Background = new SolidColorBrush(Microsoft.UI.Colors.Transparent),
                VerticalContentAlignment = VerticalAlignment.Bottom,
                HorizontalContentAlignment = HorizontalAlignment.Center,
                Content = barra,
            };
            var etiqueta = EtiquetaSemanal(i);
            AutomationProperties.SetName(botón, etiqueta);
            ToolTipService.SetToolTip(botón, etiqueta);
            botón.Click += (_, _) =>
            {
                _seleccionada = _seleccionada == índice ? null : índice;
                ActualizarSelección();
            };
            Añadir(botón, i * paso, arriba);
        }

        Etiqueta(máximo > 0 ? Format.FormatThousands(máximo) : "—", ancho + 6, 0);
        Etiqueta("0", ancho + 6, arriba + alto - 8);
        if (_semanas.Count >= 3)
        {
            Etiqueta(Invariant($"-{_semanas.Count - 1}s"), 0, arriba + alto + 2);
            Etiqueta(Invariant($"-{_semanas.Count / 2}s"), ancho / 2, arriba + alto + 2);
            Etiqueta("Actual", Math.Max(0, ancho - 35), arriba + alto + 2);
        }

        ActualizarSelección();
    }

    private void ActualizarSelección()
    {
        for (var i = 0; i < _barras.Count; i++)
        {
            _barras[i].Opacity = _semanas[i] == 0 ? 0.5
                : i == (_seleccionada ?? _barras.Count - 1) ? 1
                : _seleccionada.HasValue ? 0.32 : 0.55;
        }

        var promedio = Format.FormatOneDecimal(_semanas.Average());
        if (promedio.EndsWith(",0", StringComparison.Ordinal))
            promedio = promedio[..^2];
        _resumen.Text = _seleccionada is int índice
            ? EtiquetaSemanal(índice)
            : Invariant($"{_semanas.Sum()} · med {promedio}/sem");
    }

    private string EtiquetaSemanal(int índice)
    {
        var hace = _semanas.Count - 1 - índice;
        var semana = hace switch
        {
            0 => "Esta sem.",
            1 => "Hace 1 sem.",
            _ => Invariant($"Hace {hace} sem."),
        };
        var cantidad = _semanas[índice];
        var logros = cantidad == 1 ? "1 logro" : $"{Format.FormatThousands(cantidad)} logros";
        return $"{logros} · {semana}";
    }

    private void Guía(double y, double ancho, Brush pincel, bool punteada = false)
    {
        var línea = new Line { X2 = ancho, Stroke = pincel, Opacity = 0.5, StrokeThickness = 1 };
        if (punteada)
            línea.StrokeDashArray = [5, 5];
        Añadir(línea, 0, y);
    }

    private void Etiqueta(string texto, double x, double y) =>
        Añadir(new TextBlock { Text = texto, FontSize = 11, Opacity = 0.75 }, x, y);

    private void Añadir(UIElement elemento, double x, double y)
    {
        Canvas.SetLeft(elemento, x);
        Canvas.SetTop(elemento, y);
        _lienzo.Children.Add(elemento);
    }
}
