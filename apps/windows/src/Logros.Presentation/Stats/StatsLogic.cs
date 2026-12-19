using Logros.Core.Ffi;
using Logros.Presentation.Common;
using static System.FormattableString;

namespace Logros.Presentation.Stats;

public enum StatsTab
{
    Overview,
    Activity,
    Library,
    Records,
}

public enum StatsPeriod
{
    SixMonths,
    TwelveMonths,
    All,
}

public sealed record StatsScopeHeader(string Subtitle, string SummaryPill);

public sealed record StatsQuickInsight(
    StatsTab TargetTab,
    string Glyph,
    string Eyebrow,
    string Headline,
    string Detail);

public sealed record ChronotypeInfo(string Label, string Glyph);

public sealed record MonthlyWindowStats(
    MonthlyActivityPoint[] Points,
    int TotalUnlocks,
    int TotalCompletions,
    double AverageUnlocks,
    MonthlyActivityPoint? BestMonth);

public static class StatsLogic
{
    public static string PlatformDisplayName(Platform platform) => platform switch
    {
        Platform.Psn => "PlayStation",
        Platform.RetroAchievements => "RetroAchievements",
        _ => Labels.PlatformLabel(platform),
    };

    public static string PlatformShortFilterName(Platform platform) => platform switch
    {
        Platform.Psn => "PlayStation",
        Platform.RetroAchievements => "RA",
        _ => Labels.PlatformLabel(platform),
    };

    public static StatsScopeHeader BuildScopeHeader(StatsReport? report, Platform? selectedPlatform)
    {
        var subtitle = selectedPlatform is { } platform
            ? $"Resumen de progreso, ritmo de juego y récords en {PlatformDisplayName(platform)}."
            : "Tu progreso, ritmo de juego y récords en todas tus plataformas.";

        if (report is null || report.Filter != selectedPlatform)
            return new StatsScopeHeader(subtitle, "Actualizando…");

        var logros = report.Highlights.TotalUnlocks == 1
            ? "1 logro"
            : $"{Format.FormatThousands(report.Highlights.TotalUnlocks)} logros";
        var juegos = report.Highlights.TotalGames == 1
            ? "1 juego"
            : $"{Format.FormatThousands(report.Highlights.TotalGames)} juegos";

        return new StatsScopeHeader(subtitle, $"{logros} · {juegos}");
    }

    public static string StartedGamesSummary(StatsHighlights highlights)
    {
        var iniciados = Format.FormatThousands(highlights.StartedGames);
        var totales = Format.FormatThousands(highlights.TotalGames);
        var sinEmpezar = Math.Max(0, highlights.TotalGames - highlights.StartedGames);
        if (highlights.TotalGames == 0)
            return "Sin juegos registrados";

        return sinEmpezar == 0
            ? $"{iniciados} de {totales} iniciados · Todos empezados"
            : $"{iniciados} de {totales} iniciados · {Format.FormatThousands(sinEmpezar)} sin empezar";
    }

    public static string StreakText(int longestStreakDays) => longestStreakDays switch
    {
        <= 0 => "0 días",
        1 => "1 día",
        _ => Invariant($"{Format.FormatThousands(longestStreakDays)} días"),
    };

    public static string StreakCaption(int longestStreakDays) => longestStreakDays > 0
        ? "Días seguidos ganando logros"
        : "Sin días consecutivos aún";

    public static string UnlocksCaption(StatsHighlights highlights) => highlights.UndatedUnlocks switch
    {
        <= 0 when highlights.StartedGames == 1 => "En 1 juego iniciado",
        <= 0 when highlights.StartedGames > 1 => $"En {Format.FormatThousands(highlights.StartedGames)} juegos iniciados",
        <= 0 => "Desbloqueos registrados",
        1 => "Incluye 1 sin fecha",
        var n => $"Incluye {Format.FormatThousands(n)} sin fecha",
    };

    public static string? BuildHeroInsight(StatsReport report)
    {
        var h = report.Highlights;
        if (h.TotalGames == 0 && h.TotalUnlocks == 0)
            return null;

        var partes = new List<string>(2);
        var completadosTramo = report.CompletionBuckets.FirstOrDefault(b => b.Key == CompletionBucket.Complete);
        if (completadosTramo is { Count: > 0 })
        {
            var pct = (int)Math.Round(completadosTramo.Fraction * 100, MidpointRounding.AwayFromZero);
            partes.Add(pct > 0
                ? Invariant($"El {pct}% de tus juegos medibles está al 100%")
                : completadosTramo.Count == 1
                    ? "Tienes 1 juego al 100%"
                    : $"Tienes {Format.FormatThousands(completadosTramo.Count)} juegos al 100%");
        }

        if (report.TimeOfDay.PeakPeriod is { Count: > 0 } franja)
        {
            partes.Add($"sueles jugar más por la {StatsFormat.DayPeriodLabel(franja.Key).ToLowerInvariant()}");
        }
        else if (report.MonthlyActivity.Length > 0)
        {
            var resumen = SummarizeMonthlyWindow(report.MonthlyActivity, StatsPeriod.TwelveMonths);
            if (resumen.TotalUnlocks > 0)
                partes.Add($"llevas {Format.FormatOneDecimal(resumen.AverageUnlocks)} logros/mes de media");
        }

        if (partes.Count == 0)
            return h.StartedGames > 0
                ? $"Has iniciado {Format.FormatThousands(h.StartedGames)} de {Format.FormatThousands(h.TotalGames)} juegos en tu biblioteca."
                : "Empieza a desbloquear logros para ver tendencias personalizadas.";

        if (partes.Count == 1)
            return CapitalizeFirst(partes[0]) + ".";

        return $"{CapitalizeFirst(partes[0])} y {partes[1]}.";
    }

