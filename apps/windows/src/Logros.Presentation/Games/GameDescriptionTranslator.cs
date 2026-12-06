using System.Collections.Concurrent;
using System.Net;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using Logros.Core.Hosting;

namespace Logros.Presentation.Games;

public sealed class GameDescriptionTranslator(CoreHost host, CancellationToken lifetime = default)
{
    private const int MaxSegmentBytes = 500;
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(10) };
    private readonly ConcurrentDictionary<string, Lazy<Task<string>>> _translations = new(StringComparer.Ordinal);

    public Task<string> GetSpanishAsync(string description, CancellationToken cancellationToken)
    {
        cancellationToken.ThrowIfCancellationRequested();
        var key = "windows.description-es." + Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(description)));
        var translation = _translations.GetOrAdd(key, _ => new(() => TranslateAndReleaseAsync()));
        return translation.Value.WaitAsync(cancellationToken);

        async Task<string> TranslateAndReleaseAsync()
        {
            try { return await GetOrTranslateAsync(key, description).ConfigureAwait(false); }
            finally { _translations.TryRemove(key, out _); }
        }
    }

    private async Task<string> GetOrTranslateAsync(string key, string description)
    {
        lifetime.ThrowIfCancellationRequested();
        var cached = await host.ReadAsync(core => core.Setting(key)).ConfigureAwait(false);
        lifetime.ThrowIfCancellationRequested();
        if (!string.IsNullOrWhiteSpace(cached))
            return cached;

        var translation = await TranslateAsync(Http, description, lifetime).ConfigureAwait(false);
        await host.WriteAsync(core =>
        {
            lifetime.ThrowIfCancellationRequested();
            core.PutSetting(key, translation);
        }).ConfigureAwait(false);
        return translation;
    }

    internal static async Task<string> TranslateAsync(HttpClient http, string description, CancellationToken cancellationToken)
    {
        var translated = new List<string>();
        foreach (var paragraph in Regex.Split(description.Trim(), @"\r?\n\s*\r?\n"))
        {
            var segments = new List<string>();
            foreach (var segment in SplitParagraph(paragraph))
            {
                var url = "https://api.mymemory.translated.net/get?langpair=en%7Ces&q=" + Uri.EscapeDataString(segment);
                using var response = await http.GetAsync(url, cancellationToken).ConfigureAwait(false);
                response.EnsureSuccessStatusCode();
                await using var stream = await response.Content.ReadAsStreamAsync(cancellationToken).ConfigureAwait(false);
                using var payload = await JsonDocument.ParseAsync(stream, cancellationToken: cancellationToken).ConfigureAwait(false);
                var root = payload.RootElement;
                if (root.ValueKind != JsonValueKind.Object || !root.TryGetProperty("responseStatus", out var status) ||
                    status.ToString() != "200" || !root.TryGetProperty("responseData", out var data) ||
                    data.ValueKind != JsonValueKind.Object || !data.TryGetProperty("translatedText", out var text) ||
                    text.ValueKind != JsonValueKind.String || string.IsNullOrWhiteSpace(text.GetString()))
                    throw new HttpRequestException("MyMemory no devolvió una traducción.");

                segments.Add(WebUtility.HtmlDecode(text.GetString()!).Trim());
            }
            translated.Add(string.Join(' ', segments));
        }
        return string.Join("\n\n", translated);
    }

    private static IEnumerable<string> SplitParagraph(string paragraph)
    {
        var remaining = paragraph.Trim();
        while (Encoding.UTF8.GetByteCount(remaining) > MaxSegmentBytes)
        {
            var boundary = 0;
            var bytes = 0;
            var word = 0;
            var sentence = 0;
            foreach (var rune in remaining.EnumerateRunes())
            {
                if (Rune.IsWhiteSpace(rune))
                {
                    word = boundary;
                    if (boundary > 0 && remaining[boundary - 1] is '.' or '!' or '?')
                        sentence = boundary;
                }
                bytes += rune.Utf8SequenceLength;
                if (bytes > MaxSegmentBytes)
                    break;
                boundary += rune.Utf16SequenceLength;
            }

            var length = sentence > 0 ? sentence : word > 0 ? word : boundary;
            yield return remaining[..length];
            remaining = remaining[length..].TrimStart();
        }
        if (remaining.Length > 0)
            yield return remaining;
    }
}
