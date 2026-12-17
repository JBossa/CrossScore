// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/design/Completion.kt.
using System.Numerics;
using System.Runtime.CompilerServices;
using Microsoft.UI.Composition;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Hosting;
using Windows.UI;
using Windows.UI.ViewManagement;
using static System.FormattableString;

namespace Logros.App.Theming;

/// <summary>
/// «Foil», el acabado de lo completado al 100 %, como el de una carta holográfica: una base plateada que cruza, cada
/// pocos segundos, una franja iridiscente. Manda el metal, así que no se confunde con ningún color de plataforma ni con
/// el acento elegido.
/// </summary>
/// <remarks>
/// Se pinta con Composition sobre el elemento anfitrión (vacío o encima de su contenido): <c>Fill</c> rellena su
/// rectángulo redondeado, <c>Stroke</c> traza su borde (grosor de <c>BorderThickness</c>, 2 si no tiene) y <c>Disc</c>
/// rellena un círculo, siempre con la plata clara (el sello va sobre la portada). <c>Ring</c> traza un anillo desde
/// arriba, en el sentido del reloj, hasta <see cref="FractionProperty"/>. <c>Holo</c> es el holograma de una
/// carta: una franja casi transparente que la barre entera (portada incluida) y en reposo no se ve. La franja de todos sigue una única
/// fase animada en el hilo del compositor (<see cref="Adquirir"/>), así que brillan a la vez sin cargar la interfaz.
/// </remarks>
public static class ChromeShine
{
    public static readonly DependencyProperty KindProperty =
        DependencyProperty.RegisterAttached("Kind", typeof(string), typeof(ChromeShine),
            new PropertyMetadata(null, CambióTipo));

    public static string? GetKind(DependencyObject objeto) => (string?)objeto.GetValue(KindProperty);
    public static void SetKind(DependencyObject objeto, string? tipo) => objeto.SetValue(KindProperty, tipo);

    /// <summary>Qué parte del anillo (<c>Ring</c>) se traza, de 0 a 1.</summary>
    public static readonly DependencyProperty FractionProperty =
        DependencyProperty.RegisterAttached("Fraction", typeof(double), typeof(ChromeShine),
            new PropertyMetadata(1d, CambióFracción));

    public static double GetFraction(DependencyObject objeto) => (double)objeto.GetValue(FractionProperty);
    public static void SetFraction(DependencyObject objeto, double fracción) => objeto.SetValue(FractionProperty, fracción);

    /// <summary>Nombre de la referencia a la fase en las expresiones; la fase es su escalar <c>Fase</c> (0..1).</summary>
    internal const string Referencia = "brillo";

    private static readonly TimeSpan Periodo = TimeSpan.FromMilliseconds(2400);
    private const float FracciónDelBarrido = 1600f / 2400f;

    // La franja va en diagonal (25° bajo la horizontal) y mide 2,5 veces el ancho; se repite, así que moverla un
    // periodo entero la deja igual y el ciclo vuelve a empezar sin salto.
    private const float Tramo = 2.5f;

    private static readonly uint[] PlataClara = [0xFF9AA1AE, 0xFFDFE3EA, 0xFFA7ADB9];
    private static readonly uint[] PlataSobria = [0xFF79808E, 0xFFB9BEC8, 0xFF838A97];
    private static readonly uint[] PlataBrillante = [0xFF9AA1AE, 0xFFEEF0F4, 0xFFA7ADB9];
    private static readonly float[] ParadasDePlata = [0f, 0.45f, 1f];

    private static readonly (float Posición, uint Color)[] Franja =
    [
        (0f, 0x00FFFFFF), (0.14f, 0x00FFFFFF),
        (0.26f, 0xC0FF7AD2), (0.36f, 0xC8A98BFF), (0.46f, 0xC86FDCFF),
        (0.56f, 0xC07DFFB5), (0.66f, 0xC0FFE57A), (0.74f, 0xB0FF9AC4),
        (0.86f, 0x00FFFFFF), (1f, 0x00FFFFFF),
    ];

