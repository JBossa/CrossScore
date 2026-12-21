// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/shell/SyncStatus.kt,
// apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/shell/Sidebar.kt,
// apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/shell/AppShell.kt,
// apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/shell/Sections.kt,
// apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/nav/Navigator.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/home/HomeLogic.kt.
using Logros.Core.Ffi;
using Logros.Presentation.Sync;
using static System.FormattableString;

namespace Logros.Presentation.Shell;

public enum Section { Home, Games, HallOfFame, Backlog, TierLists, Stats, Profiles, Settings }

public enum SyncDot { Ok, Syncing, Error, Never }

public sealed record SidebarProfile(Platform Platform, string Username, string? AvatarUrl);

public sealed record SidebarSync(string Text, SyncDot Dot);

public static class ShellLogic
{
    public const long NoticeLingerMs = 10_000;
    public const string NeverSyncedText = "Sin sincronizar";

    private static readonly Platform[] OrdenDePerfiles = Enum.GetValues<Platform>();
    private static readonly Section[] OrdenDeSecciones = Enum.GetValues<Section>();

    public static string SyncAgo(long? lastMs, long nowMs)
    {
        if (lastMs is not long fecha)
            return "sin sincronizar";

        var minutos = (nowMs - fecha) / 60_000;
        var horas = minutos / 60;
        var días = horas / 24;
        return minutos switch
        {
            < 1 => "un momento",
            < 60 => Invariant($"{minutos} min"),
            _ when horas < 24 => Invariant($"{horas} h"),
            _ when días == 1 => "1 día",
            _ => Invariant($"{días} días"),
        };
    }

    // El llamador registra cuándo cambió el aviso o terminó la sincronización.
    public static string? ShownNotice(SyncNotice? notice, bool syncing, long changedAtMs, long nowMs) =>
        notice is { } && (notice.IsError || syncing || nowMs - changedAtMs < NoticeLingerMs) ? notice.Text : null;

    public static string? ShellStatus(string? transient, long? lastSyncMs, long nowMs) =>
        transient ?? (lastSyncMs is long fecha ? $"Sincronizado hace {SyncAgo(fecha, nowMs)}" : null);

    public static SyncDot SyncDotOf(bool syncing, bool hasErrors, long? lastSyncMs)
    {
        if (syncing)
            return SyncDot.Syncing;
        if (hasErrors)
            return SyncDot.Error;
        return lastSyncMs.HasValue ? SyncDot.Ok : SyncDot.Never;
    }

    public static IReadOnlyList<SidebarProfile> SidebarProfiles(IReadOnlyList<Account> accounts)
    {
        var perfiles = new List<SidebarProfile>();
        foreach (var plataforma in OrdenDePerfiles)
        {
            if (accounts.FirstOrDefault(cuenta => cuenta.Platform == plataforma) is { } cuenta)
                perfiles.Add(new SidebarProfile(cuenta.Platform, cuenta.Username, cuenta.AvatarUrl));
        }
        return perfiles;
    }

    public static bool CanAddProfile(IReadOnlyList<Platform> linked) =>
        OrdenDePerfiles.Any(plataforma => !linked.Contains(plataforma));

    public static Platform? NeighbourProfile(Platform current, IReadOnlyList<Platform> linked, int step)
    {
        var ordenadas = OrdenDePerfiles.Where(linked.Contains).ToArray();
        var índice = Array.IndexOf(ordenadas, current);
        var vecino = índice + (long)step;
        return índice >= 0 && vecino >= 0 && vecino < ordenadas.Length ? ordenadas[vecino] : null;
    }

    public static Section? StepSection(Section current, IReadOnlySet<Section> enabled, int step)
    {
        if (step == 0)
            return null;

        var dirección = Math.Sign(step);
        for (var i = Array.IndexOf(OrdenDeSecciones, current) + dirección;
            i >= 0 && i < OrdenDeSecciones.Length;
            i += dirección)
        {
            if (enabled.Contains(OrdenDeSecciones[i]))
                return OrdenDeSecciones[i];
        }
        return null;
    }

    public static string SidebarTag(Section s) => $"sidebar-{s.ToString().ToUpperInvariant()}";

    public static string SidebarProfileTag(Platform p) => $"sidebar-profile-{p.ToString().ToUpperInvariant()}";
}
