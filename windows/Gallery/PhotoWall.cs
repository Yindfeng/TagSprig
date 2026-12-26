using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Globalization;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Threading;

namespace TagSprig;

// The ScrollViewer owns the scroll range, but this surface retains only viewport draw commands.
internal sealed class PhotoWall : FrameworkElement
{
    private static readonly int[] Steps = [3, 5, 8, 12, 18];
    private readonly Dictionary<string, LinkedListNode<Preview>> cache = new(StringComparer.OrdinalIgnoreCase);
    private readonly LinkedList<Preview> lru = new();
    private readonly Queue<(string Path, int Edge)> pending = new();
    private readonly HashSet<string> busy = new(StringComparer.OrdinalIgnoreCase);
    private readonly HashSet<string> failed = new(StringComparer.OrdinalIgnoreCase);
    private sealed record Preview(string Path, ImageBrush Brush, int Edge, long Bytes, long Loaded);
    private const long Budget = 32L << 20;
    private long bytes, newestReveal;
    private int generation;
    private ScrollViewer scroll = null!;
    private IReadOnlyList<string> files = [];
    private PhotoRows[] levels = [];
    private int level, anchor, selected = -1, hover = -1;
    private readonly HashSet<string> revealed = new(StringComparer.OrdinalIgnoreCase);
    private double pitch, fraction, focus, width;
    private bool zoom;
    private int target = -1;
    private readonly Stopwatch clock = new();
    private double initial;
    private readonly DispatcherTimer wheelEnd = new() { Interval = TimeSpan.FromMilliseconds(115) };
    internal Action<int>? Changed, Open, Menu;
    internal IReadOnlyList<int> Densities => Steps;
    internal bool HasPhotos => files.Count > 0;
    internal int Level => level;
    private PhotoRows Rows => levels[level];
    private double Cell(int l) => width / Steps[l];
    private double Offset => scroll.VerticalOffset;
    private double ViewHeight => scroll.ViewportHeight;
    private int Hit(Point p, bool nearest = false) => files.Count == 0 ? -1 :
        Rows.Hit(p.X, p.Y + Offset, Cell(level), nearest);

    private readonly DispatcherTimer develop = new() { Interval = TimeSpan.FromMilliseconds(24) };
    internal void Attach(ScrollViewer viewer, int saved)
    {
        develop.Tick += (_,_) => {
            if (!IsVisible || lru.First == null || !Motion.Enabled ||
                Environment.TickCount64 - newestReveal >= 155) develop.Stop();
            InvalidateVisual();
        };
        scroll = viewer;
        Focusable = true;
        FocusVisualStyle = (Style)FindResource("KeyboardCue");
        LostKeyboardFocus += (_, _) => InvalidateVisual();
        level = Math.Clamp(saved, 0, Steps.Length - 1);
        scroll.ScrollChanged += (_, e) =>
        {
            if (e.ViewportWidthChange != 0) Resize();
            InvalidateVisual();
        };
        scroll.PreviewMouseWheel += (_, e) =>
        {
            if (levels.Length == 0) return;
            if (Keyboard.Modifiers.HasFlag(ModifierKeys.Control)) Wheel(e.GetPosition(scroll), e.Delta);
            else if (!zoom)
            {
                // Keep fine touchpad deltas proportional. A wheel notch traverses at most a third of the viewport.
                double step = Math.Min(ViewHeight / 3, Math.Max(96, Cell(level)));
                scroll.ScrollToVerticalOffset(Offset - e.Delta / 120.0 * step);
            }
            e.Handled = true;
        };
        wheelEnd.Tick += (_, _) => { wheelEnd.Stop(); Snap(); };
        Unloaded += (_, _) => ResetGesture();
        IsVisibleChanged += (_, _) => { if (!IsVisible) ResetGesture(); };
    }

