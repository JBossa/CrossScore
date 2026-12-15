// Puerto de apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/games/GameListLogicTest.kt
using System.Collections.ObjectModel;
using System.Collections.Specialized;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Xunit;
using static Logros.Presentation.Games.GameListLogic;

namespace Logros.Presentation.Tests;

public class GameListLogicTests
{
    [Fact]
    public void FiltersSplitCompletedInProgressAndNotStarted()
    {
        GameListEntry[] juegos =
        [
            Entrada("done", new Progress(10, 10)),
            Entrada("beaten", new Progress(10, 10), premio: new RaGameAward(RaAwardKind.BeatenSoftcore, 5_000)),
            Entrada("prog", new Progress(3, 10)),
            Entrada("none", new Progress(0, 10)),
            Entrada("dlcOnly", new Progress(0, 10), new Progress(1, 2), 1),
        ];
        IEnumerable<string> Filtrar(GameFilter filtro) => Títulos(ApplyQuery(juegos, new GameListQuery(Filter: filtro)));
        Assert.Equal(["done", "beaten", "prog", "none", "dlcOnly"], Filtrar(GameFilter.All));
        Assert.Equal(["done"], Filtrar(GameFilter.Completed));
        Assert.Equal(["none"], Filtrar(GameFilter.NotStarted));
        Assert.Equal(["beaten", "prog", "dlcOnly"], Filtrar(GameFilter.InProgress));
    }

    [Fact]
    public void ReconcileRowsReplacesOnlyTheRowWhoseContentChanged()
    {
        var a = ToRowUi(Entrada("a", new Progress(3, 10))) with { EarnedByTier = [new(Tier.Gold, 1)] };
        var b = ToRowUi(Entrada("b"));
        ObservableCollection<GameRowUi> filas = [a, b];
        var cambios = new List<NotifyCollectionChangedEventArgs>();
        filas.CollectionChanged += (_, cambio) => cambios.Add(cambio);

        ReconcileRows(filas, [a with { EarnedByTier = [new(Tier.Gold, 1)] }, b with { }]);
        Assert.Empty(cambios);
        Assert.Same(a, filas[0]);

        var actualizado = a with { EarnedByTier = [new(Tier.Gold, 2)] };
        ReconcileRows(filas, [actualizado, b with { }]);

        var reemplazo = Assert.Single(cambios);
        Assert.Equal(NotifyCollectionChangedAction.Replace, reemplazo.Action);
        Assert.Equal(0, reemplazo.NewStartingIndex);
        Assert.Same(actualizado, filas[0]);
        Assert.Same(b, filas[1]);
    }

    [Fact]
    public void ReconcileRowsRemovesMovesAndInsertsByGameKey()
    {
        var a = ToRowUi(Entrada("a"));
        var b = ToRowUi(Entrada("b"));
        var c = ToRowUi(Entrada("c"));
        var nuevo = ToRowUi(Entrada("a", plataforma: Platform.Psn));
        ObservableCollection<GameRowUi> filas = [a, b, c];
        var cambios = new List<NotifyCollectionChangedAction>();
        filas.CollectionChanged += (_, cambio) => cambios.Add(cambio.Action);

        ReconcileRows(filas, [c with { }, nuevo, a with { }]);

        Assert.Equal([NotifyCollectionChangedAction.Remove, NotifyCollectionChangedAction.Move,
            NotifyCollectionChangedAction.Add], cambios);
        Assert.Equal([c.Key, nuevo.Key, a.Key], filas.Select(fila => fila.Key));
        Assert.Same(c, filas[0]);
        Assert.Same(a, filas[2]);
    }

    [Fact]
    public void PercentSortPutsUnknownLast()
    {
        GameListEntry[] juegos =
        [
            Entrada("zero", new Progress(0, 0)), Entrada("b", new Progress(5, 10)),
            Entrada("a", new Progress(5, 10)), Entrada("top", new Progress(9, 10)),
        ];
        Assert.Equal(["top", "a", "b", "zero"], Títulos(ApplyQuery(juegos, new GameListQuery(Sort: GameSort.Percent))));
    }

