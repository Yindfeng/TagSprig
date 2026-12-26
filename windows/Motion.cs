using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Media;
using System.Windows.Media.Animation;

namespace TagSprig;

internal static class Motion
{
    internal static bool Enabled => SystemParameters.ClientAreaAnimation && !SystemParameters.HighContrast;
    internal static DoubleAnimation Curve(double from, double to, int ms) =>
        new(from, to, TimeSpan.FromMilliseconds(ms)) {
            FillBehavior = FillBehavior.Stop, EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut }
        };

    internal static void Initialize()
    {
        EventManager.RegisterClassHandler(typeof(Window), FrameworkElement.LoadedEvent,
            new RoutedEventHandler((sender, _) => {
                if (((Window)sender).Content is FrameworkElement content) Fade(content);
            }));
        EventManager.RegisterClassHandler(typeof(ContextMenu), ContextMenu.OpenedEvent,
            new RoutedEventHandler((sender, _) => {
                var menu = (ContextMenu)sender;
                Fade(menu);
                if (!Enabled) return;
                var scale = new ScaleTransform();
                menu.RenderTransformOrigin = new Point(.22,.05);
                menu.RenderTransform = scale;
                scale.BeginAnimation(ScaleTransform.ScaleXProperty,Curve(.96,1,155));
                scale.BeginAnimation(ScaleTransform.ScaleYProperty,Curve(.92,1,155));
            }));
        // Keep hit geometry and base brushes intact, including image buttons and destructive actions.
        foreach (var type in new[] { typeof(Button), typeof(CheckBox), typeof(TextBox), typeof(ComboBox), typeof(ComboBoxItem) })
        {
            EventManager.RegisterClassHandler(type, UIElement.MouseEnterEvent, new System.Windows.Input.MouseEventHandler(Hover));
            EventManager.RegisterClassHandler(type, UIElement.MouseLeaveEvent, new System.Windows.Input.MouseEventHandler(Hover));
        }
        EventManager.RegisterClassHandler(typeof(MenuItem), UIElement.MouseEnterEvent,
            new System.Windows.Input.MouseEventHandler(MenuHover));
        EventManager.RegisterClassHandler(typeof(MenuItem), UIElement.MouseLeaveEvent,
            new System.Windows.Input.MouseEventHandler(MenuHover));
        void Refresh() => Application.Current.Resources["FlyMotion"] = Enabled ? PopupAnimation.Fade : PopupAnimation.None;
        Refresh();
        SystemParameters.StaticPropertyChanged += (_,_) => Refresh();
        EventManager.RegisterClassHandler(typeof(ButtonBase), UIElement.PreviewMouseLeftButtonDownEvent,
            new System.Windows.Input.MouseButtonEventHandler((sender, _) => {
                if (sender is ButtonBase b && Enabled && b.Template?.FindName("Box", b) is FrameworkElement border) {
                    var offset = new TranslateTransform();
                    border.RenderTransform = offset;
                    offset.BeginAnimation(TranslateTransform.YProperty, Curve(1.8, 0, 140));
                }
            }));
        EventManager.RegisterClassHandler(typeof(TextBox), UIElement.GotKeyboardFocusEvent,
            new System.Windows.Input.KeyboardFocusChangedEventHandler((sender, _) => {
                if (sender is TextBox input && input.Template?.FindName("Field", input) is Border box)
                    Fade(box);
            }));
    }

    private static void MenuHover(object sender, System.Windows.Input.MouseEventArgs args)
    {
        if (!Enabled || sender is not MenuItem item || !item.IsEnabled || item.IsSubmenuOpen ||
            item.Template?.FindName("Fill", item) is not Border fill) return;
        // IsHighlighted owns the resting state, including keyboard selection.
        bool entering = args.RoutedEvent == UIElement.MouseEnterEvent;
        fill.BeginAnimation(UIElement.OpacityProperty, entering ? Curve(0,1,115) : Curve(1,0,145));
    }

    private static void Hover(object sender, System.Windows.Input.MouseEventArgs args)
    {
        if (sender is not Control control || control.Template?.FindName("Wash", control) is not Border layer) return;
        double from = layer.Opacity;
        double to = control.IsEnabled && control.IsMouseOver ? .085 : 0;
        layer.Opacity = to;
        layer.BeginAnimation(UIElement.OpacityProperty, Enabled ? Curve(from, to, to == 0 ? 170 : 125) : null);
    }

    internal static void Fade(UIElement element)
    {
        element.BeginAnimation(UIElement.OpacityProperty, Enabled ? Curve(.68, 1, 210) : null);
    }

    internal static void Turn(FrameworkElement target, double angle)
    {
        if (!Enabled) return;
        var turn = new RotateTransform();
        target.RenderTransformOrigin = new Point(.5,.5);
        target.RenderTransform = turn;
        turn.BeginAnimation(RotateTransform.AngleProperty, Curve(angle, 0, 330));
    }

    internal static void Slide(FrameworkElement target, double distance)
    {
        Fade(target);
        if (!Enabled) return;
        var shift = new TranslateTransform();
        target.RenderTransform = shift;
        shift.BeginAnimation(TranslateTransform.XProperty, Curve(distance,0,280));
    }

    internal static void From(FrameworkElement origin, FrameworkElement target)
    {
        if (!Enabled || !origin.IsVisible || target.ActualWidth <= 0 || target.ActualHeight <= 0) return;
        Point from = target.PointFromScreen(origin.PointToScreen(new Point(origin.ActualWidth/2, origin.ActualHeight/2)));
        var scale = new ScaleTransform();
        var move = new TranslateTransform();
        target.RenderTransformOrigin = new Point(.5,.5);
        target.RenderTransform = new TransformGroup { Children = {scale, move} };
        double k = Math.Min(1, Math.Min(origin.ActualWidth/target.ActualWidth,origin.ActualHeight/target.ActualHeight));
        scale.BeginAnimation(ScaleTransform.ScaleXProperty, Curve(k,1,310));
        scale.BeginAnimation(ScaleTransform.ScaleYProperty, Curve(k,1,310));
        move.BeginAnimation(TranslateTransform.XProperty, Curve(from.X-target.ActualWidth*.5,0,310));
        move.BeginAnimation(TranslateTransform.YProperty, Curve(from.Y-target.ActualHeight*.5,0,310));
    }
}