    private void Resize()
    {
        double w = scroll.ViewportWidth;
        if (w <= 0 || Math.Abs(width - w) < .01) return;
        ResetGesture();
        int i = width > 1 ? Hit(new(width / 2, ViewHeight / 2), true) : -1;
        double y = i < 0 ? 0 : Rows.Y(i, Cell(level)) + Cell(level) / 2 - Offset;
        width = w;
        if (levels.Length == 0) return;
        Height = Rows.Height(Cell(level));
        if (i >= 0 && Offset > 0) scroll.ScrollToVerticalOffset(Rows.Y(i, Cell(level)) + Cell(level) / 2 - y);
        InvalidateVisual();
    }

    internal void SetPhotos(string[] paths, DateTime[] dates, bool byDate, bool reset)
    {
        ResetGesture();
        int i = reset || width <= 0 || Offset <= 0 ? -1 : Hit(new(width / 2, ViewHeight / 2), true);
        double y = i < 0 ? 0 : Rows.Y(i, Cell(level)) - Offset;
        string? keep = i < 0 ? null : files[i];
        ClearMarks();
        files = paths;
        selected = hover = -1;
        if (reset)
        {
            generation++;
            cache.Clear();
            lru.Clear();
            failed.Clear();
            bytes = 0;
        }
        levels = Steps.Select(n => new PhotoRows(dates, n, byDate, n >= 12)).ToArray();
        width = Math.Max(1, scroll.ViewportWidth);
        Height = Rows.Height(Cell(level));
        if (reset) scroll.ScrollToTop();
        else if (keep != null && paths.Length > 0)
        {
            int found = Array.IndexOf(paths, keep);
            scroll.ScrollToVerticalOffset(Rows.Y(found < 0 ? Math.Min(i, paths.Length - 1) : found, Cell(level)) - y);
        }
        InvalidateVisual();
    }

    private void Begin(Point point)
    {
        if (files.Count == 0 || width <= 0) return;
        if (target >= 0) Finish();
        anchor = Hit(point, true);
        pitch = Cell(level);
        focus = Math.Min(point.Y, Rows.Height(pitch) - Offset);
        fraction = Math.Clamp((Offset + focus - Rows.Y(anchor, pitch)) / pitch, -Rows.Header / pitch, 1);
        zoom = true;
        selected = hover = -1;
    }
    private double Anchored(int l)
    {
        double cell = Cell(l);
        return Math.Clamp(levels[l].Y(anchor, cell) + fraction * cell - focus, 0, Math.Max(0, levels[l].Height(cell) - ViewHeight));
    }
    private void ResetGesture()
    {
        CompositionTarget.Rendering -= Animate;
        wheelEnd.Stop();
        target = -1;
        zoom = false;
        pending.Clear();
        touches.Clear();
        pressed = -1;
    }
    private void Scale(double ratio, double y)
    {
        if (!zoom) return;
        pitch = Math.Clamp(pitch * ratio, Cell(Steps.Length - 1), Cell(0));
        focus = Math.Min(y, Rows.Height(Cell(level)) - Offset);
        InvalidateVisual();
    }
    private void Snap()
    {
        if (!zoom) return;
        int n = 0;
        while (n < Steps.Length - 1 && pitch < Math.Sqrt(Cell(n) * Cell(n + 1))) n++;
        To(n);
    }
    internal void Choose(int n)
    {
        if (files.Count == 0)
        {
            level = n;
            Changed?.Invoke(n);
            return;
        }
        if (!zoom) Begin(new Point(width / 2, Math.Min(ViewHeight, Height) / 2));
        To(n);
    }
    private void To(int n)
    {
        wheelEnd.Stop();
        target = n;
        initial = pitch;
        clock.Restart();
        CompositionTarget.Rendering -= Animate;
        CompositionTarget.Rendering += Animate;
    }
    private void Animate(object? sender, EventArgs args)
    {
        double t = Motion.Enabled ? Math.Min(1, clock.Elapsed.TotalMilliseconds / 175) : 1;
        if (target < 0) return;
        pitch = Cell(target) + (initial - Cell(target)) * Math.Pow(1 - t, 3);
        if (t >= 1) Finish();
        InvalidateVisual();
    }
    private void Finish()
    {
        double landing = Anchored(target);
        int previous = level;
        level = target;
        CompositionTarget.Rendering -= Animate;
        target = -1;
        zoom = false;
        Height = Rows.Height(Cell(level));
        scroll.ScrollToVerticalOffset(landing);
        if (previous != level) Changed?.Invoke(level);
    }

