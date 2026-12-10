using System.Collections.Concurrent;
using System.Globalization;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;
using System.Text.RegularExpressions;
using Logros.Core.Ffi;
using Logros.Core.Hosting;

namespace Logros.Presentation.Games;

public sealed record SteamGuideLink(uint AppId, string Url)
{
    public string Subtitle => "Guías de la comunidad";
}

public sealed record PsnProfilesGuideLink(string Url, bool IsCustomDirectUrl)
{
    public string Subtitle => IsCustomDirectUrl
        ? "Enlace directo guardado"
        : "Buscar guías por nombre";
}

public sealed record PowerPyxGuideLink(string Url)
{
    public string Subtitle => "Buscar guías y coleccionables";
}

public sealed record GameGuides(
    SteamGuideLink? Steam,
    PsnProfilesGuideLink? PsnProfiles,
    PowerPyxGuideLink? PowerPyx = null)
{
    public static readonly GameGuides Empty = new(null, null, null);

    public bool HasAny => Steam is not null || PsnProfiles is not null || PowerPyx is not null;
}

public static class GameGuideRules
{
    private static readonly Regex NonCommercialRetroTag = new(
        @"~(?:Hack|Homebrew|Prototype|Unlicensed|Demo|Test\s*Kit)~",
        RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);

    private static readonly Regex InlineTrademark = new(
        @"(?<=[\p{L}\p{N}])[™®©](?=[\p{L}\p{N}])",
        RegexOptions.CultureInvariant);

    private static readonly Regex TildeTag = new(@"~[^~]*~", RegexOptions.CultureInvariant);
    private static readonly Regex BracketTag = new(@"\[[^\]]*\]", RegexOptions.CultureInvariant);

    private static readonly Regex TrailingParenPlatform = new(
        @"\s*\((?:PS[1-5]|PS\s*Vita|Vita|PSP|PS4\s*(?:&|\+|/|and)\s*PS5|PS5\s*(?:&|\+|/|and)\s*PS4|PC|Windows|Steam|Xbox(?:\s+(?:One|360|Series\s*X\|?S))?|Switch|USA|Europe|Japan|World|En|Es|Multi\d*)\)\s*$",
        RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);

    private static readonly Regex TrailingPlatformSuffix = new(
        @"(?:\s*[-–—:]\s*|\s+)(?:PS4\s*(?:&|\+|/|and)\s*PS5|PS5\s*(?:&|\+|/|and)\s*PS4|PS[3-5]|PS\s*Vita|Trophies)\s*$",
        RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);

    private static readonly Regex TrailingEditionSuffix = new(
        @"(?:\s*[-–—:]\s*|\s+)\(?(?:(?:the\s+)?definitive(?:\s+edition)?|game\s+of\s+the\s+year(?:\s+edition)?|edici[oó]n\s+(?:del\s+)?juego\s+del\s+a[ñn]o|goty(?:\s+edition)?|complete(?:\s+edition)?|ultimate(?:\s+edition)?|deluxe(?:\s+edition)?|premium(?:\s+edition)?|collector'?s(?:\s+edition)?|gold(?:\s+edition)?|standard(?:\s+edition)?|special(?:\s+edition)?|anniversary(?:\s+edition)?|enhanced(?:\s+edition)?|extended(?:\s+edition)?|voidheart(?:\s+edition)?|royal\s+edition|director'?s\s+cut|hd\s+remaster(?:ed)?|remastered|bundle)\)?\s*$",
        RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);

    private static readonly Regex MultiSpace = new(@"\s+", RegexOptions.CultureInvariant);
    private static readonly Regex PathUnsafePunctuation = new(@"[^\p{L}\p{N}\s]+", RegexOptions.CultureInvariant);

    private static readonly string[] NonGameKeywords =
    [
        "soundtrack",
        "ost",
        "artbook",
        "art book",
        "season pass",
        "expansion pass",
        "dlc",
        "costume",
        "skin",
        "avatar",
        "theme",
        "demo",
        "trial",
        "beta",
        "dedicated server",
        "sdk",
        "digital guide",
        "upgrade pack",
        "starter pack",
        "currency",
        "add on",
        "addon",
    ];

