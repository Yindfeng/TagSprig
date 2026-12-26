using System;
using System.Diagnostics;
using System.IO;
using System.Reflection;
using System.Windows;
using System.Windows.Controls;

namespace TagSprig;

internal sealed partial class MainWindow
{
    private void MoreMenu(object sender, RoutedEventArgs e)
    {
        var menu = MenuFor((Button)sender);
        Option(menu, "关于应用", () => new AboutWindow(this, BrandIcon.Source).ShowDialog());
        menu.IsOpen = true;
    }
}

internal sealed partial class AboutWindow : Window
{
    internal const string Email = "yf0204ind@gmail.com";
    private static readonly string Version = typeof(AboutWindow).Assembly
        .GetCustomAttribute<AssemblyInformationalVersionAttribute>()?.InformationalVersion.Split('+')[0]
        ?? typeof(AboutWindow).Assembly.GetName().Version!.ToString(2);

    internal AboutWindow(Window owner, System.Windows.Media.ImageSource bird)
    {
        InitializeComponent();
        Owner = owner;
        Bird.Source = bird;
        VersionLabel.Text = "版本 " + Version;
        EmailButton.Content = Email;
    }

    private void CopyEmail(object sender, RoutedEventArgs e)
    {
        try { Clipboard.SetText(Email); Status.Text = "邮箱已复制"; }
        catch (System.Runtime.InteropServices.COMException) { Status.Text = "剪贴板正忙，请重试"; }
    }

    internal static string Mail()
    {
        string subject = "[TagSprig 拾序反馈] Windows - " + Version;
        string body = "问题描述：\r\n\r\n复现步骤：\r\n\r\n期望效果：\r\n\r\n其他建议：\r\n\r\n────────────────\r\n应用版本："
            + Version + "\r\n操作系统：Windows\r\n系统版本：" + Environment.OSVersion.Version;
        return "mailto:" + Email + "?subject=" + Uri.EscapeDataString(subject) + "&body=" + Uri.EscapeDataString(body);
    }

    private async void Feedback(object sender, RoutedEventArgs e)
    {
        const string fallback = "无法打开邮件应用，请点击邮箱复制地址。";
        try
        {
            var uri = new Uri(Mail());
            var status = await Windows.System.Launcher.QueryUriSupportAsync(uri, Windows.System.LaunchQuerySupportType.Uri);
            if (status == Windows.System.LaunchQuerySupportStatus.Available) Launch(uri.AbsoluteUri, fallback);
            else Status.Text = fallback;
        }
        catch (Exception) { Status.Text = fallback; }
    }
    private void Project(object sender, RoutedEventArgs e) => Launch("https://github.com/Yindfeng/TagSprig", "未能打开浏览器。");
    private void Notices(object sender, RoutedEventArgs e)
    {
        string directory = Path.Combine(AppContext.BaseDirectory, "Notices");
        if (Directory.Exists(directory)) Launch(directory, "无法打开声明目录。");
        else Status.Text = "未找到随包声明。";
    }

    private void Launch(string target, string error)
    {
        Status.Text = "";
        try { Process.Start(new ProcessStartInfo(target) { UseShellExecute = true }); }
        catch (Exception) { Status.Text = error; }
    }
}
