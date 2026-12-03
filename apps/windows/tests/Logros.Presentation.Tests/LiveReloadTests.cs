using System.Collections.Concurrent;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Tests.Fakes;
using Xunit;
using static System.FormattableString;

namespace Logros.Presentation.Tests;

public sealed class LiveReloadTests
{
    [Fact]
    public async Task Stale_reload_does_not_overwrite_newer()
    {
        using var host = TestCores.OpenTemp();
        using var liberar = new ManualResetEventSlim();
        var primeraConsulta = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var valores = new ConcurrentQueue<int>();
        var lecturas = 0;
        using var recarga = new LiveReload<int>(host, new ImmediateDispatcher(), [DataTopic.Settings], _ =>
        {
            var número = Interlocked.Increment(ref lecturas);
            if (número == 1)
            {
                primeraConsulta.SetResult();
                if (!liberar.Wait(TimeSpan.FromSeconds(10)))
                    throw new TimeoutException();
            }
            return número;
        }, valores.Enqueue);
        var lenta = recarga.Current!;
        try
        {
            await primeraConsulta.Task.ConLímite();
            var rápida = recarga.RefreshAsync();
            Assert.Same(rápida, recarga.Current);
            await rápida.ConLímite();
            Assert.Equal([2], valores);
        }
        finally
        {
            liberar.Set();
            await lenta.ConLímite();
        }
        Assert.Equal([2], valores);
    }

    [Fact]
    public async Task LiveReload_coalesces_events_during_a_read_and_applies_the_final_value()
    {
        const int escrituras = 50;
        using var host = TestCores.OpenTemp();
        using var liberar = new ManualResetEventSlim();
        var primeraConsulta = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var últimoAviso = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var valorFinal = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var valores = new ConcurrentQueue<string?>();
        var lecturas = 0;
        var avisos = 0;
        var esperado = Invariant($"{escrituras}");
        using var recarga = new LiveReload<string?>(host, new ImmediateDispatcher(), [DataTopic.Settings], core =>
        {
            var número = Interlocked.Increment(ref lecturas);
            var valor = core.Setting("ráfaga");
            if (número == 1)
            {
                primeraConsulta.SetResult();
                if (!liberar.Wait(TimeSpan.FromSeconds(15)))
                    throw new TimeoutException();
            }
            return valor;
        }, valor =>
        {
            valores.Enqueue(valor);
            if (valor == esperado)
                valorFinal.TrySetResult();
        });
        host.DataChanged += temas =>
        {
            if (temas.Contains(DataTopic.Settings) && Interlocked.Increment(ref avisos) == escrituras)
                últimoAviso.SetResult();
        };

        var inicial = recarga.Current!;
        try
        {
            await primeraConsulta.Task.ConLímite();
            for (var i = 1; i <= escrituras; i++)
                await host.WriteAsync(core => core.PutSetting("ráfaga", Invariant($"{i}")));
            await últimoAviso.Task.ConLímite();
            Assert.Same(inicial, recarga.Current);
        }
        finally
        {
            liberar.Set();
            await inicial.ConLímite();
        }

        await valorFinal.Task.ConLímite();
        Assert.Equal(2, Volatile.Read(ref lecturas));
        Assert.Equal([null, esperado], valores);
    }

    [Fact]
    public async Task Reload_failure_keeps_previous_state()
    {
        using var host = TestCores.OpenTemp();
        var falla = false;
        var valores = new List<int>();
        using var recarga = new LiveReload<int>(host, new ImmediateDispatcher(), [DataTopic.Settings],
            _ => falla ? throw new CoreException.Storage() : 7, valores.Add);
        await recarga.Current!.ConLímite();

        falla = true;
        await recarga.RefreshAsync().ConLímite();

        Assert.Equal([7], valores);
    }

    [Fact]
    public async Task LiveReload_ignores_unrelated_topics()
    {
        using var host = TestCores.OpenTemp();
        var aviso = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        using var recarga = new LiveReload<Account[]>(host, new ImmediateDispatcher(), [DataTopic.Accounts],
            core => core.Accounts(), _ => { });
        host.DataChanged += temas =>
        {
            if (temas.Contains(DataTopic.Settings))
                aviso.TrySetResult();
        };
        var inicial = recarga.Current;
        await inicial!.ConLímite();

        await host.WriteAsync(core => core.PutSetting("prueba", "valor"));
        await aviso.Task.ConLímite();

        Assert.Same(inicial, recarga.Current);
    }

    [Fact]
    public async Task LiveReload_reloads_after_write()
    {
        using var host = TestCores.OpenTemp();
        var actualizada = new TaskCompletionSource<Account[]>(TaskCreationOptions.RunContinuationsAsynchronously);
        using var recarga = new LiveReload<Account[]>(host, new ImmediateDispatcher(), [DataTopic.Accounts],
            core => core.Accounts(), cuentas =>
            {
                if (cuentas.Length != 0)
                    actualizada.TrySetResult(cuentas);
            });
        await recarga.Current!.ConLímite();

        await host.WriteAsync(core => core.UpsertAccount(new Account(Platform.Steam, "id", "usuario", null, [])));

        Assert.Equal("usuario", Assert.Single(await actualizada.Task.ConLímite()).Username);
    }

    [Fact]
    public async Task Queued_reload_checks_version_and_disposal_on_the_dispatcher()
    {
        using var host = TestCores.OpenTemp();
        var ui = new DespachadorEnCola();
        var valores = new List<int>();
        var número = 0;
        using var recarga = new LiveReload<int>(host, ui, [DataTopic.Settings], _ => ++número, valores.Add);
        await recarga.Current!.ConLímite();
        await recarga.RefreshAsync().ConLímite();

        ui.Procesar();
        Assert.Equal([2], valores);

        await recarga.RefreshAsync().ConLímite();
        recarga.Dispose();
        ui.Procesar();
        Assert.Equal([2], valores);
    }

    private sealed class DespachadorEnCola : IUiDispatcher
    {
        private readonly ConcurrentQueue<Action> _acciones = new();
        public void Post(Action action) => _acciones.Enqueue(action);

        public void Procesar()
        {
            while (_acciones.TryDequeue(out var acción))
                acción();
        }
    }
}
