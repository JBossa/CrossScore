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

    public static readonly DependencyProperty CompletedProperty =
        DependencyProperty.RegisterAttached("Completed", typeof(bool), typeof(PlatformTint),
            new PropertyMetadata(false, CambióCompletado));

    public static object? GetPlatform(DependencyObject objeto) => objeto.GetValue(PlatformProperty);
    public static void SetPlatform(DependencyObject objeto, object? plataforma) => objeto.SetValue(PlatformProperty, plataforma);
    public static bool GetCompleted(DependencyObject objeto) => (bool)objeto.GetValue(CompletedProperty);
    public static void SetCompleted(DependencyObject objeto, bool completado) => objeto.SetValue(CompletedProperty, completado);

    internal static Brush CompletionBrush => (Brush)Application.Current.Resources["PincelCompletado"];

    internal static void SetProgress(FrameworkElement elemento, Platform plataforma, bool completado)
    {
        SetPlatform(elemento, plataforma);
        SetCompleted(elemento, completado);
    }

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

    private static void CambióCompletado(DependencyObject objeto, DependencyPropertyChangedEventArgs cambio)
    {
        if (objeto is FrameworkElement elemento)
            Aplicar(elemento, null);
    }

    private static void Aplicar(FrameworkElement elemento, object? args)
    {
        if (GetPlatform(elemento) is not Platform plataforma)
            return;

        // Completado: la barra (un Control) lleva el foil; el texto y los iconos, su tono plano.
        Brush pincel = !GetCompleted(elemento) ? BrushFor(plataforma, elemento.ActualTheme)
            : elemento is Control ? CompletionBrush
            : new SolidColorBrush(ChromeShine.TextColor(elemento.ActualTheme == ElementTheme.Dark));
        if (elemento is Control control)
            control.Foreground = pincel;
        else if (elemento is IconElement icono)
            icono.Foreground = pincel;
        else if (elemento is TextBlock texto)
            texto.Foreground = pincel;
        else if (elemento is Border borde)
            borde.BorderBrush = pincel;
    }
}
