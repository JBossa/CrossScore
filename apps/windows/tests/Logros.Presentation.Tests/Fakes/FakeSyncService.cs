using Logros.Core.Ffi;
using Logros.Core.Hosting;

namespace Logros.Presentation.Tests.Fakes;

internal sealed class FakeSyncService : ISyncService
{
    private SyncState _estado = new(false, new(null, 0, 0), new(false, null, [], new(false, 0, 0)));
    private int _sincronizaciones;
    private int _descargas;

    public SyncState State => Volatile.Read(ref _estado);
    public event Action<SyncState>? StateChanged;
    public int SyncCalls => Volatile.Read(ref _sincronizaciones);
    public int ArtCalls => Volatile.Read(ref _descargas);
    public bool DelayArtCompletionNotice { get; set; }
    public Func<CancellationToken, Task<IReadOnlyList<PlatformSyncOutcome>>> OnSyncAll { get; set; } =
        _ => Task.FromResult<IReadOnlyList<PlatformSyncOutcome>>([]);
    public Func<CancellationToken, Task<ArtRunProgress>> OnSyncArt { get; set; } =
        _ => Task.FromResult(new ArtRunProgress(false, 0, 0));

    public void Publish(SyncState estado)
    {
        Volatile.Write(ref _estado, estado);
        StateChanged?.Invoke(estado);
    }

    public async Task<IReadOnlyList<PlatformSyncOutcome>> SyncAllAsync(CancellationToken ct = default)
    {
        Publish(State with { IsSyncing = true, Snapshot = State.Snapshot with { Running = true } });
        Interlocked.Increment(ref _sincronizaciones);
        try { return await OnSyncAll(ct); }
        finally { Publish(State with { IsSyncing = false, Snapshot = State.Snapshot with { Running = false } }); }
    }

    public async Task SyncArtOnlyAsync(uint? limit = null, CancellationToken ct = default)
    {
        Publish(State with { IsSyncing = true, Snapshot = State.Snapshot with { Running = true } });
        Interlocked.Increment(ref _descargas);
        var arte = await OnSyncArt(ct);
        if (!DelayArtCompletionNotice)
            FinishArt(arte);
    }

    public void FinishArt(ArtRunProgress arte) => Publish(State with
    {
        IsSyncing = false,
        Snapshot = State.Snapshot with { Running = false, Art = arte },
    });
}
