using System.ComponentModel;
using Logros.App.Navigation;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Navigation;
using Logros.Presentation.TierLists;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Navigation;
using Windows.ApplicationModel.DataTransfer;
using Windows.Foundation;
using Windows.Storage;

namespace Logros.App.Views;

public sealed partial class TierListEditorPage : Page, IDisposable
{
    private const string FormatoJuego = "CrossScore.TierList.GameKey";
    private TierListEditorViewModel? _modelo;
    private Navigator? _navegador;
    private sealed record Arrastre(GameKey Clave, long? Nivel, int Índice);
    private Arrastre? _arrastre;
    private string? _errorPendiente;
    private bool _ocupado;

    public TierListEditorPage() => InitializeComponent();

    public static ElementTheme Tema(bool textoOscuro) => textoOscuro ? ElementTheme.Light : ElementTheme.Dark;

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        var visita = (PageVisit)e.Parameter;
        _navegador = visita.Navigator;
        _modelo = visita.Services.CreateTierListEditor(((Dest.TierListEditor)visita.Destination).Id);
        _modelo.PropertyChanged += AlActualizar;
        MostrarLista(_modelo);
        MostrarBandeja(_modelo);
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
        _arrastre = null;
    }

    private void AlActualizar(object? sender, PropertyChangedEventArgs e)
    {
        // Una sincronización no debe sustituir los contenedores durante el arrastre.
        if (_modelo is not { } modelo)
            return;
        if (_arrastre is not null)
        {
            if (e.PropertyName == nameof(modelo.ErrorMessage))
                _errorPendiente = modelo.ErrorMessage;
            return;
        }
        switch (e.PropertyName)
        {
            case nameof(modelo.Tiers):
                MostrarLista(modelo);
                break;
            case nameof(modelo.Unranked):
                MostrarBandeja(modelo);
                break;
            case nameof(modelo.ErrorMessage) when modelo.ErrorMessage is { } mensaje:
                MostrarError(mensaje);
                break;
        }
    }

    private void MostrarLista(TierListEditorViewModel modelo)
    {
        Título.Text = modelo.Title;
        Acciones.Visibility = Tablero.Visibility = modelo.CurrentView is null ? Visibility.Collapsed : Visibility.Visible;
        Niveles.ItemsSource = modelo.Tiers;
    }

    private void MostrarBandeja(TierListEditorViewModel modelo)
    {
        Bandeja.ItemsSource = modelo.Unranked;
        Recuento.Text = TierListTexts.UnrankedLabel(modelo.UnrankedCount);
    }

    private void AlFiltrar(object sender, TextChangedEventArgs e)
    {
        if (_modelo is { } modelo)
            modelo.UnrankedFilter = Filtro.Text;
    }

    private void AlArrastrar(object sender, DragItemsStartingEventArgs e)
    {
        if (_ocupado || e.Items.Count != 1 || e.Items[0] is not TierGameRow juego)
        {
            e.Cancel = true;
            return;
        }

        var fila = (GridView)sender;
        _arrastre = new(juego.Key, (fila.Tag as TierRow)?.Id, fila.Items.IndexOf(juego));
        e.Data.RequestedOperation = DataPackageOperation.Move;
        e.Data.SetData(FormatoJuego, $"{juego.Key.Platform}:{juego.Key.ExternalId}");
    }

    private void AlTerminar(ListViewBase sender, DragItemsCompletedEventArgs e)
    {
        _arrastre = null;
        Marca.Visibility = Visibility.Collapsed;
        if (_modelo is { } modelo)
        {
            MostrarLista(modelo);
            MostrarBandeja(modelo);
            if (_errorPendiente is { } error)
                MostrarError(error);
        }
        _errorPendiente = null;
    }

    private void AlSalir(object sender, DragEventArgs e) => Marca.Visibility = Visibility.Collapsed;

    private void AlPasar(object sender, DragEventArgs e)
    {
        var fila = sender as GridView ?? (sender as Border)?.Tag as GridView;
        if (_arrastre is null || fila is null || !e.DataView.Contains(FormatoJuego))
            return;
        e.Handled = true;
        e.AcceptedOperation = DataPackageOperation.Move;
        if (fila != Bandeja)
        {
            var y = e.GetPosition(Desplazamiento).Y;
            var paso = y < 32 ? -16 : y > Desplazamiento.ActualHeight - 32 ? 16 : 0;
            if (paso != 0)
                Desplazamiento.ChangeView(null, Desplazamiento.VerticalOffset + paso, null, true);
        }

        MostrarMarca(fila, sender is Border ? new Point(fila.ActualWidth, fila.ActualHeight) : e.GetPosition(fila));
    }

    private static (int Primera, List<Rect> Límites) PortadasVisibles(GridView fila)
    {
        // La bandeja virtualiza las portadas. Sus índices se cuentan desde la primera visible.
        var panel = fila.ItemsPanelRoot as ItemsWrapGrid;
        var primera = Math.Max(panel?.FirstVisibleIndex ?? 0, 0);
        var última = panel?.LastVisibleIndex ?? fila.Items.Count - 1;
        var límites = new List<Rect>();
        for (int i = primera; i <= última; i++)
        {
            if (fila.ContainerFromIndex(i) is not GridViewItem elemento)
                break;
            límites.Add(elemento.TransformToVisual(fila).TransformBounds(
                new Rect(0, 0, elemento.ActualWidth, elemento.ActualHeight)));
        }

        return (primera, límites);
    }

    private void MostrarMarca(GridView fila, Point puntero)
    {
        var (_, límites) = PortadasVisibles(fila);
        var hueco = TierDrop.IndexFor(límites, puntero, false, -1);
        var rect = límites.Count == 0 ? new Rect(6, 4, 0, 98) : límites[Math.Min(hueco, límites.Count - 1)];
        var x = hueco < límites.Count ? rect.Left : rect.Right;
        if (hueco > 0 && hueco < límites.Count && puntero.Y < rect.Top && límites[hueco - 1].Top < rect.Top)
        {
            rect = límites[hueco - 1];
            x = rect.Right;
        }
        var punto = fila.TransformToVisual(Tablero).TransformPoint(new Point(x, rect.Top));
        FrameworkElement zona = fila == Bandeja ? Bandeja : Desplazamiento;
        var inicio = zona.TransformToVisual(Tablero).TransformPoint(new Point()).Y;
        Posición.X = punto.X - Marca.Width / 2;
        Posición.Y = Math.Max(inicio, punto.Y + 4);
        Marca.Height = Math.Max(0, Math.Min(inicio + zona.ActualHeight, punto.Y + rect.Height - 4) - Posición.Y);
        Marca.Visibility = Visibility.Visible;
    }

    private async void AlSoltar(object sender, DragEventArgs e) =>
        await EjecutarAsync("No se pudo mover el juego.", async (modelo, _) =>
        {
            Marca.Visibility = Visibility.Collapsed;
            var fila = sender as GridView ?? (sender as Border)?.Tag as GridView;
            if (_arrastre is not { } origen || fila is null || !e.DataView.Contains(FormatoJuego))
                return;
            e.Handled = true;
            e.AcceptedOperation = DataPackageOperation.Move;
            var nivel = fila.Tag as TierRow;
            if (nivel is null && origen.Nivel is null)
                return;
            var índice = nivel?.Games.Count ?? 0; // Sobre la etiqueta, al final del nivel.
            if (nivel is not null && sender is GridView)
            {
                var (primera, límites) = PortadasVisibles(fila);
                var mismaFila = nivel.Id == origen.Nivel;
                índice = primera + TierDrop.IndexFor(límites, e.GetPosition(fila), mismaFila, origen.Índice - primera);
                if (mismaFila && origen.Índice < primera)
                    índice--;
            }

            // Espera a que GridView termine el arrastre antes de sustituir sus contenedores.
            await Task.Yield();
            if (_modelo == modelo)
                await modelo.MoveAsync(origen.Clave, nivel?.Id, índice);
        });

    private Task MoverAsync(GameKey clave, long? destino, int índice) =>
        EjecutarAsync("No se pudo mover el juego.", (modelo, _) => modelo.MoveAsync(clave, destino, índice));

    private void AlPedirMenú(UIElement sender, ContextRequestedEventArgs e)
    {
        var fila = (GridView)sender;
        var origen = e.OriginalSource as DependencyObject;
        while (origen is not null and not GridViewItem)
            origen = VisualTreeHelper.GetParent(origen);
        if (origen is not GridViewItem { Content: TierGameRow juego } elemento || _modelo is not { } modelo)
            return;

        var menú = new MenuFlyout();
        var mover = new MenuFlyoutSubItem { Text = "Mover a" };
        foreach (var nivel in modelo.Tiers)
        {
            var opción = new MenuFlyoutItem { Text = nivel.Name };
            opción.Click += async (_, _) => await MoverAsync(juego.Key, nivel.Id, nivel.Games.Count);
            mover.Items.Add(opción);
        }
        mover.Items.Add(new MenuFlyoutSeparator());
        var bandeja = new MenuFlyoutItem { Text = "Sin clasificar", IsEnabled = fila != Bandeja };
        bandeja.Click += async (_, _) => await MoverAsync(juego.Key, null, 0);
        mover.Items.Add(bandeja);
        menú.Items.Add(mover);
        var quitar = new MenuFlyoutItem { Text = "Quitar de la lista" };
        quitar.Click += async (_, _) => await EjecutarAsync("No se pudo quitar el juego.",
            (actual, _) => actual.RemoveAsync(juego.Key));
        menú.Items.Add(quitar);
        var abrir = new MenuFlyoutItem { Text = "Abrir ficha" };
        abrir.Click += (_, _) => _navegador?.Push(new Dest.GameDetail(juego.Key));
        menú.Items.Add(abrir);
        if (e.TryGetPosition(elemento, out var punto))
            menú.ShowAt(elemento, punto);
        else
            menú.ShowAt(elemento);
        e.Handled = true;
    }

    private async void AlEditarNiveles(object sender, RoutedEventArgs e) =>
        await EjecutarAsync("No se pudieron guardar los niveles.", async (modelo, lista) =>
        {
            var diálogo = new TierEditorDialog(lista) { XamlRoot = XamlRoot, RequestedTheme = ActualTheme };
            if (await diálogo.ShowAsync() == ContentDialogResult.Primary && _modelo == modelo)
                await modelo.SaveTiersAsync(diálogo.Tiers);
        });

    private async void AlAñadir(object sender, RoutedEventArgs e) =>
        await EjecutarAsync("No se pudo añadir el juego.", async (modelo, _) =>
        {
            var juegos = await modelo.LibraryAsync();
            if (_modelo != modelo || modelo.ErrorMessage is not null)
                return;

            var diálogo = new TierListAddGameDialog(juegos) { XamlRoot = XamlRoot, RequestedTheme = ActualTheme };
            if (await diálogo.ShowAsync() == ContentDialogResult.Primary && _modelo == modelo &&
                diálogo.SelectedGame is { } clave)
                await modelo.AddAsync(clave);
        });

    private async void AlGuardarPng(object sender, RoutedEventArgs e) => await CompartirAsync(copiar: false);
    private async void AlCopiarImagen(object sender, RoutedEventArgs e) => await CompartirAsync(copiar: true);

    private Task CompartirAsync(bool copiar) =>
        EjecutarAsync(copiar ? "No se pudo copiar la imagen." : "No se pudo guardar la imagen.", async (modelo, lista) =>
        {
            ProgresoImagen.Visibility = Visibility.Visible;
            try
            {
                var arte = modelo.Tiers.SelectMany(n => n.Games).ToDictionary(j => j.Key, j => j.ArtUrl);
                var png = await TierListImageExporter.RenderPngAsync(lista, XamlRoot, arte);
                if (_modelo != modelo)
                    return;
                if (copiar)
                    TierListImageExporter.Copiar(png);
                else if (await TierListActions.ElegirArchivoAsync(XamlRoot, lista.Name, "Imagen PNG", ".png", ".png")
                         is { } archivo)
                    await FileIO.WriteBytesAsync(archivo, png);
            }
            finally { ProgresoImagen.Visibility = Visibility.Collapsed; }
        });

    private async void AlExportar(object sender, RoutedEventArgs e) =>
        await EjecutarAsync("No se pudo exportar el archivo.", async (modelo, lista) =>
        {
            var json = await modelo.ExportAsync(lista.Id);
            if (_modelo == modelo && modelo.ErrorMessage is null)
                await TierListActions.ExportarAsync(XamlRoot, lista.Name, json);
        });

    private async void AlEditar(object sender, RoutedEventArgs e) =>
        await EjecutarAsync("No se pudo guardar la tier list.", async (modelo, lista) =>
        {
            var diálogo = new TierListFormDialog(lista.Name, lista.Source) { XamlRoot = XamlRoot, RequestedTheme = ActualTheme };
            if (await diálogo.ShowAsync() == ContentDialogResult.Primary && _modelo == modelo)
                await modelo.UpdateAsync(lista.Id, diálogo.ListName, diálogo.Source);
        });

    private async void AlEliminar(object sender, RoutedEventArgs e) =>
        await EjecutarAsync("No se pudo eliminar la tier list.", async (modelo, lista) =>
        {
            if (!await TierListActions.ConfirmarEliminaciónAsync(this, lista.Name) || _modelo != modelo)
                return;
            await modelo.DeleteAsync(lista.Id);
            if (_modelo == modelo && modelo.ErrorMessage is null)
                _navegador?.Back();
        });

    private async Task EjecutarAsync(string mensaje, Func<TierListEditorViewModel, TierListView, Task> acción)
    {
        if (_ocupado || _modelo is not { CurrentView: { } lista } modelo)
            return;

        _ocupado = true;
        Aviso.IsOpen = false;
        try { await acción(modelo, lista); }
        catch (Exception error)
        {
            Log.Error("ui", mensaje, error);
            if (_modelo == modelo)
                MostrarError(mensaje);
        }
        finally { _ocupado = false; }
    }

    private void MostrarError(string mensaje)
    {
        Aviso.Message = mensaje;
        Aviso.IsOpen = true;
    }
}
