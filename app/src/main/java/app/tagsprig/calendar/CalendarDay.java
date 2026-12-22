package app.tagsprig.calendar;

import android.icu.util.Calendar;
import android.icu.util.ChineseCalendar;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/** Civil dates, not 24-hour intervals. Festival names do not imply days off. */
final class CalendarDay {
    private static final String[] MONTHS = {"正","二","三","四","五","六","七","八","九","十","冬","腊"};
    private static final String[] DAYS = {"初一","初二","初三","初四","初五","初六","初七","初八","初九","初十",
            "十一","十二","十三","十四","十五","十六","十七","十八","十九","二十",
            "廿一","廿二","廿三","廿四","廿五","廿六","廿七","廿八","廿九","三十"};

    static String distance(LocalDate day, LocalDate today) {
        long days = ChronoUnit.DAYS.between(today, day);
        if (days == 0) return "今天";
        return days > 0 ? "还有 " + days + " 天" : "已过去 " + -days + " 天";
    }

    private static String solar(LocalDate day) {
        switch (day.getMonthValue() * 100 + day.getDayOfMonth()) {
            case 101: return "元旦";
            case 214: return "情人节";
            case 308: return "妇女节";
            case 312: return "植树节";
            case 501: return "劳动节";
            case 504: return "青年节";
            case 601: return "儿童节";
            case 801: return "建军节";
            case 910: return "教师节";
            case 1001: return "国庆节";
            case 1031: return "万圣夜";
            case 1224: return "平安夜";
            case 1225: return "圣诞节";
        }
        if (day.getDayOfWeek().getValue() == 7) {
            int week = (day.getDayOfMonth() - 1) / 7 + 1;
            if (day.getMonthValue() == 5 && week == 2) return "母亲节";
            if (day.getMonthValue() == 6 && week == 3) return "父亲节";
        }
        return "";
    }

    private static String festival(int month, int day, ChineseCalendar calendar) {
        if (month == 12 && day == calendar.getActualMaximum(Calendar.DAY_OF_MONTH)) return "除夕";
        switch (month * 100 + day) {
            case 101: return "春节";
            case 115: return "元宵节";
            case 202: return "龙抬头";
            case 505: return "端午节";
            case 707: return "七夕";
            case 815: return "中秋节";
            case 909: return "重阳节";
            case 1208: return "腊八节";
            default: return "";
        }
    }

    final String holiday, lunar, shortLunar;

    CalendarDay(LocalDate day) {
        ChineseCalendar calendar = new ChineseCalendar();
        calendar.setTimeInMillis(day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        int month = calendar.get(Calendar.MONTH) + 1;
        int number = calendar.get(Calendar.DAY_OF_MONTH);
        boolean leap = calendar.get(Calendar.IS_LEAP_MONTH) != 0;
        String monthName = (leap ? "闰" : "") + MONTHS[month - 1] + "月";
        lunar = monthName + DAYS[number - 1];
        shortLunar = number == 1 ? monthName : DAYS[number - 1];
        String first = solar(day), second = leap ? "" : festival(month, number, calendar);
        holiday = first.isEmpty() ? second : second.isEmpty() ? first : first + " · " + second;
    }

    String caption(LocalDate day) {
        return "农历" + lunar + "，" + (holiday.isEmpty() ? "" : holiday + "，") + distance(day, LocalDate.now());
    }
}
