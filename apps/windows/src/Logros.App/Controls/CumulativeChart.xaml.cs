// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/ProgressChart.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/stats/parts/{CumulativeLineChart,PsnTimelineCard}.kt.
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using Windows.Foundation;
using Windows.System;
using Windows.UI;
using Windows.UI.ViewManagement;
using static System.FormattableString;

namespace Logros.App.Controls;

public sealed partial class CumulativeChart : UserControl
{
    private const double Izquierda = 42;
    private const double Arriba = 8;
    private const double Derecha = 8;
    private const double UmbralArrastre = 4;
    private const double AnchoMínimoPulgar = 24;
    private const double FactorRueda = 1.3;
    private const double PasoRuedaDesplazamiento = 0.18;

    public static readonly DependencyProperty ChartHeightProperty = DependencyProperty.Register(
        nameof(ChartHeight), typeof(double), typeof(CumulativeChart),
        new PropertyMetadata(136d, (d, e) => ((CumulativeChart)d).ÁreaGráfico.Height = (double)e.NewValue));

    private readonly Line _guía = new() { StrokeThickness = 1, StrokeDashArray = [3, 3], IsHitTestVisible = false };
    private readonly Ellipse _selección = new() { Width = 10, Height = 10, IsHitTestVisible = false };

    private IReadOnlyList<ChartPoint> _puntos = [];
    private ChartProjection _proyección = new([], [], [], 0, 1, null);
    private Func<ChartPoint, bool, string>? _describir;
    private Func<IReadOnlyList<ChartPoint>, ChartViewport, ChartAxisLabels>? _formatearEje;
    private Func<IReadOnlyList<ChartPoint>, ChartViewport, bool>? _mostrarHora;
    private ChartViewport _viewport = ChartViewport.Full;
    private double _zoomMínimo = 1.0;
    private double _zoomMáximo = 1.0;
    private int? _fijo;
    private int? _visible;
    private int _máximo;
    private int _mínimo;
    private bool _esTimestamp;

    private bool _punteroPulsadoEnLienzo;
    private bool _arrastrandoLienzo;
    private bool _suprimirPróximoToque;
    private Point _inicioArrastreLienzo;
    private ChartViewport _viewportInicioArrastre = ChartViewport.Full;
    private uint? _idPunteroLienzo;

    private bool _arrastrandoPulgar;
    private double _desfasePulgar;
    private uint? _idPunteroPulgar;

    public CumulativeChart()
    {
        InitializeComponent();
        IsTabStop = true;
        AutomationProperties.SetHelpText(
            this,
            "Usa la rueda del ratón para ampliar o acortar el eje del tiempo en la posición del cursor, arrastra para desplazarte, doble clic para restablecer, o usa las flechas y +/−/0.");

        Lienzo.SizeChanged += (_, _) => Dibujar();
        Lienzo.PointerPressed += AlPresionarLienzo;
        Lienzo.AddHandler(PointerMovedEvent, new PointerEventHandler(AlMoverEnLienzo), handledEventsToo: true);
        Lienzo.PointerEntered += AlMoverEnLienzo;
        Lienzo.PointerExited += (_, _) =>
        {
            if (!_arrastrandoLienzo)
                Mostrar(_fijo);
        };
        Lienzo.PointerReleased += AlSoltarLienzo;
        Lienzo.PointerCanceled += AlCancelarArrastreLienzo;
        Lienzo.PointerCaptureLost += AlCancelarArrastreLienzo;
        Lienzo.AddHandler(TappedEvent, new TappedEventHandler(AlTocarLienzo), handledEventsToo: true);
        Lienzo.DoubleTapped += AlDobleToqueLienzo;

        BarraDesplazamiento.SizeChanged += (_, _) => ActualizarBarraDesplazamiento();
        BarraDesplazamiento.PointerPressed += AlPresionarBarra;
        BarraDesplazamiento.PointerMoved += AlMoverBarra;
        BarraDesplazamiento.PointerReleased += AlSoltarBarra;
        BarraDesplazamiento.PointerCanceled += AlSoltarBarra;
        BarraDesplazamiento.PointerCaptureLost += AlSoltarBarra;

        PointerWheelChanged += AlGirarRueda;

        LostFocus += (_, _) => Mostrar(_fijo);
        KeyDown += AlPulsarTecla;
        RegisterPropertyChangedCallback(ForegroundProperty, (_, _) => Dibujar());
        ActualThemeChanged += (_, _) => DispatcherQueue.TryEnqueue(Dibujar);
    }

