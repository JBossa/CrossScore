// Puerto de apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/stats/StatsViewModelTest.kt.
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Stats;
using Logros.Presentation.Tests.Fakes;
using Xunit;
using static Logros.Presentation.Tests.Fakes.DatosDeContenido;

namespace Logros.Presentation.Tests;

public sealed class StatsViewModelTests
{
    private static readonly DateTimeOffset Ahora = new(2026, 3, 10, 12, 0, 0, TimeSpan.Zero);
    private static readonly long T1 = new DateTimeOffset(2026, 1, 10, 12, 0, 0, TimeSpan.Zero).ToUnixTimeMilliseconds();
    private static readonly long T2 = new DateTimeOffset(2026, 2, 15, 12, 0, 0, TimeSpan.Zero).ToUnixTimeMilliseconds();

    [Fact]
    public async Task Initial_report_aggregates_all_platforms()
    {
        using var host = TestCores.OpenTemp();
        await SembrarTresPlataformas(host);
        using var vm = Crear(host);
        Assert.Equal([Platform.Psn, Platform.Steam, Platform.RetroAchievements], await Plataformas(vm, 3));

        var informe = await Informe(vm, r => r.Highlights.TotalGames == 3);
        Assert.Null(informe.Filter);
        Assert.Equal(4, informe.Highlights.TotalUnlocks);
        Assert.Equal(2, informe.Highlights.CompletedGames);
        Assert.Equal(50L, informe.PlatformBreakdown.RaHardcorePoints);
        Assert.Equal(390L, informe.PlatformBreakdown.PsnPoints);
        Assert.NotNull(informe.PsnLevelTimeline);
        Assert.Equal("https://img.test/plat.png", informe.Highlights.RarestUnlocks[0].IconUrl);
        Assert.Equal("https://img.test/astro.png", informe.Highlights.SlowestCompletion?.CoverUrl);
        Assert.Equal([new CumulativeUnlockPoint(T1, 1), new CumulativeUnlockPoint(T1 + 7_200_000, 2), new CumulativeUnlockPoint(T2, 4)],
            informe.CumulativeTimeline);
        Assert.Equal(4, informe.TimeOfDay.Hours.Sum(h => h.Unlocks));
        Assert.Equal(new HourlyActivityPoint(12u, 3), informe.TimeOfDay.PeakHour);
        Assert.Equal(DayPeriod.Afternoon, informe.TimeOfDay.PeakPeriod?.Key);
    }

    [Fact]
    public async Task Set_platform_filters_to_psn_and_populates_psn_timeline()
    {
        using var host = TestCores.OpenTemp();
        await SembrarTresPlataformas(host);
        using var vm = Crear(host);
        await Plataformas(vm, 3);
        vm.SetPlatform(Platform.Psn);
        Assert.Equal(Platform.Psn, vm.SelectedPlatform);

        var informe = await Informe(vm, r => r.Filter == Platform.Psn);
        Assert.Equal(1, informe.Highlights.TotalGames);
        Assert.Equal(2, informe.Highlights.TotalUnlocks);
        Assert.Equal("PS5", Assert.Single(informe.GamesByCategory).Key);
        Assert.Equal(7, informe.PsnLevelTimeline!.CurrentFromAll.Level);
        Assert.Equal(0L, informe.PlatformBreakdown.RaHardcorePoints);
    }

    [Fact]
    public async Task Unlinking_filtered_platform_resets_filter_to_all()
    {
        using var host = TestCores.OpenTemp();
        await SembrarTresPlataformas(host);
        using var vm = Crear(host);
        await Plataformas(vm, 3);
        vm.SetPlatform(Platform.Psn);
        await Informe(vm, r => r.Filter == Platform.Psn);

        await host.WriteAsync(core => core.ClearPlatform(Platform.Psn));

        Assert.Null(await vm.LeerCuando(nameof(vm.SelectedPlatform), () => vm.SelectedPlatform, p => p is null));
        Assert.Equal([Platform.Steam, Platform.RetroAchievements], await Plataformas(vm, 2));
        var informe = await Informe(vm, r => r.Filter is null && r.Highlights.TotalGames == 2);
        Assert.Equal(2, informe.Highlights.TotalUnlocks);
        Assert.Null(informe.PsnLevelTimeline);
    }

