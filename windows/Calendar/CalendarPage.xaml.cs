using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;

namespace TagSprig;

internal sealed partial class CalendarPage : UserControl
{
    private MainWindow host = null!;
    private CalendarStore store = null!;
    private Func<Task<string[]>> library = null!;
    private bool week, writing, stopped;
    private DateOnly selected = CalendarDate.Today;
    private readonly Dictionary<DateOnly, Button> cells = [];
    private CancellationTokenSource? loading;
    private BitmapSource? large;
    private string journal = "";
    private readonly DispatcherTimer timer = new() { Interval = TimeSpan.FromSeconds(15) };
    private Dictionary<DateOnly,TimeOnly> alarms = [];
    private DateOnly lastDay = CalendarDate.Today;

    public CalendarPage()
    {
        InitializeComponent();
        foreach (char c in "一二三四五六日")
            Weekdays.Children.Add(new TextBlock { Text = c.ToString(), Style = (Style)FindResource("Caption"),
                HorizontalAlignment = HorizontalAlignment.Center });
        IsVisibleChanged += (_, _) => { if (!IsVisible) loading?.Cancel(); };
    }

    internal void Connect(MainWindow owner, string data, Func<Task<string[]>> getPhotos)
    {
        host = owner;
        store = new CalendarStore(data);
        library = getPhotos;
        timer.Tick += (_, _) => CheckReminders();
        host.Loaded += (_, _) => { if (!timer.IsEnabled && !stopped) CheckReminders(); };
    }

    internal void Stop()
    {
        stopped = true;
        timer.Stop();
        loading?.Cancel();
    }

    private void Resize(object sender, SizeChangedEventArgs e)
    {
        bool narrow = e.NewSize.Width < 844;
        DetailColumn.Width = new GridLength(narrow ? 0 : 3, GridUnitType.Star);
        Grid.SetColumn(Detail, narrow ? 0 : 1);
        Grid.SetRow(Detail, narrow ? 1 : 0);
        Detail.Margin = narrow ? new Thickness(0,20,0,0) : new Thickness(28,0,0,0);
        Cover.Height = narrow ? 280 : Math.Clamp(e.NewSize.Width * .22, 164, 330);
        Days.Height = Days.Rows * Math.Clamp(e.NewSize.Height / 9, 60, 96);
        foreach (var cell in cells.Values)
            if (cell.Content is Grid grid) grid.Height = Math.Max(44, Days.Height / Days.Rows - 9);
    }

    internal void Open()
    {
        Focus();
        Select(selected);
    }

    internal void HandleKey(KeyEventArgs e)
    {
        int delta = e.Key switch { Key.Left => -1, Key.Right => 1, Key.Up => -7, Key.Down => 7, _ => 0 };
        if (delta == 0 || Keyboard.Modifiers != ModifierKeys.None || e.OriginalSource is TextBox) return;
        e.Handled = true;
        Select(selected.AddDays(delta));
    }

    private void Turn(object sender, RoutedEventArgs e)
    {
        int n = sender == Previous ? -1 : 1;
        Select(week ? selected.AddDays(7*n) : selected.AddMonths(n));
    }

    private void SetView(object sender, RoutedEventArgs e) { week = sender == WeekTab; Select(selected); }
    private void GoToday(object sender, RoutedEventArgs e) => Select(CalendarDate.Today);