    [Fact]
    public void HallOfFameUsesAllAchievements()
    {
        var master = new RaGameAward(RaAwardKind.Mastered, 5_000);
        var pendiente = Entrada("Subset pendiente", new(10, 10), new(2, 30), 2, Platform.RetroAchievements, master);
        var todosLosSubsets = pendiente with { Dlc = new(30, 30) };
        var sinExtras = Entrada("Sin extras", new(10, 10));
        var basePendiente = Entrada("Base pendiente", new(4, 10));
        var sinLogros = Entrada("Sin logros", new(0, 0));
        var resumen = Entrada("Resumen RA", new(10, 10), plataforma: Platform.RetroAchievements, premio: master)
            with { HasDetail = false };
        GameListEntry[] juegos = [pendiente, sinExtras, basePendiente, sinLogros, resumen];
        var hall = new GameListQuery { HallOfFame = true };

        Assert.Equal([sinExtras], ApplyQuery(juegos, hall));
        Assert.Equal([todosLosSubsets], ApplyQuery([todosLosSubsets, sinExtras],
            hall with { Platform = Platform.RetroAchievements }));
        Assert.Equal(30.0, ToRowUi(pendiente, useGlobalProgress: true).Percent);
        Assert.False(ToRowUi(pendiente, useGlobalProgress: true).IsCompleted);
        Assert.Null(ToRowUi(resumen, useGlobalProgress: true).Percent);
    }

    [Fact]
    public void AlphaSortIgnoresCase()
    {
        GameListEntry[] juegos = [Entrada("beta"), Entrada("Alfa"), Entrada("charlie")];
        Assert.Equal(["Alfa", "beta", "charlie"], Títulos(ApplyQuery(juegos, new GameListQuery(Sort: GameSort.Alpha))));
    }

    [Theory]
    [InlineData(Platform.Psn)]
    [InlineData(Platform.Steam)]
    [InlineData(Platform.RetroAchievements)]
    [InlineData(Platform.Xbox)]
    public void VitrinaConservaPlataformaYOrdenDeLosSubsets(Platform plataforma)
    {
        var juego = Entrada("Juego", new(10, 10), new(3, 3), 3, plataforma);
        GameGroupProgress[] grupos =
        [
            new(juego.Game.Key, "0", "Base", true, new(10, 10), null),
            new(juego.Game.Key, "1", "Zeta", false, new(1, 1), null),
            new(juego.Game.Key, "2", "Alfa", false, new(1, 1), null),
            new(juego.Game.Key, "3", "Beta", false, new(1, 1), null),
        ];

        var fila = ToRowUi(juego, groups: grupos, useGlobalProgress: true);
        Assert.Equal(plataforma, fila.Platform);
        Assert.Equal($"Juego · Completado en {Labels.PlatformLabel(plataforma)} · Subsets completados: Zeta, Alfa, Beta",
            fila.DescripcionVitrina);
        Assert.Equal(["Zeta", "Alfa", "Beta"], fila.SellosDeVitrina(3).Visibles.Select(subset => subset.Title));
        var (visibles, restantes) = fila.SellosDeVitrina(2);
        Assert.Equal("Zeta", Assert.Single(visibles).Title);
        Assert.Equal(2, restantes);
    }

