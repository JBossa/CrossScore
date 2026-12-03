using Logros.Core.Ffi;
using Logros.Core.Hosting;

namespace Logros.Presentation.Tests.Fakes;

internal sealed class FakeAccountService : IAccountService
{
    public static readonly XboxLinkStep.ShowCode Code = new("ABCD1234",
        "https://www.microsoft.com/link", "https://www.microsoft.com/link?otc=ABCD1234");

    public Func<CancellationToken, Task<LinkResult>> OnLink { get; set; } =
        _ => Task.FromResult<LinkResult>(new LinkResult.Ok());
    public Func<CancellationToken, Task<XboxLinkStep>> OnStart { get; set; } =
        _ => Task.FromResult<XboxLinkStep>(Code);
    public Func<Platform, LinkResult> OnUnlink { get; set; } = _ => new LinkResult.Ok();

    public List<(string Username, string ApiKey)> RaCalls { get; } = [];
    public List<(string Profile, string ApiKey)> SteamCalls { get; } = [];
    public List<string> NpssoCalls { get; } = [];
    public List<string> PsnCodeCalls { get; } = [];
    public List<Platform> UnlinkCalls { get; } = [];
    public int XboxStartCalls { get; private set; }
    public int XboxFinishCalls { get; private set; }

    public Task<LinkResult> LinkRetroAchievementsAsync(string username, string apiKey, CancellationToken ct = default)
    {
        RaCalls.Add((username, apiKey));
        return OnLink(ct);
    }

    public Task<LinkResult> LinkSteamAsync(string profileInput, string apiKey, CancellationToken ct = default)
    {
        SteamCalls.Add((profileInput, apiKey));
        return OnLink(ct);
    }

    public Task<LinkResult> LinkPsnWithNpssoAsync(string input, CancellationToken ct = default)
    {
        NpssoCalls.Add(input);
        return OnLink(ct);
    }

    public Task<LinkResult> LinkPsnWithCodeAsync(string code, CancellationToken ct = default)
    {
        PsnCodeCalls.Add(code);
        return OnLink(ct);
    }

    public Task<XboxLinkStep> StartXboxLinkAsync(CancellationToken ct = default)
    {
        XboxStartCalls++;
        return OnStart(ct);
    }

    public Task<LinkResult> FinishXboxLinkAsync(CancellationToken ct = default)
    {
        XboxFinishCalls++;
        return OnLink(ct);
    }

    public Task<LinkResult> UnlinkAsync(Platform platform)
    {
        UnlinkCalls.Add(platform);
        return Task.FromResult(OnUnlink(platform));
    }
}
