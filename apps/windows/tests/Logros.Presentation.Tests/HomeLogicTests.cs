// Puerto de apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/home/HomeLogicTest.kt.
using System.Globalization;
using Logros.Core.Ffi;
using Logros.Presentation.Games;
using Logros.Presentation.Home;
using Logros.Presentation.Shell;
using Xunit;
using static Logros.Presentation.Home.HomeLogic;

namespace Logros.Presentation.Tests;

public class HomeLogicTests
{
    private const long Ahora = 1_000_000_000;

    [Fact]
    public void KpisFollowDefinitions()
    {
        GameListEntry[] juegos =
        [
            Entrada("psn", Platform.Psn, new Progress(5, 10), platino: Ahora),
            Entrada("ra", Platform.RetroAchievements, new Progress(10, 10), premio: new(RaAwardKind.Mastered, Ahora)),
            Entrada("steam", Platform.Steam, new Progress(10, 10), new Progress(1, 4)),
            Entrada("none"),
        ];
        var kpis = Construir(juegos: juegos).Kpis;
        Assert.Equal("83%", kpis.MeanCompletion);
        Assert.Equal(83.33, kpis.MeanPercent!.Value, tolerance: 0.01);
        Assert.Equal("3", kpis.PlatinumOrFull);
        Assert.Equal("1", kpis.Completed);
        Assert.Equal("26", kpis.TotalUnlocks);
    }

    [Fact]
    public void KpiCompletedFollowsCoreFullyCompletedForRaSubsets()
    {
        GameListEntry[] juegos =
        [
            // Masterizado con subsets pendientes: en RA los subsets no condicionan el premio del juego.
            Entrada("ra-master", Platform.RetroAchievements, new Progress(10, 10), new Progress(2, 8),
                premio: new(RaAwardKind.Mastered, Ahora)),
            // Masterizado y luego revisado (base incompleto): el premio manda.
            Entrada("ra-revisado", Platform.RetroAchievements, new Progress(9, 10), premio: new(RaAwardKind.Completed, Ahora)),
            // Base al 100% pero solo terminado: no cuenta como completo.
            Entrada("ra-beaten", Platform.RetroAchievements, new Progress(10, 10), premio: new(RaAwardKind.BeatenHardcore, Ahora)),
            Entrada("ra-sin-premio", Platform.RetroAchievements, new Progress(10, 10), new Progress(1, 4)),
            Entrada("steam-dlc", Platform.Steam, new Progress(10, 10), new Progress(1, 4)),
            Entrada("steam-todo", Platform.Steam, new Progress(10, 10), new Progress(4, 4)),
        ];
        Assert.Equal("3", Construir(juegos: juegos).Kpis.Completed);
    }

    [Fact]
    public void RaPlatformSummaryCountsBaseAndSubsetMasteries()
    {
        GameListEntry[] juegos =
        [
            Entrada("r1", Platform.RetroAchievements, new Progress(10, 10), premio: new(RaAwardKind.Mastered, Ahora),
                premiosSubsets: [new(RaAwardKind.Mastered, Ahora), new(RaAwardKind.Completed, Ahora)]),
            Entrada("r2", Platform.RetroAchievements, new Progress(5, 10), premio: new(RaAwardKind.BeatenHardcore, Ahora),
                premiosSubsets: [new(RaAwardKind.Mastered, Ahora)]),
            Entrada("r3", Platform.RetroAchievements, new Progress(5, 10), premio: new(RaAwardKind.Completed, Ahora)),
        ];
        var línea = Assert.Single(Construir([Cuenta(Platform.RetroAchievements)], juegos).Platforms).Line;
        Assert.Equal("3 masterizados", línea);
    }

