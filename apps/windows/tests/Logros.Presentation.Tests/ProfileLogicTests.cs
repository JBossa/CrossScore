// Puerto de apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/profile/ProfileLogicTest.kt.
using Logros.Core.Ffi;
using Logros.Presentation.Profile;
using Xunit;
using static Logros.Presentation.Profile.ProfileLogic;

namespace Logros.Presentation.Tests;

public class ProfileLogicTests
{
    private static readonly TimeZoneInfo Zona = TimeZoneInfo.Utc;
    private static readonly long Fecha = new DateTimeOffset(2026, 11, 19, 12, 0, 0, TimeSpan.Zero).ToUnixTimeMilliseconds();

    [Fact]
    public void SteamStatsAndXp()
    {
        GameListEntry[] juegos =
        [
            Entrada("a", progreso: new(5, 10)),
            Entrada("b", progreso: new(10, 10)),
            Entrada("c"),
        ];
        var ui = Assert.IsType<ProfileUi.Steam>(BuildProfileUi(Cuenta(Platform.Steam, new()
        {
            ["level"] = "18", ["xpNeeded"] = "500", ["badgeCount"] = "12", ["playtime2WeeksMinutes"] = "1914",
            ["backgroundMp4"] = "bg.mp4", ["backgroundImage"] = "bg.jpg",
        }), juegos, Zona));
        Assert.Equal(Platform.Steam, ui.Platform);
        Assert.Equal(18, ui.Level);
        Assert.Equal("500 XP para el 19", ui.XpText);
        Assert.Equal("Insignias · 12", ui.BadgesText);
        Assert.Equal("bg.mp4", ui.VideoUrl);
        Assert.Equal("bg.jpg", ui.ImageUrl);
        Assert.Equal<StatUi>(
        [
            new("3", "Juegos"), new("1", "Al 100%"), new("75%", "Media de obtención"), new("31,9 h", "Últimas 2 semanas"),
        ], ui.Stats);
    }

    [Fact]
    public void SteamShowcaseOrdersByRarity()
    {
        GameListEntry[] juegos =
        [
            Entrada("common", progreso: new(10, 10), rarezaMedia: 40),
            Entrada("unknown", progreso: new(10, 10)),
            Entrada("rare", progreso: new(10, 10), dlc: new(2, 5), raros: 23, rarezaMedia: 5),
            Entrada("mid", progreso: new(10, 10), raros: 1, rarezaMedia: 20),
            Entrada("extra", progreso: new(10, 10), rarezaMedia: 50),
            Entrada("partial", progreso: new(9, 10), rarezaMedia: 1),
        ];
        var ui = Assert.IsType<ProfileUi.Steam>(BuildProfileUi(Cuenta(Platform.Steam), juegos, Zona));
        Assert.Equal(["rare", "mid", "common", "extra"], ui.Showcase.Select(juego => juego.Title));
        Assert.Equal("12 logros · 23 raros", ui.Showcase[0].Caption);
        Assert.Equal("10 logros · 1 raro", ui.Showcase[1].Caption);
        Assert.Equal("10 logros", ui.Showcase[2].Caption);
        Assert.Equal("cover-rare", ui.Showcase[0].CoverUrl);
    }

    [Fact]
    public void SteamWithoutNativeStats()
    {
        var ui = Assert.IsType<ProfileUi.Steam>(BuildProfileUi(Cuenta(Platform.Steam), [], Zona));
        Assert.Null(ui.Level);
        Assert.Null(ui.XpText);
        Assert.Null(ui.BadgesText);
        Assert.Null(ui.VideoUrl);
        Assert.Null(ui.ImageUrl);
        Assert.Empty(ui.Showcase);
        Assert.Equal<StatUi>(
        [
            new("0", "Juegos"), new("0", "Al 100%"), new("—", "Media de obtención"), new("—", "Últimas 2 semanas"),
        ], ui.Stats);
    }