    // El holograma: un reflejo blanco en el centro y los colores del foil a los lados.
    private static readonly (float Posición, uint Color)[] Holograma =
    [
        (0f, 0x00FFFFFF), (0.14f, 0x2EFF7AD2), (0.32f, 0x38A98BFF), (0.5f, 0x5CFFFFFF),
        (0.68f, 0x386FDCFF), (0.86f, 0x2E7DFFB5), (1f, 0x00FFFFFF),
    ];

    /// <summary>
    /// La franja del holograma en un elemento de <paramref name="ancho"/> × <paramref name="alto"/>: media anchura
    /// (<c>mitad</c>) y recorrido (<c>tramo</c>) para que con la fase 0 esté antes de la carta y con la 1 después.
    /// Su centro, a lo largo de la diagonal, es <c>Fase * tramo - mitad</c>.
    /// </summary>
    internal static (float Mitad, float Tramo) RecorridoDelHolograma(float ancho, float alto)
    {
        var mitad = ancho * 0.35f;
        return (mitad, DiagonalX * ancho + DiagonalY * alto + 2 * mitad);
    }

    internal const float DiagonalX = 0.906f;
    internal const float DiagonalY = 0.423f;

    private static readonly ConditionalWeakTable<FrameworkElement, Anfitrión> Anfitriones = new();
    private static readonly Dictionary<Compositor, Brillo> PorCompositor = [];

    /// <summary>Texto e iconos de lo completado: el tono plano del foil.</summary>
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

    private static void CambióFracción(DependencyObject objeto, DependencyPropertyChangedEventArgs cambio)
    {
        if (objeto is FrameworkElement elemento && Anfitriones.TryGetValue(elemento, out var anfitrión))
            anfitrión.Ajustar();
    }

    private sealed class Brillo
    {
        public required CompositionPropertySet Fase { get; init; }
        public required CompositionLinearGradientBrush Clara { get; init; }
        public required CompositionLinearGradientBrush Sobria { get; init; }
        public required CompositionLinearGradientBrush Brillante { get; init; }
        public int Usos;
    }

    /// <summary>
    /// La fase compartida de la franja en este compositor, que se anima mientras alguien la use (cada llamada exige su
    /// <see cref="Liberar"/>). Sin animaciones del sistema se queda quieta.
    /// </summary>
    internal static CompositionPropertySet Adquirir(Compositor compositor)
    {
        var brillo = Obtener(compositor);
        if (brillo.Usos++ == 0 && AnimacionesActivas())
        {
            var curva = compositor.CreateCubicBezierEasingFunction(new Vector2(0.4f, 0f), new Vector2(0.2f, 1f));
            var animación = compositor.CreateScalarKeyFrameAnimation();
            animación.InsertKeyFrame(0f, 0f);
            animación.InsertKeyFrame(FracciónDelBarrido, 1f, curva);
            animación.InsertKeyFrame(1f, 1f);
            animación.Duration = Periodo;
            animación.IterationBehavior = AnimationIterationBehavior.Forever;
            brillo.Fase.StartAnimation("Fase", animación);
        }
        return brillo.Fase;
    }

    internal static void Liberar(Compositor compositor)
    {
        // Sin nadie que la muestre, la franja se detiene: el compositor no repinta para nada.
        if (PorCompositor.TryGetValue(compositor, out var brillo) && --brillo.Usos == 0)
            brillo.Fase.StopAnimation("Fase");
    }

    private static Brillo Obtener(Compositor compositor)
    {
        if (!PorCompositor.TryGetValue(compositor, out var brillo))
        {
            var fase = compositor.CreatePropertySet();
            fase.InsertScalar("Fase", 0f);
            brillo = new Brillo
            {
                Fase = fase,
                Clara = CrearPlata(compositor, PlataClara),
                Sobria = CrearPlata(compositor, PlataSobria),
                Brillante = CrearPlata(compositor, PlataBrillante),
            };
            PorCompositor[compositor] = brillo;
        }
        return brillo;
    }

