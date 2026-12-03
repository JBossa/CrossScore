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
            new LiveReload<GameArt?>(host, ui, [DataTopic.GameArt, DataTopic.Games],
                core => core.FoundArt().FirstOrDefault(entrada => entrada.Key == key)?.Art, AplicarArte),
        ];
    }

    public DetailOptions Options { get; private set; }
    public DetailUi? State { get; private set; }

    public int? NextTab() => CambiarPestaña(actual => actual + 1);
    public int? PrevTab() => CambiarPestaña(actual => actual - 1);
    public int? SelectTab(int index) => CambiarPestaña(_ => index);

    public void CycleSort() => CambiarOpciones(opciones => opciones with { Sort = opciones.Sort.Next() });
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

            _datos = datos;
            if (ActualizarEstado())
                OnPropertyChanged(nameof(State));
        }
    }

    private void AplicarArte(GameArt? arte)
    {
        lock (_actualización)
        {
            if (_cerrado || (_arteLeído && _arte == arte))
                return;

            _arte = arte;
            _arteLeído = true;
            if (ActualizarEstado())
                OnPropertyChanged(nameof(State));
        }
    }

    private bool ActualizarEstado()
    {
        var anterior = State;
        State = _arteLeído && _datos is { } datos ? GameDetailLogic.BuildDetailUi(datos, Options, _zona, _arte) : null;
        return anterior is not null || State is not null;
    }
}
