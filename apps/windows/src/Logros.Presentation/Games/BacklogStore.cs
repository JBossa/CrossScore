using System.Globalization;
using System.Net.Http.Json;
using System.Text.Json;
using System.Text.Json.Serialization;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Common;

namespace Logros.Presentation.Games;

public sealed record BacklogTitle(long Id, string Name, string? CoverUrl, string? Year,
    string[] Platforms, uint? SteamAppId, string? IgdbSlug)
{
    [JsonIgnore]
    public string PlatformsText => Platforms.Length == 0
        ? "Plataformas por confirmar" : string.Join(" · ", Platforms);

    [JsonIgnore]
    public Uri? IgdbPage => IgdbSlug is { Length: > 0 } slug &&
        slug.All(character => char.IsAsciiLetterOrDigit(character) || character is '-' or '_')
        ? new Uri("https://www.igdb.com/games/" + slug) : null;

    [JsonIgnore]
    public Uri? SteamPage => SteamAppId is uint id
        ? new Uri(FormattableString.Invariant($"https://store.steampowered.com/app/{id}/")) : null;
}

public sealed record BacklogGameDetails(
    long Id,
    string Name,
    string? CoverUrl,
    string? Year,
    string? ReleaseDate,
    string[] Platforms,
    string? Summary,
    string[] Genres,
    string[] Developers,
    string[] Publishers,
    string[] Images,
    uint? SteamAppId,
    string? IgdbSlug)
{
    public string PlatformsText => Platforms.Length == 0
        ? "Plataformas por confirmar" : string.Join(" · ", Platforms);

    public Uri? IgdbPage => IgdbSlug is { Length: > 0 } slug &&
        slug.All(character => char.IsAsciiLetterOrDigit(character) || character is '-' or '_')
        ? new Uri("https://www.igdb.com/games/" + slug) : null;

    public Uri? SteamPage => SteamAppId is uint id
        ? new Uri(FormattableString.Invariant($"https://store.steampowered.com/app/{id}/")) : null;
}

public static class BacklogPlatforms
{
    public static readonly Platform[] All =
    [
        Platform.Psn,
        Platform.Steam,
        Platform.RetroAchievements,
        Platform.Xbox,
    ];

    public static string Label(Platform platform) => platform switch
    {
        Platform.Psn => "PlayStation",
        Platform.Steam => "Steam",
        Platform.RetroAchievements => "RetroAchievements",
        Platform.Xbox => "Xbox",
        _ => throw new ArgumentOutOfRangeException(nameof(platform)),
    };

    public static Platform? Resolve(string? value)
    {
        if (string.IsNullOrWhiteSpace(value))
            return null;

        var trimmed = value.Trim();
        if (trimmed.Equals("PlayStation", StringComparison.OrdinalIgnoreCase) ||
            trimmed.Equals("PSN", StringComparison.OrdinalIgnoreCase) ||
            trimmed.Equals("PS", StringComparison.OrdinalIgnoreCase) ||
            trimmed.StartsWith("PlayStation ", StringComparison.OrdinalIgnoreCase) ||
            trimmed.StartsWith("PS ", StringComparison.OrdinalIgnoreCase) ||
            (trimmed.StartsWith("PS", StringComparison.OrdinalIgnoreCase) && trimmed.Length is >= 3 and <= 5 &&
                (char.IsAsciiDigit(trimmed[2]) || trimmed.Equals("PSP", StringComparison.OrdinalIgnoreCase) ||
                 trimmed.Equals("PSV", StringComparison.OrdinalIgnoreCase))))
            return Platform.Psn;

        if (trimmed.Equals("Steam", StringComparison.OrdinalIgnoreCase))
            return Platform.Steam;

        if (trimmed.Equals("RetroAchievements", StringComparison.OrdinalIgnoreCase) ||
            trimmed.Equals("RA", StringComparison.OrdinalIgnoreCase))
            return Platform.RetroAchievements;

        if (trimmed.Equals("Xbox", StringComparison.OrdinalIgnoreCase) ||
            trimmed.StartsWith("Xbox ", StringComparison.OrdinalIgnoreCase))
            return Platform.Xbox;

        return null;
    }
}

