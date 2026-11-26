# 拾序 TagSprig

一款保留原图的安卓相册整理助手。当前测试版 0.1.1 支持按日期、截图类型和文件名筛选，并保存为动态照片组。

| 我想做什么 | 从哪里开始 |
| --- | --- |
| 安装到手机 | [0.1.1 测试包](releases/v0.1.1/TagSprig-0.1.1.apk)，支持 Android 11 及以上 |
| 在电脑上开发、在手机上复测 | [安装、开发与测试](docs/getting-started.md) |
| 调整首页、筛选或照片组 | [GalleryActivity.java](app/src/main/java/app/tagsprig/GalleryActivity.java)，依次查找 onCreate、applyFilter、saveGroup |
| 查看相册权限 | [AndroidManifest.xml](app/src/main/AndroidManifest.xml) |
| 查看版本号和支持的系统版本 | [app/build.gradle](app/build.gradle) |

## 版本管理

用 Android Studio 打开本目录。日常修改集中在 app/src，使用说明放在 docs，对应版本的测试安装包放在 releases。Gradle 构建工具放在 gradle，自动生成的 app/build 由 Git 忽略。

在 Android Studio 的 **Commit** 窗口可以逐个文件查看改动，填写说明后提交。在 **Git → Log** 中可以浏览历史或比较两个版本。标签 v0.1.1 对应本仓库的首个版本快照。
