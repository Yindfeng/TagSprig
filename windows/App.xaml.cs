using System;
using System.Linq;
using System.Threading;
using System.Windows;

namespace TagSprig;

public partial class App : Application
{
    private void ClearQuery(object sender, RoutedEventArgs e)
    {
        if (sender is FrameworkElement { TemplatedParent: System.Windows.Controls.TextBox input })
        {
            input.Clear();
            input.Focus();
        }
    }

    private Mutex? singleInstance;

    protected override void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e);
        bool samples = e.Args.Contains("--samples");
        singleInstance = new Mutex(true, @"Local\TagSprig.Windows" + (samples ? ".Samples" : ""), out var first);
        if (!first)
        {
            MessageBox.Show("TagSprig 已在运行，请从任务栏打开。", "TagSprig");
            Shutdown();
            return;
        }
        try
        {
            MainWindow = new MainWindow(samples);
            MainWindow.Show();
        }
        catch (Exception ex)
        {
            MessageBox.Show(ex.Message, "无法打开 TagSprig");
            Shutdown(1);
        }
    }

    protected override void OnExit(ExitEventArgs e)
    {
        singleInstance?.Dispose();
        base.OnExit(e);
    }
}
