using Logros.Core.Ffi;
using Logros.Presentation.Games;
using Logros.Presentation.Widgets;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class ShowcaseWidgetTests
{
    [Fact]
    public void MatchesTheShowcaseIncludingDlcAndRetroAchievementsDetail()
    {
        GameListEntry[] games =
        [
            GameEntry("Completo", Platform.Steam),
            GameEntry("Falta DLC", Platform.Psn) with { Dlc = new(1, 2), PlatinumAtMs = 123 },
            GameEntry("Con DLC", Platform.Psn) with { Dlc = new(2, 2) },
            GameEntry("Sin detalle", Platform.RetroAchievements) with { HasDetail = false },
            GameEntry("Sin logros", Platform.Steam) with { Base = new(0, 0) },
        ];
        var widget = Build([Linked(Platform.Steam), Linked(Platform.Psn), Linked(Platform.RetroAchievements)], games);

        Assert.Equal(GameListLogic.Podio(games, new Dictionary<GameKey, GameGroupProgress[]>()).Juegos, widget.Total);
        Assert.Equal(2, widget.Total);
        Assert.Equal([1, 1, 0], widget.Accounts.Select(account => account.Completed));
        Assert.Equal(widget.Total, widget.Accounts.Sum(account => account.Completed));
        Assert.Equal(100, widget.Accounts[0].Percent);
    }

    [Fact]
    public void UsesTheMeanOfStartedGamesGloballyAndPerAccount()
    {
        var widget = Build([Linked(Platform.Steam), Linked(Platform.Psn), Linked(Platform.Xbox)],
        [
            GameEntry("Completo", Platform.Psn),
            GameEntry("En curso", Platform.Psn) with { Base = new(3, 10) },
            GameEntry("A medias", Platform.Steam) with { Base = new(5, 10) },
            GameEntry("Pendiente", Platform.Steam) with { Base = new(0, 10) },
        ]);

        Assert.Equal(1, widget.Total);
        Assert.Equal(60d, widget.MeanCompletion);
        Assert.Equal([65d, 50d, 0d], widget.Accounts.Select(account => account.Percent));
        Assert.Equal(["65 %", "50 %", "0 %"], widget.Accounts.Select(account => account.PercentText));
        Assert.Equal(18, widget.TotalUnlocks);
    }

    [Fact]
    public void KeepsLinkedPlatformsWhenNothingIsCompleted()
    {
        var widget = Build([Linked(Platform.Psn)], []);
        Assert.Equal(0, widget.Total);
        Assert.Null(widget.MeanCompletion);
        Assert.Empty(widget.Recent);
        var account = Assert.Single(widget.Accounts);
        Assert.Equal(0, account.Completed);
        Assert.Equal("0", account.CompletedText);
        Assert.Equal(0, account.Percent);
        Assert.Empty(Build([], []).Accounts);
    }

    [Fact]
    public void PicksUpToThreeMostRecentCompletedGamesWithPortraitArtFallback()
    {
        var first = GameEntry("Until Dawn", Platform.Psn);
        var second = GameEntry("Mafia", Platform.Psn) with { Dlc = new(2, 2) };
        var incomplete = GameEntry("Pendiente", Platform.Psn) with { Dlc = new(1, 2) };
        var third = GameEntry("Metro", Platform.Steam);
        var fourth = GameEntry("Jet Set Radio", Platform.Steam);
        var art = new Dictionary<GameKey, GameArt>
        {
            [first.Game.Key] = new(1, "hero-first", null, "portrait-full", "portrait-thumb"),
            [second.Game.Key] = new(2, null, null, "portrait-only", null),
        };
        var groups = new Dictionary<GameKey, GameGroupProgress[]>
        {
            [second.Game.Key] = [new(second.Game.Key, "dlc-1", "DLC 1", false, new(2, 2), null)],
        };

        var widget = ShowcaseWidget.BuildShowcase([Linked(Platform.Psn), Linked(Platform.Steam)],
            [first, incomplete, second, third, fourth], art, groups);

        Assert.Equal(4, widget.Total);
        Assert.Equal(1, widget.Subsets);
        Assert.Equal("1 subset", widget.SubsetsText);
        Assert.Equal(["Until Dawn", "Mafia", "Metro"], widget.Recent.Select(game => game.Title));
        Assert.Equal(["portrait-thumb", "portrait-only", null], widget.Recent.Select(game => game.PortraitUrl));
        Assert.Equal("hero-first", widget.Recent[0].BackdropUrl);
        Assert.Equal("portrait-only", widget.Recent[1].BackdropUrl);
        Assert.Equal("cover", widget.Recent[2].BackdropUrl);
        Assert.Equal(["cover", "cover", "cover"], widget.Recent.Select(game => game.CoverUrl));
        Assert.Equal(["2", "2"], widget.Accounts.Select(account => account.CompletedText));
        Assert.Contains("Until Dawn", widget.Recent[0].Description);
    }

    private static ShowcaseWidget Build(Account[] accounts, GameListEntry[] games) =>
        ShowcaseWidget.Build(accounts, games, [], 1_750_000_000_000, "UTC");
    private static Account Linked(Platform platform) => new(platform, "id", "user", null, []);
    private static GameListEntry GameEntry(string title, Platform platform) =>
        new(new Game(new GameKey(platform, title), title, "cover", null, null, null, null),
            true, new(10, 10), new(0, 0), 0, [], null, null, null, null, null, null, [], null, 0, null);
}