    [Fact]
    public void NoAccounts()
    {
        var ui = Construir();
        Assert.Null(ui.Greeting);
        Assert.Equal(new HomeKpis("—", "0", "0", "0", null), ui.Kpis);
        Assert.Empty(ui.Platforms);
        Assert.Empty(ui.Recent);
        Assert.Empty(ui.Alerts);
        Assert.Null(ui.FeaturedKey);
        Assert.Equal(Enumerable.Repeat(0, 12), ui.WeeklyActivity);
        Assert.Equal("0 plataformas · sin sincronizar", ui.StatusText);
    }

    [Fact]
    public void IdentityPrefersPsn()
    {
        var ui = Construir([Cuenta(Platform.Xbox, "x"), Cuenta(Platform.Psn, "p"), Cuenta(Platform.Steam, "s")]);
        Assert.Equal("Hola, p", ui.Greeting);
        Assert.Equal("avatar-p", ui.Platforms[0].AvatarUrl);
        Assert.Equal([Platform.Psn, Platform.Steam, Platform.Xbox], ui.Platforms.Select(p => p.Platform));
    }

    [Fact]
    public void IdentityFallsBackInOrder()
    {
        var xbox = Cuenta(Platform.Xbox, "x");
        var ra = Cuenta(Platform.RetroAchievements, "r");
        var steam = Cuenta(Platform.Steam, "s");
        Assert.Equal("Hola, s", Construir([xbox, ra, steam]).Greeting);
        Assert.Equal("Hola, r", Construir([xbox, ra]).Greeting);
        Assert.Equal("Hola, x", Construir([xbox]).Greeting);
    }

    [Fact]
    public void BackgroundsComeFromSteam()
    {
        var ui = Construir([Cuenta(Platform.Steam, datos: new()
        {
            ["backgroundMp4"] = "v.mp4", ["backgroundImage"] = "i.jpg", ["backgroundWebm"] = "v.webm",
        })]);
        Assert.Equal("v.mp4", ui.BackgroundVideoUrl);
        Assert.Equal("i.jpg", ui.BackgroundImageUrl);
        Assert.Null(Construir().BackgroundVideoUrl);
    }

    [Fact]
    public void ProfileLinesPerPlatform()
    {
        Account[] cuentas =
        [
            Cuenta(Platform.Psn, datos: new() { ["level"] = "393", ["platinum"] = "90" }),
            Cuenta(Platform.Steam, datos: new() { ["level"] = "18" }),
            Cuenta(Platform.RetroAchievements, datos: new() { ["TotalPoints"] = "2140" }),
            Cuenta(Platform.Xbox, datos: new() { ["gamerscore"] = "18611" }),
        ];
        GameListEntry[] juegos =
        [
            .. Enumerable.Range(0, 11).Select(i => Entrada($"s{i}", Platform.Steam, new Progress(10, 10))),
            .. Enumerable.Range(0, 4).Select(i => Entrada($"r{i}", Platform.RetroAchievements,
                new Progress(5, 10), premio: new(RaAwardKind.Mastered, Ahora))),
            .. Enumerable.Range(0, 9).Select(i => Entrada($"x{i}", Platform.Xbox, new Progress(10, 10))),
        ];
        var líneas = Construir(cuentas, juegos).Platforms.ToDictionary(p => p.Platform, p => p.Line);
        Assert.Equal("Nivel 393 · ◆ 90", líneas[Platform.Psn]);
        Assert.Equal("Nivel 18 · 11 al 100%", líneas[Platform.Steam]);
        Assert.Equal("2.140 pts · 4 masterizados", líneas[Platform.RetroAchievements]);
        Assert.Equal("18.611 G · 9 completos", líneas[Platform.Xbox]);

        var vacías = Construir(Enum.GetValues<Platform>().Select(p => Cuenta(p)).ToArray(), juegos)
            .Platforms.ToDictionary(p => p.Platform, p => p.Line);
        Assert.Equal("", vacías[Platform.Psn]);
        Assert.Equal("11 al 100%", vacías[Platform.Steam]);
        Assert.Equal("4 masterizados", vacías[Platform.RetroAchievements]);
        Assert.Equal("9 completos", vacías[Platform.Xbox]);
    }

