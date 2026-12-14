using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace Logros.App.Controls;

public sealed partial class ShowcaseFrame : UserControl
{
    public static readonly DependencyProperty UrlProperty =
        DependencyProperty.Register(nameof(Url), typeof(string), typeof(ShowcaseFrame),
            new PropertyMetadata(null, (objeto, _) => ((ShowcaseFrame)objeto).Portada.Url = ((ShowcaseFrame)objeto).Url));

    public static readonly DependencyProperty FallbackUrlProperty =
        DependencyProperty.Register(nameof(FallbackUrl), typeof(string), typeof(ShowcaseFrame),
            new PropertyMetadata(null, (objeto, _) => ((ShowcaseFrame)objeto).Portada.FallbackUrl = ((ShowcaseFrame)objeto).FallbackUrl));

    public ShowcaseFrame() => InitializeComponent();

    public string? Url
    {
        get => (string?)GetValue(UrlProperty);
        set => SetValue(UrlProperty, value);
    }

    public string? FallbackUrl
    {
        get => (string?)GetValue(FallbackUrlProperty);
        set => SetValue(FallbackUrlProperty, value);
    }
}
