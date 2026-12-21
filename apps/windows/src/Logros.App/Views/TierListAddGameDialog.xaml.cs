using Logros.Core.Ffi;
using Logros.Presentation.Games;
using Logros.Presentation.TierLists;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace Logros.App.Views;

public sealed partial class TierListAddGameDialog : ContentDialog
{
    private readonly GameListEntry[] _biblioteca;

    internal TierListAddGameDialog(GameListEntry[] biblioteca)
    {
        _biblioteca = biblioteca;
        InitializeComponent();
        Buscar();
    }

    internal GameKey? SelectedGame => (Resultados.SelectedItem as Game)?.Key;

    private void AlElegir(object sender, SelectionChangedEventArgs e) =>
        IsPrimaryButtonEnabled = SelectedGame is not null;

    private void AlBuscar(object sender, TextChangedEventArgs e) => Buscar();

    private void Buscar()
    {
        var juegos = GameListLogic.ApplyQuery(_biblioteca, new(Sort: GameSort.Alpha) { Search = Campo.Text });
        Resultados.ItemsSource = juegos.Select(j => j.Game).ToArray();
        Estado.Text = TierListTexts.AddGameEmpty(Campo.Text);
        Estado.Visibility = juegos.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
    }
}
