// Puerto de Modifier.lensFlare en apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/design/Completion.kt.
using System.Numerics;
using Microsoft.UI.Composition;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Hosting;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using Windows.Foundation;
using static Logros.App.Theming.ThemeApplier;

namespace Logros.App.Controls;

/// <summary>
/// El resplandor de una lente sobre una carta de la Vitrina, como el sol reflejado en una carta brillante: un núcleo
/// blanco y cálido con rayos en estrella; alrededor, los arcos concéntricos de una lente ojo de pez; y, en la diagonal
/// de su raya larga, los aros fantasma (grandes a un lado, pequeños al otro). Cada carta va a su ritmo: de vez en cuando
/// se enciende con sitio, inclinación, tamaño y duración al azar, los fantasmas se deslizan un poco por la diagonal y
/// se apaga despacio. Convive con <see cref="TwinkleSparkles"/>.
/// </summary>
/// <remarks>
/// Las medidas son fracciones del ancho de la carta (como en Android). Se recorta dentro del marco de foil. Cada
/// aparición es una animación del compositor; al terminar se programa la siguiente. Con las animaciones de Windows
/// desactivadas no se muestra.
/// </remarks>
public sealed partial class LensFlare : UserControl
{
    /// <summary>Duración de un resplandor (al azar en este rango) y espera entre dos, en milisegundos.</summary>
    internal const int DuraciónMínima = 1800;
    internal const int DuraciónMáxima = 2600;
    internal const int EsperaMínima = 6000;
    internal const int EsperaMáxima = 16000;

    /// <summary>Zona del núcleo, en fracciones del ancho y del alto: sobre la portada, lejos de los bordes.</summary>
    internal static readonly (float Izquierda, float Derecha, float Arriba, float Abajo) Zona = (0.25f, 0.75f, 0.15f, 0.55f);

    /// <summary>
    /// Inclinación de la diagonal (la raya larga y los fantasmas), en grados. Cada resplandor elige una al azar en este
    /// rango y, la mitad de las veces, la refleja (de arriba a la derecha hacia abajo a la izquierda).
    /// </summary>
    internal const float DiagonalMínima = 25;
    internal const float DiagonalMáxima = 55;

    /// <summary>Tamaño de cada resplandor respecto al de referencia, al azar en este rango.</summary>
    internal const float TamañoMínimo = 0.8f;
    internal const float TamañoMáximo = 1.15f;

    /// <summary>Los aros fantasma: distancia al núcleo por la diagonal (negativa, hacia arriba a la izquierda) y diámetro.</summary>
    internal static readonly (float Distancia, float Diámetro)[] Fantasmas =
        [(-0.62f, 0.56f), (-0.34f, 0.34f), (0.3f, 0.13f), (0.47f, 0.22f)];

    /// <summary>Los arcos del ojo de pez: diámetro, grosor y color de cada anillo, del más cálido al más frío.</summary>
    internal static readonly (float Diámetro, double Grosor, uint Color)[] Arcos =
        [(0.62f, 3, 0x40FFC27A), (0.72f, 2, 0x30FF9AB8), (0.82f, 2.5, 0x2486C8FF), (0.94f, 4, 0x1CFFD9A0)];

    /// <summary>Lo que se deslizan los fantasmas por la diagonal durante un resplandor, en fracciones del ancho.</summary>
    private const float Deslizamiento = 0.06f;

    /// <summary>Marco de foil de la carta: el resplandor no lo pisa.</summary>
    private const double Marco = 4;

    private readonly Canvas _capa = new() { Opacity = 0 };
    private readonly Canvas _fantasmas = new();
    private readonly Grid _núcleo = new();
    private readonly Ellipse[] _aros;
    private Compositor? _compositor;
    private CompositionScopedBatch? _lote;
    private Size _medida;
    private readonly List<(RotateTransform Giro, float Desfase)> _rayosInclinados = [];

    public LensFlare()
    {
        IsHitTestVisible = false;
        AutomationProperties.SetAccessibilityView(this, AccessibilityView.Raw);
        _aros = [.. Fantasmas.Select(_ => Fantasma())];
        foreach (var aro in _aros)
            _fantasmas.Children.Add(aro);
        _capa.Children.Add(_fantasmas);
        _capa.Children.Add(_núcleo);
        Content = _capa;
        ElementCompositionPreview.SetIsTranslationEnabled(_fantasmas, true);
        VitrinaEffects.Vigilar(this, Montar, Quitar);
        SizeChanged += (_, _) => AlCambiarTamaño();
    }

