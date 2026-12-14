// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/design/Completion.kt.
using System.Numerics;
using System.Runtime.CompilerServices;
using Microsoft.UI.Composition;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Hosting;
using Windows.UI;
using Windows.UI.ViewManagement;

namespace Logros.App.Theming;

/// <summary>
/// «Platino», el acabado de lo completado al 100 %: cromo plateado con un destello que lo recorre cada pocos segundos.
/// No es un tono, así que no se confunde con ningún color de plataforma ni con el acento elegido.
/// </summary>
/// <remarks>
/// Se pinta con Composition sobre el elemento anfitrión (vacío o encima de su contenido): <c>Fill</c> rellena su
/// rectángulo redondeado, <c>Stroke</c> traza su borde (grosor de <c>BorderThickness</c>, 1,5 si no tiene) y <c>Disc</c>
/// rellena un círculo, siempre con el cromo claro (el sello va sobre la portada). Todos comparten un único degradado
/// animado en el hilo del compositor, así que brillan a la vez y no cargan el hilo de la interfaz.
/// </remarks>
public static class ChromeShine
{
    public static readonly DependencyProperty KindProperty =
        DependencyProperty.RegisterAttached("Kind", typeof(string), typeof(ChromeShine),
            new PropertyMetadata(null, CambióTipo));

    public static string? GetKind(DependencyObject objeto) => (string?)objeto.GetValue(KindProperty);
    public static void SetKind(DependencyObject objeto, string? tipo) => objeto.SetValue(KindProperty, tipo);

    private static readonly TimeSpan Periodo = TimeSpan.FromMilliseconds(3600);
    private const float FracciónDelBarrido = 1400f / 3600f;

    private static readonly (float Posición, uint Claro, uint Sobrio)[] Paradas =
    [
        (0f, 0xFF8C93A1, 0xFF6B7280),
        (0.30f, 0xFFC9CED8, 0xFFA3AAB6),
        (0.42f, 0xFFFFFFFF, 0xFFEEF1F5),
        (0.54f, 0xFFC9CED8, 0xFFA3AAB6),
        (0.80f, 0xFF8C93A1, 0xFF6B7280),
        (1f, 0xFF8C93A1, 0xFF6B7280),
    ];

    private static readonly ConditionalWeakTable<FrameworkElement, Anfitrión> Anfitriones = new();
    private static readonly Dictionary<Compositor, Degradados> PorCompositor = [];

    /// <summary>Texto e iconos de lo completado: el tono plano del platino.</summary>
    internal static Color TextColor(bool oscuro) =>
        ThemeApplier.ColorArgb(oscuro ? 0xFFDDE1E8u : 0xFF4B5260u);

    private static void CambióTipo(DependencyObject objeto, DependencyPropertyChangedEventArgs cambio)
    {
        if (objeto is not FrameworkElement elemento)
            return;

        if (Anfitriones.TryGetValue(elemento, out var anterior))
        {
            anterior.Desmontar();
            Anfitriones.Remove(elemento);
        }
        if (cambio.NewValue is string tipo && tipo.Length > 0)
            Anfitriones.Add(elemento, new Anfitrión(elemento, tipo));
    }

    private sealed class Degradados
    {
        public required CompositionLinearGradientBrush Claro { get; init; }
        public required CompositionLinearGradientBrush Sobrio { get; init; }
        public int Usos;
    }

    private static Degradados Adquirir(Compositor compositor)
    {
        if (!PorCompositor.TryGetValue(compositor, out var degradados))
        {
            degradados = new Degradados { Claro = CrearDegradado(compositor, claro: true), Sobrio = CrearDegradado(compositor, claro: false) };
            PorCompositor[compositor] = degradados;
        }
        if (degradados.Usos++ == 0 && AnimacionesActivas())
        {
            Animar(degradados.Claro);
            Animar(degradados.Sobrio);
        }
        return degradados;
    }

    private static void Liberar(Compositor compositor)
    {
        if (!PorCompositor.TryGetValue(compositor, out var degradados) || --degradados.Usos > 0)
            return;
        // Sin nadie que lo muestre, el destello se detiene: el compositor no repinta para nada.
        foreach (var pincel in new[] { degradados.Claro, degradados.Sobrio })
        {
            pincel.StopAnimation(nameof(CompositionLinearGradientBrush.StartPoint));
            pincel.StopAnimation(nameof(CompositionLinearGradientBrush.EndPoint));
        }
    }

    private static CompositionLinearGradientBrush CrearDegradado(Compositor compositor, bool claro)
    {
        var pincel = compositor.CreateLinearGradientBrush();
        pincel.ExtendMode = CompositionGradientExtendMode.Wrap;
        pincel.StartPoint = new Vector2(0, 0);
        pincel.EndPoint = new Vector2(1, 0.25f);
        foreach (var (posición, colorClaro, colorSobrio) in Paradas)
            pincel.ColorStops.Add(compositor.CreateColorGradientStop(posición, ThemeApplier.ColorArgb(claro ? colorClaro : colorSobrio)));
        return pincel;
    }

