// Port de apps/android/core-bindings/src/desktopTest/kotlin/dev/logros/data/secrets/DpapiSecretStoreTest.kt.
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Logros.Core.Hosting;
using Xunit;

namespace Logros.Core.Tests;

public sealed class DpapiSecretStoreTests : IDisposable
{
    private readonly DirectoryInfo _carpeta = Directory.CreateTempSubdirectory("logros-secrets-");
    private string Subcarpeta => Path.Combine(_carpeta.FullName, "sub");
    private string Archivo => Path.Combine(Subcarpeta, "secrets.bin");

    [Fact]
    public void RoundTrip()
    {
        var almacen = new DpapiSecretStore(Archivo);
        almacen.Put(SecretKeys.RaApiKey, "abc123-secret");

        Assert.Equal("abc123-secret", almacen.Get(SecretKeys.RaApiKey));
        Assert.Equal("abc123-secret", new DpapiSecretStore(Archivo).Get(SecretKeys.RaApiKey));
    }

    [Fact]
    public void Missing_key_and_file_return_null()
    {
        Assert.Null(new DpapiSecretStore(Archivo).Get(SecretKeys.RaUsername));
    }

    [Fact]
    public void Remove()
    {
        var almacen = new DpapiSecretStore(Archivo);
        almacen.Put(SecretKeys.RaUsername, "juan");
        almacen.Remove(SecretKeys.RaUsername);

        Assert.Null(almacen.Get(SecretKeys.RaUsername));
    }

    [Fact]
    public void File_does_not_contain_plaintext()
    {
        const string valor = "super-secret-api-key-XYZ";
        new DpapiSecretStore(Archivo).Put(SecretKeys.RaApiKey, valor);

        Assert.Equal(-1, File.ReadAllBytes(Archivo).AsSpan().IndexOf(Encoding.UTF8.GetBytes(valor)));
    }

    [Fact]
    public void Corrupt_file_is_moved_aside_and_store_is_usable()
    {
        Directory.CreateDirectory(Subcarpeta);
        byte[] corrupto = [1, 2, 3, 4, 5];
        File.WriteAllBytes(Archivo, corrupto);
        var almacen = new DpapiSecretStore(Archivo);

        Assert.Null(almacen.Get(SecretKeys.RaApiKey));
        Assert.False(File.Exists(Archivo));
        var apartado = Assert.Single(Directory.EnumerateFiles(Subcarpeta, "secrets.bin.corrupt-*"));
        Assert.Equal(corrupto, File.ReadAllBytes(apartado));

        almacen.Put(SecretKeys.RaApiKey, "nueva");
        Assert.Equal("nueva", almacen.Get(SecretKeys.RaApiKey));
    }

    [Fact]
    public void Zero_byte_file_is_treated_as_empty()
    {
        Directory.CreateDirectory(Subcarpeta);
        File.WriteAllBytes(Archivo, []);
        var almacen = new DpapiSecretStore(Archivo);

        Assert.Null(almacen.Get(SecretKeys.RaApiKey));
        Assert.Empty(Directory.EnumerateFiles(Subcarpeta, "secrets.bin.corrupt-*"));
        almacen.Put(SecretKeys.RaApiKey, "x");
        Assert.Equal("x", almacen.Get(SecretKeys.RaApiKey));
    }

    [Fact]
    public void Reads_file_in_kotlin_format()
    {
        Directory.CreateDirectory(Subcarpeta);
        var cifrado = ProtectedData.Protect(
            "{\"ra.username\":\"juan\",\"ra.apiKey\":\"k\"}"u8.ToArray(), null, DataProtectionScope.CurrentUser);
        File.WriteAllBytes(Archivo, cifrado);

        var almacen = new DpapiSecretStore(Archivo);
        Assert.Equal("juan", almacen.Get("ra.username"));
        Assert.Equal("k", almacen.Get("ra.apiKey"));
    }

    [Fact]
    public void Written_file_is_a_dpapi_json_map()
    {
        new DpapiSecretStore(Archivo).Put(SecretKeys.RaUsername, "juán");

        var json = ProtectedData.Unprotect(File.ReadAllBytes(Archivo), null, DataProtectionScope.CurrentUser);
        var entrada = Assert.Single(JsonSerializer.Deserialize<Dictionary<string, string>>(json)!);
        Assert.Equal(new KeyValuePair<string, string>("ra.username", "juán"), entrada);
        Assert.False(File.Exists(Archivo + ".tmp"));
    }

    public void Dispose() => _carpeta.Delete(recursive: true);
}
