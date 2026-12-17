using System.Text.Json;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.System;

namespace Logros.App.Views;

public sealed record BacklogPlatformOption(Platform? Platform, string Label, ImageSource? Icon)
{
    public Visibility HasIcon => Icon is not null ? Visibility.Visible : Visibility.Collapsed;
}

public sealed partial class BacklogEditorDialog : ContentDialog
{
    private readonly BacklogStore _store;
    private readonly SteamAchievementCatalog _steam;
    private readonly GameGuidesCatalog _guides;
    private readonly BacklogTitle _title;
    private readonly BacklogTrackedGame? _tracked;
    private readonly (Platform? Platform, ToggleButton Button)[] _botonesPlataforma;
    private readonly CancellationTokenSource _closed = new();
    private Platform? _plataformaSeleccionada;
    private bool _aplicandoSelección;

    internal BacklogEditorDialog(
        BacklogStore store,
        SteamAchievementCatalog steam,
        GameGuidesCatalog guides,
        BacklogTitle title,
        BacklogEntry? entry,
        BacklogTrackedGame? tracked = null)
    {
        InitializeComponent();
        _store = store;
        _steam = steam;
        _guides = guides;
        _title = title;
        _tracked = tracked;

        Nombre.Text = title.Name;
        Carátula.Url = title.CoverUrl;
        if (!string.IsNullOrWhiteSpace(title.Year))
        {
            Año.Text = title.Year;
            PíldoraAño.Visibility = Visibility.Visible;
        }
        PíldoraEnLista.Visibility = Mostrar(entry is not null);
        BotónBiblioteca.Visibility = Mostrar(tracked is not null);
        BotónSteam.Visibility = Mostrar(title.SteamPage is not null);

        _plataformaSeleccionada = BacklogPlatforms.Resolve(entry?.PlannedPlatform);
        _botonesPlataforma = ConstruirBotonesPlataforma();
        ActualizarBotonesPlataforma();

        Title = entry is null ? "Añadir al backlog" : "Planear partida";
        PrimaryButtonText = entry is null ? "Guardar en mi lista" : "Guardar cambios";
        SecondaryButtonText = entry is null ? "" : "Quitar de la lista";
    }

    internal bool Changed { get; private set; }
    internal bool WasRemoved { get; private set; }
    internal bool OpenInfo { get; private set; }
    internal GameKey? OpenGameKey { get; private set; }

    private (Platform? Platform, ToggleButton Button)[] ConstruirBotonesPlataforma()
    {
        var opciones = new List<(Platform? Platform, string Etiqueta, Uri? Icono)>
        {
            (null, "Por decidir", null),
        };
        foreach (var plataforma in BacklogPlatforms.All)
            opciones.Add((plataforma, BacklogPlatforms.Label(plataforma), PlatformAssets.Logo(plataforma)));

        var resultado = new (Platform?, ToggleButton)[opciones.Count];
        for (var i = 0; i < opciones.Count; i++)
        {
            var (plataforma, etiqueta, iconoUri) = opciones[i];
            var contenido = new StackPanel
            {
                Orientation = Orientation.Horizontal,
                Spacing = 7,
                VerticalAlignment = VerticalAlignment.Center,
            };

            if (iconoUri is not null)
            {
                var imagen = new Image
                {
                    Source = new BitmapImage(iconoUri),
                    Width = 16,
                    Height = 16,
                    Stretch = Stretch.Uniform,
                    VerticalAlignment = VerticalAlignment.Center,
                };
                AutomationProperties.SetAccessibilityView(imagen, AccessibilityView.Raw);
                contenido.Children.Add(imagen);
            }
            else
            {
                var icono = new FontIcon
                {
                    Glyph = "\uE897",
                    FontSize = 13,
                    VerticalAlignment = VerticalAlignment.Center,
                };
                AutomationProperties.SetAccessibilityView(icono, AccessibilityView.Raw);
                contenido.Children.Add(icono);
            }

            contenido.Children.Add(new TextBlock
            {
                Text = etiqueta,
                VerticalAlignment = VerticalAlignment.Center,
            });

            var botón = new ToggleButton
            {
                Style = (Style)Resources["BotónPlataforma"],
                Content = contenido,
            };
            AutomationProperties.SetName(botón, $"Jugar en {etiqueta}");

            var elegida = plataforma;
            botón.Click += (_, _) =>
            {
                if (_aplicandoSelección)
                    return;
                _plataformaSeleccionada = elegida;
                ActualizarBotonesPlataforma();
            };

            OpcionesPlataforma.Children.Add(botón);
            resultado[i] = (plataforma, botón);
        }

        return resultado;
    }

    private void ActualizarBotonesPlataforma()
    {
        _aplicandoSelección = true;
        try
        {
            foreach (var (plataforma, botón) in _botonesPlataforma)
                botón.IsChecked = plataforma == _plataformaSeleccionada;
        }
        finally
        {
            _aplicandoSelección = false;
        }
    }

