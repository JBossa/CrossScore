// Datos de apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/stats/StatsScreenTest.kt.
using System.Globalization;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Stats;
using Xunit;
using static Logros.Presentation.Stats.StatsFormat;

namespace Logros.Presentation.Tests;

public class StatsFormatTests
{
    [Theory]
    [InlineData("de-DE")]
    [InlineData("en-US")]
    public void FormatsDoNotDependOnCurrentCulture(string cultura)
    {
        var anterior = CultureInfo.CurrentCulture;
        try
        {
            CultureInfo.CurrentCulture = CultureInfo.GetCultureInfo(cultura);

            Assert.Equal("ene 26", YearMonthShortLabel(new(2026, 1)));
            Assert.Equal("mar 26", YearMonthShortLabel(new(2026, 3)));
            Assert.Equal("Enero 2026", YearMonthFullLabel(new(2026, 1)));
            Assert.Equal("Marzo 2026", YearMonthFullLabel(new(2026, 3)));
            Assert.Equal("100%", CompletionBucketLabel(CompletionBucket.Complete));
            Assert.Equal("Madrugada", DayPeriodLabel(DayPeriod.EarlyMorning));
            Assert.Equal("6:00 p. m. – 12:00 a. m.", DayPeriodRange(DayPeriod.Night));
            Assert.Equal("6 a. m.–12 p. m.", DayPeriodShortRange(DayPeriod.Morning));
            Assert.Equal("12:00 a. m. – 1:00 a. m.", FormatHourRange(0));
            Assert.Equal("11:00 p. m. – 12:00 a. m.", FormatHourRange(23));
            Assert.Equal("9 a. m.", FormatHourShort(9));
            Assert.Equal("12 p. m.", FormatHourShort(12));
            Assert.Equal("0", FormatLongThousands(0));
            Assert.Equal("3", FormatLongThousands(3));
            Assert.Equal("18.611", FormatLongThousands(18_611));
            Assert.Equal("-9.223.372.036.854.775.808", FormatLongThousands(long.MinValue));
        }
        finally
        {
            CultureInfo.CurrentCulture = anterior;
        }
    }

    [Theory]
    [InlineData(CompletionBucket.Zero, "0%")]
    [InlineData(CompletionBucket.Low, "1–24%")]
    [InlineData(CompletionBucket.MidLow, "25–49%")]
    [InlineData(CompletionBucket.MidHigh, "50–74%")]
    [InlineData(CompletionBucket.NearFull, "75–99%")]
    [InlineData(CompletionBucket.Complete, "100%")]
    public void CompletionBucketLabels(CompletionBucket tramo, string texto) =>
        Assert.Equal(texto, CompletionBucketLabel(tramo));

    [Fact]
    public void MonthLabelsClampToTheYear()
    {
        Assert.Equal("ene 26", YearMonthShortLabel(new(2026, 0)));
        Assert.Equal("Diciembre 2026", YearMonthFullLabel(new(2026, uint.MaxValue)));
    }

    [Fact]
    public void RarityAndRankUseDarkPaletteArgb()
    {
        Assert.Equal([0xFFE8B84Au, 0xFFA78BFAu, 0xFF9FD3FFu, 0xFF34D399u, 0xFFA39EB8u],
            new[] { Rarity.UltraRare, Rarity.VeryRare, Rarity.Rare, Rarity.Uncommon, Rarity.Common }.Select(RarityColor));
        Assert.Equal([0xFFE8B84Au, 0xFF9FD3FFu, 0xFFA78BFAu, 0xFF34D399u, 0xFFC0C4CCu, 0xFFA39EB8u, 0xFFA39EB8u],
            new[] { Rank.S, Rank.A, Rank.B, Rank.C, Rank.D, Rank.E, Rank.F }.Select(RankColor));
    }

