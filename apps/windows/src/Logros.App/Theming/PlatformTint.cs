using Logros.Core.Ffi;
using Logros.Presentation.Stats;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;

namespace Logros.App.Theming;

public static class PlatformTint
{
    public static readonly DependencyProperty PlatformProperty =
        DependencyProperty.RegisterAttached("Platform", typeof(object), typeof(PlatformTint),
            new PropertyMetadata(null, CambióPlataforma));

    public static object? GetPlatform(DependencyObject objeto) => objeto.GetValue(PlatformProperty);
    public static void SetPlatform(DependencyObject objeto, object? plataforma) => objeto.SetValue(PlatformProperty, plataforma);

    internal static SolidColorBrush BrushFor(Platform plataforma, ElementTheme tema) =>
        new(ThemeApplier.ColorArgb(StatsFormat.PlatformColor(plataforma, tema == ElementTheme.Dark)));

    private static void CambióPlataforma(DependencyObject objeto, DependencyPropertyChangedEventArgs cambio)
    {
        if (objeto is not FrameworkElement elemento)
            return;

        elemento.ActualThemeChanged -= Aplicar;
        if (cambio.NewValue is Platform)
        {
            elemento.ActualThemeChanged += Aplicar;
            Aplicar(elemento, null);
        }
    }

    private static void Aplicar(FrameworkElement elemento, object? args)
    {
        if (GetPlatform(elemento) is not Platform plataforma)
            return;

        var pincel = BrushFor(plataforma, elemento.ActualTheme);
        if (elemento is Control control)
            control.Foreground = pincel;
        else if (elemento is IconElement icono)
            icono.Foreground = pincel;
        else if (elemento is TextBlock texto)
            texto.Foreground = pincel;
    }
}
