using System.Diagnostics;
using Logros.Core.Hosting;
using Xunit;

namespace Logros.Core.Tests;

[CollectionDefinition("Log", DisableParallelization = true)]
public sealed class LogCollection : ICollectionFixture<LogFixture>;

public sealed class LogFixture : IDisposable
{
    public string Dir { get; }
    public bool Initialized { get; }

    public LogFixture()
    {
        Dir = Directory.CreateTempSubdirectory("logros-test-log-").FullName;
        Initialized = Log.Init(Dir, "windows");
    }

    public void Dispose()
    {
        Log.EndSession();
        Log.Flush();
        try { Directory.Delete(Dir, recursive: true); }
        catch (Exception error) when (error is IOException or UnauthorizedAccessException) { }
    }
}

[Collection("Log")]
public sealed class LogTests(LogFixture fixture)
{
    [Fact]
    public void Init_then_Info_writes_line()
    {
        Assert.True(fixture.Initialized);
        Assert.Equal(fixture.Dir, Log.Dir);

        var marca = $"prueba-info-{Guid.NewGuid():N}"[..20];
        Log.Info("test", marca);
        Log.Flush();

        var contenido = LeerRegistro(fixture.Dir);
        Assert.Contains("inicio windows", contenido);
        Assert.Contains($"INFO  [test] {marca}", contenido);
    }

    [Fact]
    public void Error_with_exception_includes_type_and_redacts()
    {
        Assert.True(fixture.Initialized);

        Exception capturada;
        try
        {
            throw new InvalidOperationException("fallo con token=abc123def456");
        }
        catch (InvalidOperationException error)
        {
            capturada = error;
        }

        var marca = $"prueba-error-{Guid.NewGuid():N}"[..21];
        Log.Error("test", marca, capturada);
        Log.Flush();

        var líneas = LeerRegistro(fixture.Dir).Split('\n');
        var línea = Assert.Single(líneas, l => l.Contains(marca, StringComparison.Ordinal));
        Assert.Contains("ERROR [test]", línea);
        Assert.Contains("InvalidOperationException", línea);
        Assert.Contains("token=***", línea);
        Assert.DoesNotContain("abc123def456", línea);
        Assert.Contains(nameof(Error_with_exception_includes_type_and_redacts), línea);
    }

    [Fact]
    public void Error_with_inner_exception_chain_includes_all_types_messages_innermost_trace_and_redacts()
    {
        Assert.True(fixture.Initialized);

        Exception envoltura;
        try
        {
            LanzarEnvoltura();
            throw new UnreachableException();
        }
        catch (Exception error)
        {
            envoltura = error;
        }

        var marca = $"prueba-cadena-{Guid.NewGuid():N}"[..22];
        Log.Error("test", marca, envoltura);
        Log.Flush();

        var líneas = LeerRegistro(fixture.Dir).Split('\n');
        var línea = Assert.Single(líneas, l => l.Contains(marca, StringComparison.Ordinal));
        Assert.Contains("ERROR [test]", línea);
        Assert.Contains("TargetInvocationException", línea);
        Assert.Contains("fallo al invocar", línea);
        Assert.Contains("InvalidOperationException", línea);
        Assert.Contains("causa raiz con token=***", línea);
        Assert.DoesNotContain("abc123def456", línea);
        Assert.Contains(nameof(LanzarCausaRaíz), línea);
    }

    private static void LanzarEnvoltura()
    {
        try
        {
            LanzarCausaRaíz();
        }
        catch (InvalidOperationException raíz)
        {
            throw new System.Reflection.TargetInvocationException("fallo al invocar", raíz);
        }
    }

    private static void LanzarCausaRaíz() =>
        throw new InvalidOperationException("causa raiz con token=abc123def456");

    [Fact]
    public void Begin_end_session()
    {
        Assert.True(fixture.Initialized);
        Log.EndSession();
        try
        {
            Assert.False(Log.BeginSession());
            Assert.True(Log.BeginSession());
            Log.EndSession();
            Assert.False(Log.BeginSession());
        }
        finally
        {
            Log.EndSession();
        }
    }

    private static string LeerRegistro(string dir)
    {
        var ruta = Path.Combine(dir, $"logros.{DateTime.Now:yyyy-MM-dd}.log");
        Assert.True(File.Exists(ruta), $"No se encontró el archivo de registro en {ruta}.");
        using var flujo = new FileStream(ruta, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete);
        using var lector = new StreamReader(flujo);
        return lector.ReadToEnd();
    }
}
