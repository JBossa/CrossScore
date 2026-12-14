using System.Numerics;
using Logros.App.Theming;
using Microsoft.UI.Composition;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Hosting;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using static System.FormattableString;

namespace Logros.App.Controls;

/// <summary>
/// Los destellos de las esquinas de una carta completada. Siguen la fase de la franja del foil
/// (<see cref="ChromeShine.Adquirir"/>): cada uno salta, gira y se apaga cuando la franja pasa por su sitio.
/// </summary>
public sealed partial class FoilSparkles : UserControl
{
    private const float Ventana = 0.18f;
    private Compositor? _compositor;

    public FoilSparkles()
    {
        InitializeComponent();
        Loaded += (_, _) => Montar();
        Unloaded += (_, _) => Quitar();
        ActualThemeChanged += (_, _) => AplicarHalo();
        AplicarHalo();
    }

    private (FrameworkElement Destello, float Momento)[] Destellos => [(Destello1, 0.3f), (Destello2, 0.5f), (Destello3, 0.7f)];

    private void Montar()
    {
        if (_compositor is not null)
            return;
        _compositor = ElementCompositionPreview.GetElementVisual(this).Compositor;
        var fase = ChromeShine.Adquirir(_compositor);
        foreach (var (destello, momento) in Destellos)
        {
            var visual = ElementCompositionPreview.GetElementVisual(destello);
            visual.CenterPoint = new Vector3((float)destello.Width / 2, (float)destello.Height / 2, 0);
            var fuerza = Invariant($"Clamp(1 - Abs({ChromeShine.Referencia}.Fase - {momento}) / {Ventana}, 0, 1)");
            Animar(visual, "Opacity", fuerza, fase);
            Animar(visual, "Scale", $"Vector3({fuerza}, {fuerza}, 1)", fase);
            Animar(visual, "RotationAngleInDegrees", $"{ChromeShine.Referencia}.Fase * 90", fase);
        }
    }

    private void Animar(Visual visual, string propiedad, string expresión, CompositionPropertySet fase)
    {
        var animación = _compositor!.CreateExpressionAnimation(expresión);
        animación.SetReferenceParameter(ChromeShine.Referencia, fase);
        visual.StartAnimation(propiedad, animación);
    }

    private void Quitar()
    {
        if (_compositor is null)
            return;
        foreach (var (destello, _) in Destellos)
        {
            var visual = ElementCompositionPreview.GetElementVisual(destello);
            visual.StopAnimation("Opacity");
            visual.StopAnimation("Scale");
            visual.StopAnimation("RotationAngleInDegrees");
            visual.Opacity = 0;
        }
        ChromeShine.Liberar(_compositor);
        _compositor = null;
    }

    // En el tema claro, un halo lila: el blanco no se vería sobre el fondo claro.
    private void AplicarHalo()
    {
        var halo = ActualTheme == ElementTheme.Light ? 0xC08F9BFFu : 0xC0FFFFFFu;
        foreach (var elipse in new[] { Halo1, Halo2, Halo3 })
        {
            if (elipse.Fill is RadialGradientBrush { GradientStops.Count: > 0 } pincel)
                pincel.GradientStops[0].Color = ThemeApplier.ColorArgb(halo);
        }
    }
}
