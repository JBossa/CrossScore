// Puerto de apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/games/GameDetailLogicTest.kt
using System.Globalization;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Xunit;
using static Logros.Presentation.Games.GameDetailLogic;

namespace Logros.Presentation.Tests;

public class GameDetailLogicTests
{
    private static readonly GameKey Psn = new(Platform.Psn, "NPWR1");
    private static readonly Achievement Platino = Logro(Psn, "plat", "base", 0, Tier.Platinum, 4.1);
    private static readonly Achievement Oro = Logro(Psn, "gold", "base", 1, Tier.Gold, 30);
    private static readonly Achievement Plata = Logro(Psn, "silver", "base", 2, Tier.Silver, 60, oculto: true);
    private static readonly Achievement Bronce = Logro(Psn, "bronze", "base", 3, Tier.Bronze, null);
    private static readonly Achievement Dlc1 = Logro(Psn, "dlc1", "001", 4, Tier.Gold, 2);
    private static readonly Achievement Dlc2 = Logro(Psn, "dlc2", "001", 5, Tier.Bronze, 50);
    private static readonly long FechaPlatino = Instante("2026-08-17T12:38:00Z");
    private static readonly long FechaOro = Instante("2026-08-01T10:00:00Z");
    private static readonly long FechaDlc = Instante("2026-07-26T10:00:00Z");

    [Fact]
    public void TabsBaseFirstWithProgress()
    {
        var detalle = Detalle();
        Assert.Equal(["Juego base", "Artorias"], detalle.Tabs.Select(p => p.Title));
        Assert.Equal(new Progress(3, 4), detalle.Tabs[0].Progress);
        Assert.Equal(new Progress(1, 2), detalle.Tabs[1].Progress);
        Assert.Equal(75.0, detalle.Tabs[0].Percent);
        Assert.Equal("75%", detalle.Tabs[0].PercentText);
        Assert.Equal(1, detalle.Tabs[0].Remaining);
        Assert.False(detalle.Tabs[0].IsCompleted);
        Assert.Equal(50.0, detalle.Tabs[1].Percent);
        Assert.Equal("50%", detalle.Tabs[1].PercentText);
        Assert.Equal(1, detalle.Tabs[1].Remaining);
        Assert.False(detalle.Tabs[1].IsCompleted);
        Assert.True(detalle.HasMultipleSubsets);
        Assert.Equal(0, detalle.CompletedSubsetsCount);
    }

    [Fact]
    public void SubsetsKeepIndependentPercentagesAlongsideOverallTotal()
    {
        var dlc2A = Logro(Psn, "dlc2a", "002", 6, Tier.Bronze, 40);
        var dlc2B = Logro(Psn, "dlc2b", "002", 7, Tier.Silver, 20);
        var datos = new GameDetailData(new Game(Psn, "Mafia", "cover", null, "PS5", null, null), "JBossa100", null, true,
            [
                new AchievementGroup(Psn, "base", "Base", true),
                new AchievementGroup(Psn, "001", "Modo Libre", false),
                new AchievementGroup(Psn, "002", "Hombre de honor", false),
            ],
            [Platino, Oro, Plata, Bronce, Dlc1, Dlc2, dlc2A, dlc2B],
            [
                Desbloqueo(Platino, FechaPlatino), Desbloqueo(Oro, FechaOro), Desbloqueo(Bronce, FechaOro),
                Desbloqueo(Dlc1, FechaDlc), Desbloqueo(Dlc2, FechaDlc),
            ], null, []);

        var detalle = Detalle(datos, new(Tab: 1));
        Assert.Equal(new Progress(5, 8), detalle.Header.Total);
        Assert.Equal(62.5, detalle.Header.Percent);
        Assert.False(detalle.Header.IsCompleted);
        Assert.True(detalle.HasMultipleSubsets);
        Assert.Equal(1, detalle.CompletedSubsetsCount);
        Assert.Equal(detalle.Tabs[1], detalle.SelectedTabInfo);

        Assert.Equal("75%", detalle.Tabs[0].PercentText);
        Assert.False(detalle.Tabs[0].IsCompleted);
        Assert.Equal(1, detalle.Tabs[0].Remaining);

        Assert.Equal(100.0, detalle.Tabs[1].Percent);
        Assert.Equal("100%", detalle.Tabs[1].PercentText);
        Assert.True(detalle.Tabs[1].IsCompleted);
        Assert.Equal(0, detalle.Tabs[1].Remaining);

        Assert.Equal(0.0, detalle.Tabs[2].Percent);
        Assert.Equal("0%", detalle.Tabs[2].PercentText);
        Assert.False(detalle.Tabs[2].IsCompleted);
        Assert.Equal(2, detalle.Tabs[2].Remaining);
    }

