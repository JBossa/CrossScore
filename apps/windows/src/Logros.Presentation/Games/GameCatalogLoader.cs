using System.Collections.Concurrent;
using System.Globalization;
using System.Text.Json;
using System.Threading.Channels;
using Logros.Core.Ffi;
using Logros.Core.Hosting;

namespace Logros.Presentation.Games;

public sealed class GameCatalogLoader : IDisposable
{
    private const int RecentGameCount = 6;
    private const int ScreenshotsPerGame = 4;
    private static readonly TimeSpan RetryUnmatchedAfter = TimeSpan.FromDays(7);

    private readonly CoreHost _host;
    private readonly IgdbCatalog _igdb;
    private readonly Func<IEnumerable<string>, CancellationToken, Task> _prefetchScreenshots;
    private readonly CancellationTokenSource _shutdown = new();
    private readonly CancellationToken _lifetime;
    private readonly ConcurrentDictionary<GameKey, Lazy<Task<GameMetadata?>>> _lookups = new();
    private readonly SemaphoreSlim _writes = new(1);
    private readonly Channel<bool> _refresh = Channel.CreateBounded<bool>(new BoundedChannelOptions(1)
    {
        SingleReader = true,
        FullMode = BoundedChannelFullMode.DropWrite,
    });

    public GameCatalogLoader(CoreHost host, IgdbCatalog igdb,
        Func<IEnumerable<string>, CancellationToken, Task> prefetchScreenshots)
    {
        _host = host;
        _igdb = igdb;
        _prefetchScreenshots = prefetchScreenshots;
        _lifetime = _shutdown.Token;
        Descriptions = new GameDescriptionTranslator(host, _lifetime);
        _host.DataChanged += OnDataChanged;
        _ = Task.Run(RunAsync);
        Refresh();
    }

    public GameDescriptionTranslator Descriptions { get; }

    public void Refresh()
    {
        if (_igdb.IsConfigured)
            _refresh.Writer.TryWrite(true);
    }

    public Task<GameMetadata?> GetMetadataAsync(GameKey key, string title, string? subPlatform,
        CancellationToken cancellationToken)
    {
        cancellationToken.ThrowIfCancellationRequested();
        var lookup = _lookups.GetOrAdd(key, _ => new(() => LoadAndReleaseAsync()));
        return lookup.Value.WaitAsync(cancellationToken);

        async Task<GameMetadata?> LoadAndReleaseAsync()
        {
            try { return await LoadAsync(key, title, subPlatform).ConfigureAwait(false); }
            finally { _lookups.TryRemove(key, out _); }
        }
    }

