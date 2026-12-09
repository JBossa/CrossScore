using System.Net;
using System.Text;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Games;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Tests.Fakes;
using Xunit;
using static Logros.Presentation.Tests.Fakes.DatosDeContenido;

namespace Logros.Presentation.Tests;

public sealed class GameGuidesTests
{
    [Fact]
    public void TitleCleaningAndMatchingHandleEditionsTrademarksAndRejectFalsePositives()
    {
        Assert.Equal("Mafia: The Old Country", GameGuideRules.CleanTitleForSearch("Mafia: The Old Country™"));
        Assert.Equal("Persona 5 Royal", GameGuideRules.CleanTitleForSearch("Persona®5 Royal (PS5)"));
        Assert.Equal("ELDEN RING", GameGuideRules.CleanTitleForSearch("ELDEN RING PS4 & PS5"));
        Assert.Equal("Final Fantasy VII", GameGuideRules.CleanTitleForSearch("Final Fantasy VII [Subset - Bonus]"));

        Assert.True(GameGuideRules.IsNonCommercialRetroTitle(Platform.RetroAchievements, "~Hack~ Super Mario 64 Star Road"));
        Assert.False(GameGuideRules.IsNonCommercialRetroTitle(Platform.RetroAchievements, "Final Fantasy VII [Subset - Bonus]"));

        Assert.Equal(100, GameGuideRules.TitleMatchScore("Mafia: The Old Country", "Mafia: The Old Country"));
        Assert.Equal(100, GameGuideRules.TitleMatchScore("Elden Ring", "ELDEN RING PS4 & PS5"));
        Assert.Equal(100, GameGuideRules.TitleMatchScore("God of War 3", "God of War® III"));
        Assert.Equal(100, GameGuideRules.TitleMatchScore("God of War Ragnarök", "God of War Ragnarok"));
        Assert.Equal(90, GameGuideRules.TitleMatchScore("Sekiro: Shadows Die Twice", "Sekiro™: Shadows Die Twice - GOTY Edition"));
        Assert.Equal(90, GameGuideRules.TitleMatchScore("Hollow Knight", "Hollow Knight Voidheart Edition"));
        Assert.Equal(90, GameGuideRules.TitleMatchScore("Persona 5 Royal", "Persona®5 Royal Ultimate Edition"));
        Assert.Equal(90, GameGuideRules.TitleMatchScore("The Witcher 3: Wild Hunt", "The Witcher 3: Wild Hunt — Remastered"));
        Assert.Equal(85, GameGuideRules.TitleMatchScore("Sekiro™: Shadows Die Twice - Edición Juego del Año", "Sekiro: Shadows Die Twice"));

        Assert.Equal(0, GameGuideRules.TitleMatchScore("Hollow Knight", "Hollow Knight: Silksong"));
        Assert.Equal(0, GameGuideRules.TitleMatchScore("Metal Gear Solid 4", "METAL GEAR SOLID V: GROUND ZEROES"));
        Assert.Equal(0, GameGuideRules.TitleMatchScore("Mafia: The Old Country", "Mafia: The Old Country - Man of Honor"));
        Assert.Equal(0, GameGuideRules.TitleMatchScore("The Legend of Zelda: Ocarina of Time", "The Legend of Heroes: Trails of Cold Steel"));
        Assert.Equal(0, GameGuideRules.TitleMatchScore("Bloodborne", "Bloodborne Official Digital Guide"));
        Assert.Equal(0, GameGuideRules.TitleMatchScore("Bloodborne", "Bloodborne™ Original Soundtrack"));
    }

