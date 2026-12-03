// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/settings/Appearance.kt.
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Common;
using Logros.Presentation.Infrastructure;

namespace Logros.Presentation.Settings;

public sealed class AppearanceSettings : IDisposable
{
    private const string ClaveModo = "appearance.mode";
    private const string ClaveAcento = "appearance.accent";

    private readonly CoreHost _host;
    private readonly LiveReload<Apariencia> _recarga;
    private Apariencia _apariencia = new(ThemeMode.System, AccentColor.Morado);

    /// <summary>Solo para pruebas: <see cref="Changed"/> llega en un hilo del pool. La app usa la sobrecarga con dispatcher.</summary>
    public AppearanceSettings(CoreHost host) : this(host, new ImmediateDispatcher()) { }

    public AppearanceSettings(CoreHost host, IUiDispatcher ui)
    {
        _host = host;
        _recarga = new(host, ui, [DataTopic.Settings], core => new Apariencia(
            Leer(core.Setting(ClaveModo), ThemeMode.System), Leer(core.Setting(ClaveAcento), AccentColor.Morado)),
            Aplicar);
    }

    public ThemeMode Mode => Volatile.Read(ref _apariencia).Modo;
    public AccentColor Accent => Volatile.Read(ref _apariencia).Acento;

    /// <summary>Notifica en el dispatcher indicado, si se proporcionó uno.</summary>
    public event Action? Changed;

    public Task SetModeAsync(ThemeMode mode) => _host.WriteAsync(core => core.PutSetting(ClaveModo, Nombre(mode)));
    public Task SetAccentAsync(AccentColor accent) => _host.WriteAsync(core => core.PutSetting(ClaveAcento, Nombre(accent)));

    public void Dispose() => _recarga.Dispose();

    private void Aplicar(Apariencia nueva)
    {
        if (Interlocked.Exchange(ref _apariencia, nueva) != nueva)
            Changed?.Invoke();
    }

    private static string Nombre<T>(T valor) where T : struct, Enum => valor.ToString().ToUpperInvariant();

    private static T Leer<T>(string? valor, T predeterminado) where T : struct, Enum
    {
        foreach (var opción in Enum.GetValues<T>())
        {
            if (valor == Nombre(opción))
                return opción;
        }
        return predeterminado;
    }

    private sealed record Apariencia(ThemeMode Modo, AccentColor Acento);
}
