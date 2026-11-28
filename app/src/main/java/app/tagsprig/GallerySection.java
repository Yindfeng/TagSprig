package app.tagsprig;

enum GallerySection {
    PHOTOS("照片", R.drawable.tab_photos), GROUPS("筛选组", R.drawable.tab_groups),
    RETOUCH("修图助手", R.drawable.tab_retouch), RECENT("最近访问", R.drawable.tab_recent), TRASH("最近回收", R.drawable.tab_trash);

    final String title;
    final int icon;
    GallerySection(String title, int icon) { this.title = title; this.icon = icon; }
}