    private async void AlAbrir(ContentDialog sender, ContentDialogOpenedEventArgs args)
    {
        // Tamaño fijo: el diálogo no crece a medida que llegan los logros y las guías (+10 del margen de la barra).
        Desplazamiento.Width = Controls.DialogSize.FormWidth + 46;
        Desplazamiento.Height = Controls.DialogSize.ScrollHeight(XamlRoot, 520, 180);
        var cancellation = _closed.Token;
        SecciónGuías.Cargar(_guides, _title, cancellation);
        var biblioteca = ConsultarBibliotecaAsync();
        var steam = ConsultarSteamAsync(cancellation);

        var líneas = new List<string>();
        if (await steam is { } confirmóSteam)
        {
            líneas.Add(confirmóSteam.Total is { } total
                ? $"Steam · {Format.FormatThousands(total)} logros confirmados en la tienda"
                : "Steam · Logros confirmados en la tienda");
        }
        líneas.AddRange(await biblioteca);

        if (cancellation.IsCancellationRequested)
            return;

        AnilloLogros.IsActive = false;
        FilaCargandoLogros.Visibility = Visibility.Collapsed;

        ListaLogrosConfirmados.Children.Clear();
        if (líneas.Count == 0)
        {
            ListaLogrosConfirmados.Visibility = Visibility.Collapsed;
            NotaLogros.Text = "Logros por confirmar en las plataformas disponibles.";
            NotaLogros.Visibility = Visibility.Visible;
        }
        else
        {
            foreach (var línea in líneas)
                ListaLogrosConfirmados.Children.Add(CrearFilaLogroConfirmado(línea));
            ListaLogrosConfirmados.Visibility = Visibility.Visible;
            NotaLogros.Text = "En otras plataformas, los logros quedan por confirmar.";
            NotaLogros.Visibility = Visibility.Visible;
        }
    }

    private Border CrearFilaLogroConfirmado(string texto)
    {
        var fila = new Grid { ColumnSpacing = 8 };
        fila.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        fila.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });

        var check = new FontIcon
        {
            Style = (Style)Resources["IconoCheckLogro"],
        };
        AutomationProperties.SetAccessibilityView(check, AccessibilityView.Raw);

        var bloque = new TextBlock
        {
            Text = texto,
            TextWrapping = TextWrapping.Wrap,
            VerticalAlignment = VerticalAlignment.Center,
            FontSize = 13,
        };
        Grid.SetColumn(bloque, 1);
        fila.Children.Add(check);
        fila.Children.Add(bloque);

        return new Border
        {
            Style = (Style)Resources["FilaLogroConfirmado"],
            Child = fila,
        };
    }

    private async Task<string[]> ConsultarBibliotecaAsync()
    {
        try { return await _store.FindLibraryAchievementsAsync(_title); }
        catch (CoreException error)
        {
            Log.Error("backlog", "No se pudieron consultar los logros de la biblioteca.", error);
            return [];
        }
    }

    private async Task<SteamAchievementEvidence?> ConsultarSteamAsync(CancellationToken cancellation)
    {
        if (_title.SteamAppId is not { } id)
            return null;
        try { return await _steam.FindAsync(id, cancellation); }
        catch (Exception error) when (error is HttpRequestException or JsonException or IOException or OperationCanceledException)
        {
            if (!cancellation.IsCancellationRequested)
                Log.Info("backlog", $"No se pudieron verificar los logros de Steam ({error.GetType().Name}).");
            return null;
        }
    }

    private void AlAbrirInfo(object sender, RoutedEventArgs args)
    {
        OpenInfo = true;
        Hide();
    }

    private void AlAbrirEnBiblioteca(object sender, RoutedEventArgs args)
    {
        if (_tracked is null)
            return;
        OpenGameKey = _tracked.Key;
        Hide();
    }

    private async void AlAbrirSteam(object sender, RoutedEventArgs args)
    {
        if (_title.SteamPage is { } uri)
            await Launcher.LaunchUriAsync(uri);
    }

    private async void AlGuardar(ContentDialog sender, ContentDialogButtonClickEventArgs args)
    {
        var plataforma = _plataformaSeleccionada is { } elegida ? BacklogPlatforms.Label(elegida) : null;
        await AplicarAsync(args, () => _store.SaveAsync(new(_title, plataforma)), eliminado: false);
    }

    private async void AlQuitar(ContentDialog sender, ContentDialogButtonClickEventArgs args) =>
        await AplicarAsync(args, () => _store.RemoveAsync(_title.Id), eliminado: true);

    private async Task AplicarAsync(ContentDialogButtonClickEventArgs args, Func<Task> acción, bool eliminado)
    {
        var deferral = args.GetDeferral();
        ErrorGuardado.IsOpen = false;
        try
        {
            await acción();
            Changed = true;
            WasRemoved = eliminado;
        }
        catch (Exception error) when (error is CoreException or JsonException)
        {
            Log.Error("backlog", "No se pudo actualizar la lista.", error);
            args.Cancel = true;
            ErrorGuardado.Message = "No se pudo actualizar el backlog.";
            ErrorGuardado.IsOpen = true;
        }
        finally
        {
            deferral.Complete();
        }
    }

    private void AlCerrar(ContentDialog sender, ContentDialogClosedEventArgs args)
    {
        SecciónGuías.Cancelar();
        _closed.Cancel();
        _closed.Dispose();
    }

    private static Visibility Mostrar(bool value) => value ? Visibility.Visible : Visibility.Collapsed;
}
