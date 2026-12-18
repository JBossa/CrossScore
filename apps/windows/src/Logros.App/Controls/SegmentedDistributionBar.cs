using Logros.App.Theming;
using Logros.Presentation.Common;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using static System.FormattableString;

namespace Logros.App.Controls;

internal readonly record struct DistributionSegment(string Etiqueta, int Cantidad, double Fracción, uint Color, bool EsFoil = false);

/// <summary>
/// Barra apilada horizontal para visualizar proporciones completas de un vistazo antes del desglose fila a fila.
/// </summary>
internal sealed class SegmentedDistributionBar : Grid
{
    public SegmentedDistributionBar(IEnumerable<DistributionSegment> segmentos)
    {
        var visibles = segmentos.Where(s => s.Cantidad > 0 && s.Fracción > 0).ToArray();
        Height = 10;
        ColumnSpacing = 2;
        AutomationProperties.SetAccessibilityView(this, AccessibilityView.Raw);

        if (visibles.Length == 0)
        {
            Visibility = Visibility.Collapsed;
            return;
        }

        for (var i = 0; i < visibles.Length; i++)
        {
            var seg = visibles[i];
            ColumnDefinitions.Add(new ColumnDefinition
            {
                Width = new GridLength(Math.Max(0.018, seg.Fracción), GridUnitType.Star),
            });

            var radioIzq = i == 0 ? 5 : 2;
            var radioDer = i == visibles.Length - 1 ? 5 : 2;
            var trozo = new Border
            {
                Height = 10,
                CornerRadius = new CornerRadius(radioIzq, radioDer, radioDer, radioIzq),
                Background = seg.EsFoil ? null : new SolidColorBrush(ThemeApplier.ColorArgb(seg.Color)),
            };
            if (seg.EsFoil)
                ChromeShine.SetKind(trozo, "Fill");
            var porcentaje = Math.Round(Math.Clamp(seg.Fracción, 0, 1) * 100, MidpointRounding.AwayFromZero);
            ToolTipService.SetToolTip(trozo, Invariant($"{seg.Etiqueta}: {Format.FormatThousands(seg.Cantidad)} ({porcentaje}%)"));
            SetColumn(trozo, i);
            Children.Add(trozo);
        }
    }
}
