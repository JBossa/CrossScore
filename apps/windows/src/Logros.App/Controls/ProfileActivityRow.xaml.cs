using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Presentation.Profile;
using Logros.Presentation.Sync;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using static System.FormattableString;

namespace Logros.App.Controls;

public sealed partial class ProfileActivityRow : UserControl
{
    public static readonly DependencyProperty RowProperty =
        DependencyProperty.Register(nameof(Row), typeof(ProfileActivityRowUi), typeof(ProfileActivityRow),
            new PropertyMetadata(null, AlCambiarFila));

    private double _ancho;
    private int _máximoSubsets = 5;
    private bool _enUnaFila = true;

    public ProfileActivityRow()
    {
        InitializeComponent();
        ActualThemeChanged += (_, _) => ReconstruirDesglose();
    }

    public ProfileActivityRowUi? Row
    {
        get => (ProfileActivityRowUi?)GetValue(RowProperty);
        set => SetValue(RowProperty, value);
    }

    private static void AlCambiarFila(DependencyObject objeto, DependencyPropertyChangedEventArgs args) =>
        ((ProfileActivityRow)objeto).Aplicar();

    private void AlCambiarAncho(object sender, SizeChangedEventArgs args)
    {
        _ancho = args.NewSize.Width;
        var enUnaFila = _ancho == 0 || _ancho >= 720;
        var máximo = _ancho switch
        {
            0 or >= 1020 => 5,
            >= 720 => 4,
            >= 460 => 5,
            _ => 4,
        };
        if (enUnaFila != _enUnaFila || máximo != _máximoSubsets)
        {
            _enUnaFila = enUnaFila;
            _máximoSubsets = máximo;
            ReconstruirDesglose();
        }
    }

    private void Aplicar()
    {
        if (Row is not { } fila)
            return;

        Portada.Url = fila.CoverArtUrl;
        Portada.FallbackUrl = fila.CoverUrl;
        Título.Text = fila.Title;
        ReconstruirConsolas(fila);

        var partesDetalle = new List<string>(2);
        if (!string.IsNullOrWhiteSpace(fila.Detail) && (fila.Key.Platform == Platform.Steam || fila.Consoles.Count == 0))
            partesDetalle.Add(fila.Detail);
        if (!string.IsNullOrWhiteSpace(fila.Extra))
            partesDetalle.Add(fila.Extra);
        var textoDetalle = string.Join(" · ", partesDetalle);
        Detalle.Text = textoDetalle;
        Detalle.Visibility = Mostrar(textoDetalle.Length > 0);

        PlatformTint.SetProgress(AnilloGlobal, fila.Key.Platform, fila.IsCompleted);
        AnilloGlobal.Percent = fila.Percent ?? double.NaN;
        ProgresoGlobal.Text = fila.Progress;
        EtiquetaGlobal.Visibility = Mostrar(fila.HasBreakdown);

        var resumenGlobal = string.Join(" · ", new[] { "Global", fila.Progress,
            fila.Percent.HasValue ? SyncTexts.PercentLabel(fila.Percent) : null,
            fila.IsCompleted ? "Completado" : null }.OfType<string>());
        ToolTipService.SetToolTip(BloqueGlobal, resumenGlobal);
        AutomationProperties.SetName(AnilloGlobal, resumenGlobal);

        ReconstruirDesglose();
    }