    public static IReadOnlyList<StatsQuickInsight> BuildQuickInsights(StatsReport report) =>
    [
        BuildActivityInsight(report),
        BuildLibraryInsight(report),
        BuildRecordsInsight(report),
    ];

    public static ChronotypeInfo? ClassifyChronotype(TimeOfDayActivity activity)
    {
        var franja = activity.PeakPeriod ?? activity.Periods.MaxBy(p => p.Count);
        if (franja is null || franja.Count <= 0)
            return null;

        return franja.Key switch
        {
            DayPeriod.EarlyMorning => new ChronotypeInfo("Perfil madrugador", "\uE708"),
            DayPeriod.Morning => new ChronotypeInfo("Perfil de mañana", "\uE706"),
            DayPeriod.Afternoon => new ChronotypeInfo("Perfil de tarde", "\uE706"),
            DayPeriod.Night => new ChronotypeInfo("Perfil nocturno", "\uE708"),
            _ => null,
        };
    }

    public static MonthlyWindowStats SummarizeMonthlyWindow(MonthlyActivityPoint[] allPoints, StatsPeriod period)
    {
        if (allPoints.Length == 0)
            return new MonthlyWindowStats([], 0, 0, 0, null);

        var slice = period switch
        {
            StatsPeriod.SixMonths => allPoints.TakeLast(6).ToArray(),
            StatsPeriod.TwelveMonths => allPoints.TakeLast(12).ToArray(),
            _ => allPoints,
        };

        var totalUnlocks = slice.Sum(m => m.Unlocks);
        var totalCompletions = slice.Sum(m => m.Completions);
        var average = slice.Length > 0 ? totalUnlocks / (double)slice.Length : 0.0;
        var best = slice.MaxBy(m => m.Unlocks);
        if (best is { Unlocks: <= 0 })
            best = null;

        return new MonthlyWindowStats(slice, totalUnlocks, totalCompletions, average, best);
    }

    public static string DescribeMonth(MonthlyActivityPoint month)
    {
        var logros = month.Unlocks == 1 ? "1 logro" : $"{Format.FormatThousands(month.Unlocks)} logros";
        var completados = month.Completions switch
        {
            0 => "",
            1 => " · 1 completado",
            _ => Invariant($" · {Format.FormatThousands(month.Completions)} completados"),
        };
        return $"{StatsFormat.YearMonthFullLabel(month.Month)}: {logros}{completados}";
    }

    public static string DescribeHour(HourlyActivityPoint point, int totalDated)
    {
        var logros = point.Unlocks == 1 ? "1 logro" : $"{Format.FormatThousands(point.Unlocks)} logros";
        var pct = Format.FormatOneDecimal(totalDated > 0 ? point.Unlocks * 100.0 / totalDated : 0.0);
        return $"{StatsFormat.FormatHourRange(point.Hour)}: {logros} ({pct}%)";
    }

    public static string RarityRangeCaption(Rarity rarity) => rarity switch
    {
        Rarity.UltraRare => "< 5%",
        Rarity.VeryRare => "5–10%",
        Rarity.Rare => "10–20%",
        Rarity.Uncommon => "20–50%",
        Rarity.Common => "≥ 50%",
        _ => "",
    };

    public static string RankRangeCaption(Rank rank) => rank switch
    {
        Rank.S => "100%",
        Rank.A => "80–99%",
        Rank.B => "60–79%",
        Rank.C => "40–59%",
        Rank.D => "20–39%",
        Rank.E => "1–19%",
        Rank.F => "0%",
        _ => "",
    };

    public static string CompletionBucketHint(CompletionBucket bucket) => bucket switch
    {
        CompletionBucket.Zero => "Sin empezar",
        CompletionBucket.Low => "Primeros pasos",
        CompletionBucket.MidLow => "En marcha",
        CompletionBucket.MidHigh => "A mitad",
        CompletionBucket.NearFull => "Casi listo",
        CompletionBucket.Complete => "Completado",
        _ => "",
    };

    public static bool HasAnyRecords(StatsHighlights highlights) =>
        highlights.FastestCompletion is not null ||
        highlights.SlowestCompletion is not null ||
        highlights.RarestUnlocks.Length > 0;

