using Logros.App.Composition;
using Logros.Core.Hosting;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Shell;
using Logros.Presentation.Sync;
using Logros.Presentation.Tests.Fakes;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class SystemSessionEndTests(SystemSessionEndTests.LogFixture fixture) :
    IClassFixture<SystemSessionEndTests.LogFixture>
{
    public sealed class LogFixture : IDisposable
    {
        private readonly DirectoryInfo _directorio = Directory.CreateTempSubdirectory("logros-test-session-");

        public bool Inicializado { get; }

        public LogFixture() => Inicializado = Log.Init(_directorio.FullName);

        public void Dispose()
        {
            SystemSessionEnd.FinishSession();
            try { _directorio.Delete(recursive: true); }
            catch (Exception error) when (error is IOException or UnauthorizedAccessException) { }
        }
    }

    [Theory]
    [InlineData(0x0016u, 1, false)] // WM_ENDSESSION confirmado.
    [InlineData(0x0016u, 0, true)] // WM_ENDSESSION cancelado.
    [InlineData(0x0011u, 1, true)] // WM_QUERYENDSESSION.
    public void Crash_notice_on_next_start_depends_on_confirmed_session_end(
        uint mensaje, int wParam, bool esperaAviso)
    {
        Assert.True(fixture.Inicializado);
        Assert.False(Log.BeginSession());
        try
        {
            if (SystemSessionEnd.IsConfirmed(mensaje, (nuint)wParam))
                SystemSessionEnd.WaitForShutdown(() =>
                {
                    SystemSessionEnd.FinishSession();
                    return Task.CompletedTask;
                });

            Assert.Equal(esperaAviso, MostrarAvisoAlArrancar());
        }
        finally
        {
            Log.EndSession();
        }
    }

    [Fact]
    public void Confirmed_session_end_clears_marker_when_shutdown_exceeds_wait()
    {
        Assert.True(fixture.Inicializado);
        Assert.False(Log.BeginSession());
        var drenaje = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        try
        {
            SystemSessionEnd.WaitForShutdown(() => drenaje.Task, TimeSpan.Zero);

            Assert.False(drenaje.Task.IsCompleted);
            Assert.False(MostrarAvisoAlArrancar());
        }
        finally
        {
            drenaje.SetResult();
            Log.EndSession();
        }
    }

    private static bool MostrarAvisoAlArrancar()
    {
        var cierreInesperado = Log.BeginSession();
        using var host = TestCores.OpenTemp();
        var sync = new FakeSyncService();
        var ui = new ImmediateDispatcher();
        using var controller = new SyncController(sync, host, ui);
        using var shell = new ShellViewModel(host, sync, controller, ui, TimeProvider.System, cierreInesperado);
        return shell.ShowCrashNotice;
    }
}
