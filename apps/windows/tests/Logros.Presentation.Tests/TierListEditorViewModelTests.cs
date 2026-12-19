using System.Runtime.InteropServices;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Tests.Fakes;
using Logros.Presentation.TierLists;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class TierListEditorViewModelTests : IDisposable
{
    private static readonly GameKey Clave = new(Platform.Steam, "1");
    private readonly DirectoryInfo _carpeta = Directory.CreateTempSubdirectory("logros-editor-");
    private readonly CoreHost _host;
    private long _id;

    public TierListEditorViewModelTests()
    {
        var ruta = Path.Combine(_carpeta.FullName, "logros.db");
        _host = CoreHost.Open(ruta, new MemorySecretStore());
        // El core solo incorpora juegos al sincronizar. Preparamos la biblioteca local sin cuentas ni red.
        Assert.Equal(0, sqlite3_open16(ruta, out var db));
        try
        {
            Assert.Equal(0, sqlite3_exec(db, """
                INSERT INTO game(platform, external_id, title, playtime_minutes)
                VALUES ('STEAM','1','Pokémon',10), ('STEAM','2','Portal',15), ('PSN','3','Astro',0)
                """, 0, 0, 0));
        }
        finally { sqlite3_close(db); }
    }

    [DllImport("winsqlite3.dll", CharSet = CharSet.Unicode, ExactSpelling = true)]
    private static extern int sqlite3_open16(string ruta, out nint db);
    [DllImport("winsqlite3.dll")]
    private static extern int sqlite3_exec(nint db, [MarshalAs(UnmanagedType.LPUTF8Str)] string sql,
        nint callback, nint datos, nint error);
    [DllImport("winsqlite3.dll")]
    private static extern int sqlite3_close(nint db);

    public void Dispose()
    {
        _host.Dispose();
        _carpeta.Delete(true);
    }

    private async Task<TierListEditorViewModel> AbrirAsync()
    {
        _id = await _host.ReadAsync(c => c.CreateTierList("Mis juegos", new(TierListSourceKind.Played, null)));
        var editor = new TierListEditorViewModel(_id, _host, new ImmediateDispatcher());
        await Esperas.Hasta(() => editor.Unranked.Count == 2);
        return editor;
    }

    [Fact]
    public async Task MoveAsync_MovesBetweenTiers()
    {
        using var editor = await AbrirAsync();
        var primero = editor.Tiers[0].Id;
        var segundo = editor.Tiers[1].Id;
        var tarea = editor.MoveAsync(Clave, primero, 0);
        Assert.Equal(Clave, Assert.Single(editor.Tiers[0].Games).Key);
        await tarea;
        await Esperas.Hasta(() => editor.CurrentView?.Tiers[0].Games.Length == 1);
        await editor.MoveAsync(Clave, segundo, 0);
        await Esperas.Hasta(() => editor.CurrentView?.Tiers[1].Games.Length == 1);
        Assert.Empty(editor.Tiers[0].Games);
        Assert.Equal(Clave, Assert.Single(editor.Tiers[1].Games).Key);
        Assert.Single(editor.Unranked);
    }

    [Fact]
    public async Task MoveAsync_ToNullReturnsToUnranked()
    {
        using var editor = await AbrirAsync();
        await editor.MoveAsync(Clave, editor.Tiers[0].Id, 0);
        await Esperas.Hasta(() => editor.CurrentView?.Unranked.Length == 1);
        await editor.MoveAsync(Clave, null, 0);
        await Esperas.Hasta(() => editor.CurrentView?.Unranked.Length == 2);
        Assert.Contains(editor.Unranked, j => j.Key == Clave);
    }

    [Fact]
    public async Task MoveAsync_ReturnToTrayPreservesCoreOrder()
    {
        using var editor = await AbrirAsync();
        var último = editor.Unranked[^1].Key;
        await editor.MoveAsync(último, editor.Tiers[0].Id, 0);
        await Esperas.Hasta(() => editor.CurrentView?.Unranked.Length == 1);
        var primeros = new System.Collections.Concurrent.ConcurrentQueue<GameKey>();
        editor.PropertyChanged += (_, e) =>
        {
            if (e.PropertyName == nameof(editor.Unranked) && editor.Unranked.Count == 2)
                primeros.Enqueue(editor.Unranked[0].Key);
        };
        await editor.MoveAsync(último, null, 0);
        await Esperas.Hasta(() => editor.CurrentView?.Unranked.Length == 2);
        Assert.DoesNotContain(último, primeros);
        editor.UnrankedFilter = "pokemon";
        Assert.Single(editor.Unranked);
        Assert.Equal(2, editor.UnrankedCount);
    }

    [Fact]
    public async Task UnrankedFilter_IgnoresCaseAndAccents()
    {
        using var editor = await AbrirAsync();
        editor.UnrankedFilter = "pokemon";
        Assert.Equal("Pokémon", Assert.Single(editor.Unranked).Title);
        editor.UnrankedFilter = "";
        Assert.Equal(2, editor.Unranked.Count);
    }

    [Fact]
    public async Task SaveTiers_DeletingTierSendsGamesToUnranked()
    {
        using var editor = await AbrirAsync();
        await editor.MoveAsync(Clave, editor.Tiers[0].Id, 0);
        await Esperas.Hasta(() => editor.CurrentView?.Unranked.Length == 1);
        var nivel = editor.Tiers[1];
        await editor.SaveTiersAsync([new(nivel.Id, "Bueno", "#aabbcc")]);
        await Esperas.Hasta(() => editor.CurrentView?.Tiers.Length == 1);
        Assert.Equal("#AABBCC", Assert.Single(editor.Tiers).Color);
        Assert.Contains(editor.Unranked, j => j.Key == Clave);
    }

    [Fact]
    public async Task LibraryAsync_ExcludesRankedAndUnrankedEvenWhenFiltered()
    {
        using var editor = await AbrirAsync();
        await editor.MoveAsync(Clave, editor.Tiers[0].Id, 0);
        await Esperas.Hasta(() => editor.CurrentView?.Tiers[0].Games.Length == 1);
        editor.UnrankedFilter = "astro";
        var candidato = Assert.Single(await editor.LibraryAsync());
        Assert.Equal("Astro", candidato.Game.Title);
        await editor.AddAsync(candidato.Game.Key);
        await Esperas.Hasta(() => editor.CurrentView?.Unranked.Length == 2);
        Assert.Empty(await editor.LibraryAsync());
    }

    [Fact]
    public async Task AddRemove_RefreshesFilteredTray()
    {
        using var editor = await AbrirAsync();
        editor.UnrankedFilter = "astro";
        Assert.Empty(editor.Unranked);
        var clave = new GameKey(Platform.Psn, "3");
        await editor.AddAsync(clave);
        await Esperas.Hasta(() => editor.Unranked.Count == 1);
        await editor.RemoveAsync(clave);
        await Esperas.Hasta(() => editor.Unranked.Count == 0);
    }

    [Fact]
    public async Task InvalidEdit_ReportsErrorAndKeepsGames()
    {
        using var editor = await AbrirAsync();
        await editor.SaveTiersAsync([]);
        Assert.Equal("Una tier list necesita entre 1 y 20 niveles.", editor.ErrorMessage);
        await editor.MoveAsync(Clave, -1, 0);
        Assert.False(string.IsNullOrWhiteSpace(editor.ErrorMessage));
        Assert.Contains(editor.Unranked, j => j.Key == Clave);
        await _host.WriteAsync(c => c.DeleteTierList(_id));
        await Esperas.Hasta(() => editor.CurrentView is null);
        Assert.Equal("La tier list ya no existe.", editor.Title);
    }
}
