using Logros.App.Controls;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Logros.Presentation.Stats;
using Microsoft.UI.Input;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Windows.System;
using Windows.UI;
using Windows.UI.Core;
using static System.FormattableString;

namespace Logros.App.Views;

public sealed record BreakdownGameRowVm(
    GameKey Key,
    string Title,
    string? CoverUrl,
    Platform Platform,
    ImageSource PlatformLogo,
    string PlatformName,
    string SubPlatform,
    Visibility ShowSubPlatform,
    bool IsCompleted,
    double Percent,
    string PercentText,
    Brush? PercentBrush,
    string CountText,
    Visibility ShowProgress,
    Visibility ShowRank,
    string RankText,
    Brush RankForeground,
    Brush RankBackground,
    Brush? RankBorderBrush,
    Thickness RankBorderThickness,
    string? RankShineKind,
    string AccessibleName);

public sealed record BreakdownUnlockRowVm(
    AchievementDetailSource Source,
    string Name,
    string? IconUrl,
    ImageSource PlatformLogo,
    string Subtext,
    Visibility ShowHardcore,
    Visibility ShowRarity,
    string RarityPercentText,
    string RarityName,
    Brush? RarityBrush,
    string AccessibleName);

public sealed partial class StatsBreakdownDialog : ContentDialog
{
    private readonly StatsBreakdownResult _resultado;
    private readonly Func<GameKey, Task<(GameDetailData? Datos, GameArt? Arte)>> _leerDetalle;
    private readonly uint _colorDestacado;
    private readonly AccentColor _acento;
    private readonly bool _esGrupoFoil;
    private readonly string _títuloLista;
    private readonly TimeZoneInfo _zona = TimeZoneInfo.Local;
    private readonly string? _glifo;
    private readonly string? _insignia;
    private readonly ImageSource? _logo;
    private AchievementDetailSource? _logroAbierto;

    internal StatsBreakdownDialog(
        StatsBreakdownResult resultado,
        Func<GameKey, Task<(GameDetailData? Datos, GameArt? Arte)>> leerDetalle,
        uint colorDestacado,
        AccentColor acento,
        string? glifo = null,
        string? insignia = null,
        ImageSource? logo = null,
        bool esGrupoFoil = false)
    {
        InitializeComponent();
        _resultado = resultado;
        _leerDetalle = leerDetalle;
        _colorDestacado = colorDestacado;
        _acento = acento;
        _esGrupoFoil = esGrupoFoil;
        _glifo = glifo;
        _insignia = insignia;
        _logo = logo;
        _títuloLista = resultado.IsGames ? "Juegos en este grupo" : "Logros en este grupo";

        TítuloVentana.Text = _títuloLista;
        TítuloDesglose.Text = resultado.Title;
        SubtítuloDesglose.Text = resultado.Subtitle;
        TextoConteo.Text = resultado.CountSummary;

        var totalVisibles = resultado.IsGames ? resultado.Games.Count : resultado.Unlocks.Count;
        BarraBúsqueda.Visibility = totalVisibles >= 6 ? Visibility.Visible : Visibility.Collapsed;
        FiltroTexto.PlaceholderText = resultado.SearchPlaceholder;

        ConstruirInsigniaCabecera();
        ActualThemeChanged += (_, _) =>
        {
            ConstruirInsigniaCabecera();
            AplicarTintesCabecera();
            RenderizarLista(FiltroTexto.Text);
        };
        AplicarTintesCabecera();
        RenderizarLista(null);
    }

    internal GameKey? SelectedGame { get; private set; }

    private bool Oscuro => ActualTheme == ElementTheme.Dark;
    private bool EnDetalle => _logroAbierto is not null;

    private void AlAbrir(ContentDialog sender, ContentDialogOpenedEventArgs args)
    {
        var altoLista = DialogSize.ScrollHeight(XamlRoot, 440, 260);
        ListaJuegos.MaxHeight = altoLista;
        ListaLogros.MaxHeight = altoLista;
        VistaDetalle.MaxHeight = DialogSize.ScrollHeight(XamlRoot, 560, 140);
        AplicarTintesCabecera();
    }

    private void AlCerrar(ContentDialog sender, ContentDialogClosingEventArgs args) => DetalleLogro.Cancel();

    private void AlVerJuego(ContentDialog sender, ContentDialogButtonClickEventArgs args)
    {
        if (_logroAbierto is { } logro)
            SelectedGame = logro.Clave.Game;
    }

