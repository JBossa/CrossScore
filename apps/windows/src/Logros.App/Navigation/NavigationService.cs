// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/AppRoot.kt.
using Logros.App.Composition;
using Logros.App.Views;
using Logros.App.Views.Link;
using Logros.Core.Ffi;
using Logros.Presentation.Games;
using Logros.Presentation.Navigation;
using Logros.Presentation.Shell;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media.Animation;

namespace Logros.App.Navigation;

internal sealed class NavigationService : IDisposable
{
    private readonly Frame _frame;
    private readonly Navigator _navegador;
    private readonly AppServices _servicios;
    private Dest? _destino;
    private Section? _sección;
    private bool _mostrarCuentas;
    private readonly Dictionary<Dest, (GameListQuery? Consulta, GameKey? Selección)> _listas = [];

    public NavigationService(Frame frame, Navigator navegador, AppServices servicios)
    {
        _frame = frame;
        _frame.IsNavigationStackEnabled = false;
        _navegador = navegador;
        _servicios = servicios;
        navegador.Changed += MostrarDestino;
        MostrarDestino();
    }

    public void OpenAccounts()
    {
        if (_frame.Content is SettingsPage { IsLoaded: true } ajustes)
        {
            ajustes.IrACuentas();
            return;
        }

        _mostrarCuentas = true;
        _navegador.SwitchTo(new Dest.Settings());
    }

    public void Dispose()
    {
        _navegador.Changed -= MostrarDestino;
        (_frame.Content as IDisposable)?.Dispose();
    }

    private void MostrarDestino()
    {
        var destino = _navegador.Current;
        if (!_mostrarCuentas && _destino == destino && _sección == _navegador.Section)
            return;

        if (_destino is { } anterior && _frame.Content is GamesPage juegos)
            _listas[anterior] = (juegos.Consulta, juegos.Selección);

        _destino = destino;
        _sección = _navegador.Section;
        var página = destino switch
        {
            Dest.Home => typeof(HomePage),
            Dest.Games or Dest.PlatformGames or Dest.HallOfFame => typeof(GamesPage),
            Dest.Backlog => typeof(BacklogPage),
            Dest.GameDetail => typeof(GameDetailPage),
            Dest.Profile => typeof(ProfilePage),
            Dest.Stats => typeof(StatsPage),
            Dest.Settings => typeof(SettingsPage),
            Dest.LinkRa => typeof(RaLinkPage),
            Dest.LinkSteam => typeof(SteamLinkPage),
            Dest.LinkPsn => typeof(PsnLinkPage),
            Dest.LinkXbox => typeof(XboxLinkPage),
            _ => typeof(PlaceholderPage),
        };
        var lista = _listas.GetValueOrDefault(destino);
        var visita = new PageVisit(_servicios, _navegador, destino, _mostrarCuentas, OpenAccounts, lista.Consulta, lista.Selección);
        _mostrarCuentas = false;
        _frame.Navigate(página, visita, new SuppressNavigationTransitionInfo());
    }
}

internal sealed record PageVisit(AppServices Services, Navigator Navigator, Dest Destination, bool ShowAccounts,
    Action OpenAccounts, GameListQuery? GameQuery, GameKey? SelectedGame);