    [Fact]
    public void RecentTakesTwelveWithActivity()
    {
        GameListEntry[] juegos =
        [
            Entrada("noact"),
            .. Enumerable.Range(1, 14).Select(i => Entrada($"g{i}", progreso: new(1, 7), actividad: 5_000,
                subplataforma: i == 1 ? "PS5" : null)),
        ];
        var recientes = Construir(juegos: juegos).Recent;
        Assert.Equal(12, recientes.Count);
        Assert.Equal("g1", recientes[0].Title);
        Assert.Equal("g12", recientes[^1].Title);
        Assert.Equal("PS5 · 14%", recientes[0].Caption);
        Assert.Equal("Steam · 14%", recientes[1].Caption);
        Assert.Equal("cover-g1", recientes[0].CoverUrl);
    }

    [Fact]
    public void AlertsForEachError()
    {
        Dictionary<Platform, SyncError> errores = new()
        {
            [Platform.Xbox] = new(SyncErrorKind.Network, "Detalle de la red", Ahora),
            [Platform.RetroAchievements] = new(SyncErrorKind.Unauthorized, null, Ahora),
            [Platform.Psn] = new(SyncErrorKind.Unauthorized, "Token caducado.", Ahora),
            [Platform.Steam] = new(SyncErrorKind.RateLimited, null, Ahora),
        };
        Assert.Equal<SyncAlertUi>(
        [
            new(Platform.Psn, "Token caducado."),
            new(Platform.Steam, "No se pudo sincronizar Steam."),
            new(Platform.RetroAchievements, "Vuelve a vincular RA."),
            new(Platform.Xbox, "No se pudo sincronizar Xbox."),
        ], Construir(errores: errores).Alerts);
    }

    [Fact]
    public void SyncAgoBuckets()
    {
        string Hace(long segundos) => ShellLogic.SyncAgo(Ahora - segundos * 1_000, Ahora);
        Assert.Equal("un momento", Hace(30));
        Assert.Equal("5 min", Hace(300));
        Assert.Equal("2 h", Hace(7_200));
        Assert.Equal("1 día", Hace(86_400));
        Assert.Equal("3 días", Hace(3 * 86_400));
        Assert.Equal("sin sincronizar", ShellLogic.SyncAgo(null, Ahora));
        Assert.Equal("un momento", Hace(-100));
    }

    [Fact]
    public void StatusTextPluralization()
    {
        var psn = Cuenta(Platform.Psn);
        var steam = Cuenta(Platform.Steam);
        var una = Construir([psn], sync: new() { [Platform.Psn] = Ahora - 300_000 });
        var dos = Construir([psn, steam], sync: new()
        {
            [Platform.Psn] = Ahora - 7_200_000,
            [Platform.Steam] = Ahora - 60_000,
        });
        Assert.Equal("1 plataforma · sincronizado hace 5 min", una.StatusText);
        Assert.Equal("2 plataformas · sincronizado hace 1 min", dos.StatusText);
        Assert.Equal("2 plataformas · sin sincronizar", Construir([psn, steam]).StatusText);
    }

    [Fact]
    public void MainIdentityPrefersPsn()
    {
        Assert.Equal(Platform.Psn, MainIdentity([Cuenta(Platform.Steam), Cuenta(Platform.Psn)])?.Platform);
        Assert.Equal(Platform.Xbox, MainIdentity([Cuenta(Platform.Xbox)])?.Platform);
        Assert.Null(MainIdentity([]));
    }

    [Fact]
    public void MainIdentityRespectsPreferredAndFallsBackWhenMissing()
    {
        Account[] cuentas = [Cuenta(Platform.Psn, "psn"), Cuenta(Platform.Steam, "steam"), Cuenta(Platform.Xbox, "xbox")];
        Assert.Equal(Platform.Xbox, MainIdentity(cuentas, preferred: Platform.Xbox)?.Platform);
        Assert.Equal(Platform.Steam, MainIdentity(cuentas, preferred: Platform.Steam)?.Platform);
        Assert.Equal(Platform.Psn, MainIdentity(cuentas, preferred: Platform.RetroAchievements)?.Platform);
        Assert.Equal(Platform.Psn, MainIdentity(cuentas, preferred: null)?.Platform);
        var ui = BuildHomeUi(cuentas, [], new Dictionary<Platform, long>(), new Dictionary<Platform, SyncError>(),
            Ahora, preferredPrimary: Platform.Xbox);
        Assert.Equal("Hola, xbox", ui.Greeting);
    }