    [Fact]
    public void PsnProfilesUrlNormalizationValidatesHostSchemeAndPath()
    {
        Assert.Equal(
            "https://psnprofiles.com/guides/35693-mafia-the-old-country",
            GameGuideRules.TryNormalizePsnProfilesUrl("https://psnprofiles.com/guides/35693-mafia-the-old-country"));
        Assert.Equal(
            "https://psnprofiles.com/guide/7962-red-dead-redemption-2-trophy-guide",
            GameGuideRules.TryNormalizePsnProfilesUrl("  www.psnprofiles.com/guide/7962-red-dead-redemption-2-trophy-guide "));
        Assert.Equal(
            "https://psnprofiles.com/guides/35693-mafia-the-old-country",
            GameGuideRules.TryNormalizePsnProfilesUrl("psnprofiles.com/guides/35693-mafia-the-old-country"));

        Assert.Null(GameGuideRules.TryNormalizePsnProfilesUrl(""));
        Assert.Null(GameGuideRules.TryNormalizePsnProfilesUrl("https://psnprofiles.com/"));
        Assert.Null(GameGuideRules.TryNormalizePsnProfilesUrl("http://psnprofiles.com/guides/123-game"));
        Assert.Null(GameGuideRules.TryNormalizePsnProfilesUrl("https://evil.example/guides/123-game"));
        Assert.Null(GameGuideRules.TryNormalizePsnProfilesUrl("https://user:pass@psnprofiles.com/guides/123-game"));
        Assert.Null(GameGuideRules.TryNormalizePsnProfilesUrl("https://psnprofiles.com/guides/123 game"));
    }

    [Fact]
    public async Task ResolvesSteamAndPsnCrossPlatformWithoutFetchingSteamCommunityAndCachesTheLookup()
    {
        using var host = TestCores.OpenTemp();
        var token = TestContext.Current.CancellationToken;
        var requests = 0;
        var clock = new FakeTimeProvider();
        clock.Advance(TimeSpan.FromDays(365));
        using var http = new HttpClient(new StubHandler(request =>
        {
            Interlocked.Increment(ref requests);
            var uri = request.RequestUri!;
            if (uri.Host == "store.steampowered.com")
            {
                return Json("""{"total":2,"items":[{"type":"app","id":1941540,"name":"Mafia: The Old Country"},{"type":"app","id":4492700,"name":"Mafia: The Old Country - Man of Honor"}]}""");
            }
            if (uri.Host == "store.playstation.com")
            {
                return Json("""{"links":[{"name":"Mafia: The Old Country","game_contentType":"Full Game","playable_platform":["PS5"]}]}""");
            }
            throw new InvalidOperationException($"Unexpected URI: {uri}");
        }));

        using var catalog = new GameGuidesCatalog(host, http: http, time: clock);
        var key = new GameKey(Platform.Xbox, "mafia-xbox");
        var guides = await catalog.GetGuidesAsync(key, "Mafia: The Old Country", null, null, token);

        Assert.NotNull(guides.Steam);
        Assert.Equal(1941540u, guides.Steam.AppId);
        Assert.Equal(
            "https://steamcommunity.com/app/1941540/guides/?searchText=&browsefilter=toprated&browsesort=creationorder&requiredtags%5B%5D=-1",
            guides.Steam.Url);
        Assert.Equal("Guías de la comunidad", guides.Steam.Subtitle);

        Assert.NotNull(guides.PsnProfiles);
        Assert.False(guides.PsnProfiles.IsCustomDirectUrl);
        Assert.Equal("https://psnprofiles.com/search/guides?q=Mafia%3A%20The%20Old%20Country", guides.PsnProfiles.Url);
        Assert.Equal("Buscar guías por nombre", guides.PsnProfiles.Subtitle);
        Assert.Equal(2, Volatile.Read(ref requests));

        // Second lookup is served from SQLite cache without hitting the network.
        var cached = await catalog.GetGuidesAsync(key, "Mafia: The Old Country", null, null, token);
        Assert.Equal(guides, cached);
        Assert.Equal(2, Volatile.Read(ref requests));

        // Custom PSNProfiles URL overrides search immediately without re-querying stores.
        var direct = "https://psnprofiles.com/guides/35693-mafia-the-old-country";
        var withDirect = await catalog.GetGuidesAsync(key, "Mafia: The Old Country", null, direct, token);
        Assert.True(withDirect.PsnProfiles?.IsCustomDirectUrl);
        Assert.Equal(direct, withDirect.PsnProfiles?.Url);
        Assert.Equal(2, Volatile.Read(ref requests));

        // After TTL expiration, the cache refreshes cleanly.
        clock.Advance(TimeSpan.FromDays(8));
        await catalog.GetGuidesAsync(key, "Mafia: The Old Country", null, null, token);
        Assert.Equal(4, Volatile.Read(ref requests));
    }

