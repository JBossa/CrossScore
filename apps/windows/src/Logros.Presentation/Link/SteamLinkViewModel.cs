// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/link/SteamLinkViewModel.kt.
using Logros.Core.Ffi;
using Logros.Core.Hosting;

namespace Logros.Presentation.Link;

public sealed class SteamLinkViewModel(IAccountService accounts, Func<Task> onLinked) : LinkViewModel
{
    public Task<LinkResult> LinkAsync(string profileInput, string apiKey, CancellationToken ct = default) =>
        VincularAsync(() => accounts.LinkSteamAsync(profileInput, apiKey, ct), onLinked);
}
