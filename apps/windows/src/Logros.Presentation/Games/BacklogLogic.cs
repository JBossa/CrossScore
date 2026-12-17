using System.Globalization;
using System.Text;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using static System.FormattableString;

namespace Logros.Presentation.Games;

public enum BacklogSort { Priority, Alpha, Platform }

public abstract record BacklogFilter
{
    private BacklogFilter() { }

    public sealed record All : BacklogFilter;
    public sealed record OnPlatform(Platform Platform) : BacklogFilter;
    public sealed record Undecided : BacklogFilter;

    public static BacklogFilter AllFilter { get; } = new All();
    public static BacklogFilter UndecidedFilter { get; } = new Undecided();
    public static BacklogFilter ForPlatform(Platform platform) => new OnPlatform(platform);
}

public sealed record BacklogFilterOption(
    BacklogFilter Filter,
    string Label,
    int Count,
    Platform? Platform = null)
{
    public string AccessibleName => Platform is { } p
        ? $"{BacklogPlatforms.Label(p)} ({Count})"
        : $"{Label} ({Count})";
}

public sealed record BacklogTrackedGame(
    GameKey Key,
    string Caption,
    bool IsCompleted,
    double? Percent);

public sealed record BacklogRowItem(
    BacklogEntry Entry,
    int PriorityRank,
    bool IsNextToPlay,
    bool CanMoveUp,
    bool CanMoveDown,
    BacklogTrackedGame? Tracked = null);

public sealed record BacklogSummary(
    int TotalCount,
    int PlannedCount,
    int UndecidedCount,
    int InLibraryCount,
    string BadgeText,
    bool HasAttention = false);

public sealed record BacklogQueryResult(
    IReadOnlyList<BacklogRowItem> Rows,
    bool CanReorder);

public static class BacklogLogic
{
    public static string CountLabel(int count)
    {
        var safe = Math.Max(0, count);
        return safe == 1 ? "1 juego" : $"{Format.FormatThousands(safe)} juegos";
    }

    public static string SortLabel(BacklogSort sort) => sort switch
    {
        BacklogSort.Priority => "Prioridad",
        BacklogSort.Alpha => "Nombre (A–Z)",
        BacklogSort.Platform => "Plataforma",
        _ => throw new ArgumentOutOfRangeException(nameof(sort)),
    };

    public static string FilterLabel(BacklogFilter filter) => filter switch
    {
        BacklogFilter.All => "Todas",
        BacklogFilter.OnPlatform(Platform.Psn) => "PlayStation",
        BacklogFilter.OnPlatform(Platform.Steam) => "Steam",
        BacklogFilter.OnPlatform(Platform.RetroAchievements) => "RA",
        BacklogFilter.OnPlatform(Platform.Xbox) => "Xbox",
        BacklogFilter.Undecided => "Por decidir",
        _ => throw new ArgumentOutOfRangeException(nameof(filter)),
    };

    public static BacklogSummary Summarize(
        IReadOnlyList<BacklogEntry> entries,
        IReadOnlyDictionary<long, BacklogTrackedGame>? tracked = null)
    {
        var total = entries.Count;
        var undecided = entries.Count(entry => entry.AppPlatform is null);
        var planned = total - undecided;
        var inLibrary = tracked is null
            ? 0
            : entries.Count(entry => tracked.ContainsKey(entry.Game.Id));

        var badge = total == 0 ? "Sin juegos en cola" : CountLabel(total);

        return new BacklogSummary(total, planned, undecided, inLibrary, badge, HasAttention: false);
    }

