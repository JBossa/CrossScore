// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/link/XboxLinkViewModel.kt.
using Logros.Core.Ffi;
using Logros.Core.Hosting;

namespace Logros.Presentation.Link;

public sealed class XboxLinkViewModel(IAccountService accounts, Func<Task> onLinked) : LinkViewModel
{
    public Task<XboxLinkStep> StartAsync(CancellationToken ct = default) =>
        EjecutarAsync(() => accounts.StartXboxLinkAsync(ct), paso => (paso as XboxLinkStep.Error)?.Message);

    public Task<LinkResult> FinishAsync(CancellationToken ct = default) =>
        VincularAsync(() => accounts.FinishXboxLinkAsync(ct), onLinked);
}