    private void Select(DateOnly day)
    {
        if (day != selected)
        {
            Motion.Slide(Days, day.Month != selected.Month ? Math.Sign(day.DayNumber-selected.DayNumber)*15 : 0);
            Motion.Fade(DateTitle);
        }
        selected = CalendarDate.Limit(day);
        MonthTitle.Text = selected.ToString("yyyy年 M月", CalendarDate.Chinese);
        DateTitle.Text = selected.ToString("yyyy年M月d日  ddd", CalendarDate.Chinese);
        DateCaption.Text = CalendarDate.Describe(selected).Caption(selected);
        Previous.ToolTip = week ? "上一周" : "上个月";
        Next.ToolTip = week ? "下一周" : "下个月";
        AutomationProperties.SetName(Previous, (string)Previous.ToolTip);
        AutomationProperties.SetName(Next, (string)Next.ToolTip);
        MonthTab.SetResourceReference(BackgroundProperty, week ? "Tint" : "Surface");
        WeekTab.SetResourceReference(BackgroundProperty, week ? "Surface" : "Tint");
        var (start, count) = CalendarDate.Range(selected, week);
        Previous.IsEnabled = start > CalendarDate.Min;
        Next.IsEnabled = start.AddDays(count) <= CalendarDate.Max;
        Days.Children.Clear();
        cells.Clear();
        Days.Rows = count / 7;
        Days.Height = Days.Rows * Math.Clamp(ActualHeight / 9, 60, 96);
        for (int i=0; i<count; i++)
        {
            var date = start.AddDays(i);
            if (date > CalendarDate.Max || date < CalendarDate.Min)
            {
                Days.Children.Add(new Border());
                continue;
            }
            var cell = new Button { Padding = new Thickness(0), Margin = new Thickness(3),
                HorizontalContentAlignment = HorizontalAlignment.Stretch, Tag = date, AllowDrop = true };
            cell.Click += (_, _) => Select(date);
            cell.DragOver += DragPhoto;
            cell.Drop += DropPhoto;
            Days.Children.Add(cell);
            cells[date] = cell;
            Draw(date, null, false);
        }
        UpdateAlarm();
        LoadDay(selected);
    }

    private void Draw(DateOnly date, BitmapSource? image, bool written)
    {
        var cell = cells[date];
        bool active = date == selected, today = date == CalendarDate.Today;
        var label = CalendarDate.Describe(date);
        cell.ToolTip = date.ToString("D", CalendarDate.Chinese) + "  " + label.Caption(date);
        AutomationProperties.SetName(cell, $"{date:yyyy-MM-dd}" + (active ? " 已选" : "")
            + (image == null ? "" : " 已贴照片") + (written ? " 有日记" : ""));
        cell.Opacity = date.Month != selected.Month && !week ? .48 : 1;
        if (image == null) cell.SetResourceReference(BackgroundProperty, active ? "Accent" : "Surface");
        else cell.Background = new ImageBrush(image) { Stretch = Stretch.UniformToFill };
        var box = new Grid { Height = Math.Max(44, Days.Height / Days.Rows - 9) };
        if (active && image != null) {
            var frame = new Border { BorderThickness = new Thickness(3), CornerRadius = new CornerRadius(9) };
            frame.SetResourceReference(Border.BorderBrushProperty, "Accent");
            box.Children.Add(frame);
        }
        var text = new StackPanel { VerticalAlignment = VerticalAlignment.Center };
        var number = new TextBlock { Text = date.Day.ToString(), FontSize = 17, FontWeight = FontWeights.Medium,
            HorizontalAlignment = HorizontalAlignment.Center };
        text.Children.Add(number);
        if (image == null)
        {
            number.SetResourceReference(ForegroundProperty, active ? "Surface" : today ? "Accent" : "Ink");
            var tag = new TextBlock { Text = label.Holiday.Length > 0 ? label.Holiday.Split(' ')[0] : label.Short,
                FontSize = 11, TextAlignment = TextAlignment.Center, TextTrimming = TextTrimming.CharacterEllipsis };
            tag.SetResourceReference(ForegroundProperty, active ? "Surface" : label.Holiday.Length > 0 ? "Accent" : "Muted");
            text.Children.Add(tag);
            box.Children.Add(text);
        }
        else
        {
            number.Foreground = Brushes.White;
            number.FontSize = 12;
            box.Children.Add(new Border { Background = new SolidColorBrush(Color.FromArgb(155,31,32,35)),
                CornerRadius = new CornerRadius(8), HorizontalAlignment = HorizontalAlignment.Left,
                VerticalAlignment = VerticalAlignment.Top, Padding = new Thickness(5,1,5,1), Margin = new Thickness(4), Child = text });
        }
        if (today) Mark(false);
        if (written) Mark(true);
        void Mark(bool dot)
        {
            var mark = new Border { Width = dot ? 5 : 14, Height = dot ? 5 : 2, CornerRadius = new CornerRadius(4),
                HorizontalAlignment = dot ? HorizontalAlignment.Right : HorizontalAlignment.Center,
                VerticalAlignment = dot ? VerticalAlignment.Top : VerticalAlignment.Bottom, Margin = new Thickness(5) };
            if (image != null) mark.Background = Brushes.White;
            else mark.SetResourceReference(BackgroundProperty, active ? "Surface" : "Accent");
            box.Children.Add(mark);
        }
        cell.Content = box;
    }