    public double ChartHeight
    {
        get => (double)GetValue(ChartHeightProperty);
        set => SetValue(ChartHeightProperty, value);
    }

    public void SetPoints(IReadOnlyList<ChartPoint> puntos, int máximo)
    {
        var descripción = puntos.Count == 1 ? "1 logro con fecha" : Invariant($"{puntos.Count} logros con fecha");
        var inicio = puntos.Count > 0 ? puntos[0].AtMs : 0;
        var zona = TimeZoneInfo.Local;
        SetSeries(
            puntos,
            0,
            máximo,
            descripción,
            (punto, _) =>
            {
                var días = Math.Max(1.0, TimeSpan.FromMilliseconds(punto.AtMs - inicio).TotalDays);
                var fecha = Format.FormatUnlockTime(punto.AtMs, zona);
                return $"{fecha} · {Format.FormatThousands(punto.Cumulative)} desbloqueados · {Format.FormatOneDecimal(punto.Cumulative / días)} logros/día desde el primero";
            },
            (pts, vp) => ChartGeometry.FormatTimestampAxisLabels(pts, vp, zona, forceIncludeYear: false, showMid: true),
            ChartGeometry.IsSubTwoDayWindow,
            esTimestamp: true);
    }

    internal void SetSeries(
        IReadOnlyList<ChartPoint> puntos,
        int mínimo,
        int máximo,
        string descripción,
        Func<ChartPoint, bool, string> describir,
        Func<IReadOnlyList<ChartPoint>, ChartViewport, ChartAxisLabels> formatearEje,
        Func<IReadOnlyList<ChartPoint>, ChartViewport, bool>? mostrarHora = null,
        bool esTimestamp = false)
    {
        AutomationProperties.SetName(this, descripción);
        if (_mínimo == mínimo && _máximo == máximo && _esTimestamp == esTimestamp && _puntos.SequenceEqual(puntos))
            return;

        _puntos = puntos;
        _mínimo = mínimo;
        _máximo = máximo;
        _esTimestamp = esTimestamp;
        _describir = describir;
        _formatearEje = formatearEje;
        _mostrarHora = mostrarHora;
        _viewport = ChartViewport.Full;
        var tramo = puntos.Count >= 2 ? puntos[^1].AtMs - puntos[0].AtMs : 0;
        _zoomMínimo = ChartViewport.MinZoomFor(puntos.Count);
        _zoomMáximo = esTimestamp
            ? ChartViewport.MaxZoomForTimestamps(puntos.Count, tramo)
            : ChartViewport.MaxZoomFor(puntos.Count, tramo);
        _fijo = _visible = null;
        CancelarArrastres();
        ActualizarEstadoZoom();
        Dibujar();
    }

    private bool PuedeZoom => _zoomMáximo > _zoomMínimo + 1e-6;

    private double AnchoÁrea => Lienzo.ActualWidth - Izquierda - Derecha;

    private double AnclaEnPosición(double x)
    {
        var ancho = AnchoÁrea;
        return ancho > 0 ? Math.Clamp((x - Izquierda) / ancho, 0.0, 1.0) : 0.5;
    }

    private double AnclaActual()
    {
        var índice = _visible ?? _fijo;
        if (índice is int i && i >= 0 && i < _proyección.NormalizedX.Count)
        {
            var nx = _proyección.NormalizedX[i];
            if (nx >= _viewport.Start && nx <= _viewport.End && _viewport.Span > 0)
                return Math.Clamp((nx - _viewport.Start) / _viewport.Span, 0.0, 1.0);
        }
        return 0.5;
    }

    private void AplicarViewport(ChartViewport nuevo)
    {
        if (nuevo == _viewport)
            return;

        _viewport = nuevo;
        ActualizarEstadoZoom();
        Dibujar();
    }

    private void ActualizarEstadoZoom()
    {
        InsigniaZoom.Visibility = _viewport.IsZoomed ? Visibility.Visible : Visibility.Collapsed;
        EtiquetaZoom.Text = _viewport.FormatZoomLabel();
        BarraDesplazamiento.Opacity = _viewport.IsZoomedIn ? 1.0 : 0.0;
        ActualizarBarraDesplazamiento();
    }

