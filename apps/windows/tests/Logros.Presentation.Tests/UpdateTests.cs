using System.Collections.Concurrent;
using System.Net.Http;
using Logros.Core.Hosting;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Shell;
using Logros.Presentation.Sync;
using Logros.Presentation.Tests.Fakes;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class UpdateTests
{
    [Fact]
    public async Task Update_check_failure_is_silent()
    {
        using var host = TestCores.OpenTemp();
        var sync = new FakeSyncService();
        var ui = new ImmediateDispatcher();
        var tiempo = new FakeTimeProvider();
        using var controller = new SyncController(sync, host, ui);
        var intento = 0;
        var updates = new FakeUpdateService
        {
            IsInstalled = true,
            OnCheckAndDownload = _ =>
            {
                if (Interlocked.Increment(ref intento) == 1)
                    throw new HttpRequestException("404 privado");
                return Task.FromResult<string?>(null);
            },
        };
        using var shell = new ShellViewModel(host, sync, controller, ui, tiempo,
            updateService: updates, cleanShutdown: () => Task.CompletedTask);
        using var cts = new CancellationTokenSource();

        var ciclo = shell.StartUpdateChecksAsync(TimeSpan.FromSeconds(10), TimeSpan.FromHours(24), cts.Token);

        await Esperas.Hasta(() => tiempo.HasTimerDueIn(TimeSpan.FromSeconds(10)));
        tiempo.Advance(TimeSpan.FromSeconds(10));
        await Esperas.Hasta(() => updates.CheckCalls == 1 && tiempo.HasTimerDueIn(TimeSpan.FromHours(24)));

        Assert.Null(shell.UpdateVersion);
        Assert.Equal("", shell.UpdateText);
        Assert.False(shell.RestartToUpdateCommand.CanExecute(null));

        tiempo.Advance(TimeSpan.FromHours(24));
        await Esperas.Hasta(() => updates.CheckCalls == 2 && tiempo.HasTimerDueIn(TimeSpan.FromHours(24)));

        await cts.CancelAsync();
        await ciclo.ConLímite();

        Assert.Null(shell.UpdateVersion);
        Assert.Equal("", shell.UpdateText);
        Assert.False(shell.RestartToUpdateCommand.CanExecute(null));
    }

    [Fact]
    public async Task Shows_update_text_with_version()
    {
        using var host = TestCores.OpenTemp();
        var sync = new FakeSyncService();
        var ui = new ImmediateDispatcher();
        var tiempo = new FakeTimeProvider();
        using var controller = new SyncController(sync, host, ui);
        var updates = new FakeUpdateService
        {
            IsInstalled = true,
            OnCheckAndDownload = _ => Task.FromResult<string?>("0.8.0"),
        };
        using var shell = new ShellViewModel(host, sync, controller, ui, tiempo,
            updateService: updates, cleanShutdown: () => Task.CompletedTask);

        var cambiosVersión = 0;
        var cambiosTexto = 0;
        shell.PropertyChanged += (_, args) =>
        {
            if (args.PropertyName == nameof(ShellViewModel.UpdateVersion))
                Interlocked.Increment(ref cambiosVersión);
            else if (args.PropertyName == nameof(ShellViewModel.UpdateText))
                Interlocked.Increment(ref cambiosTexto);
        };

        var ciclo = shell.StartUpdateChecksAsync(
            TimeSpan.FromSeconds(10), TimeSpan.FromHours(24), TestContext.Current.CancellationToken);

        await Esperas.Hasta(() => tiempo.HasTimerDueIn(TimeSpan.FromSeconds(10)));
        Assert.Equal(0, updates.CheckCalls);

        tiempo.Advance(TimeSpan.FromSeconds(10));
        await ciclo.ConLímite();

        Assert.Equal("0.8.0", shell.UpdateVersion);
        Assert.Equal("Hay una versión nueva (0.8.0). Reiniciar para actualizar.", shell.UpdateText);
        Assert.Equal(1, Volatile.Read(ref cambiosVersión));
        Assert.Equal(1, Volatile.Read(ref cambiosTexto));
        Assert.True(shell.RestartToUpdateCommand.CanExecute(null));
    }

    [Fact]
    public async Task Restart_runs_clean_shutdown_before_apply()
    {
        using var host = TestCores.OpenTemp();
        var sync = new FakeSyncService();
        var ui = new ImmediateDispatcher();
        var tiempo = new FakeTimeProvider();
        using var controller = new SyncController(sync, host, ui);

        var orden = new ConcurrentQueue<string>();
        var inicioCierre = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var liberarCierre = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);

        var updates = new FakeUpdateService
        {
            IsInstalled = true,
            OnCheckAndDownload = _ => Task.FromResult<string?>("0.8.0"),
            OnApplyAndRestart = () => orden.Enqueue("apply"),
        };

        Task CierreLimpioAsync() => Task.Run(async () =>
        {
            orden.Enqueue("shutdown:start");
            inicioCierre.TrySetResult();
            await liberarCierre.Task.ConfigureAwait(false);
            orden.Enqueue("shutdown:end");
        });

        using var shell = new ShellViewModel(host, sync, controller, ui, tiempo,
            updateService: updates, cleanShutdown: CierreLimpioAsync);

        var ciclo = shell.StartUpdateChecksAsync(
            TimeSpan.Zero, TimeSpan.FromHours(24), TestContext.Current.CancellationToken);
        await ciclo.ConLímite();

        Assert.True(shell.RestartToUpdateCommand.CanExecute(null));
        shell.RestartToUpdateCommand.Execute(null);

        await inicioCierre.Task.ConLímite();
        Assert.Equal(0, updates.ApplyCalls);

        liberarCierre.TrySetResult();
        await Esperas.Hasta(() => updates.ApplyCalls == 1);

        Assert.Equal(["shutdown:start", "shutdown:end", "apply"], orden.ToArray());
    }

    [Fact]
    public async Task Not_installed_skips_checks()
    {
        using var host = TestCores.OpenTemp();
        var sync = new FakeSyncService();
        var ui = new ImmediateDispatcher();
        var tiempo = new FakeTimeProvider();
        using var controller = new SyncController(sync, host, ui);
        var updates = new FakeUpdateService
        {
            IsInstalled = false,
            OnCheckAndDownload = _ => Task.FromResult<string?>("0.8.0"),
        };
        using var shell = new ShellViewModel(host, sync, controller, ui, tiempo,
            updateService: updates, cleanShutdown: () => Task.CompletedTask);

        await shell.StartUpdateChecksAsync(
            TimeSpan.FromSeconds(10), TimeSpan.FromHours(24), TestContext.Current.CancellationToken).ConLímite();

        tiempo.Advance(TimeSpan.FromDays(2));
        Assert.Equal(0, updates.CheckCalls);
        Assert.Null(shell.UpdateVersion);
        Assert.Equal("", shell.UpdateText);
    }

    private sealed class FakeUpdateService : IUpdateService
    {
        private int _checkCalls;
        private int _applyCalls;

        public bool IsInstalled { get; init; }
        public int CheckCalls => Volatile.Read(ref _checkCalls);
        public int ApplyCalls => Volatile.Read(ref _applyCalls);
        public Func<CancellationToken, Task<string?>>? OnCheckAndDownload { get; init; }
        public Action? OnApplyAndRestart { get; init; }

        public Task<string?> CheckAndDownloadAsync(CancellationToken ct)
        {
            Interlocked.Increment(ref _checkCalls);
            return OnCheckAndDownload is not null
                ? OnCheckAndDownload(ct)
                : Task.FromResult<string?>(null);
        }

        public void ApplyAndRestart()
        {
            Interlocked.Increment(ref _applyCalls);
            OnApplyAndRestart?.Invoke();
        }
    }
}
