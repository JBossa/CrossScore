using Logros.Core.Ffi;
using Logros.Presentation.Games;
using Logros.Presentation.TierLists;
using Microsoft.UI.Xaml.Controls;

namespace Logros.App.Views;

public sealed partial class TierListFormDialog : ContentDialog
{
    private static readonly TierListSourceKind[] Orígenes =
        [TierListSourceKind.Played, TierListSourceKind.Completed, TierListSourceKind.Platinum, TierListSourceKind.Manual];
    private static readonly Platform?[] Plataformas = [null, .. BacklogPlatforms.All];
    private int _selecciónAnterior;

    internal TierListFormDialog(string nombre = "", TierListSource? origen = null)
    {
        InitializeComponent();
        Title = origen is null ? "Nueva tier list" : "Editar lista";
        PrimaryButtonText = origen is null ? "Crear" : "Guardar";
        Nombre.Text = nombre;
        Origen.ItemsSource = Orígenes.Select(tipo => TierListTexts.SourceLabel(new(tipo, null))).ToArray();
        Plataforma.ItemsSource = Plataformas.Select(TierListTexts.PlatformLabel).ToArray();
        Plataforma.SelectedIndex = Array.IndexOf(Plataformas, origen?.Platform);
        Origen.SelectionChanged += AlCambiarOrigen;
        Origen.SelectedIndex = Array.IndexOf(Orígenes, origen?.Kind ?? TierListSourceKind.Played);
    }

    internal string ListName => Nombre.Text.Trim();
    internal TierListSource Source => new(Orígenes[Origen.SelectedIndex], Plataformas[Plataforma.SelectedIndex]);

    private void AlCambiarNombre(object sender, TextChangedEventArgs e) =>
        IsPrimaryButtonEnabled = !string.IsNullOrWhiteSpace(Nombre.Text);

    private void AlCambiarOrigen(object sender, SelectionChangedEventArgs e)
    {
        if (Origen.SelectedIndex == Array.IndexOf(Orígenes, TierListSourceKind.Platinum))
        {
            _selecciónAnterior = Plataforma.SelectedIndex;
            Plataforma.SelectedIndex = Array.IndexOf(Plataformas, Platform.Psn);
            Plataforma.IsEnabled = false;
        }
        else if (!Plataforma.IsEnabled)
        {
            Plataforma.SelectedIndex = _selecciónAnterior;
            Plataforma.IsEnabled = true;
        }
    }
}