    internal void Wheel(Point point, int delta)
    {
        if (files.Count == 0 || width <= 1) return;
        if (!zoom) Begin(point);
        // Fine touchpad deltas accumulate. One mouse notch moves approximately one stop.
        if (target >= 0) { CompositionTarget.Rendering -= Animate; target = -1; }
        Scale(Math.Pow(1.55, delta / 120.0), point.Y);
        wheelEnd.Stop();
        wheelEnd.Start();
    }

    private readonly Dictionary<int, Point> touches = [];
    private int pressed = -1;
    private readonly SortedSet<int> marked = new();
    internal Action<int>? Marked;
    private long markedAt;
    private int newest = -1;
    internal void ClearMarks()
    {
        if (marked.Count == 0) return;
        marked.Clear();
        Marked?.Invoke(0);
        InvalidateVisual();
    }
    private void Mark(int i)
    {
        if (!marked.Add(i)) marked.Remove(i);
        newest = i;
        markedAt = Environment.TickCount64;
        if (Motion.Enabled) {
            newestReveal = markedAt;
            develop.Start();
        }
        Marked?.Invoke(marked.Count);
        InvalidateVisual();
    }
    private void DragCopies()
    {
        int start = pressed;
        pressed = -1;
        var entries = marked.Contains(start) ? marked.Select(n=>files[n]).ToArray() : [files[start]];
        var payload = new DataObject(DataFormats.FileDrop, entries);
        var stack = new StackPanel { Orientation=Orientation.Horizontal };
        foreach (string path in entries.Take(3))
            if (cache.TryGetValue(path, out var item))
                stack.Children.Add(new Border {
                    Width=56, Height=52, Background=item.Value.Brush, CornerRadius=new CornerRadius(6),
                    Margin=new Thickness(stack.Children.Count==0 ? 0 : -27,4,4,4)
                });
        var preview = new System.Windows.Controls.Primitives.Popup {
            PlacementTarget=scroll, Placement=System.Windows.Controls.Primitives.PlacementMode.Relative,
            IsHitTestVisible=false, AllowsTransparency=true, Child=stack
        };
        void Follow(object sender, GiveFeedbackEventArgs e)
        {
            Point p = Mouse.GetPosition(scroll);
            preview.HorizontalOffset = p.X+14;
            preview.VerticalOffset = p.Y+16;
        }
        try {
            GiveFeedback += Follow;
            preview.HorizontalOffset=down.X+14;
            preview.VerticalOffset=down.Y+16;
            preview.IsOpen = true;
            DragDrop.DoDragDrop(this,payload,DragDropEffects.Copy);
        }
        finally { GiveFeedback -= Follow; preview.IsOpen=false; }
    }
    private Point down;
    private bool pinched;
    private double span;

