using Logros.Core.Ffi;
using Logros.Presentation.Link;
using Logros.Presentation.Tests.Fakes;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class LinkViewModelTests
{
    [Fact]
    public async Task Ra_delegates_unmodified_input_and_calls_on_linked()
    {
        var servicio = new FakeAccountService();
        var vinculada = new Vinculación();
        var vm = new RaLinkViewModel(servicio, vinculada.MarcarAsync);

        Assert.IsType<LinkResult.Ok>(await vm.LinkAsync("  user ", " key\n", TestContext.Current.CancellationToken));
        Assert.Equal([("  user ", " key\n")], servicio.RaCalls);
        Assert.Equal(1, vinculada.Veces);
        Assert.Null(vm.Error);
    }

    [Fact]
    public async Task Ra_error_does_not_call_on_linked()
    {
        var (servicio, error) = ConError("Usuario o clave de RetroAchievements inválidos");
        var vinculada = new Vinculación();
        var vm = new RaLinkViewModel(servicio, vinculada.MarcarAsync);

        Assert.Equal(error, await vm.LinkAsync("user", "bad", TestContext.Current.CancellationToken));
        Assert.Equal([("user", "bad")], servicio.RaCalls);
        Assert.Equal(error.Message, vm.Error);
        Assert.False(vm.IsBusy);
        Assert.Equal(0, vinculada.Veces);
    }

    [Fact]
    public async Task Ra_cancellation_propagates_and_skips_on_linked()
    {
        var servicio = new FakeAccountService { OnLink = EsperarCancelaciónAsync<LinkResult> };
        var vinculada = new Vinculación();
        var vm = new RaLinkViewModel(servicio, vinculada.MarcarAsync);

        await CancelarAsync(ct => vm.LinkAsync("user", "key", ct), () => vm.IsBusy);
        Assert.Null(vm.Error);
        Assert.Equal(0, vinculada.Veces);
    }

    [Fact]
    public async Task Sync_launched_by_on_linked_survives_caller_cancellation()
    {
        var continuar = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var sync = new FakeSyncService
        {
            OnSyncAll = async ct =>
            {
                await continuar.Task.WaitAsync(ct);
                return [];
            },
        };
        Task? sincronización = null;
        var vm = new RaLinkViewModel(new FakeAccountService(), () =>
        {
            sincronización = sync.SyncAllAsync();
            return Task.CompletedTask;
        });
        using var pantalla = new CancellationTokenSource();

        Assert.IsType<LinkResult.Ok>(await vm.LinkAsync("user", "key", pantalla.Token).ConLímite());
        Assert.Equal(1, sync.SyncCalls);
        pantalla.Cancel();
        continuar.TrySetResult();
        await Assert.IsAssignableFrom<Task>(sincronización).ConLímite();
    }

    [Fact]
    public async Task Steam_delegates_unmodified_input_and_calls_on_linked()
    {
        var servicio = new FakeAccountService();
        var vinculada = new Vinculación();
        var vm = new SteamLinkViewModel(servicio, vinculada.MarcarAsync);

        Assert.IsType<LinkResult.Ok>(await vm.LinkAsync(" perfil ", " key\n", TestContext.Current.CancellationToken));
        Assert.Equal([(" perfil ", " key\n")], servicio.SteamCalls);
        Assert.Equal(1, vinculada.Veces);
    }

    [Fact]
    public async Task Steam_error_does_not_call_on_linked()
    {
        var (servicio, error) = ConError("Los detalles de juego de tu perfil de Steam son privados");
        var vinculada = new Vinculación();
        var vm = new SteamLinkViewModel(servicio, vinculada.MarcarAsync);

        Assert.Equal(error, await vm.LinkAsync("perfil", "key", TestContext.Current.CancellationToken));
        Assert.Equal([("perfil", "key")], servicio.SteamCalls);
        Assert.Equal(error.Message, vm.Error);
        Assert.Equal(0, vinculada.Veces);
    }

    [Fact]
    public async Task Steam_cancellation_propagates_and_skips_on_linked()
    {
        var servicio = new FakeAccountService { OnLink = EsperarCancelaciónAsync<LinkResult> };
        var vinculada = new Vinculación();
        var vm = new SteamLinkViewModel(servicio, vinculada.MarcarAsync);

        await CancelarAsync(ct => vm.LinkAsync("perfil", "key", ct), () => vm.IsBusy);
        Assert.Equal(0, vinculada.Veces);
    }

    [Fact]
    public async Task Psn_npsso_delegates_and_calls_on_linked_only_on_ok()
    {
        var servicio = new FakeAccountService();
        var vinculada = new Vinculación();
        var vm = new PsnLinkViewModel(servicio, vinculada.MarcarAsync);
        const string entrada = """{"npsso":"MI-NPSSO"}""";
        Assert.IsType<LinkResult.Ok>(await vm.LinkWithNpssoAsync(entrada, TestContext.Current.CancellationToken));

        var error = new LinkResult.Error("El código NPSSO no es válido");
        servicio.OnLink = _ => Task.FromResult<LinkResult>(error);
        Assert.Equal(error, await vm.LinkWithNpssoAsync(" inválido ", TestContext.Current.CancellationToken));

        Assert.Equal([entrada, " inválido "], servicio.NpssoCalls);
        Assert.Equal(error.Message, vm.Error);
        Assert.Equal(1, vinculada.Veces);
    }

    [Fact]
    public async Task Psn_code_delegates_and_calls_on_linked_only_on_ok()
    {
        var servicio = new FakeAccountService();
        var vinculada = new Vinculación();
        var vm = new PsnLinkViewModel(servicio, vinculada.MarcarAsync);
        Assert.IsType<LinkResult.Ok>(await vm.LinkWithCodeAsync("CODE-WEB", TestContext.Current.CancellationToken));

        var error = new LinkResult.Error("No se pudo validar la cuenta. Inténtalo de nuevo.");
        servicio.OnLink = _ => Task.FromResult<LinkResult>(error);
        Assert.Equal(error, await vm.LinkWithCodeAsync("bad", TestContext.Current.CancellationToken));

        Assert.Equal(["CODE-WEB", "bad"], servicio.PsnCodeCalls);
        Assert.Equal(error.Message, vm.Error);
        Assert.Equal(1, vinculada.Veces);
    }

    [Fact]
    public async Task Psn_cancellation_propagates_for_npsso_and_code()
    {
        var servicio = new FakeAccountService { OnLink = EsperarCancelaciónAsync<LinkResult> };
        var vinculada = new Vinculación();
        var vm = new PsnLinkViewModel(servicio, vinculada.MarcarAsync);

        await CancelarAsync(ct => vm.LinkWithNpssoAsync("npsso", ct), () => vm.IsBusy);
        await CancelarAsync(ct => vm.LinkWithCodeAsync("code", ct), () => vm.IsBusy);
        Assert.Equal(0, vinculada.Veces);
    }

    [Fact]
    public async Task Xbox_start_delegates_code_and_error_without_calling_on_linked()
    {
        var servicio = new FakeAccountService();
        var vinculada = new Vinculación();
        var vm = new XboxLinkViewModel(servicio, vinculada.MarcarAsync);
        Assert.Equal(FakeAccountService.Code, await vm.StartAsync(TestContext.Current.CancellationToken));

        var error = new XboxLinkStep.Error("No se pudo validar la cuenta. Inténtalo de nuevo.");
        servicio.OnStart = _ => Task.FromResult<XboxLinkStep>(error);
        Assert.Equal(error, await vm.StartAsync(TestContext.Current.CancellationToken));

        Assert.Equal(2, servicio.XboxStartCalls);
        Assert.Equal(error.Message, vm.Error);
        Assert.Equal(0, vinculada.Veces);
    }

    [Fact]
    public async Task Xbox_finish_delegates_and_calls_on_linked_only_on_ok()
    {
        var servicio = new FakeAccountService();
        var vinculada = new Vinculación();
        var vm = new XboxLinkViewModel(servicio, vinculada.MarcarAsync);
        Assert.IsType<LinkResult.Ok>(await vm.FinishAsync(TestContext.Current.CancellationToken));

        var error = new LinkResult.Error("El código caducó. Inténtalo de nuevo.");
        servicio.OnLink = _ => Task.FromResult<LinkResult>(error);
        Assert.Equal(error, await vm.FinishAsync(TestContext.Current.CancellationToken));

        Assert.Equal(2, servicio.XboxFinishCalls);
        Assert.Equal(error.Message, vm.Error);
        Assert.Equal(1, vinculada.Veces);
    }

    [Fact]
    public async Task Xbox_cancellation_propagates_in_start_and_finish()
    {
        var servicio = new FakeAccountService
        {
            OnStart = EsperarCancelaciónAsync<XboxLinkStep>,
            OnLink = EsperarCancelaciónAsync<LinkResult>,
        };
        var vinculada = new Vinculación();
        var vm = new XboxLinkViewModel(servicio, vinculada.MarcarAsync);

        await CancelarAsync(vm.StartAsync, () => vm.IsBusy);
        await CancelarAsync(vm.FinishAsync, () => vm.IsBusy);
        Assert.Equal(0, vinculada.Veces);
    }

    private static (FakeAccountService, LinkResult.Error) ConError(string texto)
    {
        var error = new LinkResult.Error(texto);
        return (new FakeAccountService { OnLink = _ => Task.FromResult<LinkResult>(error) }, error);
    }

    private static async Task<T> EsperarCancelaciónAsync<T>(CancellationToken ct)
    {
        await Task.Delay(Timeout.InfiniteTimeSpan, ct);
        throw new InvalidOperationException();
    }

    private static async Task CancelarAsync(Func<CancellationToken, Task> acción, Func<bool> ocupada)
    {
        using var cts = new CancellationTokenSource();
        var tarea = acción(cts.Token);
        Assert.True(ocupada());
        await cts.CancelAsync();
        var error = await Assert.ThrowsAnyAsync<OperationCanceledException>(() => tarea.ConLímite());
        Assert.Equal(cts.Token, error.CancellationToken);
        Assert.False(ocupada());
    }

    private sealed class Vinculación
    {
        public int Veces { get; private set; }
        public Task MarcarAsync()
        {
            Veces++;
            return Task.CompletedTask;
        }
    }
}
