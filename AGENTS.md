# tagsprig 开发指南

适用于整个仓库。先读本次需求，检查 `git status -sb`、近期提交和相关代码。保留已有改动。遇到文档与实现不一致，先核实分支、构建类型及已发布版本，再修正对应说明。

## 目录与架构

tagsprig 的 Android、Windows 客户端共享许可与样片署名，分别保存本机状态。Android 提供挑片、日历和成片发送，Windows 提供归类和接收，双方都能按需筛选。网站用公开示例演示操作。

| 位置 | 职责与修改入口 |
| --- | --- |
| `app/` | Android 原生 Java 应用。SDK、应用 ID、版本与依赖见 [app/build.gradle](app/build.gradle)，系统入口与权限见 [AndroidManifest.xml](app/src/main/AndroidManifest.xml)。 |
| `windows/` | .NET WPF 桌面版。[TagSprig.csproj](windows/TagSprig.csproj) 定义打包内容，`Directory.Build.props` 将应用和测试的中间文件集中到 `windows/build/`。 |
| `docs/` | GitHub Pages 从 [index.html](docs/index.html) 加载 `showcase/` 的脚本、样式、字幕和示例图。`media/` 存放对外展示的截图、视频与[署名](docs/media/credits.md)。 |
| `gradle/`、`tools/` | Gradle Wrapper 和本机环境脚本。根目录保留标准构建入口、两个启动器、说明和许可文件。 |
| `licenses/` | 两端共用的第三方许可原文。随包清单还依赖根目录的 [LICENSE](LICENSE) 和 [THIRD_PARTY.md](THIRD_PARTY.md)。 |

### Android

从 [app/src/main/java/app/tagsprig/](app/src/main/java/app/tagsprig) 进入。下表的路径均相对这个包。

| 修改内容 | 找哪些文件 | 依赖与边界 |
| --- | --- | --- |
| 页面入口、导航、照片列表 | `GalleryActivity`、`GallerySection`、`GalleryLibrary` | Activity 处理页面切换与系统回调。Library 在后台读取列表。照片在 `PhotoGrid` 中按视口绘制，`PhotoRows` 管理日期、位置与命中测试。最近访问和回收仍使用 RecyclerView。 |
| 挑片 | `PickActivity`、`PickGroups`、`PickDetails`、`SwipePhoto`、`PickTrash` | 仅在主动进入时按批次分组，每批最多 200 张。单张人脸提示在设备上完成，不建立全库索引。左滑保留，右滑待删除，结果页确认后才回收。 |
| 文件夹、导入与回收 | `PhotoFolder`、`LocalPhotos`、`PhotoViewProvider` | 分别负责已授权文件夹、本机副本与状态、向外部查看器共享文件。权限丢失与已确认删除要分开处理。 |
| 日历和日记 | `calendar/PhotoCalendar`、`CalendarDay`、`CalendarPhotos`、`JournalEditor` | 页面处理周月手势，日期计算与存储分离。包根的 `CalendarReminders` 是系统广播入口，通知回到选中日。 |
| 筛选与相册 | `PhotoFilter`、`PhotoCompare` | 照片和挑片共用筛选范围，归类引用本机照片身份。对比只加载当前组的两张。 |
| 智能筛选组 | `SmartActivity`、`SmartEditor`、`SmartRule`、`SmartEngine`、`SmartVision`、`SmartIndex` | 在主应用中按规则匹配。旧图识别需主动开启，识别缓存与相册库、分组规则及排除记录分开。视频只按元数据匹配。回归见 `SmartGroupsTest`。 |
| 分享 | `PhotoActions` | 仅临时授权所选照片。 |
| 智能查找 | `EnhanceActivity`、`EnhanceModel`、`SemanticEngine`、`sync/ModelLink` | 按需获取增强包、校验并在本机排序。两端共用 `app/src/main/assets/enhance.tsv` 的版本、文件顺序、大小和摘要。保持基础识别独立，禁止把可选权重打入应用。 |
| 成片同步 | `sync/SyncActivity`、`PhotoSource`、`ExportSync`、`PhoneLink`、`SyncJob` | 用户主动配对，按样片确定应用和目录，或直接授权专用目录。按来源时先验证媒体所属应用，不写死编辑器或文件名，不自动放宽范围。电脑确认后记账。 |
| 共用能力 | `ui/`、`media/PhotoUris`、`app/src/main/res/` | 主题和控件放在 ui，资源放在 res。多个功能通过 PhotoUris 解析选图结果、读取名称和缩略图，持续授权由使用方管理。 |

