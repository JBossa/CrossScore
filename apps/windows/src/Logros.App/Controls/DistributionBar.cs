// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/stats/parts/DistributionCards.kt.
using Logros.App.Theming;
using Logros.Presentation.Common;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using static System.FormattableString;

namespace Logros.App.Controls;

internal sealed class DistributionBar : Grid
{
    public DistributionBar(string etiqueta, int cantidad, double fracción, uint color, ImageSource? logo = null, double? maxAnchoEtiqueta = null)
    {
        ColumnSpacing = 8;
        ColumnDefinitions.Add(new ColumnDefinition { MaxWidth = maxAnchoEtiqueta ?? (logo is null ? 112 : 146) });
        ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(2, GridUnitType.Star) });
        ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

        var nombre = new TextBlock { Text = etiqueta, TextWrapping = TextWrapping.Wrap, VerticalAlignment = VerticalAlignment.Center };
        var porcentaje = Math.Round(fracción * 100, MidpointRounding.AwayFromZero);
        var valor = new TextBlock
        {
            Text = Invariant($"{Format.FormatThousands(cantidad)} ({porcentaje}%)"),
            HorizontalAlignment = HorizontalAlignment.Right,
            VerticalAlignment = VerticalAlignment.Center,
        };
        var barra = new ProgressBar
        {
            Maximum = 1,
            Value = Math.Clamp(fracción, 0, 1),
            Foreground = new SolidColorBrush(ThemeApplier.ColorArgb(color)),
            VerticalAlignment = VerticalAlignment.Center,
        };
        AutomationProperties.SetAccessibilityView(barra, AccessibilityView.Raw);
        SetColumn(barra, 1);
        SetColumn(valor, 2);
        if (logo is null)
        {
            Children.Add(nombre);
        }
        else
        {
            var icono = new Image { Source = logo, Width = 16, Height = 16, VerticalAlignment = VerticalAlignment.Center };
            AutomationProperties.SetAccessibilityView(icono, AccessibilityView.Raw);
            var rótulo = new Grid
            {
                ColumnSpacing = 8,
                ColumnDefinitions = { new ColumnDefinition { Width = GridLength.Auto }, new ColumnDefinition() },
                Children = { icono, nombre },
            };
            SetColumn(nombre, 1);
            Children.Add(rótulo);
        }
        Children.Add(barra);
        Children.Add(valor);
    }
}
