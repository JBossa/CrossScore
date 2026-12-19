// Puerto de apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/nav/NavigatorTest.kt.
using Logros.Core.Ffi;
using Logros.Presentation.Navigation;
using Logros.Presentation.Shell;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class NavigatorTests
{
    private static readonly GameKey Clave = new(Platform.Steam, "620");

    [Fact]
    public void Navigator_TierListEditorBelongsToTierListsSection()
    {
        var navegador = new Navigator(new Dest.TierLists());
        var editor = new Dest.TierListEditor(42);
        Assert.Equal(Section.TierLists, navegador.Section);
        Assert.Equal(Section.TierLists, Navigator.SectionOf(editor));
        navegador.Push(editor);
        navegador.SelectSection(Section.Games, () => new Dest.Games());
        navegador.SelectSection(Section.TierLists, () => new Dest.TierLists());
        Assert.Equal(editor, navegador.Current);
        Assert.True(navegador.Back());
        Assert.Equal(new Dest.TierLists(), navegador.Current);
    }

    [Fact]
    public void BackAtRootReturnsFalse()
    {
        var navegador = new Navigator(new Dest.Games());
        Assert.False(navegador.Back());
        Assert.Equal(new Dest.Games(), navegador.Current);
    }

    [Fact]
    public void PushAndBack()
    {
        var navegador = new Navigator(new Dest.Games());
        var cambios = new List<Dest>();
        navegador.Changed += () => cambios.Add(navegador.Current);
        navegador.Push(new Dest.GameDetail(Clave));
        Assert.Equal(new Dest.GameDetail(Clave), navegador.Current);
        Assert.True(navegador.CanGoBack);
        Assert.True(navegador.Back());
        Assert.Equal(new Dest.Games(), navegador.Current);
        Assert.Equal<Dest>([new Dest.GameDetail(Clave), new Dest.Games()], cambios);
    }

    [Fact]
    public void SwitchToResetsOnlyThatSection()
    {
        var navegador = new Navigator(new Dest.Home());
        navegador.Push(new Dest.Profile(Platform.Psn));
        navegador.SelectSection(Section.Games, () => new Dest.Games());
        navegador.Push(new Dest.GameDetail(Clave));
        navegador.SelectSection(Section.Home, () => new Dest.Home());
        navegador.SwitchTo(new Dest.Home());
        Assert.Equal<Dest>([new Dest.Home()], navegador.StackOf(Section.Home));
        Assert.Equal<Dest>([new Dest.Games(), new Dest.GameDetail(Clave)], navegador.StackOf(Section.Games));
        Assert.False(navegador.CanGoBack);
    }

    [Fact]
    public void SectionsKeepTheirStacks()
    {
        var navegador = new Navigator(new Dest.Home());
        navegador.SelectSection(Section.Games, () => new Dest.Games());
        navegador.Push(new Dest.GameDetail(Clave));
        navegador.SelectSection(Section.Profiles, () => new Dest.Profile(Platform.Psn));
        navegador.SelectSection(Section.Games, () => new Dest.Games());
        Assert.Equal(new Dest.GameDetail(Clave), navegador.Current);
    }

    [Fact]
    public void SelectingCurrentSectionDoesNothing()
    {
        var navegador = new Navigator(new Dest.Home());
        navegador.Push(new Dest.Profile(Platform.Psn));
        Assert.False(navegador.SelectSection(Section.Home, () => new Dest.Home()));
        Assert.Equal(new Dest.Profile(Platform.Psn), navegador.Current);
    }

    [Fact]
    public void LeavingDiscardsLinkFlow()
    {
        var navegador = new Navigator(new Dest.Home());
        navegador.Push(new Dest.LinkPsn());
        navegador.SelectSection(Section.Games, () => new Dest.Games());
        navegador.SelectSection(Section.Home, () => new Dest.Home());
        Assert.Equal(new Dest.Home(), navegador.Current);
    }

    [Fact]
    public void SwitchToDiscardsLinkFlowOfLeftSection()
    {
        var navegador = new Navigator(new Dest.Home());
        navegador.Push(new Dest.LinkPsn());
        navegador.SwitchTo(new Dest.Settings());
        Assert.Equal<Dest>([new Dest.Home()], navegador.StackOf(Section.Home));
        Assert.Equal(new Dest.Settings(), navegador.Current);
    }

    [Fact]
    public void PruneRemovesStaleDestsAndKeepsRoots()
    {
        var navegador = new Navigator(new Dest.Home());
        navegador.Push(new Dest.Profile(Platform.Psn));
        navegador.Push(new Dest.GameDetail(Clave));
        navegador.SelectSection(Section.Profiles, () => new Dest.Profile(Platform.Psn));
        navegador.SelectSection(Section.Games, () => new Dest.Games());
        navegador.Push(new Dest.GameDetail(new GameKey(Platform.Psn, "1")));
        navegador.Prune(destino => destino is Dest.GameDetail { Key.Platform: Platform.Psn }
            or Dest.Profile { Platform: Platform.Psn });
        Assert.Equal(new Dest.Games(), navegador.Current);
        Assert.Equal<Dest>([new Dest.Games()], navegador.StackOf(Section.Games));
        Assert.Equal<Dest>([new Dest.Home(), new Dest.GameDetail(Clave)], navegador.StackOf(Section.Home));
        Assert.Empty(navegador.StackOf(Section.Profiles));
        navegador.SelectSection(Section.Profiles, () => new Dest.Profile(Platform.Steam));
        Assert.Equal(new Dest.Profile(Platform.Steam), navegador.Current);
    }

    [Fact]
    public void PruneKeepsRootOfCurrentSection()
    {
        var navegador = new Navigator(new Dest.Home());
        navegador.SelectSection(Section.Profiles, () => new Dest.Profile(Platform.Psn));
        navegador.Push(new Dest.GameDetail(new GameKey(Platform.Psn, "1")));
        navegador.Prune(destino => destino is Dest.GameDetail { Key.Platform: Platform.Psn }
            or Dest.Profile { Platform: Platform.Psn });
        Assert.Equal<Dest>([new Dest.Profile(Platform.Psn)], navegador.StackOf(Section.Profiles));
        Assert.Equal(Section.Profiles, navegador.Section);
    }

    [Fact]
    public void NullRootKeepsSection()
    {
        var navegador = new Navigator(new Dest.Home());
        Assert.False(navegador.SelectSection(Section.Profiles, () => null));
        Assert.Equal(Section.Home, navegador.Section);
    }

    [Fact]
    public void ResetSectionForgetsStack()
    {
        var navegador = new Navigator(new Dest.Home());
        navegador.SelectSection(Section.Profiles, () => new Dest.Profile(Platform.Psn));
        navegador.SelectSection(Section.Home, () => new Dest.Home());
        navegador.ResetSection(Section.Profiles);
        navegador.SelectSection(Section.Profiles, () => new Dest.Profile(Platform.Steam));
        Assert.Equal(new Dest.Profile(Platform.Steam), navegador.Current);
    }

    [Fact]
    public void PushedProfileBelongsToHome()
    {
        var navegador = new Navigator(new Dest.Home());
        navegador.Push(new Dest.Profile(Platform.Psn));
        Assert.Equal(Section.Home, navegador.Section);
        navegador.Back();
        Assert.Equal(new Dest.Home(), navegador.Current);
    }

    [Fact]
    public void NeighbourProfileClamps()
    {
        Platform[] vinculadas = [Platform.Xbox, Platform.Steam, Platform.Psn];
        Assert.Equal(Platform.Steam, ShellLogic.NeighbourProfile(Platform.Psn, vinculadas, 1));
        Assert.Equal(Platform.Xbox, ShellLogic.NeighbourProfile(Platform.Steam, vinculadas, 1));
        Assert.Null(ShellLogic.NeighbourProfile(Platform.Xbox, vinculadas, 1));
        Assert.Null(ShellLogic.NeighbourProfile(Platform.Psn, vinculadas, -1));
        Assert.Equal(Platform.Psn, ShellLogic.NeighbourProfile(Platform.Steam, vinculadas, -1));
        Assert.Null(ShellLogic.NeighbourProfile(Platform.RetroAchievements, vinculadas, 1));
    }

    [Fact]
    public void HomeAndProfileAreDestinations()
    {
        var navegador = new Navigator(new Dest.Home());
        navegador.Push(new Dest.Profile(Platform.Steam));
        Assert.Equal(new Dest.Profile(Platform.Steam), navegador.Current);
    }

    [Fact]
    public void ReplaceTopDoesNotStack()
    {
        var navegador = new Navigator(new Dest.Home());
        navegador.Push(new Dest.Profile(Platform.Psn));
        navegador.ReplaceTop(new Dest.Profile(Platform.Steam));
        Assert.Equal(new Dest.Profile(Platform.Steam), navegador.Current);
        navegador.Back();
        Assert.Equal(new Dest.Home(), navegador.Current);
        navegador.ReplaceTop(new Dest.Profile(Platform.Xbox));
        Assert.False(navegador.CanGoBack);
    }
}