public sealed record BacklogEntry(BacklogTitle Game, string? PlannedPlatform)
{
    [JsonIgnore]
    public Platform? AppPlatform => BacklogPlatforms.Resolve(PlannedPlatform);

    [JsonIgnore]
    public string PlanText => AppPlatform is { } platform
        ? BacklogPlatforms.Label(platform) : PlannedPlatform ?? "Plataforma por decidir";
}

public sealed class SearchDebouncer(TimeSpan delay, TimeProvider? timeProvider = null) : IDisposable
{
    private readonly TimeProvider _time = timeProvider ?? TimeProvider.System;
    private CancellationTokenSource? _pending;

    public async Task<bool> WaitAsync(CancellationToken lifetime)
    {
        Cancel();
        var current = CancellationTokenSource.CreateLinkedTokenSource(lifetime);
        _pending = current;
        try
        {
            await Task.Delay(delay, _time, current.Token);
            return !current.IsCancellationRequested;
        }
        catch (OperationCanceledException)
        {
            return false;
        }
        finally
        {
            if (ReferenceEquals(_pending, current))
                _pending = null;
            current.Dispose();
        }
    }

    public void Cancel()
    {
        var previous = Interlocked.Exchange(ref _pending, null);
        if (previous is null)
            return;

        try { previous.Cancel(); }
        catch (ObjectDisposedException) { }
    }

    public void Dispose() => Cancel();
}

public sealed class BacklogStore(CoreHost host)
{
    private const string SettingKey = "windows.backlog.v1";
    private readonly SemaphoreSlim _writes = new(1);

    public event Action? Changed;

    public Task<BacklogEntry[]> LoadAsync() => host.ReadAsync(core => Read(core).ToArray());

    public Task SaveAsync(BacklogEntry entry) => ChangeAsync(entries =>
    {
        var index = entries.FindIndex(previous => previous.Game.Id == entry.Game.Id);
        if (index < 0)
            entries.Add(entry);
        else
            entries[index] = entry;
    });

    public Task ReorderAsync(IReadOnlyList<long> orderedIds) => ChangeAsync(entries =>
    {
        if (entries.Count <= 1)
            return;

        var byId = entries.ToDictionary(entry => entry.Game.Id);
        var reordered = new List<BacklogEntry>(entries.Count);
        var seen = new HashSet<long>();
        foreach (var id in orderedIds)
        {
            if (seen.Add(id) && byId.TryGetValue(id, out var entry))
                reordered.Add(entry);
        }
        foreach (var entry in entries)
        {
            if (seen.Add(entry.Game.Id))
                reordered.Add(entry);
        }
        entries.Clear();
        entries.AddRange(reordered);
    });

    public Task RemoveAsync(long id) => ChangeAsync(entries => entries.RemoveAll(entry => entry.Game.Id == id));

    public Task RestoreAsync(BacklogEntry entry, int index) => ChangeAsync(entries =>
    {
        entries.RemoveAll(previous => previous.Game.Id == entry.Game.Id);
        var target = Math.Clamp(index, 0, entries.Count);
        entries.Insert(target, entry);
    });

    public Task<Dictionary<long, BacklogTrackedGame>> FindTrackedGamesAsync(IReadOnlyList<BacklogEntry> entries)
    {
        if (entries.Count == 0)
            return Task.FromResult(new Dictionary<long, BacklogTrackedGame>());

        var titles = entries.Select(entry => entry.Game).ToArray();
        var platforms = entries.ToDictionary(entry => entry.Game.Id, entry => entry.AppPlatform);
        return FindTrackedGamesAsync(titles, platforms);
    }