    private void ConstruirInsigniaCabecera()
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

        if (_logo is not null)
        {
            ContenedorInsignia.Children.Add(new Image
            {
                Source = _logo,
                Width = 22,
                Height = 22,
                HorizontalAlignment = HorizontalAlignment.Center,
                VerticalAlignment = VerticalAlignment.Center,
            });
        }
        else if (!string.IsNullOrWhiteSpace(_insignia))
        {
            ContenedorInsignia.Children.Add(new TextBlock
            {
                Text = _insignia,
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
                Glyph = _glifo ?? "\uE9D9",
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
        if (ListaJuegos is not null && ListaLogros is not null)
            RenderizarLista(FiltroTexto.Text);
    }

    private void RenderizarLista(string? búsqueda)
    {
        var filtrando = !string.IsNullOrWhiteSpace(búsqueda);
        var oscuro = Oscuro;

        if (_resultado.IsGames)
        {
            var juegos = StatsBreakdownLogic.FilterGames(_resultado.Games, búsqueda);
            var filas = juegos.Select(j => CrearFilaJuegoVm(j, oscuro)).ToArray();
            ListaJuegos.ItemsSource = filas;
            ListaJuegos.Visibility = filas.Length > 0 ? Visibility.Visible : Visibility.Collapsed;
            ListaLogros.Visibility = Visibility.Collapsed;
            ActualizarEstadoLista(filas.Length, _resultado.Games.Count, filtrando, truncados: 0);
        }
        else
        {
            var logros = StatsBreakdownLogic.FilterUnlocks(_resultado.Unlocks, búsqueda);
            var filas = logros.Select(l => CrearFilaLogroVm(l, oscuro)).ToArray();
            ListaLogros.ItemsSource = filas;
            ListaLogros.Visibility = filas.Length > 0 ? Visibility.Visible : Visibility.Collapsed;
            ListaJuegos.Visibility = Visibility.Collapsed;
            ActualizarEstadoLista(filas.Length, _resultado.Unlocks.Count, filtrando, _resultado.TruncatedCount);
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

    private BreakdownGameRowVm CrearFilaJuegoVm(StatsBreakdownGameItem juego, bool oscuro)
    {
        var esCompletado = juego.Total > 0 && juego.Earned >= juego.Total;
        var pctRedondeado = (int)Math.Round(juego.Percent, MidpointRounding.AwayFromZero);
        var esRangoFoil = juego.Rank == Rank.S || esCompletado;

        var colorRango = juego.Rank is { } rango
            ? (esRangoFoil ? ChromeShine.TextColor(oscuro) : ThemeApplier.ColorArgb(StatsFormat.RankColor(rango, oscuro, _acento)))
            : ChromeShine.TextColor(oscuro);

        var rankFg = new SolidColorBrush(colorRango);
        var rankBg = new SolidColorBrush(Color.FromArgb(oscuro ? (byte)44 : (byte)30, colorRango.R, colorRango.G, colorRango.B));
        var rankBorder = esRangoFoil
            ? null
            : new SolidColorBrush(Color.FromArgb(oscuro ? (byte)96 : (byte)76, colorRango.R, colorRango.G, colorRango.B));

        var percentBrush = new SolidColorBrush(esCompletado
            ? ChromeShine.TextColor(oscuro)
            : ThemeApplier.ColorArgb(oscuro ? 0xFFFFFFFFu : 0xE4000000u));

        return new BreakdownGameRowVm(
            Key: juego.Key,
            Title: juego.Title,
            CoverUrl: juego.CoverUrl,
            Platform: juego.Platform,
            PlatformLogo: PlatformAssets.LogoImage(juego.Platform),
            PlatformName: StatsLogic.PlatformDisplayName(juego.Platform),
            SubPlatform: juego.SubPlatform ?? "",
            ShowSubPlatform: !string.IsNullOrWhiteSpace(juego.SubPlatform) ? Visibility.Visible : Visibility.Collapsed,
            IsCompleted: esCompletado,
            Percent: juego.Percent,
            PercentText: juego.Total > 0 ? Invariant($"{pctRedondeado}%") : "—",
            PercentBrush: percentBrush,
            CountText: juego.Total > 0 ? Invariant($"{Format.FormatThousands(juego.Earned)}/{Format.FormatThousands(juego.Total)}") : "",
            ShowProgress: juego.Total > 0 ? Visibility.Visible : Visibility.Collapsed,
            ShowRank: juego.Rank.HasValue ? Visibility.Visible : Visibility.Collapsed,
            RankText: juego.Rank?.ToString() ?? "",
            RankForeground: rankFg,
            RankBackground: rankBg,
            RankBorderBrush: rankBorder,
            RankBorderThickness: new Thickness(esRangoFoil ? 1.5 : 1),
            RankShineKind: esRangoFoil ? "Stroke" : null,
            AccessibleName: Invariant($"{juego.Title} · {StatsLogic.PlatformDisplayName(juego.Platform)} · {pctRedondeado}%"));
    }

    private BreakdownUnlockRowVm CrearFilaLogroVm(StatsBreakdownUnlockItem logro, bool oscuro)
    {
        var subtexto = logro.UnlockedAtMs != Instants.UnknownUnlockTimeMs
            ? $"{logro.Source.Juego} · {Format.FormatUnlockTime(logro.UnlockedAtMs, _zona)}"
            : logro.Source.Juego;

        var tieneRareza = logro.RarityPercent is double pct && logro.RarityCategory is Rarity;
        var rarityBrush = logro.RarityCategory is Rarity cat
            ? new SolidColorBrush(ThemeApplier.ColorArgb(StatsFormat.RarityColor(cat, oscuro, _acento)))
            : null;

        return new BreakdownUnlockRowVm(
            Source: logro.Source,
            Name: logro.Source.Nombre,
            IconUrl: logro.Source.Icono,
            PlatformLogo: PlatformAssets.LogoImage(logro.Platform),
            Subtext: subtexto,
            ShowHardcore: logro.IsHardcore ? Visibility.Visible : Visibility.Collapsed,
            ShowRarity: tieneRareza ? Visibility.Visible : Visibility.Collapsed,
            RarityPercentText: logro.RarityPercent is double p ? $"{Format.FormatOneDecimal(p)}%" : "",
            RarityName: logro.RarityCategory is Rarity c ? Format.RarityName(c) : "",
            RarityBrush: rarityBrush,
            AccessibleName: $"{logro.Source.Nombre} · {logro.Source.Juego}");
    }

    private void AlElegirJuego(object sender, ItemClickEventArgs args)
    {
        if (args.ClickedItem is not BreakdownGameRowVm fila)
            return;

        SelectedGame = fila.Key;
        Hide();
    }

    private async void AlElegirLogro(object sender, ItemClickEventArgs args)
    {
        if (args.ClickedItem is not BreakdownUnlockRowVm fila)
            return;

        _logroAbierto = fila.Source;
        DetalleLogro.Prepare(fila.Source, _acento);
        VistaLista.Visibility = Visibility.Collapsed;
        VistaDetalle.Visibility = Visibility.Visible;
        VistaDetalle.ChangeView(null, 0, null, disableAnimation: true);
        BotónVolver.Visibility = Visibility.Visible;
        TítuloVentana.Text = "Detalle del logro";
        PrimaryButtonText = "Ver juego";
        BotónVolver.Focus(FocusState.Programmatic);
        await DetalleLogro.LoadDetailsAsync(_leerDetalle);
    }

    private void AlVolverALista(object sender, RoutedEventArgs args) => VolverALista();

    private void VolverALista()
    {
        if (!EnDetalle)
            return;

        DetalleLogro.Cancel();
        _logroAbierto = null;
        VistaDetalle.Visibility = Visibility.Collapsed;
        VistaLista.Visibility = Visibility.Visible;
        BotónVolver.Visibility = Visibility.Collapsed;
        TítuloVentana.Text = _títuloLista;
        PrimaryButtonText = "";
        ListaLogros.Focus(FocusState.Programmatic);
    }

    private void AlPulsarTecla(object sender, KeyRoutedEventArgs args)
    {
        if (EnDetalle)
        {
            var alt = InputKeyboardSource.GetKeyStateForCurrentThread(VirtualKey.Menu).HasFlag(CoreVirtualKeyStates.Down);
            if (args.Key is VirtualKey.GoBack or VirtualKey.GamepadB || (alt && args.Key == VirtualKey.Left))
            {
                args.Handled = true;
                VolverALista();
                return;
            }
        }

        if (args.Key is not (VirtualKey.Escape or VirtualKey.GamepadB or VirtualKey.GoBack))
            return;

        args.Handled = true;
        Hide();
    }
}
