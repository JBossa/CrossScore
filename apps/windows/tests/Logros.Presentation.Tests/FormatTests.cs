// Puerto de apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/games/FormatTest.kt
using System.Globalization;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Sync;
using Xunit;
using static Logros.Presentation.Common.Format;

namespace Logros.Presentation.Tests;

public class FormatTests
{
    private static readonly TimeZoneInfo Utc = TimeZoneInfo.Utc;
    private static readonly long PrimerDesbloqueo = Instante("2026-07-26T10:00:00Z");
    private const long Día = 86_400_000;

    [Fact]
    public void UnlockTimeFormats()
    {
        Assert.Equal("17/8/2026 · 12:38 p. m.", FormatUnlockTime(Instante("2026-08-17T12:38:00Z"), Utc));
        Assert.Equal("17/8/2026 · 4:48 a. m.", FormatUnlockTime(Instante("2026-08-17T04:48:00Z"), Utc));
        Assert.Equal("1/1/2026 · 12:05 a. m.", FormatUnlockTime(Instante("2026-01-01T00:05:00Z"), Utc));
        Assert.Equal("Fecha desconocida", FormatUnlockTime(Instants.UnknownUnlockTimeMs, Utc));
    }

    [Fact]
    public void DateFormats()
    {
        Assert.Equal("26/7/2026", FormatDate(PrimerDesbloqueo, Utc));
        Assert.Equal("Fecha desconocida", FormatDate(Instants.UnknownUnlockTimeMs, Utc));
    }

    [Fact]
    public void RarityLabels()
    {
        Assert.Equal("4,1% · Ultra raro", RarityLabel(4.1));
        Assert.Equal("52,8% · Común", RarityLabel(52.83));
        Assert.Equal("50,0% · Común", RarityLabel(50.0));
        Assert.Equal("—", RarityLabel(null));
    }

    [Fact]
    public void Thousands()
    {
        Assert.Equal("18.611", FormatThousands(18611));
        Assert.Equal("999", FormatThousands(999));
        Assert.Equal("1.234.567", FormatThousands(1234567));
    }

    [Fact]
    public void PointsLabels()
    {
        Assert.Equal("10/30 G", PointsLabel(Platform.Xbox, new Progress(10, 30)));
        Assert.Equal("1.200/4.000 pts", PointsLabel(Platform.RetroAchievements, new Progress(1200, 4000)));
        Assert.Null(PointsLabel(Platform.Steam, new Progress(1, 2)));
    }

    [Fact]
    public void Badges()
    {
        Assert.Equal("PS", Labels.PlatformBadge(Platform.Psn));
        Assert.Equal("ST", Labels.PlatformBadge(Platform.Steam));
        Assert.Equal("RA", Labels.PlatformBadge(Platform.RetroAchievements));
        Assert.Equal("XB", Labels.PlatformBadge(Platform.Xbox));
    }

    [Fact]
    public void CompletionPrefersPlatinum()
    {
        var completado = Assert.IsType<Completion>(Completion(new Progress(10, 10),
            Instante("2026-08-17T12:00:00Z"), null, PrimerDesbloqueo, Instante("2026-08-18T12:00:00Z")));
        Assert.Equal(CompletionKind.Platinum, completado.Kind);
        Assert.Equal("Platino en 3 semanas, 1 día", CompletionText(completado));
    }

    [Fact]
    public void CompletionFullWithoutPlatinum()
    {
        var último = Instante("2026-07-27T12:00:00Z");
        var completado = Assert.IsType<Completion>(Completion(new Progress(10, 10), null, null, PrimerDesbloqueo, último));
        Assert.Equal(CompletionKind.Full, completado.Kind);
        Assert.Equal("100% base en 1 día, 2 horas", CompletionText(completado));
        Assert.Null(Completion(new Progress(9, 10), null, null, PrimerDesbloqueo, último));
        Assert.Null(Completion(new Progress(0, 0), null, null, PrimerDesbloqueo, último));
    }