    // El degradado se repite cada ancho: desplazarlo uno entero lo deja igual, así que el ciclo empieza y acaba sin salto.
    private static void Animar(CompositionLinearGradientBrush pincel)
    {
        var compositor = pincel.Compositor;
        var curva = compositor.CreateCubicBezierEasingFunction(new Vector2(0.4f, 0f), new Vector2(0.2f, 1f));
        foreach (var (propiedad, y) in new[] { (nameof(pincel.StartPoint), 0f), (nameof(pincel.EndPoint), 0.25f) })
        {
            var inicio = propiedad == nameof(pincel.StartPoint) ? 0f : 1f;
            var animación = compositor.CreateVector2KeyFrameAnimation();
            animación.InsertKeyFrame(0f, new Vector2(inicio, y));
            animación.InsertKeyFrame(FracciónDelBarrido, new Vector2(inicio + 1, y), curva);
            animación.InsertKeyFrame(1f, new Vector2(inicio + 1, y));
            animación.Duration = Periodo;
            animación.IterationBehavior = AnimationIterationBehavior.Forever;
            pincel.StartAnimation(propiedad, animación);
        }
    }

    private static bool AnimacionesActivas()
    {
        try
        {
            return new UISettings().AnimationsEnabled;
        }
        catch (Exception)
        {
            return true;
        }
    }

    private sealed class Anfitrión
    {
        private readonly FrameworkElement _elemento;
        private readonly string _tipo;
        private ShapeVisual? _visual;
        private CompositionSpriteShape? _forma;
        private Compositor? _compositor;

        public Anfitrión(FrameworkElement elemento, string tipo)
        {
            _elemento = elemento;
            _tipo = tipo;
            elemento.Loaded += AlCargar;
            elemento.Unloaded += AlDescargar;
            elemento.SizeChanged += AlCambiarTamaño;
            elemento.ActualThemeChanged += AlCambiarTema;
            if (elemento.IsLoaded)
                Montar();
        }

        public void Desmontar()
        {
            _elemento.Loaded -= AlCargar;
            _elemento.Unloaded -= AlDescargar;
            _elemento.SizeChanged -= AlCambiarTamaño;
            _elemento.ActualThemeChanged -= AlCambiarTema;
            Quitar();
        }

        private void AlCargar(object sender, RoutedEventArgs args) => Montar();
        private void AlDescargar(object sender, RoutedEventArgs args) => Quitar();
        private void AlCambiarTamaño(object sender, SizeChangedEventArgs args) => Ajustar();
        private void AlCambiarTema(FrameworkElement sender, object args) => AplicarPincel();

        private void Montar()
        {
            if (_visual is not null)
                return;
            _compositor = ElementCompositionPreview.GetElementVisual(_elemento).Compositor;
            Adquirir(_compositor);
            CompositionGeometry geometría = _tipo == "Disc"
                ? _compositor.CreateEllipseGeometry()
                : _compositor.CreateRoundedRectangleGeometry();
            _forma = _compositor.CreateSpriteShape(geometría);
            _visual = _compositor.CreateShapeVisual();
            _visual.Shapes.Add(_forma);
            AplicarPincel();
            Ajustar();
            ElementCompositionPreview.SetElementChildVisual(_elemento, _visual);
        }

        private void Quitar()
        {
            if (_visual is null || _compositor is null)
                return;
            ElementCompositionPreview.SetElementChildVisual(_elemento, null);
            _visual.Dispose();
            _visual = null;
            _forma = null;
            Liberar(_compositor);
            _compositor = null;
        }

        private void AplicarPincel()
        {
            if (_forma is null || _compositor is null || !PorCompositor.TryGetValue(_compositor, out var degradados))
                return;
            var claro = _tipo == "Disc" || _elemento.ActualTheme != ElementTheme.Light;
            var pincel = claro ? degradados.Claro : degradados.Sobrio;
            if (_tipo == "Stroke")
            {
                _forma.FillBrush = null;
                _forma.StrokeBrush = pincel;
            }
            else
            {
                _forma.StrokeBrush = null;
                _forma.FillBrush = pincel;
            }
        }

        private void Ajustar()
        {
            if (_visual is null || _forma is null)
                return;
            var ancho = (float)_elemento.ActualWidth;
            var alto = (float)_elemento.ActualHeight;
            _visual.Size = new Vector2(ancho, alto);

            switch (_forma.Geometry)
            {
                case CompositionEllipseGeometry elipse:
                    elipse.Center = new Vector2(ancho / 2, alto / 2);
                    elipse.Radius = new Vector2(ancho / 2, alto / 2);
                    break;
                case CompositionRoundedRectangleGeometry rectángulo:
                    var radio = (float)RadioDe(_elemento);
                    if (_tipo == "Stroke")
                    {
                        var grosor = GrosorDe(_elemento);
                        _forma.StrokeThickness = grosor;
                        rectángulo.Offset = new Vector2(grosor / 2, grosor / 2);
                        rectángulo.Size = new Vector2(Math.Max(0, ancho - grosor), Math.Max(0, alto - grosor));
                        radio = Math.Max(0, radio - grosor / 2);
                    }
                    else
                    {
                        rectángulo.Offset = Vector2.Zero;
                        rectángulo.Size = new Vector2(ancho, alto);
                    }
                    rectángulo.CornerRadius = new Vector2(Math.Min(radio, Math.Min(ancho, alto) / 2));
                    break;
            }
        }

        private static double RadioDe(FrameworkElement elemento) => elemento switch
        {
            Border borde => borde.CornerRadius.TopLeft,
            Grid rejilla => rejilla.CornerRadius.TopLeft,
            Control control => control.CornerRadius.TopLeft,
            _ => 0,
        };

        private static float GrosorDe(FrameworkElement elemento) => elemento switch
        {
            Border { BorderThickness.Left: > 0 } borde => (float)borde.BorderThickness.Left,
            _ => 1.5f,
        };
    }
}
