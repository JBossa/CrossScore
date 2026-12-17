using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Games;
using Xunit;
using static Logros.Presentation.Tests.Fakes.DatosDeContenido;

namespace Logros.Presentation.Tests;

public sealed class BacklogLogicTests
{
    private static BacklogEntry Entry(long id, string name, string? platform, string? year = "2024", uint? steamAppId = null) =>
        new(new BacklogTitle(id, name, null, year, [], steamAppId, null), platform);

    [Fact]
    public void SummarizeFormatsEmptyPlannedAndUndecidedCounts()
    {
        var empty = BacklogLogic.Summarize([]);
        Assert.Equal(0, empty.TotalCount);
        Assert.Equal("Sin juegos en cola", empty.BadgeText);

        var single = BacklogLogic.Summarize([Entry(1, "Portal 2", "Steam")]);
        Assert.Equal("1 juego", single.BadgeText);
        Assert.Equal(1, single.PlannedCount);
        Assert.Equal(0, single.UndecidedCount);

        var mixed = BacklogLogic.Summarize([
            Entry(1, "Portal 2", "Steam"),
            Entry(2, "Elden Ring", null),
            Entry(3, "Hades", "PlayStation"),
        ]);
        Assert.Equal("3 juegos", mixed.BadgeText);
        Assert.Equal(2, mixed.PlannedCount);
        Assert.Equal(1, mixed.UndecidedCount);
    }

    [Fact]
    public void AvailableFiltersIncludeOnlyPresentPlatformsAndUndecided()
    {
        var entries = new[]
        {
            Entry(1, "Portal 2", "Steam"),
            Entry(2, "Sekiro", "Xbox"),
            Entry(3, "Hades", "Steam"),
            Entry(4, "Silksong", null),
        };

        var filters = BacklogLogic.AvailableFilters(entries);
        Assert.Collection(filters,
            all =>
            {
                Assert.Equal(BacklogFilter.AllFilter, all.Filter);
                Assert.Equal(4, all.Count);
            },
            steam =>
            {
                Assert.Equal(BacklogFilter.ForPlatform(Platform.Steam), steam.Filter);
                Assert.Equal(2, steam.Count);
                Assert.Equal(Platform.Steam, steam.Platform);
            },
            xbox =>
            {
                Assert.Equal(BacklogFilter.ForPlatform(Platform.Xbox), xbox.Filter);
                Assert.Equal(1, xbox.Count);
                Assert.Equal(Platform.Xbox, xbox.Platform);
            },
            undecided =>
            {
                Assert.Equal(BacklogFilter.UndecidedFilter, undecided.Filter);
                Assert.Equal(1, undecided.Count);
                Assert.Null(undecided.Platform);
            });
    }

    [Fact]
    public void ApplyQueryPreservesGlobalPriorityRankAndDisablesReorderWhenFilteredOrSorted()
    {
        var entries = new[]
        {
            Entry(10, "Zelda", "PlayStation", "2023"),
            Entry(20, "Alan Wake 2", "Steam", "2023"),
            Entry(30, "Metaphor", "PlayStation", "2024"),
        };

        var full = BacklogLogic.ApplyQuery(entries, BacklogFilter.AllFilter, BacklogSort.Priority);
        Assert.True(full.CanReorder);
        Assert.Equal([1, 2, 3], full.Rows.Select(r => r.PriorityRank).ToArray());
        Assert.True(full.Rows[0].IsNextToPlay);
        Assert.False(full.Rows[0].CanMoveUp);
        Assert.True(full.Rows[0].CanMoveDown);
        Assert.True(full.Rows[2].CanMoveUp);
        Assert.False(full.Rows[2].CanMoveDown);

        var filtered = BacklogLogic.ApplyQuery(entries, BacklogFilter.ForPlatform(Platform.Psn), BacklogSort.Priority);
        Assert.False(filtered.CanReorder);
        Assert.Equal([1, 3], filtered.Rows.Select(r => r.PriorityRank).ToArray());
        Assert.All(filtered.Rows, row =>
        {
            Assert.False(row.CanMoveUp);
            Assert.False(row.CanMoveDown);
        });

        var alpha = BacklogLogic.ApplyQuery(entries, BacklogFilter.AllFilter, BacklogSort.Alpha);
        Assert.False(alpha.CanReorder);
        Assert.Equal([20L, 30L, 10L], alpha.Rows.Select(r => r.Entry.Game.Id).ToArray());
        Assert.Equal([2, 3, 1], alpha.Rows.Select(r => r.PriorityRank).ToArray());

        var searched = BacklogLogic.ApplyQuery(entries, BacklogFilter.AllFilter, BacklogSort.Priority, search: "2024");
        Assert.False(searched.CanReorder);
        Assert.Single(searched.Rows);
        Assert.Equal(30L, searched.Rows[0].Entry.Game.Id);
    }

