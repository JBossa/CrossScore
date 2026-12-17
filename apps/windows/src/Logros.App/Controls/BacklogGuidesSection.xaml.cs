using System.Text.Json;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Presentation.Games;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.System;

namespace Logros.App.Controls;

public sealed partial class BacklogGuidesSection : UserControl
{
    private GameGuidesCatalog? _guides;
    private BacklogTitle? _title;
    private CancellationToken _vidaPadre;
    private CancellationTokenSource? _consulta;
    private IReadOnlyList<string>? _plataformasExtra;
    private uint? _steamAppIdConocido;
    private GameGuides _guíasAuto = GameGuides.Empty;
    private GameGuides? _guíasMostradas;
    private string? _enlacePersonalizado;
    private string? _errorGuardado;
    private bool _enlaceCargado;
    private bool _enlaceEditadoPorUsuario;
    private bool _cargando;
    private bool _guardando;
    private int _versión;

    public BacklogGuidesSection()
    {
        InitializeComponent();
    }

    internal bool IsEditingLink => EditorEnlace.Visibility == Visibility.Visible;

    internal void Cargar(
        GameGuidesCatalog guides,
        BacklogTitle title,
        CancellationToken cancellationToken,
        IReadOnlyList<string>? extraPlatforms = null,
        uint? knownSteamAppId = null)
    {
        _guides = guides;
        _title = title;
        _vidaPadre = cancellationToken;
        _plataformasExtra = extraPlatforms;
        _steamAppIdConocido = knownSteamAppId;
        _enlacePersonalizado = null;
        _errorGuardado = null;
        _enlaceCargado = false;
        _enlaceEditadoPorUsuario = false;
        _guíasMostradas = null;
        _guíasAuto = GameGuidesCatalog.BuildImmediateForBacklog(title, null, extraPlatforms, knownSteamAppId);
        _cargando = true;
        CerrarEditorEnlace();
        Pintar();
        IniciarConsulta(cargarEnlacePersonalizado: true);
    }

    internal void ActualizarConDetalles(BacklogGameDetails detalles)
    {
        if (_guides is null || _title is null || _vidaPadre.IsCancellationRequested)
            return;

        var steamPrevio = _steamAppIdConocido ?? _title.SteamAppId;
        var psnPrevio = TienePlataformaTrofeosPs(_title.Platforms) || TienePlataformaTrofeosPs(_plataformasExtra);
        var xboxPrevio = TienePlataformaLogrosXbox(_title.Platforms) || TienePlataformaLogrosXbox(_plataformasExtra);
        var nuevoSteam = detalles.SteamAppId is > 0 ? detalles.SteamAppId : steamPrevio;
        var nuevoPsn = psnPrevio || TienePlataformaTrofeosPs(detalles.Platforms);
        var nuevoXbox = xboxPrevio || TienePlataformaLogrosXbox(detalles.Platforms);

        var aportaSteam = nuevoSteam is not null && nuevoSteam != steamPrevio;
        var aportaPsn = nuevoPsn && !psnPrevio;
        var aportaXbox = nuevoXbox && !xboxPrevio;
        if (!aportaSteam && !aportaPsn && !aportaXbox)
            return;

        _plataformasExtra = detalles.Platforms;
        _steamAppIdConocido = nuevoSteam;
        var inmediatas = GameGuidesCatalog.BuildImmediateForBacklog(_title, null, _plataformasExtra, _steamAppIdConocido);
        _guíasAuto = new GameGuides(
            inmediatas.Steam ?? _guíasAuto.Steam,
            inmediatas.PsnProfiles ?? _guíasAuto.PsnProfiles,
            inmediatas.PowerPyx ?? _guíasAuto.PowerPyx);
        _cargando = true;
        Pintar();
        IniciarConsulta(cargarEnlacePersonalizado: !_enlaceCargado);
    }

    internal void Cancelar()
    {
        _versión++;
        var anterior = Interlocked.Exchange(ref _consulta, null);
        if (anterior is null)
            return;
        try { anterior.Cancel(); }
        catch (ObjectDisposedException) { }
        anterior.Dispose();
    }