    private async void LoadDay(DateOnly day)
    {
        loading?.Cancel();
        loading?.Dispose();
        loading = new();
        var token = loading.Token;
        var dates = cells.Keys.ToArray();
        large = null;
        Records.Visibility = Earlier.Visibility = Visibility.Collapsed;
        Memories.Children.Clear();
        try
        {
            var result = await Task.Run(() =>
            {
                var items = dates.Select(d => {
                    token.ThrowIfCancellationRequested();
                    return (date:d, photo:store.Image(d, 180), written:store.HasNote(d) || store.HasDraft(d));
                }).ToArray();
                token.ThrowIfCancellationRequested();
                return (items, photo:store.Image(day, 1440), attached:store.HasPhoto(day), note:store.Note(day), draft:store.HasDraft(day),
                    memories:store.Memories(day).ToArray());
            }, token);
            if (token.IsCancellationRequested) return;
            foreach (var item in result.items)
                if (item.photo != null || item.written) Draw(item.date, item.photo, item.written);
            large = result.photo;
            journal = result.note;
            bool hasDraft = result.draft;
            Attach.Visibility = large == null ? Visibility.Visible : Visibility.Collapsed;
            AttachLabel.Text = result.attached ? "重新选图" : "贴照片";
            Cover.Background = large == null ? null : new ImageBrush(large) { Stretch = Stretch.UniformToFill };
            if (large != null) { Motion.Turn(Cover, -3); Motion.Fade(Cover); }
            Cover.Visibility = large != null ? Visibility.Visible : Visibility.Collapsed;
            Manage.Visibility = result.attached ? Visibility.Visible : Visibility.Collapsed;
            Book.Visibility = journal.Length == 0 ? Visibility.Visible : Visibility.Collapsed;
            Note.Text = hasDraft ? "继续写日记  ·  草稿" : journal.Length == 0 ? "写日记" : journal;
            AutomationProperties.SetName(Edit, hasDraft ? "继续写日记" : journal.Length == 0 ? "写日记" : "编辑日记");
            AutomationProperties.SetName(Attach, AttachLabel.Text);
            Records.Visibility = Visibility.Visible;
            Motion.Fade(Note);
            foreach (var past in result.memories)
            {
                var row = new DockPanel();
                var preview = new Image { Width = 45, Height = 45, Margin = new Thickness(0,0,12,0) };
                row.Children.Add(preview);
                var caption = new StackPanel { VerticalAlignment = VerticalAlignment.Center };
                caption.Children.Add(new TextBlock { Text = past.ToString("yyyy年 M月d日", CalendarDate.Chinese) });
                var brief = new TextBlock { Style = (Style)FindResource("Caption"), TextTrimming = TextTrimming.CharacterEllipsis };
                caption.Children.Add(brief);
                row.Children.Add(caption);
                var button = Action("", () => Select(past));
                button.Content = row;
                button.HorizontalContentAlignment = HorizontalAlignment.Stretch;
                AutomationProperties.SetName(button, "查看 " + past.ToString("D", CalendarDate.Chinese));
                Memories.Children.Add(button);
                Motion.Slide(button, 12);
                var memory = await Task.Run(() =>
                {
                    string first;
                    try { first = store.Note(past).Split('\n')[0].Trim(); }
                    catch (Exception) { first = "日记暂时无法读取"; }
                    return (image:store.Image(past,120), first);
                }, token);
                if (token.IsCancellationRequested) return;
                preview.Source = (ImageSource?)memory.image ?? CalendarArt.Journal;
                preview.Stretch = memory.image == null ? Stretch.Uniform : Stretch.UniformToFill;
                preview.Clip = new RectangleGeometry(new Rect(0,0,45,45), 8,8);
                brief.Text = memory.first;
            }
            Earlier.Visibility = result.memories.Length > 0 ? Visibility.Visible : Visibility.Collapsed;
        }
        catch (OperationCanceledException) { }
        catch (Exception) { if (!token.IsCancellationRequested) Error("暂时无法读取当天记录"); }
    }

    private void Error(string text) => Prompt.Show(host, text, "照片日历", MessageBoxButton.OK, MessageBoxImage.Information);
}
