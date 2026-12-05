// Puerto de apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/home/HomeViewModelsTest.kt.
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Home;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Profile;
using Logros.Presentation.Tests.Fakes;
using Xunit;
using static Logros.Presentation.Tests.Fakes.DatosDeContenido;

namespace Logros.Presentation.Tests;

public sealed class HomeViewModelTests
{
    private static readonly DateTimeOffset Ahora = DateTimeOffset.FromUnixTimeMilliseconds(10_000_000);
    private const long Hora = 3_600_000;

    [Fact]
    public async Task Home_reacts_to_new_game_and_error()
    {
        using var host = TestCores.OpenTemp();
        await host.WriteAsync(core => core.UpsertAccount(Cuenta(Platform.Psn, "Juan")));
        using var vm = Crear(host);
        var inicial = await Estado(vm, _ => true);
        Assert.Empty(inicial.Recent);
        Assert.Empty(inicial.Alerts);

        await host.WriteAsync(core => core.SaveGameSummary(Juego(Platform.Psn, "1", "Nuevo"), null,
            Ahora.ToUnixTimeMilliseconds(), new(1, 4)));
        Assert.Equal("Nuevo", Assert.Single((await Estado(vm, s => s.Recent.Count > 0)).Recent).Title);

        await host.WriteAsync(core =>
            core.SetSyncError(Platform.Psn, new(SyncErrorKind.Network, null, Ahora.ToUnixTimeMilliseconds())));
        Assert.Equal(Platform.Psn, Assert.Single((await Estado(vm, s => s.Alerts.Count > 0)).Alerts).Platform);
    }

    [Fact]
    public async Task Home_status_ticks_with_clock()
    {
        using var host = TestCores.OpenTemp();
        await host.WriteAsync(core =>
        {
            core.UpsertAccount(Cuenta(Platform.Psn, "Juan"));
            core.SetSyncState(Platform.Psn, Ahora.ToUnixTimeMilliseconds());
        });
        var reloj = Reloj(Ahora);
        using var vm = Crear(host, reloj);
        var antes = await Estado(vm, _ => true);
        Assert.Contains("sincronizado", antes.StatusText);

        reloj.Advance(TimeSpan.FromMinutes(5));
        var después = await Estado(vm, s => s.StatusText.Contains("5 min", StringComparison.Ordinal));
        Assert.Contains("5 min", después.StatusText);
        Assert.Same(antes.Platforms, después.Platforms);
        Assert.Same(antes.Recent, después.Recent);
        Assert.Same(antes.Featured, después.Featured);
    }

    [Fact]
    public async Task Featured_steps_within_the_list()
    {
        using var host = TestCores.OpenTemp();
        await SembrarDestacados(host);
        using var vm = Crear(host);
        await Estado(vm, s => s.Featured.Count == 3);

        vm.StepFeatured(-1);
        Assert.Equal(0, vm.FeaturedIndex);
        for (var i = 0; i < 5; i++)
            vm.StepFeatured(1);
        Assert.Equal(2, await Índice(vm, 2));

        vm.StepFeatured(-1);
        Assert.Equal(1, await Índice(vm, 1));
        vm.ResetFeatured();
        Assert.Equal(0, await Índice(vm, 0));
    }

    [Fact]
    public async Task Featured_follows_the_game_when_the_list_is_reordered()
    {
        using var host = TestCores.OpenTemp();
        await SembrarDestacados(host);
        using var vm = Crear(host);
        var inicial = await Estado(vm, s => s.Featured.Count == 3);
        var segundo = inicial.Featured[1].Key;
        vm.StepFeatured(1);
        await Índice(vm, 1);

        await host.WriteAsync(core => core.SaveGameSummary(Juego(Platform.Psn, "2", "J2"), null,
            Ahora.ToUnixTimeMilliseconds() + Hora, new(2, 4)));

        var reordenado = await Estado(vm, s => s.Featured[0].Key == segundo);
        Assert.Equal(0, reordenado.FeaturedIndex);
        Assert.Equal(segundo, reordenado.FeaturedKey);
        Assert.Equal(0, await Índice(vm, 0));
        vm.StepFeatured(1);
        Assert.Equal(1, await Índice(vm, 1));
    }

