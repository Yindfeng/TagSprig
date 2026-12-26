using System;
using System.Reflection;
using System.Windows.Media;
using System.Xml.Linq;

namespace TagSprig;

// Shared flat vector illustrations, including the transfer diagram.
public static class CalendarArt
{
    public static readonly DrawingImage Photo = Load("print"), Journal = Load("journal"),
        Bell = Load("bell"), Memory = Load("memory"), Link = Load("link");

    private static DrawingImage Load(string name)
    {
        using var xml = Assembly.GetExecutingAssembly().GetManifestResourceStream("TagSprig.calendar_" + name)!;
        XNamespace android = "http://schemas.android.com/apk/res/android";
        var group = new DrawingGroup();
        foreach (var path in XDocument.Load(xml).Descendants("path"))
        {
            var fill = (Color)ColorConverter.ConvertFromString(path.Attribute(android + "fillColor")!.Value);
            group.Children.Add(new GeometryDrawing(new SolidColorBrush(fill), null,
                Geometry.Parse(path.Attribute(android + "pathData")!.Value)));
        }
        var image = new DrawingImage(group);
        image.Freeze();
        return image;
    }
}