    private void AlDescargar(object sender, RoutedEventArgs args) => Cancelar();

    private void IniciarConsulta(bool cargarEnlacePersonalizado)
    {
        if (_guides is not { } guides || _title is not { } title || _vidaPadre.IsCancellationRequested)
            return;

        Cancelar();
        var versión = ++_versión;
        var consulta = CancellationTokenSource.CreateLinkedTokenSource(_vidaPadre);
        _consulta = consulta;
        _ = ConsultarAsync(guides, title, _plataformasExtra, _steamAppIdConocido, cargarEnlacePersonalizado, versión, consulta);
    }

    private async Task ConsultarAsync(
        GameGuidesCatalog guides,
        BacklogTitle title,
        IReadOnlyList<string>? extraPlatforms,
        uint? knownSteamAppId,
        bool cargarEnlacePersonalizado,
        int versión,
        CancellationTokenSource consulta)
    {
        var ct = consulta.Token;
        Task<string?>? tareaEnlace = cargarEnlacePersonalizado
            ? LeerEnlacePersonalizadoAsync(guides, title.Id, ct)
            : null;
        var tareaGuías = ResolverGuíasAsync(guides, title, extraPlatforms, knownSteamAppId, ct);

        if (tareaEnlace is not null)
        {
            var guardado = await tareaEnlace;
            if (!ct.IsCancellationRequested && _versión == versión)
            {
                _enlaceCargado = true;
                if (!_enlaceEditadoPorUsuario)
                {
                    _enlacePersonalizado = guardado;
                    Pintar();
                }
            }
        }

        var resultado = await tareaGuías;
        if (ct.IsCancellationRequested || _versión != versión)
            return;

        if (resultado is not null)
            _guíasAuto = resultado;
        _cargando = false;
        Pintar();
    }

    private static async Task<string?> LeerEnlacePersonalizadoAsync(GameGuidesCatalog guides, long backlogId, CancellationToken ct)
    {
        try { return await guides.GetCustomPsnProfilesUrlForBacklogAsync(backlogId, ct); }
        catch (OperationCanceledException) when (ct.IsCancellationRequested) { return null; }
        catch (Exception error) when (error is CoreException or InvalidOperationException) { return null; }
    }

    private static async Task<GameGuides?> ResolverGuíasAsync(
        GameGuidesCatalog guides,
        BacklogTitle title,
        IReadOnlyList<string>? extraPlatforms,
        uint? knownSteamAppId,
        CancellationToken ct)
    {
        try { return await guides.GetBacklogGuidesAsync(title, null, extraPlatforms, knownSteamAppId, ct); }
        catch (OperationCanceledException) when (ct.IsCancellationRequested) { return null; }
        catch (Exception error) when (error is HttpRequestException or JsonException or IOException
            or InvalidOperationException or CoreException)
        {
            return null;
        }
    }

