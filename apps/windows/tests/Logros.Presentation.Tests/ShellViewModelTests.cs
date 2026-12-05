using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Shell;
using Logros.Presentation.Sync;
using Logros.Presentation.Tests.Fakes;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class ShellViewModelTests
{
    private const string TextoEsperado =
        "La app se cerró inesperadamente la última vez. Los registros están en Ajustes → Registros.";

    [Fact]
    public async Task Add_profile_is_available_only_while_a_platform_is_unlinked()
    {
        using var host = TestCores.OpenTemp();
        var sync = new FakeSyncService();
        var ui = new ImmediateDispatcher();
        using var controller = new SyncController(sync, host, ui);
        using var shell = new ShellViewModel(host, sync, controller, ui, new FakeTimeProvider());
        Task<bool> Disponibilidad(bool esperado) => shell.LeerCuando(nameof(ShellViewModel.CanAddProfile),
            () => shell.CanAddProfile, disponible => disponible == esperado);

        await Disponibilidad(true);
        var plataformas = Enum.GetValues<Platform>();
        await host.WriteAsync(core =>
        {
            foreach (var plataforma in plataformas)
                core.UpsertAccount(new Account(plataforma, "id", "perfil", null, []));
        });
        await Disponibilidad(false);
        Assert.Equal(plataformas, shell.Linked);

        await host.UnlinkAsync(Platform.Steam);
        await Disponibilidad(true);
        Assert.DoesNotContain(Platform.Steam, shell.Linked);
    }

    [Fact]
    public void Crash_notice_shown_once_when_previous_session_crashed()
    {
        using var host = TestCores.OpenTemp();
        var sync = new FakeSyncService();
        var ui = new ImmediateDispatcher();
        var tiempo = new FakeTimeProvider();
        using var controller = new SyncController(sync, host, ui);
        using var shell = new ShellViewModel(host, sync, controller, ui, tiempo, previousSessionCrashed: true);

        Assert.True(shell.ShowCrashNotice);
        Assert.Equal(TextoEsperado, shell.CrashNoticeText);

        var notificaciones = 0;
        shell.PropertyChanged += (_, args) =>
        {
            if (args.PropertyName == nameof(ShellViewModel.ShowCrashNotice))
                Interlocked.Increment(ref notificaciones);
        };

        shell.DismissCrashNotice();

        Assert.False(shell.ShowCrashNotice);
        Assert.Equal(1, Volatile.Read(ref notificaciones));

        shell.DismissCrashNotice();
        Assert.False(shell.ShowCrashNotice);
        Assert.Equal(1, Volatile.Read(ref notificaciones));
    }

    [Fact]
    public void No_crash_notice_on_clean_start()
    {
        using var host = TestCores.OpenTemp();
        var sync = new FakeSyncService();
        var ui = new ImmediateDispatcher();
        var tiempo = new FakeTimeProvider();
        using var controller = new SyncController(sync, host, ui);
        using var shell = new ShellViewModel(host, sync, controller, ui, tiempo, previousSessionCrashed: false);

        Assert.False(shell.ShowCrashNotice);
        Assert.Equal(TextoEsperado, shell.CrashNoticeText);
    }
}
