// Puerto de apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/games/GameViewModelsTest.kt.
using System.Threading.Channels;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Games;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Tests.Fakes;
using Xunit;
using static Logros.Presentation.Tests.Fakes.DatosDeContenido;

namespace Logros.Presentation.Tests;

public sealed class GameViewModelTests
{
    private const long T1 = 1_000_000;
    private const long T2 = 2_000_000;
    private const long T3 = 3_000_000;

    [Fact]
    public async Task List_reacts_to_filter_and_sort()
    {
        using var host = TestCores.OpenTemp();
        await host.WriteAsync(core =>
        {
            core.SaveGameSummary(Juego(Platform.Psn, "1", "Zeta"), null, T1, new(5, 10));
            core.SaveGameSummary(Juego(Platform.Psn, "2", "Alfa"), null, T2, new(0, 10));
            core.SaveGameSummary(Juego(Platform.Xbox, "3", "Beta"), null, T3, new(10, 10));
        });
        using var vm = Lista(host);
        Assert.Equal(["Beta", "Alfa", "Zeta"], (await Filas(vm, f => f.Count == 3)).Select(f => f.Title));

        vm.CycleSort();
        Assert.Equal(GameSort.Percent, vm.Query.Sort);
        Assert.Equal(["Beta", "Zeta", "Alfa"],
            (await Filas(vm, f => f.LastOrDefault()?.Title == "Alfa")).Select(f => f.Title));
        vm.CycleSort();
        Assert.Equal(["Alfa", "Beta", "Zeta"],
            (await Filas(vm, f => f.FirstOrDefault()?.Title == "Alfa")).Select(f => f.Title));

        vm.SetPlatform(Platform.Psn);
        Assert.Equal(["Alfa", "Zeta"], (await Filas(vm, f => f.Count == 2)).Select(f => f.Title));
        vm.SetFilter(GameFilter.NotStarted);
        Assert.Equal("Alfa", Assert.Single(await Filas(vm, f => f.Count == 1)).Title);
        Assert.Equal(GameFilter.NotStarted, vm.Query.Filter);
        Assert.Equal(Platform.Psn, vm.Query.Platform);
    }

    [Fact]
    public async Task Listing_notifies_with_its_query_even_when_rows_have_the_same_values()
    {
        using var host = TestCores.OpenTemp();
        await host.WriteAsync(core => core.SaveGameSummary(Juego(Platform.Psn, "1", "Zeta"), null, T1, new(5, 10)));
        using var vm = Lista(host);
        var inicial = await Filas(vm, filas => filas.Count == 1);
        Assert.Equal(new GameListQuery(), vm.Query);

        var cambio = vm.LeerCuando(nameof(vm.Rows), () => (vm.Query, vm.Rows),
            publicación => publicación.Query.Platform == Platform.Psn && !ReferenceEquals(inicial, publicación.Rows));
        vm.SetPlatform(Platform.Psn);

        var (consulta, filas) = await cambio;
        Assert.Equal(Platform.Psn, consulta.Platform);
        Assert.Equal(Assert.Single(inicial).Key, Assert.Single(filas).Key);
        Assert.Equal("Zeta", Assert.Single(filas).Title);
    }

    [Fact]
    public async Task List_updates_when_sync_saves_a_game()
    {
        using var host = TestCores.OpenTemp();
        using var vm = Lista(host);
        Assert.Empty(vm.Rows);
        await host.WriteAsync(core => core.SaveGameSummary(Juego(Platform.Psn, "9", "Nuevo"), null, T1, new(1, 4)));
        Assert.Equal("Nuevo", Assert.Single(await Filas(vm, f => f.Count > 0)).Title);
    }

    [Fact]
    public async Task List_exposes_individual_subset_segments_for_multi_group_games()
    {
        using var host = TestCores.OpenTemp();
        var juego = Juego(Platform.Psn, "mafia", "Mafia");
        await host.WriteAsync(core => core.SaveGameDetail(Detalle(juego, T2,
            [
                Logro(juego, "b1", 0), Logro(juego, "b2", 1),
                Logro(juego, "s1", 2, "001"),
                Logro(juego, "s2", 3, "002"), Logro(juego, "s3", 4, "002"),
            ],
            [new Unlock(new(juego.Key, "b1"), T1, null), new Unlock(new(juego.Key, "s1"), T2, null)],
            [
                Base(juego),
                new(juego.Key, "001", "Modo Libre", false),
                new(juego.Key, "002", "Hombre de honor", false),
            ], T2)));

        using var vm = Lista(host);
        var fila = Assert.Single(await Filas(vm, f => f.Count == 1));
        var barra = Assert.IsType<GameProgressBarUi>(fila.ProgressBar);
        Assert.Equal(
            [
                new GameProgressSegmentUi("Juego base", true, 1, 2),
                new GameProgressSegmentUi("Modo Libre", false, 1, 1, IsCompleted: true),
                new GameProgressSegmentUi("Hombre de honor", false, 0, 2),
            ],
            barra.Segments);
    }

