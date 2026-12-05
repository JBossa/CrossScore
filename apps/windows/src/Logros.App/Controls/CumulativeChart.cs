// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/ProgressChart.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/stats/parts/{CumulativeLineChart,PsnTimelineCard}.kt.
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using Windows.Foundation;
using Windows.System;
using static System.FormattableString;

namespace Logros.App.Controls;

public sealed class CumulativeChart : UserControl
{
    private const double Izquierda = 42;
    private const double Arriba = 8;
    private const double Derecha = 8;
    private readonly Canvas _lienzo = new() { Background = new SolidColorBrush(Microsoft.UI.Colors.Transparent) };
    private readonly TextBlock _lectura = new() { FontSize = 12, TextTrimming = TextTrimming.CharacterEllipsis,
        Margin = new Thickness(Izquierda, 4, Derecha, 0) };
    private readonly Line _guía = new() { StrokeThickness = 1, StrokeDashArray = [3, 3], IsHitTestVisible = false };
    private readonly Ellipse _selección = new() { Width = 10, Height = 10, IsHitTestVisible = false };
    private IReadOnlyList<ChartPoint> _puntos = [];
    private Point[] _coordenadas = [];
    private Func<ChartPoint, string>? _describir;
    private int? _fijo;
    private int? _visible;
    private int _máximo;
    private int _mínimo;

    public CumulativeChart()
    {
        var contenido = new Grid();
        contenido.RowDefinitions.Add(new RowDefinition());
        contenido.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        contenido.Children.Add(_lienzo);
        contenido.Children.Add(_lectura);
        Grid.SetRow(_lectura, 1);
        Content = contenido;
        IsTabStop = true;
        AutomationProperties.SetHelpText(this, "Usa las flechas izquierda y derecha para consultar los datos de la gráfica.");
        AutomationProperties.SetLiveSetting(_lectura, AutomationLiveSetting.Polite);
        _lienzo.SizeChanged += (_, _) => Dibujar();
        AddHandler(PointerMovedEvent, new PointerEventHandler(AlMoverPuntero), handledEventsToo: true);
        PointerEntered += AlMoverPuntero;
        PointerExited += (_, _) => Mostrar(_fijo);
        AddHandler(TappedEvent, new TappedEventHandler(AlTocar), handledEventsToo: true);
        LostFocus += (_, _) => Mostrar(_fijo);
        KeyDown += AlPulsarTecla;
        RegisterPropertyChangedCallback(ForegroundProperty, (_, _) => Dibujar());
        ActualThemeChanged += (_, _) => DispatcherQueue.TryEnqueue(Dibujar);
    }

    public void SetPoints(IReadOnlyList<ChartPoint> puntos, int máximo)
    {
        var descripción = puntos.Count == 1 ? "1 logro con fecha" : Invariant($"{puntos.Count} logros con fecha");
        var inicio = puntos.Count > 0 ? puntos[0].AtMs : 0;
        SetSeries(puntos, 0, máximo, descripción, punto =>
        {
            var días = Math.Max(1, TimeSpan.FromMilliseconds(punto.AtMs - inicio).TotalDays);
            return $"{Format.FormatDate(punto.AtMs, TimeZoneInfo.Local)} · {Format.FormatThousands(punto.Cumulative)} desbloqueados · {Format.FormatOneDecimal(punto.Cumulative / días)} logros/día desde el primero";
        });
    }

    internal void SetSeries(IReadOnlyList<ChartPoint> puntos, int mínimo, int máximo, string descripción,
        Func<ChartPoint, string> describir)
    {
        AutomationProperties.SetName(this, descripción);
        if (_mínimo == mínimo && _máximo == máximo && _puntos.SequenceEqual(puntos))
            return;

        _puntos = puntos;
        _mínimo = mínimo;
        _máximo = máximo;
        _describir = describir;
        _fijo = _visible = null;
        Dibujar();
    }

