using System.Diagnostics;
using Logros.Core.Ffi;

namespace Logros.Core.Hosting;

/// <summary>Envoltorio seguro sobre la fachada de registros del core en Rust. Ningún método lanza.</summary>
public static class Log
{
    private const uint MaxFiles = 7;

    public static string? Dir
    {
        get
        {
            try { return LogrosFfiMethods.LogDir(); }
            catch (Exception) { return null; }
        }
    }

    public static bool Init(string dir, string platformTag = "windows")
    {
        try
        {
            if (string.IsNullOrWhiteSpace(dir))
                return false;

            return LogrosFfiMethods.InitLogging(new LogConfig(
                Dir: dir,
                Level: LogLevel.Info,
                MaxFiles: MaxFiles,
                PlatformTag: platformTag ?? "windows",
                AlsoStderr: false));
        }
        catch (Exception)
        {
            return false;
        }
    }

    public static void Info(string origin, string message) => Escribir(LogLevel.Info, "INFO ", origin, message);

    public static void Warn(string origin, string message) => Escribir(LogLevel.Warn, "WARN ", origin, message);

    public static void Error(string origin, string message, Exception? error = null)
    {
        var origenSeguro = origin ?? "";
        var mensajeSeguro = message ?? "";
        var texto = FormatearError(mensajeSeguro, error);

        try { LogrosFfiMethods.LogEvent(LogLevel.Error, origenSeguro, texto); }
        catch (Exception) { }

#if DEBUG
        try
        {
            var depuración = error is null
                ? $"ERROR [{origenSeguro}] {mensajeSeguro}"
                : $"ERROR [{origenSeguro}] {mensajeSeguro} ({error.GetType().Name})";
            Debug.WriteLine(depuración);
        }
        catch (Exception) { }
#endif
    }

    public static void SetVerbose(bool verbose)
    {
        try { LogrosFfiMethods.SetLogLevel(verbose ? LogLevel.Debug : LogLevel.Info); }
        catch (Exception) { }
    }

    public static void Flush()
    {
        try { LogrosFfiMethods.FlushLogs(); }
        catch (Exception) { }
    }

    public static bool BeginSession()
    {
        try { return LogrosFfiMethods.BeginSession(); }
        catch (Exception) { return false; }
    }

    public static void EndSession()
    {
        try { LogrosFfiMethods.EndSession(); }
        catch (Exception) { }
    }

    private static void Escribir(LogLevel nivel, string etiqueta, string origin, string message)
    {
        var origenSeguro = origin ?? "";
        var mensajeSeguro = message ?? "";

        try { LogrosFfiMethods.LogEvent(nivel, origenSeguro, mensajeSeguro); }
        catch (Exception) { }

#if DEBUG
        try { Debug.WriteLine($"{etiqueta} [{origenSeguro}] {mensajeSeguro}"); }
        catch (Exception) { }
#endif
    }

    private static string FormatearError(string message, Exception? error)
    {
        if (error is null)
            return message;

        var actual = error is AggregateException { InnerExceptions.Count: 1 } agregada
            ? agregada.InnerExceptions[0]
            : error;
        var tipo = actual.GetType().FullName ?? actual.GetType().Name;
        var detalle = string.IsNullOrEmpty(actual.Message) ? tipo : $"{tipo}: {actual.Message}";
        var línea = string.IsNullOrEmpty(message) ? detalle : $"{message} — {detalle}";
        return string.IsNullOrWhiteSpace(actual.StackTrace)
            ? línea
            : $"{línea}\n{actual.StackTrace}";
    }
}