// A short, local animation clock. No permanent CompositionTarget.Rendering subscriptions.
public abstract class Vignette : FrameworkElement
{
    protected static readonly DependencyProperty FrameProperty = DependencyProperty.Register(
        "Frame", typeof(double), typeof(Vignette), new FrameworkPropertyMetadata(1d, FrameworkPropertyMetadataOptions.AffectsRender));
    protected double Frame => (double)GetValue(FrameProperty);
    protected static double Ease(double t) { t = Math.Clamp(t,0,1); return t*t*(3-2*t); }
    protected static SolidColorBrush ColorOf(string hex) {
        var brush = new SolidColorBrush((Color)ColorConverter.ConvertFromString(hex));
        brush.Freeze();
        return brush;
    }

    protected void Play(double from, double to, int ms, Action? done = null)
    {
        var animation = new DoubleAnimation(from,to,TimeSpan.FromMilliseconds(ms));
        animation.Completed += (_,_) => {
            SetValue(FrameProperty,to);
            BeginAnimation(FrameProperty,null);
            done?.Invoke();
        };
        BeginAnimation(FrameProperty,animation);
    }
}

public sealed class Aperture : Vignette
{
    private static readonly Brush[] palette = Array.ConvertAll(
        new[]{"#FFF4DD","#DC7A25","#E1CEB0","#EEE1CB","#C6B9A1","#26302E","#FFDC95","#606961","#4F5956","#303635"}, ColorOf);
    internal bool Night;
    private bool closing;

    internal void Switch(Action change)
    {
        if (closing) return;
        if (!Motion.Enabled) { BeginAnimation(FrameProperty,null); SetValue(FrameProperty,1d); change(); return; }
        closing = true;
        Play(0,.45,270,() => {
            closing = false;
            change();
            Play(.45,1,330);
        });
    }