    private static readonly HashSet<string> ExcludedPlayStationContentTypes = new(StringComparer.OrdinalIgnoreCase)
    {
        "Add-On",
        "Avatar",
        "Application",
        "Character",
        "Costume",
        "Demo",
        "Dynamic Theme",
        "Episode",
        "Item",
        "Level",
        "Map",
        "Soundtrack",
        "Static Theme",
        "Theme",
        "Vehicle",
        "Video",
        "Weapon",
    };

    private static readonly Dictionary<string, string> RomanNumerals = new(StringComparer.Ordinal)
    {
        ["ii"] = "2",
        ["iii"] = "3",
        ["iv"] = "4",
        ["v"] = "5",
        ["vi"] = "6",
        ["vii"] = "7",
        ["viii"] = "8",
        ["ix"] = "9",
        ["x"] = "10",
    };

    private static readonly HashSet<string> OrdinalPrefixes = new(StringComparer.Ordinal)
    {
        "part",
        "episode",
        "chapter",
        "act",
        "vol",
        "volume",
    };

    public static string SteamGuidesUrl(uint appId) =>
        FormattableString.Invariant($"https://steamcommunity.com/app/{appId}/guides/?searchText=&browsefilter=toprated&browsesort=creationorder&requiredtags%5B%5D=-1");

    public static string PsnProfilesSearchUrl(string title)
    {
        var clean = CleanTitleForSearch(title);
        if (clean.Length == 0)
            clean = title.Trim();
        return "https://psnprofiles.com/search/guides?q=" + Uri.EscapeDataString(clean);
    }

    public static string PowerPyxSearchUrl(string title)
    {
        var clean = CleanTitleForSearch(title);
        var query = MultiSpace.Replace(clean.Replace(':', ' '), " ").Trim();
        if (query.Length == 0)
            query = clean.Length > 0 ? clean : title.Trim();
        var encoded = string.Join('+', query.Split(' ', StringSplitOptions.RemoveEmptyEntries).Select(Uri.EscapeDataString));
        return "https://www.powerpyx.com/?s=" + encoded;
    }

    public static string? TryNormalizePsnProfilesUrl(string? raw)
    {
        if (string.IsNullOrWhiteSpace(raw))
            return null;

        var candidate = raw.Trim();
        if (candidate.Any(char.IsWhiteSpace))
            return null;

        if (candidate.StartsWith("psnprofiles.com/", StringComparison.OrdinalIgnoreCase) ||
            candidate.StartsWith("www.psnprofiles.com/", StringComparison.OrdinalIgnoreCase))
        {
            candidate = "https://" + candidate;
        }

        if (!Uri.TryCreate(candidate, UriKind.Absolute, out var uri))
            return null;
        if (!string.Equals(uri.Scheme, Uri.UriSchemeHttps, StringComparison.OrdinalIgnoreCase) || uri.UserInfo.Length > 0)
            return null;

        var host = uri.Host;
        if (!host.Equals("psnprofiles.com", StringComparison.OrdinalIgnoreCase) &&
            !host.Equals("www.psnprofiles.com", StringComparison.OrdinalIgnoreCase))
            return null;

        var path = uri.AbsolutePath.TrimEnd('/');
        if (path.Length == 0)
            return null;

        var builder = new UriBuilder(uri)
        {
            Scheme = Uri.UriSchemeHttps,
            Host = "psnprofiles.com",
            Port = -1,
        };
        return builder.Uri.AbsoluteUri;
    }

    public static bool IsNonCommercialRetroTitle(Platform platform, string title) =>
        platform == Platform.RetroAchievements && NonCommercialRetroTag.IsMatch(title);

    public static string CleanTitleForSearch(string title)
    {
        var value = InlineTrademark.Replace(title, " ");
        value = value.Replace("™", "").Replace("®", "").Replace("©", "");
        value = TildeTag.Replace(value, " ");
        value = BracketTag.Replace(value, " ");
        value = MultiSpace.Replace(value, " ").Trim();

        while (true)
        {
            var next = TrailingParenPlatform.Replace(value, "");
            next = TrailingPlatformSuffix.Replace(next, "");
            next = MultiSpace.Replace(next, " ").Trim();
            if (next.Length == 0 || next == value)
                break;
            value = next;
        }

        return value;
    }