    private void Montar()
    {
        if (_compositor is not null || !VitrinaEffects.AnimacionesHabilitadas)
            return;
        _compositor = ElementCompositionPreview.GetElementVisual(this).Compositor;
        Dimensionar();
        Encender(Random.Shared.Next(800, EsperaMáxima));
    }

    /// <summary>
    /// Con otro tamaño, la geometría del resplandor en curso ya no vale: se rehace y se empieza un ciclo nuevo, en vez de
    /// mezclar medidas nuevas con posiciones viejas.
    /// </summary>
    private void AlCambiarTamaño()
    {
        if (_compositor is null)
        {
            Dimensionar();
            return;
        }
        if (_medida == new Size(ActualWidth, ActualHeight))
            return;
        Quitar();
        Montar();
    }

    /// <summary>Rehace el resplandor a la escala de la carta y lo recorta dentro del marco.</summary>
    private void Dimensionar()
    {
        var ancho = ActualWidth;
        var alto = ActualHeight;
        if (ancho <= 2 * Marco || alto <= 2 * Marco)
            return;

        _medida = new Size(ancho, alto);
        Clip = new RectangleGeometry { Rect = new Rect(Marco, Marco, ancho - 2 * Marco, alto - 2 * Marco) };
        // El núcleo lleva los arcos, así que mide lo que el arco mayor; los rayos se miden sobre el ancho.
        var lado = ancho * Arcos.Max(arco => arco.Diámetro) + 8;
        _núcleo.Width = _núcleo.Height = lado;
        _núcleo.Children.Clear();
        _rayosInclinados.Clear();
        foreach (var (diámetro, grosor, color) in Arcos)
            _núcleo.Children.Add(ArcoDeOjoDePez(ancho * diámetro, grosor, color));
        _núcleo.Children.Add(Halo(ancho * 0.5));
        _núcleo.Children.Add(RayoInclinado(ancho * 1.5, 3, 0, 0xFFE6C4, 0xC0));
        _núcleo.Children.Add(Rayo(ancho * 0.95, 1.5, 0, 0xFFFFFF, 0xFF));
        _núcleo.Children.Add(Rayo(ancho * 0.6, 1.5, 90, 0xFFFFFF, 0xFF));
        _núcleo.Children.Add(RayoInclinado(ancho * 0.36, 1, -90, 0xFFF4E0, 0xC0));
        _núcleo.Children.Add(RayoInclinado(ancho * 0.3, 1, float.NaN, 0xFFF4E0, 0x90));
        _núcleo.Children.Add(new Ellipse
        {
            Width = ancho * 0.06,
            Height = ancho * 0.06,
            Fill = new SolidColorBrush(ColorArgb(0xFFFFFFFF)),
            HorizontalAlignment = HorizontalAlignment.Center,
            VerticalAlignment = VerticalAlignment.Center,
        });
    }

    /// <summary>
    /// Un rayo que sigue la diagonal de cada resplandor: va a la diagonal más <paramref name="desfase"/> grados, o a su
    /// reflejo respecto a la horizontal si <paramref name="desfase"/> es <see cref="float.NaN"/>.
    /// </summary>
    private Rectangle RayoInclinado(double largo, double grosor, float desfase, uint rgb, uint alfa)
    {
        var rayo = Rayo(largo, grosor, 0, rgb, alfa);
        _rayosInclinados.Add(((RotateTransform)rayo.RenderTransform, desfase));
        return rayo;
    }

    /// <summary>Una diagonal al azar, en grados: entre las dos inclinaciones y, la mitad de las veces, reflejada.</summary>
    internal static float DiagonalAlAzar(Random azar)
    {
        var grados = DiagonalMínima + azar.NextSingle() * (DiagonalMáxima - DiagonalMínima);
        return azar.Next(2) == 0 ? grados : 180 - grados;
    }

    /// <summary>Dirección de una diagonal de <paramref name="grados"/> (vector unitario, con la y hacia abajo).</summary>
    internal static Vector2 Dirección(float grados) => new(MathF.Cos(grados * MathF.PI / 180), MathF.Sin(grados * MathF.PI / 180));

