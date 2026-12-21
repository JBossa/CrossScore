using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Tests.Fakes;
using Logros.Presentation.TierLists;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class TierListsViewModelTests
{
    private static readonly TierListSource Jugados = new(TierListSourceKind.Played, null);

    private sealed class DespachadorEnCola : IUiDispatcher
    {
        public TaskCompletionSource<Action> Pendiente { get; } = new(TaskCreationOptions.RunContinuationsAsynchronously);
        public void Post(Action action) => Pendiente.TrySetResult(action);
    }

    [Fact]
    public async Task EmptyGallery_WaitsForFirstLoad()
    {
        using var host = TestCores.OpenTemp();
        var ui = new DespachadorEnCola();
        using var galería = new TierListsViewModel(host, ui);
        var aplicar = await ui.Pendiente.Task.WaitAsync(TimeSpan.FromSeconds(10), TestContext.Current.CancellationToken);
        Assert.False(galería.Loaded);
        Assert.False(galería.IsEmpty);
        aplicar();
        Assert.True(galería.Loaded);
        Assert.True(galería.IsEmpty);
    }

    [Fact]
    public async Task Create_AppearsFirstInGallery()
    {
        using var host = TestCores.OpenTemp();
        using var galería = new TierListsViewModel(host, new ImmediateDispatcher());
        await galería.CreateAsync("Primera", Jugados);
        var id = await galería.CreateAsync(" Segunda ", Jugados);
        await Esperas.Hasta(() => galería.Items.Count == 2);
        Assert.False(galería.IsEmpty);
        var fila = galería.Items[0];
        Assert.Equal(id, fila.Id);
        Assert.Equal("Segunda", fila.Name);
        Assert.Equal("Jugados", fila.SourceText);
        Assert.Equal("Sin juegos todavía", fila.CountText);
        Assert.Empty(fila.PreviewCovers);
    }

    [Fact]
    public async Task Import_InvalidFile_ReportsSpanishMessage()
    {
        using var host = TestCores.OpenTemp();
        using var galería = new TierListsViewModel(host, new ImmediateDispatcher());
        await galería.ImportAsync("no es JSON");
        Assert.Equal("El archivo no es una tier list válida.", galería.ErrorMessage);
        await galería.CreateAsync("Favoritos", Jugados);
        Assert.Null(galería.ErrorMessage);
    }

    [Fact]
    public async Task Import_MissingGame_CreatesListAndReportsSkipped()
    {
        using var host = TestCores.OpenTemp();
        using var galería = new TierListsViewModel(host, new ImmediateDispatcher());
        var resultado = await galería.ImportAsync("""
            {
              "format": "logros.tierlist", "version": 1, "name": "Mis platinos",
              "source": { "kind": "PLATINUM", "platform": "PSN" },
              "tiers": [{ "name": "S", "color": "#FF7F7F",
                "games": [{ "platform": "PSN", "id": "NPWR12345_00", "title": "Bloodborne" }] }],
              "added": [], "excluded": []
            }
            """);
        Assert.Null(galería.ErrorMessage);
        Assert.Equal(1u, resultado.Skipped);
        await Esperas.Hasta(() => galería.Items.Count == 1);
        Assert.Equal(resultado.ListId, galería.Items[0].Id);
        Assert.Equal("Platinos · PlayStation", galería.Items[0].SourceText);
    }

    [Fact]
    public async Task Create_EmptyName_ReportsErrorWithoutSaving()
    {
        using var host = TestCores.OpenTemp();
        using var galería = new TierListsViewModel(host, new ImmediateDispatcher());
        Assert.Equal(0L, await galería.CreateAsync("  ", Jugados));
        Assert.Equal("El nombre de la lista debe tener entre 1 y 80 caracteres.", galería.ErrorMessage);
        Assert.Empty(await host.ReadAsync(core => core.TierLists()));
    }

    [Fact]
    public async Task Edit_Export_Import_Delete_RefreshGallery()
    {
        using var host = TestCores.OpenTemp();
        using var galería = new TierListsViewModel(host, new ImmediateDispatcher());
        var id = await galería.CreateAsync("Primera", Jugados);
        await galería.UpdateAsync(id, "Favoritos", new(TierListSourceKind.Manual, null));
        await Esperas.Hasta(() => galería.Items.FirstOrDefault()?.Name == "Favoritos");
        var copia = await galería.ImportAsync(await galería.ExportAsync(id));
        Assert.NotEqual(id, copia.ListId);
        Assert.Equal(0u, copia.Skipped);
        await galería.DeleteAsync(id);
        await Esperas.Hasta(() => galería.Items is [{ Name: "Favoritos (importada)" }]);
        Assert.Equal("Solo los que añada a mano", galería.Items[0].SourceText);
        await host.WriteAsync(core => core.DeleteTierList(copia.ListId));
        await Esperas.Hasta(() => galería.IsEmpty);
    }
}
