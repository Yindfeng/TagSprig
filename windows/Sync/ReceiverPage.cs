using System;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Net.NetworkInformation;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using Microsoft.Win32;

namespace TagSprig;

internal sealed partial class MainWindow
{
    private PhotoReceiver? receiver;
    private string receiveStatus = "";
    private bool newReceipt;
    private string SyncData => Path.Combine(data, "Sync");
    private bool Paired => File.Exists(Path.Combine(SyncData, "phone.trust"));
    private int listenerId;

    private void StopReceiver()
    {
        listenerId++;
        if (enhancements != null) enhancements.Share = false;
        receiver?.Dispose();
        receiver = null;
    }

    private void ResumeReceiver()
    {
        if (state.ReceivePhone && Paired && state.Inbox.Length > 0) StartReceiver();
    }

    private void StartReceiver()
    {
        StopReceiver();
        int id = listenerId;
        try
        {
            receiver = new PhotoReceiver(SyncData, state.Inbox, message => Dispatcher.InvokeAsync(() =>
            {
                if (closed || id != listenerId) return;
                receiveStatus = message;
                newReceipt = page == Page.Sync && message.StartsWith("已收到", StringComparison.Ordinal);
                if (page == Page.Sync) Navigate(Page.Sync);
            }), code => Dispatcher.InvokeAsync(() =>
            {
                if (closed || id != listenerId) return false;
                return Prompt.Show(this, $"手机上显示的号码也是 {code[..5]}  {code[5..]} 吗？\n\n仅在你刚刚发起配对且两端号码完全一致时允许。", "允许这台手机发送照片？",
                    MessageBoxButton.YesNo, MessageBoxImage.Question, MessageBoxResult.No) == MessageBoxResult.Yes;
            }).Task, modelSource: part => enhancements?.OpenPart(part));
            receiver.Start();
            if (!receiver.Paired) receiver.AllowPairing();
            receiveStatus = receiver.Paired ? "等待手机发送照片" : "请在 3 分钟内用手机连接并核对号码";
            state.ReceivePhone = true;
            if (!Save()) StopReceiver();
        }
        catch (Exception e)
        {
            StopReceiver();
            receiveStatus = "启动失败，请检查端口或本机证书。" + e.Message;
        }
    }

