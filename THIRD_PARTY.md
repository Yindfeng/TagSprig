# TagSprig 代码与第三方声明

Copyright (c) 2026 Yindfeng

根目录的 [MIT 许可证](LICENSE) 适用于 TagSprig 自行编写的 Android™、Windows、网页、构建脚本和测试代码。原有第三方文件保留各自的版权声明和许可。MIT 许可不涵盖项目名称、标识、插画、照片、视频、音频、模型或文档中的其他素材，也不授予以项目或第三方名义背书的权利。

## 图片识别与检索

| 组件 | 来源和适用说明 |
| --- | --- |
| Chinese-CLIP | OFA-Sys 的[源码许可](https://github.com/OFA-Sys/Chinese-CLIP/blob/master/MIT-LICENSE.txt)为 MIT。[上游对预训练模型商用的答复](https://github.com/OFA-Sys/Chinese-CLIP/issues/234#issuecomment-1972454118)也指向该许可。项目保留了[原版权与许可声明](app/src/main/assets/notices/Chinese-CLIP-LICENSE.txt)。 |
| 量化 ONNX 模型与词表 | 两端使用 [Xenova 转换版本](https://huggingface.co/Xenova/chinese-clip-vit-base-patch16/tree/f26904860903e70e050b8f48255e5f48401816e9)。[构建脚本](app/visual-model.gradle)固定版本并校验 SHA-256。该版本的模型卡未单列转换文件的许可，重新分发前请核对上游对所用文件的授权。 |
| Microsoft ONNX Runtime 1.22.0 | [MIT 许可与版权声明](app/src/main/assets/notices/ONNX-Runtime-LICENSE.txt)及[第三方声明](app/src/main/assets/notices/ONNX-Runtime-ThirdPartyNotices.txt)来自 [Microsoft.ML.OnnxRuntime 1.22.0](https://www.nuget.org/packages/Microsoft.ML.OnnxRuntime/1.22.0)。[上游版本](https://github.com/microsoft/onnxruntime/tree/v1.22.0) |
| Google ML Kit | 手机上的文字识别、图像标注和人脸检测使用 Google ML Kit，适用 [ML Kit 条款与隐私说明](https://developers.google.com/ml-kit/terms)。 |

## 应用与构建工具

| 组件 | 来源和适用说明 |
| --- | --- |
| AndroidX RecyclerView 1.4.0、Gradle Wrapper 8.9 | [AndroidX](https://github.com/androidx/androidx/blob/androidx-main/LICENSE.txt) 与 [Gradle](https://github.com/gradle/gradle/blob/v8.9.0/LICENSE) 的相关代码采用 [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)。本项目的 Windows Wrapper 脚本增加了本机开发目录配置。 |
| Android 实验构建的 CameraX 1.4.2、Activity 1.9.3 | 取景、照片拍摄和系统选图使用 [AndroidX](https://github.com/androidx/androidx/blob/androidx-main/LICENSE.txt)，采用 Apache License 2.0。许可文本随 APK 保存在 `assets/notices/Apache-2.0.txt`。 |
| .NET 与 WPF | 参见 [.NET Runtime](https://github.com/dotnet/runtime/blob/main/LICENSE.TXT) 和 [WPF](https://github.com/dotnet/wpf/blob/main/LICENSE.TXT) 的授权。独立发布包还包含运行时提供的第三方代码。 |
| Microsoft.Data.Sqlite.Core 10.0.8 | [NuGet 包](https://www.nuget.org/packages/Microsoft.Data.Sqlite.Core/10.0.8)采用 [MIT 许可](https://github.com/dotnet/efcore/blob/v10.0.8/LICENSE.txt)。© Microsoft Corporation. All rights reserved. |
| SQLitePCLRaw.provider.winsqlite3 2.1.11 | [NuGet 包](https://www.nuget.org/packages/SQLitePCLRaw.provider.winsqlite3/2.1.11)采用 [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)。Copyright 2014–2024 SourceGear, LLC. |

## 图标、照片与演示

- [素材来源与署名](docs/media/credits.md)记录了项目方提供的小鸟原画、网页生成背景、NPGallery 示例照片、录屏、配乐和音效。公有领域照片的状态以各条原始记录为准。
- [测试图片声明](app/src/androidTest/assets/NOTICE.txt)列出 Android 和 Windows 识别测试使用的花卉照片与 NASA 人像。测试图片不随正式应用发布。
- Android is a trademark of Google LLC. GitHub、Windows 及其他第三方名称和标志归相应权利人所有。

本页列出主要组件。分发修改版时，请按实际包含的依赖、模型和素材核对许可，保留适用的版权、许可与 NOTICE 文件。版本可查阅 [Android 构建配置](app/build.gradle)和 [Windows 工程](windows/TagSprig.csproj)。
