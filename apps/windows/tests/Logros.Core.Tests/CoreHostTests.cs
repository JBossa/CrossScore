using System.Diagnostics;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Xunit;

namespace Logros.Core.Tests;

public sealed class CoreHostTests
{
    [Fact]
    public void CorePaths_use_appdata_and_fallback()
    {
        var perfil = Path.Combine(Path.GetTempPath(), "perfil");
        string? appData = Path.Combine(perfil, "roaming");
        string? Entorno(string nombre) => nombre switch
        {
            "APPDATA" => appData,
            "USERPROFILE" => perfil,
            _ => null
        };

        var carpeta = Path.Combine(appData, "logros");
        Assert.Equal(carpeta, CorePaths.ConfigDir(Entorno));
        Assert.Equal(Path.Combine(carpeta, "logros.db"), CorePaths.DatabasePath(Entorno));
        Assert.Equal(Path.Combine(carpeta, "secrets.bin"), CorePaths.SecretsPath(Entorno));
        Assert.Equal(Path.Combine(carpeta, "cache"), CorePaths.CacheDir(Entorno));
        Assert.Equal(Path.Combine(carpeta, "logs"), CorePaths.LogsDir(Entorno));

        foreach (var valor in new[] { null, "", " " })
        {
            appData = valor;
            var alternativa = Path.Combine(perfil, ".config", "logros");
            Assert.Equal(alternativa, CorePaths.ConfigDir(Entorno));
            Assert.Equal(Path.Combine(alternativa, "logros.db"), CorePaths.DatabasePath(Entorno));
            Assert.Equal(Path.Combine(perfil, "AppData", "Roaming", "logros", "secrets.bin"),
                CorePaths.SecretsPath(Entorno));
            Assert.Equal(Path.Combine(alternativa, "cache"), CorePaths.CacheDir(Entorno));
            Assert.Equal(Path.Combine(alternativa, "logs"), CorePaths.LogsDir(Entorno));
        }
    }

    [Fact]
    public void Bridge_hides_exception_text()
    {
        var puente = new SecretStoreBridge(new AlmacenConFallo());

        var errores = new[]
        {
            Assert.Throws<SecretStoreException.Failed>(() => puente.Get("ra.apiKey")),
            Assert.Throws<SecretStoreException.Failed>(() => puente.Put("ra.apiKey", "valor")),
            Assert.Throws<SecretStoreException.Failed>(() => puente.Remove("ra.apiKey"))
        };
        foreach (var error in errores)
        {
            Assert.DoesNotContain("SECRET", error.Message);
            Assert.Null(error.InnerException);
        }
    }

    [Fact]
    public async Task DataChanged_fires_after_write()
    {
        using var host = TestCores.OpenTemp();
        var aviso = new TaskCompletionSource<IReadOnlyList<DataTopic>>(TaskCreationOptions.RunContinuationsAsynchronously);
        host.DataChanged += temas => aviso.TrySetResult(temas);

        await host.WriteAsync(core => core.UpsertAccount(Cuenta()));

        Assert.Contains(DataTopic.Accounts, await aviso.Task.WaitAsync(TimeSpan.FromSeconds(2),
            TestContext.Current.CancellationToken));
    }

    [Fact]
    public async Task DataChanged_handler_can_query_core()
    {
        using var host = TestCores.OpenTemp();
        var leida = new TaskCompletionSource<Account>(TaskCreationOptions.RunContinuationsAsynchronously);
        host.DataChanged += _ => ConsultarCuentaDesdeManejador(host, leida);

        await host.WriteAsync(core => core.UpsertAccount(Cuenta()));

        Assert.Equal("juan", (await leida.Task.WaitAsync(TimeSpan.FromSeconds(6),
            TestContext.Current.CancellationToken)).Username);
    }

    [Fact]
    public async Task Cancelling_token_cancels_core_operation()
    {
        using var host = TestCores.OpenTemp();
        using var cancelacion = new CancellationTokenSource();
        var inicio = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var operacion = host.RunCancellableAsync<int>((_, token) => EsperarCancelacion(token, inicio), cancelacion.Token);
        await inicio.Task.WaitAsync(TimeSpan.FromSeconds(2), TestContext.Current.CancellationToken);

        cancelacion.Cancel();

        var error = await Assert.ThrowsAnyAsync<OperationCanceledException>(() =>
            operacion.WaitAsync(TimeSpan.FromSeconds(2), TestContext.Current.CancellationToken));
        Assert.Equal(cancelacion.Token, error.CancellationToken);
    }

    [Fact]
    public async Task Already_cancelled_token_skips_operation()
    {
        using var host = TestCores.OpenTemp();
        var token = new CancellationToken(canceled: true);
        var operacion = host.RunCancellableAsync<int>((_, _) =>
            throw new InvalidOperationException("No debió llamarse"), token);

        Assert.True(operacion.IsCanceled);
        var error = await Assert.ThrowsAnyAsync<OperationCanceledException>(() => operacion);
        Assert.Equal(token, error.CancellationToken);
    }

