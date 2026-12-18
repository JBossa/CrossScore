using Logros.App.Controls;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Logros.Presentation.Stats;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.System;
using Windows.UI;
using static System.FormattableString;

namespace Logros.App.Views;

public sealed partial class StatsBreakdownDialog : ContentDialog
{
    private readonly StatsBreakdownResult _resultado;
    private readonly uint _colorDestacado;
    private readonly AccentColor _acento;
    private readonly bool _esGrupoFoil;
    private readonly TimeZoneInfo _zona = TimeZoneInfo.Local;

    internal StatsBreakdownDialog(
        StatsBreakdownResult resultado,
        uint colorDestacado,
        AccentColor acento,
        string? glifo = null,
        string? insignia = null,
        ImageSource? logo = null,
        bool esGrupoFoil = false,
        string? búsquedaInicial = null)
    {
        InitializeComponent();
        _resultado = resultado;
        _colorDestacado = colorDestacado;
        _acento = acento;
        _esGrupoFoil = esGrupoFoil;

        Title = resultado.IsGames ? "Juegos en este grupo" : "Logros en este grupo";
        TítuloDesglose.Text = resultado.Title;
        SubtítuloDesglose.Text = resultado.Subtitle;
        TextoConteo.Text = resultado.CountSummary;

        var totalVisibles = resultado.IsGames ? resultado.Games.Count : resultado.Unlocks.Count;
        BarraBúsqueda.Visibility = totalVisibles >= 6 ? Visibility.Visible : Visibility.Collapsed;
        FiltroTexto.PlaceholderText = resultado.SearchPlaceholder;
        if (!string.IsNullOrWhiteSpace(búsquedaInicial))
            FiltroTexto.Text = búsquedaInicial;

        ConstruirInsigniaCabecera(glifo, insignia, logo);
        ActualThemeChanged += (_, _) => AplicarTintesCabecera();
        AplicarTintesCabecera();
        RenderizarLista(FiltroTexto.Text);
    }

    internal GameKey? SelectedGame { get; private set; }
    internal AchievementDetailSource? SelectedAchievement { get; private set; }
    internal string SearchText => FiltroTexto.Text;

    private bool Oscuro => ActualTheme == ElementTheme.Dark;

    private void AlAbrir(ContentDialog sender, ContentDialogOpenedEventArgs args)
    {
        Desplazamiento.MaxHeight = DialogSize.ScrollHeight(XamlRoot, 440, 260);
        AplicarTintesCabecera();
    }

    private void ConstruirInsigniaCabecera(string? glifo, string? insignia, ImageSource? logo)
    {
        ContenedorInsignia.Children.Clear();
        var colorValor = _esGrupoFoil ? ChromeShine.TextColor(Oscuro) : ThemeApplier.ColorArgb(_colorDestacado);
        var fondo = new SolidColorBrush(Color.FromArgb(Oscuro ? (byte)42 : (byte)28, colorValor.R, colorValor.G, colorValor.B));
        var borde = new SolidColorBrush(Color.FromArgb(Oscuro ? (byte)96 : (byte)76, colorValor.R, colorValor.G, colorValor.B));
        var tinta = new SolidColorBrush(colorValor);

        var marco = new Border
        {
            CornerRadius = new CornerRadius(10),
            Background = fondo,
            BorderBrush = _esGrupoFoil ? null : borde,
            BorderThickness = new Thickness(_esGrupoFoil ? 1.5 : 1),
        };
        if (_esGrupoFoil)
            ChromeShine.SetKind(marco, "Stroke");
        ContenedorInsignia.Children.Add(marco);

        if (logo is not null)
        {
            ContenedorInsignia.Children.Add(new Image
            {
                Source = logo,
                Width = 22,
                Height = 22,
                HorizontalAlignment = HorizontalAlignment.Center,
                VerticalAlignment = VerticalAlignment.Center,
            });
        }
        else if (!string.IsNullOrWhiteSpace(insignia))
        {
            ContenedorInsignia.Children.Add(new TextBlock
            {
                Text = insignia,
                FontSize = 16,
                FontWeight = FontWeights.Bold,
                Foreground = tinta,
                HorizontalAlignment = HorizontalAlignment.Center,
                VerticalAlignment = VerticalAlignment.Center,
            });
        }
        else
        {
            ContenedorInsignia.Children.Add(new FontIcon
            {
                Glyph = glifo ?? "\uE9D9",
                FontSize = 17,
                Foreground = tinta,
                HorizontalAlignment = HorizontalAlignment.Center,
                VerticalAlignment = VerticalAlignment.Center,
            });
        }
    }

