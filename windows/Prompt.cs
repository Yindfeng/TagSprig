using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Shell;

namespace TagSprig;

// Keep the existing modal return values. No file, deletion or pairing work is performed here.
internal static class Prompt
{
    internal static void Frame(Window window)
    {
        if (window.Content is not UIElement content) return;
        window.Content = null;
        window.WindowStyle = WindowStyle.None;
        WindowChrome.SetWindowChrome(window,new WindowChrome {
            CaptionHeight=38, ResizeBorderThickness=new Thickness(5), GlassFrameThickness=new Thickness(0),
            UseAeroCaptionButtons=false
        });
        var panel = new DockPanel();
        var header = new DockPanel { Height=40, Margin=new Thickness(16,4,6,0) };
        var close = new Button { Content="×", ToolTip="关闭", Style=(Style)window.FindResource("Action"),
            FontSize=20, Width=38, Height=34, Padding=new Thickness(0) };
        System.Windows.Automation.AutomationProperties.SetName(close, "关闭");
        WindowChrome.SetIsHitTestVisibleInChrome(close,true);
        close.Click += (_,_) => window.Close();
        DockPanel.SetDock(close,Dock.Right);
        header.Children.Add(close);
        var title = new TextBlock { Text=window.Title, VerticalAlignment=VerticalAlignment.Center,
            FontSize=13, TextTrimming=TextTrimming.CharacterEllipsis };
        title.SetResourceReference(TextBlock.ForegroundProperty,"Muted");
        header.Children.Add(title);
        DockPanel.SetDock(header,Dock.Top);
        panel.Children.Add(header);
        panel.Children.Add(content);
        window.Content = panel;
        window.KeyDown += (_,e) => {
            if (!e.Handled && e.Key==System.Windows.Input.Key.Escape) { e.Handled=true; window.Close(); }
        };
    }

    internal static MessageBoxResult Show(Window owner, string message, string title,
        MessageBoxButton buttons, MessageBoxImage image = MessageBoxImage.None,
        MessageBoxResult defaultResult = MessageBoxResult.Cancel)
    {
        bool confirm = buttons != MessageBoxButton.OK;
        bool danger = confirm && (message.Contains("移除") || message.Contains("移入") ||
            message.Contains("删除") || message.Contains("解除"));
        string action = !confirm ? "知道了" : danger ?
            message.Contains("移入") ? "移入回收" : message.Contains("解除") ? "解除配对" :
            message.Contains("删除") ? "删除" : "移除" : "确认";
        var text = new TextBlock { Text=message, LineHeight=24, TextWrapping=TextWrapping.Wrap };
        if (Present(owner,title,text,action,danger))
            return buttons == MessageBoxButton.YesNo ? MessageBoxResult.Yes : MessageBoxResult.OK;
        return buttons == MessageBoxButton.YesNo ? MessageBoxResult.No : MessageBoxResult.Cancel;
    }

    // The body may be text, an editor or a selection panel. Only return acceptance to the owner.
    internal static bool Present(Window owner, string title, FrameworkElement body, string action, bool danger)
    {
        var window = new Window {
            Owner=owner, Title=title, ShowInTaskbar=false, SizeToContent=SizeToContent.Height,
            Width=Math.Min(456, SystemParameters.WorkArea.Width-30), MinWidth=300,
            MaxHeight=Math.Max(230,Math.Min(owner.ActualHeight, SystemParameters.WorkArea.Height)-40),
            WindowStyle=WindowStyle.None, AllowsTransparency=true, Background=Brushes.Transparent,
            WindowStartupLocation=WindowStartupLocation.CenterOwner, FontSize=14, FontFamily=owner.FontFamily
        };
        WindowChrome.SetWindowChrome(window,new WindowChrome {
            CaptionHeight=46, ResizeBorderThickness=new Thickness(6), GlassFrameThickness=new Thickness(0)
        });
        window.SetResourceReference(Control.ForegroundProperty,"Ink");
        var area = new DockPanel { Margin=new Thickness(18) };
        var actions = new StackPanel { Orientation=Orientation.Horizontal, HorizontalAlignment=HorizontalAlignment.Right,
            Margin=new Thickness(0,22,0,0) };
        var ok = new Button { Content=action, MinWidth=86, Style=(Style)owner.FindResource("Primary") };
        var cancel = new Button { Content="取消", IsCancel=true, MinWidth=76, Style=(Style)owner.FindResource("Action"),
            Margin=new Thickness(0,0,10,0) };
        if (danger) ok.SetResourceReference(Control.BackgroundProperty,"Danger");
        if (action!="知道了") actions.Children.Add(cancel);
        else { ok.IsDefault=true; ok.IsCancel=true; }
        ok.Click += (_,_) => window.DialogResult=true;
        actions.Children.Add(ok);
        DockPanel.SetDock(actions,Dock.Bottom);
        area.Children.Add(actions);
        var heading = new TextBlock { Text=title, FontSize=21, TextWrapping=TextWrapping.Wrap,
            FontFamily=(FontFamily)owner.FindResource("TitleFace"), Margin=new Thickness(0,0,0,14) };
        DockPanel.SetDock(heading,Dock.Top);
        area.Children.Add(heading);
        area.Children.Add(new ScrollViewer { Content=body, VerticalScrollBarVisibility=ScrollBarVisibility.Auto });
        var card = new Border { Style=(Style)owner.FindResource("Flyout"), Child=area };
        window.Content = card;
        window.ContentRendered += (_,_) => {
            if (cancel.IsVisible) cancel.Focus(); else ok.Focus();
        };
        return window.ShowDialog()==true;
    }
}