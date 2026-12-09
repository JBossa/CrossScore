// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/GameDetailViewModel.kt
// y de la memoria del detalle en apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/AppRoot.kt.
using System.Collections.Concurrent;
using System.Collections.Frozen;
using System.Runtime.CompilerServices;
using CommunityToolkit.Mvvm.ComponentModel;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Infrastructure;

namespace Logros.Presentation.Games;

public sealed class GameDetailMemory
{
    // Cada app comparte un host. La memoria se libera junto a él.
    private static readonly ConditionalWeakTable<CoreHost, GameDetailMemory> PorHost = new();
    private readonly ConcurrentDictionary<GameKey, DetailOptions> _opciones = new();

    internal static GameDetailMemory Para(CoreHost host) => PorHost.GetOrCreateValue(host);
    internal DetailOptions Leer(GameKey clave) => _opciones.TryGetValue(clave, out var opciones) ? opciones : new();
    internal void Guardar(GameKey clave, DetailOptions opciones) => _opciones[clave] = opciones;
}

public sealed class GameDetailViewModel : ObservableObject, IDisposable
{
    private readonly GameKey _clave;
    private readonly TimeZoneInfo _zona;
    private readonly GameDetailMemory _memoria;
    private readonly IDisposable[] _recargas;
    private readonly Lock _actualización = new();
    private GameDetailData? _datos;
    private GameArt? _arte;
    private bool _arteLeído;
    private bool _datosLeídos;
    private bool _cerrado;

    public GameDetailViewModel(CoreHost host, IUiDispatcher ui, TimeProvider time, GameKey key,
        TimeZoneInfo? zone = null, GameDetailMemory? memory = null)
    {
        _clave = key;
        _zona = zone ?? TimeZoneInfo.Local;
        _memoria = memory ?? GameDetailMemory.Para(host);
        Options = _memoria.Leer(key);
        _recargas =
        [
            new LiveReload<GameDetailData?>(host, ui, [DataTopic.Games, DataTopic.Achievements, DataTopic.Accounts],
                core => core.GameDetail(key), AplicarDatos),
            new LiveReload<Catálogo>(host, ui, [DataTopic.GameArt, DataTopic.Games, DataTopic.Achievements, DataTopic.Settings],
                core => new(core.FoundArt().FirstOrDefault(entrada => entrada.Key == key)?.Art,
                    core.GameCatalogMetadata(key, false), core.GameCatalogMetadata(key, true),
                    core.Setting(BannerSetting(key)), core.Setting(IgdbPreferenceSetting(key)) == "manual",
                    core.Setting(GameGuidesCatalog.CustomPsnProfilesSetting(key))), AplicarArte),
        ];
    }

    public DetailOptions Options { get; private set; }
    public DetailUi? State { get; private set; }
    public GameMetadata? NativeMetadata { get; private set; }
    public GameMetadata? IgdbMetadata { get; private set; }
    public string? BannerOverride { get; private set; }
    public string? CustomPsnProfilesGuideUrl { get; private set; }
    public bool PreferIgdb { get; private set; }
    public static string BannerSetting(GameKey key) => $"windows.banner.{key.Platform}:{key.ExternalId}";
    public static string IgdbPreferenceSetting(GameKey key) => $"windows.igdb-match.{key.Platform}:{key.ExternalId}";
    public bool IsLoading => !_datosLeídos || !_arteLeído;

    public int? NextTab() => CambiarPestaña(actual => actual + 1);
    public int? PrevTab() => CambiarPestaña(actual => actual - 1);
    public int? SelectTab(int index) => CambiarPestaña(_ => index);

    public void CycleSort() => CambiarOpciones(opciones => opciones with { Sort = opciones.Sort.Next() });
    public void SetSort(AchievementSort sort) => CambiarOpciones(opciones => opciones with { Sort = sort });
    public void ToggleHideEarned() => CambiarOpciones(opciones => opciones with { HideEarned = !opciones.HideEarned });

    public void ToggleReveal(AchievementKey key) => ToggleRevealAll([key]);

    public void ToggleRevealAll(IReadOnlyCollection<AchievementKey> keys)
    {
        if (keys.Count == 0)
            return;

        CambiarOpciones(opciones =>
        {
            var revelados = opciones.Revealed;
            var siguientes = keys.All(revelados.Contains) ? revelados.Except(keys) : revelados.Union(keys);
            return opciones with { Revealed = siguientes.ToFrozenSet() };
        });
    }

