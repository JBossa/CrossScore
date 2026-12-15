// Puerto de Modifier.twinkleSparkles en apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/design/Completion.kt.
using System.Numerics;
using Microsoft.UI.Composition;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Hosting;
using Microsoft.UI.Xaml.Shapes;

namespace Logros.App.Controls;

/// <summary>
/// Chispas al azar sobre una carta de la Vitrina: cada una aparece en un sitio y un momento aleatorios, titila y gira un
/// poco, se apaga y salta a otro sitio. Cada carta lleva su propio azar, así que no titilan a la vez. A diferencia de
/// <see cref="FoilSparkles"/>, no siguen la franja del holograma.
/// </summary>
/// <remarks>
/// Cada titileo es una animación del compositor; al terminar, el lote avisa y se programa el siguiente. Mientras espera
/// no hay trabajo en la interfaz. Con las animaciones de Windows desactivadas no se muestra.
/// </remarks>
public sealed partial class TwinkleSparkles : UserControl
{
    private const int Cantidad = 5;

    /// <summary>Duración de un titileo y espera entre dos, en milisegundos.</summary>
    internal const int DuraciónDelTitileo = 900;
    internal const int EsperaMínima = 700;
    internal const int EsperaMáxima = 3200;

    /// <summary>
    /// Zona donde caen las chispas, en fracciones del ancho y del alto: dentro del marco y sobre la portada, sin tapar
    /// el título ni la plataforma del pie.
    /// </summary>
    internal static readonly (float Izquierda, float Derecha, float Arriba, float Abajo) Zona = (0.12f, 0.88f, 0.06f, 0.72f);

    private readonly Canvas _lienzo = new();
    private readonly List<Chispa> _chispas = [];
    private Compositor? _compositor;

    public TwinkleSparkles()
    {
        IsHitTestVisible = false;
        AutomationProperties.SetAccessibilityView(this, AccessibilityView.Raw);
        Content = _lienzo;
        for (var i = 0; i < Cantidad; i++)
        {
            var (destello, halo) = FoilSparkles.CrearDestello(Random.Shared.Next(20, 33));
            _lienzo.Children.Add(destello);
            _chispas.Add(new Chispa(destello, halo));
        }
        VitrinaEffects.Vigilar(this, Montar, Quitar);
        // Las chispas no pisan el marco de foil de la carta.
        SizeChanged += (_, _) => Clip = ActualWidth > 8 && ActualHeight > 8
            ? new Microsoft.UI.Xaml.Media.RectangleGeometry { Rect = new Windows.Foundation.Rect(4, 4, ActualWidth - 8, ActualHeight - 8) }
            : null;
        ActualThemeChanged += (_, _) => PintarHalos();
        PintarHalos();
    }

    private void Montar()
    {
        if (_compositor is not null || !VitrinaEffects.AnimacionesHabilitadas)
            return;
        _compositor = ElementCompositionPreview.GetElementVisual(this).Compositor;
        // Un desfase inicial distinto para cada chispa, para que no empiecen juntas.
        foreach (var chispa in _chispas)
            Titilar(chispa, Random.Shared.Next(0, EsperaMáxima));
    }

    private void Titilar(Chispa chispa, int retraso)
    {
        if (_compositor is not { } compositor)
            return;
        if (!VitrinaEffects.AnimacionesHabilitadas)
        {
            Quitar();
            return;
        }

        var tamaño = (float)chispa.Destello.Width;
        var ancho = (float)ActualWidth;
        var alto = (float)ActualHeight;
        if (ancho > 0 && alto > 0)
        {
            Canvas.SetLeft(chispa.Destello, Azar(Zona.Izquierda, Zona.Derecha) * ancho - tamaño / 2);
            Canvas.SetTop(chispa.Destello, Azar(Zona.Arriba, Zona.Abajo) * alto - tamaño / 2);
        }

        var visual = chispa.Visual;
        visual.CenterPoint = new Vector3(tamaño / 2, tamaño / 2, 0);
        var duración = TimeSpan.FromMilliseconds(DuraciónDelTitileo);
        var demora = TimeSpan.FromMilliseconds(retraso);
        var pico = Azar(0.8f, 1.2f);

        var lote = compositor.CreateScopedBatch(CompositionBatchTypes.Animation);
        var opacidad = compositor.CreateScalarKeyFrameAnimation();
        opacidad.InsertKeyFrame(0, 0);
        opacidad.InsertKeyFrame(0.45f, 1);
        opacidad.InsertKeyFrame(1, 0);
        var escala = compositor.CreateVector3KeyFrameAnimation();
        escala.InsertKeyFrame(0, Vector3.Zero);
        escala.InsertKeyFrame(0.45f, new Vector3(pico, pico, 1));
        escala.InsertKeyFrame(1, Vector3.Zero);
        var giro = compositor.CreateScalarKeyFrameAnimation();
        giro.InsertKeyFrame(0, 0);
        giro.InsertKeyFrame(1, 90);
        foreach (var animación in new KeyFrameAnimation[] { opacidad, escala, giro })
        {
            animación.Duration = duración;
            animación.DelayTime = demora;
            animación.DelayBehavior = AnimationDelayBehavior.SetInitialValueBeforeDelay;
        }
        visual.StartAnimation("Opacity", opacidad);
        visual.StartAnimation("Scale", escala);
        visual.StartAnimation("RotationAngleInDegrees", giro);
        lote.End();
        chispa.Lote = lote;
        lote.Completed += (_, _) =>
        {
            // Si la carta se descargó o la chispa ya tiene otro titileo, este aviso llega tarde y no hace nada.
            if (ReferenceEquals(chispa.Lote, lote) && _compositor is not null)
                Titilar(chispa, Random.Shared.Next(EsperaMínima, EsperaMáxima));
        };
    }

    private void Quitar()
    {
        if (_compositor is null)
            return;
        _compositor = null;
        foreach (var chispa in _chispas)
        {
            chispa.Lote = null;
            chispa.Visual.StopAnimation("Opacity");
            chispa.Visual.StopAnimation("Scale");
            chispa.Visual.StopAnimation("RotationAngleInDegrees");
            chispa.Visual.Opacity = 0;
        }
    }

    private void PintarHalos()
    {
        foreach (var chispa in _chispas)
            FoilSparkles.PintarHalo(chispa.Halo, ActualTheme);
    }

    private static float Azar(float desde, float hasta) => desde + Random.Shared.NextSingle() * (hasta - desde);

    private sealed class Chispa(Grid destello, Ellipse halo)
    {
        public Grid Destello { get; } = destello;
        public Ellipse Halo { get; } = halo;
        public Visual Visual => ElementCompositionPreview.GetElementVisual(Destello);
        public CompositionScopedBatch? Lote { get; set; }
    }
}
