using System.Net;
using System.Text;
using System.Text.Json;
using Logros.Presentation.Games;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class GameDescriptionTranslatorTests
{
    [Fact]
    public async Task TranslatesLongDescriptionsWithinTheUtf8LimitAndPreservesParagraphs()
    {
        var firstSentence = string.Concat(Enumerable.Repeat("A café in the game. ", 20)).TrimEnd();
        var secondSentence = new string('B', 145) + ".";
        var requested = new List<string>();
        using var http = new HttpClient(new Reply(uri =>
        {
            Assert.Equal("api.mymemory.translated.net", uri.Host);
            var parameters = uri.Query.Split('&');
            Assert.Equal("?langpair=en%7Ces", parameters[0]);
            var source = Uri.UnescapeDataString(parameters[1][2..]);
            Assert.InRange(Encoding.UTF8.GetByteCount(source), 1, 500);
            requested.Add(source);
            return JsonSerializer.Serialize(new
            {
                responseStatus = 200,
                responseData = new { translatedText = $"Traducción {requested.Count} &amp; detalles." },
            });
        }));

        var result = await GameDescriptionTranslator.TranslateAsync(http,
            firstSentence + " " + secondSentence + "\r\n\r\nAnother paragraph.", CancellationToken.None);

        Assert.Equal([firstSentence, secondSentence, "Another paragraph."], requested);
        Assert.Equal("Traducción 1 & detalles. Traducción 2 & detalles.\n\nTraducción 3 & detalles.", result);
    }

    [Fact]
    public async Task RejectsQuotaMessagesInsteadOfTreatingThemAsTranslations()
    {
        using var http = new HttpClient(new Reply(_ =>
            """{"responseStatus":429,"responseData":{"translatedText":"Quota exceeded"}}"""));

        await Assert.ThrowsAsync<HttpRequestException>(() => GameDescriptionTranslator.TranslateAsync(http,
            "A test description.", CancellationToken.None));
    }

    private sealed class Reply(Func<Uri, string> respond) : HttpMessageHandler
    {
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken) =>
            Task.FromResult(new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent(respond(request.RequestUri!)) });
    }
}