    private void ReconstruirConsolas(ProfileActivityRowUi fila)
    {
        PanelConsolas.Children.Clear();
        if (fila.Consoles.Count == 0)
        {
            PanelConsolas.Visibility = Visibility.Collapsed;
            return;
        }

        foreach (var consola in fila.Consoles)
        {
            var contenido = new StackPanel
            {
                Orientation = Orientation.Horizontal,
                Spacing = 5,
                VerticalAlignment = VerticalAlignment.Center,
            };
            if (PlatformAssets.ConsoleIcon(consola.IconKey) is { } imagen)
            {
                var icono = new Image
                {
                    Source = imagen,
                    Width = 15,
                    Height = 15,
                    Stretch = Stretch.Uniform,
                    VerticalAlignment = VerticalAlignment.Center,
                };
                AutomationProperties.SetAccessibilityView(icono, Microsoft.UI.Xaml.Automation.Peers.AccessibilityView.Raw);
                contenido.Children.Add(icono);
            }
            else
            {
                var icono = new FontIcon
                {
                    Glyph = "\uE7FC",
                    FontSize = 12,
                    VerticalAlignment = VerticalAlignment.Center,
                };
                AutomationProperties.SetAccessibilityView(icono, Microsoft.UI.Xaml.Automation.Peers.AccessibilityView.Raw);
                contenido.Children.Add(icono);
            }

            contenido.Children.Add(new TextBlock
            {
                Text = consola.Label,
                Style = (Style)Resources["EtiquetaChip"],
            });

            var chip = new Border
            {
                Style = (Style)Resources["ChipConsola"],
                Child = contenido,
            };
            ToolTipService.SetToolTip(chip, consola.Label);
            PanelConsolas.Children.Add(chip);
        }

        PanelConsolas.Visibility = Visibility.Visible;
    }

    private void ReconstruirDesglose()
    {
        Desglose.Children.Clear();
        DesgloseEstrecho.Children.Clear();

        if (Row is not { HasBreakdown: true } fila)
        {
            Desglose.Visibility = Visibility.Collapsed;
            SeparadorVertical.Visibility = Visibility.Collapsed;
            FilaDesgloseEstrecha.Visibility = Visibility.Collapsed;
            return;
        }

        var destino = _enUnaFila ? Desglose : DesgloseEstrecho;
        Desglose.Visibility = Mostrar(_enUnaFila);
        SeparadorVertical.Visibility = Mostrar(_enUnaFila);
        FilaDesgloseEstrecha.Visibility = Mostrar(!_enUnaFila);

        var subsets = fila.Subsets;
        var visibles = subsets.Count <= _máximoSubsets ? subsets.Count : Math.Max(1, _máximoSubsets - 1);
        // Se llena de derecha a izquierda: el juego base queda junto al global, en la misma columna en
        // todas las filas, y los subsets se extienden hacia la izquierda.
        for (var i = 0; i < visibles; i++)
        {
            var subset = subsets[i];
            if (subset.IsBase && fila.BaseCompleted)
                destino.Children.Insert(0, CrearInsigniaCompletada(subset, PlatformAssets.CompletionBadge(fila.Key.Platform), fila.Key.Platform));
            else if (!subset.IsBase && SubsetConInsignia(subset, fila.Key.Platform) &&
                     PlatformAssets.SubsetCompletionBadge(fila.Key.Platform) is { } insigniaSubset)
                destino.Children.Insert(0, CrearInsigniaCompletada(subset, insigniaSubset, fila.Key.Platform));
            else
                destino.Children.Insert(0, CrearAnilloSubset(subset, fila.Key.Platform));
        }

        if (visibles < subsets.Count)
            destino.Children.Insert(0, CrearInsigniaRestantes(subsets.Skip(visibles).ToArray()));
    }

    // En RA solo hay insignia si el subset tiene premio (RA no lo otorga a sets de menos de 6 logros);
    // si no, se muestra el anillo de progreso normal.
    private static bool SubsetConInsignia(ProfileSubsetProgressUi subset, Platform plataforma) =>
        plataforma == Platform.RetroAchievements
            ? subset.RaAward?.Kind is RaAwardKind.Mastered or RaAwardKind.Completed
            : subset.IsCompleted;