    private static StatsQuickInsight BuildActivityInsight(StatsReport report)
    {
        var ventana = SummarizeMonthlyWindow(report.MonthlyActivity, StatsPeriod.TwelveMonths);
        if (ventana.TotalUnlocks > 0)
        {
            var headline = $"{Format.FormatOneDecimal(ventana.AverageUnlocks)} logros/mes";
            var detalles = new List<string>(2);
            if (ventana.BestMonth is { } mejor)
                detalles.Add($"Mejor mes: {StatsFormat.YearMonthShortLabel(mejor.Month)} ({Format.FormatThousands(mejor.Unlocks)})");
            if (report.TimeOfDay.PeakHour is { Unlocks: > 0 } pico)
                detalles.Add($"Pico: {StatsFormat.FormatHourShort(pico.Hour)}");
            var detail = detalles.Count > 0 ? string.Join(" · ", detalles) : "Ver evolución y horarios";
            return new StatsQuickInsight(StatsTab.Activity, "\uE787", "Ritmo de actividad", headline, detail);
        }

        if (report.TimeOfDay.PeakHour is { Unlocks: > 0 } horaPico)
        {
            return new StatsQuickInsight(
                StatsTab.Activity,
                "\uE823",
                "Ritmo de actividad",
                StatsFormat.FormatHourRange(horaPico.Hour),
                "Tu franja con más desbloqueos");
        }

        return new StatsQuickInsight(
            StatsTab.Activity,
            "\uE787",
            "Ritmo de actividad",
            "Sin fechas aún",
            "Explora tus gráficas mensuales y por hora");
    }

    private static StatsQuickInsight BuildLibraryInsight(StatsReport report)
    {
        var rangoS = report.Ranks.FirstOrDefault(r => r.Key == Rank.S);
        var ultraRaro = report.Rarity.Slices.FirstOrDefault(r => r.Key == Rarity.UltraRare);
        var principal = report.GamesByCategory.FirstOrDefault();

        if (rangoS is { Count: > 0 })
        {
            var pctS = (int)Math.Round(rangoS.Fraction * 100, MidpointRounding.AwayFromZero);
            var headline = Invariant($"{Format.FormatThousands(rangoS.Count)} juegos en rango S ({pctS}%)");
            var detail = ultraRaro is { Count: > 0 }
                ? $"{Format.FormatThousands(ultraRaro.Count)} logros ultra raros ({(int)Math.Round(ultraRaro.Fraction * 100, MidpointRounding.AwayFromZero)}%)"
                : principal is not null
                    ? $"Principal: {CategoryDisplayLabel(principal.Key, report.Filter is null)} ({Format.FormatThousands(principal.Count)})"
                    : "Explora rareza, rangos y plataformas";
            return new StatsQuickInsight(StatsTab.Library, "\uE8F1", "Tu biblioteca", headline, detail);
        }

        if (principal is not null)
        {
            var nombre = CategoryDisplayLabel(principal.Key, report.Filter is null);
            var headline = $"{nombre} · {Format.FormatThousands(principal.Count)} {(principal.Count == 1 ? "juego" : "juegos")}";
            var detail = ultraRaro is { Count: > 0 }
                ? $"{Format.FormatThousands(ultraRaro.Count)} logros ultra raros"
                : "Explora rareza, completado y rangos S–F";
            return new StatsQuickInsight(StatsTab.Library, "\uE8F1", "Tu biblioteca", headline, detail);
        }

        return new StatsQuickInsight(
            StatsTab.Library,
            "\uE8F1",
            "Tu biblioteca",
            "Distribuciones",
            "Rareza, completado, rangos S–F y consolas");
    }

    private static StatsQuickInsight BuildRecordsInsight(StatsReport report)
    {
        var h = report.Highlights;
        if (h.RarestUnlocks.Length > 0)
        {
            var top = h.RarestUnlocks[0];
            var headline = $"{Format.FormatOneDecimal(top.RarityPercent)}% · {top.AchievementName}";
            var detail = h.FastestCompletion is { } rápido
                ? $"{top.GameTitle} · Más rápido: {rápido.Title}"
                : top.GameTitle;
            return new StatsQuickInsight(StatsTab.Records, "\uE735", "Logro más exclusivo", headline, detail);
        }

        if (h.FastestCompletion is { } veloz)
        {
            return new StatsQuickInsight(
                StatsTab.Records,
                "\uE945",
                "Completado más rápido",
                veloz.Title,
                LogrosFfiMethods.FormatDurationEs(veloz.DurationMs));
        }

        return new StatsQuickInsight(
            StatsTab.Records,
            "\uE735",
            "Récords y logros raros",
            "Sin récords todavía",
            "Completa un juego para estrenar tu vitrina");
    }

    public static string CategoryDisplayLabel(string key, bool isGlobal) =>
        isGlobal && Enum.TryParse<Platform>(key, true, out var platform) && Enum.IsDefined(platform)
            ? PlatformDisplayName(platform)
            : key;

    private static string CapitalizeFirst(string text) =>
        string.IsNullOrEmpty(text) ? text : char.ToUpper(text[0], System.Globalization.CultureInfo.InvariantCulture) + text[1..];
}
