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
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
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
    private uint? _hora;
    private bool _cargandoFiltro;
    private int _columnas;
    private bool? _destacadosEnFila;

    public StatsPage()
    {
        InitializeComponent();
        LogoEvoluciónPsn.Source = ImagenDePlataforma(Platform.Psn);
        foreach (var elemento in new FrameworkElement[] { NivelPsn, PorcentajePsn, ProgresoPsn, GráficoPsn })
            PlatformTint.SetPlatform(elemento, Platform.Psn);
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
        {
            var opción = new ComboBoxItem { Tag = plataforma, Content = Labels.PlatformLabel(plataforma) };
            PlatformTint.SetPlatform(opción, plataforma);
            FiltroDePlataforma.Items.Add(opción);
        }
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
        if (_informe?.Filter != datos.Filter || datos.TimeOfDay.PeakHour is null)
            _hora = null;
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
        ActualizarPsn(datos.PsnLevelTimeline);
        OrganizarSecciones(Informe.ActualWidth);
        ActualizarColores();
    }

    private void ActualizarColores()
    {
        if (_informe is not { } datos)
            return;

        uint? colorDePlataforma = datos.Filter is { } filtro ? PlatformColor(filtro, Oscuro) : null;
        var colorDeSerie = colorDePlataforma ?? AccentLine(Oscuro, Acento);
        CompletadoMedio.IsChrome = datos.Filter is null;
        CompletadoMedio.Foreground = GráficoAcumulado.Foreground = Pincel(colorDeSerie);
        if (colorDePlataforma is { } color)
            FiltroDePlataforma.Foreground = Pincel(color);
        else
            FiltroDePlataforma.ClearValue(Control.ForegroundProperty);

        Rareza.Children.Clear();
        foreach (var tramo in datos.Rarity.Slices)
            Rareza.Children.Add(new DistributionBar(Format.RarityName(tramo.Key), tramo.Count, tramo.Fraction,
                colorDePlataforma ?? RarityColor(tramo.Key, Oscuro, Acento)));
        if (datos.Rarity.UnknownCount > 0)
            Rareza.Children.Add(Secundario($"Sin dato de rareza: {Cantidad(datos.Rarity.UnknownCount)}"));
        if (Rareza.Children.Count == 0)
            Rareza.Children.Add(Secundario(SinLogros));

        PonerBarras(Rangos, datos.Ranks.Select(tramo => new DistributionBar($"Rango {tramo.Key}", tramo.Count,
            tramo.Fraction, colorDePlataforma ?? RankColor(tramo.Key, Oscuro, Acento))), SinMedibles);
        PonerBarras(DistribuciónDeCompletado, datos.CompletionBuckets.Select(tramo => new DistributionBar(
            CompletionBucketLabel(tramo.Key), tramo.Count, tramo.Fraction,
            colorDePlataforma ?? CompletionColor(tramo.Key, Oscuro, Acento))), SinMedibles);
        TítuloCategorías.Text = datos.Filter is null ? "Juegos por plataforma" : "Juegos por consola / subplataforma";
        PonerBarras(Categorías, datos.GamesByCategory.Take(10).Select(tramo =>
        {
            if (datos.Filter is null && Enum.TryParse<Platform>(tramo.Key, true, out var plataforma) && Enum.IsDefined(plataforma))
                return new DistributionBar(NombrePlataforma(plataforma), tramo.Count, tramo.Fraction,
                    PlatformColor(plataforma, Oscuro), ImagenDePlataforma(plataforma));
            return new DistributionBar(tramo.Key, tramo.Count, tramo.Fraction, colorDeSerie);
        }), "Sin juegos registrados.");

        LogrosPorPlataforma.Visibility = Mostrar(datos.Filter is null && datos.UnlocksByPlatform.Length > 1);
        PonerBarras(DistribuciónPorPlataforma, datos.UnlocksByPlatform.Select(tramo => new DistributionBar(
            NombrePlataforma(tramo.Key), tramo.Count, tramo.Fraction, PlatformColor(tramo.Key, Oscuro),
            ImagenDePlataforma(tramo.Key))), SinLogros);

        ActualizarMensual();
        ActualizarActividadHoraria();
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
        var líneaTemporal = datos.CumulativeTimeline;
        var serieMensual = datos.CumulativeProgression;
        var sinFecha = datos.Highlights.UndatedUnlocks;
        var usaTimestamp = líneaTemporal.Length > 0;
        var tieneFechas = usaTimestamp || serieMensual.Length > 0;
        EjesAcumulados.Text = (usaTimestamp, sinFecha > 0) switch
        {
            (true, true) => Invariant($"Eje Y: logros acumulados · Eje X: fecha y hora ({Cantidad(sinFecha)} sin fecha fuera de la serie)"),
            (true, false) => "Eje Y: logros acumulados · Eje X: fecha y hora",
            (false, true) => Invariant($"Eje Y: logros acumulados · Eje X: mes ({Cantidad(sinFecha)} sin fecha fuera de la serie)"),
            (false, false) => "Eje Y: logros acumulados · Eje X: mes",
        };
        SerieAcumulada.Visibility = Mostrar(tieneFechas);
        SinFechas.Visibility = Mostrar(!tieneFechas);
        if (!tieneFechas)
            return;

        if (usaTimestamp)
        {
            var puntos = líneaTemporal.Select(punto => new ChartPoint(punto.AtMs, punto.TotalUnlocks)).ToArray();
            var inicio = puntos[0].AtMs;
            GráficoAcumulado.SetSeries(
                puntos,
                0,
                puntos[^1].Cumulative,
                EjesAcumulados.Text,
                (punto, _) =>
                {
                    var días = Math.Max(1.0, (punto.AtMs - inicio) / 86_400_000.0);
                    return $"{Format.FormatUnlockTime(punto.AtMs, _zona)} · {Cantidad(punto.Cumulative)} acumulados · {Format.FormatOneDecimal(punto.Cumulative / días)} logros/día";
                },
                (pts, vp) => ChartGeometry.FormatTimestampAxisLabels(pts, vp, _zona, forceIncludeYear: true, showMid: true),
                ChartGeometry.IsSubTwoDayWindow,
                esTimestamp: true);
            return;
        }

        var puntosMensuales = serieMensual.Select(mes => new ChartPoint(mes.Month.Year * 12L + mes.Month.Month, mes.TotalUnlocks)).ToArray();
        var mesesPorPunto = serieMensual.ToDictionary(mes => mes.Month.Year * 12L + mes.Month.Month, mes => mes.Month);
        GráficoAcumulado.SetSeries(
            puntosMensuales,
            0,
            puntosMensuales[^1].Cumulative,
            EjesAcumulados.Text,
            (punto, _) =>
            {
                var meses = Math.Max(1, punto.AtMs - puntosMensuales[0].AtMs + 1);
                return $"{YearMonthFullLabel(mesesPorPunto[punto.AtMs])} · {Cantidad(punto.Cumulative)} acumulados · {Format.FormatOneDecimal(punto.Cumulative / (double)meses)} logros/mes";
            },
            ChartGeometry.FormatYearMonthAxisLabels);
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
        var pincel = Pincel(datos.Filter is { } plataforma ? PlatformColor(plataforma, Oscuro) : AccentLine(Oscuro, Acento));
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

    private void ActualizarActividadHoraria()
    {
        if (_informe is not { } datos)
            return;

        var actividad = datos.TimeOfDay;
        var sinFecha = datos.Highlights.UndatedUnlocks;
        NotaHoraria.Visibility = Mostrar(sinFecha > 0);
        if (sinFecha > 0)
        {
            NotaHoraria.Text = sinFecha == 1
                ? "1 logro sin fecha queda fuera del cálculo por hora."
                : $"{Cantidad(sinFecha)} logros sin fecha quedan fuera del cálculo por hora.";
        }

        var totalConFecha = actividad.Hours.Sum(h => h.Unlocks);
        var conDatos = totalConFecha > 0 && actividad.Hours.Length > 0;
        ContenidoHorario.Visibility = Mostrar(conDatos);
        SinActividadHoraria.Visibility = Mostrar(!conDatos);
        if (!conDatos)
            return;

        var pico = actividad.PeakHour ?? actividad.Hours.MaxBy(h => h.Unlocks);
        var franjaFavorita = actividad.PeakPeriod ?? actividad.Periods.MaxBy(p => p.Count);

        ValorHoraPico.Text = pico is not null
            ? Invariant($"{FormatHourRange(pico.Hour)} ({Cantidad(pico.Unlocks)} · {Math.Round(pico.Unlocks * 100.0 / totalConFecha, MidpointRounding.AwayFromZero)}%)")
            : "—";
        ValorFranjaFavorita.Text = franjaFavorita is not null
            ? Invariant($"{DayPeriodLabel(franjaFavorita.Key)} · {DayPeriodRange(franjaFavorita.Key)} ({Math.Round(franjaFavorita.Fraction * 100, MidpointRounding.AwayFromZero)}%)")
            : "—";

        var resumenBase = pico is not null
            ? $"Mayor actividad entre {FormatHourRange(pico.Hour)}. Selecciona una hora para ver el detalle."
            : "Selecciona una hora para ver el detalle.";
        var horaActual = _hora is uint sel ? actividad.Hours.FirstOrDefault(h => h.Hour == sel) : null;
        ResumenHorario.Text = horaActual is not null ? DescribirHora(horaActual, totalConFecha) : resumenBase;

        uint? colorDePlataforma = datos.Filter is { } filtro ? PlatformColor(filtro, Oscuro) : null;
        var colorSerie = colorDePlataforma ?? AccentLine(Oscuro, Acento);
        var pincelFuerte = Pincel(colorSerie);
        var colorSuave = (colorSerie & 0x00FFFFFFu) | 0xB8000000u;
        var pincelSuave = Pincel(colorSuave);
        var pincelVacío = Pincel(Oscuro ? 0x33FFFFFFu : 0x22000000u);

        var máximo = Math.Max(1, actividad.Hours.Max(h => h.Unlocks));
        Horas.Children.Clear();
        Horas.ColumnDefinitions.Clear();
        void AplicarColoresDeHoras()
        {
            foreach (var botón in Horas.Children.OfType<ToggleButton>())
            {
                if (botón.Tag is not HourlyActivityPoint h || botón.Content is not Border cuerpo)
                    continue;
                cuerpo.Background = h.Unlocks == 0
                    ? pincelVacío
                    : (_hora == h.Hour || (_hora is null && pico?.Hour == h.Hour) ? pincelFuerte : pincelSuave);
            }
        }
        for (var i = 0; i < actividad.Hours.Length; i++)
        {
            var punto = actividad.Hours[i];
            Horas.ColumnDefinitions.Add(new ColumnDefinition { MinWidth = 14 });
            var estáMarcada = _hora == punto.Hour;
            var barra = new ToggleButton
            {
                Tag = punto,
                IsChecked = estáMarcada,
                MinWidth = 0,
                MinHeight = 0,
                Padding = new Thickness(1, 0, 1, 3),
                HorizontalAlignment = HorizontalAlignment.Stretch,
                HorizontalContentAlignment = HorizontalAlignment.Stretch,
                VerticalAlignment = VerticalAlignment.Stretch,
                VerticalContentAlignment = VerticalAlignment.Bottom,
                Content = new Border
                {
                    Height = Math.Max(2, 94d * punto.Unlocks / máximo),
                    CornerRadius = new CornerRadius(2),
                },
            };
            var detalle = DescribirHora(punto, totalConFecha);
            AutomationProperties.SetName(barra, detalle);
            ToolTipService.SetToolTip(barra, detalle);
            barra.Checked += (_, _) =>
            {
                _hora = punto.Hour;
                foreach (var otra in Horas.Children.OfType<ToggleButton>().Where(otra => otra != barra))
                    otra.IsChecked = false;
                ResumenHorario.Text = detalle;
                AplicarColoresDeHoras();
            };
            barra.Unchecked += (_, _) =>
            {
                if (_hora != punto.Hour)
                    return;

                _hora = null;
                ResumenHorario.Text = resumenBase;
                AplicarColoresDeHoras();
            };
            Grid.SetColumn(barra, i);
            Horas.Children.Add(barra);
        }
        // Etiquetas del eje X en tramos que no se solapan ni envuelven sobre barras estrechas.
        if (actividad.Hours.Length == 24)
        {
            (uint Hora, int Columna, int Span, TextAlignment Alineación)[] marcas =
            [
                (0u, 0, 4, TextAlignment.Left),
                (6u, 4, 5, TextAlignment.Center),
                (12u, 10, 5, TextAlignment.Center),
                (18u, 17, 3, TextAlignment.Center),
                (23u, 20, 4, TextAlignment.Right),
            ];
            foreach (var (hora, columna, span, alineación) in marcas)
            {
                var etiqueta = Secundario(FormatHourShort(hora));
                etiqueta.FontSize = 11;
                etiqueta.TextWrapping = TextWrapping.NoWrap;
                etiqueta.TextAlignment = alineación;
                etiqueta.Margin = new Thickness(0, 6, 0, 0);
                Grid.SetColumn(etiqueta, columna);
                Grid.SetColumnSpan(etiqueta, span);
                Grid.SetRow(etiqueta, 1);
                Horas.Children.Add(etiqueta);
            }
        }
        AplicarColoresDeHoras();

        PonerBarras(FranjasHorarias, actividad.Periods.Select(tramo => new DistributionBar(
            $"{DayPeriodLabel(tramo.Key)}\n{DayPeriodShortRange(tramo.Key)}",
            tramo.Count,
            tramo.Fraction,
            colorDePlataforma ?? DayPeriodColor(tramo.Key, Oscuro, Acento),
            maxAnchoEtiqueta: 132)), SinLogros);
    }

    private static string DescribirHora(HourlyActivityPoint punto, int totalConFecha)
    {
        var logros = punto.Unlocks == 1 ? "1 logro" : $"{Cantidad(punto.Unlocks)} logros";
        var porcentaje = Format.FormatOneDecimal(totalConFecha > 0 ? punto.Unlocks * 100.0 / totalConFecha : 0.0);
        return $"{FormatHourRange(punto.Hour)}: {logros} ({porcentaje}%)";
    }

    private void ActualizarPsn(PsnLevelTimeline? datos)
    {
        EvoluciónPsn.Visibility = Mostrar(datos is not null);
        if (datos is null)
            return;

        var actual = datos.CurrentFromAll;
        var máximo = actual.Level >= 999;
        var avance = máximo ? 100 : actual.ProgressPercent;
        NivelPsn.Text = Cantidad(actual.Level);
        PorcentajePsn.Text = Invariant($"{Math.Round(avance, MidpointRounding.AwayFromZero)}%");
        SiguienteNivelPsn.Text = máximo ? "Nivel máximo" : Invariant($"Hacia el nivel {actual.Level + 1}");
        ProgresoPsn.Value = avance;
        NotaPsn.Visibility = Mostrar(datos.UndatedTrophies > 0);
        NotaPsn.Text = datos.UndatedTrophies == 1
            ? "Un trofeo sin fecha cuenta para el nivel actual y queda fuera del gráfico."
            : $"{Cantidad(datos.UndatedTrophies)} trofeos sin fecha cuentan para el nivel actual y quedan fuera del gráfico.";
        if (datos.CurrentFromDated.Level != actual.Level)
            NotaPsn.Text += $" Nivel calculado con fechas: {Cantidad(datos.CurrentFromDated.Level)}.";

        var hitos = datos.Milestones;
        SeriePsn.Visibility = Mostrar(hitos.Length >= 2);
        SinSeriePsn.Visibility = Mostrar(hitos.Length < 2);
        if (hitos.Length >= 2)
        {
            var puntos = hitos.Select(hito => new ChartPoint(hito.AtMs, hito.Level)).ToArray();
            GráficoPsn.SetSeries(
                puntos,
                hitos[0].Level,
                hitos[^1].Level,
                "Evolución de nivel PSN",
                (punto, _) => $"{Format.FormatUnlockTime(punto.AtMs, _zona)} · Nivel {Cantidad(punto.Cumulative)}",
                (pts, vp) => ChartGeometry.FormatTimestampAxisLabels(pts, vp, _zona, forceIncludeYear: true, showMid: true),
                ChartGeometry.IsSubTwoDayWindow,
                esTimestamp: true);
        }
        ÚltimosNiveles.Children.Clear();
        PanelHitosPsn.Visibility = Mostrar(hitos.Length > 0);
        foreach (var hito in hitos.TakeLast(5).Reverse())
        {
            var nivel = Invariant($"Nv. {hito.Level}");
            var fecha = Format.FormatUnlockTime(hito.AtMs, _zona);
            var insignia = TextoFuerte(nivel);
            PlatformTint.SetPlatform(insignia, Platform.Psn);
            var partida = Secundario($"{hito.GameTitle} · {fecha}");
            var fila = FilaConDetalle(insignia, new StackPanel
            {
                Spacing = 2,
                Children = { TextoFuerte(hito.TrophyName), partida },
            });
            ÚltimosNiveles.Children.Add(Enlace(hito.TrophyKey.Game, fila, $"{nivel} · {hito.TrophyName} · {partida.Text}"));
        }
    }

    private void ActualizarRécords(StatsHighlights datos)
    {
        Récords.Children.Clear();
        LogrosRaros.Children.Clear();
        if (datos.FastestCompletion is { } rápido)
            Récords.Children.Add(CrearRécord(rápido, "Completado más rápido"));
        if (datos.SlowestCompletion is { } largo)
            Récords.Children.Add(CrearRécord(largo, "Completado más largo"));
        foreach (var raro in datos.RarestUnlocks)
            LogrosRaros.Children.Add(CrearLogroRaro(raro));

        PanelRécords.Visibility = Mostrar(Récords.Children.Count > 0);
        PanelLogrosRaros.Visibility = Mostrar(LogrosRaros.Children.Count > 0);
        SinRécords.Visibility = Mostrar(Récords.Children.Count == 0 && LogrosRaros.Children.Count == 0);
    }

    private Button CrearRécord(CompletionRecord dato, string etiqueta)
    {
        var duración = LogrosFfiMethods.FormatDurationEs(dato.DurationMs);
        var valor = TextoFuerte(duración, "ValorDeRécord");
        var ficha = new StackPanel
        {
            VerticalAlignment = VerticalAlignment.Center,
            Spacing = 4,
            Children = { Secundario(etiqueta), valor, TextoFuerte(dato.Title), Marca(dato.Game.Platform, 14) },
        };
        var portada = new CoverImage { Url = dato.CoverUrl, Width = 48, Height = 66, ImageStretch = Stretch.Uniform };
        return Enlace(dato.Game, FilaConDetalle(portada, ficha), $"{etiqueta} · {duración} · {dato.Title}");
    }

    private Button CrearLogroRaro(RareUnlockHighlight dato)
    {
        var plataforma = dato.Key.Game.Platform;
        var porcentaje = TextoFuerte($"{Format.FormatOneDecimal(dato.RarityPercent)}%");
        porcentaje.TextAlignment = TextAlignment.Right;
        PlatformTint.SetPlatform(porcentaje, plataforma);
        var rareza = Format.RarityName(LogrosFfiMethods.Rarity(dato.RarityPercent));
        var nombreRareza = Secundario(rareza);
        nombreRareza.TextAlignment = TextAlignment.Right;
        var icono = new CoverImage { Url = dato.IconUrl, Width = 40, Height = 40 };
        var descripción = new StackPanel
        {
            VerticalAlignment = VerticalAlignment.Center,
            Spacing = 3,
            Children = { TextoFuerte(dato.AchievementName), Marca(plataforma, 14, dato.GameTitle) },
        };
        var fila = FilaConDetalle(icono, descripción);
        fila.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto, MaxWidth = 100 });
        var marcaDeRareza = new StackPanel
        {
            VerticalAlignment = VerticalAlignment.Center,
            Spacing = 2,
            Children = { porcentaje, nombreRareza },
        };
        Grid.SetColumn(marcaDeRareza, 2);
        fila.Children.Add(marcaDeRareza);
        var logro = new AchievementDetailSource(dato.Key, dato.AchievementName, dato.GameTitle, dato.IconUrl,
            FechaMs: dato.UnlockedAtMs, Rareza: dato.RarityPercent);
        var botón = BotónDeEstadística(fila, $"{dato.AchievementName} · {dato.GameTitle} · {NombrePlataforma(plataforma)} · {porcentaje.Text} · {rareza}");
        botón.Click += async (_, _) =>
        {
            if (_visita is { } visita)
                await visita.OpenAchievement(logro, botón);
        };
        return botón;
    }

    private Button Enlace(GameKey clave, FrameworkElement contenido, string nombre)
    {
        var botón = BotónDeEstadística(contenido, nombre);
        botón.Click += (_, _) => _visita?.Navigator.Push(new Dest.GameDetail(clave));
        return botón;
    }

    private Button BotónDeEstadística(FrameworkElement contenido, string nombre)
    {
        var botón = new Button
        {
            Content = contenido,
            Style = (Style)Resources["EnlaceDeEstadística"],
        };
        AutomationProperties.SetName(botón, nombre);
        return botón;
    }

    private void ActualizarDesglose(StatsReport informe)
    {
        Desglose.Children.Clear();
        var datos = informe.PlatformBreakdown;
        if (datos.PsnTrophies.Length > 0)
        {
            var contenido = AgregarPlataforma(Platform.Psn);
            contenido.Children.Add(new MetricTile("\uE9D9", "Puntos de trofeos", $"{Cantidad(datos.PsnPoints)} pts", Platform.Psn));
            var trofeos = new Grid { ColumnSpacing = 10, RowSpacing = 8 };
            foreach (var tipo in new[] { Tier.Platinum, Tier.Gold, Tier.Silver, Tier.Bronze })
            {
                var cantidad = datos.PsnTrophies.FirstOrDefault(tramo => tramo.Tier == tipo)?.Count ?? 0;
                trofeos.Children.Add(new MetricTile("\uE735", ProfilePage.NombreTrofeo(tipo), Cantidad(cantidad),
                    imagen: PlatformAssets.Trophy(tipo)));
            }
            OrganizarCuadrícula(trofeos, 2);
            contenido.Children.Add(trofeos);
        }

        if (datos.RaHardcoreUnlocks > 0 || datos.RaSoftcoreOnlyUnlocks > 0 || datos.RaAwards.Length > 0 || informe.Highlights.RaBeatenGames > 0)
        {
            var contenido = AgregarPlataforma(Platform.RetroAchievements);
            contenido.Children.Add(new MetricTile("\uE945", "Hardcore",
                $"{Cantidad(datos.RaHardcoreUnlocks)} logros · {Cantidad(datos.RaHardcorePoints)} pts", Platform.RetroAchievements));
            if (datos.RaSoftcoreOnlyUnlocks > 0)
                contenido.Children.Add(new MetricTile("\uE7FC", "Softcore",
                    $"{Cantidad(datos.RaSoftcoreOnlyUnlocks)} logros · {Cantidad(datos.RaSoftcorePoints)} pts", Platform.RetroAchievements));
            foreach (var premio in datos.RaAwards.Where(premio => premio.Kind is RaAwardKind.Mastered or RaAwardKind.Completed))
            {
                var etiqueta = premio.Kind == RaAwardKind.Mastered ? "Masterizados" : "Completados";
                contenido.Children.Add(new MetricTile("\uE73E", etiqueta, Cantidad(premio.Count), Platform.RetroAchievements));
            }
            if (informe.Highlights.RaBeatenGames > 0)
                contenido.Children.Add(new MetricTile("\uE7C1", "Terminados", Cantidad(informe.Highlights.RaBeatenGames), Platform.RetroAchievements));
        }

        if (datos.XboxGamerscoreEarned > 0)
        {
            AgregarPlataforma(Platform.Xbox).Children.Add(new MetricTile("\uE735", "Gamerscore acumulado",
                $"{Cantidad(datos.XboxGamerscoreEarned)} G", Platform.Xbox));
        }
        DesgloseNativo.Visibility = Mostrar(Desglose.Children.Count > 0);
    }

    private StackPanel AgregarPlataforma(Platform plataforma)
    {
        var título = TextoFuerte(NombrePlataforma(plataforma), "Subsección");
        PlatformTint.SetPlatform(título, plataforma);
        var contenido = new StackPanel { Spacing = 10, Children = { FilaConDetalle(Logo(plataforma, 24), título) } };
        Desglose.Children.Add(new Border { Style = (Style)Resources["TarjetaDePlataforma"], Child = contenido });
        return contenido;
    }

    private Grid Marca(Platform plataforma, int tamaño, string? texto = null)
    {
        var rótulo = Secundario(texto ?? NombrePlataforma(plataforma));
        if (texto is null)
            PlatformTint.SetPlatform(rótulo, plataforma);
        return FilaConDetalle(Logo(plataforma, tamaño), rótulo, separación: 6);
    }

    private static Image Logo(Platform plataforma, int tamaño)
    {
        var imagen = new Image { Source = ImagenDePlataforma(plataforma), Width = tamaño, Height = tamaño,
            VerticalAlignment = VerticalAlignment.Center };
        AutomationProperties.SetAccessibilityView(imagen, AccessibilityView.Raw);
        return imagen;
    }

    private static Grid FilaConDetalle(FrameworkElement entrada, FrameworkElement detalle, double separación = 10)
    {
        var fila = new Grid
        {
            ColumnSpacing = separación,
            ColumnDefinitions = { new ColumnDefinition { Width = GridLength.Auto }, new ColumnDefinition() },
            Children = { entrada, detalle },
        };
        Grid.SetColumn(detalle, 1);
        return fila;
    }

    private static ImageSource ImagenDePlataforma(Platform plataforma) => new BitmapImage(PlatformAssets.Logo(plataforma));

    private static string NombrePlataforma(Platform plataforma) => plataforma switch
    {
        Platform.Psn => "PlayStation",
        Platform.RetroAchievements => "RetroAchievements",
        _ => Labels.PlatformLabel(plataforma),
    };

    private void AlCambiarAnchoDelInforme(object sender, SizeChangedEventArgs args) => OrganizarSecciones(args.NewSize.Width);

    private void OrganizarSecciones(double ancho)
    {
        OrganizarCuadrícula(Desglose, ancho >= 1050 ? 3 : ancho >= 730 ? 2 : 1);
        OrganizarCuadrícula(Récords, ancho >= 730 ? 2 : 1);

        var horarioEnFila = ancho >= 820;
        Grid.SetRow(PanelFranjas, horarioEnFila ? 0 : 1);
        Grid.SetColumn(PanelFranjas, horarioEnFila ? 1 : 0);
        PanelActividadHoraria.ColumnDefinitions[0].Width = new GridLength(horarioEnFila ? 1.45 : 1, GridUnitType.Star);
        PanelActividadHoraria.ColumnDefinitions[1].Width = horarioEnFila ? new GridLength(1, GridUnitType.Star) : new GridLength(0);
        PanelActividadHoraria.ColumnSpacing = horarioEnFila ? 18 : 0;

        var enFila = ancho >= 920 && PanelHitosPsn.Visibility == Visibility.Visible;
        Grid.SetRow(PanelHitosPsn, enFila ? 0 : 1);
        Grid.SetColumn(PanelHitosPsn, enFila ? 1 : 0);
        PanelEvoluciónPsn.ColumnDefinitions[0].Width = new GridLength(enFila ? 1.45 : 1, GridUnitType.Star);
        PanelEvoluciónPsn.ColumnDefinitions[1].Width = enFila ? new GridLength(1, GridUnitType.Star) : new GridLength(0);
        PanelEvoluciónPsn.ColumnSpacing = enFila ? 18 : 0;
    }

    private void AlCambiarAnchoDeTarjetas(object sender, SizeChangedEventArgs args) =>
        DistribuirTarjetas(args.NewSize.Width >= 820 ? 2 : 1);

    private void AlCambiarAnchoDeDestacados(object sender, SizeChangedEventArgs args) =>
        DistribuirDestacados(args.NewSize.Width >= 760);

    private void AlCambiarAnchoDeMeses(object sender, SizeChangedEventArgs args) => Meses.MinWidth = args.NewSize.Width;

    private void AlCambiarAnchoDeHoras(object sender, SizeChangedEventArgs args) => Horas.MinWidth = args.NewSize.Width;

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
        OrganizarCuadrícula(TarjetasTemporales, columnas);
        OrganizarCuadrícula(Tarjetas, columnas);
    }

    private static void OrganizarCuadrícula(Grid cuadrícula, int columnas)
    {
        columnas = Math.Min(columnas, Math.Max(1, cuadrícula.Children.Count));
        if (cuadrícula.ColumnDefinitions.Count != columnas)
        {
            cuadrícula.ColumnDefinitions.Clear();
            for (var i = 0; i < columnas; i++)
                cuadrícula.ColumnDefinitions.Add(new ColumnDefinition());
        }
        var filas = (cuadrícula.Children.Count + columnas - 1) / columnas;
        if (cuadrícula.RowDefinitions.Count != filas)
        {
            cuadrícula.RowDefinitions.Clear();
            for (var i = 0; i < filas; i++)
                cuadrícula.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        }
        for (var i = 0; i < cuadrícula.Children.Count; i++)
        {
            var tarjeta = (FrameworkElement)cuadrícula.Children[i];
            Grid.SetRow(tarjeta, i / columnas);
            Grid.SetColumn(tarjeta, i % columnas);
        }
    }

    private TextBlock Secundario(string texto) => new() { Text = texto, Style = (Style)Resources["Secundario"] };

    private TextBlock TextoFuerte(string texto, string estilo = "TextoFuerte") =>
        new() { Text = texto, Style = (Style)Resources[estilo] };

    private static string Cantidad(long valor) => FormatLongThousands(valor);

    private static SolidColorBrush Pincel(uint color) => new(ThemeApplier.ColorArgb(color));

    private static Visibility Mostrar(bool visible) => visible ? Visibility.Visible : Visibility.Collapsed;
}
