<p align="center">
  <img src="app/src/main/res/drawable-nodpi/bird_portrait.webp" alt="小鸟抱着一张照片" width="96" height="96">
</p>

<h1 align="center">TagSprig</h1>

<p align="center">用中文找回照片，把参考图留在修图画布旁。</p>

<p align="center">
  <a href="https://yindfeng.github.io/TagSprig/#zh">中文演示</a> ·
  <a href="https://yindfeng.github.io/TagSprig/#ja">日本語</a> ·
  <a href="https://yindfeng.github.io/TagSprig/#en">English</a>
</p>

<p align="center">
  <a href="https://github.com/Yindfeng/TagSprig/releases/download/v0.8.1/TagSprig-0.8.1.apk"><strong>下载 Android 版</strong></a> ·
  <a href="docs/getting-started.md#在-windows-上试用">Windows 桌面预览版</a> ·
  <a href="https://github.com/Yindfeng/TagSprig/releases/latest">版本说明</a> ·
  <a href="docs/getting-started.md">使用指南</a>
</p>

<p align="center">0.8.1 · Android 11 及以上 · 本机识别与搜索</p>

## 在 Windows 上按来源找图

**屏幕截图、相机照片、游戏拍照**分开展示。可搜「昨天的截图」「相机照片 蓝色」「游戏拍照 雪山」，也可进入一类，按存图文件夹继续筛选。自动分类会跳过常见软件素材和缓存。找不到某款游戏的照片时，用「添加文件夹 → 添加到游戏拍照」指定它保存照片的位置。分类不会移动磁盘上的文件。

![Windows 桌面预览版，在相机照片分类浏览六张示例照片](docs/media/windows-gallery.png)

Windows x64 预览版提供源码启动器 [TagSprig-Windows.cmd](TagSprig-Windows.cmd)。首次构建需要开发环境，打包后解压即可运行。搜索、筛选组、参考小窗、最近访问和回收副本都留在本机。[试用与构建](docs/getting-started.md#在-windows-上试用) · [示例照片来源](docs/media/credits.md)

## 48 秒演示

[![观看有声演示：中文找图、悬浮对照修图，以及飞行模式下的本机搜索](docs/media/demo-cover.jpg)](https://github.com/Yindfeng/TagSprig/raw/refs/heads/codex/quick-reference/docs/media/TagSprig-demo.mp4)

输入「瀑布」，保存这组条件，再把参考图留在 Markup 的画布旁，边对照边裁剪。**00:35 起是离线搜索实录。** 模拟器在飞行模式下关闭了 Wi-Fi，重新打开 TagSprig，输入「冰川」就找到了本机的冰川湖照片。TagSprig 在本机识别和搜索照片，正式版 APK 无联网权限。

[下载有声演示（1080p MP4）](https://github.com/Yindfeng/TagSprig/raw/refs/heads/codex/quick-reference/docs/media/TagSprig-demo.mp4) · [照片与录屏来源](docs/media/credits.md)

## 在相册里找图，在编辑器里对照

<p align="center">
  <img src="docs/media/gallery.webp" width="290" alt="TagSprig 照片页，四张自然风景照片按原有比例展示">
  &nbsp;
  <img src="docs/media/retouch.webp" width="290" alt="模拟器实录：秋色湖岸参考图固定在左上角，从边缘队列切换 Markup 中的花甸、瀑布和冰川湖照片">
</p>

照片页截图与动图均取自 0.7.1 版 Android 模拟器演示，动图为录屏节选。录屏中，左上角的秋色湖岸是参考图，中央是 Markup 正在编辑的照片。点开右侧把手，选中哪张，队列就把哪张交给编辑器。[下载 MP4 录屏](https://github.com/Yindfeng/TagSprig/releases/download/v0.7.1/TagSprig-retouch.mp4) · [示例照片来源](docs/media/credits.md)

在「照片」页点右上角「⋯」→「主题颜色」，可从鸢尾紫、海蓝、松绿、玫瑰红和琥珀棕中选一种。按钮、选中的导航项和修图队列把手会跟随配色，下次打开仍保留。

### 用自己的话找照片

在搜索框输入「近7天的甜美系照片」，或用「文字：车票」查照片里出现的字。时间、颜色、图片类型和关键词可以组合，常用条件可以保存到「筛选组」。轻点结果会打开手机的看图应用，最近打开的照片可以从「最近访问」找回。

### 用同一张参考图修一组照片

从底部「修图助手」选一张参考图，再一次选入 1～10 张待修图。参考小窗可以拖动、缩放或隐藏。边缘把手和抽屉标题都可以拖动，松手后就近贴边并记住位置。会话中展开抽屉，点「换参考图」即可继续使用原队列。首次交图时选编辑器，之后手动点下一张即可。上次选用和在 TagSprig 常用的应用排在前面，「更多应用与入口」可查看完整列表。修图和导出都在编辑器里完成，结束会话会同时关闭小窗和队列。

不同编辑器接收图片后的行为可能不同。已在模拟器上验证 Markup 在打开状态下切换待修图；用户提供的醒图截图显示「暂不支持该系统的快捷导入」，该设备上未确认能直达编辑页。[编辑器验证步骤](docs/getting-started.md#使用修图助手)

### 访问和恢复原图

授权相册，或连接一个常用照片文件夹。长按照片选「移入最近回收」，可在「最近回收」还原；共享照片需要系统同意时会显示 Android 的提示。搜索、识别和恢复副本均保存在本机。鸿蒙卓易通的文件夹访问提供了操作指引，仍待真机验证。[照片权限与卓易通说明](docs/getting-started.md#鸿蒙卓易通里选择照片)

## 安装与开发

手机可从 GitHub Releases 下载签名 APK。Windows 开发机双击仓库根目录的 `TagSprig.cmd` 打开 Android Studio，选择 JDK 17 后运行 `app`。有 D 盘时，项目启动器和 Gradle 默认使用 D 盘的模拟器、构建缓存和临时目录。首次构建需要下载依赖与随包模型。

[安装与测试](docs/getting-started.md) · [项目开发约定](AGENTS.md) · [构建配置](app/build.gradle) · [应用权限](app/src/main/AndroidManifest.xml) · [历史版本](https://github.com/Yindfeng/TagSprig/releases)