    [Fact]
    public void PsnLevelAndTrophies()
    {
        GameListEntry[] juegos = [Entrada("a", Platform.Psn, platino: Fecha), Entrada("b", Platform.Psn)];
        var ui = Assert.IsType<ProfileUi.Psn>(BuildProfileUi(Cuenta(Platform.Psn, new()
        {
            ["level"] = "300", ["levelProgress"] = "42", ["platinum"] = "7", ["silver"] = "20", ["bronze"] = "3",
        }), juegos, Zona));
        Assert.Equal(300, ui.Level);
        Assert.Equal(42, ui.LevelProgress);
        Assert.Equal("42% para el 301", ui.ProgressText);
        Assert.Equal(3, ui.Trophies.Count);
        Assert.Equal(7, ui.Trophies[Tier.Platinum]);
        Assert.Equal(20, ui.Trophies[Tier.Silver]);
        Assert.Equal(3, ui.Trophies[Tier.Bronze]);
        Assert.Equal<StatUi>(
        [
            new("2", "Juegos"), new("7", "Platinos"), new("30", "Trofeos totales"), new("—", "Media de obtención"),
        ], ui.Stats);

        var sinDatos = Assert.IsType<ProfileUi.Psn>(BuildProfileUi(Cuenta(Platform.Psn), juegos, Zona));
        Assert.Null(sinDatos.ProgressText);
        Assert.Empty(sinDatos.Trophies);
        Assert.Equal(new StatUi("1", "Platinos"), sinDatos.Stats[1]);
    }

    [Fact]
    public void RaPointsAndBeaten()
    {
        GameListEntry[] juegos =
        [
            Entrada("m", Platform.RetroAchievements, premio: new(RaAwardKind.Mastered, Fecha)),
            Entrada("c", Platform.RetroAchievements, premio: new(RaAwardKind.Completed, Fecha)),
            Entrada("bs", Platform.RetroAchievements, premio: new(RaAwardKind.BeatenSoftcore, Fecha)),
            Entrada("bh", Platform.RetroAchievements, premio: new(RaAwardKind.BeatenHardcore, Fecha)),
        ];
        var cuenta = Cuenta(Platform.RetroAchievements, new() { ["TotalPoints"] = "18611", ["TotalSoftcorePoints"] = "120" });
        var ui = Assert.IsType<ProfileUi.Ra>(BuildProfileUi(cuenta, juegos, Zona));
        Assert.Equal("Terminados (beaten): 2", ui.BeatenText);
        Assert.Equal<StatUi>(
        [
            new("18.611", "Puntos (hardcore)"), new("120", "Puntos (softcore)"),
            new("1", "Masterizados"), new("1", "Completados"),
        ], ui.Stats);
        var sinDatos = Assert.IsType<ProfileUi.Ra>(BuildProfileUi(Cuenta(Platform.RetroAchievements), [], Zona));
        Assert.Equal("—", sinDatos.Stats[0].Value);
        Assert.Equal("Terminados (beaten): 0", sinDatos.BeatenText);
    }

    [Fact]
    public void RaMasteredAndCompletedCountSubsetAwardsButBeatenOnlyBase()
    {
        GameListEntry[] juegos =
        [
            Entrada("m", Platform.RetroAchievements, premio: new(RaAwardKind.Mastered, Fecha),
                premiosSubsets: [new(RaAwardKind.Mastered, Fecha), new(RaAwardKind.Completed, Fecha)]),
            Entrada("bh", Platform.RetroAchievements, premio: new(RaAwardKind.BeatenHardcore, Fecha),
                premiosSubsets: [new(RaAwardKind.Mastered, Fecha), new(RaAwardKind.BeatenHardcore, Fecha)]),
            Entrada("sin", Platform.RetroAchievements, premiosSubsets: [new(RaAwardKind.Completed, Fecha)]),
        ];
        var ui = Assert.IsType<ProfileUi.Ra>(BuildProfileUi(Cuenta(Platform.RetroAchievements), juegos, Zona));

        Assert.Equal(new StatUi("3", "Masterizados"), ui.Stats[2]);
        Assert.Equal(new StatUi("2", "Completados"), ui.Stats[3]);
        Assert.Equal("Terminados (beaten): 1", ui.BeatenText);
    }

