# TagSprig 代码与第三方声明

Copyright (c) 2026 Yindfeng

根目录的 [MIT 许可证](LICENSE) 适用于 TagSprig 自行编写的 Android™、Windows、网页、构建脚本和测试代码。原有第三方文件保留各自的版权声明和许可。MIT 许可不涵盖项目名称、标识、插画、照片、视频、音频、模型或文档中的其他素材，也不授予以项目或第三方名义背书的权利。

## 应用与构建工具

| 组件 | 来源和适用说明 |
| --- | --- |
| AndroidX RecyclerView 1.4.0、Gradle Wrapper 8.9 | [AndroidX](https://github.com/androidx/androidx/blob/androidx-main/LICENSE.txt) 与 [Gradle](https://github.com/gradle/gradle/blob/v8.9.0/LICENSE) 的相关代码采用 [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)。[许可文本](licenses/Apache-2.0.txt)随 APK 保存在 `assets/notices/Apache-2.0.txt`。本项目的 Windows Wrapper 脚本增加了本机开发目录配置。 |
| Google ML Kit Face Detection 16.1.7 | Android 挑片页和智能筛选组使用[随应用打包的人脸检测组件和模型](https://developers.google.com/ml-kit/vision/face-detection/android)，在设备上处理当前照片或按规则匹配的照片。SDK、模型及相关 Google 组件按各自条款提供，参见 [ML Kit 条款与隐私说明](https://developers.google.com/ml-kit/terms)及 [Google APIs 服务条款](https://developers.google.com/terms)。 |
| Google ML Kit 中文文字识别 16.0.1、图像标签 17.0.9 | 智能筛选组通过官方 [Text Recognition](https://developers.google.com/ml-kit/vision/text-recognition/v2/android) 和 [Image Labeling](https://developers.google.com/ml-kit/vision/image-labeling/android) 随包 SDK 在设备上处理图片。SDK 及内置模型适用 [ML Kit 条款与隐私说明](https://developers.google.com/ml-kit/terms) 和 [Google APIs 服务条款](https://developers.google.com/terms)，不纳入本项目 MIT 许可，不单独提取或再分发权重。SDK 可能发送性能及使用统计，照片、识别文字和结果不发送给 Google。 |
| .NET 与 WPF | 参见 [.NET Runtime](https://github.com/dotnet/runtime/blob/main/LICENSE.TXT) 和 [WPF](https://github.com/dotnet/wpf/blob/main/LICENSE.TXT) 的授权。独立发布包还包含运行时提供的第三方代码。 |

## 图标、照片与演示

- [素材来源与署名](docs/media/credits.md)记录了项目方提供的小鸟原画、网页照片、NPGallery 示例照片、界面演示、配乐和音效。公有领域照片的状态以各条原始记录为准。
- [测试图片声明](app/src/androidTest/assets/NOTICE.txt)列出 Android 照片恢复测试使用的 NASA 人像。测试图片不随正式应用发布。
- Android is a trademark of Google LLC. GitHub、Windows 及其他第三方名称和标志归相应权利人所有。

本页列出主要组件。分发修改版时，请按实际包含的依赖和素材核对许可，保留适用的版权、许可与 NOTICE 文件。版本可查阅 [Android 构建配置](app/build.gradle)和 [Windows 工程](windows/TagSprig.csproj)。
