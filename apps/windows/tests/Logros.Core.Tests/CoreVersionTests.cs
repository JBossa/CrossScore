using System.Text.RegularExpressions;
using Logros.Core.Ffi;
using Xunit;

namespace Logros.Core.Tests;

/// <summary>Llama de verdad a la biblioteca nativa: falla si la DLL no está o si los bindings no coinciden.</summary>
public partial class CoreVersionTests
{
    [Fact]
    public void CoreVersion_ComesFromRust()
    {
        Assert.Equal(LeerVersiónDelWorkspace(), LogrosFfiMethods.CoreVersion());
    }

    private static string LeerVersiónDelWorkspace()
    {
        var carpeta = new DirectoryInfo(AppContext.BaseDirectory);
        string? cargoToml = null;
        while (carpeta is not null)
        {
            var candidato = Path.Combine(carpeta.FullName, "core", "Cargo.toml");
            if (File.Exists(candidato))
            {
                cargoToml = candidato;
                break;
            }
            carpeta = carpeta.Parent;
        }

        Assert.NotNull(cargoToml);

        var enPaqueteWorkspace = false;
        foreach (var líneaCruda in File.ReadLines(cargoToml))
        {
            var línea = líneaCruda.Trim();
            if (línea.StartsWith('[') && línea.EndsWith(']'))
            {
                enPaqueteWorkspace = línea == "[workspace.package]";
                continue;
            }

            if (enPaqueteWorkspace && VersiónRegex().Match(línea) is { Success: true } coincidencia)
                return coincidencia.Groups[1].Value;
        }

        Assert.Fail($"No se encontró version en [workspace.package] dentro de {cargoToml}.");
        return "";
    }

    [GeneratedRegex("^version\\s*=\\s*\"([^\"]+)\"")]
    private static partial Regex VersiónRegex();
}