    [Fact]
    public void RaSubsetsKeepGroupAwardIncludingRevisedMastery()
    {
        var premioBase = new RaGameAward(RaAwardKind.Mastered, Fecha);
        var premioRevisado = new RaGameAward(RaAwardKind.Mastered, Fecha + 1);
        var premioCompletado = new RaGameAward(RaAwardKind.Completed, Fecha + 2);
        var sonic = Entrada("sonic", Platform.RetroAchievements, progreso: new(30, 30), dlc: new(12, 20),
            premio: premioBase, actividad: Fecha, premiosSubsets: [premioRevisado, premioCompletado]) with { DlcGroups = 3 };
        var grupos = new Dictionary<GameKey, IReadOnlyList<GameGroupProgress>>
        {
            [sonic.Game.Key] =
            [
                new(sonic.Game.Key, "1", "Bonus", false, new(5, 8), premioRevisado),
                new(sonic.Game.Key, "base", "Base", true, new(30, 30), premioBase),
                new(sonic.Game.Key, "2", "Desafíos", false, new(4, 4), premioCompletado),
                new(sonic.Game.Key, "3", "Pocos logros", false, new(3, 8), null),
            ],
        };

        var fila = BuildProfileUi(Cuenta(Platform.RetroAchievements), [sonic], Zona, groupsByGame: grupos).Recent[0];

        Assert.Equal(["Juego base", "Bonus", "Desafíos", "Pocos logros"], fila.Subsets.Select(s => s.Title));
        Assert.Equal(premioBase, fila.Subsets[0].RaAward);
        Assert.Equal(premioRevisado, fila.Subsets[1].RaAward);
        Assert.True(fila.Subsets[1].IsCompleted);
        Assert.Equal("63%", fila.Subsets[1].PercentText);
        Assert.Equal(premioCompletado, fila.Subsets[2].RaAward);
        Assert.True(fila.Subsets[2].IsCompleted);
        Assert.Null(fila.Subsets[3].RaAward);
        Assert.False(fila.Subsets[3].IsCompleted);
    }

    [Fact]
    public void SubsetProgressCompletedByProgressOrRaAward()
    {
        Assert.True(new ProfileSubsetProgressUi("s", false, 4, 4, 100).IsCompleted);
        Assert.False(new ProfileSubsetProgressUi("s", false, 3, 4, 75).IsCompleted);
        Assert.True(new ProfileSubsetProgressUi("s", false, 3, 4, 75, new(RaAwardKind.Mastered, Fecha)).IsCompleted);
        Assert.True(new ProfileSubsetProgressUi("s", false, 3, 4, 75, new(RaAwardKind.Completed, Fecha)).IsCompleted);
        Assert.False(new ProfileSubsetProgressUi("s", false, 3, 4, 75, new(RaAwardKind.BeatenHardcore, Fecha)).IsCompleted);
    }

    [Fact]
    public void XboxGamerscoreAndCompleted()
    {
        GameListEntry[] juegos = [Entrada("a", Platform.Xbox, new(10, 10)), Entrada("b", Platform.Xbox, new(3, 10))];
        var ui = Assert.IsType<ProfileUi.Xbox>(BuildProfileUi(Cuenta(Platform.Xbox, new() { ["gamerscore"] = "12345" }), juegos, Zona));
        Assert.Equal<StatUi>(
        [
            new("12.345", "Gamerscore"), new("1", "Juegos completados"), new("2", "Juegos"), new("65%", "Media de obtención"),
        ], ui.Stats);
        Assert.Equal("—", BuildProfileUi(Cuenta(Platform.Xbox), juegos, Zona).Stats[0].Value);
    }