    [Fact]
    public async Task Platform_chips_follow_linked_accounts()
    {
        using var host = TestCores.OpenTemp();
        using var vm = Lista(host);
        await host.WriteAsync(core =>
        {
            core.UpsertAccount(Cuenta(Platform.Xbox, "Xbox"));
            core.UpsertAccount(Cuenta(Platform.Psn, "PSN"));
        });
        Assert.Equal(GameListLogic.LinkedPlatformChips([Platform.Xbox, Platform.Psn]),
            await vm.LeerCuando(nameof(vm.PlatformChips), () => vm.PlatformChips, chips => chips.Count == 3));

        await host.WriteAsync(core => core.ClearPlatform(Platform.Xbox));
        Assert.Equal([null, Platform.Psn],
            await vm.LeerCuando(nameof(vm.PlatformChips), () => vm.PlatformChips,
                chips => chips.Count == 2 && chips.Contains(Platform.Psn)));
    }

    [Fact]
    public async Task Detail_tabs_are_clamped_and_sort_cycles()
    {
        using var host = TestCores.OpenTemp();
        var juego = Juego(Platform.Psn, "1", "Juego 1");
        await SembrarDosPestañas(host, juego, "a");
        using var vm = VerDetalle(host, juego);
        var inicial = (await Estado(vm, s => s is not null))!;
        Assert.Equal(2, inicial.Tabs.Count);
        Assert.Equal(AchievementSort.Date, inicial.Sort);

        Assert.Null(vm.PrevTab());
        vm.CycleSort();
        Assert.Equal(0, (await Estado(vm, s => s?.Sort == AchievementSort.Rarity))!.SelectedTab);
        vm.NextTab();
        vm.CycleSort();
        Assert.Equal(1, (await Estado(vm, s => s?.Sort == AchievementSort.Type))!.SelectedTab);
        Assert.Null(vm.NextTab());
        vm.CycleSort();
        Assert.Equal(1, (await Estado(vm, s => s?.Sort == AchievementSort.Date))!.SelectedTab);
        vm.PrevTab();
        vm.CycleSort();
        Assert.Equal(0, (await Estado(vm, s => s?.Sort == AchievementSort.Rarity))!.SelectedTab);

        vm.CycleSort();
        vm.CycleSort();
        await Estado(vm, s => s?.Sort == AchievementSort.Date);
        vm.ToggleHideEarned();
        var ocultos = (await Estado(vm, s => s?.HideEarned == true))!;
        Assert.Equal(["b", "c"], ocultos.Rows.Select(f => f.Key.ExternalId).Order());
        vm.ToggleHideEarned();
        Assert.False((await Estado(vm, s => s?.HideEarned == false))!.HideEarned);
    }

    [Fact]
    public async Task Quick_tab_moves_accumulate_and_return_the_target()
    {
        using var host = TestCores.OpenTemp();
        var juego = Juego(Platform.Psn, "1", "Juego 1");
        await host.WriteAsync(core => core.SaveGameDetail(Detalle(juego, T2,
            [Logro(juego, "a"), Logro(juego, "d", 2, "001"), Logro(juego, "e", 3, "002")], [],
            [Base(juego), new(juego.Key, "001", "Pack", false), new(juego.Key, "002", "Pack 2", false)], T1)));
        using var vm = VerDetalle(host, juego);
        await Estado(vm, s => s is not null);

        Assert.Null(vm.PrevTab());
        Assert.Equal(1, vm.NextTab());
        Assert.Equal(2, vm.NextTab());
        Assert.Null(vm.NextTab());
        await Estado(vm, s => s?.SelectedTab == 2);
        Assert.Null(vm.SelectTab(2));
        Assert.Null(vm.SelectTab(3));
        Assert.Equal(0, vm.SelectTab(0));
        Assert.Equal(1, vm.NextTab());
        await Estado(vm, s => s?.SelectedTab == 1);
    }

