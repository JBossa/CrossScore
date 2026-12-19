// Rótulos de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/Format.kt,
// apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/sync/SyncTexts.kt,
// apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/shell/Sections.kt,
// apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/settings/SettingsScreen.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/theme/Accent.kt.
using Logros.Core.Ffi;
using Logros.Presentation.Shell;

namespace Logros.Presentation.Common;

public enum ThemeMode { System, Light, Dark }

public enum AccentColor { Morado, Azul, Cian, Verde, Ambar, Rosa, Rojo }

public static class Labels
{
    public static string PlatformLabel(Platform platform) => platform switch
    {
        Platform.Psn => "PSN",
        Platform.Steam => "Steam",
        Platform.RetroAchievements => "RA",
        Platform.Xbox => "Xbox",
        _ => throw new ArgumentOutOfRangeException(nameof(platform)),
    };

    public static string PlatformBadge(Platform p) => p switch
    {
        Platform.Psn => "PS",
        Platform.Steam => "ST",
        Platform.RetroAchievements => "RA",
        Platform.Xbox => "XB",
        _ => throw new ArgumentOutOfRangeException(nameof(p)),
    };

    public static string AwardLabel(RaAwardKind kind) => kind switch
    {
        RaAwardKind.Mastered => "Masterizado",
        RaAwardKind.Completed => "Completado",
        RaAwardKind.BeatenHardcore => "Terminado (hardcore)",
        RaAwardKind.BeatenSoftcore => "Terminado (softcore)",
        _ => throw new ArgumentOutOfRangeException(nameof(kind)),
    };

    public static string SectionLabel(Section s) => s switch
    {
        Section.Home => "Inicio",
        Section.Games => "Juegos",
        Section.HallOfFame => "Vitrina",
        Section.Backlog => "Backlog",
        Section.TierLists => "Tier lists",
        Section.Stats => "Estadísticas",
        Section.Profiles => "Perfiles",
        Section.Settings => "Ajustes",
        _ => throw new ArgumentOutOfRangeException(nameof(s)),
    };

    public static string SyncIntervalLabel(SyncInterval interval) => interval switch
    {
        SyncInterval.Minutes30 => "30 min",
        SyncInterval.Hours1 => "1 h",
        SyncInterval.Hours2 => "2 h",
        SyncInterval.Hours6 => "6 h",
        SyncInterval.Hours12 => "12 h",
        SyncInterval.Manual => "Manual",
        _ => throw new ArgumentOutOfRangeException(nameof(interval)),
    };

    public static string ThemeModeLabel(ThemeMode m) => m switch
    {
        ThemeMode.System => "Sistema",
        ThemeMode.Light => "Claro",
        ThemeMode.Dark => "Oscuro",
        _ => throw new ArgumentOutOfRangeException(nameof(m)),
    };

    public static (string Label, uint Fill, uint Bright) Accent(AccentColor color) => color switch
    {
        AccentColor.Morado => ("Morado", 0xFF7C3AED, 0xFFA78BFA),
        AccentColor.Azul => ("Azul", 0xFF2563EB, 0xFF60A5FA),
        AccentColor.Cian => ("Cian", 0xFF0E7490, 0xFF22D3EE),
        AccentColor.Verde => ("Verde", 0xFF15803D, 0xFF4ADE80),
        AccentColor.Ambar => ("Ámbar", 0xFFB45309, 0xFFFBBF24),
        AccentColor.Rosa => ("Rosa", 0xFFBE185D, 0xFFF472B6),
        AccentColor.Rojo => ("Rojo", 0xFFB91C1C, 0xFFF87171),
        _ => throw new ArgumentOutOfRangeException(nameof(color)),
    };
}
