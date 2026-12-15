# TagSprig 代码与第三方声明

Copyright (c) 2026 Yindfeng

根目录的 [MIT 许可证](LICENSE) 适用于 TagSprig 自行编写的 Android™、Windows、网页、构建脚本和测试代码。原有第三方文件保留各自的版权声明和许可。MIT 许可不涵盖项目名称、标识、插画、照片、视频、音频、模型或文档中的其他素材，也不授予以项目或第三方名义背书的权利。

## 应用与构建工具

| 组件 | 来源和适用说明 |
| --- | --- |
| AndroidX RecyclerView 1.4.0、Gradle Wrapper 8.9 | [AndroidX](https://github.com/androidx/androidx/blob/androidx-main/LICENSE.txt) 与 [Gradle](https://github.com/gradle/gradle/blob/v8.9.0/LICENSE) 的相关代码采用 [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)。本项目的 Windows Wrapper 脚本增加了本机开发目录配置。 |
| Android 实验构建的 CameraX 1.4.2、Activity 1.9.3、ExifInterface 1.3.2 | 取景、照片拍摄、系统选图和拍摄时间读取使用 [AndroidX](https://github.com/androidx/androidx/blob/androidx-main/LICENSE.txt)，采用 Apache License 2.0。许可文本随 APK 保存在 `assets/notices/Apache-2.0.txt`。 |
| .NET 与 WPF | 参见 [.NET Runtime](https://github.com/dotnet/runtime/blob/main/LICENSE.TXT) 和 [WPF](https://github.com/dotnet/wpf/blob/main/LICENSE.TXT) 的授权。独立发布包还包含运行时提供的第三方代码。 |

## 图标、照片与演示

- [素材来源与署名](docs/media/credits.md)记录了项目方提供的小鸟原画、网页生成背景、NPGallery 示例照片、录屏、配乐和音效。公有领域照片的状态以各条原始记录为准。
- [测试图片声明](app/src/androidTest/assets/NOTICE.txt)列出 Android 照片恢复测试使用的 NASA 人像。测试图片不随正式应用发布。
- Android is a trademark of Google LLC. GitHub、Windows 及其他第三方名称和标志归相应权利人所有。

本页列出主要组件。分发修改版时，请按实际包含的依赖和素材核对许可，保留适用的版权、许可与 NOTICE 文件。版本可查阅 [Android 构建配置](app/build.gradle)和 [Windows 工程](windows/TagSprig.csproj)。
