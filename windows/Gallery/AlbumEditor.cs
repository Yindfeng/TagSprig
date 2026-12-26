using System;
using System.Collections.Generic;
using System.Globalization;
using System.Linq;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Media;

namespace TagSprig;

internal sealed class AlbumEditor : Window
{
    private static readonly string[] Fields = ["文件名", "文件夹路径", "图片文字", "拍摄时间", "照片格式", "图片大小", "画幅", "画面内容", "照片来源"];
    private static readonly string[] Subjects = ["Portrait", "Animal", "Food", "Landscape"];
    private static readonly string[] Sources = ["Screenshot", "Camera", "Game"];

    private readonly SmartAlbum draft;
    private readonly TextBox name = new();
    private readonly ComboBox combination = new();
    private readonly StackPanel rows = new();
    private readonly TextBlock error = new() { TextWrapping = TextWrapping.Wrap, VerticalAlignment = VerticalAlignment.Center };
    private readonly List<RuleRow> editors = [];
    private readonly IReadOnlyList<SmartAlbum> existing;
    internal SmartAlbum? Result { get; private set; }

    internal AlbumEditor(Window owner, SmartAlbum? original, IReadOnlyList<SmartAlbum> others)
    {
        Owner = owner;
        existing = others;
        draft = original ?? new();
        Title = original == null ? "新建智能相册" : "编辑智能相册";
        Width = Math.Min(700, SystemParameters.WorkArea.Width - 30);
        Height = Math.Min(495, SystemParameters.WorkArea.Height - 30);
        MinWidth = 558;
        MinHeight = 395;
        ShowInTaskbar = false;
        WindowStartupLocation = WindowStartupLocation.CenterOwner;
        FontFamily = owner.FontFamily;
        FontSize = 14;
        SetResourceReference(BackgroundProperty, "Paper");
        SetResourceReference(ForegroundProperty, "Ink");

        var body = new DockPanel { Margin = new Thickness(28,14,28,24) };
        var header = new DockPanel { Margin = new Thickness(0,0,0,22) };
        var label = Caption("相册名称");
        label.Margin = new Thickness(0,0,14,0);
        header.Children.Add(label);
        combination.ItemsSource = new[] { "全部满足", "任一满足" };
        combination.SelectedIndex = draft.Any ? 1 : 0;
        combination.Width = 122;
        combination.Margin = new Thickness(12,0,0,0);
        AutomationProperties.SetName(combination, "组合方式");
        DockPanel.SetDock(combination, Dock.Right);
        header.Children.Add(combination);
        name.Text = draft.Name;
        name.MaxLength = 50;
        name.FontSize = 17;
        name.VerticalContentAlignment = VerticalAlignment.Center;
        AutomationProperties.SetName(name, "相册名称");
        header.Children.Add(name);
        DockPanel.SetDock(header, Dock.Top);
        body.Children.Add(header);
        var footer = new DockPanel { Margin = new Thickness(0,16,0,0) };
        var save = Action("保存", true);
        save.IsDefault = true;
        save.Click += (_,_) => Accept();
        var cancel = Action("取消");
        cancel.IsCancel = true;
        cancel.Margin = new Thickness(0,0,10,0);
        foreach (var action in new[] { save, cancel })
        {
            DockPanel.SetDock(action, Dock.Right);
            footer.Children.Add(action);
        }
        error.SetResourceReference(ForegroundProperty, "Danger");
        AutomationProperties.SetLiveSetting(error, AutomationLiveSetting.Assertive);
        footer.Children.Add(error);
        DockPanel.SetDock(footer, Dock.Bottom);
        body.Children.Add(footer);

        var scroll = new ScrollViewer { VerticalScrollBarVisibility = ScrollBarVisibility.Auto };
        var panel = new StackPanel();
        panel.Children.Add(rows);
        var add = Action("＋  添加条件");
        add.HorizontalAlignment = HorizontalAlignment.Left;
        add.SetResourceReference(ForegroundProperty,"Accent");
        add.Click += (_,_) => { Append(new(AlbumField.Name, "")); scroll.ScrollToEnd(); };
        panel.Children.Add(add);
        scroll.Content = panel;
        body.Children.Add(scroll);
        Content = body;
        Prompt.Frame(this);
        if (draft.Rules.Length == 0) Append(new(AlbumField.Name, ""));
        foreach (var rule in draft.Rules) Append(rule);
        Loaded += (_,_) => { name.Focus(); name.SelectAll(); };
    }

    private Button Action(string text, bool primary = false) => new()
    {
        Content = text, Style = (Style)FindResource(primary ? "Primary" : "Action"), MinHeight = 36
    };

    private static TextBlock Caption(string text)
    {
        var label = new TextBlock { Text = text, VerticalAlignment = VerticalAlignment.Center, TextWrapping = TextWrapping.Wrap };
        label.SetResourceReference(StyleProperty,"Caption");
        return label;
    }

    private void Append(AlbumRule initial)
    {
        var editor = new RuleRow(this, initial);
        editors.Add(editor);
        rows.Children.Add(editor.Card);
        Motion.Fade(editor.Card);
    }

    private void Accept()
    {
        string title = name.Text.Trim();
        if (title.Length == 0 || existing.Any(a => a.Id != draft.Id && title.Equals(a.Name, StringComparison.OrdinalIgnoreCase)))
        {
            error.Text = title.Length == 0 ? "请填写相册名称" : "已有同名相册";
            name.Focus();
            return;
        }
        if (editors.Count == 0) { error.Text = "请至少添加一个条件"; return; }
        try
        {
            Result = draft.Edit(title, combination.SelectedIndex == 1, editors.Select(row => row.Read()).ToArray());
            DialogResult = true;
        }
        catch (FormatException e) { error.Text = e.Message; }
    }

