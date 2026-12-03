// Port de apps/android/core-bindings/src/desktopMain/kotlin/dev/logros/data/secrets/DpapiSecretStore.kt.
using System.Globalization;
using System.Security.Cryptography;
using System.Text.Json;
using Logros.Core.Ffi;

namespace Logros.Core.Hosting;

public sealed class DpapiSecretStore : SecretStore
{
    // Dos instancias pueden apuntar al mismo archivo y compartir la ruta temporal.
    private static readonly Lock Cerrojo = new();
    private readonly string _archivo;

    public DpapiSecretStore(string? file = null) => _archivo = file ?? CorePaths.SecretsPath();

    public string? Get(string key)
    {
        lock (Cerrojo)
            return Leer().GetValueOrDefault(key);
    }

    public void Put(string key, string value)
    {
        lock (Cerrojo)
        {
            var secretos = Leer();
            secretos[key] = value;
            Escribir(secretos);
        }
    }

    public void Remove(string key)
    {
        lock (Cerrojo)
        {
            var secretos = Leer();
            if (secretos.Remove(key))
                Escribir(secretos);
        }
    }

    private Dictionary<string, string> Leer()
    {
        byte[] cifrado;
        try
        {
            cifrado = File.ReadAllBytes(_archivo);
        }
        catch (IOException error) when (error is FileNotFoundException or DirectoryNotFoundException)
        {
            return [];
        }

        if (cifrado.Length == 0)
            return [];

        try
        {
            var json = ProtectedData.Unprotect(cifrado, optionalEntropy: null, DataProtectionScope.CurrentUser);
            var secretos = JsonSerializer.Deserialize<Dictionary<string, string>>(json);
            if (secretos is not null && secretos.All(entrada => entrada.Value is not null))
                return secretos;
        }
        catch (Exception error) when (error is CryptographicException or JsonException)
        {
            // DPAPI o el lector JSON rechazaron el contenido.
        }

        var marca = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds().ToString(CultureInfo.InvariantCulture);
        try
        {
            File.Move(_archivo, _archivo + ".corrupt-" + marca, overwrite: true);
        }
        catch (Exception error) when (error is IOException or UnauthorizedAccessException)
        {
            // El almacén sigue disponible aunque el archivo no se pueda mover.
        }
        return [];
    }

    private void Escribir(Dictionary<string, string> secretos)
    {
        var cifrado = ProtectedData.Protect(JsonSerializer.SerializeToUtf8Bytes(secretos),
            optionalEntropy: null, DataProtectionScope.CurrentUser);
        var carpeta = Path.GetDirectoryName(_archivo);
        if (!string.IsNullOrEmpty(carpeta))
            Directory.CreateDirectory(carpeta);

        var temporal = _archivo + ".tmp";
        File.WriteAllBytes(temporal, cifrado);
        File.Move(temporal, _archivo, overwrite: true);
    }
}