    [Fact]
    public void PodioCuentaJuegosCompletosYSubsetsDeTodasLasPlataformas()
    {
        // Base completa con un DLC a medias y otro hecho: suma un subset, pero el juego no está al 100 %.
        var conDlcAMedias = Entrada("Con un DLC a medias", new(10, 10), new(1, 4), 2, Platform.Psn);
        var completo = Entrada("Completo", new(5, 5), new(2, 2), 1, Platform.Psn);
        var aMedias = Entrada("A medias", new(1, 5), new(2, 2), 1, Platform.Psn);
        var otra = Entrada("Otra", new(3, 3), new(0, 0), 0, Platform.Steam);
        GameGroupProgress Grupo(GameListEntry juego, string id, Progress progreso) =>
            new(juego.Game.Key, id, id, id == "0", progreso, null);
        var grupos = new[]
        {
            Grupo(conDlcAMedias, "0", new(10, 10)), Grupo(conDlcAMedias, "1", new(1, 1)), Grupo(conDlcAMedias, "2", new(0, 3)),
            Grupo(completo, "0", new(5, 5)), Grupo(completo, "1", new(2, 2)),
            Grupo(aMedias, "0", new(1, 5)), Grupo(aMedias, "1", new(2, 2)),
        }.GroupBy(grupo => grupo.Game).ToDictionary(grupo => grupo.Key, grupo => grupo.ToArray());
        GameListEntry[] juegos = [conDlcAMedias, completo, aMedias, otra];

        Assert.Equal(new PodioUi(Juegos: 2, Subsets: 3), Podio(juegos, grupos));
        Assert.True(Podio([], grupos).Vacío);
    }

    [Fact]
    public void VitrinaReservaElUltimoEspacioParaLosSubsetsRestantes()
    {
        var juego = Entrada("Juego", new(10, 10), new(8, 8), 8);
        var grupos = Enumerable.Range(1, 8)
            .Select(número => new GameGroupProgress(juego.Game.Key, $"{número}", $"Subset {número}", false, new(1, 1), null))
            .Prepend(new(juego.Game.Key, "0", "Base", true, new(10, 10), null)).ToArray();
        var fila = ToRowUi(juego, groups: grupos, useGlobalProgress: true);
        Assert.Empty(fila.SellosDeVitrina(0).Visibles);
        Assert.Equal(0, fila.SellosDeVitrina(0).Restantes);
        Assert.Empty(fila.SellosDeVitrina(1).Visibles);
        Assert.Equal(8, fila.SellosDeVitrina(1).Restantes);
        Assert.Equal(5, fila.SellosDeVitrina(6).Visibles.Count);
        Assert.Equal(3, fila.SellosDeVitrina(6).Restantes);

        var resumen = ToRowUi(juego, useGlobalProgress: true);
        Assert.Equal("8 subsets", Assert.Single(resumen.SellosDeVitrina(6).Visibles).Title);
        Assert.Equal(0, resumen.SellosDeVitrina(6).Restantes);
        var sinSubsets = ToRowUi(juego with { Dlc = new(0, 0), DlcGroups = 0 }, useGlobalProgress: true);
        Assert.Empty(sinSubsets.SellosDeVitrina(6).Visibles);
        Assert.Equal(0, sinSubsets.SellosDeVitrina(6).Restantes);
    }

    [Fact]
    public void RecentKeepsRepositoryOrder()
    {
        GameListEntry[] juegos = [Entrada("c"), Entrada("a"), Entrada("b")];
        Assert.Equal(["c", "a", "b"], Títulos(ApplyQuery(juegos, new GameListQuery())));
    }

    [Fact]
    public void SortCycles()
    {
        Assert.Equal(GameSort.Percent, GameSort.Recent.Next());
        Assert.Equal(GameSort.Alpha, GameSort.Percent.Next());
        Assert.Equal(GameSort.Recent, GameSort.Alpha.Next());
    }

    [Fact]
    public void PlatformFilter()
    {
        GameListEntry[] juegos = [Entrada("s"), Entrada("p", plataforma: Platform.Psn)];
        Assert.Equal(["p"], Títulos(ApplyQuery(juegos, new GameListQuery(Platform: Platform.Psn))));
    }

