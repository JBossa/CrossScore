using System.Globalization;
using Logros.Core.Ffi;
using Logros.Presentation.Games;

namespace Logros.Presentation.TierLists;

public static class TierListTexts
{
    public const string Missing = "La tier list ya no existe.";

    public static string AddGameEmpty(string query) => string.IsNullOrWhiteSpace(query)
        ? "No hay juegos para añadir."
        : "Ningún juego coincide con tu búsqueda.";

    public static string SourceLabel(TierListSource s)
    {
        var origen = s.Kind switch
        {
            TierListSourceKind.Played => "Jugados",
            TierListSourceKind.Completed => "Completados al 100 %",
            TierListSourceKind.Platinum => "Platinos",
            TierListSourceKind.Manual => "Solo los que añada a mano",
            _ => throw new ArgumentOutOfRangeException(nameof(s)),
        };
        return s.Platform is null ? origen : $"{origen} · {PlatformLabel(s.Platform)}";
    }

    public static string PlatformLabel(Platform? plataforma) =>
        plataforma is { } p ? BacklogPlatforms.Label(p) : "Todas";

    public static string CountLabel(uint ranked, uint total) =>
        total == 0 ? "Sin juegos todavía" : $"{ranked} de {total} clasificados";

    public static string UnrankedLabel(int n) => $"Sin clasificar ({n})";

    public static string SkippedMessage(uint n) => n == 1
        ? "1 juego no está en este dispositivo y se omitió."
        : $"{n} juegos no están en este dispositivo y se omitieron.";

    public static string DeleteConfirm(string name) => $"¿Eliminar «{name}»? No se puede deshacer.";

    public static bool UsesDarkText(string hexColor)
    {
        // Luma de los canales sRGB normalizados de la paleta #RRGGBB.
        double Canal(int i) => byte.Parse(hexColor.AsSpan(i, 2), NumberStyles.HexNumber, CultureInfo.InvariantCulture) / 255.0;
        return 0.2126 * Canal(1) + 0.7152 * Canal(3) + 0.0722 * Canal(5) > 0.5;
    }
}
