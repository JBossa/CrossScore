// Port de apps/android/core-bindings/src/commonMain/kotlin/dev/logros/data/sync/SyncEngine.kt.
using Logros.Core.Ffi;

namespace Logros.Core.Hosting;

public interface ISyncService
{
    /// <summary>
    /// Último estado conocido. Los avisos llegan desde otro hilo y pueden ir un poco por detrás del retorno de
    /// <see cref="SyncAllAsync"/>; quien necesite el estado final espera a <see cref="StateChanged"/>.
    /// </summary>
    SyncState State { get; }
    event Action<SyncState>? StateChanged;

    Task<IReadOnlyList<PlatformSyncOutcome>> SyncAllAsync(CancellationToken ct = default);
    Task SyncArtOnlyAsync(uint? limit = null, CancellationToken ct = default);
}