    protected override void OnTouchDown(TouchEventArgs e)
    {
        e.Handled = true;
        Focus();
        var p = e.GetTouchPoint(scroll).Position;
        if (touches.Count == 0)
        {
            if (zoom) { Snap(); Finish(); }
            pressed = Hit(p);
            down = p;
            pinched = false;
        }
        touches[e.TouchDevice.Id] = p;
        CaptureTouch(e.TouchDevice);
        if (touches.Count == 2)
        {
            pressed = -1;
            pinched = true;
            var a = touches.Values.First();
            span = Math.Max(1, (p - a).Length);
            Begin(new Point((p.X + a.X) / 2, (p.Y + a.Y) / 2));
        }
    }
    protected override void OnTouchMove(TouchEventArgs e)
    {
        e.Handled = true;
        int id = e.TouchDevice.Id;
        if (!touches.TryGetValue(id, out var last)) return;
        var p = e.GetTouchPoint(scroll).Position;
        touches[id] = p;
        if (touches.Count == 2)
        {
            var other = touches.First(t => t.Key != id).Value;
            double distance = Math.Max(1, (p - other).Length);
            Scale(distance / span, (p.Y + other.Y) / 2);
            span = distance;
        }
        else if (!pinched && (p - down).Length > 5)
        {
            pressed = -1;
            scroll.ScrollToVerticalOffset(Offset + last.Y - p.Y);
        }
    }
    protected override void OnTouchUp(TouchEventArgs e)
    {
        e.Handled = true;
        int i = pressed;
        var p = e.GetTouchPoint(scroll).Position;
        ReleaseTouchCapture(e.TouchDevice);
        if (!pinched && i >= 0 && i == Hit(p) && (p - down).Length <= 5) Open?.Invoke(i);
    }
    protected override void OnLostTouchCapture(TouchEventArgs e)
    {
        if (touches.Remove(e.TouchDevice.Id) && touches.Count < 2 && zoom && target < 0) Snap();
        pressed = -1;
    }
    protected override void OnMouseDown(MouseButtonEventArgs e)
    {
        if (zoom || touches.Count > 0) return;
        Focus();
        down = e.GetPosition(scroll);
        pressed = Hit(down);
    }
    protected override void OnMouseUp(MouseButtonEventArgs e)
    {
        var p = e.GetPosition(scroll);
        int i = pressed;
        pressed = -1;
        if (zoom || i < 0 || Hit(p) != i || (p - down).Length > 5) return;
        if (e.ChangedButton == MouseButton.Left) {
            if (Keyboard.Modifiers.HasFlag(ModifierKeys.Control) || marked.Count>0) Mark(i);
            else Open?.Invoke(i);
        }
        else if (e.ChangedButton == MouseButton.Right) Menu?.Invoke(i);
        e.Handled = true;
    }
    protected override void OnMouseMove(MouseEventArgs e)
    {
        int i = Hit(e.GetPosition(scroll));
        if (!zoom && touches.Count==0 && pressed>=0 && pressed<files.Count &&
            e.LeftButton == MouseButtonState.Pressed && (e.GetPosition(scroll)-down).Length > 7) {
            DragCopies();
            return;
        }
        if (i != hover) { hover = i; InvalidateVisual(); }
        Cursor = i < 0 ? Cursors.Arrow : Cursors.Hand;
        ToolTip = i < 0 ? null : files[i];
    }
    protected override void OnMouseLeave(MouseEventArgs e)
    {
        base.OnMouseLeave(e);
        hover = -1;
        InvalidateVisual();
    }

    protected override void OnKeyDown(KeyEventArgs e)
    {
        if (files.Count == 0 || zoom) return;
        if (selected < 0) selected = Hit(new(0, 0), true);
        switch (e.Key)
        {
            case Key.Escape: ClearMarks(); break;
            case Key.Space: if (selected>=0) Mark(selected); break;
            case Key.Left: selected--; break;
            case Key.Right: selected++; break;
            case Key.Up: selected -= Rows.Columns; break;
            case Key.Down: selected += Rows.Columns; break;
            case Key.Enter: Open?.Invoke(selected); break;
            case Key.Apps: Menu?.Invoke(selected); break;
            case Key.Add: case Key.OemPlus: Choose(Math.Max(level - 1, 0)); break;
            case Key.Subtract: case Key.OemMinus: Choose(Math.Min(level + 1, Steps.Length - 1)); break;
            default: return;
        }
        selected = Math.Clamp(selected, 0, files.Count - 1);
        double y = Rows.Y(selected, Cell(level));
        if (y < Offset || y + Cell(level) > Offset + ViewHeight) scroll.ScrollToVerticalOffset(y);
        e.Handled = true;
        InvalidateVisual();
    }

