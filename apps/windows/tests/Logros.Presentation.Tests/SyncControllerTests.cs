using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Shell;
using Logros.Presentation.Sync;
using Logros.Presentation.Tests.Fakes;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class SyncControllerTests
{
    [Fact]
    public async Task SyncNow_leaves_confirmation_status()
    {
        using var host = TestCores.OpenTemp();
        var sync = new FakeSyncService { OnSyncAll = _ => GuardarJuegoAsync(host) };
        using var controller = new SyncController(sync, host, new ImmediateDispatcher());

        controller.SyncNow();
        await Esperas.Hasta(() => !controller.Busy);

        Assert.Equal(new SyncNotice("Sincronizado: 1 juego"), controller.Status);
    }

    [Theory]
    [InlineData(true, "Sesión caducada")]
    [InlineData(false, "Error al sincronizar")]
    public async Task Failed_sync_leaves_error_notice(bool noAutorizado, string texto)
    {
        using var host = TestCores.OpenTemp();
        ConnectorFailure fallo = noAutorizado ? new ConnectorFailure.Unauthorized(texto) : new ConnectorFailure.Unexpected();
        var sync = new FakeSyncService
        {
            OnSyncAll = _ => Task.FromResult<IReadOnlyList<PlatformSyncOutcome>>(
                [new(Platform.Psn, new PlatformSyncResult.Failed(fallo))]),
        };
        var ui = new ImmediateDispatcher();
        var tiempo = new FakeTimeProvider();
        using var controller = new SyncController(sync, host, ui);
        using var shell = new ShellViewModel(host, sync, controller, ui, tiempo);

        controller.SyncNow();
        await Esperas.Hasta(() => !controller.Busy);

        Assert.Equal(new SyncNotice(texto, IsError: true), controller.Status);
        tiempo.Advance(TimeSpan.FromMinutes(1));
        Assert.Equal(texto, shell.Sync.Text);
    }

    [Fact]
    public async Task Two_SyncNow_calls_run_only_one_sync()
    {
        using var host = TestCores.OpenTemp();
        var liberar = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var sync = new FakeSyncService
        {
            OnSyncAll = async ct =>
            {
                await liberar.Task.WaitAsync(ct);
                return await GuardarJuegoAsync(host);
            },
        };
        using var controller = new SyncController(sync, host, new ImmediateDispatcher());

        controller.SyncNow();
        controller.SyncNow();
        await Esperas.Hasta(() => sync.SyncCalls == 1);

        Assert.True(controller.Busy);
        Assert.Equal("Sincronizando…", controller.Status?.Text);
        liberar.TrySetResult();
        await Esperas.Hasta(() => !controller.Busy);
        Assert.Equal("Sincronizado: 1 juego", controller.Status?.Text);
        Assert.Equal(1, sync.SyncCalls);
    }

    [Fact]
    public async Task SyncNow_while_syncing_does_nothing()
    {
        using var host = TestCores.OpenTemp();
        var liberar = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var sync = new FakeSyncService
        {
            OnSyncAll = async ct =>
            {
                await liberar.Task.WaitAsync(ct);
                return [];
            },
        };
        using var controller = new SyncController(sync, host, new ImmediateDispatcher());
        var externa = sync.SyncAllAsync(TestContext.Current.CancellationToken);

        controller.SyncNow();
        controller.SyncArtNow();
        liberar.TrySetResult();
        await externa.ConLímite();

        Assert.False(controller.Busy);
        Assert.Null(controller.Status);
        Assert.Equal(1, sync.SyncCalls);
        Assert.Equal(0, sync.ArtCalls);
    }

    [Fact]
    public async Task SyncArtNow_reports_up_to_date_when_total_is_zero()
    {
        using var host = TestCores.OpenTemp();
        var sync = new FakeSyncService();
        using var controller = new SyncController(sync, host, new ImmediateDispatcher());

        controller.SyncArtNow();
        await Esperas.Hasta(() => !controller.Busy);

        Assert.Equal(new SyncNotice("Todas las carátulas están al día."), controller.Status);
        Assert.Equal(1, sync.ArtCalls);
    }

    [Fact]
    public async Task SyncArtNow_waits_for_the_delayed_final_snapshot()
    {
        using var host = TestCores.OpenTemp();
        var sync = new FakeSyncService { DelayArtCompletionNotice = true };
        using var controller = new SyncController(sync, host, new ImmediateDispatcher());

        controller.SyncArtNow();
        await Esperas.Hasta(() => sync.ArtCalls == 1);
        Assert.True(controller.Busy);
        sync.FinishArt(new(false, 3, 4));
        await Esperas.Hasta(() => !controller.Busy);

        Assert.Equal(new SyncNotice("Carátulas actualizadas (3/4)"), controller.Status);
    }

    [Fact]
    public async Task SyncArtNow_ignores_a_queued_idle_notice_before_the_current_progress()
    {
        using var host = TestCores.OpenTemp();
        var sync = new FakeSyncService { DelayArtCompletionNotice = true };
        sync.OnSyncArt = _ =>
        {
            var actual = sync.State;
            sync.FinishArt(new(false, 2, 2));
            sync.Publish(actual with { Snapshot = actual.Snapshot with { Art = new(true, 1, 4) } });
            return Task.FromResult(new ArtRunProgress(false, 4, 4));
        };
        using var controller = new SyncController(sync, host, new ImmediateDispatcher());

        controller.SyncArtNow();

        Assert.True(controller.Busy);
        Assert.Equal("Arte 1/4", controller.Status?.Text);
        sync.FinishArt(new(false, 4, 4));
        await Esperas.Hasta(() => !controller.Busy);
        Assert.Equal("Carátulas actualizadas (4/4)", controller.Status?.Text);
    }

    [Fact]
    public async Task Shell_expires_confirmation_and_shows_the_next_identical_notice()
    {
        using var host = TestCores.OpenTemp();
        await host.WriteAsync(core => core.SetSyncState(Platform.Psn, 0));
        var sync = new FakeSyncService { OnSyncAll = _ => GuardarJuegoAsync(host) };
        var tiempo = new FakeTimeProvider();
        var ui = new ImmediateDispatcher();
        using var controller = new SyncController(sync, host, ui);
        using var shell = new ShellViewModel(host, sync, controller, ui, tiempo);
        await Esperas.Hasta(() => shell.Sync.Text == "Sincronizado hace un momento");

        controller.SyncNow();
        await Esperas.Hasta(() => !controller.Busy);
        tiempo.Advance(TimeSpan.FromSeconds(9));
        Assert.Equal("Sincronizado: 1 juego", shell.Sync.Text);
        Assert.Equal("Sincronizado: 1 juego", shell.ShownNotice);
        tiempo.Advance(TimeSpan.FromSeconds(1));
        Assert.Equal("Sincronizado hace un momento", shell.Sync.Text);
        Assert.Null(shell.ShownNotice);
        Assert.Equal("Sincronizado: 1 juego", controller.Status?.Text);

        controller.SyncNow();
        await Esperas.Hasta(() => !controller.Busy);
        tiempo.Advance(TimeSpan.FromSeconds(9));
        Assert.Equal("Sincronizado: 1 juego", shell.Sync.Text);
        tiempo.Advance(TimeSpan.FromSeconds(1));
        Assert.Equal("Sincronizado hace un momento", shell.Sync.Text);

        tiempo.Advance(TimeSpan.FromSeconds(40));
        Assert.Equal("Sincronizado hace 1 min", shell.Sync.Text);
    }

    [Fact]
    public async Task Shell_restarts_notice_timeout_when_sync_ends()
    {
        using var host = TestCores.OpenTemp();
        var sync = new FakeSyncService();
        var tiempo = new FakeTimeProvider();
        var ui = new ImmediateDispatcher();
        using var controller = new SyncController(sync, host, ui);
        using var shell = new ShellViewModel(host, sync, controller, ui, tiempo);

        controller.SyncNow();
        await Esperas.Hasta(() => !controller.Busy);
        tiempo.Advance(TimeSpan.FromSeconds(8));

        sync.Publish(sync.State with { IsSyncing = true });
        tiempo.Advance(TimeSpan.FromSeconds(20));
        Assert.True(shell.IsSyncing);
        Assert.Equal("No hay cuentas vinculadas para sincronizar.", shell.Sync.Text);

        sync.Publish(sync.State with { IsSyncing = false });
        tiempo.Advance(TimeSpan.FromSeconds(9));
        Assert.Equal("No hay cuentas vinculadas para sincronizar.", shell.Sync.Text);
        tiempo.Advance(TimeSpan.FromSeconds(1));
        Assert.Equal("Sin sincronizar", shell.Sync.Text);
    }

    [Fact]
    public async Task Shell_expired_notice_does_not_come_back_during_a_later_sync()
    {
        using var host = TestCores.OpenTemp();
        var sync = new FakeSyncService();
        var tiempo = new FakeTimeProvider();
        var ui = new ImmediateDispatcher();
        using var controller = new SyncController(sync, host, ui);
        using var shell = new ShellViewModel(host, sync, controller, ui, tiempo);

        controller.SyncNow();
        await Esperas.Hasta(() => !controller.Busy);
        tiempo.Advance(TimeSpan.FromSeconds(10));
        Assert.Equal("Sin sincronizar", shell.Sync.Text);

        // Una sincronización que no lanzó el controlador (planificador, tras vincular…) no resucita el aviso viejo.
        sync.Publish(sync.State with { IsSyncing = true });
        Assert.True(shell.IsSyncing);
        Assert.Equal("Sin sincronizar", shell.Sync.Text);

        sync.Publish(sync.State with { IsSyncing = false });
        Assert.Equal("Sin sincronizar", shell.Sync.Text);
    }

    private static async Task<IReadOnlyList<PlatformSyncOutcome>> GuardarJuegoAsync(CoreHost host)
    {
        await host.WriteAsync(core => core.SaveGameSummary(
            new Game(new(Platform.Psn, "1"), "Juego 1", null, null, null, null, null), null, 5_000_000, null));
        return [new(Platform.Psn, new PlatformSyncResult.Ok(1, 0))];
    }
}
