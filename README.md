<p align="center">
  <img src="app/src/main/res/drawable-nodpi/bird_portrait.webp" alt="小鸟抱着一张照片" width="80" height="80">
</p>

<h1 align="center">TagSprig</h1>

<p align="center">把照片贴进日历，叠着旧照重拍，修图时让参考图留在手边。</p>

<p align="center">
  <a href="https://yindfeng.github.io/TagSprig/"><strong>在线体验</strong></a> ·
  <a href="https://yindfeng.github.io/TagSprig/#zh">中文</a> ·
  <a href="https://yindfeng.github.io/TagSprig/#ja">日本語</a> ·
  <a href="https://yindfeng.github.io/TagSprig/#en">English</a>
</p>

## 同一座山，两种天色。

在[河口湖畔拖动分界线](https://yindfeng.github.io/TagSprig/#zh)，看看云影怎样掠过山顶。也可以[叠上旧照按快门](https://yindfeng.github.io/TagSprig/#zh/overlay)、[给日历贴照片](https://yindfeng.github.io/TagSprig/#zh/journal)，或[拖着参考图换下一张](https://yindfeng.github.io/TagSprig/#zh/edit)。网页用示例照片模拟开发版操作，无需安装。

## 再拍一次 · 40 秒看 TagSprig

一趟旅行拍了几百张。哪一张，你想再拍一次？把它贴到日历上，约好重访的日子。到了湖边，叠上旧照对齐山顶，再拖动分界线，看看两次的天色有什么不同。

<p align="center">
  <a href="https://yindfeng.github.io/TagSprig/#demo"><img src="docs/media/revisit.jpg" width="720" alt="播放 TagSprig 短片《再拍一次》，湖面倒映着富士山"></a>
</p>

[播放全片](https://yindfeng.github.io/TagSprig/#demo) · [09 秒 贴照片和设提醒](https://yindfeng.github.io/TagSprig/#demo/zh/9) · [14 秒 往年今天](https://yindfeng.github.io/TagSprig/#demo/zh/14) · [18 秒 取景叠图](https://yindfeng.github.io/TagSprig/#demo/zh/18) · [23 秒 滑动对比](https://yindfeng.github.io/TagSprig/#demo/zh/23) · [28 秒 悬浮修图](https://yindfeng.github.io/TagSprig/#demo/zh/28)

短片展示 Android 开发版，用公开照片演示重拍。官网下载的 0.8.1 尚未包含日历和旧照重拍。[从源码安装](docs/getting-started.md#在手机上试用) · [Windows 预览版](docs/getting-started.md#在-windows-上试用) · [素材来源](docs/media/credits.md)

## 照片日历

在 Android 源码版里，点 **日历** 选一天，整月就收成一周。阳历、星期、农历和节日都在照片上方。点「贴照片」留下一张图，或点「写日记」记两行字。也可以什么都不填，只翻翻日历。

每天一张照片、一篇日记，分开保存在本机。点「往年今天」能看到去年同一天写的字和贴的照片。想约好下次拍摄时间，点右上角的铃铛。

最近访问和最近回收默认收在「照片」的「⋯」里，也能在「底栏设置」里分别打开。

[使用照片日历](docs/getting-started.md#照片日历)

## 我为什么做 TagSprig

修一组照片时，有个小问题总让人切回相册。**上一张照片里的树叶，也是这么深的绿吗？** 于是我把参考图做成了一扇小窗。挡住细节就拖到一边，从侧边队列换到下一张，参考图还留在原处。

我想把相册里最多的空间留给照片。横图和竖图各自保留构图，鸢尾紫只用在按钮、选中项和队列把手等细节上。在 Windows 预览版里，屏幕截图、相机照片和游戏拍照各有一排。修图和导出交给你惯用的编辑器。

## Android 实验功能

在 TagSprig 底部点 **旧照重拍**，直接拍下眼前的场景。拍完后，应用从已授权的系统相册中最多比对 48 张缩略图，优先找往年今天的照片。找到相似画面后，顶部会并排显示两个拍摄时间，左右拖动分界线就能看变化。

也可以先选一张旧照，调低透明度，对准桌角或窗框再拍。两种用法都在同一个应用里，目前仅限 Android Debug 构建。[运行与验证说明](docs/getting-started.md#旧照重拍)

## 开源与授权

TagSprig 的自有代码采用 [MIT 许可证](LICENSE)。欢迎修改、再发布和商用。分发代码副本或其中的实质性部分时，请保留版权声明和完整许可文本。

小鸟图标、照片和演示音视频不随代码一并授权。第三方组件各有使用条款，详见[第三方声明](THIRD_PARTY.md)与[素材署名](docs/media/credits.md)。

<sub>Android is a trademark of Google LLC.</sub>
