<p align="center">
  <img src="app/src/main/res/drawable-nodpi/bird_portrait.webp" alt="小鸟抱着一张照片" width="80" height="80">
</p>

<h1 align="center">TagSprig</h1>

<p align="center">浏览照片，叠着旧照重拍，修图时让参考图留在画布旁。</p>

<p align="center">
  <a href="https://yindfeng.github.io/TagSprig/"><strong>访问官网</strong></a> ·
  <a href="https://yindfeng.github.io/TagSprig/#zh">中文</a> ·
  <a href="https://yindfeng.github.io/TagSprig/#ja">日本語</a> ·
  <a href="https://yindfeng.github.io/TagSprig/#en">English</a>
</p>

## 我为什么做 TagSprig

修一组照片时，有个小问题总让人切回相册。**上一张照片里的树叶，也是这么深的绿吗？** 于是我把参考图做成了一扇小窗。挡住细节就拖到一边，从侧边队列换到下一张，参考图还留在原处。

我想把相册里最多的空间留给照片。横图和竖图各自保留构图，鸢尾紫只用在按钮、选中项和队列把手等细节上。在 Windows 预览版里，屏幕截图、相机照片和游戏拍照各有一排。修图和导出交给你惯用的编辑器。

## 再看一眼 · 42 秒看 TagSprig

从相册里找回一张湖景照，再看同一座冰川相隔 105 年的变化。拍摄前，调节旧照的透明度来对齐山脊。拍摄后，拖动分界线对比。最后在 Markup 里换一张照片，悬浮参考图仍在原处。

[03 秒 · 浏览照片](https://yindfeng.github.io/TagSprig/#demo/zh/3) · [09 秒 · 最近回收](https://yindfeng.github.io/TagSprig/#demo/zh/9) · [15 秒 · 取景叠图](https://yindfeng.github.io/TagSprig/#demo/zh/15) · [24 秒 · 重拍对比](https://yindfeng.github.io/TagSprig/#demo/zh/24) · [30 秒 · 悬浮修图](https://yindfeng.github.io/TagSprig/#demo/zh/30)

短片使用 Android 模拟器的开发版画面和 USGS 公开影像。**旧照重拍仅限 Debug 构建**。官网下载的 0.8.1 仍为旧版。当前源码已移除搜图、筛选组和后台识别。

<p align="center">
  <a href="https://yindfeng.github.io/TagSprig/#demo">
    <img src="docs/media/demo-cover.jpg" width="720" alt="播放 TagSprig 开发版演示《再看一眼》">
  </a>
</p>

<p align="center">
  <a href="https://yindfeng.github.io/TagSprig/#demo"><strong>播放 42 秒短片</strong></a> ·
  <a href="docs/getting-started.md#在手机上试用">Android™ 指南</a> ·
  <a href="docs/getting-started.md#在-windows-上试用">Windows 预览版</a> ·
  <a href="docs/media/credits.md">素材来源</a>
</p>

## Android 实验功能

在 TagSprig 底部点 **旧照重拍**，直接拍下眼前的场景。拍完后，应用从已授权的系统相册中最多比对 48 张缩略图，优先找往年今天的照片。找到相似画面后，顶部会并排显示两个拍摄时间，左右拖动分界线就能看变化。

也可以先选一张旧照，调低透明度，对准桌角或窗框再拍。两种用法都在同一个应用里，目前仅限 Android Debug 构建。[运行与验证说明](docs/getting-started.md#旧照重拍)

## 开源与授权

TagSprig 的自有代码采用 [MIT 许可证](LICENSE)。欢迎修改、再发布和商用。分发代码副本或其中的实质性部分时，请保留版权声明和完整许可文本。

小鸟图标、照片和演示音视频不随代码一并授权。第三方组件各有使用条款，详见[第三方声明](THIRD_PARTY.md)与[素材署名](docs/media/credits.md)。

<sub>Android is a trademark of Google LLC.</sub>
