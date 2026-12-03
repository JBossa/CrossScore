using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Sync;
using Logros.Presentation.Tests.Fakes;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class SyncSchedulerTests
{
    [Fact]
    public async Task Manual_does_not_sync_on_start()
    {
        using var host = TestCores.OpenTemp();
        await host.WriteAsync(core => core.SetSyncInterval(SyncInterval.Manual));
        var empezó = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var sync = new FakeSyncService
        {
            OnSyncAll = _ =>
            {
                empezó.TrySetResult();
                return Task.FromResult<IReadOnlyList<PlatformSyncOutcome>>([]);
            },
        };
        var tiempo = new FakeTimeProvider();
        var scheduler = new SyncScheduler(sync, host, tiempo);

        scheduler.Start();
        try
        {
            tiempo.Advance(TimeSpan.FromDays(1));
            await Assert.ThrowsAsync<TimeoutException>(() =>
                empezó.Task.WaitAsync(TimeSpan.FromMilliseconds(250), TestContext.Current.CancellationToken));
            Assert.Equal(0, sync.SyncCalls);
        }
        finally { scheduler.Stop(); }
    }

    [Fact]
    public async Task Hourly_syncs_on_start_and_after_one_hour()
    {
        using var host = TestCores.OpenTemp();
        await host.WriteAsync(core => core.SetSyncInterval(SyncInterval.Hours1));
        var sync = new FakeSyncService();
        var tiempo = new FakeTimeProvider();
        var scheduler = new SyncScheduler(sync, host, tiempo);

        scheduler.Start();
        scheduler.Start();
        try
        {
            await Esperas.Hasta(() => tiempo.HasTimerDueIn(TimeSpan.FromHours(1)));
            Assert.Equal(1, sync.SyncCalls);
            tiempo.Advance(TimeSpan.FromMinutes(59));
            Assert.Equal(1, sync.SyncCalls);

            tiempo.Advance(TimeSpan.FromMinutes(1));
            await Esperas.Hasta(() => sync.SyncCalls == 2);
        }
        finally { scheduler.Stop(); }
    }

    [Fact]
    public async Task Changing_interval_reschedules_without_extra_sync()
    {
        using var host = TestCores.OpenTemp();
        await host.WriteAsync(core => core.SetSyncInterval(SyncInterval.Hours1));
        var sync = new FakeSyncService();
        var tiempo = new FakeTimeProvider();
        var scheduler = new SyncScheduler(sync, host, tiempo);

        scheduler.Start();
        try
        {
            await Esperas.Hasta(() => tiempo.HasTimerDueIn(TimeSpan.FromHours(1)));
            tiempo.Advance(TimeSpan.FromMinutes(20));
            await host.WriteAsync(core => core.SetSyncInterval(SyncInterval.Hours2));
            await Esperas.Hasta(() => tiempo.HasTimerDueIn(TimeSpan.FromHours(2)));
            Assert.Equal(1, sync.SyncCalls);

            tiempo.Advance(TimeSpan.FromMinutes(119));
            Assert.Equal(1, sync.SyncCalls);

            tiempo.Advance(TimeSpan.FromMinutes(1));
            await Esperas.Hasta(() => sync.SyncCalls == 2);
        }
        finally { scheduler.Stop(); }
    }

    [Fact]
    public async Task Stop_cancels_a_running_sync()
    {
        using var host = TestCores.OpenTemp();
        var cancelada = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var sync = new FakeSyncService
        {
            OnSyncAll = async ct =>
            {
                try { await Task.Delay(Timeout.InfiniteTimeSpan, ct); }
                finally { cancelada.TrySetResult(); }
                return [];
            },
        };
        var scheduler = new SyncScheduler(sync, host, new FakeTimeProvider());

        scheduler.Start();
        try { await Esperas.Hasta(() => sync.SyncCalls == 1); }
        finally { scheduler.Stop(); }

        await cancelada.Task.ConLímite();
    }
}