    [Fact]
    public void SubsetPercentEdgeCasesHandleSingleEmptyAndAlmostComplete()
    {
        var logros = Enumerable.Range(0, 200)
            .Select(i => Logro(Psn, $"a{i}", "base", i, Tier.Bronze, 50))
            .ToArray();
        var desbloqueos = logros.Take(199).Select(logro => Desbloqueo(logro, FechaOro)).ToArray();
        var datos = new GameDetailData(new Game(Psn, "Largo", null, null, "PS5", null, null), "JBossa100", null, true,
            [new AchievementGroup(Psn, "base", "Base", true), new AchievementGroup(Psn, "vacío", "Vacío", false)],
            logros, desbloqueos, null, []);

        var detalle = Detalle(datos);
        Assert.Equal("99%", detalle.Tabs[0].PercentText);
        Assert.False(detalle.Tabs[0].IsCompleted);
        Assert.Equal(1, detalle.Tabs[0].Remaining);

        Assert.Null(detalle.Tabs[1].Percent);
        Assert.Equal("—", detalle.Tabs[1].PercentText);
        Assert.False(detalle.Tabs[1].IsCompleted);
        Assert.Equal(0, detalle.Tabs[1].Remaining);

        var soloBase = Detalle(datos with { Groups = [new AchievementGroup(Psn, "base", "Base", true)] });
        Assert.False(soloBase.HasMultipleSubsets);
    }

    [Fact]
    public void DateSortPutsUnknownAfterDatedAndLockedLast()
    {
        Assert.Equal(["plat", "gold", "bronze", "silver"], Ids(Detalle()));
    }

    [Fact]
    public void RaritySortPutsUnknownLast()
    {
        Assert.Equal(["plat", "gold", "silver", "bronze"], Ids(Detalle(opciones: new(Sort: AchievementSort.Rarity))));
    }

    [Fact]
    public void TypeSortOrdersTiers()
    {
        var sinTipo = Logro(Psn, "none", "base", 4, null, null);
        var oro2 = Logro(Psn, "gold2", "base", 5, Tier.Gold, 10, puntos: 90);
        var oro3 = Logro(Psn, "gold3", "base", 6, Tier.Gold, 10, puntos: 15);
        var datos = DatosPsn([sinTipo, Bronce, oro3, Plata, oro2, Oro, Platino], []);
        Assert.Equal(["plat", "gold2", "gold3", "gold", "silver", "bronze", "none"],
            Ids(Detalle(datos, new(Sort: AchievementSort.Type))));
    }

    [Fact]
    public void SortNextCycles()
    {
        Assert.Equal(AchievementSort.Rarity, AchievementSort.Date.Next());
        Assert.Equal(AchievementSort.Type, AchievementSort.Rarity.Next());
        Assert.Equal(AchievementSort.Date, AchievementSort.Type.Next());
    }

    [Fact]
    public void HideEarnedLeavesOnlyLocked()
    {
        var pendientes = Detalle(opciones: new(HideEarned: true));
        Assert.True(pendientes.CanFilterPending);
        Assert.Equal(["silver"], Ids(pendientes));
        var ganados = DatosPsn(desbloqueos:
        [
            Desbloqueo(Platino, FechaPlatino), Desbloqueo(Oro, FechaOro),
            Desbloqueo(Plata, FechaOro), Desbloqueo(Bronce, FechaOro),
        ]);
        var completo = Detalle(ganados, new(HideEarned: true));
        Assert.False(completo.CanFilterPending);
        Assert.False(completo.HideEarned);
        Assert.Equal(4, completo.Rows.Count);

        var dlc = Detalle(ganados, new(Tab: 1, HideEarned: true));
        Assert.True(dlc.CanFilterPending);
        Assert.True(dlc.HideEarned);
    }