    [Fact]
    public async Task Detail_keeps_options_across_resync()
    {
        using var host = TestCores.OpenTemp();
        var juego = Juego(Platform.Psn, "1", "Juego 1");
        await SembrarDosPestañas(host, juego);
        using var vm = VerDetalle(host, juego);
        await Estado(vm, s => s is not null);
        vm.NextTab();
        vm.CycleSort();
        await Estado(vm, s => s is { SelectedTab: 1, Sort: AchievementSort.Rarity });

        await SembrarDosPestañas(host, juego, "d");
        var estado = (await Estado(vm, s => s?.Rows.SingleOrDefault()?.Earned == true))!;
        Assert.Equal(1, estado.SelectedTab);
        Assert.Equal(AchievementSort.Rarity, estado.Sort);
    }

    [Fact]
    public async Task Detail_of_missing_game_is_null()
    {
        using var host = TestCores.OpenTemp();
        var juego = Juego(Platform.Psn, "1", "Juego 1");
        using var vm = VerDetalle(host, juego);
        Assert.Null(vm.NextTab());
        Assert.Null(vm.PrevTab());
        vm.CycleSort();
        vm.ToggleHideEarned();
        Assert.Null(await host.ReadAsync(core => core.GameDetail(juego.Key)));
        Assert.Null(vm.State);

        await SembrarDosPestañas(host, juego, "a");
        var estado = (await Estado(vm, s => s is not null))!;
        Assert.Equal(AchievementSort.Rarity, estado.Sort);
        Assert.True(estado.HideEarned);

        await host.WriteAsync(core => core.ClearPlatform(juego.Key.Platform));
        Assert.Null(await Estado(vm, s => s is null));
    }

    [Fact]
    public async Task Detail_remembers_each_games_options_on_reopen()
    {
        using var host = TestCores.OpenTemp();
        var juego = Juego(Platform.Psn, "1", "Juego 1");
        var otro = Juego(Platform.Psn, "2", "Juego 2");
        await SembrarDosPestañas(host, juego, "a");
        await SembrarDosPestañas(host, otro);

        using (var vm = VerDetalle(host, juego))
        {
            await Estado(vm, s => s is not null);
            vm.SelectTab(1);
            vm.CycleSort();
            vm.ToggleHideEarned();
            vm.ToggleReveal(new(juego.Key, "d"));
        }

        using var reabierto = VerDetalle(host, juego);
        var estado = (await Estado(reabierto, s => s is not null))!;
        Assert.Equal(1, estado.SelectedTab);
        Assert.Equal(AchievementSort.Rarity, estado.Sort);
        Assert.True(estado.HideEarned);
        Assert.True(estado.AllHiddenRevealed);

        using var distinto = VerDetalle(host, otro);
        var inicial = (await Estado(distinto, s => s is not null))!;
        Assert.Equal(0, inicial.SelectedTab);
        Assert.Equal(AchievementSort.Date, inicial.Sort);
        Assert.False(inicial.HideEarned);
        Assert.Empty(distinto.Options.Revealed);
    }

    [Fact]
    public async Task Detail_reveals_hidden_achievements_and_keeps_them_revealed_after_refresh()
    {
        using var host = TestCores.OpenTemp();
        var juego = Juego(Platform.Psn, "1", "Juego 1");
        await SembrarDosPestañas(host, juego, "a");
        using var vm = VerDetalle(host, juego);
        var inicial = (await Estado(vm, s => s is not null))!;
        var oculto = Assert.Single(inicial.UnearnedHiddenKeys);
        vm.NextTab();
        Assert.True(Assert.Single(vm.State!.Rows).Masked);

        vm.ToggleReveal(oculto);
        Assert.False(Assert.Single((await Estado(vm, s => s?.AllHiddenRevealed == true))!.Rows).Masked);
        await SembrarDosPestañas(host, juego with { Title = "Actualizado" }, "a", "b");
        var actualizado = (await Estado(vm, s => s?.Header.Title == "Actualizado"))!;
        Assert.Contains(oculto, vm.Options.Revealed);
        Assert.False(Assert.Single(actualizado.Rows).Masked);

        vm.ToggleRevealAll(actualizado.UnearnedHiddenKeys);
        Assert.True(Assert.Single((await Estado(vm, s => s?.AllHiddenRevealed == false))!.Rows).Masked);
        vm.ToggleRevealAll(actualizado.UnearnedHiddenKeys);
        Assert.False(Assert.Single((await Estado(vm, s => s?.AllHiddenRevealed == true))!.Rows).Masked);
    }