    public Task<Dictionary<long, BacklogTrackedGame>> FindTrackedGamesAsync(
        IReadOnlyList<BacklogTitle> titles,
        IReadOnlyDictionary<long, Platform?>? preferredPlatforms = null)
    {
        if (titles.Count == 0)
            return Task.FromResult(new Dictionary<long, BacklogTrackedGame>());

        return host.ReadAsync(core =>
        {
            var games = core.GameList();
            var result = new Dictionary<long, BacklogTrackedGame>();
            if (games.Length == 0)
                return result;

            var igdbIds = new Dictionary<GameKey, long>();
            foreach (var row in games)
            {
                if (core.GameCatalogMetadata(row.Game.Key, true)?.IgdbId is long igdbId && igdbId > 0)
                    igdbIds[row.Game.Key] = igdbId;
            }

            foreach (var title in titles)
            {
                Platform? preferred = null;
                preferredPlatforms?.TryGetValue(title.Id, out preferred);
                if (BacklogLogic.MatchTrackedGame(title, preferred, games, igdbIds) is { } matched)
                    result[title.Id] = matched;
            }

            return result;
        });
    }

    public async Task<BacklogTrackedGame?> FindTrackedGameAsync(BacklogTitle title, Platform? preferredPlatform = null)
    {
        var preferred = new Dictionary<long, Platform?> { [title.Id] = preferredPlatform };
        var matches = await FindTrackedGamesAsync([title], preferred).ConfigureAwait(false);
        return matches.GetValueOrDefault(title.Id);
    }

    public Task<string[]> FindLibraryAchievementsAsync(BacklogTitle title) => host.ReadAsync(core =>
        core.GameList()
            .Where(row => row.Base.Total + (long)row.Dlc.Total > 0)
            .Where(row => (title.SteamAppId is uint id && row.Game.Key.Platform == Platform.Steam &&
                    row.Game.Key.ExternalId == id.ToString(CultureInfo.InvariantCulture)) ||
                core.GameCatalogMetadata(row.Game.Key, true)?.IgdbId == title.Id)
            .Select(row =>
            {
                var platform = row.Game.SubPlatform ?? Labels.PlatformLabel(row.Game.Key.Platform);
                var count = Format.FormatThousands(row.Base.Total + (long)row.Dlc.Total);
                return $"{platform} · {count} logros en tu biblioteca";
            })
            .Distinct(StringComparer.Ordinal)
            .ToArray());

    private async Task ChangeAsync(Action<List<BacklogEntry>> change)
    {
        await _writes.WaitAsync().ConfigureAwait(false);
        try
        {
            await host.WriteAsync(core =>
            {
                var entries = Read(core);
                change(entries);
                core.PutSetting(SettingKey, JsonSerializer.Serialize(entries));
            }).ConfigureAwait(false);
            Changed?.Invoke();
        }
        finally
        {
            _writes.Release();
        }
    }

    private static List<BacklogEntry> Read(LogrosCore core) => core.Setting(SettingKey) is { } value
        ? JsonSerializer.Deserialize<List<BacklogEntry>>(value) ?? [] : [];
}

public sealed record SteamAchievementEvidence(int? Total);

public sealed class SteamAchievementCatalog(HttpClient? http = null)
{
    private const int SteamAchievementsCategory = 22;
    private static readonly HttpClient Client = new(new SocketsHttpHandler { AllowAutoRedirect = false })
    {
        Timeout = TimeSpan.FromSeconds(6),
    };

    public async Task<SteamAchievementEvidence?> FindAsync(uint id, CancellationToken cancellationToken)
    {
        var appId = id.ToString(CultureInfo.InvariantCulture);
        var url = $"https://store.steampowered.com/api/appdetails?appids={appId}&filters=categories,achievements&l=english";
        var response = await (http ?? Client).GetFromJsonAsync<Dictionary<string, StoreResult>>(url, cancellationToken)
            .ConfigureAwait(false);
        if (response?.GetValueOrDefault(appId) is not { Success: true, Data: { } data })
            return null;

        if (data.Achievements?.Total is int total && total > 0)
            return new(total);
        return data.Categories?.Any(category => category.Id == SteamAchievementsCategory) == true ? new(null) : null;
    }

    private sealed record StoreResult(
        [property: JsonPropertyName("success")] bool Success,
        [property: JsonPropertyName("data")] StoreData? Data);
    private sealed record StoreData(
        [property: JsonPropertyName("categories")] Category[]? Categories,
        [property: JsonPropertyName("achievements")] AchievementCount? Achievements);
    private sealed record Category([property: JsonPropertyName("id")] int Id);
    private sealed record AchievementCount([property: JsonPropertyName("total")] int Total);
}