    private UIElement CrearInsigniaCompletada(ProfileSubsetProgressUi subset, ImageSource insignia, Platform plataforma)
    {
        var aro = new Ellipse
        {
            Style = (Style)Resources["AroBaseCompletada"],
        };

        var icono = new Image
        {
            Source = insignia,
            Width = 20,
            Height = 20,
            Stretch = Stretch.Uniform,
            HorizontalAlignment = HorizontalAlignment.Center,
            VerticalAlignment = VerticalAlignment.Center,
        };
        AutomationProperties.SetAccessibilityView(icono, Microsoft.UI.Xaml.Automation.Peers.AccessibilityView.Raw);

        var círculo = new Grid { Width = 36, Height = 36, HorizontalAlignment = HorizontalAlignment.Center };
        círculo.Children.Add(aro);
        círculo.Children.Add(icono);

        var etiqueta = new TextBlock
        {
            Text = subset.IsBase ? "Base" : subset.Title,
            Style = (Style)Resources["EtiquetaSub"],
        };

        var panel = new StackPanel
        {
            Width = 58,
            Spacing = 3,
            VerticalAlignment = VerticalAlignment.Center,
            Children = { círculo, etiqueta },
        };
        var hito = subset.IsBase
            ? plataforma switch
            {
                Platform.Psn => "Platino",
                Platform.RetroAchievements => "Masterizado",
                Platform.Xbox => "Mítico",
                _ => "Completado",
            }
            : subset.RaAward?.Kind == RaAwardKind.Mastered ? "Masterizado" : "Completado";
        var resumen = Invariant($"{subset.Title} · {subset.Earned}/{subset.Total} · {subset.PercentText} · {hito}");
        ToolTipService.SetToolTip(panel, resumen);
        AutomationProperties.SetName(panel, resumen);
        return panel;
    }

    private UIElement CrearAnilloSubset(ProfileSubsetProgressUi subset, Platform plataforma)
    {
        var anillo = new ProgressRing
        {
            Width = 36,
            Height = 36,
            HorizontalAlignment = HorizontalAlignment.Center,
            Percent = subset.Percent ?? double.NaN,
        };
        PlatformTint.SetProgress(anillo, plataforma, subset.IsCompleted);

        var etiqueta = new TextBlock
        {
            Text = subset.IsBase ? "Base" : subset.Title,
            Style = (Style)Resources["EtiquetaSub"],
        };

        var panel = new StackPanel
        {
            Width = 58,
            Spacing = 3,
            VerticalAlignment = VerticalAlignment.Center,
            Children = { anillo, etiqueta },
        };
        var resumen = Invariant($"{subset.Title} · {subset.Earned}/{subset.Total} · {subset.PercentText}");
        ToolTipService.SetToolTip(panel, resumen);
        AutomationProperties.SetName(panel, resumen);
        return panel;
    }

    private UIElement CrearInsigniaRestantes(ProfileSubsetProgressUi[] restantes)
    {
        var círculo = new Border
        {
            Style = (Style)Resources["InsigniaMás"],
            Child = new TextBlock
            {
                Text = Invariant($"+{restantes.Length}"),
                FontSize = 12,
                FontWeight = Microsoft.UI.Text.FontWeights.SemiBold,
                HorizontalAlignment = HorizontalAlignment.Center,
                VerticalAlignment = VerticalAlignment.Center,
            },
        };

        var etiqueta = new TextBlock
        {
            Text = "Más",
            Style = (Style)Resources["EtiquetaSub"],
        };

        var panel = new StackPanel
        {
            Width = 50,
            Spacing = 3,
            VerticalAlignment = VerticalAlignment.Center,
            Children = { círculo, etiqueta },
        };
        var detalle = string.Join("\n", restantes.Select(subset =>
            Invariant($"{subset.Title} · {subset.Earned}/{subset.Total} · {subset.PercentText}")));
        ToolTipService.SetToolTip(panel, detalle);
        AutomationProperties.SetName(panel, Invariant($"{restantes.Length} subsets adicionales"));
        return panel;
    }

    private static Visibility Mostrar(bool visible) => visible ? Visibility.Visible : Visibility.Collapsed;
}
