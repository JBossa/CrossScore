using System.Collections.ObjectModel;
using System.ComponentModel;
using Logros.Core.Ffi;
using Logros.Presentation.Games;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;

namespace Logros.App.Views;

public sealed partial class GameSearchDialog : ContentDialog, IDisposable
{
    private readonly GameListViewModel _modelo;
    private readonly ObservableCollection<GameRowUi> _filas = [];
    private XamlRoot? _raíz;
    private bool _cerrado;

    internal GameSearchDialog(GameListViewModel modelo)
    {
        _modelo = modelo;
        InitializeComponent();
        Resultados.ItemsSource = _filas;
        modelo.SetSort(GameSort.Alpha);
        modelo.PropertyChanged += CambióElModelo;
        Campo.TextChanged += AlCambiarTexto;
        ActualizarResultados();
    }

    internal GameKey? SelectedGame { get; private set; }
    internal string? CatalogQuery { get; private set; }

    public void Dispose()
    {
        if (_cerrado)
            return;

        _cerrado = true;
        if (_raíz is { } raíz)
            raíz.Changed -= AlCambiarRaíz;
        _raíz = null;
        _modelo.PropertyChanged -= CambióElModelo;
        _modelo.Dispose();
    }

    private void AlAbrir(ContentDialog sender, ContentDialogOpenedEventArgs args)
    {
        _raíz = XamlRoot;
        _raíz.Changed += AlCambiarRaíz;
        AlCambiarRaíz(_raíz, null);
        Campo.Focus(FocusState.Programmatic);
    }

    private void AlCambiarRaíz(XamlRoot sender, XamlRootChangedEventArgs? args) =>
        ÁreaDeResultados.Height = Math.Clamp(sender.Size.Height - 196, 72, 320);

    private void AlCambiarTexto(object sender, TextChangedEventArgs args)
    {
        _modelo.SetSearch(Campo.Text);
        if (!_modelo.IsLoaded)
            ActualizarResultados();
        if (_filas.Count > 0)
            Resultados.ScrollIntoView(_filas[0]);
    }

    private void CambióElModelo(object? sender, PropertyChangedEventArgs args)
    {
        if (args.PropertyName == nameof(GameListViewModel.Rows))
            ActualizarResultados();
    }

    private void ActualizarResultados()
    {
        var hayConsulta = _modelo.Query.Search.Length > 0;
        GameListLogic.ReconcileRows(_filas, hayConsulta ? _modelo.Rows : []);
        Resultados.Visibility = _filas.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
        Estado.Visibility = _filas.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
        Estado.Text = (hayConsulta, _modelo.IsLoaded, _modelo.Rows.Count) switch
        {
            (false, true, 0) => "Aún no hay juegos sincronizados.",
            (false, _, _) => "Escribe un título para buscar en todas tus plataformas.",
            (true, false, _) => "Buscando…",
            (true, true, 0) => "Ningún juego coincide con tu búsqueda.",
            _ => "",
        };
    }

    private void AlElegirJuego(object sender, ItemClickEventArgs args)
    {
        if (args.ClickedItem is not GameRowUi juego)
            return;

        SelectedGame = juego.Key;
        Hide();
    }

    private void AlBuscarEnCatálogo(object sender, RoutedEventArgs args)
    {
        CatalogQuery = Campo.Text.Trim();
        Hide();
    }

    private void AlPrepararFila(ListViewBase sender, ContainerContentChangingEventArgs args)
    {
        if (!args.InRecycleQueue && args.Item is GameRowUi juego)
            AutomationProperties.SetName(args.ItemContainer, $"{juego.Title}, {DescribeResult(juego.PlatformCaption, juego.SubPlatform)}");
    }

    public static string DescribeResult(string plataforma, string? consola) =>
        string.IsNullOrWhiteSpace(consola) ? plataforma : $"{plataforma} · {consola}";
}
