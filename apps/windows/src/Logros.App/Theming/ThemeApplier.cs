// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/settings/Appearance.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/theme/Accent.kt.
using Logros.Presentation.Common;
using Logros.Presentation.Settings;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Media;
using Windows.UI;

namespace Logros.App.Theming;

internal sealed class ThemeApplier : IDisposable
{
    private readonly FrameworkElement _raíz;
    private readonly AppearanceSettings _apariencia;
    private readonly AppWindowTitleBar _barraDeTítulo;
    private readonly PincelesDeAcento _claro;
    private readonly PincelesDeAcento _oscuro;
    private AccentColor? _acentoAplicado;

    public ThemeApplier(FrameworkElement raíz, AppearanceSettings apariencia, AppWindowTitleBar barraDeTítulo)
    {
        _raíz = raíz;
        _apariencia = apariencia;
        _barraDeTítulo = barraDeTítulo;
        // Los diálogos y menús se dibujan fuera de la raíz: el acento les llega por los recursos de la aplicación.
        var emergentes = new ResourceDictionary();
        _claro = new PincelesDeAcento("Light", raíz.Resources, emergentes);
        _oscuro = new PincelesDeAcento("Dark", raíz.Resources, emergentes);
        Application.Current.Resources.MergedDictionaries.Add(emergentes);
        apariencia.Changed += Aplicar;
        Aplicar();
    }

    public void Dispose() => _apariencia.Changed -= Aplicar;

    private void Aplicar()
    {
        var tema = _apariencia.Mode switch
        {
            ThemeMode.Light => ElementTheme.Light,
            ThemeMode.Dark => ElementTheme.Dark,
            _ => ElementTheme.Default,
        };

        if (_acentoAplicado != _apariencia.Accent)
        {
            var (_, relleno, brillante) = Labels.Accent(_apariencia.Accent);
            var baseAcento = ColorArgb(relleno);
            var luz = ColorArgb(brillante);
            var recursos = Application.Current.Resources;
            recursos["SystemAccentColor"] = baseAcento;
            recursos["SystemAccentColorLight1"] = Mezclar(baseAcento, luz, 1, 2);
            recursos["SystemAccentColorLight2"] = luz;
            recursos["SystemAccentColorLight3"] = Mezclar(luz, Microsoft.UI.Colors.White, 1, 3);
            recursos["SystemAccentColorDark1"] = Mezclar(baseAcento, Microsoft.UI.Colors.Black, 1, 8);
            recursos["SystemAccentColorDark2"] = Mezclar(baseAcento, Microsoft.UI.Colors.Black, 1, 4);
            recursos["SystemAccentColorDark3"] = Mezclar(baseAcento, Microsoft.UI.Colors.Black, 3, 8);

            _claro.Aplicar(baseAcento, Microsoft.UI.Colors.Black);
            _oscuro.Aplicar(luz, Microsoft.UI.Colors.White);

            _acentoAplicado = _apariencia.Accent;
        }

        _raíz.RequestedTheme = tema;
        if (AppWindowTitleBar.IsCustomizationSupported())
        {
            var temaDeBarra = tema switch
            {
                ElementTheme.Light => TitleBarTheme.Light,
                ElementTheme.Dark => TitleBarTheme.Dark,
                _ => TitleBarTheme.UseDefaultAppMode,
            };
            if (_barraDeTítulo.PreferredTheme != temaDeBarra)
                _barraDeTítulo.PreferredTheme = temaDeBarra;
        }
    }

    internal static Color ColorArgb(uint argb) => Color.FromArgb((byte)(argb >> 24), (byte)(argb >> 16),
        (byte)(argb >> 8), (byte)argb);

    private static Color Mezclar(Color origen, Color destino, int parte, int total)
    {
        byte Canal(byte a, byte b) => (byte)((a * (total - parte) + b * parte) / total);
        return Color.FromArgb(255, Canal(origen.R, destino.R), Canal(origen.G, destino.G), Canal(origen.B, destino.B));
    }

    private sealed class PincelesDeAcento
    {
        private readonly SolidColorBrush _normal = new();
        private readonly SolidColorBrush _puntero = new();
        private readonly SolidColorBrush _presionado = new();

        public PincelesDeAcento(string tema, params ResourceDictionary[] destinos)
        {
            foreach (var recursos in destinos)
                Registrar(recursos, tema);
        }

        private void Registrar(ResourceDictionary recursos, string tema)
        {
            // Los controles ya cargados conservan sus pinceles de plantilla. Actualizarlos conserva sus estados visuales.
            // Alto contraste conserva el diccionario del sistema.
            recursos.ThemeDictionaries[tema] = new ResourceDictionary
            {
                ["AccentFillColorDefaultBrush"] = _normal,
                ["AccentTextFillColorPrimaryBrush"] = _normal,
                ["SelectorBarItemPillFill"] = _normal,
                ["NavigationViewSelectionIndicatorForeground"] = _normal,
                ["ProgressBarForeground"] = _normal,
                ["RadioButtonOuterEllipseCheckedStroke"] = _normal,
                ["RadioButtonOuterEllipseCheckedFill"] = _normal,
                ["AccentButtonBackground"] = _normal,
                ["ToggleButtonBackgroundChecked"] = _normal,
                ["ToggleSwitchFillOn"] = _normal,
                ["HyperlinkButtonForeground"] = _normal,
                ["AccentFillColorSecondaryBrush"] = _puntero,
                ["RadioButtonOuterEllipseCheckedStrokePointerOver"] = _puntero,
                ["RadioButtonOuterEllipseCheckedFillPointerOver"] = _puntero,
                ["AccentButtonBackgroundPointerOver"] = _puntero,
                ["ToggleButtonBackgroundCheckedPointerOver"] = _puntero,
                ["ToggleSwitchFillOnPointerOver"] = _puntero,
                ["HyperlinkButtonForegroundPointerOver"] = _puntero,
                ["AccentFillColorTertiaryBrush"] = _presionado,
                ["RadioButtonOuterEllipseCheckedStrokePressed"] = _presionado,
                ["RadioButtonOuterEllipseCheckedFillPressed"] = _presionado,
                ["AccentButtonBackgroundPressed"] = _presionado,
                ["ToggleButtonBackgroundCheckedPressed"] = _presionado,
                ["ToggleSwitchFillOnPressed"] = _presionado,
                ["HyperlinkButtonForegroundPressed"] = _presionado,
            };
        }

        public void Aplicar(Color principal, Color matiz)
        {
            _normal.Color = principal;
            _puntero.Color = Mezclar(principal, matiz, 1, 8);
            _presionado.Color = Mezclar(principal, matiz, 1, 4);
        }
    }
}