    private void ActualizarBarraDesplazamiento()
    {
        if (!_viewport.IsZoomedIn)
            return;

        var ancho = BarraDesplazamiento.ActualWidth;
        var alto = BarraDesplazamiento.ActualHeight;
        if (ancho <= 0 || alto <= 0)
            return;

        CarrilDesplazamiento.Width = ancho;
        Canvas.SetLeft(CarrilDesplazamiento, 0);
        Canvas.SetTop(CarrilDesplazamiento, (alto - CarrilDesplazamiento.Height) / 2);

        var anchoPulgar = Math.Clamp(_viewport.Span * ancho, AnchoMínimoPulgar, ancho);
        var maxIzquierda = Math.Max(0.0, ancho - anchoPulgar);
        var maxInicio = 1.0 - _viewport.Span;
        var izquierda = maxInicio > 1e-9 ? (_viewport.Start / maxInicio) * maxIzquierda : 0.0;

        PulgarDesplazamiento.Width = anchoPulgar;
        PulgarDesplazamiento.Background = Foreground;
        Canvas.SetLeft(PulgarDesplazamiento, izquierda);
        Canvas.SetTop(PulgarDesplazamiento, (alto - PulgarDesplazamiento.Height) / 2);
    }

    private void ActualizarEjeX()
    {
        if (_puntos.Count == 0 || _formatearEje is null)
        {
            EjeX.Visibility = Visibility.Collapsed;
            return;
        }

        var etiquetas = _formatearEje(_puntos, _viewport);
        EtiquetaInicio.Text = etiquetas.Start;
        EtiquetaCentro.Text = etiquetas.Mid;
        EtiquetaFin.Text = etiquetas.End;
        EjeX.Visibility = string.IsNullOrEmpty(etiquetas.Start) && string.IsNullOrEmpty(etiquetas.Mid) && string.IsNullOrEmpty(etiquetas.End)
            ? Visibility.Collapsed
            : Visibility.Visible;
    }

