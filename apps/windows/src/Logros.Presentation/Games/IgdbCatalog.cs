using System.Collections.Concurrent;
using System.Globalization;
using System.Net;
using System.Net.Http.Headers;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;
using System.Text.RegularExpressions;
using Logros.Core.Ffi;

namespace Logros.Presentation.Games;

public sealed record IgdbGame(long Id, string Name, string Details, GameMetadata Metadata)
{
    public IReadOnlyList<string> AlternativeNames { get; init; } = [];
    public IReadOnlyList<string> Platforms { get; init; } = [];
    public uint? SteamAppId { get; init; }
}

public sealed record IgdbGuideHints(
    uint? SteamAppId,
    bool HasPlayStationTrophyPlatform,
    bool HasXboxAchievementPlatform = false);

public sealed class IgdbCatalog
{
    private const string CredentialKey = "catalog/igdb";
    private const string GameFields =
        "fields name,alternative_names.name,first_release_date,platforms.name,platforms.abbreviation,summary,genres.name,cover.image_id," +
        "artworks.image_id,screenshots.image_id,involved_companies.company.name,involved_companies.developer," +
        "involved_companies.publisher,external_games.external_game_source,external_games.uid;";
    private const string GuideHintsFields =
        "fields platforms.name,platforms.abbreviation,external_games.external_game_source,external_games.uid;";
    private const int MaxBacklogResults = 30;
    private const string BacklogFields =
        "fields name,slug,first_release_date,platforms.name,cover.image_id,external_games.external_game_source,external_games.uid,total_rating_count;";
    private const string BacklogDetailsFields =
        "fields name,slug,first_release_date,platforms.name,summary,genres.name,cover.image_id," +
        "artworks.image_id,screenshots.image_id,involved_companies.company.name,involved_companies.developer," +
        "involved_companies.publisher,external_games.external_game_source,external_games.uid;";
    private static readonly HttpClient Client = new(new SocketsHttpHandler { AllowAutoRedirect = false })
    {
        Timeout = TimeSpan.FromSeconds(15),
    };
    private static readonly Regex GameOfTheYearSuffix = new(
        @"(?:\s*[-–—:]\s*|\s+)\(?(?:edici[oó]n (?:del )?juego del a[ñn]o|game of the year edition|goty(?: edition)?)\)?\s*$",
        RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);
    private readonly HttpClient _http;
    private readonly SecretStore _secrets;
    private readonly SemaphoreSlim _requests = new(1);
    private readonly ConcurrentDictionary<long, BacklogGameDetails> _backlogDetails = new();
    private readonly ConcurrentDictionary<long, IgdbGuideHints> _guideHints = new();
    private Credentials? _credentials;
    private string? _accessToken;
    private DateTimeOffset _expiresAt;
    private DateTimeOffset _nextRequestAt;

    public IgdbCatalog(SecretStore secrets, HttpClient? http = null)
    {
        _secrets = secrets;
        _http = http ?? Client;
        try
        {
            if (secrets.Get(CredentialKey) is { } saved)
                _credentials = JsonSerializer.Deserialize<Credentials>(saved);
        }
        catch (JsonException) { }
    }

    public bool IsConfigured => Volatile.Read(ref _credentials) is not null;

