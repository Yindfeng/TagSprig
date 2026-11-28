# TagSprig

一款保留原图的安卓相册整理助手。0.5.0 可以直接用中文描述画面，例如「在绿茵场上踢足球」「玫瑰花的微距特写」或「近7天的甜美学生风」。日期、颜色、黑白、人像、图片类型和图中文字可以组合筛选。照片页菜单中的「修图助手」可固定一张悬浮参考图，一次选入 3～5 张待修图，修图时从边缘抽屉手动选下一张。底部可切换照片、筛选组、最近访问与最近回收。模型随包安装，识别与检索均在手机上运行。

| 我想做什么 | 从哪里开始 |
| --- | --- |
| 安装到手机 | 用 Android Studio 运行本分支，或执行 `.\gradlew.bat :app:installDebug`，支持 Android 11 及以上 |
| 复测旧版 | [0.1.1 测试包](releases/v0.1.1/TagSprig-0.1.1.apk) |
| 在电脑上开发、在手机上复测 | [安装、开发与测试](docs/getting-started.md) |
| 调整首页、查询或识别规则 | [首页与照片组](app/src/main/java/app/tagsprig/GalleryActivity.java)、[查询解析](app/src/main/java/app/tagsprig/PhotoQuery.java)、[画面识别](app/src/main/java/app/tagsprig/PhotoAnalyzer.java) |
| 查看相册权限 | [AndroidManifest.xml](app/src/main/AndroidManifest.xml) |
| 查看版本号和支持的系统版本 | [app/build.gradle](app/build.gradle) |

## 版本管理

用 Android Studio 打开本目录。日常修改集中在 app/src，使用说明放在 docs，对应版本的测试安装包放在 releases。Gradle 构建工具放在 gradle，自动生成的 app/build 由 Git 忽略。

在 Android Studio 的 **Commit** 窗口可以逐个文件查看改动，填写说明后提交。在 **Git → Log** 中可以浏览历史或比较两个版本。标签 v0.1.1 对应本仓库的首个版本快照。