    private void Pintar()
    {
        var personalizado = GameGuideRules.TryNormalizePsnProfilesUrl(_enlacePersonalizado);
        PíldoraEnlaceDirecto.Visibility = personalizado is not null ? Visibility.Visible : Visibility.Collapsed;
        var etiquetaEditar = personalizado is not null
            ? "Editar enlace de PSNProfiles"
            : "Enlazar URL directa de PSNProfiles";
        ToolTipService.SetToolTip(EditarEnlace, etiquetaEditar);
        AutomationProperties.SetName(EditarEnlace, etiquetaEditar);

        var psn = personalizado is not null
            ? new PsnProfilesGuideLink(personalizado, IsCustomDirectUrl: true)
            : _guíasAuto.PsnProfiles;
        var actuales = _guíasAuto with { PsnProfiles = psn };

        if (_cargando && !actuales.HasAny)
        {
            AnilloGuías.IsActive = true;
            AnilloGuías.Visibility = Visibility.Visible;
            EstadoGuías.Text = "Buscando guías disponibles…";
            FilaEstadoGuías.Visibility = Visibility.Visible;
        }
        else if (!_cargando && !actuales.HasAny)
        {
            AnilloGuías.IsActive = false;
            AnilloGuías.Visibility = Visibility.Collapsed;
            EstadoGuías.Text = "No se encontraron guías automáticas en PSNProfiles, Steam ni PowerPyx para este juego.";
            FilaEstadoGuías.Visibility = Visibility.Visible;
        }
        else
        {
            AnilloGuías.IsActive = false;
            AnilloGuías.Visibility = Visibility.Collapsed;
            EstadoGuías.Text = "";
            FilaEstadoGuías.Visibility = Visibility.Collapsed;
        }

        if (_guíasMostradas != actuales)
        {
            _guíasMostradas = actuales;
            BotonesGuías.Children.Clear();
            if (actuales.PsnProfiles is { } guíaPsn)
                BotonesGuías.Children.Add(CrearBotónGuía(PlatformAssets.Logo(Platform.Psn), "PSNProfiles", guíaPsn.Subtitle, guíaPsn.Url));
            if (actuales.Steam is { } guíaSteam)
                BotonesGuías.Children.Add(CrearBotónGuía(PlatformAssets.Logo(Platform.Steam), "Guías de Steam", guíaSteam.Subtitle, guíaSteam.Url));
            if (actuales.PowerPyx is { } guíaPowerPyx)
                BotonesGuías.Children.Add(CrearBotónGuía(PlatformAssets.PowerPyxLogo(), "PowerPyx", guíaPowerPyx.Subtitle, guíaPowerPyx.Url));
        }
    }

    private Button CrearBotónGuía(Uri iconoUri, string título, string subtítulo, string url)
    {
        var icono = new Image
        {
            Source = new BitmapImage(iconoUri),
            Width = 20,
            Height = 20,
            Stretch = Stretch.Uniform,
            VerticalAlignment = VerticalAlignment.Center,
        };
        AutomationProperties.SetAccessibilityView(icono, AccessibilityView.Raw);

        var textos = new StackPanel
        {
            Spacing = 2,
            VerticalAlignment = VerticalAlignment.Center,
            Children =
            {
                new TextBlock { Text = título, Style = (Style)Resources["TítuloGuía"] },
                new TextBlock { Text = subtítulo, Style = (Style)Resources["SubtítuloGuía"] },
            },
        };

        var abrir = new FontIcon
        {
            Style = (Style)Resources["IconoEnlaceExterno"],
        };
        AutomationProperties.SetAccessibilityView(abrir, AccessibilityView.Raw);

        var contenido = new Grid { ColumnSpacing = 12 };
        contenido.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        contenido.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        contenido.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        contenido.Children.Add(icono);
        Grid.SetColumn(textos, 1);
        contenido.Children.Add(textos);
        Grid.SetColumn(abrir, 2);
        contenido.Children.Add(abrir);

        var botón = new Button
        {
            Style = (Style)Resources["BotónGuía"],
            Content = contenido,
        };
        ToolTipService.SetToolTip(botón, url);
        AutomationProperties.SetName(botón, $"{título} · {subtítulo}");
        botón.Click += async (_, _) =>
        {
            if (Uri.TryCreate(url, UriKind.Absolute, out var destino) && destino.Scheme == Uri.UriSchemeHttps)
                await Launcher.LaunchUriAsync(destino);
        };
        return botón;
    }

    private void AlAlternarEditorEnlace(object sender, RoutedEventArgs args)
    {
        if (IsEditingLink)
        {
            CerrarEditorEnlace();
            return;
        }

        var actual = GameGuideRules.TryNormalizePsnProfilesUrl(_enlacePersonalizado);
        _errorGuardado = null;
        CampoEnlace.Text = actual ?? "";
        QuitarEnlace.Visibility = actual is not null ? Visibility.Visible : Visibility.Collapsed;
        ActualizarEstadoEditorEnlace();
        EditorEnlace.Visibility = Visibility.Visible;
        CampoEnlace.Focus(FocusState.Programmatic);
    }