    [Fact]
    public void RecentActivityRows()
    {
        GameListEntry[] steam =
        [
            .. Enumerable.Range(1, 10).Select(i => Entrada($"g{i}", progreso: new(i, 10), actividad: 1_000_000L * i)),
            Entrada("never"),
        ];
        var cuenta = Cuenta(Platform.Steam);
        var ui = BuildProfileUi(cuenta, steam, Zona);
        Assert.Equal(Enumerable.Range(3, 8).Reverse().Select(i => $"g{i}"), ui.Recent.Select(fila => fila.Title));

        var completo = Entrada("full", progreso: new(49, 49), actividad: Fecha, minutos: 1032, últimaSesión: Fecha, raros: 21);
        var fila = Assert.Single(BuildProfileUi(cuenta, [completo], Zona).Recent);
        Assert.Equal("17,2 h · última sesión 19/11/2026 · 12:00 p. m.", fila.Detail);
        Assert.Equal("49/49 logros", fila.Progress);
        Assert.Equal("21 raros", fila.Extra);
        Assert.Equal("1 raro", Assert.Single(BuildProfileUi(cuenta, [completo with { RareEarned = 1 }], Zona).Recent).Extra);

        var básico = Entrada("bare", progreso: new(1, 2), dlc: new(1, 3), actividad: Fecha);
        var filaBásica = Assert.Single(BuildProfileUi(cuenta, [básico], Zona).Recent);
        Assert.Equal("", filaBásica.Detail);
        Assert.Equal("2/5 logros", filaBásica.Progress);
        Assert.Null(filaBásica.Extra);

        var psn = Entrada("p", Platform.Psn, new(3, 10), actividad: Fecha, subplataforma: "PS5");
        var filaPsn = Assert.Single(BuildProfileUi(Cuenta(Platform.Psn), [psn], Zona).Recent);
        Assert.Equal("PS5", filaPsn.Detail);
        Assert.Equal("3/10", filaPsn.Progress);
        Assert.Null(filaPsn.Extra);
        Assert.Equal(30.0, filaPsn.Percent);
    }

    [Fact]
    public void ArtPrefersPortraitThumbAndPrimaryStatMatchesPlatform()
    {
        var primero = Entrada("done", progreso: new(10, 10), actividad: Fecha);
        var segundo = Entrada("full", progreso: new(10, 10), actividad: Fecha);
        Dictionary<GameKey, GameArt> arte = new()
        {
            [primero.Game.Key] = new(1, "h1", "l1", "p1", "thumb1"),
            [segundo.Game.Key] = new(2, "h2", "l2", "p2", null),
        };
        var steam = Assert.IsType<ProfileUi.Steam>(BuildProfileUi(Cuenta(Platform.Steam, new() { ["level"] = "42" }),
            [primero, segundo], Zona, arte));
        Assert.Equal(new StatUi("42", "Nivel de Steam"), steam.PrimaryStat);
        Assert.Equal("thumb1", steam.Showcase.Single(juego => juego.Key == primero.Game.Key).CoverArtUrl);
        Assert.Equal("p2", steam.Showcase.Single(juego => juego.Key == segundo.Game.Key).CoverArtUrl);
        var reciente = steam.Recent.Single(juego => juego.Key == primero.Game.Key);
        Assert.Equal("thumb1", reciente.CoverArtUrl);
        Assert.Equal(100.0, reciente.Percent);

        var psn = BuildProfileUi(Cuenta(Platform.Psn, new() { ["level"] = "393" }), [], Zona);
        Assert.Equal(new StatUi("393", "Nivel de trofeos"), psn.PrimaryStat);
        var ra = BuildProfileUi(Cuenta(Platform.RetroAchievements, new() { ["TotalPoints"] = "18611" }), [], Zona);
        Assert.Equal(new StatUi("18.611", "Puntos (hardcore)"), ra.PrimaryStat);
        var xbox = BuildProfileUi(Cuenta(Platform.Xbox, new() { ["gamerscore"] = "12345" }), [], Zona);
        Assert.Equal(new StatUi("12.345", "Gamerscore"), xbox.PrimaryStat);
    }

    [Fact]
    public void EligibleSteamShowcaseGamesFiltersAndSorts()
    {
        GameListEntry[] juegos =
        [
            Entrada("common", progreso: new(10, 10), rarezaMedia: 40),
            Entrada("unknown", progreso: new(10, 10)),
            Entrada("rare", progreso: new(10, 10), rarezaMedia: 5),
            Entrada("partial", progreso: new(9, 10), rarezaMedia: 1),
            Entrada("empty", progreso: new(0, 0), rarezaMedia: 2),
            Entrada("psn", Platform.Psn, new(10, 10), rarezaMedia: 1),
        ];
        Assert.Equal(["rare", "common", "unknown"], EligibleSteamShowcaseGames(juegos).Select(juego => juego.Game.Title));
    }

