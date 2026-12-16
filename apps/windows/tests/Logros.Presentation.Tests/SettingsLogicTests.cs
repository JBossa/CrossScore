using Logros.Core.Ffi;
using Logros.Presentation.Settings;
using Logros.Presentation.Sync;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class SettingsLogicTests
{
    [Fact]
    public void Accounts_summary_handles_counts_and_errors()
    {
        Assert.Equal(new SummaryBadge("Ninguna vinculada"), SettingsLogic.AccountsSummary(0, 4, 0));
        Assert.Equal(new SummaryBadge("1 de 4 vinculada"), SettingsLogic.AccountsSummary(1, 4, 0));
        Assert.Equal(new SummaryBadge("3 de 4 vinculadas"), SettingsLogic.AccountsSummary(3, 4, 0));
        Assert.Equal(new SummaryBadge("4 de 4 vinculadas"), SettingsLogic.AccountsSummary(4, 4, 0));
        Assert.Equal(new SummaryBadge("1 cuenta requiere atención", HasAttention: true),
            SettingsLogic.AccountsSummary(3, 4, 1));
        Assert.Equal(new SummaryBadge("2 cuentas requieren atención", HasAttention: true),
            SettingsLogic.AccountsSummary(4, 4, 2));
    }

    [Fact]
    public void Metadata_summary_tracks_connections_and_invalid_sgdb_key()
    {
        Assert.Equal(new SummaryBadge("Opcionales"), SettingsLogic.MetadataSummary(false, false, false));
        Assert.Equal(new SummaryBadge("1 de 2 conectados"), SettingsLogic.MetadataSummary(true, false, false));
        Assert.Equal(new SummaryBadge("1 de 2 conectados"), SettingsLogic.MetadataSummary(false, false, true));
        Assert.Equal(new SummaryBadge("2 de 2 conectados"), SettingsLogic.MetadataSummary(true, false, true));
        Assert.Equal(new SummaryBadge("SteamGridDB requiere revisión", HasAttention: true),
            SettingsLogic.MetadataSummary(true, true, true));
    }

    [Fact]
    public void Widgets_summary_formats_open_counts()
    {
        Assert.Equal(new SummaryBadge("Ninguno abierto"), SettingsLogic.WidgetsSummary(0));
        Assert.Equal(new SummaryBadge("1 activo"), SettingsLogic.WidgetsSummary(1));
        Assert.Equal(new SummaryBadge("3 activos"), SettingsLogic.WidgetsSummary(3));
    }

    [Fact]
    public void Database_summary_formats_singular_plural_and_thousands()
    {
        Assert.Null(SettingsLogic.DatabaseSummary(null));
        Assert.Equal(
            "1 juego · 1 logro desbloqueado · 1 portada",
            SettingsLogic.DatabaseSummary(new DatabaseStats(1, 1, 1, 1, 10, 1, 0)));
        Assert.Equal(
            "142 juegos · 3.480 logros desbloqueados · 128 portadas",
            SettingsLogic.DatabaseSummary(new DatabaseStats(4, 142, 140, 128, 5000, 3480, 12)));
    }

    [Fact]
    public void Account_subtitle_and_error_messages_are_clear()
    {
        Assert.Equal("Sin vincular", SettingsLogic.AccountSubtitle(false, "JBoss"));
        Assert.Equal("Cuenta vinculada", SettingsLogic.AccountSubtitle(true, null));
        Assert.Equal("JBoss", SettingsLogic.AccountSubtitle(true, "JBoss"));

        Assert.Equal(SyncTexts.NetworkErrorMessage,
            SettingsLogic.AccountErrorText(new SyncError(SyncErrorKind.Network, "net", 0)));
        Assert.Equal("La sesión venció. Vuelve a vincular la cuenta.",
            SettingsLogic.AccountErrorText(new SyncError(SyncErrorKind.Unauthorized, "401", 0)));
    }

    [Fact]
    public void Format_app_version_formats_major_minor_build()
    {
        Assert.Null(SettingsLogic.FormatAppVersion(null));
        Assert.Equal("v0.7.0", SettingsLogic.FormatAppVersion(new Version(0, 7, 0, 0)));
        Assert.Equal("v1.2.3", SettingsLogic.FormatAppVersion(new Version(1, 2, 3)));
    }
}
