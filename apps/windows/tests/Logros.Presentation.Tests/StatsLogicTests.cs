using System.Globalization;
using Logros.Core.Ffi;
using Logros.Presentation.Stats;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class StatsLogicTests
{
    private static StatsReport SampleReport(
        Platform? filter = null,
        StatsHighlights? highlights = null,
        MonthlyActivityPoint[]? monthly = null,
        TimeOfDayActivity? timeOfDay = null,
        CompletionBucketSlice[]? buckets = null,
        RankSlice[]? ranks = null,
        RarityBreakdown? rarity = null,
        CategorySlice[]? categories = null) =>
        new(
            Filter: filter,
            Highlights: highlights ?? new StatsHighlights(
                TotalGames: 100,
                StartedGames: 80,
                CompletedGames: 25,
                PlatinumOrFullGames: 30,
                RaBeatenGames: 4,
                TotalUnlocks: 1500,
                DatedUnlocks: 1497,
                UndatedUnlocks: 3,
                MeanCompletion: 60.4,
                BestMonth: new MonthlyActivityPoint(new YearMonth(2025, 12), 140, 2),
                LongestStreakDays: 14,
                FastestCompletion: new CompletionRecord(new GameKey(Platform.Psn, "1"), "Astro Bot", 7_200_000, null),
                SlowestCompletion: new CompletionRecord(new GameKey(Platform.Steam, "2"), "Hades", 86_400_000 * 10L, null),
                RarestUnlocks:
                [
                    new RareUnlockHighlight(
                        new AchievementKey(new GameKey(Platform.Psn, "1"), "a1"),
                        "Platino Estelar",
                        "Astro Bot",
                        1.4,
                        1_700_000_000_000,
                        null),
                ]),
            GamesByCategory: categories ??
            [
                new CategorySlice("Psn", 60, 0.6),
                new CategorySlice("Steam", 40, 0.4),
            ],
            UnlocksByPlatform:
            [
                new PlatformSlice(Platform.Psn, 900, 0.6),
                new PlatformSlice(Platform.Steam, 600, 0.4),
            ],
            CompletionBuckets: buckets ??
            [
                new CompletionBucketSlice(CompletionBucket.Zero, 20, 0.2),
                new CompletionBucketSlice(CompletionBucket.Complete, 30, 0.3),
            ],
            Ranks: ranks ??
            [
                new RankSlice(Rank.S, 30, 0.3),
                new RankSlice(Rank.A, 20, 0.2),
            ],
            Rarity: rarity ?? new RarityBreakdown(
                [
                    new RaritySlice(Rarity.UltraRare, 150, 0.1),
                    new RaritySlice(Rarity.Common, 1350, 0.9),
                ],
                UnknownCount: 12),
            MonthlyActivity: monthly ??
            [
                new MonthlyActivityPoint(new YearMonth(2025, 11), 80, 1),
                new MonthlyActivityPoint(new YearMonth(2025, 12), 140, 2),
                new MonthlyActivityPoint(new YearMonth(2026, 1), 110, 0),
            ],
            CumulativeProgression: [],
            CumulativeTimeline: [],
            TimeOfDay: timeOfDay ?? new TimeOfDayActivity(
                [new HourlyActivityPoint(21, 320)],
                [
                    new DayPeriodSlice(DayPeriod.Morning, 100, 0.2),
                    new DayPeriodSlice(DayPeriod.Night, 400, 0.8),
                ],
                new HourlyActivityPoint(21, 320),
                new DayPeriodSlice(DayPeriod.Night, 400, 0.8)),
            PlatformBreakdown: new PlatformSpecificBreakdown([], 0, 0, 0, 0, 0, [], 0),
            PsnLevelTimeline: null);

    [Fact]
    public void ScopeHeader_AdaptsToGlobalPlatformAndLoadingStates()
    {
        var global = StatsLogic.BuildScopeHeader(SampleReport(), null);
        Assert.Contains("todas tus plataformas", global.Subtitle);
        Assert.Equal("1.500 logros · 100 juegos", global.SummaryPill);

        var psn = StatsLogic.BuildScopeHeader(SampleReport(filter: Platform.Psn), Platform.Psn);
        Assert.Contains("PlayStation", psn.Subtitle);
        Assert.Equal("1.500 logros · 100 juegos", psn.SummaryPill);

        var loading = StatsLogic.BuildScopeHeader(SampleReport(filter: null), Platform.Steam);
        Assert.Contains("Steam", loading.Subtitle);
        Assert.Equal("Actualizando…", loading.SummaryPill);

        var singular = StatsLogic.BuildScopeHeader(
            SampleReport(highlights: SampleReport().Highlights with { TotalGames = 1, TotalUnlocks = 1 }),
            null);
        Assert.Equal("1 logro · 1 juego", singular.SummaryPill);
    }

    [Fact]
    public void StartedGamesSummary_ExplainsUnstartedCount()
    {
        var baseH = SampleReport().Highlights;
        Assert.Equal("80 de 100 iniciados · 20 sin empezar", StatsLogic.StartedGamesSummary(baseH));
        Assert.Equal("100 de 100 iniciados · Todos empezados",
            StatsLogic.StartedGamesSummary(baseH with { StartedGames = 100, TotalGames = 100 }));
        Assert.Equal("Sin juegos registrados",
            StatsLogic.StartedGamesSummary(baseH with { StartedGames = 0, TotalGames = 0 }));
    }

    [Fact]
    public void HeroInsight_CombinesCompletionAndChronotypeNaturally()
    {
        var texto = StatsLogic.BuildHeroInsight(SampleReport());
        Assert.Equal("El 30% de tus juegos medibles está al 100% y sueles jugar más por la noche.", texto);

        var vacío = StatsLogic.BuildHeroInsight(SampleReport(
            highlights: SampleReport().Highlights with { TotalGames = 0, TotalUnlocks = 0 },
            buckets: [],
            monthly: [],
            timeOfDay: new TimeOfDayActivity([], [], null, null)));
        Assert.Null(vacío);
    }

    [Fact]
    public void QuickInsights_MapEachCardToExpectedTabWithFallback()
    {
        var tarjetas = StatsLogic.BuildQuickInsights(SampleReport());
        Assert.Equal(3, tarjetas.Count);
        Assert.Equal(StatsTab.Activity, tarjetas[0].TargetTab);
        Assert.Contains("110,0 logros/mes", tarjetas[0].Headline);
        Assert.Contains("dic 25 (140)", tarjetas[0].Detail);
        Assert.Contains("9 p. m.", tarjetas[0].Detail);

        Assert.Equal(StatsTab.Library, tarjetas[1].TargetTab);
        Assert.Contains("30 juegos en rango S (30%)", tarjetas[1].Headline);
        Assert.Contains("150 logros ultra raros", tarjetas[1].Detail);

        Assert.Equal(StatsTab.Records, tarjetas[2].TargetTab);
        Assert.Equal("1,4% · Platino Estelar", tarjetas[2].Headline);
        Assert.Contains("Astro Bot", tarjetas[2].Detail);

        var sinDatos = StatsLogic.BuildQuickInsights(SampleReport(
            highlights: SampleReport().Highlights with
            {
                FastestCompletion = null,
                SlowestCompletion = null,
                RarestUnlocks = [],
            },
            monthly: [],
            timeOfDay: new TimeOfDayActivity([], [], null, null),
            ranks: [],
            rarity: new RarityBreakdown([], 0),
            categories: []));
        Assert.Equal("Sin fechas aún", sinDatos[0].Headline);
        Assert.Equal("Distribuciones", sinDatos[1].Headline);
        Assert.Equal("Sin récords todavía", sinDatos[2].Headline);
    }

    [Fact]
    public void MonthlyWindow_SlicesPeriodAndComputesStats()
    {
        var meses = Enumerable.Range(1, 14)
            .Select(i => new MonthlyActivityPoint(
                new YearMonth(2025 + (i - 1) / 12, (uint)((i - 1) % 12 + 1)),
                Unlocks: i * 10,
                Completions: i % 2))
            .ToArray();

        var seis = StatsLogic.SummarizeMonthlyWindow(meses, StatsPeriod.SixMonths);
        Assert.Equal(6, seis.Points.Length);
        Assert.Equal(690, seis.TotalUnlocks);
        Assert.Equal(3, seis.TotalCompletions);
        Assert.Equal(115.0, seis.AverageUnlocks);
        Assert.Equal(140, seis.BestMonth?.Unlocks);

        var doce = StatsLogic.SummarizeMonthlyWindow(meses, StatsPeriod.TwelveMonths);
        Assert.Equal(12, doce.Points.Length);

        var todo = StatsLogic.SummarizeMonthlyWindow(meses, StatsPeriod.All);
        Assert.Equal(14, todo.Points.Length);

        var vacío = StatsLogic.SummarizeMonthlyWindow([], StatsPeriod.SixMonths);
        Assert.Empty(vacío.Points);
        Assert.Null(vacío.BestMonth);
    }

    [Theory]
    [InlineData(DayPeriod.EarlyMorning, "Perfil madrugador")]
    [InlineData(DayPeriod.Morning, "Perfil de mañana")]
    [InlineData(DayPeriod.Afternoon, "Perfil de tarde")]
    [InlineData(DayPeriod.Night, "Perfil nocturno")]
    public void Chronotype_ReturnsFriendlyProfileForEachPeriod(DayPeriod period, string expected)
    {
        var activity = new TimeOfDayActivity(
            [],
            [new DayPeriodSlice(period, 10, 1.0)],
            null,
            new DayPeriodSlice(period, 10, 1.0));
        var info = StatsLogic.ClassifyChronotype(activity);
        Assert.NotNull(info);
        Assert.Equal(expected, info.Label);
    }

    [Fact]
    public void Chronotype_ReturnsNullWhenNoDatedUnlocks()
    {
        var empty = new TimeOfDayActivity([], [], null, null);
        Assert.Null(StatsLogic.ClassifyChronotype(empty));
    }

    [Fact]
    public void CaptionsAndFormatting_AreCultureInvariant()
    {
        var prev = CultureInfo.CurrentCulture;
        try
        {
            CultureInfo.CurrentCulture = CultureInfo.GetCultureInfo("en-US");
            Assert.Equal("Noviembre 2025: 80 logros · 1 completado",
                StatsLogic.DescribeMonth(new MonthlyActivityPoint(new YearMonth(2025, 11), 80, 1)));
            Assert.Equal("9:00 p. m. – 10:00 p. m.: 1 logro (25,0%)",
                StatsLogic.DescribeHour(new HourlyActivityPoint(21, 1), 4));
            Assert.Equal("< 5%", StatsLogic.RarityRangeCaption(Rarity.UltraRare));
            Assert.Equal("100%", StatsLogic.RankRangeCaption(Rank.S));
            Assert.Equal("Casi listo", StatsLogic.CompletionBucketHint(CompletionBucket.NearFull));
            Assert.Equal("PlayStation", StatsLogic.CategoryDisplayLabel("Psn", isGlobal: true));
            Assert.Equal("PS5", StatsLogic.CategoryDisplayLabel("PS5", isGlobal: false));
        }
        finally
        {
            CultureInfo.CurrentCulture = prev;
        }
    }
}
