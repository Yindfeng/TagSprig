using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;

namespace TagSprig;

internal sealed partial class CalendarPage
{
    private bool checking, initialized;
    private readonly Queue<DateOnly> notifications = new();

    private void UpdateAlarm()
    {
        bool set = alarms.TryGetValue(selected, out var time);
        Alarm.Visibility = selected >= CalendarDate.Today || set ? Visibility.Visible : Visibility.Collapsed;
        Alarm.IsEnabled = initialized && !checking;
        AlarmText.Text = !initialized ? "提醒暂不可用" : set ? $"提醒  {time:HH:mm}" : "设置提醒";
        System.Windows.Automation.AutomationProperties.SetName(Alarm, AlarmText.Text);
        Alarm.SetResourceReference(BackgroundProperty, set ? "Tint" : "Surface");
    }

    private async void CheckReminders()
    {
        if (writing || checking || stopped) return;
        timer.Stop();
        checking = true;
        try
        {
            if (!initialized)
            {
                alarms = await Task.Run(store.Alarms);
                initialized = true;
            }
            if (stopped) return;
            var now = DateTime.Now;
            foreach (var (day, time) in alarms.ToArray())
            {
                if (day.ToDateTime(time) > now) continue;
                await Task.Run(() => store.Remind(day, null, now));
                alarms.Remove(day);
                notifications.Enqueue(day);
            }
            if (lastDay != CalendarDate.Today && IsVisible) Select(selected);
            lastDay = CalendarDate.Today;
            ShowNext();
        }
        catch (Exception) { AlarmText.Text = "提醒暂不可用"; }
        finally
        {
            checking = false;
            if (!stopped) { UpdateAlarm(); timer.Start(); }
        }
    }

    private void ShowNext()
    {
        if (stopped || !notifications.TryPeek(out var day) || !host.IsEnabled || host.ReminderBar.IsVisible) return;
        host.ReminderBar.Content = day.ToString("M月d日", CalendarDate.Chinese) + " · 拍摄提醒";
        host.ReminderBar.Visibility = Visibility.Visible;
        host.ReminderBar.Click += OpenReminder;
        System.Media.SystemSounds.Asterisk.Play();
        if (host.WindowState == WindowState.Minimized) host.TaskbarItemInfo = new System.Windows.Shell.TaskbarItemInfo {
            ProgressState = System.Windows.Shell.TaskbarItemProgressState.Paused, ProgressValue = 1 };
    }

    private void OpenReminder(object sender, RoutedEventArgs e)
    {
        host.ReminderBar.Click -= OpenReminder;
        host.ReminderBar.Visibility = Visibility.Collapsed;
        host.TaskbarItemInfo = null;
        selected = notifications.Dequeue();
        host.OpenCalendar();
        ShowNext();
    }

    private void SetAlarm(object sender, RoutedEventArgs e)
    {
        var date = selected;
        Motion.Turn(Alarm,-11);
        bool set = alarms.TryGetValue(date, out var at);
        var now = DateTime.Now;
        if (!set) at = date == CalendarDate.Today ? TimeOnly.FromDateTime(now.AddMinutes(15).Date == now.Date
            ? now.AddMinutes(15) : now.Date.AddDays(1).AddMinutes(-1)) : new TimeOnly(9,0);
        var panel = new StackPanel { Margin = new Thickness(22) };
        var dialog = Dialog(DateTitle.Text + "  ·  拍摄提醒", 400, 240, panel);
        panel.Children.Add(new TextBlock { Text = "仅在应用运行时提醒，错过后下次打开时提示。", TextWrapping = TextWrapping.Wrap });
        var row = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0,20,0,20) };
        ComboBox Wheel(int n, int value, string name)
        {
            var combo = new ComboBox { ItemsSource = Enumerable.Range(0,n).Select(i => i.ToString("00")),
                SelectedIndex = value, Width = 86, FontSize = 17, Padding = new Thickness(6), ToolTip = name };
            System.Windows.Automation.AutomationProperties.SetName(combo,name);
            return combo;
        }
        var hours = Wheel(24, at.Hour, "时");
        var minutes = Wheel(60, at.Minute, "分");
        row.Children.Add(hours);
        row.Children.Add(new TextBlock { Text = "  :  ", VerticalAlignment = VerticalAlignment.Center });
        row.Children.Add(minutes);
        panel.Children.Add(row);
        var buttons = new WrapPanel { HorizontalAlignment = HorizontalAlignment.Right };
        panel.Children.Add(buttons);
        async void Save(TimeOnly? value)
        {
            if (checking || writing) return;
            panel.IsEnabled = false;
            timer.Stop();
            if (await Change(() => store.Remind(date, value, DateTime.Now)))
            {
                if (value == null) alarms.Remove(date); else alarms[date] = value.Value;
                UpdateAlarm();
                dialog.Close();
            }
            panel.IsEnabled = true;
            if (!stopped) timer.Start();
        }
        if (set) buttons.Children.Add(Action("取消提醒", () => Save(null)));
        buttons.Children.Add(Action("返回", dialog.Close));
        buttons.Children.Add(Action("保存", () => Save(new TimeOnly(hours.SelectedIndex, minutes.SelectedIndex)), true));
        dialog.ShowDialog();
    }
}
