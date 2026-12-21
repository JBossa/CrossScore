using Logros.Core.Ffi;
using Xunit;
using static Logros.Presentation.TierLists.TierListTexts;

namespace Logros.Presentation.Tests;

public sealed class TierListTextsTests
{
    [Fact]
    public void SourceLabel_OmitsPlatformWhenAll() =>
        Assert.Equal("Jugados", SourceLabel(new(TierListSourceKind.Played, null)));

    [Fact]
    public void SourceLabel_JoinsPlatform()
    {
        Assert.Equal("Platinos · PlayStation", SourceLabel(new(TierListSourceKind.Platinum, Platform.Psn)));
        Assert.Equal("Completados al 100 % · RetroAchievements",
            SourceLabel(new(TierListSourceKind.Completed, Platform.RetroAchievements)));
    }

    [Fact]
    public void AddGameEmpty_DistinguishesSearchFromEmptyLibrary()
    {
        Assert.Equal("No hay juegos para añadir.", AddGameEmpty("  "));
        Assert.Equal("Ningún juego coincide con tu búsqueda.", AddGameEmpty("Portal"));
    }

    [Fact]
    public void CountLabel_ZeroTotal() => Assert.Equal("Sin juegos todavía", CountLabel(0, 0));

    [Fact]
    public void Labels_UseNameAndCounts()
    {
        Assert.Equal("24 de 31 clasificados", CountLabel(24, 31));
        Assert.Equal("Sin clasificar (7)", UnrankedLabel(7));
        Assert.Equal("¿Eliminar «Favoritos»? No se puede deshacer.", DeleteConfirm("Favoritos"));
    }

    [Fact]
    public void SkippedMessage_Singular() =>
        Assert.Equal("1 juego no está en este dispositivo y se omitió.", SkippedMessage(1));

    [Fact]
    public void SkippedMessage_Plural() =>
        Assert.Equal("3 juegos no están en este dispositivo y se omitieron.", SkippedMessage(3));

    [Fact]
    public void UsesDarkText_ForDefaultPalette()
    {
        foreach (var color in new[] { "#FF7F7F", "#FFBF7F", "#FFDF7F", "#BFFF7F", "#7FBFFF" })
            Assert.True(UsesDarkText(color));
        Assert.False(UsesDarkText("#1E1B2E"));
    }
}