    [Fact]
    public void WeeklyCountsGroupsByMondayWeeks()
    {
        var ahora = Instante("2026-11-26T12:00:00Z");
        var domingo = Instante("2026-11-22T23:00:00Z");
        var lunes = Instante("2026-11-23T00:30:00Z");
        var zona = TimeZoneInfo.Utc;
        var cuentas = WeeklyCounts([domingo, lunes, lunes, ahora], ahora, zona);
        Assert.Equal(12, Weeks);
        Assert.Equal(12, cuentas.Count);
        Assert.Equal(1, cuentas[10]);
        Assert.Equal(3, cuentas[11]);
        Assert.Equal(4, cuentas.Sum());
        Assert.Equal(0, WeeklyCounts([Instante("2026-01-01T00:00:00Z")], ahora, zona).Sum());

        var bogotá = TimeZoneInfo.FindSystemTimeZoneById("SA Pacific Standard Time");
        var inicio = Instante("2026-11-23T05:00:00Z");
        Assert.Equal(inicio, WeeklySince(ahora, bogotá, weeks: 1));
        Assert.Equal([1, 1], WeeklyCounts([lunes, inicio], ahora, bogotá, weeks: 2));
        Assert.Equal([1], WeeklyCounts([inicio - 1, inicio], ahora, bogotá, weeks: 1));
    }

    [Fact]
    public void WeeklySinceUsesTheFirstValidInstantWhenMidnightIsSkipped()
    {
        var salto = TimeZoneInfo.TransitionTime.CreateFixedDateRule(new DateTime(1, 1, 1, 23, 30, 30), 11, 22);
        var vuelta = TimeZoneInfo.TransitionTime.CreateFixedDateRule(new DateTime(1, 1, 1, 2, 0, 0), 12, 15);
        var regla = TimeZoneInfo.AdjustmentRule.CreateAdjustmentRule(
            new DateTime(2026, 1, 1), new DateTime(2026, 12, 31), TimeSpan.FromHours(1), salto, vuelta);
        var zona = TimeZoneInfo.CreateCustomTimeZone("Salto de medianoche", TimeSpan.Zero, "Zona de prueba",
            "Hora habitual", "Hora de verano", [regla]);
        var ahora = Instante("2026-11-26T12:00:00Z");
        var inicio = Instante("2026-11-22T23:30:30Z");

        Assert.Equal(inicio, WeeklySince(ahora, zona, weeks: 1));
        Assert.Equal([1], WeeklyCounts([inicio - 1, inicio], ahora, zona, weeks: 1));
    }

    [Fact]
    public void FeaturedTakesFiveMostRecentWithArt()
    {
        var juegos = Enumerable.Range(1, 7)
            .Select(i => Entrada($"g{i}", progreso: new(i, 20), actividad: Ahora - i * 1_000)).ToArray();
        Dictionary<GameKey, GameArt> arte = new()
        {
            [juegos[0].Game.Key] = Arte("a"),
            [juegos[2].Game.Key] = Arte("c"),
        };
        var ui = BuildHomeUi([], juegos, new Dictionary<Platform, long>(), new Dictionary<Platform, SyncError>(), Ahora, arte);
        Assert.Equal(["g1", "g2", "g3", "g4", "g5"], ui.Featured.Select(juego => juego.Title));
        Assert.Equal("a", ui.Featured[0].HeroUrl);
        Assert.Null(ui.Featured[1].HeroUrl);
        Assert.Equal("c", ui.Featured[2].HeroUrl);
        Assert.Equal("logo-c", ui.Featured[2].LogoUrl);
        Assert.Equal("5% · 1/20", ui.Featured[0].ProgressText);
        Assert.Equal("thumb-a", ui.Recent[0].PortraitUrl);
        Assert.Equal(juegos[0].Game.Key, ui.FeaturedKey);
        Assert.Equal(juegos[2].Game.Key, (ui with { FeaturedIndex = 2 }).FeaturedKey);
    }

