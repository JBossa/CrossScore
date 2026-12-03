// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/stats/StatsScreen.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/stats/parts/.
using System.ComponentModel;
using Logros.App.Controls;
using Logros.App.Navigation;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Logros.Presentation.Navigation;
using Logros.Presentation.Stats;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Navigation;
using static Logros.Presentation.Stats.StatsFormat;
using static System.FormattableString;

namespace Logros.App.Views;

public sealed partial class StatsPage : Page, IDisposable
{
    private const string SinLogros = "Sin desbloqueos registrados.";
    private const string SinMedibles = "Sin juegos con logros medibles.";
    private readonly TimeZoneInfo _zona = TimeZoneInfo.Local;
    private PageVisit? _visita;
    private StatsViewModel? _modelo;
    private StatsReport? _informe;
    private MonthlyActivityPoint? _mes;
    private bool _cargandoFiltro;
    private int _columnas;
    private bool? _destacadosEnFila;

    public StatsPage()
    {
        InitializeComponent();
        ActualThemeChanged += (_, _) => ActualizarColores();
        DistribuirTarjetas(1);
        DistribuirDestacados(false);
    }

    private bool Oscuro => ActualTheme == ElementTheme.Dark;
    private AccentColor Acento => _visita?.Services.Appearance.Accent ?? AccentColor.Morado;

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        _visita = (PageVisit)e.Parameter;
        _modelo = _visita.Services.CreateStats();
        _modelo.PropertyChanged += CambióElModelo;
        _visita.Services.Appearance.Changed += ActualizarColores;
        ActualizarFiltro();
        ActualizarInforme();
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e) => Dispose();

    public void Dispose()
    {
        if (_visita is { } visita)
            visita.Services.Appearance.Changed -= ActualizarColores;
        _visita = null;
        if (_modelo is { } modelo)
        {
            modelo.PropertyChanged -= CambióElModelo;
            modelo.Dispose();
            _modelo = null;
        }
        _informe = null;
    }

    private void CambióElModelo(object? sender, PropertyChangedEventArgs args)
    {
        if (args.PropertyName == nameof(StatsViewModel.AvailablePlatforms))
            ActualizarFiltro();
        if (args.PropertyName == nameof(StatsViewModel.SelectedPlatform))
            SeleccionarFiltro();
        if (args.PropertyName is nameof(StatsViewModel.Report) or nameof(StatsViewModel.SelectedPlatform))
            ActualizarInforme();
    }

    private void ActualizarFiltro()
    {
        if (_modelo is not { } modelo)
            return;

        _cargandoFiltro = true;
        FiltroDePlataforma.Items.Clear();
        FiltroDePlataforma.Items.Add(new ComboBoxItem { Content = "Todas" });
        foreach (var plataforma in modelo.AvailablePlatforms)
            FiltroDePlataforma.Items.Add(new ComboBoxItem { Tag = plataforma, Content = Labels.PlatformLabel(plataforma) });
        SeleccionarFiltro();
    }

    private void SeleccionarFiltro()
    {
        _cargandoFiltro = true;
        FiltroDePlataforma.SelectedItem = FiltroDePlataforma.Items.OfType<ComboBoxItem>()
            .FirstOrDefault(item => (Platform?)item.Tag == _modelo?.SelectedPlatform);
        _cargandoFiltro = false;
    }

    private void AlFiltrarPlataforma(object sender, SelectionChangedEventArgs args)
    {
        if (!_cargandoFiltro && FiltroDePlataforma.SelectedItem is ComboBoxItem opción)
            _modelo?.SetPlatform((Platform?)opción.Tag);
    }

    private void ActualizarInforme()
    {
        var datos = _modelo?.Report;
        // Mientras se calcula otro filtro, evita mostrar el informe anterior con la nueva etiqueta.
        var esperando = datos is null || datos.Filter != _modelo?.SelectedPlatform;
        var vacío = !esperando && datos!.Highlights is { TotalGames: 0, TotalUnlocks: 0 };
        Cargando.Visibility = Mostrar(esperando);
        Vacío.Visibility = Mostrar(vacío);
        Informe.Visibility = Mostrar(!esperando && !vacío);
        if (esperando || vacío || datos is null || ReferenceEquals(datos, _informe))
            return;

        if (_informe?.Filter != datos.Filter || !datos.MonthlyActivity.Contains(_mes))
            _mes = null;
        _informe = datos;
        var resumen = datos.Highlights;
        CompletadoMedio.Percent = resumen.MeanCompletion ?? double.NaN;
        Iniciados.Text = $"{Cantidad(resumen.StartedGames)} de {Cantidad(resumen.TotalGames)} iniciados";
        Platinos.Text = Cantidad(resumen.PlatinumOrFullGames);
        Completados.Text = Cantidad(resumen.CompletedGames);
        LogrosTotales.Text = Cantidad(resumen.TotalUnlocks);
        Racha.Text = resumen.LongestStreakDays == 1 ? "1 día" : Invariant($"{resumen.LongestStreakDays} días");
        ActualizarAcumulado(datos);
        ActualizarRécords(resumen);
        ActualizarDesglose(datos);
        ActualizarColores();
    }

    private void ActualizarColores()
    {
        if (_informe is not { } datos)
            return;

        Rareza.Children.Clear();
        foreach (var tramo in datos.Rarity.Slices)
            Rareza.Children.Add(new DistributionBar(Format.RarityName(tramo.Key), tramo.Count, tramo.Fraction,
                RarityColor(tramo.Key, Oscuro, Acento)));
        if (datos.Rarity.UnknownCount > 0)
            Rareza.Children.Add(Secundario($"Sin dato de rareza: {Cantidad(datos.Rarity.UnknownCount)}"));
        if (Rareza.Children.Count == 0)
            Rareza.Children.Add(Secundario(SinLogros));

        PonerBarras(Rangos, datos.Ranks.Select(tramo => new DistributionBar($"Rango {tramo.Key}", tramo.Count,
            tramo.Fraction, RankColor(tramo.Key, Oscuro, Acento))), SinMedibles);
        PonerBarras(DistribuciónDeCompletado, datos.CompletionBuckets.Select(tramo => new DistributionBar(
            CompletionBucketLabel(tramo.Key), tramo.Count, tramo.Fraction, CompletionColor(tramo.Key, Oscuro, Acento))), SinMedibles);
        TítuloCategorías.Text = datos.Filter is null ? "Juegos por plataforma" : "Juegos por consola / subplataforma";
        PonerBarras(Categorías, datos.GamesByCategory.Take(10).Select(tramo =>
        {
            if (datos.Filter is null && Enum.TryParse<Platform>(tramo.Key, true, out var plataforma) && Enum.IsDefined(plataforma))
                return new DistributionBar(Labels.PlatformLabel(plataforma), tramo.Count, tramo.Fraction, PlatformColor(plataforma, Oscuro));
            return new DistributionBar(tramo.Key, tramo.Count, tramo.Fraction, AccentLine(Oscuro, Acento));
        }), "Sin juegos registrados.");

        LogrosPorPlataforma.Visibility = Mostrar(datos.Filter is null && datos.UnlocksByPlatform.Length > 1);
        PonerBarras(DistribuciónPorPlataforma, datos.UnlocksByPlatform.Select(tramo => new DistributionBar(
            Labels.PlatformLabel(tramo.Key), tramo.Count, tramo.Fraction, PlatformColor(tramo.Key, Oscuro))), SinLogros);

        ActualizarMensual();
        ActualizarPsn(datos.PsnLevelTimeline);
    }

    private void PonerBarras(StackPanel panel, IEnumerable<DistributionBar> barras, string vacío)
    {
        panel.Children.Clear();
        foreach (var barra in barras)
            panel.Children.Add(barra);
        if (panel.Children.Count == 0)
            panel.Children.Add(Secundario(vacío));
    }

    private void ActualizarAcumulado(StatsReport datos)
    {
        var serie = datos.CumulativeProgression;
        var sinFecha = datos.Highlights.UndatedUnlocks;
        var tieneFechas = serie.Length > 0;
        EjesAcumulados.Text = sinFecha > 0
            ? Invariant($"Eje Y: logros acumulados · Eje X: mes ({sinFecha} sin fecha fuera de la serie)")
            : "Eje Y: logros acumulados · Eje X: mes";
        SerieAcumulada.Visibility = Mostrar(tieneFechas);
        SinFechas.Visibility = Mostrar(!tieneFechas);
        if (!tieneFechas)
            return;

        var puntos = serie.Select(mes => new ChartPoint(mes.Month.Year * 12L + mes.Month.Month, mes.TotalUnlocks)).ToArray();
        GráficoAcumulado.SetSeries(puntos, 0, puntos[^1].Cumulative, EjesAcumulados.Text);
        InicioAcumulado.Text = YearMonthShortLabel(serie[0].Month);
        FinAcumulado.Text = serie.Length > 1 ? YearMonthShortLabel(serie[^1].Month) : "";
    }

    private void AlCambiarPeriodo(object sender, SelectionChangedEventArgs args)
    {
        _mes = null;
        ActualizarMensual();
    }

    private void ActualizarMensual()
    {
        if (_informe is not { } datos)
            return;

        var meses = (Periodo.SelectedIndex switch
        {
            0 => datos.MonthlyActivity.TakeLast(6),
            1 => datos.MonthlyActivity.TakeLast(12),
            _ => datos.MonthlyActivity,
        }).ToArray();
        SerieMensual.Visibility = Mostrar(meses.Length > 0);
        if (meses.Length == 0)
        {
            ResumenMensual.Text = "Sin desbloqueos con fecha todavía.";
            return;
        }

        var total = meses.Sum(mes => mes.Unlocks);
        var media = Format.FormatOneDecimal(total / (double)meses.Length);
        var mejor = meses.MaxBy(mes => mes.Unlocks)!;
        var máximo = Math.Max(1, mejor.Unlocks);
        var resumen = $"Promedio mensual: {media} logros · Total: {Cantidad(total)}";
        ResumenMensual.Text = _mes is { } seleccionado ? DescribirMes(seleccionado) : resumen;
        TotalMensual.Text = Cantidad(total);
        MediaMensual.Text = $"{media} / mes";
        MejorMes.Visibility = Mostrar(mejor.Unlocks > 0);
        ValorMejorMes.Text = $"{YearMonthShortLabel(mejor.Month)} ({Cantidad(mejor.Unlocks)})";

        Meses.Children.Clear();
        Meses.ColumnDefinitions.Clear();
        var pincel = Pincel(AccentLine(Oscuro, Acento));
        for (var i = 0; i < meses.Length; i++)
        {
            var mes = meses[i];
            Meses.ColumnDefinitions.Add(new ColumnDefinition { MinWidth = 29 });
            var barra = new ToggleButton
            {
                IsChecked = mes == _mes,
                Padding = new Thickness(3, 0, 3, 4),
                HorizontalAlignment = HorizontalAlignment.Stretch,
                HorizontalContentAlignment = HorizontalAlignment.Stretch,
                VerticalAlignment = VerticalAlignment.Stretch,
                VerticalContentAlignment = VerticalAlignment.Bottom,
                Content = new Border
                {
                    Height = Math.Max(2, 94d * mes.Unlocks / máximo),
                    Background = pincel,
                    CornerRadius = new CornerRadius(2),
                },
            };
            var detalle = DescribirMes(mes);
            AutomationProperties.SetName(barra, detalle);
            ToolTipService.SetToolTip(barra, detalle);
            barra.Checked += (_, _) =>
            {
                _mes = mes;
                foreach (var otra in Meses.Children.OfType<ToggleButton>().Where(otra => otra != barra))
                    otra.IsChecked = false;
                ResumenMensual.Text = detalle;
            };
            barra.Unchecked += (_, _) =>
            {
                if (_mes != mes)
                    return;

                _mes = null;
                ResumenMensual.Text = resumen;
            };
            Grid.SetColumn(barra, i);
            Meses.Children.Add(barra);
            if (i == 0 || i == meses.Length - 1 || i % 3 == 0)
            {
                var etiqueta = Secundario(YearMonthShortLabel(mes.Month));
                etiqueta.FontSize = 11;
                etiqueta.TextAlignment = TextAlignment.Center;
                etiqueta.Margin = new Thickness(0, 4, 0, 0);
                Grid.SetColumn(etiqueta, i);
                Grid.SetRow(etiqueta, 1);
                Meses.Children.Add(etiqueta);
            }
        }
    }

    private static string DescribirMes(MonthlyActivityPoint mes)
    {
        var logros = mes.Unlocks == 1 ? "1 logro" : $"{Cantidad(mes.Unlocks)} logros";
        var completados = mes.Completions switch
        {
            0 => "",
            1 => " · 1 completado",
            _ => Invariant($" · {mes.Completions} completados"),
        };
        return $"{YearMonthFullLabel(mes.Month)}: {logros}{completados}";
    }

    private void ActualizarPsn(PsnLevelTimeline? datos)
    {
        EvoluciónPsn.Visibility = Mostrar(datos is not null);
        if (datos is null)
            return;

        var actual = datos.CurrentFromAll;
        var avance = Math.Round(actual.ProgressPercent, MidpointRounding.AwayFromZero);
        NivelPsn.Text = Invariant($"Nivel {actual.Level} · {avance}% hacia el {actual.Level + 1}");
        var pincel = Pincel(PlatformColor(Platform.Psn, Oscuro));
        ProgresoPsn.Value = actual.ProgressPercent;
        ProgresoPsn.Foreground = pincel;
        NotaPsn.Visibility = Mostrar(datos.UndatedTrophies > 0);
        NotaPsn.Text = Invariant($"Nota: {datos.UndatedTrophies} trofeos sin fecha cuentan en tu nivel total ({actual.Level}), pero no se ubican en la línea temporal (nivel con fecha: {datos.CurrentFromDated.Level}).");

        var hitos = datos.Milestones;
        SeriePsn.Visibility = Mostrar(hitos.Length >= 2);
        if (hitos.Length >= 2)
        {
            var puntos = hitos.Select(hito => new ChartPoint(hito.AtMs, hito.Level)).ToArray();
            GráficoPsn.Foreground = pincel;
            GráficoPsn.SetSeries(puntos, hitos[0].Level, hitos[^1].Level, "Evolución de nivel PSN");
            InicioPsn.Text = Format.FormatAxisDate(hitos[0].AtMs, _zona, includeYear: true);
            FinPsn.Text = Format.FormatAxisDate(hitos[^1].AtMs, _zona, includeYear: true);
        }
        ÚltimosNiveles.Children.Clear();
        if (hitos.Length == 0)
            return;

        ÚltimosNiveles.Children.Add(Secundario("Últimos niveles alcanzados"));
        foreach (var hito in hitos.TakeLast(5).Reverse())
        {
            ÚltimosNiveles.Children.Add(Secundario(
                Invariant($"Nv. {hito.Level} · {hito.TrophyName} · {hito.GameTitle} · {Format.FormatDate(hito.AtMs, _zona)}")));
        }
    }

    private void ActualizarRécords(StatsHighlights datos)
    {
        Récords.Children.Clear();
        if (datos.FastestCompletion is { } rápido)
            AgregarRécord(rápido, "Completado más rápido");
        if (datos.SlowestCompletion is { } largo)
            AgregarRécord(largo, "Completado más largo");
        if (datos.RarestUnlocks.Length > 0)
            Récords.Children.Add(Secundario("Top logros más raros"));
        foreach (var raro in datos.RarestUnlocks)
            AgregarJuego(raro.Key.Game, raro.IconUrl, raro.AchievementName,
                $"{raro.GameTitle} · {Format.RarityLabel(raro.RarityPercent)}");
        if (Récords.Children.Count == 0)
            Récords.Children.Add(Secundario("Aún no hay récords suficientes para mostrar."));
    }

    private void AgregarRécord(CompletionRecord dato, string etiqueta) =>
        AgregarJuego(dato.Game, dato.CoverUrl, dato.Title, $"{etiqueta} · {LogrosFfiMethods.FormatDurationEs(dato.DurationMs)}");

    private void AgregarJuego(GameKey clave, string? url, string título, string detalle)
    {
        var textos = new StackPanel
        {
            VerticalAlignment = VerticalAlignment.Center,
            Children = { new TextBlock { Text = título, TextWrapping = TextWrapping.Wrap }, Secundario(detalle) },
        };
        var fila = new Grid { ColumnSpacing = 10 };
        fila.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        fila.ColumnDefinitions.Add(new ColumnDefinition());
        fila.Children.Add(new CoverImage { Url = url, Width = 40, Height = 40 });
        Grid.SetColumn(textos, 1);
        fila.Children.Add(textos);
        var botón = new Button
        {
            Content = fila,
            HorizontalAlignment = HorizontalAlignment.Stretch,
            HorizontalContentAlignment = HorizontalAlignment.Stretch,
        };
        AutomationProperties.SetName(botón, $"{título} · {detalle}");
        botón.Click += (_, _) => _visita?.Navigator.Push(new Dest.GameDetail(clave));
        Récords.Children.Add(botón);
    }

    private void ActualizarDesglose(StatsReport informe)
    {
        Desglose.Children.Clear();
        var datos = informe.PlatformBreakdown;
        if (datos.PsnTrophies.Length > 0)
        {
            var trofeos = datos.PsnTrophies.Select(tramo => $"{ProfilePage.NombreTrofeo(tramo.Tier)}: {Cantidad(tramo.Count)}");
            Desglose.Children.Add(Secundario($"PlayStation · {Cantidad(datos.PsnPoints)} pts · {string.Join(" · ", trofeos)}"));
        }

        if (datos.RaHardcoreUnlocks > 0 || datos.RaSoftcoreOnlyUnlocks > 0 || datos.RaAwards.Length > 0 || informe.Highlights.RaBeatenGames > 0)
        {
            Desglose.Children.Add(Secundario("RetroAchievements"));
            Desglose.Children.Add(Secundario($"Hardcore · {Cantidad(datos.RaHardcoreUnlocks)} ({Cantidad(datos.RaHardcorePoints)} pts)"));
            if (datos.RaSoftcoreOnlyUnlocks > 0)
                Desglose.Children.Add(Secundario($"Softcore · {Cantidad(datos.RaSoftcoreOnlyUnlocks)} ({Cantidad(datos.RaSoftcorePoints)} pts)"));
            foreach (var premio in datos.RaAwards.Where(premio => premio.Kind is RaAwardKind.Mastered or RaAwardKind.Completed))
            {
                var etiqueta = premio.Kind == RaAwardKind.Mastered ? "Masterizados" : "Completados";
                Desglose.Children.Add(Secundario($"{etiqueta} · {Cantidad(premio.Count)}"));
            }
            if (informe.Highlights.RaBeatenGames > 0)
                Desglose.Children.Add(Secundario($"Beaten · {Cantidad(informe.Highlights.RaBeatenGames)}"));
        }

        if (datos.XboxGamerscoreEarned > 0)
            Desglose.Children.Add(Secundario($"Xbox · Gamerscore acumulado · {Cantidad(datos.XboxGamerscoreEarned)} G"));
        DesgloseNativo.Visibility = Mostrar(Desglose.Children.Count > 0);
    }

    private void AlCambiarAnchoDeTarjetas(object sender, SizeChangedEventArgs args) =>
        DistribuirTarjetas(args.NewSize.Width >= 820 ? 2 : 1);

    private void AlCambiarAnchoDeDestacados(object sender, SizeChangedEventArgs args) =>
        DistribuirDestacados(args.NewSize.Width >= 760);

    private void AlCambiarAnchoDeMeses(object sender, SizeChangedEventArgs args) => Meses.MinWidth = args.NewSize.Width;

    private void DistribuirDestacados(bool enFila)
    {
        if (_destacadosEnFila == enFila)
            return;

        _destacadosEnFila = enFila;
        Destacados.ColumnDefinitions.Clear();
        Destacados.RowDefinitions.Clear();
        var columnas = enFila ? 5 : 2;
        for (var i = 0; i < columnas; i++)
            Destacados.ColumnDefinitions.Add(new ColumnDefinition
            {
                Width = new GridLength(enFila && i == 0 ? 1.8 : 1, GridUnitType.Star),
            });
        for (var i = 0; i < (enFila ? 1 : 3); i++)
            Destacados.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });

        Grid.SetColumnSpan((FrameworkElement)Destacados.Children[0], enFila ? 1 : 2);
        for (var i = 1; i < Destacados.Children.Count; i++)
        {
            var indicador = (FrameworkElement)Destacados.Children[i];
            Grid.SetRow(indicador, enFila ? 0 : (i - 1) / 2 + 1);
            Grid.SetColumn(indicador, enFila ? i : (i - 1) % 2);
        }
    }

    private void DistribuirTarjetas(int columnas)
    {
        if (_columnas == columnas)
            return;

        _columnas = columnas;
        Tarjetas.ColumnDefinitions.Clear();
        Tarjetas.RowDefinitions.Clear();
        for (var i = 0; i < columnas; i++)
            Tarjetas.ColumnDefinitions.Add(new ColumnDefinition());
        for (var i = 0; i < Tarjetas.Children.Count; i++)
        {
            if (i % columnas == 0)
                Tarjetas.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
            var tarjeta = (FrameworkElement)Tarjetas.Children[i];
            Grid.SetRow(tarjeta, i / columnas);
            Grid.SetColumn(tarjeta, i % columnas);
        }
    }

    private TextBlock Secundario(string texto) => new() { Text = texto, Style = (Style)Resources["Secundario"] };

    private static string Cantidad(long valor) => FormatLongThousands(valor);

    private static SolidColorBrush Pincel(uint color) => new(ThemeApplier.ColorArgb(color));

    private static Visibility Mostrar(bool visible) => visible ? Visibility.Visible : Visibility.Collapsed;
}
