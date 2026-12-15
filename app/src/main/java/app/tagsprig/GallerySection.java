package app.tagsprig;

enum GallerySection {
    PHOTOS("照片", R.drawable.tab_photos),
    CALENDAR("照片日历", R.drawable.tab_calendar),
    RETAKE("旧照重拍", R.drawable.tab_retake),
    RETOUCH("修图助手", R.drawable.tab_retouch), RECENT("最近访问", R.drawable.tab_recent), TRASH("最近回收", R.drawable.tab_trash);

    final String title;
    final int icon;
    GallerySection(String title, int icon) { this.title = title; this.icon = icon; }
}