    private void ShowReceiver()
    {
        TextBlock Line(string text, double size = 14, bool strong = false) => SetBrush(new TextBlock
        {
            Text = text, TextWrapping = TextWrapping.Wrap, FontSize = size,
            Margin = new Thickness(0, 0, 0, 12), FontWeight = strong ? FontWeights.SemiBold : FontWeights.Normal,
            FontFamily = strong ? (FontFamily)FindResource("TitleFace") : FontFamily
        }, TextBlock.ForegroundProperty, strong ? "Ink" : "Muted");
        var connection = new Grid { Height=68, Width=180, HorizontalAlignment=HorizontalAlignment.Left };
        connection.Children.Add(new Image { Source=CalendarArt.Link, Width=154, Height=48, Opacity=Paired ? 1 : .7 });
        Panel.Children.Add(connection);
        if (newReceipt && Motion.Enabled) {
            var print = new Image { Source=CalendarArt.Photo, Width=28, Height=28, Opacity=0 };
            connection.Children.Add(print);
            var move = new System.Windows.Media.TranslateTransform();
            print.RenderTransform = move;
            move.BeginAnimation(System.Windows.Media.TranslateTransform.XProperty,Motion.Curve(-60,45,460));
            print.BeginAnimation(OpacityProperty,Motion.Curve(1,0,480));
        }
        newReceipt = false;
        bool running = receiver != null, paired = Paired;
        Counter.Text = running ? (paired ? "接收中" : "等待配对") : "未开启";
        var card = new StackPanel();
        Panel.Children.Add(SetBrush(new Border { Child = card, CornerRadius = new CornerRadius(12),
            Padding = new Thickness(24), Margin = new Thickness(0,0,0,20) }, Border.BackgroundProperty, "Surface"));
        card.Children.Add(Line(paired ? "已配对一台手机" : "把手机修好的照片留一份在电脑", 21, true));
        card.Children.Add(Line(running
            ? "手机与电脑连接同一 Wi-Fi。在手机「更多 → 电脑同步」输入下方地址，核对两端号码，再选择修图软件的导出文件夹。"
            : "手机与电脑连接同一 Wi-Fi。开启配对或接收后显示电脑地址。"));
        if (running)
        {
            var addresses = NetworkInterface.GetAllNetworkInterfaces().Where(x => x.OperationalStatus == OperationalStatus.Up
                && x.NetworkInterfaceType != NetworkInterfaceType.Loopback)
                .SelectMany(x => x.GetIPProperties().UnicastAddresses).Select(x => x.Address)
                .Where(PhotoReceiver.Local).Distinct().ToArray();
            card.Children.Add(Line(addresses.Length == 0 ? "请连接家庭或办公局域网" :
                string.Join("    ", addresses.Select(ip => ip.ToString())), 22, true));
        }
        if (receiveStatus.Length > 0)
        {
            var status = Line(receiveStatus);
            card.Children.Add(status);
            Motion.Slide(status, -8);
        }
        var actions = new WrapPanel();
        void Button(string label, Action action, bool main = false)
        {
            var button = ActionButton(label, action, "", main ? "Primary" : "Action");
            button.Margin = new Thickness(0, 0, 10, 8);
            actions.Children.Add(button);
        }
        if (!running || !paired)
            Button(paired ? "继续接收" : running ? "重新开放 3 分钟" : "开始配对", () =>
            {
                if (state.Inbox.Length == 0 && !ChooseInbox()) return;
                StartReceiver();
                Navigate(Page.Sync);
            }, true);
        if (running) Button("暂停接收", () =>
        {
            StopReceiver();
            state.ReceivePhone = false;
            receiveStatus = "已暂停，手机上的成片会等待下次连接";
            Save(); Navigate(Page.Sync);
        });
        if (paired) Button("解除配对", () =>
        {
            if (Prompt.Show(this, "停止接收并让旧连接失效？已收照片会保留。", "解除配对",
                MessageBoxButton.YesNo, MessageBoxImage.Question, MessageBoxResult.No) != MessageBoxResult.Yes) return;
            StopReceiver();
            state.ReceivePhone = false;
            try { File.Delete(Path.Combine(SyncData, "phone.trust")); receiveStatus = "已解除配对"; }
            catch (Exception e) { Warn(e.Message); }
            Save(); Navigate(Page.Sync);
        });
        card.Children.Add(actions);
        card.Children.Add(ActionButton(enhancements?.Share == true ? "增强模型共享中 · 管理" : "管理增强模型与手机共享",
            () => { ShowSearch(); Navigate(Page.Sync); }));
        Panel.Children.Add(Line("接收位置", 17, true));
        Panel.Children.Add(Line(state.Inbox.Length == 0 ? "首次配对时选择本机文件夹" : state.Inbox));
        var links = new WrapPanel();
        links.Children.Add(ActionButton("选择文件夹", () =>
        {
            if (!ChooseInbox()) return;
            if (running) StartReceiver();
            Navigate(Page.Sync);
        }));
        if (state.Inbox.Length > 0) links.Children.Add(ActionButton("打开文件夹", () =>
        {
            try { Process.Start(new ProcessStartInfo(state.Inbox) { UseShellExecute = true }); }
            catch (Exception e) { Warn(e.Message); }
        }));
        Panel.Children.Add(links);
        Panel.Children.Add(Line("\n仅在桌面应用运行时接收。文件按内容编号，同名照片互不覆盖，手机删除不影响已收副本。\n建议使用可信的专用网络。如 Windows 询问防火墙权限，仅允许专用网络。"));
    }

    private bool ChooseInbox()
    {
        var picker = new OpenFolderDialog { Title = "选择电脑上的成片接收位置" };
        if (picker.ShowDialog(this) != true) return false;
        if (picker.FolderName.StartsWith(@"\\") || new DriveInfo(Path.GetPathRoot(picker.FolderName)!).DriveType == DriveType.Network)
        { Warn("请选择本机文件夹"); return false; }
        state.Inbox = picker.FolderName;
        return Save();
    }
}
