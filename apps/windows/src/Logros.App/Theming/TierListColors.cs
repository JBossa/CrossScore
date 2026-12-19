using System.Globalization;
using Microsoft.UI.Xaml.Media;

namespace Logros.App.Theming;

public static class TierListColors
{
    public static SolidColorBrush Pincel(string color) => new(ThemeApplier.ColorArgb(
        0xFF000000 | uint.Parse(color.AsSpan(1), NumberStyles.HexNumber, CultureInfo.InvariantCulture)));
}