    protected override void OnRender(DrawingContext dc)
    {
        int i = Night ? 5 : 0;
        double t = Frame*600, q = Ease((t-80)/160) - Ease((t-300)/200);
        dc.PushTransform(new TranslateTransform(ActualWidth/2, ActualHeight/2+Ease(t/80)-Ease((t-80)/100)));
        dc.PushClip(new EllipseGeometry(new Point(),16,16));
        dc.DrawEllipse(palette[i],null,new Point(),16,16);
        var leaf = new StreamGeometry();
        using (var path = leaf.Open()) {
            path.BeginFigure(new Point(11*(1-q),0),true,true);
            path.QuadraticBezierTo(new Point(11,6),new Point(3,20),true,true);
            path.LineTo(new Point(20,15),true,true);
            path.LineTo(new Point(19,-9),true,true);
        }
        var edge = new Pen(palette[i+4],.55);
        for (int j=0;j<6;j++) {
            dc.PushTransform(new RotateTransform(j*60+38*q));
            dc.DrawGeometry(palette[i+2+j%2],edge,leaf);
            dc.Pop();
        }
        dc.PushTransform(new ScaleTransform(1-q,1-q));
        dc.DrawEllipse(palette[i],null,new Point(),11,11);
        if (Night) {
            dc.DrawEllipse(palette[i+1],null,new Point(-1,0),6.8,6.8);
            dc.DrawEllipse(palette[i],null,new Point(2,-2.5),6.5,6.5);
            for (int j=0;j<3;j++) {
                double r = t<270 ? 1-Ease(t/80) : Ease((t-490-j*18)/70);
                var pt = new Point(j==2 ? -6 : 5+j*2, j==0 ? 2 : -5);
                dc.DrawEllipse(palette[i+1],null,pt,r*.52,r*1.55);
                dc.DrawEllipse(palette[i+1],null,pt,r*1.55,r*.52);
            }
        } else {
            dc.DrawEllipse(palette[1],null,new Point(),4.5,4.5);
            for(int j=0;j<8;j++) {
                dc.PushTransform(new RotateTransform(45*j));
                dc.DrawLine(new Pen(palette[1],1.5),new Point(6.5,0),new Point(9-q*2,0));
                dc.Pop();
            }
        }
        dc.Pop(); dc.Pop(); dc.Pop();
    }
}

public sealed class Robin : Vignette
{
    private static readonly Brush Wood = ColorOf("#90684E"), Leaf = ColorOf("#739473"),
        Cream = ColorOf("#F2D7A8"), Chest = ColorOf("#DC8953"), Wing = ColorOf("#846451");
    internal int Pose;
    public Robin()
    {
        Loaded += (_,_) => { if (Focusable) Replay(); };
        MouseLeftButtonUp += (_,_) => { if (Focusable) Replay(); };
        KeyDown += (_,e) => { if (e.Key is System.Windows.Input.Key.Space or System.Windows.Input.Key.Enter) Replay(); };
    }
    private void Replay() { if (Motion.Enabled) Play(0,1,650); }
    protected override void OnRender(DrawingContext d)
    {
        double s = Math.Min(ActualWidth,ActualHeight)/100, lift=Math.Sin(Math.PI*Frame);
        d.PushTransform(new TranslateTransform(ActualWidth/2,ActualHeight/2));
        d.PushTransform(new ScaleTransform(s,s));
        var branch = new Pen(Wood,3);
        d.DrawLine(branch,new Point(-40,36),new Point(41,31));
        d.DrawLine(branch,new Point(-6,26),new Point(-6,34));
        d.DrawLine(branch,new Point(9,26),new Point(11,32));
        d.DrawEllipse(Leaf,null,new Point(32,26),8,3.5);
        d.PushTransform(new RotateTransform(-6*lift, -25,0));
        d.DrawLine(new Pen(Wing,8),new Point(-12,5),new Point(-39,27));
        d.DrawEllipse(Wood,null,new Point(0,1),28,28);
        d.DrawEllipse(Cream,null,new Point(4,5),24,24);
        d.PushTransform(new RotateTransform(Pose*5,7,-17));
        d.DrawEllipse(Wing,null,new Point(6,-18),22,22);
        d.DrawLine(new Pen(Wing,6),new Point(21,-19),new Point(32,-20));
        d.DrawEllipse(Chest,null,new Point(11,-14),18,18);
        d.DrawEllipse(Brushes.Black,null,new Point(15,-22),2.6,2.8*Math.Clamp(Math.Abs(Frame-.4)*13,.14,1));
        d.Pop();
        d.PushTransform(new RotateTransform(34+36*Math.Max(0,Math.Sin(Math.PI*(Frame-.44)/.56)),-12,-6));
        d.DrawEllipse(Wing,null,new Point(-12,4),11,17);
        d.DrawLine(new Pen(Cream,1),new Point(-17,0),new Point(-15,13));
        d.DrawLine(new Pen(Cream,1),new Point(-12,0),new Point(-10,11));
        d.Pop(); d.Pop(); d.Pop(); d.Pop();
    }
}
