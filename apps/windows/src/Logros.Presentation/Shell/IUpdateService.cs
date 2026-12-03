namespace Logros.Presentation.Shell;

public interface IUpdateService
{
    bool IsInstalled { get; }
    Task<string?> CheckAndDownloadAsync(CancellationToken ct);
    void ApplyAndRestart();
}
