using System.Net;
using System.Text;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Games;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class IgdbCatalogTests
{
    [Fact]
    public async Task SteamUsesTheExternalIdAndReturnsTheMatchedGamesMetadata()
    {
        using var http = new HttpClient(new Reply((request, body) =>
        {
            switch (request.RequestUri!.AbsolutePath)
            {
                case "/oauth2/token":
                    Assert.Contains("grant_type=client_credentials", body);
                    return """{"access_token":"test-access","expires_in":3600}""";
                case "/v4/external_games":
                    Assert.Contains("external_game_source = 1 & uid = \"620\"", body);
                    Assert.Equal("test-access", request.Headers.Authorization?.Parameter);
                    return """[{"game":25}]""";
                default:
                    Assert.Equal("/v4/games", request.RequestUri.AbsolutePath);
                    Assert.Contains("where id = 25", body);
                    return """
                        [{"id":25,"name":"Portal 2","summary":"Puzzles cooperativos","first_release_date":1303171200,
                        "platforms":[{"name":"PC"}],"genres":[{"name":"Puzzle"}],"cover":{"image_id":"co123"},
                        "screenshots":[{"image_id":"sc123"}],
                        "involved_companies":[{"company":{"name":"Valve"},"developer":true,"publisher":true}]}]
                        """;
            }
        }));
        var secrets = new MemorySecretStore();
        var igdb = new IgdbCatalog(secrets, http);
        await igdb.ConnectAsync("test-client", "test-secret", CancellationToken.None);
        Assert.True(new IgdbCatalog(secrets, http).IsConfigured);

        var result = await igdb.FindSteamAsync(new(Platform.Steam, "620"), CancellationToken.None);
        var metadata = Assert.IsType<IgdbGame>(result).Metadata;
        Assert.Equal(25, metadata.IgdbId);
        Assert.Equal("2011-04-19", metadata.ReleaseDate);
        Assert.Equal("Puzzles cooperativos", metadata.Summary);
        Assert.Equal(["Valve"], metadata.Developers);
        Assert.Equal(["Valve"], metadata.Publishers);
        Assert.Equal(["Puzzle"], metadata.Genres);
        Assert.Equal(["https://images.igdb.com/igdb/image/upload/t_screenshot_big/sc123.jpg"], metadata.Screenshots);
        Assert.Null(await igdb.FindSteamAsync(new(Platform.Psn, "NPWR123"), CancellationToken.None));
        await igdb.DisconnectAsync(CancellationToken.None);
        Assert.False(new IgdbCatalog(secrets, http).IsConfigured);
    }

    [Fact]
    public async Task PlayStationPrefersTheMatchingConsoleAndAnAlternativeTitle()
    {
        using var http = new HttpClient(new Reply((request, body) =>
        {
            if (request.RequestUri!.AbsolutePath == "/oauth2/token")
                return """{"access_token":"test-access","expires_in":3600}""";

            Assert.Equal("/v4/games", request.RequestUri.AbsolutePath);
            Assert.Contains("search \"Asphált Legends Unite\"", body);
            return """
                [{"id":1,"name":"Asphalt Legends Unite","platforms":[{"name":"PlayStation 4"}]},
                 {"id":2,"name":"Asphalt 9: Legends","alternative_names":[{"name":"Asphalt Legends Unite"}],
                  "platforms":[{"name":"PlayStation 5","abbreviation":"PS5"}]},
                 {"id":3,"name":"Car Racing Collection","platforms":[{"name":"PlayStation 5"}]}]
                """;
        }));
        var igdb = new IgdbCatalog(new MemorySecretStore(), http);
        await igdb.ConnectAsync("test-client", "test-secret", CancellationToken.None);

        var juego = await igdb.FindBestMatchAsync(new(Platform.Psn, "NPWR123"), "Asphált Legends Unite™", "PS5", CancellationToken.None);
        Assert.Equal(2, juego?.Id);
    }

    private sealed class Reply(Func<HttpRequestMessage, string, string> respond) : HttpMessageHandler
    {
        protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            var body = await request.Content!.ReadAsStringAsync(cancellationToken);
            return new HttpResponseMessage(HttpStatusCode.OK)
            {
                Content = new StringContent(respond(request, body), Encoding.UTF8, "application/json"),
            };
        }
    }
}
