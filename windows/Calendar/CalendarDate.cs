using System;
using System.Collections.Generic;
using System.Globalization;

namespace TagSprig;

internal readonly record struct CalendarDate(string Lunar, string Short, string Holiday)
{
    internal static readonly CultureInfo Chinese = CultureInfo.GetCultureInfo("zh-CN");
    internal static readonly DateOnly Min = new(1900, 1, 1), Max = new(2100, 12, 31);
    internal static DateOnly Today => DateOnly.FromDateTime(DateTime.Today);
    internal static DateOnly Limit(DateOnly date) => date < Min ? Min : date > Max ? Max : date;

    internal static (DateOnly Start, int Days) Range(DateOnly date, bool week)
    {
        var first = week ? date : new DateOnly(date.Year, date.Month, 1);
        int offset = ((int)first.DayOfWeek + 6) % 7;
        return (first.AddDays(-offset), week ? 7 : (offset + DateTime.DaysInMonth(date.Year, date.Month) + 6) / 7 * 7);
    }

    internal static IEnumerable<DateOnly> Earlier(DateOnly date)
    {
        for (int y = date.Year - 1; y >= Min.Year; --y)
            if (date.Day <= DateTime.DaysInMonth(y, date.Month)) yield return new(y, date.Month, date.Day);
    }

    private static readonly ChineseLunisolarCalendar LunarCalendar = new();
    private static readonly string[] DayNames = "初一 初二 初三 初四 初五 初六 初七 初八 初九 初十 十一 十二 十三 十四 十五 十六 十七 十八 十九 二十 廿一 廿二 廿三 廿四 廿五 廿六 廿七 廿八 廿九 三十".Split();

    internal static CalendarDate Describe(DateOnly day)
    {
        string solar = (day.Month * 100 + day.Day) switch
        {
            101 => "元旦", 214 => "情人节", 308 => "妇女节", 312 => "植树节", 501 => "劳动节",
            504 => "青年节", 601 => "儿童节", 801 => "建军节", 910 => "教师节", 1001 => "国庆节",
            1031 => "万圣夜", 1224 => "平安夜", 1225 => "圣诞节",
            >= 508 and <= 514 when day.DayOfWeek == DayOfWeek.Sunday => "母亲节",
            >= 615 and <= 621 when day.DayOfWeek == DayOfWeek.Sunday => "父亲节", _ => ""
        };
        var dt = day.ToDateTime(TimeOnly.MinValue);
        var cal = LunarCalendar;
        if (dt < cal.MinSupportedDateTime || dt > cal.MaxSupportedDateTime) return new("", "", solar);
        int year = cal.GetYear(dt), month = cal.GetMonth(dt), number = cal.GetDayOfMonth(dt);
        int leap = cal.GetLeapMonth(year);
        bool extra = month == leap;
        bool eve = month == cal.GetMonthsInYear(year) && number == cal.GetDaysInMonth(year, month);
        if (leap > 0 && month >= leap) month--;
        string monthName = (extra ? "闰" : "") + "正二三四五六七八九十冬腊"[month - 1] + "月";
        string name = DayNames[number - 1];
        string lunar = eve ? "除夕" : extra ? "" : (month * 100 + number) switch
        {
            101 => "春节", 115 => "元宵节", 202 => "龙抬头", 505 => "端午节",
            707 => "七夕", 815 => "中秋节", 909 => "重阳节", 1208 => "腊八节", _ => ""
        };
        return new(monthName + name, number == 1 ? monthName : name,
            solar.Length == 0 ? lunar : lunar.Length == 0 ? solar : solar + " · " + lunar);
    }

    internal string Caption(DateOnly date)
    {
        int days = date.DayNumber - Today.DayNumber;
        string distance = days == 0 ? "今天" : days > 0 ? $"还有 {days} 天" : $"已过去 {-days} 天";
        return (Lunar == "" ? "" : $"农历{Lunar}  ·  ") + (Holiday == "" ? "" : Holiday + "  ·  ") + distance;
    }
}
