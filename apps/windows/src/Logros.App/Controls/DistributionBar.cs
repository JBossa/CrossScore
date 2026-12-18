using Logros.App.Theming;
using Logros.Presentation.Common;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using Windows.UI;
using static System.FormattableString;

namespace Logros.App.Controls;

/// <summary>
/// Fila horizontal de distribución estilo Fluent 2: indicador visual (logo, insignia o punto),
/// etiqueta + subtítulo opcional, barra redondeada proporcional y conteo/porcentaje alineados.
/// </summary>
internal sealed class DistributionBar : Grid
{
    public DistributionBar(
        string etiqueta,
        int cantidad,
        double fracción,
        uint color,
        ImageSource? logo = null,
        double? maxAnchoEtiqueta = null,
        string? subtítulo = null,
        string? insignia = null,
        bool oscuro = true,
        Style? estiloSecundario = null,
        Style? estiloPista = null,
        bool esFoil = false)
    {
        var colorValor = esFoil ? ChromeShine.TextColor(oscuro) : ThemeApplier.ColorArgb(color);
        var pincelColor = new SolidColorBrush(colorValor);
        var anchoEtiqueta = maxAnchoEtiqueta ?? (logo is not null ? 156 : insignia is not null ? 132 : 142);
        var porcentaje = Math.Round(Math.Clamp(fracción, 0, 1) * 100, MidpointRounding.AwayFromZero);

        ColumnSpacing = 12;
        MinHeight = string.IsNullOrWhiteSpace(subtítulo) ? 26 : 34;
        ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(anchoEtiqueta) });
        ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto, MinWidth = 92 });

        var encabezado = CrearEncabezado(etiqueta, subtítulo, logo, insignia, colorValor, pincelColor, oscuro, estiloSecundario, esFoil);
        Children.Add(encabezado);

        var barra = CrearBarraProporcional(cantidad, fracción, pincelColor, oscuro, estiloPista, esFoil);
        SetColumn(barra, 1);
        Children.Add(barra);

        var valores = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 6,
            HorizontalAlignment = HorizontalAlignment.Right,
            VerticalAlignment = VerticalAlignment.Center,
        };
        valores.Children.Add(new TextBlock
        {
            Text = Format.FormatThousands(cantidad),
            FontWeight = FontWeights.SemiBold,
            FontSize = 13,
            VerticalAlignment = VerticalAlignment.Center,
        });
        var textoPorcentaje = new TextBlock
        {
            Text = Invariant($"{porcentaje}%"),
            FontSize = 12,
            MinWidth = 34,
            TextAlignment = TextAlignment.Right,
            VerticalAlignment = VerticalAlignment.Center,
        };
        AplicarSecundario(textoPorcentaje, estiloSecundario, oscuro);
        valores.Children.Add(textoPorcentaje);
        SetColumn(valores, 2);
        Children.Add(valores);

        var descripción = string.IsNullOrWhiteSpace(subtítulo)
            ? Invariant($"{etiqueta}: {Format.FormatThousands(cantidad)} ({porcentaje}%)")
            : Invariant($"{etiqueta} ({subtítulo}): {Format.FormatThousands(cantidad)} ({porcentaje}%)");
        AutomationProperties.SetName(this, descripción);
        ToolTipService.SetToolTip(this, descripción);
    }

    private static Grid CrearEncabezado(
        string etiqueta,
        string? subtítulo,
        ImageSource? logo,
        string? insignia,
        Color colorValor,
        SolidColorBrush pincelColor,
        bool oscuro,
        Style? estiloSecundario,
        bool esFoil)
    {
        var fila = new Grid
        {
            ColumnSpacing = 8,
            VerticalAlignment = VerticalAlignment.Center,
            ColumnDefinitions =
            {
                new ColumnDefinition { Width = GridLength.Auto },
                new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) },
            },
        };

        FrameworkElement indicador;
        if (logo is not null)
        {
            indicador = new Image
            {
                Source = logo,
                Width = 18,
                Height = 18,
                Stretch = Stretch.Uniform,
                VerticalAlignment = VerticalAlignment.Center,
            };
        }
        else if (!string.IsNullOrWhiteSpace(insignia))
        {
            var fondoInsignia = Color.FromArgb(oscuro ? (byte)44 : (byte)32, colorValor.R, colorValor.G, colorValor.B);
            var bordeInsignia = Color.FromArgb(oscuro ? (byte)96 : (byte)76, colorValor.R, colorValor.G, colorValor.B);
            var marco = new Border
            {
                Width = 24,
                Height = 24,
                CornerRadius = new CornerRadius(7),
                Background = new SolidColorBrush(fondoInsignia),
                BorderBrush = esFoil ? null : new SolidColorBrush(bordeInsignia),
                BorderThickness = new Thickness(esFoil ? 1.5 : 1),
                VerticalAlignment = VerticalAlignment.Center,
                Child = new TextBlock
                {
                    Text = insignia,
                    FontSize = 12,
                    FontWeight = FontWeights.Bold,
                    Foreground = pincelColor,
                    HorizontalAlignment = HorizontalAlignment.Center,
                    VerticalAlignment = VerticalAlignment.Center,
                },
            };
            if (esFoil)
                ChromeShine.SetKind(marco, "Stroke");
            indicador = marco;
        }
        else if (esFoil)
        {
            var puntoFoil = new Border
            {
                Width = 9,
                Height = 9,
                CornerRadius = new CornerRadius(4.5),
                VerticalAlignment = VerticalAlignment.Center,
            };
            ChromeShine.SetKind(puntoFoil, "Disc");
            indicador = puntoFoil;
        }
        else
        {
            indicador = new Ellipse
            {
                Width = 8,
                Height = 8,
                Fill = pincelColor,
                VerticalAlignment = VerticalAlignment.Center,
            };
        }
        AutomationProperties.SetAccessibilityView(indicador, AccessibilityView.Raw);
        fila.Children.Add(indicador);

        var textos = new StackPanel
        {
            Spacing = 0,
            VerticalAlignment = VerticalAlignment.Center,
        };
        textos.Children.Add(new TextBlock
        {
            Text = etiqueta,
            FontSize = 13,
            TextTrimming = TextTrimming.CharacterEllipsis,
            TextWrapping = TextWrapping.NoWrap,
        });
        if (!string.IsNullOrWhiteSpace(subtítulo))
        {
            var sub = new TextBlock
            {
                Text = subtítulo,
                FontSize = 11,
                TextTrimming = TextTrimming.CharacterEllipsis,
                TextWrapping = TextWrapping.NoWrap,
            };
            AplicarSecundario(sub, estiloSecundario, oscuro);
            textos.Children.Add(sub);
        }
        SetColumn(textos, 1);
        fila.Children.Add(textos);
        return fila;
    }

    private static void AplicarSecundario(TextBlock texto, Style? estiloSecundario, bool oscuro)
    {
        if (estiloSecundario is not null)
            texto.Style = estiloSecundario;
        else
            texto.Foreground = new SolidColorBrush(ThemeApplier.ColorArgb(oscuro ? 0xC4FFFFFFu : 0x9E000000u));
    }

    private static Grid CrearBarraProporcional(
        int cantidad,
        double fracción,
        SolidColorBrush pincelColor,
        bool oscuro,
        Style? estiloPista,
        bool esFoil)
    {
        var f = Math.Clamp(fracción, 0, 1);
        var contenedor = new Grid
        {
            Height = 8,
            VerticalAlignment = VerticalAlignment.Center,
        };
        AutomationProperties.SetAccessibilityView(contenedor, AccessibilityView.Raw);

        var pista = new Border
        {
            CornerRadius = new CornerRadius(4),
            Height = 8,
        };
        if (estiloPista is not null)
            pista.Style = estiloPista;
        else
            pista.Background = new SolidColorBrush(ThemeApplier.ColorArgb(oscuro ? 0x1EFFFFFFu : 0x16000000u));
        contenedor.Children.Add(pista);

        if (cantidad > 0 && f > 0)
        {
            var relleno = new Border
            {
                CornerRadius = new CornerRadius(4),
                Height = 8,
                MinWidth = 6,
                Background = esFoil ? null : pincelColor,
                HorizontalAlignment = HorizontalAlignment.Stretch,
            };
            if (esFoil)
                ChromeShine.SetKind(relleno, "Fill");

            if (f >= 0.999)
            {
                contenedor.Children.Add(relleno);
            }
            else
            {
                var proporción = new Grid
                {
                    ColumnDefinitions =
                    {
                        new ColumnDefinition { Width = new GridLength(f, GridUnitType.Star) },
                        new ColumnDefinition { Width = new GridLength(1 - f, GridUnitType.Star) },
                    },
                };
                proporción.Children.Add(relleno);
                contenedor.Children.Add(proporción);
            }
        }

        return contenedor;
    }
}