    public static string StripEditionSuffix(string title)
    {
        var value = CleanTitleForSearch(title);
        while (true)
        {
            var next = TrailingEditionSuffix.Replace(value, "").Trim();
            if (next.Length == 0 || next == value)
                break;
            value = next;
        }

        return value;
    }

    public static string CleanForPathSearch(string title) =>
        MultiSpace.Replace(PathUnsafePunctuation.Replace(CleanTitleForSearch(title), " "), " ").Trim();

    public static string NormalizeForMatch(string value)
    {
        var spaced = InlineTrademark.Replace(value, " ")
            .Replace("™", "")
            .Replace("®", "")
            .Replace("©", "")
            .Replace("&", " and ");
        var decomposed = spaced.Normalize(NormalizationForm.FormD);
        var builder = new StringBuilder(decomposed.Length);
        foreach (var character in decomposed)
        {
            if (CharUnicodeInfo.GetUnicodeCategory(character) == UnicodeCategory.NonSpacingMark)
                continue;
            builder.Append(char.IsLetterOrDigit(character) ? char.ToLowerInvariant(character) : ' ');
        }

        var tokens = builder.ToString().Split(' ', StringSplitOptions.RemoveEmptyEntries);
        for (var i = 0; i < tokens.Length; i++)
        {
            var token = tokens[i];
            if (RomanNumerals.TryGetValue(token, out var arabic))
            {
                tokens[i] = arabic;
            }
            else if (token == "i" && i > 0 && OrdinalPrefixes.Contains(tokens[i - 1]))
            {
                tokens[i] = "1";
            }
        }

        return string.Join(' ', tokens);
    }

    public static int TitleMatchScore(string queryTitle, string candidateTitle)
    {
        var queryClean = CleanTitleForSearch(queryTitle);
        var candidateClean = CleanTitleForSearch(candidateTitle);
        var queryNormalized = NormalizeForMatch(queryClean);
        var candidateNormalized = NormalizeForMatch(candidateClean);
        if (queryNormalized.Length == 0 || candidateNormalized.Length == 0)
            return 0;

        if (ContainsExcludedKeyword(queryNormalized, candidateNormalized))
            return 0;

        if (candidateNormalized == queryNormalized)
            return 100;

        var candidateBase = NormalizeForMatch(StripEditionSuffix(candidateClean));
        if (candidateBase == queryNormalized)
            return 90;

        var queryBase = NormalizeForMatch(StripEditionSuffix(queryClean));
        if (queryBase.Length > 0 && (candidateNormalized == queryBase || candidateBase == queryBase))
            return 85;

        return 0;
    }

    public static bool IsPlayStationTrophyPlatform(string? platform)
    {
        if (string.IsNullOrWhiteSpace(platform))
            return false;

        var normalized = NormalizeForMatch(platform).Replace("playstation ", "ps", StringComparison.Ordinal);
        return normalized is "ps3" or "ps4" or "ps5" or "psvita" or "ps vita" or "vita";
    }

    public static bool IsXboxAchievementPlatform(string? platform)
    {
        if (string.IsNullOrWhiteSpace(platform))
            return false;

        var normalized = NormalizePlatform(platform);
        return normalized is "xbox 360" or "xbox360" or "x360"
            or "xbox one" or "xboxone" or "xone"
            or "xbox series x s" or "xbox series x" or "xbox series s" or "series x s" or "xbsx";
    }

    private static string NormalizePlatform(string value)
    {
        var decomposed = value.Normalize(NormalizationForm.FormD);
        var builder = new StringBuilder(decomposed.Length);
        foreach (var character in decomposed)
        {
            if (CharUnicodeInfo.GetUnicodeCategory(character) == UnicodeCategory.NonSpacingMark)
                continue;
            builder.Append(char.IsLetterOrDigit(character) ? char.ToLowerInvariant(character) : ' ');
        }

        return string.Join(' ', builder.ToString().Split(' ', StringSplitOptions.RemoveEmptyEntries));
    }

