// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/link/PsnLinkViewModel.kt.
using Logros.Core.Ffi;
using Logros.Core.Hosting;

namespace Logros.Presentation.Link;

public sealed class PsnLinkViewModel(IAccountService accounts, Func<Task> onLinked) : LinkViewModel
{
    public Task<LinkResult> LinkWithNpssoAsync(string input, CancellationToken ct = default) =>
        VincularAsync(() => accounts.LinkPsnWithNpssoAsync(input, ct), onLinked);

    public Task<LinkResult> LinkWithCodeAsync(string code, CancellationToken ct = default) =>
        VincularAsync(() => accounts.LinkPsnWithCodeAsync(code, ct), onLinked);
}