    protected override void OnRender(DrawingContext dc)
    {
        // Only queue the current viewport. Rebuild on scroll so stale decodes cannot build up.
        pending.Clear();
        if (files.Count == 0 || width <= 1 || ViewHeight <= 0) return;
        dc.PushTransform(new TranslateTransform(0, Offset));
        dc.DrawRectangle(Brushes.Transparent, null, new Rect(0, 0, width, ViewHeight));
        if (!zoom) Paint(dc, Rows, Cell(level), 0, Offset, 1);
        else
        {
            int l = 0;
            while (l < Steps.Length - 2 && pitch < Cell(l + 1)) l++;
            PhotoRows a = levels[l], b = levels[l + 1];
            double t = Math.Clamp((Cell(l) - pitch) / (Cell(l) - Cell(l + 1)), 0, 1);
            double ax = a.Column(anchor) + .5, bx = b.Column(anchor) + .5;
            double x = ax * Cell(l) * (1 - t) + bx * Cell(l + 1) * t;
            double y = (a.Y(anchor, Cell(l)) - Anchored(l)) * (1 - t) + (b.Y(anchor, Cell(l + 1)) - Anchored(l + 1)) * t;
            double mix = Math.Clamp((t - .28) / .44, 0, 1);
            if (mix > 0) Paint(dc, b, pitch, x - bx * pitch, b.Y(anchor, pitch) - y, Math.Min(1, 2 * mix));
            if (mix < 1) Paint(dc, a, pitch, x - ax * pitch, a.Y(anchor, pitch) - y, 1 - mix);
        }
        dc.Pop();
        FillWorkers();
    }

    private void FillWorkers()
    {
        while (busy.Count < 3 && pending.TryDequeue(out var job))
            Request(job.Path, job.Edge);
    }