    [Fact]
    public void CompletionRaBeatenIsNull()
    {
        var premio = new RaGameAward(RaAwardKind.BeatenHardcore, Instante("2026-08-01T00:00:00Z"));
        Assert.Null(Completion(new Progress(10, 10), null, premio, PrimerDesbloqueo, Instante("2026-08-02T00:00:00Z")));
    }

    [Fact]
    public void CompletionRaMastered()
    {
        var fecha = Instante("2026-07-28T10:00:00Z");
        var masterizado = Assert.IsType<Completion>(Completion(new Progress(5, 10), null,
            new RaGameAward(RaAwardKind.Mastered, fecha), PrimerDesbloqueo, null));
        Assert.Equal(CompletionKind.RaMastered, masterizado.Kind);
        Assert.Equal("Masterizado en 2 días", CompletionText(masterizado));
        var completado = Assert.IsType<Completion>(Completion(new Progress(5, 10), null,
            new RaGameAward(RaAwardKind.Completed, fecha), PrimerDesbloqueo, null));
        Assert.Equal("Completado en 2 días", CompletionText(completado));
    }

    [Fact]
    public void CompletionNullWithoutKnownFirstUnlock()
    {
        Assert.Null(Completion(new Progress(10, 10), Instante("2026-08-17T12:00:00Z"), null, null, null));
    }

    [Fact]
    public void CompletionNullWhenDoneBeforeFirst()
    {
        Assert.Null(Completion(new Progress(10, 10), Instante("2026-07-01T12:00:00Z"), null, PrimerDesbloqueo, null));
    }

    [Fact]
    public void Reanimal_PlatinoYDlcCompletos_MuestraCompletado()
    {
        var platino = PrimerDesbloqueo + 10 * Día;
        var último = PrimerDesbloqueo + 20 * Día;
        var textos = Completions(Platform.Psn, new(10, 10), new(2, 2), platino, null, PrimerDesbloqueo, platino, último);

        Assert.Equal("Completado en 2 semanas, 6 días", textos.Row);
        Assert.Equal(textos.Row, textos.Primary);
        Assert.Equal("Platino en 1 semana, 3 días", textos.Secondary);
    }

    [Fact]
    public void Sekiro_PlatinoSinDlc_MuestraPlatino()
    {
        var platino = PrimerDesbloqueo + 10 * Día;
        var textos = Completions(Platform.Psn, new(10, 10), new(0, 0), platino, null, PrimerDesbloqueo, platino, platino);

        Assert.Equal("Platino en 1 semana, 3 días", textos.Row);
        Assert.Equal(textos.Row, textos.Primary);
        Assert.Null(textos.Secondary);
    }

    [Fact]
    public void LittleMisfortune_SinPlatinoCompleto_MuestraCompletado()
    {
        var último = PrimerDesbloqueo + 10 * Día;
        var textos = Completions(Platform.Steam, new(15, 15), new(0, 0), null, null, PrimerDesbloqueo, último, último);

        Assert.Equal("Completado en 1 semana, 3 días", textos.Row);
        Assert.Equal(textos.Row, textos.Primary);
        Assert.Null(textos.Secondary);
    }

    [Fact]
    public void BaseCompletaDlcPendiente_SinPlatino_SoloFicha()
    {
        var últimaBase = PrimerDesbloqueo + 10 * Día;
        var último = PrimerDesbloqueo + 20 * Día;
        var textos = Completions(Platform.Xbox, new(10, 10), new(1, 2), null, null, PrimerDesbloqueo, últimaBase, último);

        Assert.Null(textos.Row);
        Assert.Equal("100% base en 1 semana, 3 días", textos.Primary);
        Assert.Null(textos.Secondary);
    }

