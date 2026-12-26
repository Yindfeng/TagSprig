# Getting started with tagsprig 1.1

[简体中文](getting-started.md) · [Back to the English overview](../README.en.md)

Use either app on its own. The current apps have Chinese menus, so this guide includes the labels to look for.

## Android

1. [Download the Android APK](https://github.com/Yindfeng/TagSprig/releases/download/v1.1/TagSprig-1.1.apk) on a phone running Android 11 or later. Open it from Downloads.
2. Check that the file came from this release. Follow the system prompts if you trust the source. If you have the official 0.8.1 app, install the update over it. A signature conflict can mean you have a different build. Do not uninstall until you have checked your local journals and private copies.
3. Open tagsprig. Choose **连接照片文件夹** for one folder or **授权访问照片** for photo access. On Android 14 and later, you can grant access to selected photos.

## Windows

1. [Download the Windows ZIP](https://github.com/Yindfeng/TagSprig/releases/download/v1.1/tagsprig-Windows-v1.1-x64.zip) on Windows 10 version 2004 or later (x64), including Windows 11 x64.
2. Right-click it and choose **Extract All**. Keep the entire folder together. The executable inside the ZIP may not be able to find its resources.
3. Open the extracted `tagsprig` folder and double-click `TagSprig.exe`. Select **添加文件夹** or drag in a photo folder. The runtime is included.

The Windows executable is unsigned. If Windows warns you about its publisher, check the origin and [release checksums](https://github.com/Yindfeng/TagSprig/releases/tag/v1.1). Do not run an unverified file. To update, close the old app and extract the new ZIP into a fresh folder.

## Pick photos

On Android, open **挑片**. Choose **相似照片** for similar photos or **拍摄场次** for a session. Swipe left to keep and right to flag for removal. Use **撤销** to undo. Review the flagged photos before you confirm.

## Smart albums

On Windows, click **＋** next to **智能相册**. Enter a name and choose whether to match every rule or any rule. Try a folder and file type. Press F5 if your folder does not refresh automatically. Deleting the album keeps the original files.

On Android, open **相册 → 智能筛选组**. Set conditions, then choose **扫描旧照片** if you want to recognize content in existing photos.

## Smart search

For text inside pictures, use **筛选** on Windows or smart groups on Android. Windows needs OCR support for the language in the image.

For Chinese descriptions or a reference photo, choose **智能查找** from **相册** on Android or **照片** on Windows. The optional pack is about 191 MB per device. Download it on Wi-Fi or use **从电脑导入** after pairing. On the PC, install the pack and allow sharing under **管理模型**. Search runs locally and works in batches.

## Calendar

Open **日历** and select a date. Add a picture, write a note or use both. On a phone, swipe down over the dates for the month, or swipe up for a week. Journals are stored separately on each device. Windows reminders depend on the desktop app running.

## Phone to PC

1. Join the same trusted local network. In Windows, choose **手机同步 → 开始配对** and select a destination. Keep the app running.
2. On Android, choose **相册 → 电脑同步**. Enter the PC address and compare the codes on both devices. Approve only if they match.
3. Select one example export to identify its app and folder, or choose a dedicated folder. Enable sync and save a new export there. Older files are skipped. Deleting an original does not delete its PC copy.

If your PC address changes, use **更新电脑地址** on the phone. [Report a problem](https://github.com/Yindfeng/TagSprig/issues) without posting private photos, folder paths or pairing codes.