    public async Task SaveManualMatchAsync(GameKey key, GameMetadata metadata, CancellationToken cancellationToken)
    {
        await _writes.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            await _host.WriteAsync(core =>
            {
                cancellationToken.ThrowIfCancellationRequested();
                core.SaveIgdbMetadata(key, metadata);
                core.PutSetting(GameDetailViewModel.IgdbPreferenceSetting(key), "manual");
            }).ConfigureAwait(false);
        }
        finally
        {
            _writes.Release();
        }
    }

    public Task<bool> RefreshArtAsync(GameKey key, string searchTitle, CancellationToken cancellationToken) =>
        _host.RefreshGameArtAsync(key, searchTitle, cancellationToken);

    public void Dispose()
    {
        _host.DataChanged -= OnDataChanged;
        _refresh.Writer.TryComplete();
        _shutdown.Cancel();
        _shutdown.Dispose();
    }

    private void OnDataChanged(IReadOnlyList<DataTopic> topics)
    {
        if (topics.Contains(DataTopic.Games))
            Refresh();
    }

    private async Task<GameMetadata?> LoadAsync(GameKey key, string title, string? subPlatform)
    {
        _lifetime.ThrowIfCancellationRequested();
        // Las búsquedas fallidas con la estrategia anterior vuelven a intentarse.
        var retrySetting = $"windows.igdb-retry.v2.{key.Platform}:{key.ExternalId}";
        var (cached, retryAt) = await _host.ReadAsync(core =>
            (core.GameCatalogMetadata(key, true), core.Setting(retrySetting))).ConfigureAwait(false);
        if (cached is not null || !_igdb.IsConfigured ||
            (long.TryParse(retryAt, CultureInfo.InvariantCulture, out var retry) && retry > DateTimeOffset.UtcNow.ToUnixTimeSeconds()))
            return cached;

        var match = await _igdb.FindBestMatchAsync(key, title, subPlatform, _lifetime).ConfigureAwait(false);
        await _writes.WaitAsync(_lifetime).ConfigureAwait(false);
        try
        {
            return await _host.ReadAsync(core =>
            {
                _lifetime.ThrowIfCancellationRequested();
                // Una corrección manual puede haberse guardado mientras se consultaba IGDB.
                if (core.GameCatalogMetadata(key, true) is { } saved)
                    return saved;
                if (!_igdb.IsConfigured)
                    return null;
                if (match is null)
                {
                    var next = (DateTimeOffset.UtcNow + RetryUnmatchedAfter).ToUnixTimeSeconds();
                    core.PutSetting(retrySetting, next.ToString(CultureInfo.InvariantCulture));
                    return null;
                }

                core.SaveIgdbMetadata(key, match.Metadata);
                if (core.Setting(GameDetailViewModel.IgdbPreferenceSetting(key)) is not null)
                    core.PutSetting(GameDetailViewModel.IgdbPreferenceSetting(key), null);
                return match.Metadata;
            }).ConfigureAwait(false);
        }
        finally
        {
            _writes.Release();
        }
    }

    private async Task RunAsync()
    {
        try
        {
            await foreach (var _ in _refresh.Reader.ReadAllAsync(_lifetime).ConfigureAwait(false))
            {
                if (!_igdb.IsConfigured)
                    continue;

                try
                {
                    var games = await _host.ReadAsync(core => core.Games(null, null)).ConfigureAwait(false);
                    await Task.WhenAll(PrefetchCatalogAsync(games), PrefetchRecentAsync(games.Take(RecentGameCount)))
                        .ConfigureAwait(false);
                }
                catch (Exception error) when (IsCatalogError(error) && !_lifetime.IsCancellationRequested)
                {
                    Log.Info("igdb", $"Precarga interrumpida: {error.GetType().Name}");
                }
            }
        }
        catch (Exception error) when (_lifetime.IsCancellationRequested && IsCatalogError(error)) { }
    }

    private async Task PrefetchCatalogAsync(IEnumerable<GameWithProgress> games)
    {
        foreach (var entry in games)
        {
            if (!_igdb.IsConfigured)
                return;
            var game = entry.Game;
            await GetMetadataAsync(game.Key, game.Title, game.SubPlatform, _lifetime).ConfigureAwait(false);
        }
    }

    private async Task PrefetchRecentAsync(IEnumerable<GameWithProgress> games)
    {
        var translate = true;
        foreach (var entry in games)
        {
            if (!_igdb.IsConfigured)
                return;
            var game = entry.Game;
            var metadata = await GetMetadataAsync(game.Key, game.Title, game.SubPlatform, _lifetime).ConfigureAwait(false);
            if (metadata is null)
                continue;

            var screenshots = _prefetchScreenshots(metadata.Screenshots.Take(ScreenshotsPerGame), _lifetime);
            try
            {
                if (translate && !string.IsNullOrWhiteSpace(metadata.Summary) &&
                    await _host.ReadAsync(core => core.Setting(GameDetailViewModel.IgdbPreferenceSetting(game.Key)) == "manual" ||
                        string.IsNullOrWhiteSpace(core.GameCatalogMetadata(game.Key, false)?.Summary)).ConfigureAwait(false))
                {
                    await Descriptions.GetSpanishAsync(metadata.Summary, _lifetime).ConfigureAwait(false);
                }
            }
            catch (Exception error) when (IsCatalogError(error) && !_lifetime.IsCancellationRequested)
            {
                translate = false;
                Log.Info("igdb", $"No se pudo precargar la traducción: {error.GetType().Name}");
            }
            finally
            {
                await screenshots.ConfigureAwait(false);
            }
        }
    }

    private static bool IsCatalogError(Exception error) =>
        error is HttpRequestException or JsonException or IOException or InvalidOperationException or OperationCanceledException
            or CoreException;
}
