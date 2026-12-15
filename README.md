<p align="center">
  <img src="app/src/main/res/drawable-nodpi/bird_portrait.webp" alt="小鸟抱着一张照片" width="80" height="80">
</p>

<h1 align="center">TagSprig</h1>

<p align="center">浏览照片，修图时把参考图留在画布旁。</p>

<p align="center">
  <a href="https://yindfeng.github.io/TagSprig/"><strong>访问官网</strong></a> ·
  <a href="https://yindfeng.github.io/TagSprig/#zh">中文</a> ·
  <a href="https://yindfeng.github.io/TagSprig/#ja">日本語</a> ·
  <a href="https://yindfeng.github.io/TagSprig/#en">English</a>
</p>

## 我为什么做 TagSprig

修一组照片时，有个小问题总让人切回相册。**上一张照片里的树叶，也是这么深的绿吗？** 于是我把参考图做成了一扇小窗。挡住细节就拖到一边，从侧边队列换到下一张，参考图还留在原处。

我想把相册里最多的空间留给照片。横图和竖图各自保留构图，鸢尾紫只用在按钮、选中项和队列把手等细节上。在 Windows 预览版里，屏幕截图、相机照片和游戏拍照各有一排。修图和导出交给你惯用的编辑器。

## 30 秒看一次修图会话

先选一张湖畔秋色作为参考，再挑几张想修的照片。在 Markup 里修完花甸，拉开侧边队列，轻点冰川湖。参考小窗还在原处。

短片展示 Android 开发版。照片页按原比例排列，长按可看日期。修图助手把参考图放大，待修队列只显示缩略图。当前源码已移除搜图、筛选组和后台识别。官网可下载的 0.8.1 仍是旧版，想试用片中的界面可按下方指南构建。

<p align="center">
  <a href="https://yindfeng.github.io/TagSprig/#demo">
    <img src="docs/media/demo-cover.jpg" width="720" alt="播放 TagSprig 开发版修图演示">
  </a>
</p>

<p align="center">
  <a href="https://yindfeng.github.io/TagSprig/#demo"><strong>播放 30 秒短片</strong></a> ·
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
