using Logros.Core.Hosting;
using Xunit;

namespace Logros.Core.Tests;

public sealed class ZoneIdsTests
{
    [Fact]
    public void CurrentIana_converts_windows_ids()
    {
        var zona = TimeZoneInfo.FindSystemTimeZoneById("SA Pacific Standard Time");

        Assert.Equal("America/Bogota", ZoneIds.ToCoreZoneId(zona));
    }

    [Fact]
    public void CurrentIana_falls_back_to_fixed_offset()
    {
        var zona = TimeZoneInfo.CreateCustomTimeZone("x", TimeSpan.FromHours(-5), "x", "x");

        Assert.Equal("UTC-05:00", ZoneIds.ToCoreZoneId(zona));
    }
}