    [Fact]
    public void HiddenLockedIsMaskedUntilRevealed()
    {
        var oculto = Assert.Single(Detalle().Rows, fila => fila.Key == Plata.Key);
        Assert.True(oculto.Masked);
        Assert.Equal("Logro oculto", oculto.Name);
        Assert.Equal("Pulsa Enter para revelarlo", oculto.Description);

        var revelado = Assert.Single(Detalle(opciones: new(Revealed: new HashSet<AchievementKey> { Plata.Key })).Rows,
            fila => fila.Key == Plata.Key);
        Assert.False(revelado.Masked);
        Assert.Equal("name-silver", revelado.Name);
        Assert.Equal("desc-silver", revelado.Description);
    }

    [Fact]
    public void EarnedHiddenIsNeverMasked()
    {
        var datos = DatosPsn(desbloqueos: [Desbloqueo(Plata, FechaOro)]);
        var fila = Assert.Single(Detalle(datos).Rows, fila => fila.Key == Plata.Key);
        Assert.False(fila.Masked);
        Assert.Equal("name-silver", fila.Name);
    }

    [Fact]
    public void RarestEarnedLooksAtAllTabs()
    {
        var raro = Assert.IsType<AchievementRowUi>(Detalle().RarestEarned);
        Assert.Equal("dlc1", raro.Key.ExternalId);
        Assert.Equal("2,0% · Ultra raro", raro.RarityText);
        Assert.Null(Detalle(DatosPsn(desbloqueos: [])).RarestEarned);
    }

    [Fact]
    public void ChartSkipsUnknownDates()
    {
        var gráfica = Detalle().Chart;
        Assert.Equal([FechaDlc, FechaOro, FechaPlatino], gráfica.Select(p => p.AtMs));
        Assert.Equal([1, 2, 3], gráfica.Select(p => p.Cumulative));
    }

    [Fact]
    public void HeaderShowsPlatinumDates()
    {
        var cabecera = Detalle().Header;
        Assert.Equal("Platino en 3 semanas, 1 día", cabecera.CompletionText);
        Assert.Equal("Primer trofeo 26/7/2026 · 10:00 a. m. · Platino 17/8/2026 · 12:38 p. m.", cabecera.DatesText);
        Assert.Equal(Rank.B, cabecera.Rank);
        Assert.Equal(new Progress(3, 4), cabecera.Base);
        Assert.Equal("PS4 · JBossa100", cabecera.Subtitle);
        Assert.Equal([new TierCount(Tier.Platinum, 1), new TierCount(Tier.Gold, 2), new TierCount(Tier.Bronze, 1)],
            cabecera.EarnedByTier);
        Assert.Null(cabecera.PointsText);
    }

    [Fact]
    public void HeaderCarriesArt()
    {
        var datos = DatosPsn();
        datos = datos with { Game = datos.Game with { CoverUrl = "portada nativa" } };
        var cabecera = BuildDetailUi(datos, new DetailOptions(), TimeZoneInfo.Utc, new GameArt(1, "h", "l", "p", "t")).Header;
        Assert.Equal("h", cabecera.HeroUrl);
        Assert.Equal("l", cabecera.LogoUrl);
        Assert.Equal("portada nativa", cabecera.CoverUrl);
        Assert.Equal("t", cabecera.CoverArtUrl);
        Assert.Equal(100.0 * 4 / 6, cabecera.Percent);
        var sinArte = Detalle().Header;
        Assert.Null(sinArte.HeroUrl);
        Assert.Null(sinArte.LogoUrl);
        Assert.Null(sinArte.CoverArtUrl);
    }

    [Fact]
    public void PlatinumAndBaseCompletionKeepPendingSubsetsInTheTotal()
    {
        var datos = DatosPsn(desbloqueos:
        [
            Desbloqueo(Platino, FechaPlatino), Desbloqueo(Oro, FechaOro),
            Desbloqueo(Plata, FechaOro), Desbloqueo(Bronce, FechaOro), Desbloqueo(Dlc1, FechaDlc),
        ]);
        var cabecera = Detalle(datos).Header;
        Assert.Equal("Platino", cabecera.Milestone?.Label);
        Assert.Equal(new Progress(4, 4), cabecera.Base);
        Assert.Equal(new Progress(5, 6), cabecera.Total);
        Assert.Equal(100.0 * 5 / 6, cabecera.Percent);
    }