    public static bool IsExcludedPlayStationContentType(string? contentType) =>
        !string.IsNullOrWhiteSpace(contentType) && ExcludedPlayStationContentTypes.Contains(contentType.Trim());

    private static bool ContainsExcludedKeyword(string queryNormalized, string candidateNormalized)
    {
        foreach (var keyword in NonGameKeywords)
        {
            if (ContainsWholePhrase(candidateNormalized, keyword) && !ContainsWholePhrase(queryNormalized, keyword))
                return true;
        }

        return false;
    }

    private static bool ContainsWholePhrase(string haystack, string phrase)
    {
        var index = haystack.IndexOf(phrase, StringComparison.Ordinal);
        while (index >= 0)
        {
            var startOk = index == 0 || haystack[index - 1] == ' ';
            var end = index + phrase.Length;
            var endOk = end == haystack.Length || haystack[end] == ' ';
            if (startOk && endOk)
                return true;
            index = haystack.IndexOf(phrase, index + 1, StringComparison.Ordinal);
        }

        return false;
    }
}

public sealed class GameGuidesCatalog : IDisposable
{
    private static readonly TimeSpan FoundCacheTtl = TimeSpan.FromDays(7);
    private static readonly TimeSpan MissingCacheTtl = TimeSpan.FromDays(3);
    private static readonly HttpClient SharedHttp = new()
    {
        Timeout = TimeSpan.FromSeconds(10),
    };

    private readonly CoreHost _host;
    private readonly IgdbCatalog? _igdb;
    private readonly HttpClient _http;
    private readonly TimeProvider _time;
    private readonly CancellationTokenSource _shutdown = new();
    private readonly ConcurrentDictionary<string, Lazy<Task<CachedGuides>>> _inflight = new(StringComparer.Ordinal);
    private readonly SemaphoreSlim _writes = new(1);

    public GameGuidesCatalog(CoreHost host, IgdbCatalog? igdb = null, HttpClient? http = null, TimeProvider? time = null)
    {
        _host = host;
        _igdb = igdb;
        _http = http ?? SharedHttp;
        _time = time ?? TimeProvider.System;
    }

    public static string CacheSetting(GameKey key) => $"windows.guides-cache.v3.{key.Platform}:{key.ExternalId}";
    public static string CustomPsnProfilesSetting(GameKey key) => $"windows.guides-psnp.v1.{key.Platform}:{key.ExternalId}";
    public static string BacklogCacheSetting(long backlogId) => FormattableString.Invariant($"windows.guides-cache.v3.backlog:{backlogId}");
    public static string BacklogCustomPsnProfilesSetting(long backlogId) => FormattableString.Invariant($"windows.guides-psnp.v1.backlog:{backlogId}");

    public static GameGuides BuildImmediate(GameKey key, string title, string? customPsnProfilesUrl)
    {
        var steamId = ExtractNativeSteamAppId(key);
        var psnExists = key.Platform == Platform.Psn;
        var xboxExists = key.Platform == Platform.Xbox;
        return BuildGuides(title, steamId, psnExists, xboxExists, customPsnProfilesUrl);
    }

    public static GameGuides BuildImmediateForBacklog(
        BacklogTitle title,
        string? customPsnProfilesUrl = null,
        IReadOnlyList<string>? extraPlatforms = null,
        uint? knownSteamAppId = null)
    {
        var steamId = ResolvePositiveSteamAppId(knownSteamAppId ?? title.SteamAppId);
        var psnExists = HasPlayStationTrophyPlatform(title.Platforms, extraPlatforms);
        var xboxExists = HasXboxAchievementPlatform(title.Platforms, extraPlatforms);
        return BuildGuides(title.Name, steamId, psnExists, xboxExists, customPsnProfilesUrl);
    }