    private void Paint(DrawingContext dc, PhotoRows map, double size, double left, double offset, double opacity)
    {
        var tint = (Brush)FindResource("Tint");
        var ink = (Brush)FindResource("Ink");
        var dpi = VisualTreeHelper.GetDpi(this);
        double scale = Math.Min(dpi.PixelsPerDip * 1.12, Math.Sqrt(Budget / (width * (ViewHeight + size * 2) * 8)));
        int edge = Math.Clamp((int)Math.Ceiling(size * scale / 32) * 32, 64, 1600);
        if (opacity < 1) dc.PushOpacity(opacity);
        for (int g = map.Find(offset, size); g < map.Groups.Count; g++)
        {
            double top = map.Top(g, size) - offset;
            if (top >= ViewHeight) break;
            var group = map.Groups[g];
            if (map.Header > 0 && top + map.Header > 0)
            {
                var title = new FormattedText(group.Title, CultureInfo.CurrentCulture, FlowDirection.LeftToRight,
                    new Typeface((FontFamily)FindResource("TitleFace"), FontStyles.Normal, FontWeights.Normal, FontStretches.Normal),
                    map.Header > 35 ? 17 : 15, ink, dpi.PixelsPerDip);
                dc.DrawText(title, new Point(2, top + (map.Header - title.Height) / 2));
            }
            top += map.Header;
            int begin = group.First + Math.Max(0, (int)(-top / size)) * map.Columns;
            int end = Math.Min(map.End(g), group.First + Math.Max(0, (int)Math.Ceiling((ViewHeight - top) / size)) * map.Columns);
            for (int i = begin; i < end; i++)
            {
                double x = left + (i - group.First) % map.Columns * size;
                if (x + size <= 0 || x >= width) continue;
                double y = top + (i - group.First) / map.Columns * size;
                var rect = new Rect(Math.Round(x), Math.Round(y), Math.Max(1, Math.Round(x + size) - Math.Round(x) - 2),
                    Math.Max(1, Math.Round(y + size) - Math.Round(y) - 2));
                string path = files[i];
                cache.TryGetValue(path, out var node);
                if (node != null) { lru.Remove(node); lru.AddFirst(node); }
                bool check = marked.Contains(i);
                if (check) {
                    dc.DrawRoundedRectangle(tint,null,rect,5,5);
                    rect.Inflate(-size*.045,-size*.045);
                }
                bool over = i == hover && !zoom && Motion.Enabled;
                long age = Environment.TickCount64 - (node?.Value.Loaded ?? 0);
                bool developing = node?.Value.Loaded > 0 && age < 155 && !zoom;
                if (developing) dc.PushOpacity(.68+.32*age/155);
                if (over)
                {
                    dc.PushClip(new RectangleGeometry(rect,5,5));
                    rect.Inflate(rect.Width*.02,rect.Height*.02);
                }
                dc.DrawRectangle(node?.Value.Brush ?? tint, null, rect);
                if (over) { dc.Pop(); rect.Inflate(-rect.Width/52,-rect.Height/52); }
                if (developing) dc.Pop();
                if (check) {
                    double r = Math.Min(11,size*.16);
                    var center = new Point(rect.Right-1.25*r,rect.Top+1.25*r);
                    dc.DrawEllipse(Brushes.SeaGreen,null,center,r,r);
                    double f = i==newest && Motion.Enabled ? Math.Clamp((Environment.TickCount64-markedAt)/140d,0,1) : 1;
                    var pen = new Pen(Brushes.White,.2*r);
                    var a = center + new Vector(-r*.49,0);
                    var b = center + new Vector(-r*.13,r*.35);
                    var c = center + new Vector(r*.55,-r*.4);
                    dc.DrawLine(pen,a,a+(b-a)*Math.Min(1,f*3));
                    if (f>1d/3) dc.DrawLine(pen,b,b+(c-b)*((3*f-1)/2));
                }
                if (i == selected && IsKeyboardFocused && !zoom)
                {
                    var cue = new Rect(rect.Left + rect.Width * .36, rect.Bottom - 10, rect.Width * .28, 5);
                    dc.DrawRoundedRectangle(Brushes.Black, null, cue, 3, 3);
                    cue.Offset(0, -2);
                    dc.DrawRoundedRectangle(Brushes.White, null, cue, 3, 3);
                }
                if (node == null || (!zoom && (node.Value.Edge < edge || node.Value.Edge > edge * 1.3 && bytes > Budget * .8)))
                    pending.Enqueue((path, zoom ? Math.Min(192, edge) : edge));
            }
        }
        if (opacity < 1) dc.Pop();
    }

    private async void Request(string path, int edge)
    {
        if (busy.Count >= 3 || failed.Contains(path) || !busy.Add(path)) return;
        int ticket = generation;
        try
        {
            var image = await Task.Run(() => PhotoLibrary.LoadPreview(path, edge));
            if (ticket != generation) return;
            var brush = new ImageBrush(image) { Stretch = Stretch.UniformToFill };
            brush.Freeze();
            if (cache.Remove(path, out var old)) { lru.Remove(old); bytes -= old.Value.Bytes; }
            long cost = (long)image.PixelWidth * image.PixelHeight * Math.Max(4, (image.Format.BitsPerPixel + 7) / 8);
            bool first = !zoom && Motion.Enabled && revealed.Count < 4096 && revealed.Add(path);
            cache[path] = lru.AddFirst(new Preview(path, brush, edge, cost, first ? Environment.TickCount64 : 0));
            if (first) newestReveal = Environment.TickCount64;
            if (first && !develop.IsEnabled) develop.Start();
            bytes += cost;
            while (bytes > Budget && lru.Last is { } tail)
            {
                bytes -= tail.Value.Bytes;
                cache.Remove(tail.Value.Path);
                lru.RemoveLast();
            }
        }
        catch (Exception) { if (ticket == generation) failed.Add(path); }
        finally
        {
            busy.Remove(path);
            if (IsVisible)
            {
                FillWorkers();
                InvalidateVisual();
            }
        }
    }
}
