using Logros.Core.Hosting;
using Velopack.Locators;
using Velopack.Windows;

namespace Logros.App.Composition;

internal sealed class WidgetStartup(string folder, Func<string> launcher)
{
    public const string Argument = "--widget";
    private const string ShortcutName = "CrossScore Widget.lnk";

    public static WidgetStartup Current { get; } = new(
        Environment.GetFolderPath(Environment.SpecialFolder.Startup, Environment.SpecialFolderOption.DoNotVerify),
        FindLauncher);

    private string ShortcutPath => Path.Combine(folder, ShortcutName);
    public bool Enabled => folder.Length > 0 && File.Exists(ShortcutPath);

    public void SetEnabled(bool enabled)
    {
        if (folder.Length == 0)
            throw new IOException("Windows no devolvió la carpeta de inicio del usuario.");

        if (!enabled)
        {
            if (Directory.Exists(folder))
                File.Delete(ShortcutPath);
            return;
        }

        var target = launcher();
        Directory.CreateDirectory(folder);
        using var shortcut = new ShellLink
        {
            Target = target,
            Arguments = Argument,
            WorkingDirectory = Path.GetDirectoryName(target)!,
            Description = "Abrir el widget de escritorio de CrossScore",
        };
        shortcut.Save(ShortcutPath);
    }

    public static void RemoveForUninstall()
    {
        try { Current.SetEnabled(false); }
        catch (Exception error) { Log.Warn("widget", $"No se pudo quitar el acceso de inicio ({error.GetType().Name})."); }
    }

    private static string FindLauncher()
    {
        var exe = Path.GetFileName(Environment.ProcessPath);
        if (string.IsNullOrWhiteSpace(exe) || exe.Equals("dotnet.exe", StringComparison.OrdinalIgnoreCase))
            throw new IOException("No se encontró el ejecutable de CrossScore.");

        if (VelopackLocator.Current is { CurrentlyInstalledVersion: not null, RootAppDir: { } root })
        {
            var stable = Path.Combine(root, exe);
            if (File.Exists(stable))
                return stable;
            throw new FileNotFoundException("No se encontró el acceso de la instalación de CrossScore.", stable);
        }

        return Environment.ProcessPath!;
    }
}
