using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Profile;
using Logros.Presentation.Tests.Fakes;
using Xunit;
using static Logros.Presentation.Tests.Fakes.DatosDeContenido;

namespace Logros.Presentation.Tests;

public sealed class ProfileViewModelTests
{
    private const long Fecha = 10_000_000;

    [Fact]
    public async Task Steam_showcase_candidates_follow_completed_steam_games()
    {
        using var host = TestCores.OpenTemp();
        await host.WriteAsync(core =>
        {
            core.UpsertAccount(Cuenta(Platform.Steam, "Steam"));
            core.SaveGameSummary(Juego(Platform.Steam, "10", "Alfa"), null, Fecha, new(10, 10));
            core.SaveGameSummary(Juego(Platform.Steam, "20", "Beta"), null, Fecha, new(1, 10));
            core.SaveGameSummary(Juego(Platform.Psn, "30", "Foráneo"), null, Fecha, new(10, 10));
        });
        using var vm = Crear(host, Platform.Steam);
        Assert.Equal("Alfa", Assert.Single(await Candidatos(vm, 1)).Game.Title);

        await host.WriteAsync(core => core.SaveGameSummary(Juego(Platform.Steam, "20", "Beta"), null, Fecha, new(10, 10)));
        Assert.Equal(["Alfa", "Beta"], (await Candidatos(vm, 2)).Select(entrada => entrada.Game.Title));
    }

    [Fact]
    public async Task Setting_steam_showcase_persists_order_and_refreshes_profile()
    {
        using var host = TestCores.OpenTemp();
        await host.WriteAsync(core =>
        {
            core.UpsertAccount(Cuenta(Platform.Steam, "Steam"));
            core.SaveGameSummary(Juego(Platform.Steam, "10", "Alfa"), null, Fecha, new(10, 10));
            core.SaveGameSummary(Juego(Platform.Steam, "20", "Beta"), null, Fecha, new(10, 10));
        });
        using var vm = Crear(host, Platform.Steam);
        Assert.Equal(["10", "20"], (await Expositor(vm, "10")).Select(juego => juego.Key.ExternalId));

        await vm.SetShowcaseAsync(["20", "10"]);
        Assert.Equal(["20", "10"], await host.ReadAsync(core => core.UserPreferences().SteamShowcaseGameIds));
        Assert.Equal(["20", "10"], (await Expositor(vm, "20")).Select(juego => juego.Key.ExternalId));

        await vm.SetShowcaseAsync([]);
        Assert.Empty(await host.ReadAsync(core => core.UserPreferences().SteamShowcaseGameIds));
        Assert.Equal(["10", "20"], (await Expositor(vm, "10")).Select(juego => juego.Key.ExternalId));
    }

    [Fact]
    public async Task Psn_profile_builds_platform_metrics_and_does_not_edit_steam_showcase()
    {
        using var host = TestCores.OpenTemp();
        var juego = Juego(Platform.Psn, "1", "Astro");
        var trofeo = Logro(juego, "p", tipo: Tier.Platinum);
        await host.WriteAsync(core =>
        {
            core.UpsertAccount(Cuenta(Platform.Psn, "PSN"));
            core.SaveGameDetail(Detalle(juego, Fecha, [trofeo], [new(trofeo.Key, Fecha, null)]));
            core.SaveGameSummary(Juego(Platform.Steam, "20", "Beta"), null, Fecha, new(10, 10));
            core.SetSteamShowcase(["20"]);
        });
        using var vm = Crear(host, Platform.Psn);
        var perfil = Assert.IsType<ProfileUi.Psn>(await vm.LeerCuando(nameof(vm.State), () => vm.State, s => s is not null));
        var métricas = Assert.IsType<StatsReport>(perfil.Metrics);
        Assert.Equal(Platform.Psn, métricas.Filter);
        Assert.Equal(1, métricas.Highlights.TotalGames);
        Assert.Equal(1, métricas.Highlights.TotalUnlocks);
        Assert.NotNull(métricas.PsnLevelTimeline);
        Assert.Empty(vm.ShowcaseCandidates);

        await vm.SetShowcaseAsync(["10"]);
        Assert.Equal(["20"], await host.ReadAsync(core => core.UserPreferences().SteamShowcaseGameIds));
    }

    private static ProfileViewModel Crear(CoreHost host, Platform plataforma) =>
        new(host, new ImmediateDispatcher(), TimeProvider.System, plataforma, TimeZoneInfo.Utc);

    private static Task<IReadOnlyList<GameListEntry>> Candidatos(ProfileViewModel vm, int cantidad) =>
        vm.LeerCuando(nameof(vm.ShowcaseCandidates), () => vm.ShowcaseCandidates, lista => lista.Count == cantidad);

    private static async Task<IReadOnlyList<ShowcaseUi>> Expositor(ProfileViewModel vm, string primero) =>
        (await vm.LeerCuando(nameof(vm.State), () => vm.State as ProfileUi.Steam,
            perfil => perfil?.Showcase.FirstOrDefault()?.Key.ExternalId == primero))!.Showcase;
}
