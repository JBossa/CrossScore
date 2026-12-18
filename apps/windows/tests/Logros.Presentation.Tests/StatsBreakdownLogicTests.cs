using Logros.Core.Ffi;
using Logros.Presentation.Stats;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class StatsBreakdownLogicTests
{
    private static readonly long Jan2026NightUtc =
        new DateTimeOffset(2026, 1, 15, 22, 30, 0, TimeSpan.Zero).ToUnixTimeMilliseconds();
    private static readonly long Feb2026MorningUtc =
        new DateTimeOffset(2026, 2, 10, 9, 15, 0, TimeSpan.Zero).ToUnixTimeMilliseconds();

    private static StatsSnapshot SampleSnapshot()
    {
        var psnKey = new GameKey(Platform.Psn, "1");
        var steamKey = new GameKey(Platform.Steam, "2");
        var raKey = new GameKey(Platform.RetroAchievements, "3");

        StatGameInput[] games =
        [
            new(psnKey, "Astro Bot", "PS5", new Progress(20, 20), new Progress(0, 0), Jan2026NightUtc, Jan2026NightUtc, Jan2026NightUtc, null, [], "c1"),
            new(steamKey, "Hades", null, new Progress(9, 10), new Progress(0, 0), null, Jan2026NightUtc, null, null, [], "c2"),
            new(raKey, "Super Metroid", "SNES", new Progress(0, 25), new Progress(0, 0), null, null, null, null, [], "c3"),
        ];

        StatUnlockInput[] unlocks =
        [
            new(new AchievementKey(psnKey, "t1"), "Astro Bot", "Platino", Tier.Platinum, null, 2.1, Jan2026NightUtc, null, "i1"),
            new(new AchievementKey(steamKey, "a1"), "Hades", "Escape", null, null, 35.0, Feb2026MorningUtc, null, "i2"),
            new(new AchievementKey(raKey, "r1"), "Super Metroid", "Ridley", null, 50, 4.5, Jan2026NightUtc, Jan2026NightUtc, "i3"),
            new(new AchievementKey(psnKey, "t2"), "Astro Bot", "Sin fecha", Tier.Bronze, null, 75.0, 0, null, "i4"),
        ];

        return new StatsSnapshot(null, games, unlocks);
    }

    [Fact]
    public void CompletionBucketAndRankFilterGamesAccurately()
    {
        var snap = SampleSnapshot();

        var nearFull = StatsBreakdownLogic.Build(
            new StatsBreakdownQuery.ByCompletionBucket(CompletionBucket.NearFull), snap, TimeZoneInfo.Utc);
        Assert.Single(nearFull.Games);
        Assert.Equal("Hades", nearFull.Games[0].Title);
        Assert.Equal(Rank.A, nearFull.Games[0].Rank);

        var rankS = StatsBreakdownLogic.Build(
            new StatsBreakdownQuery.ByRank(Rank.S), snap, TimeZoneInfo.Utc);
        Assert.Single(rankS.Games);
        Assert.Equal("Astro Bot", rankS.Games[0].Title);

        var zero = StatsBreakdownLogic.Build(
            new StatsBreakdownQuery.ByCompletionBucket(CompletionBucket.Zero), snap, TimeZoneInfo.Utc);
        Assert.Single(zero.Games);
        Assert.Equal("Super Metroid", zero.Games[0].Title);
    }

    [Fact]
    public void GameCategoryHandlesGlobalPlatformsAndConsoleSubPlatforms()
    {
        var snap = SampleSnapshot();

        var psn = StatsBreakdownLogic.Build(
            new StatsBreakdownQuery.ByGameCategory("Psn", IsGlobal: true), snap, TimeZoneInfo.Utc);
        Assert.Single(psn.Games);
        Assert.Equal("PlayStation", psn.Title);

        var snes = StatsBreakdownLogic.Build(
            new StatsBreakdownQuery.ByGameCategory("SNES", IsGlobal: false), snap, TimeZoneInfo.Utc);
        Assert.Single(snes.Games);
        Assert.Equal("Super Metroid", snes.Games[0].Title);

        var otras = StatsBreakdownLogic.Build(
            new StatsBreakdownQuery.ByGameCategory("Otras", IsGlobal: false), snap, TimeZoneInfo.Utc);
        Assert.Single(otras.Games);
        Assert.Equal("Hades", otras.Games[0].Title);
    }

    [Fact]
    public void RarityMonthHourAndPeriodFilterUnlocksAndRespectLimit()
    {
        var snap = SampleSnapshot();

        var ultra = StatsBreakdownLogic.Build(
            new StatsBreakdownQuery.ByRarity(Rarity.UltraRare), snap, TimeZoneInfo.Utc);
        Assert.Equal(2, ultra.TotalCount);
        Assert.Equal(["Platino", "Ridley"], ultra.Unlocks.Select(u => u.Source.Nombre));
        Assert.True(ultra.Unlocks[1].IsHardcore);

        var capped = StatsBreakdownLogic.Build(
            new StatsBreakdownQuery.ByRarity(Rarity.UltraRare), snap, TimeZoneInfo.Utc, unlockLimit: 1);
        Assert.Single(capped.Unlocks);
        Assert.Equal(1, capped.TruncatedCount);

        var enero = StatsBreakdownLogic.Build(
            new StatsBreakdownQuery.ByMonth(new YearMonth(2026, 1), CompletionsInMonth: 1), snap, TimeZoneInfo.Utc);
        Assert.Equal(2, enero.TotalCount);
        Assert.Contains("1 juego completado", enero.Subtitle);

        var hora22 = StatsBreakdownLogic.Build(
            new StatsBreakdownQuery.ByHour(22), snap, TimeZoneInfo.Utc);
        Assert.Equal(2, hora22.TotalCount);

        var mañana = StatsBreakdownLogic.Build(
            new StatsBreakdownQuery.ByDayPeriod(DayPeriod.Morning), snap, TimeZoneInfo.Utc);
        Assert.Single(mañana.Unlocks);
        Assert.Equal("Escape", mañana.Unlocks[0].Source.Nombre);
    }

    [Fact]
    public void SearchFiltersMatchTitlesPlatformsAndConsoles()
    {
        var snap = SampleSnapshot();
        var todosJuegos = StatsBreakdownLogic.Build(
            new StatsBreakdownQuery.ByGameCategory("SNES", IsGlobal: false), snap, TimeZoneInfo.Utc).Games;
        Assert.Single(StatsBreakdownLogic.FilterGames(todosJuegos, "metroid"));
        Assert.Empty(StatsBreakdownLogic.FilterGames(todosJuegos, "zelda"));

        var todosLogros = StatsBreakdownLogic.Build(
            new StatsBreakdownQuery.ByRarity(Rarity.UltraRare), snap, TimeZoneInfo.Utc).Unlocks;
        Assert.Single(StatsBreakdownLogic.FilterUnlocks(todosLogros, "astro"));
        Assert.Single(StatsBreakdownLogic.FilterUnlocks(todosLogros, "ridley"));
    }
}
