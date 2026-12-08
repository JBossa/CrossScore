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
        Assert.Equal("17,2 h · última sesión 19/11/2026", fila.Detail);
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

    private static GameListEntry Entrada(string título, Platform plataforma = Platform.Steam, Progress? progreso = null,
        Progress? dlc = null, long? platino = null, RaGameAward? premio = null, long? actividad = null,
        string? subplataforma = null, int? minutos = null, long? últimaSesión = null, int raros = 0, double? rarezaMedia = null) =>
        new(new Game(new GameKey(plataforma, título), título, $"cover-{título}", null, subplataforma, últimaSesión, minutos),
            true, progreso ?? new(0, 10), dlc ?? new(0, 0), 0, [], null, platino, null, null, null, premio, actividad, raros, rarezaMedia);

    private static Account Cuenta(Platform plataforma, Dictionary<string, string>? datos = null) =>
        new(plataforma, "id", "user", "avatar", datos ?? []);
}