    [Fact]
    public void SteamShowcaseUsesPreferredOrderAndIgnoresInvalidOrIncomplete()
    {
        GameListEntry[] juegos =
        [
            Entrada("common", progreso: new(10, 10), rarezaMedia: 40),
            Entrada("rare", progreso: new(10, 10), rarezaMedia: 5),
            Entrada("mid", progreso: new(10, 10), rarezaMedia: 20),
            Entrada("partial", progreso: new(9, 10), rarezaMedia: 1),
            Entrada("extra", progreso: new(10, 10), rarezaMedia: 50),
            Entrada("fifth", progreso: new(10, 10), rarezaMedia: 60),
        ];
        var ui = Assert.IsType<ProfileUi.Steam>(BuildProfileUi(Cuenta(Platform.Steam), juegos, Zona,
            preferredShowcaseIds: ["common", "missing", "partial", "extra", "common", "mid", "rare", "fifth"]));
        Assert.Equal(["common", "extra", "mid", "rare"], ui.Showcase.Select(juego => juego.Title));
    }

    [Fact]
    public void SteamShowcaseFallsBackToAutoWhenPreferredEmptyOrGone()
    {
        GameListEntry[] juegos =
        [
            Entrada("common", progreso: new(10, 10), rarezaMedia: 40),
            Entrada("rare", progreso: new(10, 10), rarezaMedia: 5),
            Entrada("partial", progreso: new(5, 10), rarezaMedia: 1),
        ];
        var cuenta = Cuenta(Platform.Steam);
        var vacío = Assert.IsType<ProfileUi.Steam>(BuildProfileUi(cuenta, juegos, Zona, preferredShowcaseIds: []));
        var obsoleto = Assert.IsType<ProfileUi.Steam>(BuildProfileUi(cuenta, juegos, Zona, preferredShowcaseIds: ["deleted", "partial"]));
        Assert.Equal(["rare", "common"], vacío.Showcase.Select(juego => juego.Title));
        Assert.Equal(["rare", "common"], obsoleto.Showcase.Select(juego => juego.Title));
    }

    [Fact]
    public void AllGamesIncludesUnplayedAndExceedsRecentLimit()
    {
        GameListEntry[] juegos =
        [
            .. Enumerable.Range(1, 10).Select(i => Entrada($"g{i}", Platform.Psn, new(i, 10), actividad: 1_000_000L * i)),
            Entrada("sin-actividad", Platform.Psn),
        ];
        var ui = BuildProfileUi(Cuenta(Platform.Psn), juegos, Zona);
        Assert.Equal(8, ui.Recent.Count);
        Assert.Equal(11, ui.AllGames.Count);
        Assert.Equal("g10", ui.AllGames[0].Title);
        Assert.Equal("sin-actividad", ui.AllGames[^1].Title);
    }

