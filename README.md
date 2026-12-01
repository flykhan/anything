<img src="store/assets/icon-512.png" width="68" height="68" alt="Anything 应用图标">

# Anything for Android · 中文版

**中文** | [English](README.en.md)

按文件名搜索手机里的东西，打开结果后直接处理，不用在几个 App 之间来回跳。两个文件夹并排浏览，看清什么占用了空间，扫文档，编辑后另存副本而不覆盖原件。

**Android 8.0+ · 版本 1.0.3**

[![下载 Anything](docs/readme/download-standard.svg)](https://github.com/flykhan/anything/releases/latest)

[更新说明](https://github.com/flykhan/anything/releases/latest) · [SHA-256 校验值](https://github.com/flykhan/anything/releases/latest) · [使用指南](GUIDE.md)

> 本仓库是 [shamrat05/anything](https://github.com/shamrat05/anything) 的中文翻译版（fork），只发布中文界面版，签名也由本仓库自行生成，因此和上游版签名不同，覆盖安装会冲突。以后本仓库的新版本可以直接覆盖安装。

## 截图

截图来自 1.0.3 build 5，使用示例文件。点击图片可看大图。

| 搜索 | 文件 | 存储地图 |
| --- | --- | --- |
| <a href="docs/readme/search.png"><img src="docs/readme/search.png" width="220" alt="带文件类型图标的索引式文件名搜索"></a> | <a href="docs/readme/files.png"><img src="docs/readme/files.png" width="220" alt="本地文件夹与文件，带格式图标"></a> | <a href="docs/readme/storage-map.png"><img src="docs/readme/storage-map.png" width="220" alt="示例文件夹按体积着色的存储地图"></a> |

<details>
<summary>更多界面：文件操作、预览、清理和 Anything 工具</summary>

| 文件夹树 | 双窗格文件 | 文件操作 |
| --- | --- | --- |
| <a href="docs/readme/folder-tree.png"><img src="docs/readme/folder-tree.png" width="220" alt="文件夹树与位置选择器"></a> | <a href="docs/readme/two-pane-files.png"><img src="docs/readme/two-pane-files.png" width="220" alt="两个独立的文件窗格，各显示示例文件夹"></a> | <a href="docs/readme/file-actions.png"><img src="docs/readme/file-actions.png" width="220" alt="选中示例文件后的上下文操作"></a> |

| 图片预览 | 音频播放器 | 清理 |
| --- | --- | --- |
| <a href="docs/readme/photo-preview.png"><img src="docs/readme/photo-preview.png" width="220" alt="带缩放控制的图片预览"></a> | <a href="docs/readme/audio-player.png"><img src="docs/readme/audio-player.png" width="220" alt="带时间轴和控制按钮的音频播放器"></a> | <a href="docs/readme/cleaner.png"><img src="docs/readme/cleaner.png" width="220" alt="清理界面，展示完全重复文件的检查结果"></a> |

| Anything 工具 | 文档扫描 | PDF 转 Word |
| --- | --- | --- |
| <a href="docs/readme/anything-tools.png"><img src="docs/readme/anything-tools.png" width="220" alt="Anything 工具入口，带原生工具图标"></a> | <a href="docs/readme/document-scanner.png"><img src="docs/readme/document-scanner.png" width="220" alt="扫描界面，可拍照或导入图片"></a> | <a href="docs/readme/pdf-to-word.png"><img src="docs/readme/pdf-to-word.png" width="220" alt="PDF 转 Word 的本地输入界面"></a> |

| 学习 | 浏览器 | 连接文件夹 |
| --- | --- | --- |
| <a href="docs/readme/study.png"><img src="docs/readme/study.png" width="220" alt="本地学习卡组，以及导入与备份入口"></a> | <a href="docs/readme/browser.png"><img src="docs/readme/browser.png" width="220" alt="浏览器地址栏与标签控制"></a> | <a href="docs/readme/connected-folders.png"><img src="docs/readme/connected-folders.png" width="220" alt="安卓文档提供器连接界面"></a> |

[引导浏览截图](docs/readme/guided-tour.png)

</details>

## 查找与整理文件

- **搜索：** 按名称找文件和文件夹，拼写接近也能命中。可以组合文件类型，也可以按大小、日期、扩展名过滤，试试 `ext:pdf boarding` 或 `video size:>100mb`。既能按 Anything 第一次看到该路径的时间排序，也能按文件自身的修改时间排序。应用也能搜到；有权限时联系人也能搜。
- **文件：** 列表、紧凑列表、网格三种视图。位置和搜索可以保留成标签页。把两个文件夹并排打开，复制或移动都不会丢掉任何一侧的位置。长按出操作，可以多选，重命名前能先预览效果。双窗格传输不会覆盖已存在的目标文件。
- **存储：** 侧栏显示已用和可用空间。打开存储地图，用方块看文件和文件夹的体积；点文件夹继续深入，点某个体积颜色高亮对应的文件，或者切到列表看每一项。浏览根目录是可选项，需要设备已 root 且你明确授权。
- **对比：** 两个本地文件可以逐字节比较，两个文件夹可以比对而不改动内容。文件对比会显示第一处不同和 SHA-256 指纹；文件夹对比会报告两侧缺了什么、哪些不一样。
- **连接的文件夹：** 浏览安卓系统选择器开放的目录，提供方支持时也能读云盘文件夹。授权只对选中的那个位置生效。由提供方支撑的列表不进本地索引。兼容的提供方可以给本次会话授予编辑权限；新建文件夹和受支持的复制需要你再次确认。没有后台同步，也不需要直接登录云盘。

## 预览与编辑

| 打开 | 能做什么 |
| --- | --- |
| 图片、视频、音频、PDF | 在 Anything 里直接打开，支持缩放，设备能解码的格式可以调播放速度、宽高比和字幕。快速预览让你在不离开文件列表的情况下翻看相邻文件。 |
| DOCX、XLSX、PPTX、CSV | 读 Word 的正文和表格，切换表格工作表、复制已保存的数值，查看 PowerPoint 的幻灯片文字和可用预览。这是预览，不是完整的 Office 编辑器。 |
| 文本、源码、HTML | 带行号和语法着色阅读。受支持的纯文本可以直接编辑或另存副本。可预览的本地 HTML 项目能带上同目录资源预览，也可以切换源码、手机、桌面视图。本地 HTML 预览全程离线。 |
| ZIP、JAR、CBZ、TAR、TGZ、GZIP 及部分 7z | 浏览或解压受支持的压缩包，不覆盖已有文件。能预览嵌套 ZIP 里的受支持条目。对受支持的文本条目，可以另存一份改过的 ZIP 而不动原件。加密、分卷等不支持的压缩包需要另装 App。 |
| APK 或 DEX | 查看 APK 详情、浏览包内容、以 Smali 阅读受支持的 DEX 类。GitHub 版可以把 APK 交给安卓安装器。检查是只读的，Anything 不会运行、重打包或签名 APK。 |
| EPUB | 阅读受支持的、无 DRM 的书的文字。这是文本阅读器，不是完整的 EPUB 排版引擎。 |

**媒体编辑：** 裁剪和切分受支持的本地片段，提取可用的 AAC 音频，拼接参数一致的 H.264 片段，或者合并兼容的 AAC-LC 文件。单独的 PCM WAV 编辑器处理受支持的 WAV 编辑。输出都另存为新文件。只复制不转码的操作不动原始采样；混音会重新编码音频。[支持的格式与限制](docs/MEDIA-EDITING.md)

## 扫描、清理与学习

- **文档扫描：** 拍一页或者导入照片。检查建议的边角，调整裁切和净化，调整页序或重拍，存草稿，最后导出成一个 PDF。可以用离线的英文或孟加拉语文字识别，在原图旁边编辑识别结果，复制或存成文本。可搜索 PDF 会保留页面图像并叠加一层识别出的文字。
- **清理与重复文件查找：** 两个工具都能排序、过滤、预览结果。可以保存这次检查，之后再继续；恢复你选中的文件之前，Anything 会重新核对一遍。文件夹选择器会显示已索引的体积。符合条件的共享文件在确认后可以删除。Android 11 及以上，符合条件的完全重复媒体在检查后可以移到安卓回收站，并保留一份。[哪些能进回收站](docs/DUPLICATE-ANDROID-TRASH.md)
- **学习：** 做卡组和纯文本卡片，从摘录或识别出的文字直接起一张卡，复习到期的卡片，随时接着上次的进度。可以导入受支持的卡片文件、保留本地备份。进度只存在设备上，不需要账号，也不做同步。[导入与备份说明](docs/STUDY.md)
- **PDF 转 Word 和 Excel：** 在受支持的安卓版本上，把 PDF 里可选的文字提取成一份新的 Word。在兼容的 Android 15+ 设备上，可以先预览一张简单的可选表格，再另存为 Excel。两条路线都不保证保留原版式，也不转换纯图片页。[Word](docs/PDF-TO-WORD.md) · [Excel](docs/PDF-TO-XLSX.md)

## Anything 工具

- **浏览器与下载：** 在安卓 System WebView 里搜索 Google 或打开 HTTPS 地址。支持标签页、书签和下载队列。**视频下载**能找出受支持的直链。Android 10 及以上，**检查 HLS 播放列表**可以在你确认后，把受支持的公开、未加密、长度有限的 MPEG-TS 流存成 `.ts`。HLS 下载不支持暂停和续传。DASH、受保护的流和隐私会话都不支持。
- **设备信息与命令台：** 查看安卓报告的存储、硬件和电池数据。浏览受支持的本地内建项，或者打开 Termux（不给它发命令）。
- **小组件与帮助：** 可以把搜索、文件或工具加到桌面。工具小组件能直接打开指定文件夹、存储、清理或学习。可选的小组件计数不显示文件名或卡片内容。应用内引导会指出各个控件的位置。**检查更新**会去 GitHub 查你这个版本有没有新构建，并给出 release 页面链接，不会在后台自动安装。

## 性能与隐私

在一台实机 Android 15 手机上做的合成测试中，10 万个文件名的已存索引加载耗时 **1.67–2.06 秒**（三次）。一次返回 1 万个名称的查询，**220–485 毫秒**上屏（三次）。另一组 5000 个文件的测试里，新建文件变成可搜索用了 **181–254 毫秒**（五次事件）。这些是小样本观察到的区间，不是 p95，也不是全新全盘扫描的结果，更不能保证每台手机都如此。[基准代码](app/src/androidTest/java/dev/fastsearch/android/PerformanceProbe.java)

首次建索引会读取你允许的位置的元数据。搜索用的是设备上已存的索引和内存快照，而不是每敲一个键就去遍历存储。重新打开时，可以先显示已有结果，同时核对有变化的文件夹。受支持的文件操作只更新相关路径，不重建整个索引。缩略图按可见项定尺寸并缓存。初次扫描和刷新仍然取决于存储速度、文件数量和安卓的访问限制。

搜索和清理都在本地运行。离线 OCR 不会上传扫描页。浏览网页、下载和由提供方支撑的文件，在你打开时才会联网。联系人、短信、root 权限和连接的位置都是可选项。

**发布检查：** 两个 APK 都通过了签名与包检查。Standard 版在实机 Android 15 上覆盖安装 1.0.2 后直接启动，没有清数据。[构建与验证](https://github.com/shamrat05/anything/actions/runs/46279869314)

## 帮助与源码

[使用指南](GUIDE.md) · [搜索语法](core/README.md) · [支持](SUPPORT.md) · [隐私](https://callcraftstudio.com/anything/privacy/) · [MIT 许可证](LICENSE) · [第三方声明](THIRD_PARTY_NOTICES.md)

在 x86-64 Linux 或 WSL 上构建，需要 JDK 17、Android SDK Platform 36、Build Tools 36.0.0 和 NDK 28.2.13676358。设好 `ANDROID_HOME` 后运行：

```sh
bash scripts/build.sh :app:assembleGithubDebug
```

带短信权限的版本用 `:app:assembleFullDebug`。签名和设备检查见[构建指南](GUIDE.md#build)。