    [Fact]
    public void SearchMatchesPartialTitlesAcrossPlatformsIgnoringCaseAndAccents()
    {
        GameListEntry[] juegos =
        [
            Entrada("Crónicas del Dragón", plataforma: Platform.Psn),
            Entrada("Crónicas del Dragón", plataforma: Platform.Steam),
            Entrada("Crónicas del Norte", plataforma: Platform.Xbox),
        ];
        var consulta = new GameListQuery { Search = "  CRONI   drag " };

        Assert.Equal([Platform.Psn, Platform.Steam],
            ApplyQuery(juegos, consulta).Select(entrada => entrada.Game.Key.Platform));
        Assert.Equal(Platform.Psn, Assert.Single(ApplyQuery(juegos, consulta with { Platform = Platform.Psn })).Game.Key.Platform);
        Assert.Empty(ApplyQuery(juegos, consulta with { Search = "drag sur" }));
        Assert.Equal(juegos, ApplyQuery(juegos, consulta with { Search = "  " }));
    }

    [Fact]
    public void RowWithoutAchievementsShowsDash()
    {
        var fila = ToRowUi(Entrada("x", new Progress(0, 0)));
        Assert.Equal("—", fila.ProgressText);
        Assert.Null(fila.Rank);
        Assert.Null(fila.Percent);
    }

    [Fact]
    public void RowProgressAndRank()
    {
        var fila = ToRowUi(Entrada("x", new Progress(10, 10)));
        Assert.Equal("10/10", fila.ProgressText);
        Assert.Equal(Rank.S, fila.Rank);
        Assert.True(fila.IsCompleted);
    }

    [Fact]
    public void PlatinumWithPendingSubsetIsInProgressAndUsesTheTotal()
    {
        var juego = Entrada("Asphalt", new(21, 21), new(0, 5), gruposDlc: 1, plataforma: Platform.Psn) with
        {
            PlatinumAtMs = 1_750_000_000_000,
            FirstUnlockAtMs = 1_749_000_000_000,
        };
        var fila = ToRowUi(juego);
        Assert.Equal("21/26", fila.ProgressText);
        Assert.Contains("81%", fila.PlatformCaption);
        Assert.StartsWith("Platino", fila.CompletionText);
        Assert.False(fila.IsCompleted);
        var segmentos = Assert.IsType<GameProgressBarUi>(fila.ProgressBar).Segments;
        Assert.True(segmentos[0].IsCompleted);
        Assert.False(segmentos[1].IsCompleted);
        Assert.Single(ApplyQuery([juego], new GameListQuery(Filter: GameFilter.InProgress)));
        Assert.Empty(ApplyQuery([juego], new GameListQuery(Filter: GameFilter.Completed)));
    }

    [Fact]
    public void FilaConPlatinoYDlcCompletosMuestraCompletadoTotal()
    {
        const long día = 86_400_000;
        var entrada = Entrada("Reanimal", new(4, 4), new(2, 2), gruposDlc: 1, plataforma: Platform.Psn) with
        {
            FirstUnlockAtMs = día,
            PlatinumAtMs = 11 * día,
            LastBaseUnlockAtMs = 11 * día,
            LastUnlockAtMs = 21 * día,
        };

        Assert.Equal("Completado en 2 semanas, 6 días", ToRowUi(entrada).CompletionText);
    }

