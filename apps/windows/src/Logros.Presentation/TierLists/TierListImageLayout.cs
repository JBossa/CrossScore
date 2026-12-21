namespace Logros.Presentation.TierLists;

public static class TierListImageLayout
{
    public const int Width = 1200;
    public const int Margin = 36;
    public const int LabelWidth = 152;
    public const int Padding = 12;
    public const int Gap = 8;
    public const int CoverWidth = 88;
    public const int CoverHeight = 132;

    public static int CoversPerRow(int width) =>
        Math.Max(1, (width - 2 * Margin - LabelWidth - 2 * Padding + Gap) / (CoverWidth + Gap));

    public static int TierHeight(int games)
    {
        var columnas = CoversPerRow(Width);
        var líneas = Math.Max(1, (games + columnas - 1) / columnas);
        return 2 * Padding + líneas * (CoverHeight + Gap) - Gap;
    }
}