    private void Dibujar()
    {
        Lienzo.Children.Clear();
        ActualizarEjeX();
        ActualizarBarraDesplazamiento();

        var ancho = AnchoÁrea;
        var alto = Lienzo.ActualHeight - 2 * Arriba;
        if (_puntos.Count == 0 || ancho <= 0 || alto <= 0)
            return;

        _proyección = ChartGeometry.Project(_puntos, _mínimo, _máximo, _viewport);
        var mínimo = _proyección.MinY;
        var máximo = _proyección.MaxY;
        var medio = mínimo + (máximo - mínimo) / 2;

        Guía(mínimo, false);
        if (medio > mínimo && medio < máximo)
            Guía(medio, true);
        Guía(máximo, true);
        Lienzo.Children.Add(new Line
        {
            X1 = Izquierda, X2 = Izquierda, Y1 = Arriba, Y2 = Arriba + alto,
            Stroke = BorderBrush, StrokeThickness = 1,
        });

        var polilínea = new Polyline
        {
            Stroke = Foreground,
            StrokeThickness = 2.25,
            StrokeLineJoin = PenLineJoin.Round,
        };
        foreach (var vértice in _proyección.Vertices)
            polilínea.Points.Add(new Point(Izquierda + vértice.ViewX * ancho, Altura(vértice.Value)));

        if (polilínea.Points.Count > 1)
        {
            if (Foreground is SolidColorBrush pincelLínea && !new AccessibilitySettings().HighContrast)
            {
                var baseColor = pincelLínea.Color;
                var área = new Polygon
                {
                    IsHitTestVisible = false,
                    Fill = new LinearGradientBrush
                    {
                        StartPoint = new Point(0, 0),
                        EndPoint = new Point(0, 1),
                        GradientStops =
                        {
                            new GradientStop { Offset = 0.0, Color = Color.FromArgb(54, baseColor.R, baseColor.G, baseColor.B) },
                            new GradientStop { Offset = 1.0, Color = Color.FromArgb(2, baseColor.R, baseColor.G, baseColor.B) },
                        },
                    },
                };
                foreach (var p in polilínea.Points)
                    área.Points.Add(p);
                var fondoY = Arriba + alto;
                área.Points.Add(new Point(polilínea.Points[^1].X, fondoY));
                área.Points.Add(new Point(polilínea.Points[0].X, fondoY));
                Lienzo.Children.Add(área);
            }
            Lienzo.Children.Add(polilínea);
        }

        if (_proyección.LastPointViewX is double finX)
        {
            var finalY = Altura(_puntos[^1].Cumulative);
            var halo = new Ellipse { Width = 14, Height = 14, Fill = Foreground, Opacity = 0.22, IsHitTestVisible = false };
            Canvas.SetLeft(halo, Izquierda + finX * ancho - 7);
            Canvas.SetTop(halo, finalY - 7);
            Lienzo.Children.Add(halo);

            var marcador = new Ellipse { Width = 8, Height = 8, Fill = Foreground };
            Canvas.SetLeft(marcador, Izquierda + finX * ancho - 4);
            Canvas.SetTop(marcador, finalY - 4);
            Lienzo.Children.Add(marcador);
        }

        _guía.Stroke = _selección.Fill = Foreground;
        Lienzo.Children.Add(_guía);
        Lienzo.Children.Add(_selección);
        Mostrar(_visible);

        double Altura(double valor) => Arriba + (1 - (valor - mínimo) / (máximo - mínimo)) * alto;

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
            Lienzo.Children.Add(línea);

            var etiqueta = new TextBlock
            {
                Width = Izquierda - 6, TextAlignment = TextAlignment.Right,
                Text = Format.FormatThousands(valor), FontSize = 11, Opacity = 0.75,
            };
            Canvas.SetTop(etiqueta, y - 8);
            Lienzo.Children.Add(etiqueta);
        }
    }

    private void AlPresionarLienzo(object sender, PointerRoutedEventArgs args)
    {
        _suprimirPróximoToque = false;
        if (!_viewport.IsZoomed)
            return;

        var punto = args.GetCurrentPoint(Lienzo);
        if (!punto.Properties.IsLeftButtonPressed && args.Pointer.PointerDeviceType == Microsoft.UI.Input.PointerDeviceType.Mouse)
            return;

        var pos = punto.Position;
        if (pos.X < Izquierda || pos.X > Lienzo.ActualWidth - Derecha)
            return;

        _punteroPulsadoEnLienzo = true;
        _arrastrandoLienzo = false;
        _inicioArrastreLienzo = pos;
        _viewportInicioArrastre = _viewport;
        _idPunteroLienzo = args.Pointer.PointerId;
    }

    private void AlMoverEnLienzo(object sender, PointerRoutedEventArgs args)
    {
        var pos = args.GetCurrentPoint(Lienzo).Position;
        if (_punteroPulsadoEnLienzo && _idPunteroLienzo == args.Pointer.PointerId && _viewport.IsZoomed)
        {
            var dx = pos.X - _inicioArrastreLienzo.X;
            var dy = pos.Y - _inicioArrastreLienzo.Y;
            if (!_arrastrandoLienzo && Math.Abs(dx) >= UmbralArrastre && Math.Abs(dx) >= Math.Abs(dy))
            {
                _arrastrandoLienzo = true;
                Lienzo.CapturePointer(args.Pointer);
            }

            if (_arrastrandoLienzo)
            {
                var ancho = AnchoÁrea;
                if (ancho > 0)
                    AplicarViewport(_viewportInicioArrastre.PanByFraction(-dx / ancho));
                args.Handled = true;
                return;
            }
        }

        var índice = PuntoEn(pos);
        if (índice != _visible)
            Mostrar(índice ?? _fijo);
    }

    private void AlSoltarLienzo(object sender, PointerRoutedEventArgs args)
    {
        if (_idPunteroLienzo != args.Pointer.PointerId)
            return;

        if (_arrastrandoLienzo)
        {
            _suprimirPróximoToque = true;
            Lienzo.ReleasePointerCapture(args.Pointer);
            args.Handled = true;
        }
        _punteroPulsadoEnLienzo = false;
        _arrastrandoLienzo = false;
        _idPunteroLienzo = null;
    }

    private void AlCancelarArrastreLienzo(object sender, PointerRoutedEventArgs args)
    {
        if (_idPunteroLienzo != args.Pointer.PointerId)
            return;

        _punteroPulsadoEnLienzo = false;
        _arrastrandoLienzo = false;
        _idPunteroLienzo = null;
    }

    private void AlTocarLienzo(object sender, TappedRoutedEventArgs args)
    {
        if (_suprimirPróximoToque)
        {
            _suprimirPróximoToque = false;
            return;
        }

        if (PuntoEn(args.GetPosition(Lienzo)) is not int índice)
            return;

        _fijo = _fijo == índice ? null : índice;
        Mostrar(_fijo);
        Focus(FocusState.Pointer);
    }

    private void AlDobleToqueLienzo(object sender, DoubleTappedRoutedEventArgs args)
    {
        if (!PuedeZoom)
            return;

        var pos = args.GetPosition(Lienzo);
        if (pos.X < Izquierda || pos.X > Lienzo.ActualWidth - Derecha)
            return;

        _fijo = null;
        if (_viewport.IsZoomed)
            AplicarViewport(ChartViewport.Full);
        else
            AplicarViewport(_viewport.ZoomInStep(_zoomMáximo, AnclaEnPosición(pos.X), _zoomMínimo));

        Mostrar(PuntoEn(pos));
        args.Handled = true;
    }

    private void AlGirarRueda(object sender, PointerRoutedEventArgs args)
    {
        if (!PuedeZoom)
            return;

        // Consumir siempre la rueda sobre la gráfica evita que al llegar a los límites de zoom la página salte.
        args.Handled = true;

        var punto = args.GetCurrentPoint(Lienzo);
        var props = punto.Properties;
        var delta = props.MouseWheelDelta;
        if (delta == 0)
            return;

        var pasos = delta / 120.0;
        if (_viewport.IsZoomed && (props.IsHorizontalMouseWheel || args.KeyModifiers.HasFlag(VirtualKeyModifiers.Shift)))
        {
            var desplazamiento = (props.IsHorizontalMouseWheel ? pasos : -pasos) * PasoRuedaDesplazamiento;
            AplicarViewport(_viewport.PanByFraction(desplazamiento));
            return;
        }

        var ancla = AnclaEnPosición(punto.Position.X);
        var factor = Math.Pow(FactorRueda, pasos);
        AplicarViewport(_viewport.ZoomByFactor(factor, _zoomMáximo, ancla, _zoomMínimo));
        Mostrar(PuntoEn(punto.Position) ?? _fijo);
    }

    private void AlPresionarBarra(object sender, PointerRoutedEventArgs args)
    {
        if (!_viewport.IsZoomedIn)
            return;

        var ancho = BarraDesplazamiento.ActualWidth;
        if (ancho <= 0)
            return;

        var x = args.GetCurrentPoint(BarraDesplazamiento).Position.X;
        var izqPulgar = Canvas.GetLeft(PulgarDesplazamiento);
        var anchoPulgar = PulgarDesplazamiento.Width;
        if (double.IsNaN(anchoPulgar) || anchoPulgar <= 0)
            return;

        _arrastrandoPulgar = true;
        _idPunteroPulgar = args.Pointer.PointerId;
        BarraDesplazamiento.CapturePointer(args.Pointer);

        if (x >= izqPulgar && x <= izqPulgar + anchoPulgar)
        {
            _desfasePulgar = x - izqPulgar;
        }
        else
        {
            _desfasePulgar = anchoPulgar / 2;
            MoverPulgarA(x);
        }
        args.Handled = true;
    }

    private void AlMoverBarra(object sender, PointerRoutedEventArgs args)
    {
        if (!_arrastrandoPulgar || _idPunteroPulgar != args.Pointer.PointerId)
            return;

        MoverPulgarA(args.GetCurrentPoint(BarraDesplazamiento).Position.X);
        args.Handled = true;
    }

    private void AlSoltarBarra(object sender, PointerRoutedEventArgs args)
    {
        if (_idPunteroPulgar != args.Pointer.PointerId)
            return;

        _arrastrandoPulgar = false;
        _idPunteroPulgar = null;
        BarraDesplazamiento.ReleasePointerCapture(args.Pointer);
    }

    private void MoverPulgarA(double x)
    {
        var ancho = BarraDesplazamiento.ActualWidth;
        var anchoPulgar = PulgarDesplazamiento.Width;
        var maxIzquierda = ancho - anchoPulgar;
        if (maxIzquierda <= 0)
            return;

        var nuevaIzquierda = Math.Clamp(x - _desfasePulgar, 0.0, maxIzquierda);
        var maxInicio = 1.0 - _viewport.Span;
        AplicarViewport(_viewport.PanToStart((nuevaIzquierda / maxIzquierda) * maxInicio));
    }

    private void CancelarArrastres()
    {
        _punteroPulsadoEnLienzo = false;
        _arrastrandoLienzo = false;
        _suprimirPróximoToque = false;
        _idPunteroLienzo = null;
        _arrastrandoPulgar = false;
        _idPunteroPulgar = null;
    }

    private void AlPulsarTecla(object sender, KeyRoutedEventArgs args)
    {
        if (_puntos.Count == 0)
            return;

        switch (args.Key)
        {
            case VirtualKey.Add:
            case (VirtualKey)187: // OEM Plus (= / +)
                if (_viewport.CanZoomIn(_zoomMáximo))
                {
                    AplicarViewport(_viewport.ZoomInStep(_zoomMáximo, AnclaActual(), _zoomMínimo));
                    args.Handled = true;
                }
                return;

            case VirtualKey.Subtract:
            case (VirtualKey)189: // OEM Minus (-)
                if (_viewport.CanZoomOut(_zoomMínimo))
                {
                    AplicarViewport(_viewport.ZoomOutStep(AnclaActual(), _zoomMínimo, _zoomMáximo));
                    args.Handled = true;
                }
                return;

            case VirtualKey.Number0:
            case VirtualKey.NumberPad0:
                if (_viewport.IsZoomed)
                {
                    AplicarViewport(ChartViewport.Full);
                    args.Handled = true;
                }
                return;
        }

        if (args.Key is not (VirtualKey.Left or VirtualKey.Right))
            return;

        var paso = args.Key == VirtualKey.Right ? 1 : -1;
        var anterior = _visible ?? (paso > 0 ? -1 : _puntos.Count);
        var siguiente = Math.Clamp(anterior + paso, 0, _puntos.Count - 1);
        _fijo = siguiente;
        _visible = siguiente;

        if (siguiente < _proyección.NormalizedX.Count)
        {
            var actualizado = _viewport.EnsureVisible(_proyección.NormalizedX[siguiente]);
            if (actualizado != _viewport)
            {
                AplicarViewport(actualizado);
                args.Handled = true;
                return;
            }
        }

        Mostrar(_fijo);
        args.Handled = true;
    }

    private int? PuntoEn(Point posición)
    {
        var ancho = AnchoÁrea;
        if (_proyección.NormalizedX.Count == 0 || ancho <= 0 ||
            posición.X < Izquierda || posición.X > Lienzo.ActualWidth - Derecha ||
            posición.Y < 0 || posición.Y > Lienzo.ActualHeight)
            return null;

        var viewX = Math.Clamp((posición.X - Izquierda) / ancho, 0.0, 1.0);
        return ChartGeometry.NearestPointIndex(_proyección.NormalizedX, _viewport, viewX);
    }

    private void Mostrar(int? índice)
    {
        _visible = índice;
        var hayDato = índice is int valor && valor >= 0 && valor < _puntos.Count;
        Point? posiciónVisible = null;
        if (hayDato && índice!.Value < _proyección.NormalizedX.Count)
        {
            var ancho = AnchoÁrea;
            var alto = Lienzo.ActualHeight - 2 * Arriba;
            var nx = _proyección.NormalizedX[índice.Value];
            if (ancho > 0 && alto > 0 && nx >= _viewport.Start - 1e-9 && nx <= _viewport.End + 1e-9)
            {
                var viewX = Math.Clamp((nx - _viewport.Start) / _viewport.Span, 0.0, 1.0);
                var ySpan = Math.Max(1, _proyección.MaxY - _proyección.MinY);
                var y = Arriba + (1 - (_puntos[índice.Value].Cumulative - _proyección.MinY) / (double)ySpan) * alto;
                posiciónVisible = new Point(Izquierda + viewX * ancho, y);
            }
        }

        _guía.Visibility = _selección.Visibility = posiciónVisible.HasValue ? Visibility.Visible : Visibility.Collapsed;
        if (!hayDato)
        {
            Lectura.Text = _viewport.IsZoomed
                ? "Arrastra para recorrer el tiempo · Rueda para ajustar · Doble clic para restablecer."
                : PuedeZoom
                    ? "Pasa el cursor por la gráfica, usa las flechas o la rueda para ampliar o acortar el tiempo."
                    : "Pasa el cursor por la gráfica o usa las flechas.";
            ToolTipService.SetToolTip(Lectura, null);
            return;
        }

        if (posiciónVisible is Point punto)
        {
            _guía.X1 = _guía.X2 = punto.X;
            _guía.Y1 = Arriba;
            _guía.Y2 = Lienzo.ActualHeight - Arriba;
            Canvas.SetLeft(_selección, punto.X - _selección.Width / 2);
            Canvas.SetTop(_selección, punto.Y - _selección.Height / 2);
        }

        var conHora = _mostrarHora?.Invoke(_puntos, _viewport) == true;
        Lectura.Text = _describir?.Invoke(_puntos[índice!.Value], conHora) ?? "";
        ToolTipService.SetToolTip(Lectura, Lectura.Text);
    }
}
