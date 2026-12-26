**简体中文** · [English](README.en.md)

<p align="center">
  <img src="app/src/main/res/drawable-nodpi/bird_portrait.webp" alt="小鸟抱着一张照片" width="80" height="80">
</p>

<h1 align="center">tagsprig</h1>

**Android 1.1 正式版** · 从一组连拍中挑出喜欢的照片，贴在日历上，写下这一天。点右上角光圈切换浅色和深色。

<p align="center">手机挑片、记录每一天，修好的照片自动传到电脑。</p>

<p align="center">
  <a href="https://yindfeng.github.io/TagSprig/"><strong>在线体验</strong></a> ·
  <a href="https://yindfeng.github.io/TagSprig/#zh">中文</a> ·
  <a href="https://yindfeng.github.io/TagSprig/#ja">日本語</a> ·
  <a href="https://yindfeng.github.io/TagSprig/#en">English</a>
</p>

[下载 Android 1.1 APK](https://github.com/Yindfeng/TagSprig/releases/download/v1.1/TagSprig-1.1.apk) · [更新说明与校验值](https://github.com/Yindfeng/TagSprig/releases/tag/v1.1) · [安装指南](docs/getting-started.md#在手机上试用) · [Windows 桌面版](docs/getting-started.md#在-windows-上试用)

支持 Android 11 及以上。可从 [0.8.1 正式版](https://github.com/Yindfeng/TagSprig/releases/tag/v0.8.1) 直接升级。升级前请留意，1.1 已移除旧版悬浮参考图、待修队列及多色主题。[下载 Windows 1.1 x64 便携包](https://github.com/Yindfeng/TagSprig/releases/download/v1.1/tagsprig-Windows-v1.1-x64.zip)，完整解压后运行 `TagSprig.exe`。

## 让照片，回到生活里。

[打开摄影空间](https://yindfeng.github.io/TagSprig/)，把散落的照片卷进手机，左滑留下喜欢的一张。可以用同一组样片[建智能相册](https://yindfeng.github.io/TagSprig/#zh/albums)、[按画面查找](https://yindfeng.github.io/TagSprig/#zh/search)，或[试一次离线补传](https://yindfeng.github.io/TagSprig/#zh/sync)。网页使用公开样片，不会读取你的设备或执行真实识别。

## 成片同步到 Windows

在 Windows 版「手机同步」选择接收位置，手机从「相册 → 电脑同步」配对，点「选一张成片识别来源」指定保存照片的应用和目录。也可以直接选专用文件夹，让多个应用往里面存图。此后在同一局域网保存新成片，电脑运行 tagsprig 时就能接收。默认关闭，开启时跳过已有照片。离线时请保留待传文件，恢复连接后会补传。手机删图不影响电脑副本。

[配对和导出步骤](docs/getting-started.md#手机成片同步到-windows) · [设计任务书](docs/photo-flow-brief.md)

## 智能查找

Android 和 Windows 的基础识别随应用提供。打开「智能查找」可自选安装约 191 MB 的 Chinese-CLIP 增强包，用中文描述画面，或选一张参考图找相似照片。可直接下载，也可由已配对的 Windows 电脑通过局域网提供。查找在本机分批执行，照片和查询内容留在设备上。[获取和移除增强包](docs/getting-started.md#智能查找)

## 智能筛选组

Android 1.1 在「相册 → 智能筛选组」里可用日期、截图、文件夹、画面内容和图片中的文字组合规则。例如把「截图」和「图片文字包含取件」放在一起。识别在本机进行，已有照片需要主动点「扫描旧照片」。[使用方法和范围](docs/getting-started.md#智能筛选组)

## 挑片

在「照片」点 **筛选**，按时间、文件夹、格式、画幅或大小缩小范围。进入底栏 **挑片**，按相似程度或拍摄场次分组。**左滑保留，右滑标记待删除**，双击可放大看细节。同屏对比时可以同步缩放。保留项能批量分享或存入「已挑选」，回收要再确认。

<p align="center">
  <img src="docs/media/pick-groups.png" width="40%" alt="浅色模式下按画面相似度分组的照片">
  <img src="docs/media/pick-photo.png" width="40%" alt="深色模式下单张挑片，左滑保留，右滑删除">
</p>

分组在手机上完成，每批最多 200 张。打开单张时，应用可提示可能闭眼或面部细节偏少。手机和 Windows 各自保存外观偏好。

[挑片操作指南](docs/getting-started.md#挑片) · [截图与样例来源](docs/media/credits.md#挑片)

## 照片日历

在 Android 版点 **日历**，选一天看大图。**向下滑展开整月，在日期区向上滑收回一周**，刚才选的日期会一直保留。想看看去年这一天的风景，点「往年今天」里的年份。

<p align="center">
  <a href="https://yindfeng.github.io/TagSprig/#zh/journal"><img src="docs/media/calendar-week.png" width="42%" alt="周视图，元旦的富士山照片、日记和往年今天"></a>
  <a href="https://yindfeng.github.io/TagSprig/#zh/journal"><img src="docs/media/calendar-month.png" width="42%" alt="下滑后的整月视图，仍选中元旦"></a>
</p>

每天可以贴一张照片、写一篇日记，也可以只选其中一项，或单纯看看阳历、农历和节日。照片副本和文字分开保存在本机。点铃铛，还能给将来的拍摄设一次提醒。

[在线试试日历](https://yindfeng.github.io/TagSprig/#zh/journal) · [在线试试挑片](https://yindfeng.github.io/TagSprig/#zh/pick) · [使用指南](docs/getting-started.md#照片日历)

截图来自 Android 17 模拟器，使用[公开示例照片](docs/media/credits.md)。

最近访问和最近回收可以从「相册」打开，也能在「底栏设置」里分别打开。

## Windows 智能相册

把文件夹拖进窗口，再点「智能相册」旁的 ＋。例如在文件名中填「冰川，秋色」，两种关键词都能命中。也可以组合日期、路径、画幅和排除条件。画面和文字识别由你主动开启。相册保存规则，同一张照片可以出现在多个相册里，删除相册保留原图。[规则与使用范围](docs/getting-started.md#从文件夹到智能相册)

## 我为什么做 tagsprig

照片散在不同设备和目录里，我希望能靠拍摄时间、照片内容或一句记得的文字找到它。长按手机里的照片可以分享，电脑上右键照片可以查看所在文件夹。

我想把相册里最多的空间留给照片。双指可以切换照片网格密度，电脑上也能按住 Ctrl 滚动滚轮。缩略图居中裁切，点开查看完整原图。浅色用暖白，深色用炭灰，绿色标示主要操作和选中项。在 Windows 上，添加一个文件夹后，点「智能相册」旁的 ＋ 就能按自己的规则整理照片。修图和导出交给你惯用的编辑器。

## 参与开发

从[目录与架构](AGENTS.md#目录与架构)找到功能对应的源码和测试，再按[开发指南](docs/getting-started.md#在-windows-上继续开发)运行 Android 或[构建 Windows 桌面版](docs/getting-started.md#从源码构建桌面版)。

## 开源与授权

tagsprig 的自有代码采用 [MIT 许可证](LICENSE)。欢迎修改、再发布和商用。分发代码副本或其中的实质性部分时，请保留版权声明和完整许可文本。

小鸟图标、照片和演示音视频不随代码一并授权。第三方组件各有使用条款，详见[第三方声明](THIRD_PARTY.md)与[素材署名](docs/media/credits.md)。

<sub>Android is a trademark of Google LLC.</sub>
