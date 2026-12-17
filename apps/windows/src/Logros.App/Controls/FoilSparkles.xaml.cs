using System.Numerics;
using Logros.App.Theming;
using Microsoft.UI.Composition;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Hosting;
using Microsoft.UI.Xaml.Markup;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using static System.FormattableString;

namespace Logros.App.Controls;

/// <summary>
/// Los destellos del holograma de una carta completada, repartidos por toda la carta. Siguen la franja del holograma
/// (<see cref="ChromeShine.RecorridoDelHolograma"/>): cada uno se enciende, gira y se apaga cuando la franja pasa por
/// encima. En el compositor, sin cargar la interfaz.
/// </summary>
public sealed partial class FoilSparkles : UserControl
{
    // Sitio (fracción del ancho y del alto) y tamaño de cada destello.
    private static readonly (float X, float Y, double Tamaño)[] Sitios =
    [
        (0.18f, 0.12f, 24), (0.80f, 0.22f, 28), (0.50f, 0.40f, 20), (0.14f, 0.56f, 24),
        (0.86f, 0.62f, 20), (0.36f, 0.78f, 28), (0.72f, 0.90f, 20),
    ];

    private const string Estrella = "M6,0 L7.3,4.7 L12,6 L7.3,7.3 L6,12 L4.7,7.3 L0,6 L4.7,4.7 Z";

    private readonly List<(Grid Destello, Ellipse Halo)> _destellos = [];
    private Compositor? _compositor;
    private CompositionPropertySet? _fase;

    public FoilSparkles()
    {
        InitializeComponent();
        foreach (var (_, _, tamaño) in Sitios)
        {
            var (destello, halo) = CrearDestello(tamaño);
            Lienzo.Children.Add(destello);
            _destellos.Add((destello, halo));
        }
        Loaded += (_, _) => Montar();
        Unloaded += (_, _) =>
        {
            // Al reciclar cartas puede llegar después del Loaded de su vuelta (ver ChromeShine).
            if (!IsLoaded)
                Quitar();
        };
        SizeChanged += (_, _) => Colocar();
        ActualThemeChanged += (_, _) => AplicarHalo();
        AplicarHalo();
    }

    /// <summary>Un destello apagado: una estrella de cuatro puntas sobre su halo, de <paramref name="tamaño"/> de lado.</summary>
    internal static (Grid Destello, Ellipse Halo) CrearDestello(double tamaño)
    {
        var halo = new Ellipse
        {
            Fill = new RadialGradientBrush
            {
                GradientStops = { new GradientStop { Offset = 0 }, new GradientStop { Offset = 1, Color = ThemeApplier.ColorArgb(0x00FFFFFF) } },
            },
        };
        var estrella = (Microsoft.UI.Xaml.Shapes.Path)XamlReader.Load(
            $"<Path xmlns='http://schemas.microsoft.com/winfx/2006/xaml/presentation' Data='{Estrella}' Fill='White' Stretch='Uniform' />");
        estrella.Width = estrella.Height = tamaño / 2;
        return (new Grid { Width = tamaño, Height = tamaño, Opacity = 0, Children = { halo, estrella } }, halo);
    }

    /// <summary>Pinta el halo según el tema: en el claro, lila, porque el blanco no se vería sobre el fondo claro.</summary>
    internal static void PintarHalo(Ellipse halo, ElementTheme tema)
    {
        if (halo.Fill is RadialGradientBrush { GradientStops.Count: > 0 } pincel)
            pincel.GradientStops[0].Color = ThemeApplier.ColorArgb(tema == ElementTheme.Light ? 0xC08F9BFFu : 0xC0FFFFFFu);
    }

    private void Montar()
    {
        if (_compositor is not null)
            return;
        _compositor = ElementCompositionPreview.GetElementVisual(this).Compositor;
        _fase = ChromeShine.Adquirir(_compositor);
        Colocar();
    }

    // Coloca cada destello y anima su brillo según lo cerca que pase la franja, a lo largo de la diagonal.
    private void Colocar()
    {
        if (_compositor is null || _fase is null)
            return;
        var ancho = (float)ActualWidth;
        var alto = (float)ActualHeight;
        if (ancho <= 0 || alto <= 0)
            return;
        var (mitad, tramo) = ChromeShine.RecorridoDelHolograma(ancho, alto);
        for (var i = 0; i < Sitios.Length; i++)
        {
            var (x, y, tamaño) = Sitios[i];
            var (destello, _) = _destellos[i];
            Canvas.SetLeft(destello, x * ancho - tamaño / 2);
            Canvas.SetTop(destello, y * alto - tamaño / 2);

            var visual = ElementCompositionPreview.GetElementVisual(destello);
            visual.CenterPoint = new Vector3((float)tamaño / 2, (float)tamaño / 2, 0);
            var paso = ChromeShine.DiagonalX * x * ancho + ChromeShine.DiagonalY * y * alto;
            var fuerza = Invariant($"Clamp(1 - Abs({paso} - ({ChromeShine.Referencia}.Fase * {tramo} - {mitad})) / {ancho * 0.5f}, 0, 1)");
            Animar(visual, "Opacity", fuerza);
            Animar(visual, "Scale", $"Vector3({fuerza}, {fuerza}, 1)");
            Animar(visual, "RotationAngleInDegrees", $"{ChromeShine.Referencia}.Fase * 120");
        }
    }

    private void Animar(Visual visual, string propiedad, string expresión)
    {
        var animación = _compositor!.CreateExpressionAnimation(expresión);
        animación.SetReferenceParameter(ChromeShine.Referencia, _fase);
        visual.StartAnimation(propiedad, animación);
    }

    private void Quitar()
    {
        if (_compositor is null)
            return;
        foreach (var (destello, _) in _destellos)
        {
            var visual = ElementCompositionPreview.GetElementVisual(destello);
            visual.StopAnimation("Opacity");
            visual.StopAnimation("Scale");
            visual.StopAnimation("RotationAngleInDegrees");
            visual.Opacity = 0;
        }
        ChromeShine.Liberar(_compositor);
        _compositor = null;
        _fase = null;
    }

    private void AplicarHalo()
    {
        foreach (var (_, elipse) in _destellos)
            PintarHalo(elipse, ActualTheme);
    }
}