测试在 [app/src/androidTest](app/src/androidTest)，按功能包放置。测试照片与声明留在测试集。移动 Android 组件时同步检查清单、显式 Intent、资源引用和相关测试。保持 `app.tagsprig` 的单一启动入口，升级时核对已有授权、存储键和通知能否继续使用。

### Windows

- `MainWindow.xaml` 与 `MainWindow.xaml.cs` 负责导航和窗口状态。`Gallery/PhotoWall` 负责缩放和可见区域缩略图，`PhotoRows` 管理日期和命中测试。`Gallery/` 还管理组合筛选，`PhotoVision` 按需调用系统人脸、OCR 与本地模型，许可见 `Models/MobileNet.txt`。
- `Library/` 负责枚举、路径归类、缩略图和本机状态。`PhotoIndex` 管理文件列表，`PhotoSource` 定义来源规则，`LibraryState` 维护访问和恢复记录。
- `Gallery/EnhancedWindow`、`EnhancementStore` 和 `SemanticEngine` 提供可选的本机智能查找。已配对手机通过 `PhotoReceiver` 的命令 3 获取清单文件，仅在用户明确开启本次共享后可用。测试位于 `tests/Enhance/` 与 `tests/Sync/`。
- `Sync/` 管理接收页面和局域网服务。两端协议变动要同步更新 `tests/Sync/`，复测首次配对、离线补传、校验与重复接收。
- `Assets/` 存图标。`tests/Fixtures/` 存公开测试图片，打包时排除整个测试目录。新用户由添加文件夹开始，升级时沿用已保存的来源范围。`tests/Library/` 和 `tests/State/` 直接编译对应源码，移动文件时检查两个测试工程的引用。

- 智能相册通过 `Gallery/AlbumEditor.cs` 和 `SmartAlbums.cs` 管理，规则及排除记录存于 `Library/SmartAlbum.cs` 与 `LibraryState`。匹配见 `Gallery/AlbumQuery.cs`，手动目录监听见 `FolderChanges.cs`。来源识别继续兼容 FolderTypes 和 SourceEdits。内容识别仅在用户启动后按批执行。回归见 `tests/Library/AlbumTests.cs`。
- 日历位于 `Calendar/`，照片与日记分开存储，提醒由桌面进程处理，验证见 `tests/Calendar/`。
- 两端界面统一显示 tagsprig，保留程序集、应用 ID 和既有目录的大小写。Windows 控件复用 `Controls.xaml`、`Prompt.cs` 和 `Motion.cs`。Android 弹窗与面板复用 `ui/AlbumDialog` 和 `ui/AlbumSheet`，底栏由 `FluidBar` 绘制。普通控件用填充、字重及图标表达选中状态，悬停渐变，按下轻微位移。点击、悬停和聚焦均不加描边。键盘焦点用背景和短标记，保留系统高对比度提示和照片选择语义。动效遵循系统设置。变更控件后分别检查浅深色、键盘焦点和取消路径。

## 开发与清理

在本机从根目录运行 `TagSprig.cmd` 打开 Android Studio，或用 `.\TagSprig.cmd shell` 打开项目终端。桌面版入口为 `TagSprig-Windows.cmd`。保留 Wrapper 对 [windows-env.cmd](tools/windows-env.cmd) 的调用。仓库、构建和一次性工作文件放在 D 盘，沿用项目环境，避免修改系统全局配置。

| 内容 | 存放与处理 |
| --- | --- |
| Android 产物 | `app/build/` 由 Gradle 生成。需要完整重建时，先保留需交付的 APK，再运行 `.\gradlew.bat :app:clean`。 |
| Windows 产物 | `windows/build/` 下的 `bin/` 和 `obj/` 可重建。`TagSprig-Windows/` 是启动器运行目录，`-Zip` 生成便携包。先核实用途，避免误删正在使用的版本。 |
| 本机环境 | `D:\Android\TagSprig` 下分设 `Gradle`、`NuGet`、`AVD`、`Emulator` 和 `Temp`。截图、日志、验证副本放在 `$env:TEMP` 的任务子目录。 |
| 需保护的文件 | 保留 Git 历史、IDE 配置、`local.properties`、签名材料、模拟器数据、原图和恢复副本。桌面用户数据位于 `%LOCALAPPDATA%\TagSprig\Windows`。 |

### 每次任务自动清理

每次开发、测试、打包或制作演示结束后，执行任务的 Agent 主动清理本次产生的一次性文件，无需用户再次提醒。验证失败或提前结束时也要清理，保留排查问题所需的最少材料。