    public void Dispose()
    {
        lock (_actualización)
            _cerrado = true;
        foreach (var recarga in _recargas)
            recarga.Dispose();
    }

    private int? CambiarPestaña(Func<int, int> destino)
    {
        lock (_actualización)
        {
            if (_cerrado || State is not { Tabs.Count: > 0 } estado)
                return null;

            var actual = Math.Clamp(Options.Tab, 0, estado.Tabs.Count - 1);
            var siguiente = destino(actual);
            if (siguiente == actual || siguiente < 0 || siguiente >= estado.Tabs.Count)
                return null;

            PublicarOpciones(Options with { Tab = siguiente });
            return siguiente;
        }
    }

    private void CambiarOpciones(Func<DetailOptions, DetailOptions> cambiar)
    {
        lock (_actualización)
        {
            if (!_cerrado)
                PublicarOpciones(cambiar(Options));
        }
    }

    private void PublicarOpciones(DetailOptions opciones)
    {
        Options = opciones;
        _memoria.Guardar(_clave, opciones);
        var cambioDeEstado = ActualizarEstado();
        OnPropertyChanged(nameof(Options));
        if (cambioDeEstado)
            OnPropertyChanged(nameof(State));
    }

    private void AplicarDatos(GameDetailData? datos)
    {
        lock (_actualización)
        {
            if (_cerrado)
                return;

            var cargando = IsLoading;
            _datos = datos;
            _datosLeídos = true;
            if (ActualizarEstado())
                OnPropertyChanged(nameof(State));
            if (cargando && !IsLoading)
                OnPropertyChanged(nameof(IsLoading));
        }
    }

    private void AplicarArte(Catálogo catálogo)
    {
        lock (_actualización)
        {
            if (_cerrado)
                return;

            var cambióBanner = BannerOverride != catálogo.Banner;
            var cambióGuíaPsn = CustomPsnProfilesGuideUrl != catálogo.GuíaPsnProfiles;
            BannerOverride = catálogo.Banner;
            CustomPsnProfilesGuideUrl = catálogo.GuíaPsnProfiles;
            if (_arteLeído && _arte == catálogo.Arte && PreferIgdb == catálogo.PreferirIgdb &&
                MismosMetadatos(NativeMetadata, catálogo.Nativo) && MismosMetadatos(IgdbMetadata, catálogo.Igdb))
            {
                if (cambióBanner)
                    OnPropertyChanged(nameof(BannerOverride));
                if (cambióGuíaPsn)
                    OnPropertyChanged(nameof(CustomPsnProfilesGuideUrl));
                return;
            }

            var cargando = IsLoading;
            _arte = catálogo.Arte;
            NativeMetadata = catálogo.Nativo;
            IgdbMetadata = catálogo.Igdb;
            PreferIgdb = catálogo.PreferirIgdb;
            _arteLeído = true;
            if (ActualizarEstado())
                OnPropertyChanged(nameof(State));
            if (cargando && !IsLoading)
                OnPropertyChanged(nameof(IsLoading));
        }
    }

    private static bool MismosMetadatos(GameMetadata? actual, GameMetadata? nuevo) =>
        actual is null || nuevo is null ? actual == nuevo
            : actual.IgdbId == nuevo.IgdbId && actual.Summary == nuevo.Summary && actual.ReleaseDate == nuevo.ReleaseDate &&
              actual.CoverUrl == nuevo.CoverUrl && actual.HeroUrl == nuevo.HeroUrl &&
              actual.Developers.SequenceEqual(nuevo.Developers) && actual.Publishers.SequenceEqual(nuevo.Publishers) &&
              actual.Genres.SequenceEqual(nuevo.Genres) && actual.Screenshots.SequenceEqual(nuevo.Screenshots);

    private bool ActualizarEstado()
    {
        var anterior = State;
        State = _arteLeído && _datos is { } datos ? GameDetailLogic.BuildDetailUi(datos, Options, _zona, _arte) : null;
        return anterior is not null || State is not null;
    }

    private sealed record Catálogo(GameArt? Arte, GameMetadata? Nativo, GameMetadata? Igdb, string? Banner, bool PreferirIgdb, string? GuíaPsnProfiles);
}
