# 简体中文分支说明（zh-cn）

本分支把 Anything（MIT，上游 https://github.com/shamrat05/anything）的界面文字改成简体中文，其余逻辑、包名、版本号保持上游原样。

## 改了什么

1. `app/src/main/res/values-zh-rCN/`：上游所有 `<string>` 资源（242 条，15 个文件）的中文翻译。设备语言为简体中文时自动生效。
2. `app/src/main/java/dev/fastsearch/android/I18n.java`：一张「英文原文 → 中文」表（约 1150 条），供源码里直接内联写死的界面文字使用。
3. 56 个 Java 文件里，传给 `setText/setHint/setTitle/setMessage/Toast.makeText/setTooltipText/sheet.action/drawer.action/tourControl/...` 的英文常量被机械地包了一层 `I18n.t(...)`；表里没有的字符串原样返回英文。
4. `MenuDialog.java`：菜单标题在**渲染时**翻译，菜单回调仍然使用英文标题做分支判断，避免把功能改坏。

## CI

`.github/workflows/zh-build.yml`：`workflow_dispatch` 或推送到 `zh-cn` 分支时构建 `:app:assembleGithubRelease`（GitHub 版，无短信权限），并把 APK 作为 artifact 上传。

签名用的是仓库里的 `release.keystore`（自签名，口令写在 `release-signing.properties` 里）。这样连续构建出来的 APK 签名一致，可以直接覆盖安装。**这是公开仓库的折中做法**：在意的话请删掉这两个文件，改为把 keystore 放进 GitHub Secret，并在 workflow 里解码。

## 已知未覆盖

- 运行时用 `String.format` / 字符串拼接生成的文案（模板片段在表里，格式串本身多数仍是英文结构）。
- 少数没有经过上述 API 的辅助方法、以及 HTML/JS 预览里的界面。
- 离线 OCR 只有英文和孟加拉文模型，扫中文识别不了（搜索按文件名，中文文件名没问题）。