1. **隔离临时文件。** 有临时输出时，在 `D:\Android\TagSprig\Temp` 下新建唯一的任务目录。让本次工具进程的 `TEMP`、`TMP`、`TMPDIR` 和输出路径指向该目录。启动脚本会重设临时路径，启动后核对实际位置。记录工具写到目录外的临时路径，避免与并行任务混用。
2. **先保留交付物。** 把要交付的安装包、成片和报告放到约定位置，核对文件可用及引用有效。可复用测试归入测试目录。删除图片前检查动态文件名和打包规则，确认没有其他版本依赖这些素材。
3. **按本次记录清理。** 关闭本次启动且已用完的工具，清除临时下载与解压副本、测试截图和日志、渲染中间帧、临时浏览器配置及一次性构建副本。脚本用 `finally` 收尾。临时 Git 工作树先检查未提交、未跟踪和被忽略的文件，确认没有需保留的内容后用 `git worktree remove` 移除。
4. **限定范围并复查。** 删除前核对绝对路径、链接和文件归属，只清理本次创建且不再使用的内容，移除已空的任务目录。保留上表所列受保护文件、共享缓存和其他任务的文件。不要整盘扫描删除、清空整个 Temp 或按日期批量删除。交付前复查记录的路径和 `git status -sb`。如有占用、归属不明或需保留的临时文件，说明路径、大小和原因。

## 变更与验证

- 一次改动按功能归档，优先复用已有目录。新增约定要说明原因。长期架构变化更新本文件，操作和设备验证记录维护在[使用指南](docs/getting-started.md)，公开介绍维护在 [README](README.md)。
- 保留原图，照片与日记留在本机。列表按需读取已授权内容，避免后台逐张分析全库。分享时仅给选中的照片临时读取权。
- 界面优先展示照片。次要操作按需收进菜单。只提供浅色和深色两种外观。Android 通过 AlbumPalette.appearance 和 AlbumUi 读取外观。
- 按影响范围选择检查。Android 运行 `.\gradlew.bat :app:assembleDebug :app:lintDebug`，仅连接测试设备时运行 `.\gradlew.bat :app:connectedDebugAndroidTest`。多设备时明确目标。桌面执行[构建与五组测试](docs/getting-started.md#从源码构建桌面版)。
- 从正常入口验证界面。日历关注选中日、图文独立和提醒，回收用样例核对取消、恢复与哈希。分别记录模拟器、真机及待验证项。网页检查窄屏、图片、交互和视频链接。

## 提交与发布

除非用户指定仅本地处理，项目更新按以下流程交付。

1. 核对 `origin` 为 [Yindfeng/TagSprig](https://github.com/Yindfeng/TagSprig)，获取最新提交，确认默认分支为 `main` 并检查保护规则。从最新 `origin/main` 或任务指定的基线创建短期 `codex/` 功能分支。
2. 检查暂存差异和首页说明，提交本次变更并推送功能分支。私照、索引、密钥、个人设置和生成物留在仓库外。
3. 合入 `main`。遇到新提交先合并复测，受保护分支走 PR，避免强推。核实远端提交、首页和相关链接，再执行下方的分支清理，并报告提交、验证结果与保留项。
4. 发布版本时再核对版本号、标签、签名、下载链接和 Release 说明。检查 APK 的 `assets/notices/`、桌面包的 `Notices/` 与素材授权。复用仓库外的正式签名，核验附件 SHA-256、匿名下载和 latest 指向。

### 合并后自动清理分支

每次合并并验证通过后，负责交付的 Agent 自动清理本次任务创建的临时功能分支，无需再次提醒。适用于直接合并和通过 PR 合并。

1. 记录本次功能分支和交付提交的完整 SHA。运行 `git fetch origin --prune`，用 `git merge-base --is-ancestor <交付提交> origin/main` 核实交付提交已进入主线。若采用压缩或变基合并，需从 GitHub 核实对应 PR 已合入 `main`、PR 源提交与记录一致，且合并结果在 `origin/main` 中。无法确认则保留并说明原因。
2. 仅处理本次已完成的功能分支。保护 `main`、受保护或长期保留的分支、其他任务、仍有打开的 PR、未合并提交和正在使用的工作树。若源分支出现新提交、工作区有未保存改动或分支用途不明，暂停清理该分支并报告。
3. PR 合并后先检查 GitHub 是否已自动删除源分支。直接合并或远端仍有分支时，只在远端分支仍指向记录的 SHA 时删除，删除请求须携带预期 SHA，防止误删并发提交。禁止仅按名称或日期批量删除。按上文清理本次临时工作树，确认本地分支无独有提交且未被占用后再安全删除。不要切换其他任务的工作区。
4. 最后执行 `git fetch origin --prune` 和 `git status -sb`，确认远端主线、分支清理结果与工作区状态。分支清理不连带删除 Tag、Release、附件或历史提交。
