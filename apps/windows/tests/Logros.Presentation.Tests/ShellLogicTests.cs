// Puerto de apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/shell/ShellLogicTest.kt
// y apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/shell/ShownNoticeTest.kt
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Shell;
using Logros.Presentation.Sync;
using Xunit;
using static Logros.Presentation.Shell.ShellLogic;

namespace Logros.Presentation.Tests;

public class ShellLogicTests
{
    [Fact]
    public void StepSectionSkipsDisabled()
    {
        var todas = Enum.GetValues<Section>().ToHashSet();
        var habilitadas = new HashSet<Section> { Section.Home, Section.Games, Section.Settings };
        Assert.Equal(Section.Settings, StepSection(Section.Games, habilitadas, 1));
        Assert.Null(StepSection(Section.Home, todas, -1));
        Assert.Null(StepSection(Section.Settings, todas, 1));
        Assert.Equal(Section.Games, StepSection(Section.Settings, habilitadas, -1));
        Assert.Equal(Section.HallOfFame, StepSection(Section.Games, todas, 1));
        Assert.Equal(Section.Backlog, StepSection(Section.HallOfFame, todas, 1));
        Assert.Equal(Section.TierLists, StepSection(Section.Backlog, todas, 1));
        Assert.Equal(Section.Stats, StepSection(Section.TierLists, todas, 1));
        Assert.Equal(Section.Profiles, StepSection(Section.Stats, todas, 1));
    }

    [Fact]
    public void SectionLabelsAndTags()
    {
        Assert.Equal(["Inicio", "Juegos", "Vitrina", "Backlog", "Tier lists", "Estadísticas", "Perfiles", "Ajustes"],
            Enum.GetValues<Section>().Select(Labels.SectionLabel));
        Assert.Equal("sidebar-PROFILES", SidebarTag(Section.Profiles));
        Assert.Equal("sidebar-profile-STEAM", SidebarProfileTag(Platform.Steam));
    }

    [Fact]
    public void ShellStatusPrefersTransient()
    {
        const long ahora = 100_000_000;
        Assert.Equal("Sincronizando…", ShellStatus("Sincronizando…", ahora - 60_000, ahora));
        Assert.Equal("Sincronizado hace 5 min", ShellStatus(null, ahora - 300_000, ahora));
        Assert.Null(ShellStatus(null, null, ahora));
    }

    [Fact]
    public void SyncDotFollowsSyncingErrorsAndLastSync()
    {
        const long fecha = 100_000_000;
        Assert.Equal(SyncDot.Syncing, SyncDotOf(true, true, fecha));
        Assert.Equal(SyncDot.Error, SyncDotOf(false, true, fecha));
        Assert.Equal(SyncDot.Ok, SyncDotOf(false, false, fecha));
        Assert.Equal(SyncDot.Never, SyncDotOf(false, false, null));
    }

    [Fact]
    public void SidebarProfilesInPlatformOrder()
    {
        Platform[] plataformas = [Platform.Xbox, Platform.RetroAchievements, Platform.Steam, Platform.Psn];
        var cuentas = plataformas.Select(p => new Account(p, $"id-{p}", $"user-{p}", $"https://a/{p}", [])).ToArray();
        var esperados = plataformas.Reverse().Select(p => new SidebarProfile(p, $"user-{p}", $"https://a/{p}"));
        Assert.Equal(esperados, SidebarProfiles(cuentas));
        Assert.Empty(SidebarProfiles([]));
    }

    [Fact]
    public void SuccessNoticeExpiresTenSecondsAfterLastChange()
    {
        var sincronizando = new SyncNotice("Sincronizando…");
        var éxito = new SyncNotice("Sincronizado: 1 juego");
        Assert.Equal(sincronizando.Text, ShownNotice(sincronizando, true, 0, 30_000));
        Assert.Equal(éxito.Text, ShownNotice(éxito, false, 30_000, 30_000));
        Assert.Equal(éxito.Text, ShownNotice(éxito, false, 30_000, 39_000));
        Assert.Null(ShownNotice(éxito, false, 30_000, 40_000));
        Assert.Null(ShownNotice(éxito, false, 30_000, 40_500));
        Assert.Equal(sincronizando.Text, ShownNotice(new SyncNotice(sincronizando.Text), true, 40_500, 40_500));
        Assert.Equal(éxito.Text, ShownNotice(new SyncNotice(éxito.Text), false, 41_000, 41_000));
    }

    [Fact]
    public void ErrorNoticeStays()
    {
        var aviso = new SyncNotice("Sesión caducada", IsError: true);
        Assert.Equal(aviso.Text, ShownNotice(aviso, false, 0, 60_000));
    }
}
