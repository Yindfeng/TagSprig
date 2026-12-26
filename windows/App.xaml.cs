using System;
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

    private readonly string storage;
    public App() : this(LibraryState.Data) { }
    internal App(string storage) { this.storage = storage; }
    private Mutex? singleInstance;

    protected override void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e);
        singleInstance = new Mutex(true, @"Local\TagSprig.Windows", out var first);
        if (!first)
        {
            MessageBox.Show("tagsprig 已在运行，请从任务栏打开。", "tagsprig");
            Shutdown();
            return;
        }
        try
        {
            Motion.Initialize();
            MainWindow = new MainWindow(storage);
            MainWindow.Show();
        }
        catch (Exception ex)
        {
            MessageBox.Show(ex.Message, "无法打开 tagsprig");
            Shutdown(1);
        }
    }

    protected override void OnExit(ExitEventArgs e)
    {
        singleInstance?.Dispose();
        base.OnExit(e);
    }
}