    [Fact]
    public void RecentActivityAlwaysIncludesBaseAndSubsetsAcrossAllPlatforms()
    {
        var mafia = Entrada("mafia", Platform.Psn, progreso: new(50, 50), dlc: new(9, 13), platino: Fecha, actividad: Fecha + 300);
        var untilDawn = Entrada("until-dawn", Platform.Psn, progreso: new(1, 29), actividad: Fecha + 200);
        var sinLogros = Entrada("sin-logros", Platform.Psn, progreso: new(0, 0), actividad: Fecha + 100);
        var respaldoDlc = Entrada("respaldo", Platform.Psn, progreso: new(5, 10), dlc: new(2, 4), actividad: Fecha) with { DlcGroups = 2 };
        var grupos = new Dictionary<GameKey, IReadOnlyList<GameGroupProgress>>
        {
            [mafia.Game.Key] =
            [
                new(mafia.Game.Key, "001", "Modo Libre", false, new(5, 8), null),
                new(mafia.Game.Key, "base", "Base", true, new(50, 50), null),
                new(mafia.Game.Key, "002", "Hombre de honor", false, new(4, 5), null),
            ],
            [untilDawn.Game.Key] =
            [
                new(untilDawn.Game.Key, "base", "Base", true, new(1, 29), null),
            ],
        };

        var ui = BuildProfileUi(Cuenta(Platform.Psn), [mafia, untilDawn, sinLogros, respaldoDlc], Zona, groupsByGame: grupos);

        var filaMafia = ui.Recent[0];
        Assert.Equal("59/63", filaMafia.Progress);
        Assert.Equal(59 * 100.0 / 63, filaMafia.Percent);
        Assert.True(filaMafia.BaseCompleted);
        Assert.True(filaMafia.HasSubsets);
        Assert.True(filaMafia.HasBreakdown);
        Assert.Equal(["Juego base", "Modo Libre", "Hombre de honor"], filaMafia.Subsets.Select(s => s.Title));
        Assert.True(filaMafia.Subsets[0].IsBase);
        Assert.True(filaMafia.Subsets[0].IsCompleted);
        Assert.Equal("100%", filaMafia.Subsets[0].PercentText);
        Assert.Equal("63%", filaMafia.Subsets[1].PercentText);
        Assert.Equal("80%", filaMafia.Subsets[2].PercentText);

        var filaUntilDawn = ui.Recent[1];
        Assert.False(filaUntilDawn.BaseCompleted);
        Assert.False(filaUntilDawn.HasSubsets);
        Assert.True(filaUntilDawn.HasBreakdown);
        var baseUntilDawn = Assert.Single(filaUntilDawn.Subsets);
        Assert.True(baseUntilDawn.IsBase);
        Assert.Equal("3%", baseUntilDawn.PercentText);

        var filaSinLogros = ui.Recent[2];
        Assert.False(filaSinLogros.BaseCompleted);
        Assert.False(filaSinLogros.HasBreakdown);
        Assert.Empty(filaSinLogros.Subsets);

        var filaRespaldo = ui.Recent[3];
        Assert.False(filaRespaldo.BaseCompleted);
        Assert.True(filaRespaldo.HasSubsets);
        Assert.Equal(["Juego base", "2 subsets"], filaRespaldo.Subsets.Select(s => s.Title));

        Assert.True(SameActivityRow(filaMafia, filaMafia with { Subsets = [.. filaMafia.Subsets] }));
        Assert.False(SameActivityRow(filaMafia, filaMafia with { BaseCompleted = false }));
    }

    [Fact]
    public void SteamXboxAndRaIncludeBaseBreakdownAndCompletionFlag()
    {
        var steamHecho = Entrada("portal", Platform.Steam, progreso: new(15, 15), actividad: Fecha + 10);
        var steamPendiente = Entrada("hl2", Platform.Steam, progreso: new(5, 10), actividad: Fecha);
        var steamUi = BuildProfileUi(Cuenta(Platform.Steam), [steamHecho, steamPendiente], Zona);
        Assert.True(steamUi.Recent[0].HasBreakdown);
        Assert.True(steamUi.Recent[0].BaseCompleted);
        Assert.True(steamUi.Recent[0].IsCompleted);
        Assert.Equal("Juego base", Assert.Single(steamUi.Recent[0].Subsets).Title);
        Assert.True(steamUi.Recent[1].HasBreakdown);
        Assert.False(steamUi.Recent[1].BaseCompleted);
        Assert.False(steamUi.Recent[1].IsCompleted);

        var xboxHecho = Entrada("halo", Platform.Xbox, progreso: new(50, 50), actividad: Fecha);
        var xboxUi = BuildProfileUi(Cuenta(Platform.Xbox), [xboxHecho], Zona);
        Assert.True(xboxUi.Recent[0].HasBreakdown);
        Assert.True(xboxUi.Recent[0].BaseCompleted);

        var raMaster = Entrada("sonic", Platform.RetroAchievements, progreso: new(29, 30), dlc: new(1, 5),
            premio: new(RaAwardKind.Mastered, Fecha), actividad: Fecha);
        var raUi = BuildProfileUi(Cuenta(Platform.RetroAchievements), [raMaster], Zona);
        Assert.True(raUi.Recent[0].HasBreakdown);
        Assert.True(raUi.Recent[0].BaseCompleted);
        Assert.True(raUi.Recent[0].IsCompleted);
    }

