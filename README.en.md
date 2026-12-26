[简体中文](README.md) · **English**

<p align="center">
  <img src="app/src/main/res/drawable-nodpi/bird_portrait.webp" width="76" height="76" alt="A little bird holding a photo">
</p>

<h1 align="center">tagsprig</h1>

<p align="center">
  Pick your best shots, keep a photo journal, and sync finished photos to your Windows PC.
</p>

<p align="center">
  <a href="https://yindfeng.github.io/TagSprig/#en/pick"><strong>Pick your keepers</strong></a> ·
  <a href="https://yindfeng.github.io/TagSprig/#en/journal"><strong>Try the calendar</strong></a>
</p>

| Where to start | What you get |
| --- | --- |
| [Web demo](https://yindfeng.github.io/TagSprig/#en) | Explore seven scenes with public photos, from [smart albums](https://yindfeng.github.io/TagSprig/#en/albums) to [offline catch-up](https://yindfeng.github.io/TagSprig/#en/sync). The demo uses sample metadata. It never reads your own library. |
| [Android 1.1 APK](https://github.com/Yindfeng/TagSprig/releases/download/v1.1/TagSprig-1.1.apk) | Photo filters, culling, a photo calendar and journal, smart groups, and optional PC sync. Requires Android 11 or later. |
| [Android from source](#build-for-android) | Build a development copy in Android Studio. Use an emulator if you have the signed app on your phone. |
| [Windows 1.1 x64 ZIP](https://github.com/Yindfeng/TagSprig/releases/download/v1.1/tagsprig-Windows-v1.1-x64.zip) | Browse folders, combine filters, recognize subjects and text on demand, and receive exports from Android. |

You can upgrade directly from the official 0.8.1 APK. Version 1.1 removes the floating reference, editing queue, and accent color selector. [Release notes and checksum](https://github.com/Yindfeng/TagSprig/releases/tag/v1.1)

The apps use Chinese labels. You’ll find the key ones alongside the English instructions below.

<p align="center">
  <img src="docs/media/pick-groups.png" width="30%" alt="Similar shots grouped by composition in the Android gallery">
  <img src="docs/media/pick-photo.png" width="30%" alt="Reviewing a photo of Mount Fuji in dark mode, with controls to keep, undo, or mark for deletion">
  <a href="https://yindfeng.github.io/TagSprig/#en/journal"><img src="docs/media/calendar-week.png" width="28.35%" alt="The weekly calendar with a New Year’s Day photo, a journal entry, and a photo from the previous year"></a>
</p>

<p align="center"><sub>Android development build · <a href="docs/media/credits.md">Screenshot and photo credits</a></sub></p>

## Sync finished photos to Windows

Use Android 1.1 and the Windows 1.1 desktop app. On Windows, open **手机同步** (Phone sync), start pairing and select a destination. On Android, open **相册 → 电脑同步** (Albums → PC sync). Connect to the same local network over Wi-Fi, enter the PC address and confirm matching codes on both screens.

On Android, tap **选一张成片识别来源** (Choose a sample) to send new images from the same app and directory. If the source is unavailable or several editors share a dedicated output folder, tap **直接选择文件夹** (Choose folder) to send new or changed photos directly in that folder. Existing photos are skipped. Leave tagsprig running on the PC. Keep pending exports on the phone until the PC receives them. Background checks can take time. Tap **立即检查** (Check now) to retry. Deleting a photo on the phone leaves the PC copy intact.

## Zoom the gallery

Pinch on the photo grid to change tile size. On Windows open **全部照片** (All photos) or a collection. Ctrl + mouse wheel and the grid menu also change density. Each device remembers its own setting. The grid crops thumbnails only. Select a photo to open the original in the system viewer.

## Share a photo

Long-press a photo and choose **分享** (Share). The selected app receives temporary read access. Save a copy in your export folder to sync it.

## Find photos by description or example

Android and Windows include basic recognition. **智能查找** (Smart search) offers an optional Chinese-CLIP pack of about 191 MB. Download it on either device or transfer it from a paired Windows PC over the local network. Type a Chinese description or select a reference image to rank matches in batches of up to 200. Photos and queries stay on the device. [Setup and removal](docs/getting-started.md#智能查找)

## Choose the keepers

In Android 1.1, open **相册 → 智能筛选组** to combine dates, folders, screenshots, image categories and text in photos. Recognition runs locally. Choose **扫描旧照片** to include existing images.

On Android 1.1, use **筛选** (Filter) to narrow your selection, then tap **挑片** (Cull) in the bottom bar. tagsprig groups similar shots on your device in batches of up to 200. It only analyzes a batch when you start culling.

**Swipe left to keep a shot. Swipe right to mark it for deletion.** Double-tap to inspect details and again to resume swiping. tagsprig can point out when someone may have blinked or a face looks blurry. You make the final call.

Tap **查看结果** (Review results) to undo a choice, share keepers or save them to **已挑选** (Picks), or confirm which photos to move to **最近回收** (Recently Deleted). Swiping alone leaves your originals untouched.

To restore a photo, open **照片 → ⋯ → 最近回收**. Use the half-filled circle in the Photos header or Windows title bar to switch between light and dark modes.

## Keep a photo journal

Open **日历** (Calendar) on Android 1.1. Pick a date and add one photo, one journal entry, or both. Replacing the photo leaves your writing intact. Tap the bell to set a one-time reminder for a future shoot.

Swipe down to see the whole month. Swipe up on the dates to return to the same week. Under **往年今天** (On this day), tap a year to revisit that date. In the [calendar demo](https://yindfeng.github.io/TagSprig/#en/journal), try April 12.

The calendar works without access to your entire library. It stores entries and reduced-size JPEG copies on your phone, leaving the originals unchanged. **Clearing app data or uninstalling tagsprig removes journal entries, calendar photos, and local recovery copies.**

## Build for Android

Open the repository root in Android Studio with JDK 17, Android SDK Platform 35, and Android SDK Build-Tools. Run the `app` module on Android 11 or later. If you already have the release APK installed, use an emulator to avoid signing conflicts and keep your local data.

On Windows, you can also install the debug build from the repository root with a device connected or an emulator running.

```powershell
.\gradlew.bat :app:installDebug
```

## Windows desktop

On Windows 10 version 2004 or later (x64), extract the entire ZIP and run `TagSprig.exe`. To build from source, install the .NET 10 SDK and run [`TagSprig-Windows.cmd`](TagSprig-Windows.cmd) from the repository root. It builds the app on first launch. Drag a folder into the window or pick one directly. Use the plus next to 智能相册 to combine filename, folder, date, source, size and format rules. Image and text recognition run on demand. Removing an album leaves the original files intact.

In the 1.1 source build, select a folder to get started. Existing users keep their sources. Both apps offer a photo calendar, a journal and reminders. Use the aperture to switch between light and dark appearances.

## Development and licensing

[Report an issue](https://github.com/Yindfeng/TagSprig/issues) with the app version and steps to reproduce it. Use a sample photo if needed.

The [architecture overview](AGENTS.md#目录与架构) and [build and testing guide](docs/getting-started.md) are in Chinese.

tagsprig’s original code is available under the [MIT License](LICENSE). Keep the copyright and license notices when redistributing copies or substantial portions of the code. The bird artwork, photos, and demo media have separate terms. See the [third-party notices](THIRD_PARTY.md) and [media credits](docs/media/credits.md).

<sub>Android is a trademark of Google LLC.</sub>