    private void Encender(int retraso)
    {
        if (_compositor is not { } compositor || _núcleo.Width is not > 0)
            return;
        if (!VitrinaEffects.AnimacionesHabilitadas)
        {
            Quitar();
            return;
        }

        var ancho = (float)ActualWidth;
        var alto = (float)ActualHeight;
        // Cada resplandor es distinto: sitio, inclinación, tamaño y duración propios.
        var punto = new Vector2(Azar(Zona.Izquierda, Zona.Derecha) * ancho, Azar(Zona.Arriba, Zona.Abajo) * alto);
        var diagonal = DiagonalAlAzar(Random.Shared);
        var dirección = Dirección(diagonal);
        var tamaño = Azar(TamañoMínimo, TamañoMáximo);
        foreach (var (giro, desfase) in _rayosInclinados)
            giro.Angle = float.IsNaN(desfase) ? -diagonal : diagonal + desfase;

        var lado = (float)_núcleo.Width;
        Canvas.SetLeft(_núcleo, punto.X - lado / 2);
        Canvas.SetTop(_núcleo, punto.Y - lado / 2);
        for (var i = 0; i < _aros.Length; i++)
        {
            var sitio = punto + dirección * (Fantasmas[i].Distancia * ancho * tamaño);
            var diámetro = ancho * Fantasmas[i].Diámetro * tamaño;
            _aros[i].Width = _aros[i].Height = diámetro;
            Canvas.SetLeft(_aros[i], sitio.X - diámetro / 2);
            Canvas.SetTop(_aros[i], sitio.Y - diámetro / 2);
        }

        var duración = TimeSpan.FromMilliseconds(Random.Shared.Next(DuraciónMínima, DuraciónMáxima));
        var demora = TimeSpan.FromMilliseconds(retraso);
        var lote = compositor.CreateScopedBatch(CompositionBatchTypes.Animation);

        var opacidad = compositor.CreateScalarKeyFrameAnimation();
        opacidad.InsertKeyFrame(0, 0);
        opacidad.InsertKeyFrame(0.25f, 1);
        opacidad.InsertKeyFrame(0.65f, 0.9f);
        opacidad.InsertKeyFrame(1, 0);
        Preparar(opacidad, duración, demora);
        ElementCompositionPreview.GetElementVisual(_capa).StartAnimation("Opacity", opacidad);

        var núcleo = ElementCompositionPreview.GetElementVisual(_núcleo);
        núcleo.CenterPoint = new Vector3(lado / 2, lado / 2, 0);
        var escala = compositor.CreateVector3KeyFrameAnimation();
        escala.InsertKeyFrame(0, new Vector3(0.6f * tamaño, 0.6f * tamaño, 1));
        escala.InsertKeyFrame(0.3f, new Vector3(tamaño, tamaño, 1));
        escala.InsertKeyFrame(1, new Vector3(0.9f * tamaño, 0.9f * tamaño, 1));
        Preparar(escala, duración, demora);
        núcleo.StartAnimation("Scale", escala);

        // Los fantasmas se deslizan por la diagonal, como cuando la luz se mueve en la lente.
        var paso = dirección * (Deslizamiento * ancho * tamaño);
        var deslizar = compositor.CreateVector3KeyFrameAnimation();
        deslizar.InsertKeyFrame(0, new Vector3(-paso, 0));
        deslizar.InsertKeyFrame(1, new Vector3(paso, 0));
        Preparar(deslizar, duración, demora);
        ElementCompositionPreview.GetElementVisual(_fantasmas).StartAnimation("Translation", deslizar);

        lote.End();
        _lote = lote;
        lote.Completed += (_, _) =>
        {
            if (ReferenceEquals(_lote, lote) && _compositor is not null)
                Encender(Random.Shared.Next(EsperaMínima, EsperaMáxima));
        };
    }

    private static void Preparar(KeyFrameAnimation animación, TimeSpan duración, TimeSpan demora)
    {
        animación.Duration = duración;
        animación.DelayTime = demora;
        animación.DelayBehavior = AnimationDelayBehavior.SetInitialValueBeforeDelay;
    }