    public static IReadOnlyList<BacklogFilterOption> AvailableFilters(IReadOnlyList<BacklogEntry> entries)
    {
        var options = new List<BacklogFilterOption>
        {
            new(BacklogFilter.AllFilter, FilterLabel(BacklogFilter.AllFilter), entries.Count),
        };
        if (entries.Count == 0)
            return options;

        foreach (var platform in BacklogPlatforms.All)
        {
            var count = entries.Count(entry => entry.AppPlatform == platform);
            if (count > 0)
            {
                var filter = BacklogFilter.ForPlatform(platform);
                options.Add(new(filter, FilterLabel(filter), count, platform));
            }
        }

        var undecided = entries.Count(entry => entry.AppPlatform is null);
        if (undecided > 0)
        {
            options.Add(new(BacklogFilter.UndecidedFilter, FilterLabel(BacklogFilter.UndecidedFilter), undecided));
        }

        return options;
    }

    public static BacklogQueryResult ApplyQuery(
        IReadOnlyList<BacklogEntry> entries,
        BacklogFilter filter,
        BacklogSort sort,
        string? search = null,
        IReadOnlyDictionary<long, BacklogTrackedGame>? tracked = null)
    {
        var query = search?.Trim() ?? "";
        var indexed = entries
            .Select((entry, index) => (Rank: index + 1, Entry: entry))
            .Where(item => MatchesFilter(item.Entry, filter))
            .Where(item => MatchesSearch(item.Entry, query));

        var ordered = sort switch
        {
            BacklogSort.Priority => indexed.ToList(),
            BacklogSort.Alpha => indexed
                .OrderBy(item => item.Entry.Game.Name, StringComparer.CurrentCultureIgnoreCase)
                .ThenBy(item => item.Rank)
                .ToList(),
            BacklogSort.Platform => indexed
                .OrderBy(item => PlatformOrder(item.Entry.AppPlatform))
                .ThenBy(item => item.Rank)
                .ToList(),
            _ => throw new ArgumentOutOfRangeException(nameof(sort)),
        };

        var canReorder = sort == BacklogSort.Priority
            && filter is BacklogFilter.All
            && query.Length == 0
            && ordered.Count > 1;

        var rows = new BacklogRowItem[ordered.Count];
        for (var i = 0; i < ordered.Count; i++)
        {
            var (rank, entry) = ordered[i];
            BacklogTrackedGame? match = null;
            tracked?.TryGetValue(entry.Game.Id, out match);
            rows[i] = new BacklogRowItem(
                Entry: entry,
                PriorityRank: rank,
                IsNextToPlay: rank == 1,
                CanMoveUp: canReorder && i > 0,
                CanMoveDown: canReorder && i < ordered.Count - 1,
                Tracked: match);
        }

        return new BacklogQueryResult(rows, canReorder);
    }

    public static long[] MoveItem(IReadOnlyList<long> orderedIds, long id, int delta)
    {
        var list = orderedIds.ToList();
        var index = list.IndexOf(id);
        if (index < 0 || delta == 0)
            return [.. list];

        var target = Math.Clamp(index + delta, 0, list.Count - 1);
        if (target == index)
            return [.. list];

        list.RemoveAt(index);
        list.Insert(target, id);
        return [.. list];
    }

    public static long[] MoveToTop(IReadOnlyList<long> orderedIds, long id)
    {
        var list = orderedIds.ToList();
        var index = list.IndexOf(id);
        if (index <= 0)
            return [.. list];

        list.RemoveAt(index);
        list.Insert(0, id);
        return [.. list];
    }

