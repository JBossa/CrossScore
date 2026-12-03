// Port de apps/android/shared/ui/src/desktopMain/kotlin/dev/logros/ui/di/DesktopModule.kt
// y apps/android/core-bindings/src/desktopMain/kotlin/dev/logros/data/secrets/DpapiSecretStore.kt.
namespace Logros.Core.Hosting;

public static class CorePaths
{
    public static string ConfigDir() => ConfigDir(Environment.GetEnvironmentVariable);
    public static string DatabasePath() => DatabasePath(Environment.GetEnvironmentVariable);
    public static string SecretsPath() => SecretsPath(Environment.GetEnvironmentVariable);
    public static string CacheDir() => CacheDir(Environment.GetEnvironmentVariable);
    public static string LogsDir() => LogsDir(Environment.GetEnvironmentVariable);

    internal static string ConfigDir(Func<string, string?> env)
    {
        var appData = env("APPDATA");
        var baseConfig = string.IsNullOrWhiteSpace(appData)
            ? Path.Combine(Perfil(env), ".config")
            : appData;
        return Path.Combine(baseConfig, "logros");
    }

    internal static string DatabasePath(Func<string, string?> env) => Path.Combine(ConfigDir(env), "logros.db");

    internal static string SecretsPath(Func<string, string?> env)
    {
        var appData = env("APPDATA");
        var baseSecretos = string.IsNullOrWhiteSpace(appData)
            ? Path.Combine(Perfil(env), "AppData", "Roaming")
            : appData;
        return Path.Combine(baseSecretos, "logros", "secrets.bin");
    }

    internal static string CacheDir(Func<string, string?> env) => Path.Combine(ConfigDir(env), "cache");
    internal static string LogsDir(Func<string, string?> env) => Path.Combine(ConfigDir(env), "logs");

    private static string Perfil(Func<string, string?> env)
    {
        var perfil = env("USERPROFILE");
        return string.IsNullOrWhiteSpace(perfil)
            ? Environment.GetFolderPath(Environment.SpecialFolder.UserProfile)
            : perfil;
    }
}