    [Fact]
    public void FeaturedBannerFollowsTheSameOrderAsTheGameDetail()
    {
        var juegos = Enumerable.Range(1, 4)
            .Select(i => Entrada($"g{i}", progreso: new(i, 20), actividad: Ahora - i * 1_000)).ToArray();
        Dictionary<GameKey, GameArt> arte = new()
        {
            [juegos[0].Game.Key] = Arte("sgdb-1"),
            [juegos[1].Game.Key] = Arte("sgdb-2"),
            [juegos[2].Game.Key] = Arte("sgdb-3") with { HeroUrl = null },
        };
        Dictionary<GameKey, BannerSources> banners = new()
        {
            [juegos[1].Game.Key] = new("propio-2", "nativo-2", "igdb-2"),
            [juegos[2].Game.Key] = new(null, null, "igdb-3"),
            [juegos[3].Game.Key] = new(null, "nativo-4", "igdb-4"),
        };

        var ui = BuildHomeUi([], juegos, new Dictionary<Platform, long>(), new Dictionary<Platform, SyncError>(), Ahora, arte,
            banners: banners);

        Assert.Equal(["sgdb-1", "propio-2", "igdb-3", "nativo-4"], ui.Featured.Select(juego => juego.HeroUrl));
    }

    [Fact]
    public void FeaturedCandidatesAreTheFiveMostRecentlyActiveGames()
    {
        var juegos = Enumerable.Range(1, 7)
            .Select(i => Entrada($"g{i}", progreso: new(i, 20), actividad: i == 2 ? null : Ahora - i * 1_000)).ToArray();

        Assert.Equal(["g1", "g3", "g4", "g5", "g6"], FeaturedCandidates(juegos).Select(juego => juego.Game.Title));
    }

    [Fact]
    public void FeaturedProgressTextWithoutTotal()
    {
        var ui = Construir(juegos: [Entrada("g", progreso: new(3, 0), actividad: Ahora)]);
        Assert.Equal("3 logros", Assert.Single(ui.Featured).ProgressText);
    }

    [Fact]
    public void NextGoalPicksFewestRemaining()
    {
        GameListEntry[] juegos =
        [
            Entrada("Dieciocho", progreso: new(18, 20), actividad: Ahora),
            Entrada("Nueve", progreso: new(9, 10), actividad: Ahora - 5_000),
        ];
        var objetivo = NextGoal(juegos, new Dictionary<GameKey, GameArt> { [juegos[1].Game.Key] = Arte("n") });
        Assert.NotNull(objetivo);
        Assert.Equal("Te falta 1 logro para completar Nueve", objetivo.Text);
        Assert.Equal(0.9f, objetivo.Fraction, tolerance: 0.001f);
        Assert.Equal("thumb-n", objetivo.PortraitUrl);
        Assert.Equal("Te faltan 2 logros para completar Dieciocho",
            NextGoal([juegos[0]], new Dictionary<GameKey, GameArt>())?.Text);
    }

    [Fact]
    public void NextGoalTieGoesToMostRecent()
    {
        GameListEntry[] juegos =
        [
            Entrada("Reciente", progreso: new(8, 10), actividad: Ahora),
            Entrada("Viejo", progreso: new(18, 20), actividad: Ahora - 9_000),
        ];
        Assert.Equal("Reciente", NextGoal(juegos, new Dictionary<GameKey, GameArt>())?.Title);
    }