    [Fact]
    public async Task NativeSteamAndPsnGamesSkipRedundantStoreAndCommunityRequests()
    {
        using var host = TestCores.OpenTemp();
        var token = TestContext.Current.CancellationToken;
        var requestedHosts = new List<string>();
        using var http = new HttpClient(new StubHandler(request =>
        {
            var hostName = request.RequestUri!.Host;
            requestedHosts.Add(hostName);
            return hostName switch
            {
                "store.steampowered.com" => Json("""{"total":1,"items":[{"type":"app","id":3144450,"name":"Laundry Simulator 2026"}]}"""),
                "store.playstation.com" => Json("""{"links":[]}"""),
                _ => throw new InvalidOperationException($"Unexpected URI: {request.RequestUri}"),
            };
        }));

        using var catalog = new GameGuidesCatalog(host, http: http);

        var psnGuides = await catalog.GetGuidesAsync(new GameKey(Platform.Psn, "NPWR50000_00"), "Laundry Simulator 2026", null, null, token);
        Assert.NotNull(psnGuides.PsnProfiles);
        Assert.Equal(3144450u, psnGuides.Steam?.AppId);
        Assert.Equal(["store.steampowered.com"], requestedHosts);

        requestedHosts.Clear();
        var steamGuides = await catalog.GetGuidesAsync(new GameKey(Platform.Steam, "620"), "Portal 2", null, null, token);
        Assert.Equal(620u, steamGuides.Steam?.AppId);
        Assert.Null(steamGuides.PsnProfiles);
        Assert.Equal(["store.playstation.com"], requestedHosts);
    }

    [Fact]
    public async Task ExclusiveOrHackGamesHideUnavailableWebsitesUnlessCustomUrlIsSaved()
    {
        using var host = TestCores.OpenTemp();
        var token = TestContext.Current.CancellationToken;
        var requests = 0;
        using var http = new HttpClient(new StubHandler(request =>
        {
            Interlocked.Increment(ref requests);
            if (request.RequestUri!.Host == "store.steampowered.com")
                return Json("""{"total":0,"items":[]}""");
            if (request.RequestUri.Host == "store.playstation.com")
                return Json("""{"links":[{"name":"The Legend of Heroes: Trails of Cold Steel","game_contentType":"Full Game","playable_platform":["PS4™"]}]}""");
            throw new InvalidOperationException($"Unexpected URI: {request.RequestUri}");
        }));

        using var catalog = new GameGuidesCatalog(host, http: http);
        var zelda = await catalog.GetGuidesAsync(new GameKey(Platform.RetroAchievements, "10001"),
            "The Legend of Zelda: Ocarina of Time", null, null, token);
        Assert.False(zelda.HasAny);
        Assert.Null(zelda.Steam);
        Assert.Null(zelda.PsnProfiles);

        var hackRequestsBefore = Volatile.Read(ref requests);
        var hack = await catalog.GetGuidesAsync(new GameKey(Platform.RetroAchievements, "10002"),
            "~Hack~ Super Mario 64 Star Road", null, null, token);
        Assert.False(hack.HasAny);
        Assert.Equal(hackRequestsBefore, Volatile.Read(ref requests));
    }

