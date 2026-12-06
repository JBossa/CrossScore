using System.Net.Http;

namespace Logros.App.Controls;

internal static class ScreenshotCache
{
    private const int Capacity = 24;
    private const int MaxImageBytes = 1024 * 1024;
    private static readonly HttpClient Http = new(new SocketsHttpHandler { AllowAutoRedirect = false })
    {
        Timeout = TimeSpan.FromSeconds(8),
    };
    private static readonly Lock Gate = new();
    private static readonly OrderedDictionary<Uri, byte[]> Images = new();

    public static bool TryGet(Uri url, out byte[]? bytes)
    {
        lock (Gate)
            return Images.TryGetValue(url, out bytes);
    }

    public static void Remove(Uri url)
    {
        lock (Gate)
            Images.Remove(url);
    }

    public static Task PrefetchAsync(IEnumerable<string> urls, CancellationToken cancellationToken) =>
        Task.WhenAll(urls.Select(url => PrefetchOneAsync(url, cancellationToken)));

    private static async Task PrefetchOneAsync(string url, CancellationToken cancellationToken)
    {
        if (!Uri.TryCreate(url, UriKind.Absolute, out var uri) || uri.Scheme != "https" ||
            uri.Host != "images.igdb.com" || !uri.IsDefaultPort || uri.UserInfo.Length != 0 || TryGet(uri, out _))
            return;

        try
        {
            using var timeout = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
            timeout.CancelAfter(Http.Timeout);
            using var response = await Http.GetAsync(uri, HttpCompletionOption.ResponseHeadersRead, timeout.Token)
                .ConfigureAwait(false);
            if (!response.IsSuccessStatusCode ||
                response.Content.Headers.ContentType?.MediaType?.StartsWith("image/", StringComparison.OrdinalIgnoreCase) != true)
                return;

            await response.Content.LoadIntoBufferAsync(MaxImageBytes, timeout.Token).ConfigureAwait(false);
            var bytes = await response.Content.ReadAsByteArrayAsync(timeout.Token).ConfigureAwait(false);
            lock (Gate)
            {
                if (Images.TryAdd(uri, bytes) && Images.Count > Capacity)
                    Images.RemoveAt(0);
            }
        }
        catch (Exception error) when (error is HttpRequestException or IOException or OperationCanceledException)
        {
            // La galería puede cargar la URL al abrirse si la precarga no terminó.
        }
    }
}