    private static CompositionLinearGradientBrush CrearPlata(Compositor compositor, uint[] colores)
    {
        var pincel = compositor.CreateLinearGradientBrush();
        pincel.StartPoint = new Vector2(0, 0);
        pincel.EndPoint = new Vector2(1, 0.5f);
        for (var i = 0; i < colores.Length; i++)
            pincel.ColorStops.Add(compositor.CreateColorGradientStop(ParadasDePlata[i], ThemeApplier.ColorArgb(colores[i])));
        return pincel;
    }

    private static CompositionLinearGradientBrush CrearFranja(Compositor compositor)
    {
        var pincel = compositor.CreateLinearGradientBrush();
        pincel.MappingMode = CompositionMappingMode.Absolute;
        pincel.ExtendMode = CompositionGradientExtendMode.Wrap;
        foreach (var (posición, color) in Franja)
            pincel.ColorStops.Add(compositor.CreateColorGradientStop(posición, ThemeApplier.ColorArgb(color)));
        return pincel;
    }

    private static CompositionLinearGradientBrush CrearHolograma(Compositor compositor)
    {
        var pincel = compositor.CreateLinearGradientBrush();
        pincel.MappingMode = CompositionMappingMode.Absolute;
        foreach (var (posición, color) in Holograma)
            pincel.ColorStops.Add(compositor.CreateColorGradientStop(posición, ThemeApplier.ColorArgb(color)));
        return pincel;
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
        private CompositionSpriteShape? _plata;
        private CompositionSpriteShape? _franja;
        private CompositionLinearGradientBrush? _pincelDeFranja;
        private CompositionPropertySet? _fase;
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
        private void AlDescargar(object sender, RoutedEventArgs args)
        {
            // Las listas sacan y vuelven a meter sus filas al filtrar, y el Unloaded de la salida puede llegar después
            // del Loaded de la vuelta: si ya está otra vez en pantalla, quitar el foil lo dejaría sin él para siempre.
            if (!_elemento.IsLoaded)
                Quitar();
        }
        private void AlCambiarTamaño(object sender, SizeChangedEventArgs args) => Ajustar();
        private void AlCambiarTema(FrameworkElement sender, object args) => AplicarPinceles();

        private void Montar()
        {
            if (_visual is not null)
                return;
            _compositor = ElementCompositionPreview.GetElementVisual(_elemento).Compositor;
            _fase = Adquirir(_compositor);
            _pincelDeFranja = _tipo == "Holo" ? CrearHolograma(_compositor) : CrearFranja(_compositor);
            _plata = _compositor.CreateSpriteShape(CrearGeometría(_compositor));
            _franja = _compositor.CreateSpriteShape(CrearGeometría(_compositor));
            _visual = _compositor.CreateShapeVisual();
            _visual.Shapes.Add(_plata);
            _visual.Shapes.Add(_franja);
            AplicarPinceles();
            Ajustar();
            ElementCompositionPreview.SetElementChildVisual(_elemento, _visual);
        }

        private CompositionGeometry CrearGeometría(Compositor compositor) => _tipo is "Disc" or "Ring"
            ? compositor.CreateEllipseGeometry()
            : compositor.CreateRoundedRectangleGeometry();

        private void Quitar()
        {
            if (_visual is null || _compositor is null)
                return;
            ElementCompositionPreview.SetElementChildVisual(_elemento, null);
            _visual.Dispose();
            _pincelDeFranja?.Dispose();
            _visual = null;
            _plata = null;
            _franja = null;
            _pincelDeFranja = null;
            _fase = null;
            Liberar(_compositor);
            _compositor = null;
        }

        private void AplicarPinceles()
        {
            if (_plata is null || _franja is null || _compositor is null || !PorCompositor.TryGetValue(_compositor, out var brillo))
                return;
            if (_tipo == "Holo")
            {
                Pintar(_plata, null);
                Pintar(_franja, _pincelDeFranja);
                return;
            }
            var plata = _tipo == "Disc" ? brillo.Brillante
                : _elemento.ActualTheme == ElementTheme.Light ? brillo.Sobria
                : brillo.Clara;
            Pintar(_plata, plata);
            Pintar(_franja, _pincelDeFranja);
        }

        private void Pintar(CompositionSpriteShape forma, CompositionBrush? pincel)
        {
            if (_tipo is "Stroke" or "Ring")
            {
                forma.FillBrush = null;
                forma.StrokeBrush = pincel;
            }
            else
            {
                forma.StrokeBrush = null;
                forma.FillBrush = pincel;
            }
        }

        public void Ajustar()
        {
            if (_visual is null || _plata is null || _franja is null)
                return;
            var ancho = (float)_elemento.ActualWidth;
            var alto = (float)_elemento.ActualHeight;
            _visual.Size = new Vector2(ancho, alto);
            AjustarForma(_plata, ancho, alto);
            AjustarForma(_franja, ancho, alto);
            if (_tipo == "Holo")
                AnimarHolograma(Math.Max(1, ancho), alto);
            else
                AnimarFranja(Math.Max(1, ancho) * Tramo);
        }

        private void AjustarForma(CompositionSpriteShape forma, float ancho, float alto)
        {
            switch (forma.Geometry)
            {
                case CompositionEllipseGeometry elipse:
                    elipse.Center = new Vector2(ancho / 2, alto / 2);
                    elipse.Radius = new Vector2(ancho / 2, alto / 2);
                    if (_tipo == "Ring")
                    {
                        var trazo = GrosorDe(_elemento);
                        elipse.Radius = new Vector2(Math.Max(0, ancho - trazo) / 2, Math.Max(0, alto - trazo) / 2);
                        elipse.TrimEnd = (float)Math.Clamp(GetFraction(_elemento), 0, 1);
                        forma.StrokeThickness = trazo;
                        forma.StrokeStartCap = forma.StrokeEndCap = CompositionStrokeCap.Round;
                    }
                    break;
                case CompositionRoundedRectangleGeometry rectángulo:
                    var radio = (float)RadioDe(_elemento);
                    if (_tipo == "Stroke")
                    {
                        var grosor = GrosorDe(_elemento);
                        forma.StrokeThickness = grosor;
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

        // La franja, en píxeles del elemento, se desplaza un tramo entero con la fase compartida.
        private void AnimarFranja(float tramo)
        {
            if (_pincelDeFranja is null || _fase is null || _compositor is null)
                return;
            // Invariant: con la cultura española, los decimales saldrían con coma y la expresión no compilaría.
            foreach (var (propiedad, expresión) in new[]
            {
                ("StartPoint", Invariant($"Vector2(({Referencia}.Fase - 1) * tramo, 0)")),
                ("EndPoint", Invariant($"Vector2(({Referencia}.Fase - 1) * tramo + {DiagonalX} * tramo, {DiagonalY} * tramo)")),
            })
            {
                var animación = _compositor.CreateExpressionAnimation(expresión);
                animación.SetReferenceParameter(Referencia, _fase);
                animación.SetScalarParameter("tramo", tramo);
                _pincelDeFranja.StartAnimation(propiedad, animación);
            }
        }

        // La franja del holograma, en píxeles, recorre la diagonal de la carta con la fase compartida.
        private void AnimarHolograma(float ancho, float alto)
        {
            if (_pincelDeFranja is null || _fase is null || _compositor is null)
                return;
            var (mitad, tramo) = RecorridoDelHolograma(ancho, alto);
            var dirección = Invariant($"Vector2({DiagonalX}, {DiagonalY})");
            foreach (var (propiedad, expresión) in new[]
            {
                ("StartPoint", $"{dirección} * ({Referencia}.Fase * tramo - 2 * mitad)"),
                ("EndPoint", $"{dirección} * ({Referencia}.Fase * tramo)"),
            })
            {
                var animación = _compositor.CreateExpressionAnimation(expresión);
                animación.SetReferenceParameter(Referencia, _fase);
                animación.SetScalarParameter("tramo", tramo);
                animación.SetScalarParameter("mitad", mitad);
                _pincelDeFranja.StartAnimation(propiedad, animación);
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
            _ => 2f,
        };
    }
}
