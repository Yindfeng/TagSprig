using System;
using System.Collections.Generic;

namespace TagSprig;

// Index only consecutive runs. Never re-sort photos when changing the layout.
internal sealed class PhotoRows
{
    internal readonly record struct Group(int First, int Row, string Title);
    internal readonly List<Group> Groups = [];
    internal readonly int Columns, Count;
    private readonly int rowCount;
    internal readonly double Header;

    internal PhotoRows(IReadOnlyList<DateTime> dates, int columns, bool byDate, bool month)
    {
        Count = dates.Count;
        Columns = columns;
        Header = !byDate ? 0 : month ? 34 : 41;
        for (int i = 0; i < dates.Count;)
        {
            DateTime day = dates[i].Date;
            var label = !byDate ? "" : day.ToString(month ? "yyyy年M月" : "yyyy年M月d日");
            Groups.Add(new(i, rowCount, label));
            int start = i++;
            if (!byDate) i = dates.Count;
            else while (i < dates.Count && (month
                ? dates[i].Month == day.Month && dates[i].Year == day.Year
                : dates[i].Date == day)) i++;
            rowCount += (i - start + columns - 1) / columns;
        }
    }
    internal double Height(double size) => rowCount * size + Groups.Count * Header;
    internal int End(int g) => g + 1 == Groups.Count ? Count : Groups[g + 1].First;
    internal double Top(int g, double size) => Groups[g].Row * size + g * Header;
    internal int Find(double position, double size)
    {
        int lo = 0, hi = Groups.Count;
        while (lo + 1 < hi)
        {
            int m = (lo + hi) / 2;
            if ((size == 0 ? Groups[m].First : Top(m, size)) <= position) lo = m;
            else hi = m;
        }
        return lo;
    }
    internal int Column(int index) => (index - Groups[Find(index, 0)].First) % Columns;
    internal double Y(int index, double size)
    {
        int g = Find(index, 0);
        return Top(g, size) + Header + (index - Groups[g].First) / Columns * size;
    }
    internal int Hit(double x, double y, double size, bool nearest)
    {
        if (Count == 0 || size <= 0) return -1;
        int g = Find(y, size);
        double dy = y - Top(g, size) - Header;
        int col = Math.Clamp((int)(x / size), 0, Columns - 1);
        int index = Groups[g].First + Math.Max(0, (int)(dy / size)) * Columns + col;
        if (nearest) return Math.Min(End(g) - 1, index);
        return dy < 0 || x < 0 || x >= Columns * size || index >= End(g)
            || x % size >= size - 2 || dy % size >= size - 2 ? -1 : index;
    }
}