    [Fact]
    public void FilaDeRetroAchievementsSinPremioNoMuestraCompletadoTotal()
    {
        const long día = 86_400_000;
        var entrada = Entrada("Sonic", new(2, 2), plataforma: Platform.RetroAchievements) with
        {
            FirstUnlockAtMs = día,
            LastBaseUnlockAtMs = 2 * día,
            LastUnlockAtMs = 2 * día,
        };

        Assert.Null(ToRowUi(entrada).CompletionText);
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
    public void FilaMuestraSoloTiempoDeJuegoPositivo(int? minutos, string? esperado)
    {
        var entrada = Entrada("Reanimal");
        var fila = ToRowUi(entrada with { Game = entrada.Game with { PlaytimeMinutes = minutos } });

        Assert.Equal(esperado, fila.PlaytimeText);
    }

    [Fact]
    public void RowDlcText()
    {
        Assert.Null(ToRowUi(Entrada("x")).DlcText);
        Assert.Equal("1 DLC · 1/2", ToRowUi(Entrada("x", dlc: new Progress(1, 2), gruposDlc: 1)).DlcText);
        Assert.Equal("2 DLC · 3/6", ToRowUi(Entrada("x", dlc: new Progress(3, 6), gruposDlc: 2)).DlcText);
        Assert.Equal("1 subset · 1/2", ToRowUi(Entrada("x", dlc: new Progress(1, 2), gruposDlc: 1,
            plataforma: Platform.RetroAchievements)).DlcText);
        Assert.Equal("2 subsets · 3/6", ToRowUi(Entrada("x", dlc: new Progress(3, 6), gruposDlc: 2,
            plataforma: Platform.RetroAchievements)).DlcText);
    }

    [Fact]
    public void RaMasteredBaseIsCompletedEvenWithUnfinishedSubsets()
    {
        GameListEntry[] juegos =
        [
            Entrada("master", new Progress(10, 10), new Progress(2, 8), gruposDlc: 2, plataforma: Platform.RetroAchievements,
                premio: new RaGameAward(RaAwardKind.Mastered, 5_000)),
            Entrada("completado", new Progress(10, 10), new Progress(0, 6), gruposDlc: 1, plataforma: Platform.RetroAchievements,
                premio: new RaGameAward(RaAwardKind.Completed, 5_000)),
            Entrada("beaten", new Progress(10, 10), new Progress(6, 6), gruposDlc: 1, plataforma: Platform.RetroAchievements,
                premio: new RaGameAward(RaAwardKind.BeatenHardcore, 5_000)),
            Entrada("sin-premio", new Progress(10, 10), new Progress(1, 6), gruposDlc: 1, plataforma: Platform.RetroAchievements),
            Entrada("steam-dlc", new Progress(10, 10), new Progress(1, 2), gruposDlc: 1),
        ];
        IEnumerable<string> Filtrar(GameFilter filtro) => Títulos(ApplyQuery(juegos, new GameListQuery(Filter: filtro)));
        Assert.Equal(["master", "completado"], Filtrar(GameFilter.Completed));
        Assert.Equal(["beaten", "sin-premio", "steam-dlc"], Filtrar(GameFilter.InProgress));
    }

    [Fact]
    public void ProgressBarSegmentsSplitEachSubsetIndividually()
    {
        Assert.Null(ToRowUi(Entrada("sinLogros", new Progress(0, 0))).ProgressBar);

        var soloBase = Assert.IsType<GameProgressBarUi>(ToRowUi(Entrada("soloBase", new Progress(10, 20))).ProgressBar);
        Assert.Single(soloBase.Segments);
        Assert.False(soloBase.HasMultipleSegments);
        Assert.False(soloBase.HasSubsets);
        Assert.Null(soloBase.BreakdownTooltip);

        var entradaMafia = Entrada("Mafia", new Progress(46, 51), new Progress(5, 12), gruposDlc: 2, plataforma: Platform.Psn);
        GameGroupProgress[] gruposMafia =
        [
            new(entradaMafia.Game.Key, "default", "Base", true, new Progress(46, 51), null),
            new(entradaMafia.Game.Key, "001", "Modo Libre", false, new Progress(5, 5), null),
            new(entradaMafia.Game.Key, "002", "Hombre de honor", false, new Progress(0, 7), null),
        ];
        var mafia = Assert.IsType<GameProgressBarUi>(ToRowUi(entradaMafia, groups: gruposMafia).ProgressBar);
        Assert.True(mafia.HasMultipleSegments);
        Assert.True(mafia.HasSubsets);
        Assert.Equal(3, mafia.Segments.Count);
        Assert.Equal(63, mafia.Total);
        Assert.Equal(new GameProgressSegmentUi("Juego base", true, 46, 51), mafia.Segments[0]);
        Assert.Equal(new GameProgressSegmentUi("Modo Libre", false, 5, 5, IsCompleted: true), mafia.Segments[1]);
        Assert.Equal(new GameProgressSegmentUi("Hombre de honor", false, 0, 7), mafia.Segments[2]);
        Assert.Equal(
            "Juego base (81% del total): 46/51 (90%)\nModo Libre (8% del total): 5/5 (100%)\nHombre de honor (11% del total): 0/7 (0%)",
            mafia.BreakdownTooltip);

        var entradaRa = Entrada("RA", new Progress(199, 199), new Progress(0, 1), gruposDlc: 1, plataforma: Platform.RetroAchievements);
        var ra = Assert.IsType<GameProgressBarUi>(ToRowUi(entradaRa).ProgressBar);
        Assert.Equal(2, ra.Segments.Count);
        Assert.Equal("Juego base (99% del total): 199/199 (100%)\n1 subset (<1% del total): 0/1 (0%)", ra.BreakdownTooltip);
    }

    [Fact]
    public void FilaYSegmentosConservanPremiosDeRaCuandoCambiaElTotal()
    {
        var masterizado = new RaGameAward(RaAwardKind.Mastered, 5_000);
        var completado = new RaGameAward(RaAwardKind.Completed, 5_000);
        var juego = Entrada("RA", new(8, 10), new(1, 4), gruposDlc: 2, plataforma: Platform.RetroAchievements,
            premio: masterizado, premiosSubsets: [completado]);
        GameGroupProgress[] grupos =
        [
            new(juego.Game.Key, "base", "Base", true, new(8, 10), masterizado),
            new(juego.Game.Key, "1", "Bonus", false, new(1, 2), completado),
            new(juego.Game.Key, "2", "Desafíos", false, new(0, 2), null),
        ];

        var fila = ToRowUi(juego, groups: grupos);
        Assert.True(fila.IsCompleted);
        var barra = Assert.IsType<GameProgressBarUi>(fila.ProgressBar);
        Assert.Equal([true, true, false], barra.Segments.Select(segmento => segmento.IsCompleted));
        Assert.Equal(9, barra.TotalEarned);
    }

    [Fact]
    public void RowUsesThumbThenPortrait()
    {
        var entrada = Entrada("x");
        Assert.Equal("t", ToRowUi(entrada, new GameArt(1, null, null, "p", "t")).CoverArtUrl);
        Assert.Equal("p", ToRowUi(entrada, new GameArt(1, null, null, "p", null)).CoverArtUrl);
        Assert.Null(ToRowUi(entrada, null).CoverArtUrl);
    }

    [Fact]
    public void PlatformCaption()
    {
        Assert.Equal("Steam · 37%", ToRowUi(Entrada("x", new Progress(37, 100))).PlatformCaption);
        Assert.Equal("Steam", ToRowUi(Entrada("x", new Progress(0, 0))).PlatformCaption);
    }

    [Fact]
    public void ChipsOnlyLinked()
    {
        Assert.Equal([null, Platform.Psn, Platform.Steam], LinkedPlatformChips([Platform.Steam, Platform.Psn]));
    }

    private static GameListEntry Entrada(string título, Progress? progreso = null, Progress? dlc = null,
        int gruposDlc = 0, Platform plataforma = Platform.Steam, RaGameAward? premio = null,
        RaGameAward[]? premiosSubsets = null) =>
        new(new Game(new GameKey(plataforma, título), título, null, null, null, null, null),
            true, progreso ?? new Progress(0, 10), dlc ?? new Progress(0, 0), gruposDlc, [], null,
            null, null, null, null, premio, premiosSubsets ?? [], null, 0, null);

    private static IEnumerable<string> Títulos(IEnumerable<GameListEntry> entradas) =>
        entradas.Select(entrada => entrada.Game.Title);
}