    [Fact]
    public void RecentAllAndTakeRecentSupportCustomLimitsAndAll()
    {
        GameListEntry[] juegos =
        [
            .. Enumerable.Range(1, 25).Select(i => Entrada($"g{i}", Platform.Xbox, progreso: new(i, 30), actividad: 1_000_000L * i)),
            Entrada("sin-actividad", Platform.Xbox),
        ];
        var ui = BuildProfileUi(Cuenta(Platform.Xbox), juegos, Zona);
        Assert.Equal(8, ui.Recent.Count);
        Assert.Equal(25, ui.RecentAll.Count);
        Assert.Equal("g25", ui.RecentAll[0].Title);
        Assert.Equal("g1", ui.RecentAll[^1].Title);

        var diez = TakeRecent(ui.RecentAll, 10);
        Assert.Equal(10, diez.Count);
        Assert.Equal("g25", diez[0].Title);
        Assert.Equal("g16", diez[^1].Title);

        var veinte = TakeRecent(ui.RecentAll, 20);
        Assert.Equal(20, veinte.Count);

        var cincuenta = TakeRecent(ui.RecentAll, 50);
        Assert.Equal(25, cincuenta.Count);

        var todos = TakeRecent(ui.RecentAll, null);
        Assert.Equal(25, todos.Count);

        Assert.Empty(TakeRecent([], 10));
    }

    [Fact]
    public void ConsoleBadgesParseMultiPlatformEntriesAndMapIcons()
    {
        var xbox = ConsoleBadges(Platform.Xbox, "PC, Xbox One, Xbox Series X|S");
        Assert.Equal<ProfileConsoleBadgeUi>(
        [
            new("PC", "pc"),
            new("Xbox One", "xboxone"),
            new("Xbox Series X|S", "xboxseries"),
        ], xbox);

        var psn = ConsoleBadges(Platform.Psn, "PS5,PSPC,PSVITA");
        Assert.Equal<ProfileConsoleBadgeUi>(
        [
            new("PS5", "ps5"),
            new("PC", "pc"),
            new("PS Vita", "psvita"),
        ], psn);

        var ra = ConsoleBadges(Platform.RetroAchievements, "SNES/Super Famicom");
        Assert.Equal(new ProfileConsoleBadgeUi("SNES/Super Famicom", "snes"), Assert.Single(ra));

        var steam = ConsoleBadges(Platform.Steam, null);
        Assert.Equal(new ProfileConsoleBadgeUi("PC", "pc"), Assert.Single(steam));
    }

    [Fact]
    public void ConsoleBadgesMapCatalogPlatformNames()
    {
        var catálogo = ConsoleBadges(Platform.Steam, "PC (Microsoft Windows), Nintendo Switch, Nintendo Switch 2, Steam, Android");
        Assert.Equal<ProfileConsoleBadgeUi>(
        [
            new("PC", "pc"),
            new("Nintendo Switch", "switch"),
            new("Nintendo Switch 2", "switch2"),
            new("Steam", "steam"),
            new("Móvil", "mobile"),
        ], catálogo);
    }

    private static GameListEntry Entrada(string título, Platform plataforma = Platform.Steam, Progress? progreso = null,
        Progress? dlc = null, long? platino = null, RaGameAward? premio = null, long? actividad = null,
        string? subplataforma = null, int? minutos = null, long? últimaSesión = null, int raros = 0, double? rarezaMedia = null,
        RaGameAward[]? premiosSubsets = null) =>
        new(new Game(new GameKey(plataforma, título), título, $"cover-{título}", null, subplataforma, últimaSesión, minutos),
            true, progreso ?? new(0, 10), dlc ?? new(0, 0), 0, [], null, platino, null, null, null, premio, premiosSubsets ?? [],
            actividad, raros, rarezaMedia);

    private static Account Cuenta(Platform plataforma, Dictionary<string, string>? datos = null) =>
        new(plataforma, "id", "user", "avatar", datos ?? []);
}