    [Fact]
    public async Task Weekly_activity_counts_yesterday_in_the_last_bucket()
    {
        using var host = TestCores.OpenTemp();
        var ahora = new DateTimeOffset(2024, 1, 10, 12, 0, 0, TimeSpan.Zero);
        var juego = Juego(Platform.Psn, "1", "J1");
        var logro = Logro(juego, "a1", tipo: Tier.Gold, puntos: 10);
        await host.WriteAsync(core =>
        {
            core.UpsertAccount(Cuenta(Platform.Psn, "Juan"));
            core.SaveGameDetail(Detalle(juego, ahora.ToUnixTimeMilliseconds(), [logro],
                [new(logro.Key, ahora.AddDays(-1).ToUnixTimeMilliseconds(), null)]));
        });
        using var vm = Crear(host, Reloj(ahora));

        var estado = await Estado(vm, s => s.WeeklyActivity.Sum() > 0);
        Assert.Equal(1, estado.WeeklyActivity[^1]);
        Assert.Equal(1, estado.WeeklyActivity.Sum());
        Assert.Equal(juego.Key, Assert.Single(estado.Activity).Key);
    }

    [Fact]
    public async Task Profile_is_null_when_unlinked()
    {
        using var host = TestCores.OpenTemp();
        await host.WriteAsync(core =>
        {
            core.UpsertAccount(Cuenta(Platform.Psn, "user-PSN"));
            core.SaveGameSummary(Juego(Platform.Psn, "1", "Mío"), null, Ahora.ToUnixTimeMilliseconds(), new(1, 4));
        });
        var ui = new ImmediateDispatcher();
        using var steam = new ProfileViewModel(host, ui, Reloj(Ahora), Platform.Steam, TimeZoneInfo.Utc);
        using var psn = new ProfileViewModel(host, ui, Reloj(Ahora), Platform.Psn, TimeZoneInfo.Utc);
        Assert.Equal("user-PSN", (await Perfil(psn, s => s is not null))!.Username);
        Assert.Null(steam.State);

        await host.WriteAsync(core => core.ClearPlatform(Platform.Psn));
        Assert.Null(await Perfil(psn, s => s is null));
        await host.WriteAsync(core => core.UpsertAccount(Cuenta(Platform.Psn, "otra")));
        Assert.Equal("otra", (await Perfil(psn, s => s is not null))!.Username);
        Assert.Null(steam.State);
    }

    [Fact]
    public async Task Profile_updates_after_sync()
    {
        using var host = TestCores.OpenTemp();
        await host.WriteAsync(core => core.UpsertAccount(Cuenta(Platform.Psn, "Juan")));
        using var vm = new ProfileViewModel(host, new ImmediateDispatcher(), Reloj(Ahora), Platform.Psn,
            TimeZoneInfo.Utc);
        Assert.Empty((await Perfil(vm, s => s is not null))!.Recent);
        await host.WriteAsync(core =>
        {
            core.SaveGameSummary(Juego(Platform.Xbox, "2", "Ajeno"), null, Ahora.ToUnixTimeMilliseconds(), new(1, 4));
            core.SaveGameSummary(Juego(Platform.Psn, "1", "Mío"), null, Ahora.ToUnixTimeMilliseconds(), new(1, 4));
        });
        Assert.Equal("Mío", Assert.Single((await Perfil(vm, s => s?.Recent.Count > 0))!.Recent).Title);
    }