    public async Task<GameGuides> GetGuidesAsync(GameKey key, string title, long? igdbId, string? customPsnProfilesUrl,
        CancellationToken cancellationToken)
    {
        cancellationToken.ThrowIfCancellationRequested();
        var cacheKey = $"{key.Platform}:{key.ExternalId}|{title}|{igdbId}";
        var lookup = _inflight.GetOrAdd(cacheKey, _ => new(() => ResolveAndReleaseAsync()));
        var resolved = await lookup.Value.WaitAsync(cancellationToken).ConfigureAwait(false);
        return BuildGuides(title, resolved.SteamAppId, resolved.PsnExists, resolved.XboxExists, customPsnProfilesUrl);

        async Task<CachedGuides> ResolveAndReleaseAsync()
        {
            try
            {
                return await ResolveCoreAsync(
                    CacheSetting(key),
                    title,
                    igdbId,
                    ExtractNativeSteamAppId(key),
                    initialPsnExists: key.Platform == Platform.Psn,
                    initialXboxExists: key.Platform == Platform.Xbox,
                    nonCommercial: GameGuideRules.IsNonCommercialRetroTitle(key.Platform, title)).ConfigureAwait(false);
            }
            finally { _inflight.TryRemove(cacheKey, out _); }
        }
    }

    public async Task<GameGuides> GetBacklogGuidesAsync(
        BacklogTitle title,
        string? customPsnProfilesUrl = null,
        IReadOnlyList<string>? extraPlatforms = null,
        uint? knownSteamAppId = null,
        CancellationToken cancellationToken = default)
    {
        cancellationToken.ThrowIfCancellationRequested();
        long? igdbId = title.Id > 0 ? title.Id : null;
        var initialSteamAppId = ResolvePositiveSteamAppId(knownSteamAppId ?? title.SteamAppId);
        var initialPsnExists = HasPlayStationTrophyPlatform(title.Platforms, extraPlatforms);
        var initialXboxExists = HasXboxAchievementPlatform(title.Platforms, extraPlatforms);
        var cacheKey = FormattableString.Invariant($"backlog:{title.Id}|{title.Name}|{igdbId}|{initialSteamAppId}|{initialPsnExists}|{initialXboxExists}");
        var lookup = _inflight.GetOrAdd(cacheKey, _ => new(() => ResolveAndReleaseAsync()));
        var resolved = await lookup.Value.WaitAsync(cancellationToken).ConfigureAwait(false);
        return BuildGuides(title.Name, resolved.SteamAppId, resolved.PsnExists, resolved.XboxExists, customPsnProfilesUrl);

        async Task<CachedGuides> ResolveAndReleaseAsync()
        {
            try
            {
                return await ResolveCoreAsync(
                    BacklogCacheSetting(title.Id),
                    title.Name,
                    igdbId,
                    initialSteamAppId,
                    initialPsnExists,
                    initialXboxExists,
                    nonCommercial: false).ConfigureAwait(false);
            }
            finally { _inflight.TryRemove(cacheKey, out _); }
        }
    }

    public async Task<string?> GetCustomPsnProfilesUrlForBacklogAsync(long backlogId, CancellationToken cancellationToken)
    {
        cancellationToken.ThrowIfCancellationRequested();
        var saved = await _host.ReadAsync(core => core.Setting(BacklogCustomPsnProfilesSetting(backlogId)))
            .ConfigureAwait(false);
        return GameGuideRules.TryNormalizePsnProfilesUrl(saved);
    }

    public Task SaveCustomPsnProfilesUrlAsync(GameKey key, string? url, CancellationToken cancellationToken) =>
        SaveCustomPsnProfilesUrlBySettingKeyAsync(CustomPsnProfilesSetting(key), url, cancellationToken);

    public Task SaveCustomPsnProfilesUrlForBacklogAsync(long backlogId, string? url, CancellationToken cancellationToken) =>
        SaveCustomPsnProfilesUrlBySettingKeyAsync(BacklogCustomPsnProfilesSetting(backlogId), url, cancellationToken);

    public void Dispose()
    {
        _shutdown.Cancel();
        _shutdown.Dispose();
    }