    private void CerrarEditorEnlace()
    {
        _errorGuardado = null;
        EditorEnlace.Visibility = Visibility.Collapsed;
        AvisoEnlace.Text = "";
        AvisoEnlace.Visibility = Visibility.Collapsed;
    }

    private void AlCambiarEnlace(object sender, TextChangedEventArgs args)
    {
        _errorGuardado = null;
        ActualizarEstadoEditorEnlace();
    }

    private void ActualizarEstadoEditorEnlace()
    {
        var texto = CampoEnlace.Text.Trim();
        var válida = GameGuideRules.TryNormalizePsnProfilesUrl(texto) is not null;
        GuardarEnlace.IsEnabled = válida && !_guardando;
        QuitarEnlace.IsEnabled = !_guardando;
        CancelarEnlace.IsEnabled = !_guardando;
        CampoEnlace.IsEnabled = !_guardando;
        if (_errorGuardado is not null)
        {
            AvisoEnlace.Text = _errorGuardado;
            AvisoEnlace.Visibility = Visibility.Visible;
        }
        else if (texto.Length > 0 && !válida)
        {
            AvisoEnlace.Text = "Usa una dirección válida de psnprofiles.com (por ejemplo, https://psnprofiles.com/guides/35693-…).";
            AvisoEnlace.Visibility = Visibility.Visible;
        }
        else
        {
            AvisoEnlace.Text = "";
            AvisoEnlace.Visibility = Visibility.Collapsed;
        }
    }

    private async void AlPulsarTeclaEnlace(object sender, KeyRoutedEventArgs args)
    {
        if (args.Key == VirtualKey.Enter)
        {
            args.Handled = true;
            if (GuardarEnlace.IsEnabled)
                await GuardarEnlacePersonalizadoAsync(GameGuideRules.TryNormalizePsnProfilesUrl(CampoEnlace.Text));
        }
        else if (args.Key == VirtualKey.Escape)
        {
            args.Handled = true;
            CerrarEditorEnlace();
        }
    }

    private async void AlGuardarEnlace(object sender, RoutedEventArgs args)
    {
        var normalizado = GameGuideRules.TryNormalizePsnProfilesUrl(CampoEnlace.Text);
        if (normalizado is not null)
            await GuardarEnlacePersonalizadoAsync(normalizado);
    }

    private async void AlQuitarEnlace(object sender, RoutedEventArgs args) =>
        await GuardarEnlacePersonalizadoAsync(null);

    private void AlCancelarEnlace(object sender, RoutedEventArgs args) => CerrarEditorEnlace();

    private async Task GuardarEnlacePersonalizadoAsync(string? nuevoEnlace)
    {
        if (_guides is not { } guides || _title is not { } title || _guardando || _vidaPadre.IsCancellationRequested)
            return;

        _guardando = true;
        _errorGuardado = null;
        ActualizarEstadoEditorEnlace();
        try
        {
            await guides.SaveCustomPsnProfilesUrlForBacklogAsync(title.Id, nuevoEnlace, _vidaPadre);
            if (_vidaPadre.IsCancellationRequested)
                return;

            _enlacePersonalizado = nuevoEnlace;
            _enlaceCargado = true;
            _enlaceEditadoPorUsuario = true;
            CerrarEditorEnlace();
            Pintar();
        }
        catch (OperationCanceledException) when (_vidaPadre.IsCancellationRequested) { }
        catch (Exception error) when (error is CoreException or ArgumentException)
        {
            if (!_vidaPadre.IsCancellationRequested)
                _errorGuardado = "No se pudo guardar el enlace de PSNProfiles.";
        }
        finally
        {
            _guardando = false;
            ActualizarEstadoEditorEnlace();
        }
    }

    private static bool TienePlataformaTrofeosPs(IReadOnlyList<string>? plataformas) =>
        plataformas is not null && plataformas.Any(GameGuideRules.IsPlayStationTrophyPlatform);

    private static bool TienePlataformaLogrosXbox(IReadOnlyList<string>? plataformas) =>
        plataformas is not null && plataformas.Any(GameGuideRules.IsXboxAchievementPlatform);
}
