// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/nav/Navigator.kt.
using Logros.Core.Ffi;

namespace Logros.Presentation.Navigation;

public abstract record Dest
{
    private Dest() { }

    public sealed record Home : Dest;
    public sealed record Games : Dest;
    public sealed record HallOfFame : Dest;
    public sealed record Backlog(string? InitialQuery = null) : Dest;
    public sealed record TierLists : Dest;
    public sealed record TierListEditor(long Id) : Dest;
    public sealed record PlatformGames(Platform Platform) : Dest;
    public sealed record Stats : Dest;
    public sealed record Settings : Dest;
    public sealed record Profile(Platform Platform) : Dest;
    public sealed record GameDetail(GameKey Key) : Dest;
    public sealed record LinkRa : Dest;
    public sealed record LinkSteam : Dest;
    public sealed record LinkPsn : Dest;
    public sealed record LinkXbox : Dest;

    public bool IsLink => this is LinkRa or LinkSteam or LinkPsn or LinkXbox;
}