    [Fact]
    public void CabeceraConDlcCompletoUsaLaÚltimaFechaConocidaDeCualquierGrupo()
    {
        var fechaInicial = Instante("2026-08-01T10:00:00Z");
        var fechaPlatino = Instante("2026-08-11T10:00:00Z");
        var fechaFinal = Instante("2026-08-21T10:00:00Z");
        var datos = DatosPsn(desbloqueos:
        [
            Desbloqueo(Oro, fechaInicial), Desbloqueo(Plata, fechaInicial),
            Desbloqueo(Platino, fechaPlatino), Desbloqueo(Bronce, fechaPlatino),
            Desbloqueo(Dlc1, fechaFinal), Desbloqueo(Dlc2, Instants.UnknownUnlockTimeMs),
        ]);

        var cabecera = Detalle(datos).Header;
        Assert.True(cabecera.IsCompleted);
        Assert.Equal("Completado en 2 semanas, 6 días", cabecera.CompletionText);
        Assert.Equal("Platino en 1 semana, 3 días", cabecera.SecondaryCompletionText);
        Assert.Equal(new DetailCompletionDuration(CompletionKind.All, "Completado", "2 semanas, 6 días"), cabecera.CompletionDuration);
        Assert.Equal(new DetailCompletionDuration(CompletionKind.Platinum, "Platino", "1 semana, 3 días"), cabecera.SecondaryCompletionDuration);
        Assert.Equal(new DetailMilestone("Completado", "21/8/2026 · 10:00 a. m."), cabecera.Milestone);
        Assert.Equal("Primer trofeo 1/8/2026 · 10:00 a. m. · Completado 21/8/2026 · 10:00 a. m.", cabecera.DatesText);
    }

    [Fact]
    public void CabeceraConPlatinoSinFechaConservaElTextoDeRespaldo()
    {
        var datos = DatosPsn(desbloqueos: [Desbloqueo(Platino, Instants.UnknownUnlockTimeMs)]);
        var cabecera = Detalle(datos).Header;

        Assert.Equal("Platino obtenido", cabecera.CompletionText);
        Assert.Null(cabecera.SecondaryCompletionText);
        Assert.Null(cabecera.CompletionDuration);
        Assert.Null(cabecera.SecondaryCompletionDuration);
    }

    [Theory]
    [InlineData(null, null)]
    [InlineData(-1, null)]
    [InlineData(0, null)]
    [InlineData(1, "1 min")]
    [InlineData(2, "2 min")]
    [InlineData(59, "59 min")]
    [InlineData(60, "1,0 h")]
    [InlineData(2538, "42,3 h")]
    public void CabeceraMuestraSoloTiempoDeJuegoPositivo(int? minutos, string? esperado)
    {
        var datos = DatosPsn();
        var cabecera = Detalle(datos with { Game = datos.Game with { PlaytimeMinutes = minutos } }).Header;

        Assert.Equal(esperado, cabecera.PlaytimeText);
    }

    [Fact]
    public void HeaderWithFirstUnlockButNoCompletion()
    {
        var cabecera = Detalle(DatosPsn(desbloqueos: [Desbloqueo(Dlc1, FechaDlc)])).Header;
        Assert.Null(cabecera.CompletionText);
        Assert.Equal("Primer trofeo 26/7/2026 · 10:00 a. m.", cabecera.DatesText);
        Assert.Null(Detalle(DatosPsn(desbloqueos: [])).Header.DatesText);
    }

    [Fact]
    public void RaHardcoreFlag()
    {
        var ra = new GameKey(Platform.RetroAchievements, "1");
        var a = Logro(ra, "a", "base", 0, null, 10, puntos: 10);
        var b = Logro(ra, "b", "base", 1, null, 10, puntos: 5);
        var datos = new GameDetailData(new Game(ra, "Sonic", null, null, null, null, null), null, null, true,
            [new AchievementGroup(ra, "base", "Base", true)], [a, b],
            [Desbloqueo(a, FechaOro, FechaOro), Desbloqueo(b, FechaPlatino)], null, []);
        var detalle = Detalle(datos);
        var filaA = Assert.Single(detalle.Rows, fila => fila.Key == a.Key);
        Assert.True(filaA.Hardcore);
        Assert.False(Assert.Single(detalle.Rows, fila => fila.Key == b.Key).Hardcore);
        Assert.Equal("10 pts", filaA.PointsText);
        Assert.Equal("15/15 pts", detalle.Header.PointsText);
        Assert.Equal("", detalle.Header.Subtitle);
        Assert.Equal("Primer logro 1/8/2026 · 10:00 a. m. · 100% base 17/8/2026 · 12:38 p. m.", detalle.Header.DatesText);
        Assert.Equal("100% base", detalle.Header.Milestone?.Label);
        Assert.Equal("100% base en 2 semanas, 2 días", detalle.Header.CompletionText);
        Assert.Null(detalle.Header.SecondaryCompletionText);
    }