    [Fact]
    public async Task IgdbGuideHintsProvideSteamIdAndPlayStationPresenceWithZeroStoreCalls()
    {
        using var host = TestCores.OpenTemp();
        var token = TestContext.Current.CancellationToken;
        using var igdbHttp = new HttpClient(new StubHandler(request =>
        {
            if (request.RequestUri!.AbsolutePath == "/oauth2/token")
                return Json("""{"access_token":"tok","expires_in":3600}""");
            return Json("""[{"id":777,"platforms":[{"name":"PlayStation 3","abbreviation":"PS3"}],"external_games":[{"external_game_source":1,"uid":"211420"}]}]""");
        }));
        var igdb = new IgdbCatalog(new MemorySecretStore(), igdbHttp);
        await igdb.ConnectAsync("client", "secret", token);

        using var guidesHttp = new HttpClient(new StubHandler(request =>
            throw new InvalidOperationException($"No store/community request expected, got: {request.RequestUri}")));

        using var catalog = new GameGuidesCatalog(host, igdb, guidesHttp);
        var guides = await catalog.GetGuidesAsync(new GameKey(Platform.Xbox, "ds-360"), "Dark Souls (Localized)", 777, null, token);

        Assert.NotNull(guides.PsnProfiles);
        Assert.NotNull(guides.Steam);
        Assert.Equal(211420u, guides.Steam.AppId);
        Assert.Equal("Guías de la comunidad", guides.Steam.Subtitle);
    }

    [Fact]
    public async Task TransientStoreFailureDoesNotPoisonCache()
    {
        using var host = TestCores.OpenTemp();
        var token = TestContext.Current.CancellationToken;
        var psStoreCalls = 0;
        using var http = new HttpClient(new StubHandler(request =>
        {
            var uri = request.RequestUri!;
            if (uri.Host == "store.playstation.com")
            {
                var attempt = Interlocked.Increment(ref psStoreCalls);
                if (attempt == 1)
                    return new HttpResponseMessage(HttpStatusCode.ServiceUnavailable);
                return Json("""{"links":[{"name":"Portal 2","game_contentType":"Full Game","playable_platform":["PS3™"]}]}""");
            }
            throw new InvalidOperationException($"Unexpected URI: {uri}");
        }));

        using var catalog = new GameGuidesCatalog(host, http: http);
        var key = new GameKey(Platform.Steam, "620");

        var first = await catalog.GetGuidesAsync(key, "Portal 2", null, null, token);
        Assert.Equal(620u, first.Steam?.AppId);
        Assert.Null(first.PsnProfiles);

        // Because PlayStation Store had a transient error, the second call retries and picks up PSNProfiles cleanly.
        var second = await catalog.GetGuidesAsync(key, "Portal 2", null, null, token);
        Assert.Equal(620u, second.Steam?.AppId);
        Assert.NotNull(second.PsnProfiles);
        Assert.Equal(2, Volatile.Read(ref psStoreCalls));
    }

    [Fact]
    public async Task SavingCustomPsnProfilesUrlPersistsAndNotifiesGameDetailViewModel()
    {
        using var host = TestCores.OpenTemp();
        var token = TestContext.Current.CancellationToken;
        var game = Juego(Platform.Xbox, "mafia-1", "Mafia: The Old Country");
        await host.WriteAsync(core => core.SaveGameSummary(game, null, 1_000_000, new(1, 10)));

        using var vm = new GameDetailViewModel(host, new ImmediateDispatcher(), TimeProvider.System, game.Key);
        await Esperas.Hasta(() => !vm.IsLoading);
        Assert.Null(vm.CustomPsnProfilesGuideUrl);

        using var catalog = new GameGuidesCatalog(host);
        await catalog.SaveCustomPsnProfilesUrlAsync(game.Key, "https://www.psnprofiles.com/guides/35693-mafia-the-old-country", token);
        await Esperas.Hasta(() => vm.CustomPsnProfilesGuideUrl == "https://psnprofiles.com/guides/35693-mafia-the-old-country");

        await catalog.SaveCustomPsnProfilesUrlAsync(game.Key, null, token);
        await Esperas.Hasta(() => vm.CustomPsnProfilesGuideUrl is null);
    }

    private static HttpResponseMessage Json(string body) =>
        new(HttpStatusCode.OK) { Content = new StringContent(body, Encoding.UTF8, "application/json") };

    private sealed class StubHandler(Func<HttpRequestMessage, HttpResponseMessage> respond) : HttpMessageHandler
    {
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken) =>
            Task.FromResult(respond(request));
    }
}