    private void Dibujar()
    {
        _lienzo.Children.Clear();
        _coordenadas = [];
        var ancho = _lienzo.ActualWidth - Izquierda - Derecha;
        var alto = _lienzo.ActualHeight - 2 * Arriba;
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
            X1 = Izquierda, X2 = Izquierda, Y1 = Arriba, Y2 = Arriba + alto,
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
        _coordenadas = new Point[_puntos.Count];
        for (var i = 0; i < _puntos.Count; i++)
        {
            var punto = _puntos[i];
            var x = _puntos.Count == 1 ? 0.5
                : tramo > 0 ? (punto.AtMs - inicio) / (double)tramo
                : i / (double)(_puntos.Count - 1);
            var posición = new Point(Izquierda + x * ancho, Altura(punto.Cumulative));
            _coordenadas[i] = posición;
            polilínea.Points.Add(posición);
        }

        if (_puntos.Count > 1)
            _lienzo.Children.Add(polilínea);

        var final = polilínea.Points[^1];
        var marcador = new Ellipse { Width = 8, Height = 8, Fill = Foreground };
        Canvas.SetLeft(marcador, final.X - 4);
        Canvas.SetTop(marcador, final.Y - 4);
        _lienzo.Children.Add(marcador);
        _guía.Stroke = _selección.Fill = Foreground;
        _lienzo.Children.Add(_guía);
        _lienzo.Children.Add(_selección);
        Mostrar(_visible);

        double Altura(int acumulado) => Arriba + (1 - (acumulado - _mínimo) / (double)(máximo - _mínimo)) * alto;

        void Guía(int valor, bool punteada)
        {
            var y = Altura(valor);
            var línea = new Line
            {
                X1 = Izquierda, X2 = Izquierda + ancho, Y1 = y, Y2 = y,
                Stroke = BorderBrush, StrokeThickness = 1,
            };
            if (punteada)
                línea.StrokeDashArray = [5, 5];
            _lienzo.Children.Add(línea);

            var etiqueta = new TextBlock
            {
                Width = Izquierda - 6, TextAlignment = TextAlignment.Right,
                Text = Format.FormatThousands(valor), FontSize = 11, Opacity = 0.75,
            };
            Canvas.SetTop(etiqueta, y - 8);
            _lienzo.Children.Add(etiqueta);
        }
    }

    private void AlMoverPuntero(object sender, PointerRoutedEventArgs args)
    {
        var índice = PuntoEn(args.GetCurrentPoint(_lienzo).Position);
        if (índice != _visible)
            Mostrar(índice ?? _fijo);
    }

    private void AlTocar(object sender, TappedRoutedEventArgs args)
    {
        if (PuntoEn(args.GetPosition(_lienzo)) is not int índice)
            return;

        _fijo = _fijo == índice ? null : índice;
        Mostrar(_fijo);
        Focus(FocusState.Pointer);
    }

    private void AlPulsarTecla(object sender, KeyRoutedEventArgs args)
    {
        if (_coordenadas.Length == 0 || args.Key is not (VirtualKey.Left or VirtualKey.Right))
            return;

        var paso = args.Key == VirtualKey.Right ? 1 : -1;
        var anterior = _visible ?? (paso > 0 ? -1 : _coordenadas.Length);
        _fijo = Math.Clamp(anterior + paso, 0, _coordenadas.Length - 1);
        Mostrar(_fijo);
        args.Handled = true;
    }

    private int? PuntoEn(Point posición)
    {
        if (_coordenadas.Length == 0 || posición.X < Izquierda || posición.X > _lienzo.ActualWidth - Derecha ||
            posición.Y < 0 || posición.Y > _lienzo.ActualHeight)
            return null;

        var menor = double.PositiveInfinity;
        var candidato = 0;
        for (var i = 0; i < _coordenadas.Length; i++)
        {
            var distancia = Math.Abs(_coordenadas[i].X - posición.X);
            if (distancia <= menor)
            {
                menor = distancia;
                candidato = i;
            }
        }
        return candidato;
    }

    private void Mostrar(int? índice)
    {
        _visible = índice;
        var hayDato = índice is int valor && valor >= 0 && valor < _coordenadas.Length;
        _guía.Visibility = _selección.Visibility = hayDato ? Visibility.Visible : Visibility.Collapsed;
        if (!hayDato)
        {
            _lectura.Text = "Pasa el cursor por la gráfica o usa las flechas.";
            ToolTipService.SetToolTip(_lectura, null);
            return;
        }

        var punto = _coordenadas[índice!.Value];
        _guía.X1 = _guía.X2 = punto.X;
        _guía.Y1 = Arriba;
        _guía.Y2 = _lienzo.ActualHeight - Arriba;
        Canvas.SetLeft(_selección, punto.X - _selección.Width / 2);
        Canvas.SetTop(_selección, punto.Y - _selección.Height / 2);
        _lectura.Text = _describir?.Invoke(_puntos[índice.Value]) ?? "";
        ToolTipService.SetToolTip(_lectura, _lectura.Text);
    }
}