    [Fact]
    public void NextGoalNoneWhenAllCompleteOrUnstarted()
    {
        GameListEntry[] juegos = [Entrada("lleno", progreso: new(10, 10)), Entrada("nada")];
        Assert.Null(NextGoal(juegos, new Dictionary<GameKey, GameArt>()));
        Assert.Null(Construir(juegos: juegos).NextGoal);
    }

    [Fact]
    public void NextGoalSkipsCompletedGames()
    {
        GameListEntry[] juegos =
        [
            Entrada("Masterizado", Platform.RetroAchievements, new Progress(9, 10), premio: new(RaAwardKind.Mastered, Ahora)),
            Entrada("Completado", Platform.RetroAchievements, new Progress(8, 10), premio: new(RaAwardKind.Completed, Ahora)),
            Entrada("Platino", Platform.Psn, new Progress(40, 41), platino: Ahora),
            Entrada("Batido", Platform.RetroAchievements, new Progress(6, 10), premio: new(RaAwardKind.BeatenHardcore, Ahora)),
            Entrada("Lejano", progreso: new(1, 10)),
        ];
        Assert.Equal("Batido", NextGoal(juegos, new Dictionary<GameKey, GameArt>())?.Title);
        Assert.Null(NextGoal(juegos[..3], new Dictionary<GameKey, GameArt>()));
    }

    [Fact]
    public void RecientesYDestacadosUsanElCriterioDeCompletadoDeLaBiblioteca()
    {
        GameListEntry[] juegos =
        [
            Entrada("Platino", Platform.Psn, new(40, 41), platino: Ahora, actividad: Ahora),
            Entrada("Masterizado", Platform.RetroAchievements, new(8, 10), dlc: new(1, 3),
                premio: new(RaAwardKind.Mastered, Ahora), actividad: Ahora),
            Entrada("Batido", Platform.RetroAchievements, new(10, 10),
                premio: new(RaAwardKind.BeatenHardcore, Ahora), actividad: Ahora),
            Entrada("Steam con DLC pendiente", Platform.Steam, new(10, 10), dlc: new(1, 2), actividad: Ahora),
            Entrada("Xbox", Platform.Xbox, new(10, 10), actividad: Ahora),
        ];

        var ui = Construir(juegos: juegos);
        bool[] completados = [true, true, false, false, true];
        Assert.Equal(completados, ui.Recent.Select(juego => juego.IsCompleted));
        Assert.Equal(completados, ui.Featured.Select(juego => juego.IsCompleted));
        Assert.Equal("Platino · Completado", ui.Recent[0].AccessibleName);
        Assert.Equal("Batido", ui.Recent[2].AccessibleName);
    }

    [Fact]
    public void PointsTextPerPlatform()
    {
        Assert.Equal("+50 G", PointsText(Platform.Xbox, null, 50));
        Assert.Equal("+10 pts", PointsText(Platform.RetroAchievements, null, 10));
        Assert.Equal("Oro", PointsText(Platform.Psn, Tier.Gold, null));
        Assert.Equal("Platino", PointsText(Platform.Psn, Tier.Platinum, null));
        Assert.Null(PointsText(Platform.Steam, null, 5));
    }

    [Fact]
    public void PlatformSummaryOrderAndCompletion()
    {
        Account[] cuentas = [Cuenta(Platform.Xbox), Cuenta(Platform.RetroAchievements), Cuenta(Platform.Steam), Cuenta(Platform.Psn)];
        GameListEntry[] juegos =
        [
            Entrada("a", Platform.Steam, new Progress(5, 10)),
            Entrada("b", Platform.Steam, new Progress(10, 10)),
            Entrada("c", Platform.Psn, new Progress(1, 4)),
        ];
        var plataformas = Construir(cuentas, juegos).Platforms;
        Assert.Equal([Platform.Psn, Platform.Steam, Platform.RetroAchievements, Platform.Xbox], plataformas.Select(p => p.Platform));
        Assert.Equal(0.75f, plataformas[1].Completion, tolerance: 0.001f);
        Assert.Equal(0.25f, plataformas[0].Completion, tolerance: 0.001f);
        Assert.Equal(0f, plataformas[2].Completion, tolerance: 0.001f);
    }

