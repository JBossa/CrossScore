using System.Net;
using System.Text;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Games;
using Xunit;
using static Logros.Presentation.Tests.Fakes.DatosDeContenido;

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

    [Fact]
    public async Task LocalizedGameOfTheYearEditionFallsBackToTheExactBaseTitle()
    {
        var token = TestContext.Current.CancellationToken;
        using var http = new HttpClient(new Reply((request, body) =>
        {
            if (request.RequestUri!.AbsolutePath == "/oauth2/token")
                return """{"access_token":"test-access","expires_in":3600}""";

            if (body.Contains("search \"Sekiro: Shadows Die Twice - Edición Juego del Año\"", StringComparison.Ordinal))
                return "[]";

            Assert.Contains("search \"Sekiro: Shadows Die Twice\"", body);
            return """
                [{"id":1,"name":"Sekiro: Shadows Die Twice - Game of the Year Edition Update","platforms":[{"name":"Xbox One"}]},
                 {"id":2,"name":"Sekiro: Shadows Die Twice","platforms":[{"name":"PlayStation 4"}]},
                 {"id":76882,"name":"Sekiro: Shadows Die Twice","summary":"Una aventura de acción.","platforms":[{"name":"Xbox One"}]}]
                """;
        }));
        var igdb = new IgdbCatalog(new MemorySecretStore(), http);
        await igdb.ConnectAsync("test-client", "test-secret", token);

        var game = await igdb.FindBestMatchAsync(new(Platform.Xbox, "123"),
            "Sekiro™: Shadows Die Twice - Edición Juego del Año", "Xbox One, Xbox Series X|S", token);
        Assert.Equal(76882, game?.Id);
        Assert.Equal("Una aventura de acción.", game?.Metadata.Summary);
    }

    [Fact]
    public async Task BacklogSearchReturnsCatalogPlatformsAndAnExactSteamLinkWithoutALinkedProfile()
    {
        using var http = new HttpClient(new Reply((request, body) =>
        {
            if (request.RequestUri!.AbsolutePath == "/oauth2/token")
                return """{"access_token":"test-access","expires_in":3600}""";

            Assert.Equal("/v4/games", request.RequestUri.AbsolutePath);
            Assert.Contains("external_games.external_game_source,external_games.uid", body);
            if (body.Contains("where name ~", StringComparison.Ordinal))
            {
                Assert.Contains("where name ~ *\"Portal\"* & name ~ *\"2\"*;", body);
                return "[]";
            }
            Assert.Contains("search \"Portal 2\"", body);
            return """
                [{"id":25,"name":"Portal 2","slug":"portal-2","first_release_date":1303171200,
                "platforms":[{"name":"PC (Microsoft Windows)"},{"name":"PlayStation 3"}],
                "external_games":[{"external_game_source":1,"uid":"620"},{"external_game_source":31,"uid":"5"}]}]
                """;
        }));
        var igdb = new IgdbCatalog(new MemorySecretStore(), http);
        var token = TestContext.Current.CancellationToken;
        await igdb.ConnectAsync("test-client", "test-secret", token);

        var game = Assert.Single(await igdb.SearchBacklogAsync("Portal 2", token));
        Assert.Equal(["PC (Microsoft Windows)", "PlayStation 3", "Steam"], game.Platforms);
        Assert.Equal("2011", game.Year);
        Assert.Equal("https://store.steampowered.com/app/620/", game.SteamPage?.AbsoluteUri);
        Assert.Equal("https://www.igdb.com/games/portal-2", game.IgdbPage?.AbsoluteUri);
    }

    [Theory]
    [InlineData("ratche", """where name ~ *"ratche"*;""")]
    [InlineData("atchet", """where name ~ *"atchet"*;""")]
    [InlineData("RaTcHeT  cla", """where name ~ *"RaTcHeT"* & name ~ *"cla"*;""")]
    public async Task ElBacklogEncuentraFragmentosEnCualquierOrden(string consulta, string filtro)
    {
        using var http = new HttpClient(new Reply((request, body) =>
        {
            if (request.RequestUri!.AbsolutePath == "/oauth2/token")
                return """{"access_token":"test-access","expires_in":3600}""";

            Assert.Equal("/v4/games", request.RequestUri.AbsolutePath);
            if (body.StartsWith("search ", StringComparison.Ordinal))
            {
                Assert.DoesNotContain("sort ", body);
                return "[]";
            }
            Assert.Contains(filtro, body);
            return """[{"id":1,"name":"Ratchet & Clank"},{"id":2,"name":"Clank & Ratchet"}]""";
        }));
        var igdb = new IgdbCatalog(new MemorySecretStore(), http);
        var token = TestContext.Current.CancellationToken;
        await igdb.ConnectAsync("test-client", "test-secret", token);

        var juegos = await igdb.SearchBacklogAsync(consulta, token);

        Assert.Equal([1L, 2L], juegos.Select(juego => juego.Id).OrderBy(id => id));
    }

    [Fact]
    public async Task ElBacklogCombinaResultadosYOrdenaPorPrefijoYVotos()
    {
        using var http = new HttpClient(new Reply((request, body) =>
        {
            if (request.RequestUri!.AbsolutePath == "/oauth2/token")
                return """{"access_token":"test-access","expires_in":3600}""";

            Assert.Contains("total_rating_count", body);
            if (body.StartsWith("search ", StringComparison.Ordinal))
                return """[{"id":6,"name":"Nombre localizado"},{"id":4,"name":"Super Ratchet","total_rating_count":90}]""";

            Assert.Contains("""where name ~ *"ratche"*;""", body);
            return """
                [{"id":5,"name":"Xratchet","total_rating_count":200},
                 {"id":4,"name":"Super Ratchet","total_rating_count":90},
                 {"id":3,"name":"Bonus: Ratchet","total_rating_count":100},
                 {"id":2,"name":"Ratchet sin votos"},
                 {"id":1,"name":"Ratchet & Clank","total_rating_count":10}]
                """;
        }));
        var igdb = new IgdbCatalog(new MemorySecretStore(), http);
        var token = TestContext.Current.CancellationToken;
        await igdb.ConnectAsync("test-client", "test-secret", token);

        var juegos = await igdb.SearchBacklogAsync("ratche", token);

        Assert.Equal([1L, 2L, 3L, 4L, 5L, 6L], juegos.Select(juego => juego.Id));
    }

    [Fact]
    public async Task ElBacklogEscapaTextoYConservaLaBusquedaDeSimbolos()
    {
        var consultas = new List<string>();
        using var http = new HttpClient(new Reply((request, body) =>
        {
            if (request.RequestUri!.AbsolutePath == "/oauth2/token")
                return """{"access_token":"test-access","expires_in":3600}""";

            consultas.Add(body);
            return "[]";
        }));
        var igdb = new IgdbCatalog(new MemorySecretStore(), http);
        var token = TestContext.Current.CancellationToken;
        await igdb.ConnectAsync("test-client", "test-secret", token);

        Assert.Empty(await igdb.SearchBacklogAsync(" \t ", token));
        Assert.Empty(consultas);
        Assert.Empty(await igdb.SearchBacklogAsync("*%_!", token));
        Assert.Contains("""search "*%_!";""", Assert.Single(consultas));
        consultas.Clear();

        Assert.Empty(await igdb.SearchBacklogAsync("""A\"*%_;""", token));

        Assert.Equal(2, consultas.Count);
        Assert.Contains(consultas, cuerpo => cuerpo.Contains("""search "A\\\"*%_;";""", StringComparison.Ordinal));
        Assert.Contains(consultas, cuerpo => cuerpo.Contains("""where name ~ *"A\\\\\"\\*\\%\\_;"*;""", StringComparison.Ordinal));
    }

    [Fact]
    public async Task ElBacklogPropagaElErrorDeLaConsultaParcial()
    {
        using var http = new HttpClient(new Reply((request, body) =>
        {
            if (request.RequestUri!.AbsolutePath == "/oauth2/token")
                return """{"access_token":"test-access","expires_in":3600}""";

            if (body.Contains("where name ~", StringComparison.Ordinal))
                throw new HttpRequestException("Error de IGDB");
            return "[]";
        }));
        var igdb = new IgdbCatalog(new MemorySecretStore(), http);
        var token = TestContext.Current.CancellationToken;
        await igdb.ConnectAsync("test-client", "test-secret", token);

        await Assert.ThrowsAsync<HttpRequestException>(() => igdb.SearchBacklogAsync("ratche", token));
    }

    [Fact]
    public async Task BacklogDetailsReturnsConsolesDescriptionImagesAndCachesById()
    {
        var queries = 0;
        using var http = new HttpClient(new Reply((request, body) =>
        {
            if (request.RequestUri!.AbsolutePath == "/oauth2/token")
                return """{"access_token":"test-access","expires_in":3600}""";

            Interlocked.Increment(ref queries);
            Assert.Equal("/v4/games", request.RequestUri.AbsolutePath);
            Assert.Contains("where id = 25", body);
            return """
                [{"id":25,"name":"Portal 2","slug":"portal-2","first_release_date":1303171200,
                "summary":"Co-op puzzle adventure.",
                "platforms":[{"name":"PC (Microsoft Windows)"},{"name":"PlayStation 3"},{"name":"Xbox 360"}],
                "genres":[{"name":"Puzzle"}],
                "involved_companies":[{"company":{"name":"Valve"},"developer":true,"publisher":true}],
                "cover":{"image_id":"co123"},
                "screenshots":[{"image_id":"sc123"}],
                "artworks":[{"image_id":"ar456"}],
                "external_games":[{"external_game_source":1,"uid":"620"}]}]
                """;
        }));
        var igdb = new IgdbCatalog(new MemorySecretStore(), http);
        var token = TestContext.Current.CancellationToken;
        await igdb.ConnectAsync("test-client", "test-secret", token);

        var details = await igdb.GetBacklogDetailsAsync(25, token);
        Assert.NotNull(details);
        Assert.Equal("Co-op puzzle adventure.", details.Summary);
        Assert.Equal(["PC (Microsoft Windows)", "PlayStation 3", "Xbox 360", "Steam"], details.Platforms);
        Assert.Equal(["Puzzle"], details.Genres);
        Assert.Equal(["Valve"], details.Developers);
        Assert.Equal(["Valve"], details.Publishers);
        Assert.Equal(
            [
                "https://images.igdb.com/igdb/image/upload/t_screenshot_big/sc123.jpg",
                "https://images.igdb.com/igdb/image/upload/t_screenshot_big/ar456.jpg",
            ],
            details.Images);

        // Second lookup is served from cache.
        var cached = await igdb.GetBacklogDetailsAsync(25, token);
        Assert.Equal(details, cached);
        Assert.Equal(1, Volatile.Read(ref queries));
    }

    [Fact]
    public async Task NewLibraryGamesArePrefetchedAndPersistedBeforeOpeningTheirDetail()
    {
        using var host = TestCores.OpenTemp();
        var game = Juego(Platform.Xbox, "123", "Portal 2");
        var queries = 0;
        using var http = new HttpClient(new Reply((request, _) =>
        {
            if (request.RequestUri!.AbsolutePath == "/oauth2/token")
                return """{"access_token":"test-access","expires_in":3600}""";

            Interlocked.Increment(ref queries);
            return """[{"id":25,"name":"Portal 2","screenshots":[{"image_id":"sc123"}]}]""";
        }));
        var igdb = new IgdbCatalog(new MemorySecretStore(), http);
        await igdb.ConnectAsync("test-client", "test-secret", TestContext.Current.CancellationToken);
        var warmed = new TaskCompletionSource<string[]>(TaskCreationOptions.RunContinuationsAsynchronously);
        using var loader = new GameCatalogLoader(host, igdb, (urls, _) =>
        {
            warmed.TrySetResult(urls.ToArray());
            return Task.CompletedTask;
        });
        await host.WriteAsync(core =>
        {
            // Un fallo anterior de búsqueda no debe impedir recuperar la ficha con el nuevo algoritmo.
            core.PutSetting("windows.igdb-retry.Xbox:123", "9999999999");
            core.SaveGameSummary(game, null, 1_000_000, new(1, 5));
        });

        var screenshots = await warmed.Task.WaitAsync(TimeSpan.FromSeconds(5), TestContext.Current.CancellationToken);
        var saved = await host.ReadAsync(core => core.GameCatalogMetadata(game.Key, true));
        Assert.Equal(25, saved?.IgdbId);
        Assert.Equal(["https://images.igdb.com/igdb/image/upload/t_screenshot_big/sc123.jpg"], screenshots);
        Assert.Equal(25, (await loader.GetMetadataAsync(game.Key, game.Title, game.SubPlatform,
            TestContext.Current.CancellationToken))?.IgdbId);
        Assert.Equal(1, Volatile.Read(ref queries));
    }

    [Fact]
    public async Task ManualMatchWinsEvenWhenThePrefetchAndDetailShareAnActiveLookup()
    {
        using var host = TestCores.OpenTemp();
        var token = TestContext.Current.CancellationToken;
        var game = Juego(Platform.Xbox, "123", "Portal 2");
        await host.WriteAsync(core => core.SaveGameSummary(game, null, 1_000_000, new(1, 5)));
        var started = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var release = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var queries = 0;
        using var http = new HttpClient(new Reply(async (request, _, cancellationToken) =>
        {
            if (request.RequestUri!.AbsolutePath == "/oauth2/token")
                return """{"access_token":"test-access","expires_in":3600}""";

            Interlocked.Increment(ref queries);
            started.TrySetResult();
            await release.Task.WaitAsync(cancellationToken);
            return """[{"id":25,"name":"Portal 2"}]""";
        }));
        var igdb = new IgdbCatalog(new MemorySecretStore(), http);
        await igdb.ConnectAsync("test-client", "test-secret", token);
        using var loader = new GameCatalogLoader(host, igdb, (_, _) => Task.CompletedTask);
        await started.Task.WaitAsync(TimeSpan.FromSeconds(5), token);
        var detail = loader.GetMetadataAsync(game.Key, game.Title, game.SubPlatform, token);

        await loader.SaveManualMatchAsync(game.Key, new GameMetadata(42, null, null, [], [], [], [], null, null), token);
        release.TrySetResult();

        Assert.Equal(42, (await detail.WaitAsync(TimeSpan.FromSeconds(5), token))?.IgdbId);
        Assert.Equal("manual", await host.ReadAsync(core => core.Setting(GameDetailViewModel.IgdbPreferenceSetting(game.Key))));
        Assert.Equal(1, Volatile.Read(ref queries));
    }

    [Fact]
    public async Task ManualMatchRefreshesArtWithTheIgdbName()
    {
        using var host = TestCores.OpenTemp();
        var token = TestContext.Current.CancellationToken;
        var game = Juego(Platform.Psn, "NPWR123", "La ascensión del Ronin");
        var art = new GameArt(1, "old-hero", null, "old-cover", null);
        await host.WriteAsync(core =>
        {
            core.SaveGameSummary(game, null, 1_000_000, new(1, 5));
            core.SaveArtFound(game.Key, art, 1_000_000);
        });
        Assert.Contains(await host.ReadAsync(core => core.FoundArt()), entry => entry.Key == game.Key);
        var igdb = new IgdbCatalog(new MemorySecretStore());
        using var loader = new GameCatalogLoader(host, igdb, (_, _) => Task.CompletedTask);

        Assert.False(await loader.RefreshArtAsync(game.Key, "Rise of the Ronin", token));

        Assert.DoesNotContain(await host.ReadAsync(core => core.FoundArt()), entry => entry.Key == game.Key);
    }

    [Fact]
    public async Task LeavingAfterSavingTheManualMatchStillInvalidatesTheOldArt()
    {
        using var host = TestCores.OpenTemp();
        using var pageLifetime = new CancellationTokenSource();
        var game = Juego(Platform.Psn, "NPWR123", "La ascensión del Ronin");
        await host.WriteAsync(core =>
        {
            core.SaveGameSummary(game, null, 1_000_000, new(1, 5));
            core.SaveArtFound(game.Key, new GameArt(1, "old-hero", null, "old-cover", null), 1_000_000);
        });
        using var loader = new GameCatalogLoader(host, new IgdbCatalog(new MemorySecretStore()), (_, _) => Task.CompletedTask);
        var metadata = new GameMetadata(42, null, null, [], [], [], [], null, null);
        await loader.SaveManualMatchAsync(game.Key, metadata, pageLifetime.Token);
        pageLifetime.Cancel();

        await Assert.ThrowsAnyAsync<OperationCanceledException>(
            () => loader.RefreshArtAsync(game.Key, "Rise of the Ronin", pageLifetime.Token));

        Assert.DoesNotContain(await host.ReadAsync(core => core.FoundArt()), entry => entry.Key == game.Key);
    }

    private sealed class Reply(Func<HttpRequestMessage, string, CancellationToken, Task<string>> respond) : HttpMessageHandler
    {
        public Reply(Func<HttpRequestMessage, string, string> respond)
            : this((request, body, _) => Task.FromResult(respond(request, body))) { }

        protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            var body = await request.Content!.ReadAsStringAsync(cancellationToken);
            return new HttpResponseMessage(HttpStatusCode.OK)
            {
                Content = new StringContent(await respond(request, body, cancellationToken), Encoding.UTF8, "application/json"),
            };
        }
    }
}