    private void AplicarTintesCabecera()
    {
        var colorValor = _esGrupoFoil ? ChromeShine.TextColor(Oscuro) : ThemeApplier.ColorArgb(_colorDestacado);
        PíldoraConteo.Background = new SolidColorBrush(Color.FromArgb(Oscuro ? (byte)36 : (byte)24, colorValor.R, colorValor.G, colorValor.B));
        if (_esGrupoFoil)
        {
            PíldoraConteo.BorderBrush = null;
            PíldoraConteo.BorderThickness = new Thickness(1.5);
            ChromeShine.SetKind(PíldoraConteo, "Stroke");
        }
        else
        {
            ChromeShine.SetKind(PíldoraConteo, null);
            PíldoraConteo.BorderThickness = new Thickness(1);
            PíldoraConteo.BorderBrush = new SolidColorBrush(Color.FromArgb(Oscuro ? (byte)84 : (byte)64, colorValor.R, colorValor.G, colorValor.B));
        }
        TextoConteo.Foreground = new SolidColorBrush(colorValor);
    }

    private void AlCambiarFiltro(object sender, TextChangedEventArgs args)
    {
        if (ListaElementos is not null)
            RenderizarLista(FiltroTexto.Text);
    }

    private void RenderizarLista(string? búsqueda)
    {
        ListaElementos.Children.Clear();
        var filtrando = !string.IsNullOrWhiteSpace(búsqueda);

        if (_resultado.IsGames)
        {
            var juegos = StatsBreakdownLogic.FilterGames(_resultado.Games, búsqueda);
            foreach (var juego in juegos)
                ListaElementos.Children.Add(CrearFilaJuego(juego));

            ActualizarEstadoLista(juegos.Count, _resultado.Games.Count, filtrando, truncados: 0);
        }
        else
        {
            var logros = StatsBreakdownLogic.FilterUnlocks(_resultado.Unlocks, búsqueda);
            foreach (var logro in logros)
                ListaElementos.Children.Add(CrearFilaLogro(logro));

            ActualizarEstadoLista(logros.Count, _resultado.Unlocks.Count, filtrando, _resultado.TruncatedCount);
        }
    }

    private void ActualizarEstadoLista(int mostrados, int totalCargados, bool filtrando, int truncados)
    {
        ContadorFiltro.Visibility = filtrando ? Visibility.Visible : Visibility.Collapsed;
        if (filtrando)
            ContadorFiltro.Text = Invariant($"{Format.FormatThousands(mostrados)} de {Format.FormatThousands(totalCargados)}");

        var vacío = mostrados == 0;
        EstadoSinResultados.Visibility = vacío ? Visibility.Visible : Visibility.Collapsed;
        if (vacío)
        {
            TextoSinResultados.Text = filtrando
                ? "No hay coincidencias con tu búsqueda."
                : _resultado.EmptyMessage;
        }

        NotaLímite.Visibility = !filtrando && truncados > 0 ? Visibility.Visible : Visibility.Collapsed;
        if (!filtrando && truncados > 0)
        {
            NotaLímite.Text = Invariant($"Mostrando {Format.FormatThousands(totalCargados)} de {Format.FormatThousands(_resultado.TotalCount)} logros.");
        }
    }

    private Button CrearFilaJuego(StatsBreakdownGameItem juego)
    {
        var esCompletado = juego.Total > 0 && juego.Earned >= juego.Total;
        var portada = new CoverImage
        {
            Url = juego.CoverUrl,
            Width = 40,
            Height = 54,
            IsCompleted = esCompletado,
            ImageStretch = Stretch.Uniform,
        };
        AutomationProperties.SetAccessibilityView(portada, AccessibilityView.Raw);

        var título = new TextBlock
        {
            Text = juego.Title,
            Style = (Style)Resources["TextoFuerte"],
            TextTrimming = TextTrimming.CharacterEllipsis,
            MaxLines = 2,
        };

        var filaPlataforma = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 6,
            VerticalAlignment = VerticalAlignment.Center,
        };
        var logo = new Image
        {
            Source = new BitmapImage(PlatformAssets.Logo(juego.Platform)),
            Width = 14,
            Height = 14,
            VerticalAlignment = VerticalAlignment.Center,
        };
        AutomationProperties.SetAccessibilityView(logo, AccessibilityView.Raw);
        var nombrePlat = new TextBlock
        {
            Text = StatsLogic.PlatformDisplayName(juego.Platform),
            FontSize = 12,
            VerticalAlignment = VerticalAlignment.Center,
        };
        PlatformTint.SetPlatform(nombrePlat, juego.Platform);
        filaPlataforma.Children.Add(logo);
        filaPlataforma.Children.Add(nombrePlat);
        if (!string.IsNullOrWhiteSpace(juego.SubPlatform))
        {
            filaPlataforma.Children.Add(new Border
            {
                Style = (Style)Resources["Píldora"],
                Padding = new Thickness(7, 1, 7, 1),
                Child = new TextBlock
                {
                    Text = juego.SubPlatform,
                    FontSize = 11,
                    Style = (Style)Resources["Descripción"],
                },
            });
        }