    [Fact]
    public async Task State_includes_art_and_activity()
    {
        using var host = TestCores.OpenTemp();
        var juego = Juego(Platform.Psn, "1", "Mío");
        await host.WriteAsync(core =>
        {
            core.UpsertAccount(Cuenta(Platform.Psn, "Juan"));
            core.SaveGameSummary(juego, null, Ahora.ToUnixTimeMilliseconds(), new(1, 4));
            core.SaveArtFound(juego.Key, new(7, "hero", "logo", "portrait", "thumb"), Ahora.ToUnixTimeMilliseconds());
        });
        using var vm = Crear(host);

        var estado = await Estado(vm, s => s.Featured.Count > 0);
        var destacado = Assert.Single(estado.Featured);
        Assert.Equal("hero", destacado.HeroUrl);
        Assert.Equal("logo", destacado.LogoUrl);
        Assert.Equal("thumb", Assert.Single(estado.Recent).PortraitUrl);
        Assert.Equal("Hola, Juan", estado.Greeting);
        Assert.Equal(12, estado.WeeklyActivity.Count);
        Assert.Empty(estado.Activity);
    }

    [Fact]
    public async Task Greeting_and_steam_showcase_react_to_user_preferences()
    {
        using var host = TestCores.OpenTemp();
        await host.WriteAsync(core =>
        {
            core.UpsertAccount(Cuenta(Platform.Psn, "JugadorPSN"));
            core.UpsertAccount(Cuenta(Platform.Steam, "JugadorSteam"));
            core.SaveGameSummary(Juego(Platform.Steam, "10", "Alfa"), null, Ahora.ToUnixTimeMilliseconds(), new(10, 10));
            core.SaveGameSummary(Juego(Platform.Steam, "20", "Beta"), null, Ahora.ToUnixTimeMilliseconds() - Hora,
                new(10, 10));
        });
        using var inicio = Crear(host);
        using var steam = new ProfileViewModel(host, new ImmediateDispatcher(), Reloj(Ahora), Platform.Steam,
            TimeZoneInfo.Utc);

        Assert.Equal("Hola, JugadorPSN", (await Estado(inicio, _ => true)).Greeting);
        await host.WriteAsync(core => core.SetPrimaryPlatform(Platform.Steam));
        Assert.Equal("Hola, JugadorSteam", (await Estado(inicio, s => s.Greeting == "Hola, JugadorSteam")).Greeting);
        var inicial = Assert.IsType<ProfileUi.Steam>(await Perfil(steam, s => s is not null));
        Assert.Equal(["Alfa", "Beta"], inicial.Showcase.Select(juego => juego.Title));

        await host.WriteAsync(core => core.SetSteamShowcase(["20", "10"]));
        var editado = Assert.IsType<ProfileUi.Steam>(await Perfil(steam,
            s => s is ProfileUi.Steam perfil && perfil.Showcase.FirstOrDefault()?.Title == "Beta"));
        Assert.Equal(["Beta", "Alfa"], editado.Showcase.Select(juego => juego.Title));
    }

    private static FakeTimeProvider Reloj(DateTimeOffset ahora)
    {
        var reloj = new FakeTimeProvider();
        reloj.Advance(ahora - DateTimeOffset.UnixEpoch);
        return reloj;
    }

    private static HomeViewModel Crear(CoreHost host, TimeProvider? reloj = null) =>
        new(host, new ImmediateDispatcher(), reloj ?? Reloj(Ahora), TimeZoneInfo.Utc);

    private static async Task<HomeUi> Estado(HomeViewModel vm, Func<HomeUi, bool> condición) =>
        (await vm.LeerCuando(nameof(vm.State), () => vm.State, estado => estado is not null && condición(estado)))!;

    private static Task<int> Índice(HomeViewModel vm, int índice) =>
        vm.LeerCuando(nameof(vm.FeaturedIndex), () => vm.FeaturedIndex, valor => valor == índice);

    private static Task<ProfileUi?> Perfil(ProfileViewModel vm, Func<ProfileUi?, bool> condición) =>
        vm.LeerCuando(nameof(vm.State), () => vm.State, condición);

    private static Task SembrarDestacados(CoreHost host) => host.WriteAsync(core =>
    {
        core.UpsertAccount(Cuenta(Platform.Psn, "Juan"));
        for (var i = 1; i <= 3; i++)
            core.SaveGameSummary(Juego(Platform.Psn, $"{i}", $"J{i}"), null,
                Ahora.ToUnixTimeMilliseconds() - i * Hora, new(1, 4));
    });
}