    [Fact]
    public async Task Other_games_art_does_not_rebuild_detail()
    {
        using var host = TestCores.OpenTemp();
        var juego = Juego(Platform.Psn, "1", "Juego 1");
        var otro = Juego(Platform.Psn, "2", "Juego 2");
        await ConAvisoDeJuegos(host, () => SembrarDosPestañas(host, juego));
        await ConAvisoDeJuegos(host, () => SembrarDosPestañas(host, otro));
        var ui = new DespachadorEnCola();
        using var vm = new GameDetailViewModel(host, ui, TimeProvider.System, juego.Key, TimeZoneInfo.Utc);
        await ui.ProcesarSiguiente();
        await ui.ProcesarSiguiente();
        var inicial = (await Estado(vm, s => s is not null))!;

        await host.WriteAsync(core => core.SaveArtFound(otro.Key, new(1, "otro", null, null, null), T2));
        await ui.ProcesarSiguiente();
        Assert.Same(inicial, vm.State);

        await host.WriteAsync(core => core.SaveArtFound(juego.Key, new(2, "mío", null, null, null), T2));
        await ui.ProcesarSiguiente();
        Assert.Equal("mío", (await Estado(vm, s => s?.Header.HeroUrl is not null))!.Header.HeroUrl);
    }

    [Fact]
    public async Task Game_list_debounces_rapid_art_bursts_and_emits_initial_immediately()
    {
        using var host = TestCores.OpenTemp();
        var juego = Juego(Platform.Psn, "1", "Uno");
        await ConAvisoDeJuegos(host,
            () => host.WriteAsync(core => core.SaveGameSummary(juego, null, T1, new(1, 4))));
        var ui = new DespachadorEnCola();
        var reloj = new FakeTimeProvider();
        using var vm = new GameListViewModel(host, ui, reloj);
        await ui.ProcesarSiguiente();
        await ui.ProcesarSiguiente();
        await ui.ProcesarSiguiente();
        var inicial = await Filas(vm, f => f.Count == 1);
        Assert.Null(Assert.Single(inicial).CoverArtUrl);

        for (var i = 1; i <= 3; i++)
        {
            var arte = new GameArt(i, $"h{i}", null, $"p{i}", $"thumb{i}");
            await host.WriteAsync(core => core.SaveArtFound(juego.Key, arte, T1));
            await ui.ProcesarSiguiente();
            reloj.Advance(TimeSpan.FromMilliseconds(100));
            Assert.Same(inicial, vm.Rows);
        }

        reloj.Advance(TimeSpan.FromMilliseconds(50));
        await ui.ProcesarSiguiente();
        Assert.Equal("thumb3", Assert.Single(await Filas(vm, f => f.SingleOrDefault()?.CoverArtUrl == "thumb3")).CoverArtUrl);
    }

    private static GameListViewModel Lista(CoreHost host) => new(host, new ImmediateDispatcher(), TimeProvider.System);

    private static GameDetailViewModel VerDetalle(CoreHost host, Game juego) =>
        new(host, new ImmediateDispatcher(), TimeProvider.System, juego.Key, TimeZoneInfo.Utc);

    private static Task<DetailUi?> Estado(GameDetailViewModel vm, Func<DetailUi?, bool> condición) =>
        vm.LeerCuando(nameof(vm.State), () => vm.State, condición);

    private static Task<IReadOnlyList<GameRowUi>> Filas(GameListViewModel vm,
        Func<IReadOnlyList<GameRowUi>, bool> condición) => vm.LeerCuando(nameof(vm.Rows), () => vm.Rows, condición);

    private static Task SembrarDosPestañas(CoreHost host, Game juego, params string[] ganados) =>
        host.WriteAsync(core => core.SaveGameDetail(Detalle(juego, T2,
            [Logro(juego, "a", 1, rareza: 50), Logro(juego, "b", 2, rareza: 5), Logro(juego, "c", 3, rareza: 20),
                Logro(juego, "d", 4, "001", 1, oculto: true)],
            ganados.Select(id => new Unlock(new(juego.Key, id), T1, null)).ToArray(),
            [Base(juego), new(juego.Key, "001", "Pack", false)], T1)));

    private static async Task ConAvisoDeJuegos(CoreHost host, Func<Task> escritura)
    {
        var aviso = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        void Recibir(IReadOnlyList<DataTopic> temas)
        {
            if (temas.Contains(DataTopic.Games))
                aviso.TrySetResult();
        }

        host.DataChanged += Recibir;
        try
        {
            await escritura();
            await aviso.Task.ConLímite();
        }
        finally
        {
            host.DataChanged -= Recibir;
        }
    }

    private sealed class DespachadorEnCola : IUiDispatcher
    {
        private readonly Channel<Action> _acciones = Channel.CreateUnbounded<Action>();

        public void Post(Action action) => _acciones.Writer.TryWrite(action);

        public async Task ProcesarSiguiente() => (await _acciones.Reader.ReadAsync().AsTask().ConLímite())();
    }
}