    [Fact]
    public void RaTabsKeepGroupAwardsIncludingRevisedMastery()
    {
        var ra = new GameKey(Platform.RetroAchievements, "1");
        var b1 = Logro(ra, "b1", "base", 0, null, 10, puntos: 10);
        var s1 = Logro(ra, "s1", "100", 1, null, 10, puntos: 5);
        var s2 = Logro(ra, "s2", "100", 2, null, 10, puntos: 5);
        var t1 = Logro(ra, "t1", "200", 3, null, 10, puntos: 5);
        var u1 = Logro(ra, "u1", "300", 4, null, 10, puntos: 5);
        var premioBase = new RaGameAward(RaAwardKind.Mastered, FechaOro);
        var premioRevisado = new RaGameAward(RaAwardKind.Mastered, FechaPlatino);
        var premioCompletado = new RaGameAward(RaAwardKind.Completed, FechaPlatino);
        var datos = new GameDetailData(new Game(ra, "Sonic", null, null, null, null, null), null, premioBase, true,
            [
                new AchievementGroup(ra, "base", "Base", true),
                new AchievementGroup(ra, "100", "Bonus", false),
                new AchievementGroup(ra, "200", "Desafíos", false),
                new AchievementGroup(ra, "300", "Sin premio", false),
            ],
            [b1, s1, s2, t1, u1],
            [Desbloqueo(b1, FechaOro, FechaOro), Desbloqueo(s1, FechaOro, FechaOro), Desbloqueo(t1, FechaOro)],
            null,
            [new GroupRaAward("100", premioRevisado), new GroupRaAward("200", premioCompletado)]);

        var detalle = Detalle(datos);
        var pestañas = detalle.Tabs;

        Assert.True(detalle.Header.IsCompleted);
        Assert.Equal(premioBase, pestañas[0].RaAward);
        Assert.True(pestañas[0].IsCompleted);
        // Revisado tras masterizarlo (1/2): el premio lo mantiene completado.
        Assert.Equal(premioRevisado, pestañas[1].RaAward);
        Assert.Equal(new Progress(1, 2), pestañas[1].Progress);
        Assert.True(pestañas[1].IsCompleted);
        Assert.Equal(premioCompletado, pestañas[2].RaAward);
        Assert.True(pestañas[2].IsCompleted);
        Assert.Null(pestañas[3].RaAward);
        Assert.False(pestañas[3].IsCompleted);
        Assert.Equal(3, detalle.CompletedSubsetsCount);
    }

    [Fact]
    public void DetailTabCompletedByProgressOrRaAward()
    {
        Assert.True(new DetailTab("g", "t", new Progress(2, 2)).IsCompleted);
        Assert.False(new DetailTab("g", "t", new Progress(1, 2)).IsCompleted);
        Assert.False(new DetailTab("g", "t", new Progress(0, 0)).IsCompleted);
        Assert.True(new DetailTab("g", "t", new Progress(1, 2), RaAward: new(RaAwardKind.Mastered, 1)).IsCompleted);
        Assert.False(new DetailTab("g", "t", new Progress(1, 2), RaAward: new(RaAwardKind.BeatenSoftcore, 1)).IsCompleted);
    }

    [Theory]
    [InlineData(Platform.Steam)]
    [InlineData(Platform.Xbox)]
    public void CabeceraSinDlcNiPlatinoMuestraHitoCompletado(Platform plataforma)
    {
        var juego = new GameKey(plataforma, "1");
        var a = Logro(juego, "a", "base", 0, null, null);
        var b = Logro(juego, "b", "base", 1, null, null);
        var datos = new GameDetailData(new Game(juego, "Juego completo", null, null, null, null, null),
            null, null, true, [new AchievementGroup(juego, "base", "Base", true)], [a, b],
            [Desbloqueo(a, FechaOro), Desbloqueo(b, FechaPlatino)], null, []);

        var cabecera = Detalle(datos).Header;
        Assert.Equal("Completado en 2 semanas, 2 días", cabecera.CompletionText);
        Assert.Equal(new DetailCompletionDuration(CompletionKind.All, "Completado", "2 semanas, 2 días"), cabecera.CompletionDuration);
        Assert.Null(cabecera.SecondaryCompletionDuration);
        Assert.Equal(new DetailMilestone("Completado", "17/8/2026 · 12:38 p. m."), cabecera.Milestone);
        Assert.Equal("Primer logro 1/8/2026 · 10:00 a. m. · Completado 17/8/2026 · 12:38 p. m.", cabecera.DatesText);
    }

