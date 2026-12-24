package app.tagsprig;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import app.tagsprig.GalleryLibrary.Photo;

/** Prefix sums for a calendar-ordered grid. A row is addressed without visiting prior photos. */
final class PhotoRows {
    static final int[] COLUMNS = {2, 3, 5, 8, 12};

    static final class Group {
        final int first;
        final String title;
        Group(int first, String title) { this.first = first; this.title = title; }
    }

    static PhotoRows[] index(List<Photo> photos) {
        List<Group> days = new ArrayList<>(), months = new ArrayList<>();
        ZoneId zone = ZoneId.systemDefault();
        LocalDate previous = null;
        for (int i = 0; i < photos.size(); i++) {
            long time = photos.get(i).time;
            LocalDate day = time <= 0 ? null : Instant.ofEpochMilli(time).atZone(zone).toLocalDate();
            if (i > 0 && java.util.Objects.equals(previous, day)) continue;
            String month = day == null ? "日期未知" : day.getYear() + "年" + day.getMonthValue() + "月";
            if (previous == null || day == null || previous.getYear() != day.getYear()
                    || previous.getMonthValue() != day.getMonthValue()) months.add(new Group(i, month));
            days.add(new Group(i, day == null ? month : month + day.getDayOfMonth() + "日"));
            previous = day;
        }
        PhotoRows[] result = new PhotoRows[COLUMNS.length];
        for (int i = 0; i < result.length; i++) {
            int n = COLUMNS[i];
            result[i] = new PhotoRows(photos.size(), n, n >= 8 ? months : days);
        }
        return result;
    }

    final int count, columns;
    final List<Group> groups;
    private final int[] rows;
    private PhotoRows(int count, int columns, List<Group> groups) {
        this.columns = columns;
        this.count = count;
        this.groups = groups;
        rows = new int[groups.size() + 1];
        for (int i = 0; i < groups.size(); i++)
            rows[i+1] = rows[i] + (end(i) - first(i) + columns - 1) / columns;
    }
    int first(int g) { return groups.get(g).first; }
    int end(int g) { return g + 1 == groups.size() ? count : first(g+1); }
    float top(int g, float cell, float header) { return rows[g] * cell + g * header; }
    float limit(float cell, float header, int height) {
        return Math.max(0, top(groups.size(),cell,header) - height);
    }
    int groupAt(float y, float cell, float header) {
        int lo = 0, hi = groups.size();
        while (lo+1 < hi) {
            int m = (lo+hi) >>> 1;
            if (top(m,cell,header) <= y) lo = m; else hi = m;
        }
        return lo;
    }
    int groupOf(int i) {
        int lo = 0, hi = groups.size();
        while (lo+1 < hi) {
            int m = (lo+hi) >>> 1;
            if (first(m) <= i) lo = m; else hi = m;
        }
        return lo;
    }
    float y(int i, float cell, float header) {
        int g = groupOf(i);
        return top(g,cell,header) + header + ((i-first(g))/columns) * cell;
    }
    int column(int i) { return (i-first(groupOf(i))) % columns; }
    int hit(float x, float y, float cell, float header, boolean nearest) {
        if (count == 0) return -1;
        int g = groupAt(y,cell,header);
        float dy = y - top(g,cell,header) - header;
        int col = Math.max(0, Math.min(columns-1,(int)(x/cell)));
        int index = first(g) + Math.max(0,(int)(dy/cell))*columns + col;
        if (nearest) return Math.min(end(g)-1,index);
        return dy < 0 || index >= end(g) || x < 0 || x >= cell*columns ? -1 : index;
    }
}