    public static BacklogTrackedGame? MatchTrackedGame(
        BacklogTitle title,
        Platform? preferredPlatform,
        IReadOnlyList<GameListEntry> games,
        IReadOnlyDictionary<GameKey, long>? igdbIds = null)
    {
        if (games.Count == 0)
            return null;

        GameListEntry? matched = null;

        if (title.SteamAppId is uint steamAppId)
        {
            var steamId = steamAppId.ToString(CultureInfo.InvariantCulture);
            matched = games.FirstOrDefault(row =>
                row.Game.Key.Platform == Platform.Steam &&
                string.Equals(row.Game.Key.ExternalId, steamId, StringComparison.Ordinal));
        }

        if (matched is null && title.Id > 0 && igdbIds is { Count: > 0 })
        {
            var igdbMatches = games
                .Where(row => igdbIds.TryGetValue(row.Game.Key, out var igdbId) && igdbId == title.Id)
                .ToList();
            if (igdbMatches.Count > 0)
            {
                matched = (preferredPlatform is { } p
                    ? igdbMatches.FirstOrDefault(row => row.Game.Key.Platform == p)
                    : null) ?? igdbMatches[0];
            }
        }

        if (matched is null)
        {
            var normalizedTarget = NormalizeTitle(title.Name);
            if (normalizedTarget.Length > 0)
            {
                var titleMatches = games
                    .Where(row => string.Equals(NormalizeTitle(row.Game.Title), normalizedTarget, StringComparison.Ordinal))
                    .ToList();
                if (titleMatches.Count > 0)
                {
                    if (preferredPlatform is { } p)
                        matched = titleMatches.FirstOrDefault(row => row.Game.Key.Platform == p);
                    if (matched is null && titleMatches.Count == 1)
                        matched = titleMatches[0];
                }
            }
        }

        if (matched is null)
            return null;

        var completed = GameListLogic.Completado(matched);
        var percent = Format.ProgressPercent(matched.Base);
        return new BacklogTrackedGame(
            Key: matched.Game.Key,
            Caption: TrackedCaption(matched, completed),
            IsCompleted: completed,
            Percent: percent);
    }

    public static string TrackedCaption(GameListEntry row, bool? isCompleted = null)
    {
        var done = isCompleted ?? GameListLogic.Completado(row);
        if (done)
            return "En tu biblioteca · Completado";

        if (row.Base.Total > 0)
            return Invariant($"En tu biblioteca · {Format.FormatThousands(row.Base.Earned)}/{Format.FormatThousands(row.Base.Total)} logros");

        return "En tu biblioteca";
    }

    public static string NormalizeTitle(string? value)
    {
        if (string.IsNullOrWhiteSpace(value))
            return "";

        var cleaned = value
            .Replace("™", "", StringComparison.Ordinal)
            .Replace("®", "", StringComparison.Ordinal)
            .Replace("©", "", StringComparison.Ordinal)
            .Normalize(NormalizationForm.FormD);

        var sb = new StringBuilder(cleaned.Length);
        var lastWasSpace = true;
        foreach (var ch in cleaned)
        {
            if (CharUnicodeInfo.GetUnicodeCategory(ch) == UnicodeCategory.NonSpacingMark)
                continue;

            var lower = char.ToLowerInvariant(ch);
            if (char.IsLetterOrDigit(lower))
            {
                sb.Append(lower);
                lastWasSpace = false;
            }
            else if (!lastWasSpace)
            {
                sb.Append(' ');
                lastWasSpace = true;
            }
        }

        return sb.ToString().Trim();
    }

    private static bool MatchesFilter(BacklogEntry entry, BacklogFilter filter) => filter switch
    {
        BacklogFilter.All => true,
        BacklogFilter.OnPlatform(var platform) => entry.AppPlatform == platform,
        BacklogFilter.Undecided => entry.AppPlatform is null,
        _ => true,
    };

    private static bool MatchesSearch(BacklogEntry entry, string query)
    {
        if (query.Length == 0)
            return true;

        return entry.Game.Name.Contains(query, StringComparison.CurrentCultureIgnoreCase)
            || entry.PlanText.Contains(query, StringComparison.CurrentCultureIgnoreCase)
            || (entry.Game.Year is { Length: > 0 } year && year.Contains(query, StringComparison.CurrentCultureIgnoreCase));
    }

    private static int PlatformOrder(Platform? platform) => platform switch
    {
        Platform.Psn => 0,
        Platform.Steam => 1,
        Platform.RetroAchievements => 2,
        Platform.Xbox => 3,
        null => 4,
        _ => 5,
    };
}