    [Fact]
    public void XboxPointsAndNoRarity()
    {
        var xbox = new GameKey(Platform.Xbox, "1");
        var a = Logro(xbox, "a", "base", 0, null, null, puntos: 10);
        var datos = new GameDetailData(new Game(xbox, "Halo", null, null, null, FechaOro, null), "me", null, true,
            [new AchievementGroup(xbox, "base", "Base", true)], [a], [], null, []);
        var detalle = Detalle(datos);
        var fila = Assert.Single(detalle.Rows);
        Assert.Equal("—", fila.RarityText);
        Assert.Equal("10 G", fila.PointsText);
        Assert.Null(fila.TimeText);
        Assert.Equal("0/10 G", detalle.Header.PointsText);
        Assert.Equal("me", detalle.Header.Subtitle);
        Assert.Equal("1/8/2026 · 10:00 a. m.", detalle.Header.LastPlayedText);
        Assert.Null(detalle.Header.PlaytimeText);
    }

    [Fact]
    public void WithoutDetailHasNoTabs()
    {
        var detalle = Detalle(DatosPsn([], [], false), new(Tab: 3));
        Assert.False(detalle.HasDetail);
        Assert.Empty(detalle.Tabs);
        Assert.Empty(detalle.Rows);
        Assert.Equal(0, detalle.SelectedTab);
    }

    [Fact]
    public void WithoutDetailHeaderUsesSummaryCounts()
    {
        var datos = DatosPsn([], [], false);
        var cabecera = Detalle(datos with { Summary = new Progress(4, 10) }).Header;
        Assert.Equal(new Progress(4, 10), cabecera.Base);
        Assert.Equal("10", cabecera.TotalText);
        Assert.Equal(Rank.C, cabecera.Rank);
        var sinResumen = Detalle(datos).Header;
        Assert.Equal(new Progress(0, 0), sinResumen.Base);
        Assert.Equal("—", sinResumen.TotalText);
        Assert.Null(sinResumen.Rank);
        Assert.Equal("—", Detalle(datos with { Summary = new Progress(3, 0) }).Header.TotalText);
        Assert.Equal(new Progress(3, 4), Detalle(DatosPsn() with { Summary = new Progress(1, 99) }).Header.Base);
    }

    [Fact]
    public void TabIndexIsClamped()
    {
        Assert.Equal(1, Detalle(opciones: new(Tab: 9)).SelectedTab);
        Assert.Equal(0, Detalle(opciones: new(Tab: -2)).SelectedTab);
        Assert.Equal(["dlc1", "dlc2"], Ids(Detalle(opciones: new(Tab: 1))));
    }

    [Fact]
    public void MetricsSummaryComputesBreakdownsAxesAndHiddenState()
    {
        var detalle = Detalle();
        Assert.Equal([Plata.Key], detalle.UnearnedHiddenKeys);
        Assert.False(detalle.AllHiddenRevealed);
        Assert.True(Detalle(opciones: new(Revealed: new HashSet<AchievementKey> { Plata.Key })).AllHiddenRevealed);

        var métricas = detalle.Metrics;
        Assert.Equal(4, métricas.TotalEarned);
        Assert.Equal(6, métricas.TotalAchievements);
        Assert.Equal(3, métricas.DatedUnlocks);
        Assert.Equal(1, métricas.UndatedUnlocks);
        Assert.Equal("26 jul", métricas.ChartStartLabel);
        Assert.Equal("17 ago", métricas.ChartEndLabel);
        Assert.Equal(6, métricas.ChartMaxY);
        Assert.Equal(1, métricas.UnknownRarityEarned);
        Assert.Equal(1, métricas.UnknownRarityTotal);
        Assert.Equal(4, métricas.TierBreakdown.Count);
        Assert.NotEmpty(métricas.RarityBreakdown);
        Assert.NotNull(métricas.PaceText);
    }