        var info = new StackPanel
        {
            VerticalAlignment = VerticalAlignment.Center,
            Spacing = 4,
            Children = { título, filaPlataforma },
        };

        var pctRedondeado = (int)Math.Round(juego.Percent, MidpointRounding.AwayFromZero);
        var progresoPanel = new StackPanel
        {
            VerticalAlignment = VerticalAlignment.Center,
            HorizontalAlignment = HorizontalAlignment.Right,
            Spacing = 4,
            MinWidth = 104,
        };

        var filaPct = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 6,
            HorizontalAlignment = HorizontalAlignment.Right,
            VerticalAlignment = VerticalAlignment.Center,
        };
        if (juego.Rank is { } rango)
        {
            var esRangoFoil = rango == Rank.S || esCompletado;
            var colorRango = esRangoFoil
                ? ChromeShine.TextColor(Oscuro)
                : ThemeApplier.ColorArgb(StatsFormat.RankColor(rango, Oscuro, _acento));
            var insigniaRango = new Border
            {
                Width = 22,
                Height = 22,
                CornerRadius = new CornerRadius(6),
                Background = new SolidColorBrush(Color.FromArgb(Oscuro ? (byte)44 : (byte)30, colorRango.R, colorRango.G, colorRango.B)),
                BorderBrush = esRangoFoil ? null : new SolidColorBrush(Color.FromArgb(Oscuro ? (byte)96 : (byte)76, colorRango.R, colorRango.G, colorRango.B)),
                BorderThickness = new Thickness(esRangoFoil ? 1.5 : 1),
                Child = new TextBlock
                {
                    Text = rango.ToString(),
                    FontSize = 11,
                    FontWeight = FontWeights.Bold,
                    Foreground = new SolidColorBrush(colorRango),
                    HorizontalAlignment = HorizontalAlignment.Center,
                    VerticalAlignment = VerticalAlignment.Center,
                },
            };
            if (esRangoFoil)
                ChromeShine.SetKind(insigniaRango, "Stroke");
            filaPct.Children.Add(insigniaRango);
        }

        var textoPct = new TextBlock
        {
            Text = juego.Total > 0 ? Invariant($"{pctRedondeado}%") : "—",
            FontSize = 13,
            FontWeight = FontWeights.SemiBold,
            VerticalAlignment = VerticalAlignment.Center,
        };
        if (esCompletado)
            textoPct.Foreground = new SolidColorBrush(ChromeShine.TextColor(Oscuro));
        filaPct.Children.Add(textoPct);
        progresoPanel.Children.Add(filaPct);

        if (juego.Total > 0)
        {
            var barra = new FoilProgressBar
            {
                Width = 96,
                BarHeight = 5,
                Platform = juego.Platform,
                Percent = juego.Percent,
                IsCompleted = esCompletado,
            };
            progresoPanel.Children.Add(barra);

            var conteo = new TextBlock
            {
                Text = Invariant($"{Format.FormatThousands(juego.Earned)}/{Format.FormatThousands(juego.Total)}"),
                Style = (Style)Resources["Descripción"],
                HorizontalAlignment = HorizontalAlignment.Right,
            };
            progresoPanel.Children.Add(conteo);
        }

        var flecha = new FontIcon { Glyph = "\uE76C", FontSize = 11, VerticalAlignment = VerticalAlignment.Center, Opacity = 0.6 };
        AutomationProperties.SetAccessibilityView(flecha, AccessibilityView.Raw);

        var fila = new Grid
        {
            ColumnSpacing = 12,
            ColumnDefinitions =
            {
                new ColumnDefinition { Width = GridLength.Auto },
                new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) },
                new ColumnDefinition { Width = GridLength.Auto },
                new ColumnDefinition { Width = GridLength.Auto },
            },
        };
        fila.Children.Add(portada);
        Grid.SetColumn(info, 1);
        fila.Children.Add(info);
        Grid.SetColumn(progresoPanel, 2);
        fila.Children.Add(progresoPanel);
        Grid.SetColumn(flecha, 3);
        fila.Children.Add(flecha);

        var botón = new Button
        {
            Style = (Style)Resources["FilaInteractiva"],
            Content = fila,
        };
        AutomationProperties.SetName(botón,
            Invariant($"{juego.Title} · {StatsLogic.PlatformDisplayName(juego.Platform)} · {pctRedondeado}%"));
        botón.Click += (_, _) =>
        {
            SelectedGame = juego.Key;
            Hide();
        };
        return botón;
    }

    private Button CrearFilaLogro(StatsBreakdownUnlockItem logro)
    {
        var icono = new CoverImage
        {
            Url = logro.Source.Icono,
            Width = 40,
            Height = 40,
        };
        AutomationProperties.SetAccessibilityView(icono, AccessibilityView.Raw);

        var encabezado = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 6,
            VerticalAlignment = VerticalAlignment.Center,
        };
        encabezado.Children.Add(new TextBlock
        {
            Text = logro.Source.Nombre,
            Style = (Style)Resources["TextoFuerte"],
            TextTrimming = TextTrimming.CharacterEllipsis,
            MaxLines = 1,
        });
        if (logro.IsHardcore)
        {
            encabezado.Children.Add(new Border
            {
                Style = (Style)Resources["PíldoraHardcore"],
                Child = new TextBlock { Text = "HC", Style = (Style)Resources["TextoHardcore"] },
            });
        }

        var subtexto = logro.UnlockedAtMs != Instants.UnknownUnlockTimeMs
            ? $"{logro.Source.Juego} · {Format.FormatUnlockTime(logro.UnlockedAtMs, _zona)}"
            : logro.Source.Juego;

        var filaJuego = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 6,
            VerticalAlignment = VerticalAlignment.Center,
        };
        var logo = new Image
        {
            Source = new BitmapImage(PlatformAssets.Logo(logro.Platform)),
            Width = 14,
            Height = 14,
            VerticalAlignment = VerticalAlignment.Center,
        };
        AutomationProperties.SetAccessibilityView(logo, AccessibilityView.Raw);
        filaJuego.Children.Add(logo);
        filaJuego.Children.Add(new TextBlock
        {
            Text = subtexto,
            Style = (Style)Resources["Descripción"],
            TextTrimming = TextTrimming.CharacterEllipsis,
            MaxLines = 1,
        });

        var info = new StackPanel
        {
            VerticalAlignment = VerticalAlignment.Center,
            Spacing = 3,
            Children = { encabezado, filaJuego },
        };

        FrameworkElement? bloqueRareza = null;
        if (logro.RarityPercent is double pct && logro.RarityCategory is Rarity cat)
        {
            var color = ThemeApplier.ColorArgb(StatsFormat.RarityColor(cat, Oscuro, _acento));
            bloqueRareza = new Border
            {
                Style = (Style)Resources["Píldora"],
                Padding = new Thickness(9, 4, 9, 4),
                MinWidth = 76,
                Child = new StackPanel
                {
                    Spacing = 1,
                    HorizontalAlignment = HorizontalAlignment.Center,
                    Children =
                    {
                        new TextBlock
                        {
                            Text = $"{Format.FormatOneDecimal(pct)}%",
                            FontSize = 12,
                            FontWeight = FontWeights.SemiBold,
                            Foreground = new SolidColorBrush(color),
                            HorizontalAlignment = HorizontalAlignment.Center,
                        },
                        new TextBlock
                        {
                            Text = Format.RarityName(cat),
                            FontSize = 10,
                            Style = (Style)Resources["Descripción"],
                            HorizontalAlignment = HorizontalAlignment.Center,
                        },
                    },
                },
            };
        }

        var flecha = new FontIcon { Glyph = "\uE76C", FontSize = 11, VerticalAlignment = VerticalAlignment.Center, Opacity = 0.6 };
        AutomationProperties.SetAccessibilityView(flecha, AccessibilityView.Raw);

        var fila = new Grid
        {
            ColumnSpacing = 12,
            ColumnDefinitions =
            {
                new ColumnDefinition { Width = GridLength.Auto },
                new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) },
                new ColumnDefinition { Width = GridLength.Auto },
                new ColumnDefinition { Width = GridLength.Auto },
            },
        };
        fila.Children.Add(icono);
        Grid.SetColumn(info, 1);
        fila.Children.Add(info);
        if (bloqueRareza is not null)
        {
            Grid.SetColumn(bloqueRareza, 2);
            fila.Children.Add(bloqueRareza);
        }
        Grid.SetColumn(flecha, 3);
        fila.Children.Add(flecha);

        var botón = new Button
        {
            Style = (Style)Resources["FilaInteractiva"],
            Content = fila,
        };
        AutomationProperties.SetName(botón, $"{logro.Source.Nombre} · {logro.Source.Juego}");
        botón.Click += (_, _) =>
        {
            SelectedAchievement = logro.Source;
            Hide();
        };
        return botón;
    }

    private void AlPulsarTecla(object sender, KeyRoutedEventArgs args)
    {
        if (args.Key is not (VirtualKey.Escape or VirtualKey.GamepadB or VirtualKey.GoBack))
            return;

        args.Handled = true;
        Hide();
    }
}