    [Theory]
    [InlineData(true, 0xFF60A5FAu, 0xFFA39EB8u, 0xFF34D399u, 0xFF7BCBEEu, 0xFFE8B84Au)]
    [InlineData(false, 0xFF2563EBu, 0xFF5B5670u, 0xFF16704Bu, 0xFF176582u, 0xFF8A5A00u)]
    public void LosColoresDeDistribuciónSiguenElTemaYElAcento(
        bool oscuro, uint línea, uint tenue, uint éxito, uint steam, uint oro)
    {
        Assert.Equal(línea, RarityColor(Rarity.VeryRare, oscuro, AccentColor.Azul));
        Assert.Equal(tenue, RarityColor(Rarity.Common, oscuro, AccentColor.Azul));
        Assert.Equal(línea, RankColor(Rank.B, oscuro, AccentColor.Azul));
        Assert.Equal(éxito, RankColor(Rank.C, oscuro, AccentColor.Azul));
        Assert.Equal(línea, CompletionColor(CompletionBucket.NearFull, oscuro, AccentColor.Azul));
        Assert.Equal(oro, CompletionColor(CompletionBucket.Complete, oscuro, AccentColor.Azul));
        Assert.Equal(steam, PlatformColor(Platform.Steam, oscuro));
        Assert.Equal(éxito, DayPeriodColor(DayPeriod.Morning, oscuro, AccentColor.Azul));
        Assert.Equal(oro, DayPeriodColor(DayPeriod.Afternoon, oscuro, AccentColor.Azul));
        Assert.Equal(línea, DayPeriodColor(DayPeriod.Night, oscuro, AccentColor.Azul));
    }
}

public class StatsInputsTests
{
    [Fact]
    public void GameInputCopiesFieldsAndPrefersPortraitArtwork()
    {
        var juego = new Game(new GameKey(Platform.Psn, "psn-1"), "Astro Bot", "portada", null, "PS5", null, null);
        var progreso = new Progress(2, 2);
        var dlc = new Progress(1, 2);
        var premio = new RaGameAward(RaAwardKind.Mastered, 20_000);
        RaGameAward[] premiosSubsets = [];
        var entrada = new GameListEntry(juego, true, progreso, dlc, 1, [], null,
            20_000, 10_000, 20_000, 20_000, premio, premiosSubsets, 20_000, 1, 2.5);
        var esperado = new StatGameInput(juego.Key, "Astro Bot", "PS5", progreso, dlc, 20_000, 10_000, 20_000, premio,
            premiosSubsets, "miniatura");
        var arte = new GameArt(1, "hero", "logo", "retrato", "miniatura");

        Assert.Equal(esperado, StatsInputs.ToStatGameInput(entrada, arte));
        Assert.Equal(esperado with { CoverUrl = "retrato" },
            StatsInputs.ToStatGameInput(entrada, arte with { PortraitThumbUrl = null }));
        Assert.Equal(esperado with { CoverUrl = "portada" }, StatsInputs.ToStatGameInput(entrada));
    }

    [Fact]
    public void GameInputForwardsRaSubsetAwards()
    {
        var juego = new Game(new GameKey(Platform.RetroAchievements, "1"), "Sonic", "portada", null, "Mega Drive", null, null);
        RaGameAward[] premiosSubsets =
        [
            new(RaAwardKind.Mastered, 30_000),
            new(RaAwardKind.Completed, 40_000),
        ];
        var entrada = new GameListEntry(juego, true, new Progress(10, 10), new Progress(8, 12), 2, [], null,
            null, 10_000, 20_000, 40_000, new RaGameAward(RaAwardKind.Mastered, 20_000), premiosSubsets, 40_000, 0, null);

        var entradaStats = StatsInputs.ToStatGameInput(entrada);

        Assert.Equal(premiosSubsets, entradaStats.SubsetRaAwards);
        Assert.Equal(new RaGameAward(RaAwardKind.Mastered, 20_000), entradaStats.RaAward);
    }

    [Fact]
    public void UnlockInputCopiesFields()
    {
        var clave = new AchievementKey(new GameKey(Platform.Psn, "psn-1"), "p1");
        var fila = new UnlockStatRow(clave, "Astro Bot", "Platino Astro", Tier.Platinum, 50, 2.5, 10_000, 20_000, "icono");
        var esperado = new StatUnlockInput(clave, "Astro Bot", "Platino Astro", Tier.Platinum, 50, 2.5, 10_000, 20_000, "icono");
        Assert.Equal(esperado, StatsInputs.ToStatUnlockInput(fila));
    }
}