    [Fact]
    public async Task Sync_without_accounts_returns_empty()
    {
        using var host = TestCores.OpenTemp();

        var resultados = await host.SyncAllAsync(TestContext.Current.CancellationToken);

        Assert.All(resultados, resultado => Assert.IsType<PlatformSyncResult.Ok>(resultado.Result));
        // Los avisos de estado pueden llegar después del retorno: se espera al estado final con un límite.
        var limite = Stopwatch.StartNew();
        while (host.State.IsSyncing && limite.Elapsed < TimeSpan.FromSeconds(5))
            await Task.Delay(20, TestContext.Current.CancellationToken);
        Assert.False(host.State.IsSyncing);
    }

    [Fact]
    public async Task Link_and_unlink_on_closed_host_return_error_texts()
    {
        var host = TestCores.OpenTemp();
        host.Shutdown();

        var desvincular = await host.UnlinkAsync(Platform.Steam);
        var vincular = await host.LinkPsnWithCodeAsync("codigo", TestContext.Current.CancellationToken);
        var xbox = await host.StartXboxLinkAsync(TestContext.Current.CancellationToken);

        Assert.Equal(new LinkResult.Error("No se pudo desvincular la cuenta. Inténtalo de nuevo."), desvincular);
        Assert.Equal(new LinkResult.Error("No se pudo validar la cuenta. Inténtalo de nuevo."), vincular);
        Assert.Equal(new XboxLinkStep.Error("No se pudo validar la cuenta. Inténtalo de nuevo."), xbox);
    }

    [Fact]
    public async Task Shutdown_during_sync_returns_and_sync_ends()
    {
        using var host = TestCores.OpenTemp();
        using var liberarManejador = new ManualResetEventSlim();
        var primerAviso = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var avisoPosterior = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var avisos = 0;
        host.DataChanged += _ =>
        {
            if (Interlocked.Increment(ref avisos) == 1)
            {
                primerAviso.TrySetResult();
                liberarManejador.Wait(TimeSpan.FromSeconds(40));
            }
            else
            {
                avisoPosterior.TrySetResult();
            }
        };

        var ct = TestContext.Current.CancellationToken;
        var inicio = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var operacion = host.RunCancellableAsync<int>((_, token) => EsperarCancelacion(token, inicio), ct);
        try
        {
            await inicio.Task.WaitAsync(TimeSpan.FromSeconds(2), ct);
            await host.WriteAsync(core => core.UpsertAccount(Cuenta()));
            await primerAviso.Task.WaitAsync(TimeSpan.FromSeconds(2), ct);
            await host.WriteAsync(core => core.UpsertAccount(Cuenta() with { Username = "otra" }));

            await Task.Run(host.Shutdown, ct).WaitAsync(TimeSpan.FromSeconds(35), ct);

            var error = await Record.ExceptionAsync(() => operacion.WaitAsync(TimeSpan.FromSeconds(5), ct));
            Assert.True(error is OperationCanceledException or CoreException.Closed);
            await Assert.ThrowsAsync<CoreException.Closed>(() => host.ReadAsync(core => core.Accounts()));
        }
        finally
        {
            liberarManejador.Set();
        }

        await Assert.ThrowsAsync<TimeoutException>(() => avisoPosterior.Task.WaitAsync(TimeSpan.FromMilliseconds(200), ct));
    }

    private static Account Cuenta() => new(Platform.RetroAchievements, "juan", "juan", null, []);

    private static void ConsultarCuentaDesdeManejador(CoreHost host, TaskCompletionSource<Account> leida)
    {
        try
        {
            var consulta = host.ReadAsync(core => core.Accounts());
            if (!consulta.Wait(TimeSpan.FromSeconds(5)))
                throw new TimeoutException("El manejador no pudo consultar el core.");
            leida.TrySetResult(Assert.Single(consulta.GetAwaiter().GetResult()));
        }
        catch (Exception error)
        {
            leida.TrySetException(error);
        }
    }

    private static int EsperarCancelacion(CancelToken token, TaskCompletionSource inicio)
    {
        inicio.TrySetResult();
        var tiempo = Stopwatch.StartNew();
        while (!token.IsCancelled())
        {
            if (tiempo.Elapsed >= TimeSpan.FromSeconds(10))
                throw new TimeoutException("El token de Rust no se canceló.");
            Thread.Sleep(10);
        }

        throw new CoreException.Cancelled();
    }

    private sealed class AlmacenConFallo : SecretStore
    {
        public string? Get(string key) => throw new InvalidOperationException("key=SECRET");
        public void Put(string key, string value) => throw new InvalidOperationException("key=SECRET");
        public void Remove(string key) => throw new InvalidOperationException("key=SECRET");
    }
}