    private sealed class RuleRow
    {
        internal readonly Border Card = new() { CornerRadius = new CornerRadius(15), Padding = new Thickness(12),
            Margin = new Thickness(0,0,5,10) };
        private readonly ComboBox kind = new() { Width = 132 };
        private readonly ComboBox mode = new() { Width = 88, Margin = new Thickness(0,0,8,0) };
        private readonly Grid editor = new() { Margin = new Thickness(8,0,4,0) };
        private readonly TextBlock help = Caption("");
        private readonly TextBox value = new(), until = new();
        private readonly ComboBox choice = new();
        private AlbumField Field => (AlbumField)kind.SelectedIndex;

        internal RuleRow(AlbumEditor owner, AlbumRule initial)
        {
            Card.SetResourceReference(BackgroundProperty,"Surface");
            var content = new StackPanel();
            var line = new DockPanel();
            mode.ItemsSource = new[] { "包含", "排除" };
            mode.SelectedIndex = initial.Exclude ? 1 : 0;
            AutomationProperties.SetName(mode, "包含或排除");
            kind.ItemsSource = Fields;
            kind.SelectedIndex = (int)initial.Field;
            AutomationProperties.SetName(kind, "条件类型");
            var remove = owner.Action("×");
            remove.FontSize = 18;
            remove.ToolTip = "移除条件";
            AutomationProperties.SetName(remove, "移除条件");
            remove.Click += (_,_) => { owner.editors.Remove(this); owner.rows.Children.Remove(Card); };
            DockPanel.SetDock(remove,Dock.Right);
            line.Children.Add(remove);
            line.Children.Add(mode);
            line.Children.Add(kind);
            line.Children.Add(editor);
            content.Children.Add(line);
            help.Margin = new Thickness(5,8,4,0);
            content.Children.Add(help);
            Card.Child = content;
            foreach (Control item in new Control[] { mode, kind, value, until, choice })
            {
                item.SetResourceReference(BackgroundProperty,"Paper");
                item.VerticalContentAlignment = VerticalAlignment.Center;
            }
            kind.SelectionChanged += (_,_) => Render("", "");
            Render(initial.Value, initial.Until);
        }

        private void Render(string current, string end)
        {
            editor.Children.Clear();
            editor.ColumnDefinitions.Clear();
            value.Text = current;
            until.Text = end;
            AutomationProperties.SetName(value, Fields[kind.SelectedIndex]);
            AutomationProperties.SetName(choice, Fields[kind.SelectedIndex]);
            help.Text = "";
            switch (Field)
            {
                case AlbumField.Taken:
                    editor.ColumnDefinitions.Add(new());
                    editor.ColumnDefinitions.Add(new() { Width = GridLength.Auto });
                    editor.ColumnDefinitions.Add(new());
                    var to = Caption("  至  ");
                    Grid.SetColumn(to, 1);
                    Grid.SetColumn(until, 2);
                    AutomationProperties.SetName(value, "起始日期");
                    AutomationProperties.SetName(until, "结束日期");
                    editor.Children.Add(value);
                    editor.Children.Add(to);
                    editor.Children.Add(until);
                    help.Text = "年-月-日，含首尾两天。没有拍摄时间时使用文件修改日期。";
                    break;
                case AlbumField.Shape:
                    Choices(["横向","竖向","方形"], Array.IndexOf(new[]{"1","2","3"},current));
                    break;
                case AlbumField.Size:
                    Choices(["小于 1 MB","1 至 5 MB","5 MB 及以上"], Array.IndexOf(new[]{"1","2","3"},current));
                    break;
                case AlbumField.Subject:
                    Choices(["人物","动物","美食","风景"], Array.IndexOf(Subjects,current));
                    help.Text = "保存后主动开始识别，每批最多 200 张。";
                    break;
                case AlbumField.Source:
                    Choices(["屏幕截图","相机照片","游戏拍照"], Array.IndexOf(Sources,current));
                    break;
                default:
                    editor.Children.Add(value);
                    help.Text = Field switch
                    {
                        AlbumField.Format => "填写扩展名，如 JPG、PNG。多个格式匹配其一即可。",
                        AlbumField.Text => "多个词用逗号分隔，匹配任一词。保存后手动开始识别。",
                        _ => "多个关键词用逗号分隔，匹配任一词即可。"
                    };
                    break;
            }
            help.Visibility = help.Text.Length > 0 ? Visibility.Visible : Visibility.Collapsed;
        }

        private void Choices(string[] options, int selected)
        {
            choice.ItemsSource = options;
            choice.SelectedIndex = Math.Max(0,selected);
            editor.Children.Add(choice);
        }

        internal AlbumRule Read()
        {
            bool exclude = mode.SelectedIndex == 1;
            if (Field == AlbumField.Taken)
            {
                if (!DateOnly.TryParse(value.Text, CultureInfo.InvariantCulture, DateTimeStyles.None, out var from)
                    || !DateOnly.TryParse(until.Text, CultureInfo.InvariantCulture, DateTimeStyles.None, out var end) || from > end)
                    throw new FormatException("请按年-月-日填写有效的起止日期");
                return new(Field, from.ToString("yyyy-MM-dd",CultureInfo.InvariantCulture), exclude,
                    end.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture));
            }
            string input = Field switch
            {
                AlbumField.Shape or AlbumField.Size => (choice.SelectedIndex+1).ToString(CultureInfo.InvariantCulture),
                AlbumField.Subject => Subjects[choice.SelectedIndex],
                AlbumField.Source => Sources[choice.SelectedIndex],
                _ => value.Text.Trim()
            };
            if (AlbumQuery.Split(input).Length == 0) throw new FormatException("请填写" + Fields[kind.SelectedIndex]);
            return new(Field,input,exclude);
        }
    }
}
