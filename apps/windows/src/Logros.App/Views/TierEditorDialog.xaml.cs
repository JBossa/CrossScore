using System.Globalization;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;

namespace Logros.App.Views;

public sealed class TierLevelDraft(long? id, string name, string color)
{
    public long? Id { get; } = id;
    public string Name { get; set; } = name;
    public string Color { get; set; } = color;
}

public sealed partial class TierEditorDialog : ContentDialog
{
    private static readonly string[] Paleta =
    [
        "#FF7F7F", "#FFBF7F", "#FFDF7F", "#BFFF7F", "#7FBFFF", "#7FFFFF",
        "#7F7FFF", "#BF7FFF", "#FF7FBF", "#FFFFFF", "#888888", "#242424",
    ];
    private readonly HashSet<long> _conJuegos;
    private readonly List<TierLevelDraft> _niveles;

    internal TierEditorDialog(TierListView lista)
    {
        InitializeComponent();
        _conJuegos = lista.Tiers.Where(n => n.Games.Length > 0).Select(n => n.Id).ToHashSet();
        _niveles = lista.Tiers.Select(n => new TierLevelDraft(n.Id, n.Name, n.Color)).ToList();
        Actualizar();
    }

    internal IReadOnlyList<TierDraft> Tiers =>
        _niveles.Select(n => new TierDraft(n.Id, n.Name.Trim(), n.Color)).ToArray();

    public static SolidColorBrush Pincel(string color) => new(ThemeApplier.ColorArgb(
        0xFF000000 | uint.Parse(color.AsSpan(1), NumberStyles.HexNumber, CultureInfo.InvariantCulture)));

    private void Actualizar()
    {
        Niveles.ItemsSource = _niveles.ToArray();
        Añadir.IsEnabled = _niveles.Count < 20;
        Validar();
    }

    private void Validar() => IsPrimaryButtonEnabled = _niveles.Count > 0 &&
        _niveles.All(n => !string.IsNullOrWhiteSpace(n.Name));

    private void AlRenombrar(object sender, TextChangedEventArgs e)
    {
        if (sender is TextBox { Tag: TierLevelDraft nivel } campo)
        {
            nivel.Name = campo.Text;
            Validar();
        }
    }

    private void AlAñadir(object sender, RoutedEventArgs e)
    {
        _niveles.Add(new(null, "Nuevo nivel", Paleta[_niveles.Count % Paleta.Length]));
        Actualizar();
        Desplazamiento.UpdateLayout();
        Desplazamiento.ChangeView(null, Desplazamiento.ScrollableHeight, null);
    }

    private int Índice(object sender) => _niveles.IndexOf((TierLevelDraft)((Button)sender).Tag);

    private void AlSubir(object sender, RoutedEventArgs e) => Mover(Índice(sender), -1);
    private void AlBajar(object sender, RoutedEventArgs e) => Mover(Índice(sender), 1);

    private void Mover(int índice, int dirección)
    {
        var destino = índice + dirección;
        if (destino < 0 || destino >= _niveles.Count)
            return;
        (_niveles[índice], _niveles[destino]) = (_niveles[destino], _niveles[índice]);
        Actualizar();
    }

    private void AlBorrar(object sender, RoutedEventArgs e)
    {
        var índice = Índice(sender);
        if (_niveles[índice].Id is long id && _conJuegos.Contains(id))
            Aviso.Visibility = Visibility.Visible;
        _niveles.RemoveAt(índice);
        Actualizar();
    }

    private void AlElegirColor(object sender, RoutedEventArgs e)
    {
        var índice = Índice(sender);
        var panel = new StackPanel { Spacing = 10 };
        var muestras = new Grid { ColumnSpacing = 6, RowSpacing = 6 };
        for (var i = 0; i < 6; i++)
            muestras.ColumnDefinitions.Add(new ColumnDefinition());
        muestras.RowDefinitions.Add(new RowDefinition());
        muestras.RowDefinitions.Add(new RowDefinition());
        var campo = new TextBox { Header = "Color hexadecimal (#RRGGBB)", Text = _niveles[índice].Color, MaxLength = 7 };
        var aplicar = new Button { Content = "Aplicar", HorizontalAlignment = HorizontalAlignment.Right };
        var selector = new Flyout { Content = panel };
        void Aplicar(string color)
        {
            selector.Hide();
            _niveles[índice].Color = color.ToUpperInvariant();
            Actualizar();
        }

        foreach (var color in Paleta)
        {
            var botón = new Button { Width = 32, Height = 32, Background = Pincel(color) };
            AutomationProperties.SetName(botón, color);
            botón.Click += (_, _) => Aplicar(color);
            Grid.SetRow(botón, muestras.Children.Count / 6);
            Grid.SetColumn(botón, muestras.Children.Count % 6);
            muestras.Children.Add(botón);
        }
        campo.TextChanged += (_, _) => aplicar.IsEnabled = campo.Text is { Length: 7 } texto &&
            texto[0] == '#' && texto.Skip(1).All(char.IsAsciiHexDigit);
        aplicar.Click += (_, _) => Aplicar(campo.Text);
        panel.Children.Add(muestras);
        panel.Children.Add(campo);
        panel.Children.Add(aplicar);
        selector.ShowAt((Button)sender);
    }
}
