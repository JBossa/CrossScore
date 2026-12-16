using Logros.Presentation.Widgets;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class WidgetDragTests
{
    [Fact]
    public void SmallMovementsKeepTheClickInPlace()
    {
        var drag = new WidgetDrag(1, (100, 80), (120, 90), 4, 6);

        Assert.Null(drag.MoveTo((123, 85)));
        Assert.Null(drag.MoveTo((117, 95)));
        Assert.False(drag.HasMoved);
    }

    [Fact]
    public void KeepsTheGrabPointAcrossMonitorsAndWhenReversingDirection()
    {
        var drag = new WidgetDrag(1, (100, 80), (120, 90), 4, 6);

        Assert.Equal((96, 80), drag.MoveTo((116, 90)));
        Assert.True(drag.HasMoved);
        Assert.Equal((-270, -50), drag.MoveTo((-250, -40)));
        Assert.Null(drag.MoveTo((-250, -40)));
        Assert.Equal((101, 81), drag.MoveTo((121, 91)));
        Assert.Equal((100, 80), drag.MoveTo((120, 90)));
    }

    [Fact]
    public void VerticalDragStartsAtTheSystemThreshold()
    {
        var drag = new WidgetDrag(1, (100, 80), (120, 90), 4, 6);

        Assert.Equal((100, 86), drag.MoveTo((120, 96)));
    }
}
