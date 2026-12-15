// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/GameListViewModel.kt.
using CommunityToolkit.Mvvm.ComponentModel;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Infrastructure;

namespace Logros.Presentation.Games;

public sealed class GameListViewModel : ObservableObject, IDisposable
{
    private static readonly TimeSpan EsperaArte = TimeSpan.FromMilliseconds(150);
    private readonly TimeProvider _reloj;
    private readonly IDisposable[] _recargas;
    private readonly ITimer _temporizadorArte;
    private readonly Lock _actualización = new();
    private GameListEntry[]? _juegos;
    private Dictionary<GameKey, GameGroupProgress[]> _grupos = [];
    private Dictionary<GameKey, GameArt>? _arte;
    private Dictionary<GameKey, GameArt>? _artePendiente;
    private long _últimoCambioArte;
    private bool _cerrado;

    public GameListViewModel(CoreHost host, IUiDispatcher ui, TimeProvider time, bool hallOfFame = false)
    {
        Query = new() { HallOfFame = hallOfFame };
        _reloj = time;
        _temporizadorArte = time.CreateTimer(_ => ui.Post(PublicarArtePendiente), null,
            Timeout.InfiniteTimeSpan, Timeout.InfiniteTimeSpan);
        _recargas =
        [
            new LiveReload<ListaDeJuegos>(host, ui, [DataTopic.Games, DataTopic.Achievements],
                core => new(core.GameList(), Agrupar(core.GameGroupProgress())), AplicarJuegos),
            new LiveReload<Dictionary<GameKey, GameArt>>(host, ui, [DataTopic.GameArt, DataTopic.Games],
                core => core.FoundArt().ToDictionary(entrada => entrada.Key, entrada => entrada.Art), AplicarArte),
            new LiveReload<IReadOnlyList<Platform?>>(host, ui, [DataTopic.Accounts],
                core => GameListLogic.LinkedPlatformChips(core.Accounts().Select(cuenta => cuenta.Platform).ToArray()),
                AplicarPlataformas),
        ];
    }

    public GameListQuery Query { get; private set; }
    public IReadOnlyList<GameRowUi> Rows { get; private set; } = [];
    /// <summary>Solo en la Vitrina, y sin filtrar por plataforma. Cambia a la vez que <see cref="Rows"/>.</summary>
    public PodioUi? Podio { get; private set; }
    public IReadOnlyList<Platform?> PlatformChips { get; private set; } = [null];
    public bool IsLoaded => _juegos is not null && _arte is not null;

    public void SetPlatform(Platform? platform) => CambiarConsulta(consulta => consulta with { Platform = platform });
    public void SetFilter(GameFilter filter) => CambiarConsulta(consulta => consulta with { Filter = filter });
    public void SetSort(GameSort sort) => CambiarConsulta(consulta => consulta with { Sort = sort });
    public void SetSearch(string text) => CambiarConsulta(consulta => consulta with { Search = text.Trim() });
    public void CycleSort() => CambiarConsulta(consulta => consulta with
    {
        Sort = consulta.HallOfFame
            ? consulta.Sort == GameSort.Recent ? GameSort.Alpha : GameSort.Recent
            : consulta.Sort.Next(),
    });

    public void Dispose()
    {
        lock (_actualización)
            _cerrado = true;
        _temporizadorArte.Dispose();
        foreach (var recarga in _recargas)
            recarga.Dispose();
    }

    private void CambiarConsulta(Func<GameListQuery, GameListQuery> cambiar)
    {
        lock (_actualización)
        {
            if (_cerrado)
                return;

            var consulta = cambiar(Query);
            if (consulta == Query)
                return;

            Query = consulta;
            var hayFilas = ActualizarFilas();
            OnPropertyChanged(nameof(Query));
            if (hayFilas)
                OnPropertyChanged(nameof(Rows));
        }
    }

    private void AplicarJuegos(ListaDeJuegos lista)
    {
        lock (_actualización)
        {
            if (_cerrado)
                return;

            _juegos = lista.Juegos;
            _grupos = lista.Grupos;
            PublicarFilas();
        }
    }

    private void AplicarPlataformas(IReadOnlyList<Platform?> plataformas)
    {
        lock (_actualización)
        {
            if (_cerrado || PlatformChips.SequenceEqual(plataformas))
                return;

            PlatformChips = plataformas;
            OnPropertyChanged(nameof(PlatformChips));
        }
    }

    private void AplicarArte(Dictionary<GameKey, GameArt> arte)
    {
        lock (_actualización)
        {
            if (_cerrado)
                return;

            if (_arte is null)
            {
                _arte = arte;
                PublicarFilas();
            }
            else if (!MismoArte(arte, _artePendiente ?? _arte))
            {
                _artePendiente = arte;
                _últimoCambioArte = _reloj.GetTimestamp();
                _temporizadorArte.Change(EsperaArte, Timeout.InfiniteTimeSpan);
            }
        }
    }

    private void PublicarArtePendiente()
    {
        lock (_actualización)
        {
            if (_cerrado || _artePendiente is not { } pendiente)
                return;

            var falta = EsperaArte - _reloj.GetElapsedTime(_últimoCambioArte);
            if (falta > TimeSpan.Zero)
            {
                _temporizadorArte.Change(TimeSpan.FromMilliseconds(Math.Ceiling(falta.TotalMilliseconds)),
                    Timeout.InfiniteTimeSpan);
                return;
            }

            _artePendiente = null;
            if (MismoArte(pendiente, _arte!))
                return;

            _arte = pendiente;
            PublicarFilas();
        }
    }

    private void PublicarFilas()
    {
        if (ActualizarFilas())
            OnPropertyChanged(nameof(Rows));
    }

    private bool ActualizarFilas()
    {
        if (_juegos is null || _arte is null)
            return false;

        Rows = GameListLogic.ApplyQuery(_juegos, Query)
            .Select(juego => GameListLogic.ToRowUi(juego, _arte.GetValueOrDefault(juego.Game.Key),
                _grupos.GetValueOrDefault(juego.Game.Key), Query.UsesGlobalProgress))
            .ToArray();
        Podio = Query.HallOfFame ? GameListLogic.Podio(_juegos, _grupos) : null;
        return true;
    }

    private static Dictionary<GameKey, GameGroupProgress[]> Agrupar(GameGroupProgress[] grupos) =>
        grupos.GroupBy(grupo => grupo.Game).ToDictionary(grupo => grupo.Key, grupo => grupo.ToArray());

    private static bool MismoArte(Dictionary<GameKey, GameArt> actual, Dictionary<GameKey, GameArt> anterior) =>
        actual.Count == anterior.Count && actual.All(entrada => anterior.GetValueOrDefault(entrada.Key) == entrada.Value);

    private sealed record ListaDeJuegos(GameListEntry[] Juegos, Dictionary<GameKey, GameGroupProgress[]> Grupos);
}