    private async Task SaveCustomPsnProfilesUrlBySettingKeyAsync(string settingKey, string? url,
        CancellationToken cancellationToken)
    {
        string? normalized = null;
        if (!string.IsNullOrWhiteSpace(url))
        {
            normalized = GameGuideRules.TryNormalizePsnProfilesUrl(url)
                ?? throw new ArgumentException("Ingresa una URL válida de psnprofiles.com.");
        }

        await _writes.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            await _host.WriteAsync(core =>
            {
                cancellationToken.ThrowIfCancellationRequested();
                core.PutSetting(settingKey, normalized);
            }).ConfigureAwait(false);
        }
        finally
        {
            _writes.Release();
        }
    }

    private static uint? ExtractNativeSteamAppId(GameKey key) =>
        key.Platform == Platform.Steam &&
        uint.TryParse(key.ExternalId, NumberStyles.None, CultureInfo.InvariantCulture, out var parsed) &&
        parsed > 0
            ? parsed
            : null;

    private static uint? ResolvePositiveSteamAppId(uint? appId) => appId is > 0 ? appId : null;

    private static bool HasPlayStationTrophyPlatform(IReadOnlyList<string>? primary, IReadOnlyList<string>? extra) =>
        (primary is not null && primary.Any(GameGuideRules.IsPlayStationTrophyPlatform)) ||
        (extra is not null && extra.Any(GameGuideRules.IsPlayStationTrophyPlatform));

    private static bool HasXboxAchievementPlatform(IReadOnlyList<string>? primary, IReadOnlyList<string>? extra) =>
        (primary is not null && primary.Any(GameGuideRules.IsXboxAchievementPlatform)) ||
        (extra is not null && extra.Any(GameGuideRules.IsXboxAchievementPlatform));

    private static GameGuides BuildGuides(string title, uint? steamAppId, bool psnExists, bool xboxExists,
        string? customPsnProfilesUrl)
    {
        var steam = steamAppId is uint id
            ? new SteamGuideLink(id, GameGuideRules.SteamGuidesUrl(id))
            : null;
        var customPsn = GameGuideRules.TryNormalizePsnProfilesUrl(customPsnProfilesUrl);
        PsnProfilesGuideLink? psn = customPsn is not null
            ? new PsnProfilesGuideLink(customPsn, IsCustomDirectUrl: true)
            : psnExists && !string.IsNullOrWhiteSpace(title)
                ? new PsnProfilesGuideLink(GameGuideRules.PsnProfilesSearchUrl(title), IsCustomDirectUrl: false)
                : null;
        var powerPyx = (steamAppId is not null || psnExists || xboxExists) && !string.IsNullOrWhiteSpace(title)
            ? new PowerPyxGuideLink(GameGuideRules.PowerPyxSearchUrl(title))
            : null;
        return new GameGuides(steam, psn, powerPyx);
    }

    private async Task<CachedGuides> ResolveCoreAsync(
        string settingKey,
        string title,
        long? igdbId,
        uint? initialSteamAppId,
        bool initialPsnExists,
        bool initialXboxExists,
        bool nonCommercial)
    {
        var ct = _shutdown.Token;
        ct.ThrowIfCancellationRequested();
        var now = _time.GetUtcNow().ToUnixTimeSeconds();
        var savedRaw = await _host.ReadAsync(core => core.Setting(settingKey)).ConfigureAwait(false);
        if (TryDeserializeCache(savedRaw) is { } cached &&
            cached.Title == title &&
            cached.IgdbId == igdbId &&
            cached.ExpiresAt > now)
        {
            var mergedSteam = initialSteamAppId ?? cached.SteamAppId;
            var mergedPsn = initialPsnExists || cached.PsnExists;
            var mergedXbox = initialXboxExists || cached.XboxExists;
            if (mergedSteam == cached.SteamAppId && mergedPsn == cached.PsnExists && mergedXbox == cached.XboxExists)
                return cached;

            var mergedTtl = mergedSteam is not null || mergedPsn || mergedXbox ? FoundCacheTtl : MissingCacheTtl;
            var enriched = cached with
            {
                SteamAppId = mergedSteam,
                PsnExists = mergedPsn,
                XboxExists = mergedXbox,
                ExpiresAt = now + (long)mergedTtl.TotalSeconds,
            };
            await WriteCacheAsync(settingKey, enriched, ct).ConfigureAwait(false);
            return enriched;
        }

        var steamAppId = initialSteamAppId;
        var psnExists = initialPsnExists;
        var xboxExists = initialXboxExists;
        var hadTransientError = false;

        if (!nonCommercial && igdbId is > 0 && _igdb is { IsConfigured: true } && (steamAppId is null || !psnExists))
        {
            try
            {
                var hints = await _igdb.GetGuideHintsAsync(igdbId.Value, ct).ConfigureAwait(false);
                if (hints is not null)
                {
                    steamAppId ??= hints.SteamAppId;
                    if (hints.HasPlayStationTrophyPlatform)
                        psnExists = true;
                    if (hints.HasXboxAchievementPlatform)
                        xboxExists = true;
                }
            }
            catch (Exception error) when (IsTransient(error, ct))
            {
                // IGDB hints son un respaldo opcional; las tiendas públicas siguen disponibles.
            }
        }

        var steamTask = steamAppId is not null || nonCommercial
            ? Task.FromResult((AppId: steamAppId, TransientError: false))
            : SearchSteamStoreAsync(title, ct);
        var psnTask = psnExists || nonCommercial
            ? Task.FromResult((Exists: psnExists, TransientError: false))
            : SearchPlayStationStoreAsync(title, ct);

        await Task.WhenAll(steamTask, psnTask).ConfigureAwait(false);
        var steamResult = steamTask.Result;
        var psnResult = psnTask.Result;
        hadTransientError = steamResult.TransientError || psnResult.TransientError;

        var ttl = steamResult.AppId is not null || psnResult.Exists || xboxExists ? FoundCacheTtl : MissingCacheTtl;
        var result = new CachedGuides(
            Title: title,
            IgdbId: igdbId,
            SteamAppId: steamResult.AppId,
            PsnExists: psnResult.Exists,
            ExpiresAt: now + (long)ttl.TotalSeconds,
            XboxExists: xboxExists);

        if (!hadTransientError && !ct.IsCancellationRequested)
            await WriteCacheAsync(settingKey, result, ct).ConfigureAwait(false);

        return result;
    }

    private async Task WriteCacheAsync(string settingKey, CachedGuides value, CancellationToken ct)
    {
        if (ct.IsCancellationRequested)
            return;

        await _writes.WaitAsync(ct).ConfigureAwait(false);
        try
        {
            var payload = JsonSerializer.Serialize(value);
            await _host.WriteAsync(core =>
            {
                ct.ThrowIfCancellationRequested();
                core.PutSetting(settingKey, payload);
            }).ConfigureAwait(false);
        }
        finally
        {
            _writes.Release();
        }
    }

    private async Task<(uint? AppId, bool TransientError)> SearchSteamStoreAsync(string title, CancellationToken ct)
    {
        var clean = GameGuideRules.CleanTitleForSearch(title);
        if (clean.Length == 0)
            return (null, false);

        var first = await QuerySteamStoreAsync(title, clean, ct).ConfigureAwait(false);
        if (first.AppId is not null || first.TransientError)
            return first;

        var stripped = GameGuideRules.StripEditionSuffix(clean);
        if (stripped.Length > 0 && !stripped.Equals(clean, StringComparison.OrdinalIgnoreCase))
            return await QuerySteamStoreAsync(title, stripped, ct).ConfigureAwait(false);

        return (null, false);
    }

    private async Task<(uint? AppId, bool TransientError)> QuerySteamStoreAsync(string originalTitle, string query, CancellationToken ct)
    {
        var url = "https://store.steampowered.com/api/storesearch/?term=" + Uri.EscapeDataString(query) + "&l=english&cc=US";
        try
        {
            using var response = await _http.GetAsync(url, ct).ConfigureAwait(false);
            if (!response.IsSuccessStatusCode)
                return (null, true);
            await using var stream = await response.Content.ReadAsStreamAsync(ct).ConfigureAwait(false);
            var payload = await JsonSerializer.DeserializeAsync<SteamStoreSearchResponse>(stream, cancellationToken: ct).ConfigureAwait(false);
            var best = (payload?.Items ?? [])
                .Where(item => string.Equals(item.Type, "app", StringComparison.OrdinalIgnoreCase) && item.Id > 0 && !string.IsNullOrWhiteSpace(item.Name))
                .Select((item, index) => new
                {
                    item.Id,
                    Name = item.Name!,
                    Score = GameGuideRules.TitleMatchScore(originalTitle, item.Name!),
                    Index = index,
                })
                .Where(candidate => candidate.Score > 0)
                .OrderByDescending(candidate => candidate.Score)
                .ThenBy(candidate => candidate.Name.Length)
                .ThenBy(candidate => candidate.Index)
                .FirstOrDefault();
            return (best?.Id, false);
        }
        catch (Exception error) when (IsTransient(error, ct))
        {
            return (null, true);
        }
    }

    private async Task<(bool Exists, bool TransientError)> SearchPlayStationStoreAsync(string title, CancellationToken ct)
    {
        var query = GameGuideRules.CleanForPathSearch(title);
        if (query.Length == 0)
            return (false, false);

        var first = await QueryPlayStationStoreAsync(title, query, ct).ConfigureAwait(false);
        if (first.Exists || first.TransientError)
            return first;

        var stripped = GameGuideRules.CleanForPathSearch(GameGuideRules.StripEditionSuffix(title));
        if (stripped.Length > 0 && !stripped.Equals(query, StringComparison.OrdinalIgnoreCase))
            return await QueryPlayStationStoreAsync(title, stripped, ct).ConfigureAwait(false);

        return (false, false);
    }

    private async Task<(bool Exists, bool TransientError)> QueryPlayStationStoreAsync(string originalTitle, string query, CancellationToken ct)
    {
        var url = "https://store.playstation.com/store/api/chihiro/00_09_000/tumbler/US/en/999/" +
            Uri.EscapeDataString(query) + "?suggested_size=15&mode=game";
        try
        {
            using var response = await _http.GetAsync(url, ct).ConfigureAwait(false);
            if (!response.IsSuccessStatusCode)
                return (false, true);
            await using var stream = await response.Content.ReadAsStreamAsync(ct).ConfigureAwait(false);
            var payload = await JsonSerializer.DeserializeAsync<PlayStationTumblerResponse>(stream, cancellationToken: ct).ConfigureAwait(false);
            var matched = (payload?.Links ?? []).Any(link =>
                !string.IsNullOrWhiteSpace(link.Name) &&
                !GameGuideRules.IsExcludedPlayStationContentType(link.ContentType) &&
                (link.PlayablePlatforms ?? []).Any(GameGuideRules.IsPlayStationTrophyPlatform) &&
                GameGuideRules.TitleMatchScore(originalTitle, link.Name!) > 0);
            return (matched, false);
        }
        catch (Exception error) when (IsTransient(error, ct))
        {
            return (false, true);
        }
    }

    private static CachedGuides? TryDeserializeCache(string? raw)
    {
        if (string.IsNullOrWhiteSpace(raw))
            return null;
        try { return JsonSerializer.Deserialize<CachedGuides>(raw); }
        catch (JsonException) { return null; }
    }

    private static bool IsTransient(Exception error, CancellationToken shutdown) =>
        error is HttpRequestException or JsonException or IOException or InvalidOperationException
            || (error is OperationCanceledException && !shutdown.IsCancellationRequested);

    private sealed record CachedGuides(
        string Title,
        long? IgdbId,
        uint? SteamAppId,
        bool PsnExists,
        long ExpiresAt,
        bool XboxExists = false);

    private sealed record SteamStoreSearchResponse([property: JsonPropertyName("items")] SteamStoreItem[]? Items);

    private sealed record SteamStoreItem(
        [property: JsonPropertyName("type")] string? Type,
        [property: JsonPropertyName("id")] uint Id,
        [property: JsonPropertyName("name")] string? Name);

    private sealed record PlayStationTumblerResponse([property: JsonPropertyName("links")] PlayStationStoreLink[]? Links);

    private sealed record PlayStationStoreLink(
        [property: JsonPropertyName("name")] string? Name,
        [property: JsonPropertyName("game_contentType")] string? ContentType,
        [property: JsonPropertyName("playable_platform")] string[]? PlayablePlatforms);
}