    [Fact]
    public void MoveHelpersReorderAndClampCorrectly()
    {
        long[] ids = [10, 20, 30];
        Assert.Equal([20L, 10L, 30L], BacklogLogic.MoveItem(ids, 20, -1));
        Assert.Equal([10L, 30L, 20L], BacklogLogic.MoveItem(ids, 20, +1));
        Assert.Equal([10L, 20L, 30L], BacklogLogic.MoveItem(ids, 10, -1));
        Assert.Equal([10L, 20L, 30L], BacklogLogic.MoveItem(ids, 30, +1));
        Assert.Equal([30L, 10L, 20L], BacklogLogic.MoveToTop(ids, 30));
        Assert.Equal([10L, 20L, 30L], BacklogLogic.MoveToTop(ids, 10));
    }

    [Fact]
    public void NormalizeTitleStripsTrademarksAccentsAndPunctuation()
    {
        Assert.Equal("pokemon escarlata", BacklogLogic.NormalizeTitle("Pokémon™: Escarlata®"));
        Assert.Equal("nier automata", BacklogLogic.NormalizeTitle("NieR:Automata©"));
    }

    [Fact]
    public async Task StoreRestoresRemovedEntryAtOriginalIndexAndFindsTrackedGames()
    {
        using var host = TestCores.OpenTemp();
        var store = new BacklogStore(host);

        var portal = Entry(25, "Portal 2", "Steam", "2011", steamAppId: 620);
        var sekiro = Entry(76882, "Sekiro: Shadows Die Twice", "Xbox", "2019");
        var hades = Entry(113112, "Hades", "PlayStation", "2020");

        await store.SaveAsync(portal);
        await store.SaveAsync(sekiro);
        await store.SaveAsync(hades);

        await store.RemoveAsync(sekiro.Game.Id);
        var afterRemove = await store.LoadAsync();
        Assert.Equal([25L, 113112L], afterRemove.Select(e => e.Game.Id).ToArray());

        await store.RestoreAsync(sekiro, 1);
        var afterRestore = await store.LoadAsync();
        Assert.Equal([25L, 76882L, 113112L], afterRestore.Select(e => e.Game.Id).ToArray());

        var steamGame = Juego(Platform.Steam, "620", "Portal 2");
        var xboxGame = Juego(Platform.Xbox, "xb-sekiro", "Sekiro™: Shadows Die Twice");
        await host.WriteAsync(core =>
        {
            core.SaveGameSummary(steamGame, null, null, new(12, 51));
            core.SaveGameSummary(xboxGame, null, null, new(34, 34));
        });

        var tracked = await store.FindTrackedGamesAsync(await store.LoadAsync());
        Assert.True(tracked.TryGetValue(portal.Game.Id, out var trackedPortal));
        Assert.Equal(steamGame.Key, trackedPortal!.Key);
        Assert.False(trackedPortal.IsCompleted);
        Assert.Equal("En tu biblioteca · 12/51 logros", trackedPortal.Caption);

        Assert.True(tracked.TryGetValue(sekiro.Game.Id, out var trackedSekiro));
        Assert.Equal(xboxGame.Key, trackedSekiro!.Key);
        Assert.True(trackedSekiro.IsCompleted);
        Assert.Equal("En tu biblioteca · Completado", trackedSekiro.Caption);

        Assert.False(tracked.ContainsKey(hades.Game.Id));
    }
}
