using System.ComponentModel;
using Logros.App.Navigation;
using Logros.Core.Hosting;
using Logros.Presentation.Navigation;
using Logros.Presentation.TierLists;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;
using Windows.Storage;
using Windows.Storage.Pickers;

namespace Logros.App.Views;

public sealed partial class TierListsPage : Page, IDisposable
{
    private TierListsViewModel? _modelo;
    private Navigator? _navegador;
    private bool _ocupado;

    public TierListsPage() => InitializeComponent();

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        var visita = (PageVisit)e.Parameter;
        _navegador = visita.Navigator;
        _modelo = visita.Services.CreateTierLists();
        _modelo.PropertyChanged += AlActualizar;
        MostrarListas(_modelo);
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e) => Dispose();

    public void Dispose()
    {
        if (_modelo is null)
            return;
        _modelo.PropertyChanged -= AlActualizar;
        _modelo.Dispose();
        _modelo = null;
        _navegador = null;
    }

    private void MostrarListas(TierListsViewModel modelo)
    {
        Galería.ItemsSource = modelo.Items;
        Vacío.Visibility = modelo.IsEmpty ? Visibility.Visible : Visibility.Collapsed;
    }

    private void AlActualizar(object? sender, PropertyChangedEventArgs e)
    {
        if (e.PropertyName == nameof(TierListsViewModel.Items) && _modelo is { } modelo)
            MostrarListas(modelo);
        else if (e.PropertyName == nameof(TierListsViewModel.ErrorMessage) && _modelo?.ErrorMessage is { } error)
            MostrarAviso(error, InfoBarSeverity.Error);
    }

    private void AlAbrir(object sender, RoutedEventArgs e)
    {
        if (sender is Button { Tag: TierListRow fila })
            _navegador?.Push(new Dest.TierListEditor(fila.Id));
    }

    private async void AlCrear(object sender, RoutedEventArgs e) => await MostrarFormularioAsync(null);

    private async void AlEditar(object sender, RoutedEventArgs e) =>
        await MostrarFormularioAsync((TierListRow)((MenuFlyoutItem)sender).Tag);

    private Task MostrarFormularioAsync(TierListRow? fila) => EjecutarAsync("No se pudo guardar la tier list.", async modelo =>
    {
        var diálogo = new TierListFormDialog(fila?.Name ?? "", fila?.Source)
        {
            XamlRoot = XamlRoot,
            RequestedTheme = ActualTheme,
        };
        if (await diálogo.ShowAsync() != ContentDialogResult.Primary || _modelo != modelo)
            return;

        if (fila is null)
            await modelo.CreateAsync(diálogo.ListName, diálogo.Source);
        else
            await modelo.UpdateAsync(fila.Id, diálogo.ListName, diálogo.Source);
    });

    private async void AlEliminar(object sender, RoutedEventArgs e)
    {
        var fila = (TierListRow)((MenuFlyoutItem)sender).Tag;
        await EjecutarAsync("No se pudo eliminar la tier list.", async modelo =>
        {
            if (await TierListActions.ConfirmarEliminaciónAsync(this, fila.Name) && _modelo == modelo)
                await modelo.DeleteAsync(fila.Id);
        });
    }

    private async void AlImportar(object sender, RoutedEventArgs e)
    {
        await EjecutarAsync("No se pudo importar el archivo.", async modelo =>
        {
            var selector = new FileOpenPicker();
            TierListActions.AsociarVentana(XamlRoot, selector);
            selector.FileTypeFilter.Add(TierListActions.Extensión);
            if (await selector.PickSingleFileAsync() is not { } archivo || _modelo != modelo)
                return;

            var resultado = await modelo.ImportAsync(await FileIO.ReadTextAsync(archivo));
            if (_modelo == modelo && resultado.Skipped > 0)
                MostrarAviso(TierListTexts.SkippedMessage(resultado.Skipped), InfoBarSeverity.Warning);
        });
    }

    private async void AlExportar(object sender, RoutedEventArgs e)
    {
        var fila = (TierListRow)((MenuFlyoutItem)sender).Tag;
        await EjecutarAsync("No se pudo exportar el archivo.", async modelo =>
        {
            var json = await modelo.ExportAsync(fila.Id);
            if (_modelo != modelo || modelo.ErrorMessage is not null)
                return;

            await TierListActions.ExportarAsync(XamlRoot, fila.Name, json);
        });
    }

    private async Task EjecutarAsync(string mensaje, Func<TierListsViewModel, Task> acción)
    {
        if (_ocupado || _modelo is not { } modelo)
            return;

        _ocupado = true;
        Aviso.IsOpen = false;
        try
        {
            await acción(modelo);
        }
        catch (Exception error)
        {
            Log.Error("ui", mensaje, error);
            if (_modelo == modelo)
                MostrarAviso(mensaje, InfoBarSeverity.Error);
        }
        finally { _ocupado = false; }
    }

    private void MostrarAviso(string mensaje, InfoBarSeverity gravedad)
    {
        Aviso.Message = mensaje;
        Aviso.Severity = gravedad;
        Aviso.IsOpen = true;
    }
}
