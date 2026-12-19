using Logros.App.Controls;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Stats;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Windows.System;
using Windows.UI;

namespace Logros.App.Views;

public sealed partial class StatsGuideDialog : ContentDialog
{
    private readonly AccentColor _acento;

    internal StatsGuideDialog(AccentColor acento)
    {
        InitializeComponent();
        _acento = acento;
        ActualThemeChanged += (_, _) => PoblarEscalas();
        PoblarEscalas();
    }

    private bool Oscuro => ActualTheme == ElementTheme.Dark;

    private void AlAbrir(ContentDialog sender, ContentDialogOpenedEventArgs args)
    {
        Desplazamiento.MaxHeight = DialogSize.ScrollHeight(XamlRoot, 560, 140);
        PoblarEscalas();
    }

    private void PoblarEscalas()
    {
        PíldorasRangos.Children.Clear();
        foreach (var rango in new[] { Rank.S, Rank.A, Rank.B, Rank.C, Rank.D, Rank.E, Rank.F })
        {
            var color = StatsFormat.RankColor(rango, Oscuro, _acento);
            PíldorasRangos.Children.Add(CrearPíldora(rango.ToString(), StatsLogic.RankRangeCaption(rango), color, esFoil: rango == Rank.S));
        }

        PíldorasRareza.Children.Clear();
        foreach (var rareza in new[] { Rarity.UltraRare, Rarity.VeryRare, Rarity.Rare, Rarity.Uncommon, Rarity.Common })
        {
            var color = StatsFormat.RarityColor(rareza, Oscuro, _acento);
            PíldorasRareza.Children.Add(CrearPíldora(Format.RarityName(rareza), StatsLogic.RarityRangeCaption(rareza), color));
        }
    }

    private Border CrearPíldora(string título, string rango, uint colorArgb, bool esFoil = false)
    {
        var color = esFoil ? ChromeShine.TextColor(Oscuro) : ThemeApplier.ColorArgb(colorArgb);
        var píldora = new Border
        {
            CornerRadius = new CornerRadius(10),
            Padding = new Thickness(9, 4, 9, 4),
            BorderThickness = new Thickness(esFoil ? 1.5 : 1),
            Background = new SolidColorBrush(Color.FromArgb(Oscuro ? (byte)36 : (byte)24, color.R, color.G, color.B)),
            BorderBrush = esFoil ? null : new SolidColorBrush(Color.FromArgb(Oscuro ? (byte)84 : (byte)64, color.R, color.G, color.B)),
            Child = new StackPanel
            {
                Orientation = Orientation.Horizontal,
                Spacing = 6,
                VerticalAlignment = VerticalAlignment.Center,
                Children =
                {
                    new TextBlock
                    {
                        Text = título,
                        FontSize = 12,
                        FontWeight = FontWeights.SemiBold,
                        Foreground = new SolidColorBrush(color),
                        VerticalAlignment = VerticalAlignment.Center,
                    },
                    new TextBlock
                    {
                        Text = rango,
                        FontSize = 11,
                        Style = (Style)Resources["Descripción"],
                        VerticalAlignment = VerticalAlignment.Center,
                    },
                },
            },
        };
        if (esFoil)
            ChromeShine.SetKind(píldora, "Stroke");
        return píldora;
    }

    private void AlPulsarTecla(object sender, KeyRoutedEventArgs args)
    {
        if (args.Key is not (VirtualKey.Escape or VirtualKey.GamepadB or VirtualKey.GoBack))
            return;

        args.Handled = true;
        Hide();
    }
}