    [Fact]
    public void PlatinoConDlcPendiente_MuestraPlatino()
    {
        var platino = PrimerDesbloqueo + 10 * Día;
        var último = PrimerDesbloqueo + 20 * Día;
        var textos = Completions(Platform.Psn, new(10, 10), new(1, 2), platino, null, PrimerDesbloqueo, platino, último);

        Assert.Equal("Platino en 1 semana, 3 días", textos.Row);
        Assert.Equal(textos.Row, textos.Primary);
        Assert.Null(textos.Secondary);
    }

    [Fact]
    public void Ra_NoUsaCompletadoTotal()
    {
        var premio = new RaGameAward(RaAwardKind.Mastered, PrimerDesbloqueo + 10 * Día);
        var último = PrimerDesbloqueo + 20 * Día;
        var textos = Completions(Platform.RetroAchievements, new(10, 10), new(2, 2), null, premio,
            PrimerDesbloqueo, premio.AtMs, último);

        Assert.Equal("Masterizado en 1 semana, 3 días", textos.Row);
        Assert.Equal(textos.Row, textos.Primary);
        Assert.Null(textos.Secondary);
    }

    [Fact]
    public void FechasDesconocidas_SinTexto()
    {
        var último = PrimerDesbloqueo + 10 * Día;
        var textos = Completions(Platform.Psn, new(10, 10), new(2, 2), último, null, null, último, último);

        Assert.Null(textos.Row);
        Assert.Null(textos.Primary);
        Assert.Null(textos.Secondary);
    }

    [Fact]
    public void CompletadoTotalRequiereBaseCompletaYFechasVálidas()
    {
        var primero = PrimerDesbloqueo;
        var último = primero + Día;
        Assert.Null(FullCompletion(Platform.Steam, new(0, 0), new(2, 2), null, primero, último));
        Assert.Null(FullCompletion(Platform.Steam, new(9, 10), new(2, 2), null, primero, último));
        Assert.Null(FullCompletion(Platform.Steam, new(10, 10), new(2, 2), null, primero, null));
        Assert.Null(FullCompletion(Platform.Steam, new(10, 10), new(2, 2), null, último, primero));
        Assert.Equal(new Completion(CompletionKind.All, primero, primero),
            FullCompletion(Platform.Steam, new(1, 1), new(0, 0), null, primero, primero));
    }

    [Theory]
    [InlineData(null, null)]
    [InlineData(-1, null)]
    [InlineData(0, null)]
    [InlineData(1, "1 min jugados")]
    [InlineData(2, "2 min jugados")]
    [InlineData(59, "59 min jugados")]
    [InlineData(60, "1,0 h jugadas")]
    [InlineData(2538, "42,3 h jugadas")]
    public void PlaytimeText(int? minutos, string? esperado) => Assert.Equal(esperado, Format.PlaytimeText(minutos));

    [Fact]
    public void Formats_do_not_depend_on_current_culture()
    {
        var original = CultureInfo.CurrentCulture;
        try
        {
            CultureInfo.CurrentCulture = CultureInfo.GetCultureInfo("es-CO");
            var esperado = Formatos();
            Assert.Equal(["1.234", "12,5", "3/1/2026", "12,5% · Raro", "3 ene 26", "13%", "0%"], esperado);
            foreach (var cultura in new[] { "de-DE", "en-US" })
            {
                CultureInfo.CurrentCulture = CultureInfo.GetCultureInfo(cultura);
                Assert.Equal(esperado, Formatos());
            }
        }
        finally
        {
            CultureInfo.CurrentCulture = original;
        }

        static string[] Formatos()
        {
            var fecha = Instante("2026-01-03T00:00:00Z");
            return [FormatThousands(1234), FormatOneDecimal(12.5), FormatDate(fecha, Utc),
                RarityLabel(12.5), FormatAxisDate(fecha, Utc, includeYear: true),
                SyncTexts.PercentLabel(12.5), SyncTexts.PercentLabel(Math.BitDecrement(0.5))];
        }
    }

    private static long Instante(string iso) =>
        DateTimeOffset.Parse(iso, CultureInfo.InvariantCulture).ToUnixTimeMilliseconds();
}
