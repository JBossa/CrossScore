using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using static System.FormattableString;

namespace Logros.App.Controls;

public sealed partial class SubsetCompletionSeal : UserControl
{
    internal const double Diámetro = 22;

    public SubsetCompletionSeal()
    {
        InitializeComponent();
        Width = Height = Diámetro;
    }

    internal SubsetCompletionSeal(int restantes) : this()
    {
        Estrella.Visibility = Visibility.Collapsed;
        Cantidad.Text = Invariant($"+{restantes}");
        Indicador.Visibility = Visibility.Visible;
    }
}
