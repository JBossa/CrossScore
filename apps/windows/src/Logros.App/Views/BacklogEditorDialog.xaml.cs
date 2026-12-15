using System.Text.Json;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;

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
    private readonly BacklogPlatformOption[] _options;
    private readonly CancellationTokenSource _closed = new();

    internal BacklogEditorDialog(BacklogStore store, SteamAchievementCatalog steam, GameGuidesCatalog guides,
        BacklogTitle title, BacklogEntry? entry)
    {
        InitializeComponent();
        _store = store;
        _steam = steam;
        _guides = guides;
        _title = title;
        _options =
        [
            new(null, "Por decidir", null),
            .. BacklogPlatforms.All.Select(platform => new BacklogPlatformOption(
                platform,
                BacklogPlatforms.Label(platform),
                new BitmapImage(PlatformAssets.Logo(platform)))),
        ];

        Nombre.Text = title.Name;
        Carátula.Url = title.CoverUrl;
        Año.Text = title.Year ?? "";
        Año.Visibility = Mostrar(title.Year is not null);
        FichaSteam.NavigateUri = title.SteamPage;
        FichaSteam.Visibility = Mostrar(FichaSteam.NavigateUri is not null);

        PlataformaElegida.ItemsSource = _options;
        var seleccionada = BacklogPlatforms.Resolve(entry?.PlannedPlatform);
        PlataformaElegida.SelectedIndex = seleccionada is { } platform
            ? Array.IndexOf(BacklogPlatforms.All, platform) + 1 : 0;
        PrimaryButtonText = entry is null ? "Guardar en mi lista" : "Guardar cambios";
        SecondaryButtonText = entry is null ? "" : "Quitar de la lista";
    }

    internal bool Changed { get; private set; }
    internal bool OpenInfo { get; private set; }

    private async void AlAbrir(ContentDialog sender, ContentDialogOpenedEventArgs args)
    {
        // Tamaño fijo: el diálogo no crece a medida que llegan los logros y las guías (+10 del margen de la barra).
        Desplazamiento.Width = Controls.DialogSize.FormWidth + 10;
        Desplazamiento.Height = Controls.DialogSize.ScrollHeight(XamlRoot, 440, 130);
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
        if (!cancellation.IsCancellationRequested)
            EstadoLogros.Text = líneas.Count == 0 ? "Logros por confirmar."
                : string.Join("\n", líneas.Append("En otras plataformas, los logros quedan por confirmar."));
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

    private async void AlGuardar(ContentDialog sender, ContentDialogButtonClickEventArgs args)
    {
        var índice = PlataformaElegida.SelectedIndex;
        var elegida = índice >= 0 && índice < _options.Length ? _options[índice].Platform : null;
        var plataforma = elegida is { } platform ? BacklogPlatforms.Label(platform) : null;
        await AplicarAsync(args, () => _store.SaveAsync(new(_title, plataforma)));
    }

    private async void AlQuitar(ContentDialog sender, ContentDialogButtonClickEventArgs args) =>
        await AplicarAsync(args, () => _store.RemoveAsync(_title.Id));

    private async Task AplicarAsync(ContentDialogButtonClickEventArgs args, Func<Task> acción)
    {
        var deferral = args.GetDeferral();
        ErrorGuardado.Visibility = Visibility.Collapsed;
        try
        {
            await acción();
            Changed = true;
        }
        catch (Exception error) when (error is CoreException or JsonException)
        {
            Log.Error("backlog", "No se pudo actualizar la lista.", error);
            args.Cancel = true;
            ErrorGuardado.Text = "No se pudo actualizar el backlog.";
            ErrorGuardado.Visibility = Visibility.Visible;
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
