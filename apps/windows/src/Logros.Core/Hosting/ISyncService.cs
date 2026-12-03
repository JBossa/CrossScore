// Port de apps/android/core-bindings/src/commonMain/kotlin/dev/logros/data/sync/SyncEngine.kt.
using Logros.Core.Ffi;

namespace Logros.Core.Hosting;

public interface ISyncService
{
    SyncState State { get; }
    event Action<SyncState>? StateChanged;

    Task<IReadOnlyList<PlatformSyncOutcome>> SyncAllAsync(CancellationToken ct = default);
    Task SyncArtOnlyAsync(uint? limit = null, CancellationToken ct = default);
}
