// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/link/RaLinkViewModel.kt.
using Logros.Core.Ffi;
using Logros.Core.Hosting;

namespace Logros.Presentation.Link;

public sealed class RaLinkViewModel(IAccountService accounts, Func<Task> onLinked) : LinkViewModel
{
    public Task<LinkResult> LinkAsync(string username, string apiKey, CancellationToken ct = default) =>
        VincularAsync(() => accounts.LinkRetroAchievementsAsync(username, apiKey, ct), onLinked);
}