    [Fact]
    public void OverviewShowsDatedUnlocksAndMaskedPendingAchievementsAcrossGroups()
    {
        var datos = DatosPsn();
        var detalle = Detalle(datos with { Game = datos.Game with { LastPlayedAtMs = FechaPlatino } },
            new(Tab: 1, Sort: AchievementSort.Rarity, HideEarned: true));

        Assert.Null(detalle.Header.LastPlayedText);
        Assert.Equal([Platino.Key, Oro.Key, Dlc1.Key], detalle.RecentUnlocks.Select(fila => fila.Key));
        Assert.All(detalle.RecentUnlocks, fila => Assert.NotNull(fila.TimeText));
        Assert.Equal([Dlc2.Key, Plata.Key], detalle.PendingPreview.Select(fila => fila.Key));
        var oculto = detalle.PendingPreview[1];
        Assert.True(oculto.Masked);
        Assert.Equal("Logro oculto", oculto.Name);
    }

    [Fact]
    public void SameDayUnlocksPreserveTimeOfDayInMilestonesAndAxes()
    {
        var mañana = Instante("2026-08-01T09:15:00Z");
        var noche = Instante("2026-08-01T21:45:00Z");
        var datos = DatosPsn(desbloqueos: [Desbloqueo(Oro, mañana), Desbloqueo(Dlc1, noche)]);
        var detalle = Detalle(datos);

        Assert.Equal("1/8/2026 · 9:15 a. m.", detalle.Header.FirstUnlockText);
        Assert.Equal("1/8/2026 · 9:45 p. m.", detalle.Metrics.LastUnlockText);
        Assert.NotEqual(detalle.Header.FirstUnlockText, detalle.Metrics.LastUnlockText);
        Assert.Equal("1 ago 9:15 a. m.", detalle.Metrics.ChartStartLabel);
        Assert.Equal("9:45 p. m.", detalle.Metrics.ChartEndLabel);
    }

    [Fact]
    public void PaceTextUsesExactTimestampMilliseconds()
    {
        var inicio = Instante("2026-08-01T00:00:00Z");
        var fin = inicio + 36L * 3_600_000 + 30L * 60_000; // 36 h 30 min = 1,52083 días
        var logros = Enumerable.Range(0, 10).Select(i => Logro(Psn, $"p{i}", "base", i, Tier.Bronze, 50)).ToArray();
        var desbloqueos = logros.Select((l, i) => Desbloqueo(l, i == 0 ? inicio : fin)).ToArray();
        var datos = DatosPsn(logros, desbloqueos);

        Assert.Equal("6,6 / día", Detalle(datos).Metrics.PaceText);
    }

    private static Achievement Logro(GameKey juego, string id, string grupo, int orden, Tier? tipo, double? porcentaje,
        bool oculto = false, int? puntos = null) =>
        new(new AchievementKey(juego, id), grupo, $"name-{id}", $"desc-{id}", null, tipo, puntos, porcentaje, oculto, orden);

    private static Unlock Desbloqueo(Achievement logro, long fecha, long? hardcore = null) =>
        new(logro.Key, fecha, hardcore);

    private static GameDetailData DatosPsn(Achievement[]? logros = null, Unlock[]? desbloqueos = null, bool conDetalle = true) =>
        new(new Game(Psn, "Dark Souls", "cover", null, "PS4", null, null), "JBossa100", null, conDetalle,
            [new AchievementGroup(Psn, "base", "Base", true), new AchievementGroup(Psn, "001", "Artorias", false)],
            logros ?? [Platino, Oro, Plata, Bronce, Dlc1, Dlc2],
            desbloqueos ??
            [
                Desbloqueo(Platino, FechaPlatino), Desbloqueo(Oro, FechaOro),
                Desbloqueo(Bronce, Instants.UnknownUnlockTimeMs), Desbloqueo(Dlc1, FechaDlc),
            ], null, []);

    private static DetailUi Detalle(GameDetailData? datos = null, DetailOptions? opciones = null) =>
        BuildDetailUi(datos ?? DatosPsn(), opciones ?? new DetailOptions(), TimeZoneInfo.Utc);

    private static IEnumerable<string> Ids(DetailUi detalle) => detalle.Rows.Select(fila => fila.Key.ExternalId);

    private static long Instante(string iso) =>
        DateTimeOffset.Parse(iso, CultureInfo.InvariantCulture).ToUnixTimeMilliseconds();
}
