using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Common;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Settings;
using Logros.Presentation.Sync;
using Logros.Presentation.Tests.Fakes;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class SettingsViewModelTests
{
    [Fact]
    public async Task Saving_sgdb_key_triggers_art_sync()
    {
        using var entorno = new Entorno();
        await entorno.Vm.SaveSgdbKeyAsync("   ");
        Assert.Null(entorno.Secretos.Get(SecretKeys.SgdbApiKey));
        Assert.Equal(0, entorno.Sync.ArtCalls);

        await entorno.Vm.SaveSgdbKeyAsync(" clave ");
        await Esperas.Hasta(() => entorno.Sync.ArtCalls == 1 && entorno.Vm.HasSgdbKey);
        Assert.Equal("clave", entorno.Secretos.Get(SecretKeys.SgdbApiKey));
        Assert.Equal(0, entorno.Sync.SyncCalls);

        await entorno.Vm.RemoveSgdbKeyAsync();
        Assert.False(entorno.Vm.HasSgdbKey);
        Assert.Null(entorno.Secretos.Get(SecretKeys.SgdbApiKey));
        Assert.Equal(1, entorno.Sync.ArtCalls);
    }

    [Fact]
    public async Task Failed_sgdb_key_write_reaches_the_page_and_allows_retry()
    {
        var secretos = new AlmacénConFallo();
        using var entorno = new Entorno(secretos);

        await Assert.ThrowsAsync<IOException>(() => entorno.Vm.SaveSgdbKeyAsync("clave").ConLímite());
        Assert.False(entorno.Vm.HasSgdbKey);
        Assert.Equal(0, entorno.Sync.ArtCalls);

        secretos.Falla = false;
        await entorno.Vm.SaveSgdbKeyAsync("clave").ConLímite();
        Assert.True(entorno.Vm.HasSgdbKey);
    }

    [Fact]
    public async Task Saving_sgdb_key_defers_art_until_sync_ends_even_after_leaving_settings()
    {
        using var entorno = new Entorno();
        var liberar = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        entorno.Sync.OnSyncAll = async ct =>
        {
            await liberar.Task.WaitAsync(ct);
            return [];
        };
        var externa = entorno.Sync.SyncAllAsync(TestContext.Current.CancellationToken);

        await entorno.Vm.SaveSgdbKeyAsync("clave").ConLímite();

        Assert.True(entorno.Vm.HasSgdbKey);
        Assert.Equal(0, entorno.Sync.ArtCalls);
        entorno.Vm.Dispose();
        liberar.TrySetResult();
        await externa.ConLímite();
        await Esperas.Hasta(() => entorno.Sync.ArtCalls == 1);
    }

    [Fact]
    public async Task Unlink_delegates_and_reports_error_text()
    {
        using var entorno = new Entorno();
        var error = new LinkResult.Error("No se pudo desvincular la cuenta. Inténtalo de nuevo.");
        entorno.Cuentas.OnUnlink = _ => error;

        Assert.Equal(error, await entorno.Vm.UnlinkAsync(Platform.Steam));

        Assert.Equal([Platform.Steam], entorno.Cuentas.UnlinkCalls);
        Assert.Equal(error.Message, entorno.Vm.Error);
    }

    [Fact]
    public async Task Unknown_appearance_values_fall_back_to_defaults()
    {
        using var host = TestCores.OpenTemp();
        using var apariencia = new AppearanceSettings(host);
        await apariencia.SetModeAsync(ThemeMode.Dark);
        await apariencia.SetAccentAsync(AccentColor.Azul);
        await Esperas.Hasta(() => apariencia.Mode == ThemeMode.Dark && apariencia.Accent == AccentColor.Azul);
        Assert.Equal("DARK", await host.ReadAsync(core => core.Setting("appearance.mode")));
        Assert.Equal("AZUL", await host.ReadAsync(core => core.Setting("appearance.accent")));

        await host.WriteAsync(core =>
        {
            core.PutSetting("appearance.mode", "dark");
            core.PutSetting("appearance.accent", "1");
        });

        await Esperas.Hasta(() => apariencia.Mode == ThemeMode.System && apariencia.Accent == AccentColor.Morado);
    }

    [Fact]
    public async Task Sync_interval_round_trips_through_core()
    {
        using var entorno = new Entorno();

        await entorno.Vm.SetSyncIntervalAsync(SyncInterval.Manual);
        Assert.Equal(SyncInterval.Manual, await entorno.Host.ReadAsync(core => core.UserPreferences().SyncInterval));
        await Esperas.Hasta(() => entorno.Vm.SyncInterval == SyncInterval.Manual);

        await entorno.Host.WriteAsync(core => core.SetSyncInterval(SyncInterval.Hours6));
        await Esperas.Hasta(() => entorno.Vm.SyncInterval == SyncInterval.Hours6);
    }

    [Fact]
    public async Task Settings_exposes_sync_action_progress_and_database_stats()
    {
        using var entorno = new Entorno();
        await entorno.Host.WriteAsync(core => core.UpsertAccount(new(Platform.Steam, "123", "cuenta", null, [])));
        await entorno.Host.WriteAsync(core => core.SetSyncState(Platform.Steam, 123_000));
        await Esperas.Hasta(() => entorno.Vm.Stats?.Accounts == 1 && entorno.Vm.Accounts.Count == 1);
        await Esperas.Hasta(() => entorno.Vm.LastSyncMs == 123_000);

        var liberar = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        entorno.Sync.OnSyncAll = async ct =>
        {
            await liberar.Task.WaitAsync(ct);
            return [];
        };

        entorno.Vm.SyncNow();
        await Esperas.Hasta(() => entorno.Sync.SyncCalls == 1);
        Assert.True(entorno.Vm.IsSyncing);
        var estado = entorno.Sync.State;
        entorno.Sync.Publish(estado with
        {
            Snapshot = estado.Snapshot with
            {
                Platforms = [new(Platform.Steam, SyncPhase.Details, 2, 5, 0, 0, null)],
            },
        });
        Assert.Equal("Detalles 2/5", SyncTexts.PlatformRunProgressText(Assert.Single(entorno.Vm.PlatformProgress)));
        liberar.TrySetResult();
    }

    [Fact]
    public async Task Settings_reads_linked_accounts_from_credentials_and_refreshes_after_unlink()
    {
        using var entorno = new Entorno();
        entorno.Secretos.Put(SecretKeys.PsnTokens, "sesión");
        entorno.Secretos.Put(SecretKeys.SteamId, "123");
        await entorno.Host.WriteAsync(core => core.UpsertAccount(new(Platform.Psn, "1", "cuenta", null, [])));
        await Esperas.Hasta(() => entorno.Vm.Linked.Count > 0);
        Assert.Equal([Platform.Psn], entorno.Vm.Linked);
        entorno.Cuentas.OnUnlink = _ =>
        {
            entorno.Secretos.Remove(SecretKeys.PsnTokens);
            return new LinkResult.Ok();
        };

        Assert.IsType<LinkResult.Ok>(await entorno.Vm.UnlinkAsync(Platform.Psn));

        await Esperas.Hasta(() => entorno.Vm.Linked.Count == 0);
    }

    [Fact]
    public async Task Verbose_toggle_persists_log_level()
    {
        using var entorno = new Entorno();
        Assert.False(entorno.Vm.VerboseLogging);

        entorno.Vm.VerboseLogging = true;
        await Esperas.HastaAsync(async () =>
            await entorno.Host.ReadAsync(core => core.Setting("log.level")) == "debug");
        Assert.True(entorno.Vm.VerboseLogging);

        entorno.Vm.VerboseLogging = false;
        await Esperas.HastaAsync(async () =>
            await entorno.Host.ReadAsync(core => core.Setting("log.level")) == "info");
        Assert.False(entorno.Vm.VerboseLogging);
    }

    [Fact]
    public async Task Verbose_loads_from_setting()
    {
        using var host = TestCores.OpenTemp();
        await host.WriteAsync(core => core.PutSetting("log.level", "debug"));
        var ui = new ImmediateDispatcher();
        var sync = new FakeSyncService();
        using var controller = new SyncController(sync, host, ui);
        using var apariencia = new AppearanceSettings(host);
        using var vm = new SettingsViewModel(host, sync, new FakeAccountService(), new MemorySecretStore(),
            controller, apariencia, ui, new FakeLogsFolder());

        await Esperas.Hasta(() => vm.VerboseLogging);
        Assert.True(vm.VerboseLogging);
    }

    [Fact]
    public void Open_logs_folder_calls_port()
    {
        using var entorno = new Entorno();

        entorno.Vm.OpenLogsFolderCommand.Execute(null);

        Assert.Equal(1, entorno.LogsFolder.OpenCalls);
    }

    [Fact]
    public async Task Verbose_toggle_reverts_property_and_log_level_when_write_fails()
    {
        using var host = TestCores.OpenTemp();
        var ui = new ImmediateDispatcher();
        var sync = new FakeSyncService();
        using var controller = new SyncController(sync, host, ui);
        using var apariencia = new AppearanceSettings(host);
        var llamadasNivel = new List<bool>();
        var fallaEscritura = true;
        using var vm = new SettingsViewModel(host, sync, new FakeAccountService(), new MemorySecretStore(),
            controller, apariencia, ui, new FakeLogsFolder(),
            setVerbose: valor => { lock (llamadasNivel) llamadasNivel.Add(valor); },
            writeLogLevel: valor => fallaEscritura
                ? Task.FromException(new IOException("disco lleno"))
                : host.WriteAsync(core => core.PutSetting(SettingsViewModel.LogLevelSettingKey, valor)));

        vm.VerboseLogging = true;
        await Esperas.Hasta(() =>
        {
            lock (llamadasNivel)
                return !vm.VerboseLogging && llamadasNivel.Count >= 2;
        });
        lock (llamadasNivel)
            Assert.Equal([true, false], llamadasNivel);

        // Dirección inversa: parte de debug guardado y falla al desactivar.
        fallaEscritura = false;
        vm.VerboseLogging = true;
        await Esperas.HastaAsync(async () =>
            await host.ReadAsync(core => core.Setting("log.level")) == "debug");
        await Esperas.Hasta(() => vm.VerboseLogging);

        lock (llamadasNivel)
            llamadasNivel.Clear();
        fallaEscritura = true;
        vm.VerboseLogging = false;
        await Esperas.Hasta(() =>
        {
            lock (llamadasNivel)
                return vm.VerboseLogging && llamadasNivel.Count >= 2;
        });
        lock (llamadasNivel)
            Assert.Equal([false, true], llamadasNivel);
    }

    private sealed class Entorno : IDisposable
    {
        public CoreHost Host { get; } = TestCores.OpenTemp();
        public MemorySecretStore Secretos { get; } = new();
        public FakeSyncService Sync { get; } = new();
        public FakeAccountService Cuentas { get; } = new();
        public FakeLogsFolder LogsFolder { get; } = new();
        private readonly SyncController _controller;
        private readonly AppearanceSettings _apariencia;
        public SettingsViewModel Vm { get; }

        public Entorno(SecretStore? secretos = null)
        {
            var ui = new ImmediateDispatcher();
            _controller = new(Sync, Host, ui);
            _apariencia = new(Host);
            Vm = new(Host, Sync, Cuentas, secretos ?? Secretos, _controller, _apariencia, ui, LogsFolder);
        }

        public void Dispose()
        {
            Vm.Dispose();
            _apariencia.Dispose();
            _controller.Dispose();
            Host.Dispose();
        }
    }

    private sealed class FakeLogsFolder : ILogsFolder
    {
        public int OpenCalls { get; private set; }
        public void Open() => OpenCalls++;
    }

    private sealed class AlmacénConFallo : SecretStore
    {
        private readonly MemorySecretStore _almacén = new();
        public bool Falla { get; set; } = true;

        public string? Get(string clave) => _almacén.Get(clave);
        public void Remove(string clave) => _almacén.Remove(clave);

        public void Put(string clave, string valor)
        {
            if (Falla)
                throw new IOException();
            _almacén.Put(clave, valor);
        }
    }
}
