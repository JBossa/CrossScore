// Puerto de apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/games/GameListLogicTest.kt
using Logros.Core.Ffi;
using Logros.Presentation.Games;
using Xunit;
using static Logros.Presentation.Games.GameListLogic;

namespace Logros.Presentation.Tests;

public class GameListLogicTests
{
    [Fact]
    public void FiltersSplitCompletedInProgressAndNotStarted()
    {
        GameListEntry[] juegos =
        [
            Entrada("done", new Progress(10, 10)),
            Entrada("beaten", new Progress(10, 10), premio: new RaGameAward(RaAwardKind.BeatenSoftcore, 5_000)),
            Entrada("prog", new Progress(3, 10)),
            Entrada("none", new Progress(0, 10)),
            Entrada("dlcOnly", new Progress(0, 10), new Progress(1, 2), 1),
        ];
        IEnumerable<string> Filtrar(GameFilter filtro) => Títulos(ApplyQuery(juegos, new GameListQuery(Filter: filtro)));
        Assert.Equal(["done", "beaten", "prog", "none", "dlcOnly"], Filtrar(GameFilter.All));
        Assert.Equal(["done"], Filtrar(GameFilter.Completed));
        Assert.Equal(["none"], Filtrar(GameFilter.NotStarted));
        Assert.Equal(["beaten", "prog", "dlcOnly"], Filtrar(GameFilter.InProgress));
    }

    [Fact]
    public void SameRowsComparesContentNotListReferences()
    {
        GameListEntry[] juegos = [Entrada("a", new Progress(3, 10)), Entrada("b", new Progress(0, 10))];
        GameRowUi[] Filas() => juegos.Select(juego => ToRowUi(juego)).ToArray();
        Assert.True(SameRows(Filas(), Filas()));
        Assert.False(SameRows(Filas(), Filas()[..1]));
        Assert.False(SameRows(Filas(), [ToRowUi(Entrada("a", new Progress(4, 10))), Filas()[1]]));
        var fila = Filas()[0];
        Assert.True(SameRows([fila with { EarnedByTier = [new TierCount(Tier.Gold, 1)] }], [fila with { EarnedByTier = [new TierCount(Tier.Gold, 1)] }]));
        Assert.False(SameRows([fila with { EarnedByTier = [new TierCount(Tier.Gold, 1)] }], [fila with { EarnedByTier = [new TierCount(Tier.Gold, 2)] }]));
    }

    [Fact]
    public void PercentSortPutsUnknownLast()
    {
        GameListEntry[] juegos =
        [
            Entrada("zero", new Progress(0, 0)), Entrada("b", new Progress(5, 10)),
            Entrada("a", new Progress(5, 10)), Entrada("top", new Progress(9, 10)),
        ];
        Assert.Equal(["top", "a", "b", "zero"], Títulos(ApplyQuery(juegos, new GameListQuery(Sort: GameSort.Percent))));
    }

    [Fact]
    public void AlphaSortIgnoresCase()
    {
        GameListEntry[] juegos = [Entrada("beta"), Entrada("Alfa"), Entrada("charlie")];
        Assert.Equal(["Alfa", "beta", "charlie"], Títulos(ApplyQuery(juegos, new GameListQuery(Sort: GameSort.Alpha))));
    }

    [Fact]
    public void RecentKeepsRepositoryOrder()
    {
        GameListEntry[] juegos = [Entrada("c"), Entrada("a"), Entrada("b")];
        Assert.Equal(["c", "a", "b"], Títulos(ApplyQuery(juegos, new GameListQuery())));
    }

    [Fact]
    public void SortCycles()
    {
        Assert.Equal(GameSort.Percent, GameSort.Recent.Next());
        Assert.Equal(GameSort.Alpha, GameSort.Percent.Next());
        Assert.Equal(GameSort.Recent, GameSort.Alpha.Next());
    }

    [Fact]
    public void PlatformFilter()
    {
        GameListEntry[] juegos = [Entrada("s"), Entrada("p", plataforma: Platform.Psn)];
        Assert.Equal(["p"], Títulos(ApplyQuery(juegos, new GameListQuery(Platform: Platform.Psn))));
    }

    [Fact]
    public void RowWithoutAchievementsShowsDash()
    {
        var fila = ToRowUi(Entrada("x", new Progress(0, 0)));
        Assert.Equal("—", fila.ProgressText);
        Assert.Null(fila.Rank);
        Assert.Null(fila.Percent);
    }

    [Fact]
    public void RowProgressAndRank()
    {
        var fila = ToRowUi(Entrada("x", new Progress(10, 10)));
        Assert.Equal("10/10", fila.ProgressText);
        Assert.Equal(Rank.S, fila.Rank);
    }

    [Fact]
    public void RowDlcText()
    {
        Assert.Null(ToRowUi(Entrada("x")).DlcText);
        Assert.Equal("1 DLC · 1/2", ToRowUi(Entrada("x", dlc: new Progress(1, 2), gruposDlc: 1)).DlcText);
        Assert.Equal("2 DLC · 3/6", ToRowUi(Entrada("x", dlc: new Progress(3, 6), gruposDlc: 2)).DlcText);
    }

    [Fact]
    public void RowUsesThumbThenPortrait()
    {
        var entrada = Entrada("x");
        Assert.Equal("t", ToRowUi(entrada, new GameArt(1, null, null, "p", "t")).CoverArtUrl);
        Assert.Equal("p", ToRowUi(entrada, new GameArt(1, null, null, "p", null)).CoverArtUrl);
        Assert.Null(ToRowUi(entrada, null).CoverArtUrl);
    }

    [Fact]
    public void PlatformCaption()
    {
        Assert.Equal("Steam · 37%", ToRowUi(Entrada("x", new Progress(37, 100))).PlatformCaption);
        Assert.Equal("Steam", ToRowUi(Entrada("x", new Progress(0, 0))).PlatformCaption);
    }

    [Fact]
    public void ChipsOnlyLinked()
    {
        Assert.Equal([null, Platform.Psn, Platform.Steam], LinkedPlatformChips([Platform.Steam, Platform.Psn]));
    }

    private static GameListEntry Entrada(string título, Progress? progreso = null, Progress? dlc = null,
        int gruposDlc = 0, Platform plataforma = Platform.Steam, RaGameAward? premio = null) =>
        new(new Game(new GameKey(plataforma, título), título, null, null, null, null, null),
            true, progreso ?? new Progress(0, 10), dlc ?? new Progress(0, 0), gruposDlc, [], null,
            null, null, null, premio, null, 0, null);

    private static IEnumerable<string> Títulos(IEnumerable<GameListEntry> entradas) =>
        entradas.Select(entrada => entrada.Game.Title);
}
