using System.Net;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Games;
using Xunit;
using static Logros.Presentation.Tests.Fakes.DatosDeContenido;

namespace Logros.Presentation.Tests;

public sealed class BacklogTests
{
    [Fact]
    public async Task SavesUpdatesAndRemovesGamesOutsideTheLibrary()
    {
        using var host = TestCores.OpenTemp();
        var store = new BacklogStore(host);
        var portal = new BacklogTitle(25, "Portal 2", null, "2011", ["Steam", "PlayStation 3"], 620, "portal-2");
        var sekiro = new BacklogTitle(76882, "Sekiro", null, "2019", ["Xbox One"], null, null);

        await store.SaveAsync(new(portal, "Steam"));
        await store.SaveAsync(new(sekiro, "Xbox"));
        await store.SaveAsync(new(portal, "PlayStation"));

        var reopened = new BacklogStore(host);
        var entries = await reopened.LoadAsync();
        Assert.Collection(entries,
            entry =>
            {
                Assert.Equal(portal.Id, entry.Game.Id);
                Assert.Equal("PlayStation", entry.PlannedPlatform);
                Assert.Equal("PlayStation", entry.PlanText);
            },
            entry =>
            {
                Assert.Equal(sekiro.Id, entry.Game.Id);
                Assert.Equal("Xbox", entry.PlannedPlatform);
            });
        await reopened.RemoveAsync(portal.Id);
        Assert.Equal(sekiro.Id, Assert.Single(await store.LoadAsync()).Game.Id);
    }

    [Fact]
    public async Task ReorderPersistsCustomPriorityAndPreservesPositionOnEdit()
    {
        using var host = TestCores.OpenTemp();
        var store = new BacklogStore(host);
        var a = new BacklogTitle(1, "Juego A", null, "2024", ["PlayStation 5"], null, null);
        var b = new BacklogTitle(2, "Juego B", null, "2023", ["PC"], 100, null);
        var c = new BacklogTitle(3, "Juego C", null, "2022", ["Xbox One"], null, null);

        await store.SaveAsync(new(a, "PlayStation"));
        await store.SaveAsync(new(b, "Steam"));
        await store.SaveAsync(new(c, "Xbox"));

        await store.ReorderAsync([c.Id, a.Id, b.Id]);

        var reopened = new BacklogStore(host);
        Assert.Equal([c.Id, a.Id, b.Id], (await reopened.LoadAsync()).Select(entry => entry.Game.Id).ToArray());

        await reopened.SaveAsync(new(a, "RetroAchievements"));
        var afterEdit = await reopened.LoadAsync();
        Assert.Equal([c.Id, a.Id, b.Id], afterEdit.Select(entry => entry.Game.Id).ToArray());
        Assert.Equal("RetroAchievements", afterEdit[1].PlannedPlatform);
    }

    [Fact]
    public async Task LegacyEntriesWithPlayNextStillDeserializeCleanly()
    {
        using var host = TestCores.OpenTemp();
        await host.WriteAsync(core => core.PutSetting("windows.backlog.v1",
            """[{"Game":{"Id":10,"Name":"Hell Is Us","CoverUrl":null,"Year":"2025","Platforms":["PlayStation 5"],"SteamAppId":null,"IgdbSlug":null},"PlannedPlatform":"PlayStation 5","PlayNext":true}]"""));

        var entry = Assert.Single(await new BacklogStore(host).LoadAsync());
        Assert.Equal(10, entry.Game.Id);
        Assert.Equal(Platform.Psn, entry.AppPlatform);
        Assert.Equal("PlayStation", entry.PlanText);
    }