    public async Task ConnectAsync(string clientId, string secret, CancellationToken cancellationToken)
    {
        var credentials = new Credentials(clientId.Trim(), secret.Trim());
        if (credentials.ClientId.Length == 0 || credentials.Secret.Length == 0)
            throw new ArgumentException("Ingresa el Client ID y el secreto de Twitch.");

        await _requests.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            var token = await AuthenticateAsync(credentials, cancellationToken).ConfigureAwait(false);
            cancellationToken.ThrowIfCancellationRequested();
            _secrets.Put(CredentialKey, JsonSerializer.Serialize(credentials));
            Volatile.Write(ref _credentials, credentials);
            Remember(token);
        }
        finally
        {
            _requests.Release();
        }
    }

    public async Task DisconnectAsync(CancellationToken cancellationToken)
    {
        await _requests.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            _secrets.Remove(CredentialKey);
            Volatile.Write(ref _credentials, null);
            _accessToken = null;
            _backlogDetails.Clear();
            _guideHints.Clear();
        }
        finally
        {
            _requests.Release();
        }
    }

    public async Task<IgdbGame?> FindSteamAsync(GameKey key, CancellationToken cancellationToken)
    {
        if (key.Platform != Platform.Steam ||
            !uint.TryParse(key.ExternalId, NumberStyles.None, CultureInfo.InvariantCulture, out var id))
            return null;

        var links = await QueryAsync<ExternalGame>("external_games",
            FormattableString.Invariant($"fields game; where external_game_source = 1 & uid = \"{id}\"; limit 10;"),
            cancellationToken).ConfigureAwait(false);
        var matches = links.Select(link => link.Game).Where(game => game > 0).Distinct().ToArray();
        if (matches.Length != 1)
            return null;

        var games = await QueryAsync<GameResult>("games", GameFields +
            FormattableString.Invariant($" where id = {matches[0]}; limit 1;"), cancellationToken).ConfigureAwait(false);
        return games.Select(MapAndRemember).FirstOrDefault();
    }

    public async Task<IgdbGame?> FindBestMatchAsync(GameKey key, string title, string? subPlatform, CancellationToken cancellationToken)
    {
        var exact = await FindSteamAsync(key, cancellationToken).ConfigureAwait(false);
        if (exact is not null)
            return exact;

        var cleanTitle = title.Replace("™", "").Replace("®", "").Replace("©", "").Trim();
        var normalized = Normalize(cleanTitle);
        var words = normalized.Split(' ', StringSplitOptions.RemoveEmptyEntries);
        if (words.Length == 0)
            return null;

        var consoles = (subPlatform ?? "").Split(',').Select(PlatformName).Where(name => name.Length > 0).ToArray();
        var candidates = await SearchAsync(cleanTitle, cancellationToken).ConfigureAwait(false);
        var match = candidates.Select(game => new
            {
                Game = game,
                TitleScore = game.AlternativeNames.Prepend(game.Name).Max(name => TitleScore(normalized, words, name)),
                PlatformScore = PlatformScore(key.Platform, consoles, game.Platforms),
            })
            .Where(candidate => candidate.TitleScore > 0)
            .OrderByDescending(candidate => candidate.TitleScore + candidate.PlatformScore)
            .FirstOrDefault();
        if (match is { TitleScore: 100 })
            return match.Game;

        var baseTitle = GameOfTheYearSuffix.Replace(cleanTitle, "");
        if (baseTitle != cleanTitle && Normalize(baseTitle) is { Length: > 0 } baseName)
        {
            var baseCandidates = await SearchAsync(baseTitle, cancellationToken).ConfigureAwait(false);
            var baseMatch = baseCandidates
                .Where(game => game.AlternativeNames.Prepend(game.Name).Any(name => Normalize(name) == baseName))
                .OrderByDescending(game => PlatformScore(key.Platform, consoles, game.Platforms))
                .FirstOrDefault();
            if (baseMatch is not null)
                return baseMatch;
        }

        return match?.Game;
    }

    private static int TitleScore(string title, string[] words, string candidate)
    {
        var name = Normalize(candidate);
        if (name == title)
            return 100;

        var theirs = name.Split(' ', StringSplitOptions.RemoveEmptyEntries);
        var numbers = words.Where(word => word.All(char.IsAsciiDigit)).ToArray();
        var theirNumbers = theirs.Where(word => word.All(char.IsAsciiDigit)).ToArray();
        if (numbers.Length > 0 && theirNumbers.Length > 0 && !numbers.Intersect(theirNumbers).Any())
            return 0;

        var common = words.Intersect(theirs).Count();
        return common > 0 && 2 * common >= Math.Max(words.Length, theirs.Length)
            ? 60 * common / Math.Max(words.Length, theirs.Length) : 0;
    }

    private static int PlatformScore(Platform family, string[] consoles, IReadOnlyList<string> platforms)
    {
        var candidates = platforms.Select(PlatformName).ToArray();
        if (candidates.Any(consoles.Contains))
            return 12;

        return candidates.Any(name => family switch
        {
            Platform.Psn => name.StartsWith("ps", StringComparison.Ordinal),
            Platform.Xbox => name.StartsWith("xbox", StringComparison.Ordinal),
            Platform.Steam => name.StartsWith("pc", StringComparison.Ordinal) || name is "windows" or "linux" or "mac",
            _ => false,
        }) ? 5 : 0;
    }

    private static string PlatformName(string value) => Normalize(value).Replace("playstation ", "ps", StringComparison.Ordinal);

    private static string Normalize(string value)
    {
        var characters = value.Normalize(NormalizationForm.FormD)
            .Where(character => CharUnicodeInfo.GetUnicodeCategory(character) != UnicodeCategory.NonSpacingMark)
            .Select(character => char.IsLetterOrDigit(character) ? char.ToLowerInvariant(character) : ' ');
        return string.Join(' ', string.Concat(characters).Split(' ', StringSplitOptions.RemoveEmptyEntries));
    }

    public async Task<IReadOnlyList<IgdbGame>> SearchAsync(string title, CancellationToken cancellationToken)
    {
        var games = await SearchGamesAsync(title, GameFields, cancellationToken).ConfigureAwait(false);
        return games.Select(MapAndRemember).ToArray();
    }

    private IgdbGame MapAndRemember(GameResult game)
    {
        if (game.Id > 0)
            _guideHints[game.Id] = ToGuideHints(game);
        return ToGame(game);
    }

    public async Task<IReadOnlyList<BacklogTitle>> SearchBacklogAsync(string title, CancellationToken cancellationToken)
    {
        var games = await SearchGamesAsync(title, BacklogFields, cancellationToken).ConfigureAwait(false);
        if (title?.Any(char.IsLetterOrDigit) == true)
        {
            var fragmentos = title.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries);
            var texto = string.Join(' ', fragmentos);
            var filtro = string.Join(" & ", fragmentos.Select(fragmento => $"name ~ *\"{EscaparPatrón(fragmento)}\"*"));
            // IGDB no ordena las coincidencias parciales por relevancia: pide de más y elige aquí las mejores.
            var parciales = await QueryAsync<GameResult>("games", $"{BacklogFields} where {filtro}; limit 100;",
                cancellationToken).ConfigureAwait(false);
            games = games.Concat(parciales.Where(juego => juego.Id > 0 && !string.IsNullOrWhiteSpace(juego.Name)))
                .DistinctBy(juego => juego.Id)
                .OrderByDescending(juego => RelevanciaBacklog(juego.Name!, texto, fragmentos))
                .ThenByDescending(juego => juego.TotalVotos)
                .Take(MaxBacklogResults)
                .ToArray();
        }
        return games.Select(game =>
        {
            if (game.Id > 0)
                _guideHints[game.Id] = ToGuideHints(game);
            var steamId = ExtractSteamId(game.ExternalGames);
            var platforms = Names(game.Platforms ?? []);
            if (steamId is not null && !platforms.Contains("Steam", StringComparer.OrdinalIgnoreCase))
                platforms = [.. platforms, "Steam"];
            var year = ReleaseDate(game.Released)?.Split('-')[0];
            return new BacklogTitle(game.Id, game.Name!, Media(game.Cover, "cover_big"), year, platforms, steamId, game.Slug);
        }).ToArray();
    }

    public async Task<BacklogGameDetails?> GetBacklogDetailsAsync(long igdbId, CancellationToken cancellationToken)
    {
        if (igdbId <= 0)
            return null;
        if (_backlogDetails.TryGetValue(igdbId, out var cached))
            return cached;

        var games = await QueryAsync<GameResult>("games", BacklogDetailsFields +
            FormattableString.Invariant($" where id = {igdbId}; limit 1;"), cancellationToken).ConfigureAwait(false);
        var game = games.FirstOrDefault(candidate => candidate.Id > 0 && !string.IsNullOrWhiteSpace(candidate.Name));
        if (game is null)
            return null;

        var details = ToBacklogDetails(game);
        _backlogDetails[igdbId] = details;
        _guideHints[igdbId] = ToGuideHints(game);
        return details;
    }

    public async Task<IgdbGuideHints?> GetGuideHintsAsync(long igdbId, CancellationToken cancellationToken)
    {
        if (igdbId <= 0 || !IsConfigured)
            return null;
        if (_guideHints.TryGetValue(igdbId, out var cached))
            return cached;
        if (_backlogDetails.TryGetValue(igdbId, out var details))
        {
            var fromDetails = new IgdbGuideHints(
                details.SteamAppId,
                HasPlayStationTrophyPlatform(details.Platforms),
                HasXboxAchievementPlatform(details.Platforms));
            _guideHints[igdbId] = fromDetails;
            return fromDetails;
        }

        var games = await QueryAsync<GameResult>("games", GuideHintsFields +
            FormattableString.Invariant($" where id = {igdbId}; limit 1;"), cancellationToken).ConfigureAwait(false);
        var game = games.FirstOrDefault(candidate => candidate.Id > 0);
        if (game is null)
            return null;

        var hints = ToGuideHints(game);
        _guideHints[igdbId] = hints;
        return hints;
    }

    private async Task<GameResult[]> SearchGamesAsync(string title, string fields, CancellationToken cancellationToken)
    {
        if (string.IsNullOrWhiteSpace(title))
            return [];

        var clean = string.Join(" ", title.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries));
        var escaped = EscaparLiteral(clean);
        var games = await QueryAsync<GameResult>("games", $"search \"{escaped}\"; {fields} limit 15;",
            cancellationToken).ConfigureAwait(false);
        return games.Where(game => game.Id > 0 && !string.IsNullOrWhiteSpace(game.Name)).ToArray();
    }

    private static string EscaparLiteral(string texto) => texto.Replace("\\", "\\\\").Replace("\"", "\\\"");

    // Primero escapa el patrón y luego el literal de APICalypse.
    private static string EscaparPatrón(string texto) =>
        EscaparLiteral(texto.Replace("\\", "\\\\").Replace("*", "\\*").Replace("%", "\\%").Replace("_", "\\_"));

    private static int RelevanciaBacklog(string título, string texto, string[] fragmentos)
    {
        if (título.StartsWith(texto, StringComparison.OrdinalIgnoreCase))
            return 3;
        if (fragmentos.All(fragmento => Enumerable.Range(0, título.Length).Any(índice =>
            (índice == 0 || !char.IsLetterOrDigit(título[índice - 1])) &&
            título.AsSpan(índice).StartsWith(fragmento, StringComparison.OrdinalIgnoreCase))))
            return 2;
        return fragmentos.All(fragmento => título.Contains(fragmento, StringComparison.OrdinalIgnoreCase)) ? 1 : 0;
    }

    private async Task<T[]> QueryAsync<T>(string endpoint, string query, CancellationToken cancellationToken)
    {
        await _requests.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            var credentials = _credentials ?? throw new InvalidOperationException("Conecta IGDB en Ajustes.");
            for (var attempt = 0; ; attempt++)
            {
                if (_accessToken is null || DateTimeOffset.UtcNow >= _expiresAt)
                    Remember(await AuthenticateAsync(credentials, cancellationToken).ConfigureAwait(false));

                var delay = _nextRequestAt - DateTimeOffset.UtcNow;
                if (delay > TimeSpan.Zero)
                    await Task.Delay(delay, cancellationToken).ConfigureAwait(false);
                _nextRequestAt = DateTimeOffset.UtcNow.AddMilliseconds(300);
                using var request = new HttpRequestMessage(HttpMethod.Post, $"https://api.igdb.com/v4/{endpoint}")
                {
                    Content = new StringContent(query, Encoding.UTF8, "text/plain"),
                };
                request.Headers.Add("Client-ID", credentials.ClientId);
                request.Headers.Authorization = new AuthenticationHeaderValue("Bearer", _accessToken);
                using var response = await _http.SendAsync(request, cancellationToken).ConfigureAwait(false);
                if (response.StatusCode == HttpStatusCode.Unauthorized && attempt == 0)
                {
                    _accessToken = null;
                    continue;
                }
                response.EnsureSuccessStatusCode();
                await using var stream = await response.Content.ReadAsStreamAsync(cancellationToken).ConfigureAwait(false);
                return await JsonSerializer.DeserializeAsync<T[]>(stream, cancellationToken: cancellationToken).ConfigureAwait(false) ?? [];
            }
        }
        finally
        {
            _requests.Release();
        }
    }

    private async Task<Token> AuthenticateAsync(Credentials credentials, CancellationToken cancellationToken)
    {
        using var body = new FormUrlEncodedContent(new Dictionary<string, string>
        {
            ["client_id"] = credentials.ClientId,
            ["client_secret"] = credentials.Secret,
            ["grant_type"] = "client_credentials",
        });
        using var response = await _http.PostAsync("https://id.twitch.tv/oauth2/token", body, cancellationToken).ConfigureAwait(false);
        response.EnsureSuccessStatusCode();
        await using var stream = await response.Content.ReadAsStreamAsync(cancellationToken).ConfigureAwait(false);
        var token = await JsonSerializer.DeserializeAsync<Token>(stream, cancellationToken: cancellationToken).ConfigureAwait(false);
        return token is { AccessToken.Length: > 0, ExpiresIn: > 0 } ? token : throw new JsonException();
    }

    private void Remember(Token token)
    {
        _accessToken = token.AccessToken;
        _expiresAt = DateTimeOffset.UtcNow.AddSeconds(Math.Max(1, token.ExpiresIn - 60));
    }

    private static string? ReleaseDate(long? timestamp) =>
        timestamp is >= -62_135_596_800 and <= 253_402_300_799
            ? DateTimeOffset.FromUnixTimeSeconds(timestamp.Value).ToString("yyyy-MM-dd", CultureInfo.InvariantCulture)
            : null;

    private static IgdbGame ToGame(GameResult game)
    {
        var release = ReleaseDate(game.Released);
        var screenshots = (game.Screenshots ?? []).Select(image => Media(image, "screenshot_big"))
            .OfType<string>().Distinct().Take(24).ToArray();
        var companies = game.Companies ?? [];
        var metadata = new GameMetadata(game.Id, game.Summary?.Trim(), release,
            Names(companies.Where(company => company.Developer).Select(company => company.Company)),
            Names(companies.Where(company => company.Publisher).Select(company => company.Company)),
            Names(game.Genres ?? []), screenshots,
            Media(game.Cover, "cover_big"), (game.Artworks ?? []).Select(image => Media(image, "1080p")).OfType<string>().FirstOrDefault());
        var platforms = game.Platforms ?? [];
        var details = string.Join(" · ", new[] { release?.Split('-')[0], string.Join(", ", Names(platforms)) }
            .Where(item => !string.IsNullOrWhiteSpace(item)));
        return new IgdbGame(game.Id, game.Name ?? "", details, metadata)
        {
            AlternativeNames = Names(game.AlternativeNames ?? []),
            Platforms = Names(platforms).Concat(platforms.Select(platform => platform.Abbreviation).OfType<string>()).ToArray(),
            SteamAppId = ExtractSteamId(game.ExternalGames),
        };
    }

    private static IgdbGuideHints ToGuideHints(GameResult game)
    {
        var platforms = game.Platforms ?? [];
        var names = Names(platforms).Concat(platforms.Select(platform => platform.Abbreviation).OfType<string>()).ToArray();
        return new IgdbGuideHints(
            ExtractSteamId(game.ExternalGames),
            HasPlayStationTrophyPlatform(names),
            HasXboxAchievementPlatform(names));
    }

    internal static bool HasPlayStationTrophyPlatform(IEnumerable<string> platforms) =>
        platforms.Any(platform =>
        {
            var normalized = PlatformName(platform);
            return normalized is "ps3" or "ps4" or "ps5" or "psvita" or "ps vita" or "vita";
        });

    internal static bool HasXboxAchievementPlatform(IEnumerable<string> platforms) =>
        platforms.Any(GameGuideRules.IsXboxAchievementPlatform);

    private static uint? ExtractSteamId(ExternalLink[]? externalGames)
    {
        var steamIds = (externalGames ?? [])
            .Where(link => link.Source == 1)
            .Select(link => uint.TryParse(link.Uid, NumberStyles.None, CultureInfo.InvariantCulture, out var id) ? id : 0)
            .Where(id => id > 0).Distinct().ToArray();
        return steamIds.Length == 1 ? steamIds[0] : null;
    }

    private static BacklogGameDetails ToBacklogDetails(GameResult game)
    {
        var steamId = ExtractSteamId(game.ExternalGames);
        var platforms = Names(game.Platforms ?? []);
        if (steamId is not null && !platforms.Contains("Steam", StringComparer.OrdinalIgnoreCase))
            platforms = [.. platforms, "Steam"];
        var release = ReleaseDate(game.Released);
        var year = release?.Split('-')[0];
        var companies = game.Companies ?? [];
        var images = (game.Screenshots ?? []).Select(image => Media(image, "screenshot_big"))
            .Concat((game.Artworks ?? []).Select(image => Media(image, "screenshot_big")))
            .OfType<string>()
            .Distinct(StringComparer.Ordinal)
            .Take(24)
            .ToArray();
        return new BacklogGameDetails(
            game.Id,
            game.Name!,
            Media(game.Cover, "cover_big"),
            year,
            release,
            platforms,
            string.IsNullOrWhiteSpace(game.Summary) ? null : game.Summary.Trim(),
            Names(game.Genres ?? []),
            Names(companies.Where(company => company.Developer).Select(company => company.Company)),
            Names(companies.Where(company => company.Publisher).Select(company => company.Company)),
            images,
            steamId,
            game.Slug);
    }

    private static string[] Names(IEnumerable<Named?> items) => items.Select(item => item?.Name?.Trim())
        .OfType<string>().Where(name => name.Length > 0).Distinct(StringComparer.OrdinalIgnoreCase).ToArray();

    private static string? Media(MediaResult? image, string size) =>
        image?.ImageId is { Length: > 0 } id && id.All(character => char.IsAsciiLetterOrDigit(character) || character == '_')
            ? $"https://images.igdb.com/igdb/image/upload/t_{size}/{id}.jpg" : null;

    private sealed record Credentials(string ClientId, string Secret);
    private sealed record Token([property: JsonPropertyName("access_token")] string AccessToken,
        [property: JsonPropertyName("expires_in")] int ExpiresIn);
    private sealed record ExternalGame([property: JsonPropertyName("game")] long Game);
    private sealed record ExternalLink([property: JsonPropertyName("external_game_source")] long Source,
        [property: JsonPropertyName("uid")] string? Uid);
    private sealed record Named([property: JsonPropertyName("name")] string? Name,
        [property: JsonPropertyName("abbreviation")] string? Abbreviation);
    private sealed record MediaResult([property: JsonPropertyName("image_id")] string? ImageId);
    private sealed record InvolvedCompany([property: JsonPropertyName("company")] Named? Company,
        [property: JsonPropertyName("developer")] bool Developer, [property: JsonPropertyName("publisher")] bool Publisher);
    private sealed record GameResult(
        [property: JsonPropertyName("id")] long Id,
        [property: JsonPropertyName("name")] string? Name,
        [property: JsonPropertyName("alternative_names")] Named[]? AlternativeNames,
        [property: JsonPropertyName("first_release_date")] long? Released,
        [property: JsonPropertyName("summary")] string? Summary,
        [property: JsonPropertyName("platforms")] Named[]? Platforms,
        [property: JsonPropertyName("genres")] Named[]? Genres,
        [property: JsonPropertyName("involved_companies")] InvolvedCompany[]? Companies,
        [property: JsonPropertyName("cover")] MediaResult? Cover,
        [property: JsonPropertyName("artworks")] MediaResult[]? Artworks,
        [property: JsonPropertyName("screenshots")] MediaResult[]? Screenshots,
        [property: JsonPropertyName("external_games")] ExternalLink[]? ExternalGames,
        [property: JsonPropertyName("slug")] string? Slug,
        [property: JsonPropertyName("total_rating_count")] long? TotalVotos);
}