    [Fact]
    public async Task Report_uses_local_zone_buckets()
    {
        using var host = TestCores.OpenTemp();
        var zona = TimeZoneInfo.FindSystemTimeZoneById("SA Pacific Standard Time");
        var eneroUtc = new DateTimeOffset(2026, 1, 1, 2, 0, 0, TimeSpan.Zero).ToUnixTimeMilliseconds();
        var juego = Juego(Platform.Steam, "1", "Juego");
        var logro = Logro(juego, "a");
        await host.WriteAsync(core =>
        {
            core.UpsertAccount(Cuenta(Platform.Steam, "Steam"));
            core.SaveGameDetail(Detalle(juego, eneroUtc, [logro], [new(logro.Key, eneroUtc, null)]));
        });
        using var vm = Crear(host, zona);
        var informe = await Informe(vm, r => r.Highlights.TotalUnlocks == 1);

        var diciembre = Assert.Single(informe.MonthlyActivity, mes => mes.Unlocks != 0);
        Assert.Equal(new YearMonth(2025, 12), diciembre.Month);
        Assert.Equal(1, diciembre.Unlocks);
        Assert.Equal(1, diciembre.Completions);
        Assert.Equal([new CumulativeUnlockPoint(eneroUtc, 1)], informe.CumulativeTimeline);
        Assert.Equal(1, informe.TimeOfDay.Hours.Sum(h => h.Unlocks));
        Assert.Equal(new HourlyActivityPoint(21u, 1), informe.TimeOfDay.PeakHour);
        Assert.Equal(DayPeriod.Night, informe.TimeOfDay.PeakPeriod?.Key);
    }

    [Fact]
    public async Task Resaving_a_game_without_changes_does_not_publish_the_report_again()
    {
        using var host = TestCores.OpenTemp();
        await SembrarTresPlataformas(host);
        using var vm = Crear(host);
        var inicial = await Informe(vm, r => r.Highlights.TotalGames == 3);
        var publicaciones = 0;
        vm.PropertyChanged += (_, args) =>
        {
            if (args.PropertyName == nameof(vm.Report))
                Interlocked.Increment(ref publicaciones);
        };

        // Así escribe la sincronización: guarda de nuevo cada juego aunque nada haya cambiado.
        await SembrarTresPlataformas(host);
        await Task.Delay(500, TestContext.Current.CancellationToken);
        Assert.Equal(0, Volatile.Read(ref publicaciones));
        Assert.Same(inicial, vm.Report);

        await host.WriteAsync(core => core.ClearPlatform(Platform.Steam));
        await Informe(vm, r => r.Highlights.TotalGames == 2);
    }

    private static StatsViewModel Crear(CoreHost host, TimeZoneInfo? zona = null)
    {
        var tiempo = new FakeTimeProvider();
        tiempo.Advance(Ahora - DateTimeOffset.UnixEpoch);
        return new(host, new ImmediateDispatcher(), tiempo, zona ?? TimeZoneInfo.Utc);
    }

    private static Task<IReadOnlyList<Platform>> Plataformas(StatsViewModel vm, int cantidad) =>
        vm.LeerCuando(nameof(vm.AvailablePlatforms), () => vm.AvailablePlatforms, lista => lista.Count == cantidad);

    private static async Task<StatsReport> Informe(StatsViewModel vm, Func<StatsReport, bool> condición) =>
        (await vm.LeerCuando(nameof(vm.Report), () => vm.Report, informe => informe is not null && condición(informe)))!;

    private static Task SembrarTresPlataformas(CoreHost host) => host.WriteAsync(core =>
    {
        core.UpsertAccount(Cuenta(Platform.Psn, "psn-user"));
        core.UpsertAccount(Cuenta(Platform.Steam, "steam-user"));
        core.UpsertAccount(Cuenta(Platform.RetroAchievements, "ra-user"));

        var psn = Juego(Platform.Psn, "psn-1", "Astro", "https://img.test/astro.png", "PS5");
        var platino = Logro(psn, "t1", tipo: Tier.Platinum, rareza: 2.5, icono: "https://img.test/plat.png", nombre: "Platino");
        var oro = Logro(psn, "t2", 2, tipo: Tier.Gold, rareza: 15, icono: "https://img.test/oro.png", nombre: "Oro");
        core.SaveGameDetail(Detalle(psn, T2, [platino, oro], [new(platino.Key, T2, null), new(oro.Key, T1, null)]));

        var steam = Juego(Platform.Steam, "steam-1", "Hades");
        var primero = Logro(steam, "a1", rareza: 35, nombre: "Primero");
        var segundo = Logro(steam, "a2", 2, rareza: 60, nombre: "Segundo");
        var steamFecha = T1 + 7_200_000;
        core.SaveGameDetail(Detalle(steam, T2, [primero, segundo], [new(primero.Key, steamFecha, null)],
            actividad: steamFecha));

        var ra = Juego(Platform.RetroAchievements, "ra-1", "Metroid", consola: "SNES");
        var maestro = Logro(ra, "r1", rareza: 8, puntos: 50, nombre: "Maestro");
        core.SaveGameSummary(ra, new(RaAwardKind.Mastered, T2), T2, null);
        core.SaveGameDetail(Detalle(ra, T2, [maestro], [new(maestro.Key, T2, T2)]));
    });
}