    private void Quitar()
    {
        if (_compositor is null)
            return;
        _compositor = null;
        _lote = null;
        var capa = ElementCompositionPreview.GetElementVisual(_capa);
        capa.StopAnimation("Opacity");
        capa.Opacity = 0;
        ElementCompositionPreview.GetElementVisual(_núcleo).StopAnimation("Scale");
        ElementCompositionPreview.GetElementVisual(_fantasmas).StopAnimation("Translation");
    }

    /// <summary>El brillo del núcleo: blanco en el centro, cálido hacia fuera y transparente en el borde.</summary>
    private static Ellipse Halo(double diámetro) => new()
    {
        Width = diámetro,
        Height = diámetro,
        HorizontalAlignment = HorizontalAlignment.Center,
        VerticalAlignment = VerticalAlignment.Center,
        Fill = new RadialGradientBrush
        {
            GradientStops =
            {
                new GradientStop { Offset = 0, Color = ColorArgb(0xFFFFFFFF) },
                new GradientStop { Offset = 0.12, Color = ColorArgb(0xF2FFF4E0) },
                new GradientStop { Offset = 0.35, Color = ColorArgb(0xB0FFC27A) },
                new GradientStop { Offset = 0.7, Color = ColorArgb(0x40FF9A50) },
                new GradientStop { Offset = 1, Color = ColorArgb(0x00FF9A50) },
            },
        },
    };

    /// <summary>
    /// Un anillo del ojo de pez: se ve solo a los lados del núcleo, como dos paréntesis, porque el trazo se desvanece
    /// arriba y abajo.
    /// </summary>
    private static Ellipse ArcoDeOjoDePez(double diámetro, double grosor, uint color)
    {
        var transparente = color & 0x00FFFFFF;
        return new Ellipse
        {
            Width = diámetro,
            Height = diámetro,
            StrokeThickness = grosor,
            HorizontalAlignment = HorizontalAlignment.Center,
            VerticalAlignment = VerticalAlignment.Center,
            Stroke = new LinearGradientBrush
            {
                StartPoint = new Point(0, 0.5),
                EndPoint = new Point(1, 0.5),
                GradientStops =
                {
                    new GradientStop { Offset = 0, Color = ColorArgb(color) },
                    new GradientStop { Offset = 0.32, Color = ColorArgb(transparente) },
                    new GradientStop { Offset = 0.68, Color = ColorArgb(transparente) },
                    new GradientStop { Offset = 1, Color = ColorArgb(color) },
                },
            },
        };
    }

    /// <summary>Un rayo fino que se desvanece hacia las puntas, de color <paramref name="rgb"/> y opacidad <paramref name="alfa"/>.</summary>
    private static Rectangle Rayo(double largo, double grosor, double grados, uint rgb, uint alfa) => new()
    {
        Width = largo,
        Height = grosor,
        HorizontalAlignment = HorizontalAlignment.Center,
        VerticalAlignment = VerticalAlignment.Center,
        RenderTransformOrigin = new Point(0.5, 0.5),
        RenderTransform = new RotateTransform { Angle = grados },
        Fill = new LinearGradientBrush
        {
            StartPoint = new Point(0, 0.5),
            EndPoint = new Point(1, 0.5),
            GradientStops =
            {
                new GradientStop { Offset = 0, Color = ColorArgb(rgb) },
                new GradientStop { Offset = 0.5, Color = ColorArgb((alfa << 24) | rgb) },
                new GradientStop { Offset = 1, Color = ColorArgb(rgb) },
            },
        },
    };

    /// <summary>Un aro fantasma de la lente: un disco translúcido y cálido con el borde algo más claro.</summary>
    private static Ellipse Fantasma() => new()
    {
        Stroke = new SolidColorBrush(ColorArgb(0x50FFE9D0)),
        StrokeThickness = 1.2,
        Fill = new RadialGradientBrush
        {
            GradientStops =
            {
                new GradientStop { Offset = 0, Color = ColorArgb(0x14FFE0B8) },
                new GradientStop { Offset = 0.75, Color = ColorArgb(0x22FFE0B8) },
                new GradientStop { Offset = 1, Color = ColorArgb(0x38FFE9D0) },
            },
        },
    };

    private static float Azar(float desde, float hasta) => desde + Random.Shared.NextSingle() * (hasta - desde);
}