    [Theory]
    [InlineData("PlayStation", Platform.Psn)]
    [InlineData("PlayStation 5", Platform.Psn)]
    [InlineData("PS5", Platform.Psn)]
    [InlineData("PS Vita", Platform.Psn)]
    [InlineData("PSN", Platform.Psn)]
    [InlineData("Steam", Platform.Steam)]
    [InlineData("RetroAchievements", Platform.RetroAchievements)]
    [InlineData("RA", Platform.RetroAchievements)]
    [InlineData("Xbox", Platform.Xbox)]
    [InlineData("Xbox Series X|S", Platform.Xbox)]
    [InlineData("Nintendo Switch", null)]
    [InlineData(null, null)]
    public void BacklogPlatformsResolvesOnlySupportedAppPlatforms(string? saved, Platform? expected)
    {
        Assert.Equal(expected, BacklogPlatforms.Resolve(saved));
        Assert.Equal([Platform.Psn, Platform.Steam, Platform.RetroAchievements, Platform.Xbox], BacklogPlatforms.All);
    }

    [Fact]
    public async Task SearchDebouncerCancelsPreviousPendingWaitWhenTypingContinues()
    {
        using var debouncer = new SearchDebouncer(TimeSpan.FromMilliseconds(40));
        var token = TestContext.Current.CancellationToken;

        var first = debouncer.WaitAsync(token);
        var second = debouncer.WaitAsync(token);

        Assert.False(await first);
        Assert.True(await second);
    }

    [Fact]
    public async Task SearchDebouncerCancelAbortsPendingWait()
    {
        using var debouncer = new SearchDebouncer(TimeSpan.FromSeconds(5));
        var token = TestContext.Current.CancellationToken;

        var pending = debouncer.WaitAsync(token);
        debouncer.Cancel();

        Assert.False(await pending);
    }

    [Fact]
    public async Task LibraryConfirmationRequiresTheSteamIdOrTheSavedIgdbMatch()
    {
        using var host = TestCores.OpenTemp();
        var sameName = Juego(Platform.Psn, "other", "Portal 2");
        var steamGame = Juego(Platform.Steam, "620", "Portal 2");
        var xboxGame = Juego(Platform.Xbox, "title", "Portal 2", consola: "Xbox 360");
        await host.WriteAsync(core =>
        {
            core.SaveGameSummary(sameName, null, null, new(0, 10));
            core.SaveGameSummary(steamGame, null, null, new(0, 51));
            core.SaveGameSummary(xboxGame, null, null, new(0, 50));
            core.SaveIgdbMetadata(xboxGame.Key, new(25, null, null, [], [], [], [], null, null));
        });
        var title = new BacklogTitle(25, "Portal 2", null, null, ["Steam", "Xbox 360"], 620, null);

        var evidence = await new BacklogStore(host).FindLibraryAchievementsAsync(title);
        Assert.Equal(["Steam · 51 logros en tu biblioteca", "Xbox 360 · 50 logros en tu biblioteca"], evidence.Order());
    }

    [Theory]
    [InlineData("""{"620":{"success":true,"data":{"achievements":{"total":51}}}}""", true, 51)]
    [InlineData("""{"620":{"success":true,"data":{"categories":[{"id":22}]}}}""", true, null)]
    [InlineData("""{"620":{"success":true,"data":{"categories":[{"id":29}]}}}""", false, null)]
    [InlineData("""{"620":{"success":false}}""", false, null)]
    public async Task SteamOnlyConfirmsExplicitAchievementEvidence(string body, bool confirmed, int? total)
    {
        using var http = new HttpClient(new SteamReply(body));
        var evidence = await new SteamAchievementCatalog(http).FindAsync(620, TestContext.Current.CancellationToken);
        Assert.Equal(confirmed, evidence is not null);
        Assert.Equal(total, evidence?.Total);
    }

    private sealed class SteamReply(string body) : HttpMessageHandler
    {
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            Assert.Equal(HttpMethod.Get, request.Method);
            Assert.Equal("store.steampowered.com", request.RequestUri!.Host);
            Assert.Contains("appids=620", request.RequestUri.Query);
            return Task.FromResult(new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent(body) });
        }
    }
}
