// Port de apps/android/core-bindings/src/commonMain/kotlin/dev/logros/data/link/AccountService.kt.
using Logros.Core.Ffi;

namespace Logros.Core.Hosting;

public interface IAccountService
{
    Task<LinkResult> LinkRetroAchievementsAsync(string username, string apiKey, CancellationToken ct = default);
    Task<LinkResult> LinkSteamAsync(string profileInput, string apiKey, CancellationToken ct = default);
    Task<LinkResult> LinkPsnWithNpssoAsync(string input, CancellationToken ct = default);
    Task<LinkResult> LinkPsnWithCodeAsync(string code, CancellationToken ct = default);
    Task<XboxLinkStep> StartXboxLinkAsync(CancellationToken ct = default);
    Task<LinkResult> FinishXboxLinkAsync(CancellationToken ct = default);
    Task<LinkResult> UnlinkAsync(Platform platform);
}
