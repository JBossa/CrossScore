// Port de apps/android/core-bindings/src/desktopMain/kotlin/dev/logros/core/rust/testing/TestCores.kt.
using Logros.Core.Ffi;

namespace Logros.Core.Hosting;

public static class TestCores
{
    public static CoreHost OpenTemp(SecretStore? secrets = null)
    {
        var carpeta = Directory.CreateTempSubdirectory("logros-test-core-");
        try
        {
            return CoreHost.Open(Path.Combine(carpeta.FullName, "logros.db"), secrets ?? new MemorySecretStore(),
                () => Borrar(carpeta));
        }
        catch
        {
            Borrar(carpeta);
            throw;
        }
    }

    private static void Borrar(DirectoryInfo carpeta)
    {
        try { carpeta.Delete(recursive: true); }
        catch (Exception error) when (error is IOException or UnauthorizedAccessException)
        {
            // La limpieza del directorio temporal no sustituye el error del core.
        }
    }
}