    [Fact]
    public void GreetingAndActivity()
    {
        Assert.Null(Construir().Greeting);
        var clave = new GameKey(Platform.Xbox, "x");
        var ui = BuildHomeUi([Cuenta(Platform.Psn, "Juan")], [],
            new Dictionary<Platform, long>(), new Dictionary<Platform, SyncError>(), Ahora,
            unlocks: [new(clave, "Halo", "Logro", "i", null, 50, Ahora - 120_000, new(clave, "id-logro"))]);
        Assert.Equal("Hola, Juan", ui.Greeting);
        var fila = Assert.Single(ui.Activity);
        Assert.Equal("+50 G", fila.PointsText);
        Assert.Equal("hace 2 min", fila.AgoText);
        Assert.Equal("Halo · Xbox", fila.GameAndPlatform);
        Assert.Equal("XBOX:x:id-logro:999880000", fila.Id);
        Assert.Equal(new AchievementKey(clave, "id-logro"), fila.Logro.Clave);
    }

    [Fact]
    public void ActivityIdsAreUnique()
    {
        var clave = new GameKey(Platform.Psn, "g");
        var fecha = Ahora - 60_000;
        var steam = new GameKey(Platform.Steam, "g");
        RecentUnlock repetido = new(clave, "Juego", "Mismo", null, Tier.Bronze, null, fecha, new(clave, "id1"));
        var ui = BuildHomeUi([], [], new Dictionary<Platform, long>(), new Dictionary<Platform, SyncError>(), Ahora,
            unlocks:
            [
                repetido, repetido, repetido with { Key = new(clave, "id2"), Tier = Tier.Silver },
                repetido with { Game = steam, Key = new(steam, "id1"), Tier = null },
                repetido, repetido, repetido,
            ]);
        var ids = ui.Activity.Select(fila => fila.Id).ToArray();
        Assert.Equal(6, ActivityLimit);
        Assert.Equal(ActivityLimit, ids.Length);
        Assert.Equal(ids.Length, ids.Distinct().Count());
        Assert.Equal("PSN:g:id1:999940000", ids[0]);
        Assert.Equal("PSN:g:id1:999940000#2", ids[1]);
        Assert.Equal("PSN:g:id2:999940000", ids[2]);
    }

    private static HomeUi Construir(IReadOnlyList<Account>? cuentas = null, IReadOnlyList<GameListEntry>? juegos = null,
        Dictionary<Platform, long>? sync = null, Dictionary<Platform, SyncError>? errores = null) =>
        BuildHomeUi(cuentas ?? [], juegos ?? [], sync ?? [], errores ?? [], Ahora);

    private static GameListEntry Entrada(string título, Platform plataforma = Platform.Steam, Progress? progreso = null,
        Progress? dlc = null, long? platino = null, RaGameAward? premio = null, long? actividad = null, string? subplataforma = null,
        RaGameAward[]? premiosSubsets = null) =>
        new(new Game(new GameKey(plataforma, título), título, $"cover-{título}", null, subplataforma, null, null),
            true, progreso ?? new(0, 10), dlc ?? new(0, 0), 0, [], null, platino, null, null, null, premio, premiosSubsets ?? [],
            actividad, 0, null);

    private static Account Cuenta(Platform plataforma, string? nombre = null, Dictionary<string, string>? datos = null)
    {
        nombre ??= plataforma.ToString().ToUpperInvariant();
        return new Account(plataforma, $"id-{nombre}", nombre, $"avatar-{nombre}", datos ?? []);
    }

    private static GameArt Arte(string hero) => new(1, hero, $"logo-{hero}", $"por-{hero}", $"thumb-{hero}");

    private static long Instante(string fecha) => DateTimeOffset.Parse(fecha, CultureInfo.InvariantCulture).ToUnixTimeMilliseconds();
}
