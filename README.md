# NCM 转换器 · ncm2audio-android

把网易云音乐的 `.ncm` 文件在 Android 手机上**本地离线**转回可播放的 **FLAC / MP3**，保留封面与歌曲标签，支持**文件夹一键递归批量**和 **Root 私有目录扫描**。

> 只做解密与容器提取，**不重新编码**：FLAC 的音频数据逐比特原样保留，MP3 的音频帧原样保留。
> 不是转码器，也不是音乐下载器。

![version](https://img.shields.io/badge/version-v1.3.1-blue.svg)
[![release](https://img.shields.io/badge/release-v1.3.1-brightgreen.svg)](https://github.com/wtmdyslawas/ncm2audio-android/releases/latest)
![platform](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3ddc84.svg)
![size](https://img.shields.io/badge/APK-~41%20KB-lightgrey.svg)
![license](https://img.shields.io/badge/license-MIT-yellow.svg)

## 特性

- **无损提取**：`.ncm` → 原始 `FLAC` 或 `MP3`，不转码、不重编码、不改音质。
- **保留信息**：标题、艺术家、专辑、原曲信息、网易云曲目 ID、ReplayGain，以及内嵌封面（JPEG/PNG）。FLAC 写入 `VORBIS_COMMENT` / `PICTURE` 块，MP3 重写 ID3v2.4 并写入 `APIC` 帧。
- **一键转换整个文件夹**：选中目录后自动扫描其中所有 `.ncm`（大小写不敏感），可选递归子目录；勾选状态切换即自动重扫。
- **Root 模式访问私有目录**：输入 `/data/data/<包名>/...` 或 `/data/user/0/<包名>/...`，通过 root 读取其他应用沙盒里的 `.ncm`；自动处理 Android 的每应用挂载命名空间隔离（转用 `/data_mirror/data_ce/null/0/...`）。
- **轻量且克制**：压缩后的 APK 只有约 41 KB，纯 Java + Android 平台 API，**没有任何第三方运行时依赖**；仅使用系统文件选择器（SAF）与 root 管理员授权，不申请网络或存储权限。
- **贴心的批处理**：显示进度、可中途停止；单个文件失败只记录该条并继续处理后面的文件；输出重名自动加 ` (2)`、` (3)`，不覆盖已有文件；记住上次选择的输出目录（持久化 SAF 授权）。
- **真机验证**：输出文件与未经过 NCM 封装的原始 FLAC / MP3 做过比特级对比，详见[验证情况](#验证情况)。

## 兼容性

| 项目 | 说明 |
|---|---|
| 最低系统 | Android 8.0（API 26） |
| 编译目标 | API 34（Android 14） |
| 实测设备 | HiBy M500_MIKU_4G，Android 14，arm64-v8a |
| 输入格式 | 网易云音乐 `.ncm`（`CTENFDAM` 容器） |
| 输出格式 | `.ncm` 封装的 FLAC / MP3；其他可识别格式（如 ogg / m4a）仅解密提取，不写标签 |
| 权限 | 正常模式不需要手动授予存储权限；Root 模式通过 root 管理器申请 `su`；不联网 |

## 获取与安装

仓库以源码为主，不提交二进制构建产物。任选一种方式得到 APK：

1. **GitHub Releases 直接下载（推荐）**：打开 [Releases](https://github.com/wtmdyslawas/ncm2audio-android/releases/latest) 下载最新版 `ncm2audio-1.3.1.apk`。这是由 [Build APK 工作流](https://github.com/wtmdyslawas/ncm2audio-android/actions/workflows/build.yml) 从当前源码自动构建并上传的 APK，发布说明中附有文件大小与 SHA-256。它使用 CI 自动生成的 Android Debug 签名；若你已安装本地自建的同版本 APK，两边调试签名不同不能覆盖安装，请先备份并卸载旧版（会清除应用内保存的目录授权偏好）再安装。
2. **GitHub Actions 构建**：打开 [Build APK 工作流](https://github.com/wtmdyslawas/ncm2audio-android/actions/workflows/build.yml) → *Run workflow* → 运行结束后在该次运行的 *Artifacts* 中下载 `ncm2audio-apk`（zip 里有 `ncm2audio.apk`）。
3. **本地构建**：见[构建](#构建)，生成的 `ncm2audio.apk` 位于项目根目录。

安装：把 APK 传到手机后点开安装（按提示允许安装未知来源应用），或在开启 USB 调试后执行 `adb install -r ncm2audio.apk`。

> 本地脚本第一次构建会自动生成一把 Android Debug 签名的 `debug.keystore`，可用来自用安装，但不适合分发到应用商店。若要公开分发，请用你自己的正式证书签名。

## 使用

### 方式 A：选择单个或多个文件

1. 点「选择 .ncm 文件」，在系统文件选择器里多选文件。
2. 进入下方「通用步骤」。

### 方式 B：一键转换文件夹（含子目录）

1. 点「选择文件夹」，选中任意可由系统文件选择器访问的目录（例如 `Download/音乐`）。
2. 应用会立刻扫描并显示扫描到多少个 `.ncm`。
3. 「文件夹包含子目录」**默认勾选**，会递归扫描所有子目录；取消勾选只扫描当前这一层。切换勾选会自动重新扫描。

### 方式 C：Root 模式扫描其他应用私有目录（需要 root）

1. 勾选「Root 模式（扫描其他应用私有目录）」。
2. 在展开的路径输入框里填绝对路径，例如 `/data/data/com.netease.cloudmusic/files`、`/data/user/0/com.netease.cloudmusic/files` 或 `/sdcard/Android/data/…`。
3. 点「扫描」。首次会弹出 Magisk / KernelSU / APatch 等 root 管理器的 `su` 授权请求，允许即可（可勾选永久记住）。
4. 授权后应用用 root 执行 `find` 列出该目录下的 `.ncm`，转换时用 `cat` 读取源文件。
5. 输入框会记住上次填写的路径。Root 开关本身默认不保存，下次需要时再勾选。

> Root 只用于**读取源文件**，写出仍然使用你通过系统文件选择器选定的普通目录。
> 在应用的挂载命名空间里 `/data/data`、`/data/user/0` 只暴露本应用自己，因此 v1.3.1 会自动测试镜像路径 `/data_mirror/data_ce/null/0/<包名>/...`，存在就改走镜像，否则回退到原路径。你照常填 `/data/data/包名/...` 即可。

### 通用步骤

1. 「选择输出目录」：用系统文件选择器挑一个目录。**只需选一次**，之后启动会自动恢复（v1.2 起）。
2. 按需勾选「嵌入封面」「写入标签」（默认都开）。
3. 点「开始转换」。转换中按钮会变成「停止」，可随时中断；进度按总字节数推进（未知大小的高权限目录退化为按个数）。

输出规则：

- 文件名沿用原 `.ncm` 文件名，只改扩展名；子目录中的文件全部**平铺**输出到同一个目录，不重建层级。
- 同一输出目录已有同名文件时不覆盖，新文件自动加 ` (2)`、` (3)` 后缀。
- 只收集 `.ncm` 文件（不区分大小写）；`.bak`、`.txt` 等其他文件静默跳过。
- 某个文件损坏或不是 NCM 时只记录失败原因并继续处理其余文件。

## 验证情况

### 真机实测（v1.3.1，2026-12-31，Android 14）

测试样本：用真实 FLAC / MP3 重新封装成合法 `.ncm` 的合成样本，可用未封装的原文件做逐字节/SHA-256 对照。

| 测试 | 结果 |
|---|---|
| 文件夹批量 · 递归（含中文名、空格、两级子目录、`.NCM` 大写） | 扫到 **4 个** `.ncm`，正确忽略 `.txt` / `.bak` |
| 文件夹批量 · 取消递归 | 自动重扫得到 **2 个** |
| 文件夹批量 · 转换 | **成功 4，失败 0**；4 个输出的 SHA-256 与此前真机基线逐一致 |
| Root 授权 | Magisk 弹窗允许后，应用侧 `id` 输出 `uid=0(root)` |
| Root 扫描 · 递归 | `/data/user/0/com.android.shell/files/…` 实际经 `/data_mirror/data_ce/null/0/…` 读到 **2 个**；取消递归得到 1 个 |
| Root 转换 | **成功 2，失败 0**；`r_root.mp3`、`r_sub.flac` 与基线 SHA-256 一致 |

### 功能与格式回归

- FLAC 路径：输出 `STREAMINFO` 的 PCM MD5 与原始 FLAC **一致**；加封面、写标签后音频仍为比特精确透传；嵌入的封面与原图字节一致。
- MP3 路径：音频帧 **0 字节差异**；重写后的 ID3v2.4 标题、艺术家、专辑、封面可被 `ffprobe` 正确识别。
- 重名输出自动追加 ` (2)`；非 NCM 文件报「不是 .ncm 文件（文件头不匹配）」并继续处理其余文件，不崩溃。
- 文件夹递归 / 仅当前目录自动重扫、Root 路径持久化、取消 Root 授权时的错误提示均已实测。

## 构建

### 依赖

- Windows（构建脚本为 PowerShell；已用 PowerShell 7 / JDK 25 实测，JDK 17+ 应可）
- [JDK](https://adoptium.net/) 17 或更新（提供 `javac`、`keytool`，需在 `PATH` 中）
- Android SDK：
  - Platform 34：`platforms/android-34/android.jar`
  - Build-Tools 34 或可用版本：`aapt2`、`d8`、`zipalign`、`apksigner`
- Python 3.8+（仅用于 `add_dex.py` 和生成图标，需在 `PATH` 中，或无网络下生成图标）

### 一键打包

脚本不依赖 Gradle、Android Studio 或任何第三方 Java 库。它会先用 `aapt2` 编译资源、用 `javac` 编译 Java、`d8` 生成 dex、把 dex 写入 APK，再 `zipalign`、`apksigner`：

```powershell
# 如 SDK 不在默认位置，先设置环境变量
$env:ANDROID_SDK_ROOT = "C:\path\to\android-sdk"

# PowerShell 7
pwsh -File .\build-apk.ps1

# Windows PowerShell 5.1
powershell -ExecutionPolicy Bypass -File .\build-apk.ps1
```

脚本会自动定位：

- SDK：`ANDROID_SDK_ROOT` / `ANDROID_HOME`，或常见安装目录（也可在脚本里改）；
- Build-Tools：支持 `build-tools\` 下直接放文件，也支持 `build-tools\<version>\` 的标准布局；
- `android.jar`：标准 `platforms\android-34\android.jar` 或扁平的 `android-34\android.jar`。

首次构建还会自动生成 `app/res/mipmap/ic_launcher.png`（由 `app/generate_icon.py`）和 `debug.keystore`（不纳入版本控制）。成功后根目录出现 `ncm2audio.apk`，并自动执行 `apksigner verify`。

环境变量微调：

| 变量 | 作用 |
|---|---|
| `ANDROID_SDK_ROOT` / `ANDROID_HOME` | Android SDK 根目录 |
| `NCM2AUDIO_ANDROID_JAR` | 手动指定 `android.jar` |
| `NCM2AUDIO_PYTHON` | 手动指定 Python 解释器 |

### GitHub Actions

推送到 `main` 或手动触发 `.github/workflows/build.yml` 时，在 `windows-latest` 上用 JDK 17 与 Android SDK 34 执行同一个 `build-apk.ps1`，并把生成的 APK 作为 `ncm2audio-apk` Artifact 上传（保留 14 天）。工作流复用 runner 预装的 Android SDK，由 `sdkmanager` 安装 `platforms;android-34` 与 `build-tools;34.0.0`。

## 项目结构

```
ncm2audio-android/
├─ app/
│  ├─ AndroidManifest.xml
│  ├─ generate_icon.py              用标准库生成 192×192 的 PNG 图标（构建时调用）
│  ├─ res/values/strings.xml
│  └─ src/com/ncm2audio/
│     ├─ NcmHeader.java             NCM 头解析、AES-128-ECB、解密流
│     ├─ Json.java                  轻量 JSON 解析（读元数据）
│     ├─ FlacTagger.java            写 VORBIS_COMMENT / PICTURE，音频透传
│     ├─ Mp3Tagger.java             重写 ID3v2.4（含 APIC 封面）
│     ├─ ImageInfo.java             识别 JPEG / PNG 宽高
│     ├─ Converter.java             分发 FLAC/MP3/其他与进度统计
│     ├─ SourceItem.java            源文件条目（SAF Uri 或 root 路径）
│     ├─ RootShell.java             su：id 验证 / find / stat / cat
│     ├─ MainActivity.java          界面、SAF 扫描、root 扫描、后台转换
│     └─ ToolMain.java              桌面 JVM 测试入口（不打进 APK）
├─ build-apk.ps1                    无 Gradle 一键构建脚本
├─ add_dex.py                       把 classes.dex 写入 APK 的小脚本
├─ .github/workflows/build.yml      GitHub Actions 自动构建
├─ LICENSE                          MIT
└─ THIRD_PARTY_NOTICES.md           第三方项目、工具与参考资料说明
```

## 开发备注

- **d8 8.2.2-dev 的坑**：它遇到匿名内部类，或实现了泛型接口而生成桥接方法（`Comparator<SourceItem>` / `Comparable<SourceItem>`）的类时，会抛
  `NullPointerException: Cannot invoke "String.length()" because "<parameter1>" is null`。
  `MainActivity` 因此全部使用具名静态嵌套类；`ByDisplay` 使用裸类型 `implements Comparator`；`SourceItem` 不实现 `Comparable`。改代码时请保持这些约定，否则第 4 步 `d8` 会失败。
- **`DocumentsContract.createDocument` 的坑**：`parentUri` 必须是**文档 URI**，不能直接传 SAF tree URI，否则报 `Invalid URI`。正确写法：
  ```java
  Uri parent = DocumentsContract.buildDocumentUriUsingTree(
          treeUri, DocumentsContract.getTreeDocumentId(treeUri));
  DocumentsContract.createDocument(resolver, parent, mime, name);
  ```
- **Android 14 限制**：不能把 `Download` 根目录直接授权给应用（提示「为保护您的隐私，请选择其他文件夹」），必须选它下面的子目录，例如 `Download/MusicRW`。部分 Android 11+ 设备的分区存储也有类似限制。
- **Android 挂载命名空间**：即便有 root，应用自身命名空间里 `/data/data` / `/data/user/0` 也只包含本应用；要访问其他应用需走 `/data_mirror/data_ce/null/0/...`，`RootShell.resolveDir()` 已自动处理。
- 测试样本不随仓库分发；可以把任意合法 `.ncm` 作为输入，或参考历史记录中「用已知 FLAC/MP3 重新封装成 NCM 再逐字节对照」的方法做回归。

## 已知限制

- **只做提取，不做转码**：FLAC 还是 FLAC、MP3 还是 MP3。需要 mp3/flac 互转请用桌面工具（如 FFmpeg 或本项目的桌面版思路）。
- **只支持 `.ncm`**：酷狗 `.kgm`/`.kgma`、QQ 音乐 `.qmc`、酷我 `.kwm` 等不在范围内。
- **文件夹输出会平铺**：不同子目录里的同名 `.ncm` 会变成 ` (2)` 等，不保留目录结构。
- **Root 模式**：需要设备已 root 且 root 管理器给本应用授权；依赖系统的 `su`、`find`、`stat`、`cat`，个别魔改系统可能不兼容；只接受绝对路径，不会自动搜索。Android 11+ 的部分设备上 `su` 实现差异可能导致路径映射失败，可尝试直接填 `/data_mirror/data_ce/null/0/<包名>/...`。
- **不重新编码**：如果原始 NCM 里的 MP3 是低码率，本工具不会提升音质；有损转无损也没有意义。
- **APK 体积小，界面朴素**：使用系统原生 Material 主题与动态构建的简单布局，不包含 Harmony/动画等 UI 美化。

## 第三方项目与致谢

本项目**不使用任何第三方运行时库**，APK 只包含项目自身 Java 代码与 Android 平台 API。以下项目/工具在格式研究、构建、验证或 CI 中被使用，特此注明（详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)）：

| 项目 / 工具 | 许可 | 在本项目中的用途 |
|---|---|---|
| [Yousj-cc/dsh-audio-converter](https://github.com/Yousj-cc/dsh-audio-converter) | MIT + NO CLAUDE（MITNC-1.0，自定义） | NCM 容器格式、密钥流程与流式解密算法的关键参考（其 `lib/crypto/ncm.js`）；本项目用 Java 重新实现 |
| [KaffuAlcaid/ncmBreaker](https://github.com/KaffuAlcaid/ncmBreaker) | MIT | NCM classic 加密/解密流程的文档与格式参考 |
| [Android SDK](https://developer.android.com/studio)（Platform 34 / Build-Tools / Platform-Tools） | Apache-2.0 及 Android SDK 条款 | 提供 `android.jar` 与构建链 `aapt2` / `d8` / `zipalign` / `apksigner`，测试工具 `adb` |
| [Eclipse Temurin / OpenJDK](https://adoptium.net/) | GPLv2 with Classpath Exception | `javac`、`keytool` 构建与签名工具链 |
| [Python](https://www.python.org/) | PSF License | 辅助脚本 `add_dex.py`、`generate_icon.py` 的解释器 |
| [FFmpeg / ffprobe](https://ffmpeg.org/) | LGPL / GPL（取决于构建选项） | 仅开发期音视频元数据、标签与完整性校验；不打包、非运行依赖 |
| [Magisk](https://github.com/topjohnwu/Magisk) | GPL-3.0 | 真机测试时提供 root 管理与 `su` 授权；非项目依赖、不打包 |
| [GitHub Actions](https://github.com/features/actions) 及 `actions/checkout`、`actions/setup-java`、`actions/setup-python`、`actions/upload-artifact` | 各自仓库的开源许可 | CI 自动构建与上传 APK 产物；不打包 |

更深层的 NCM 格式背景可追溯至 [anonymous5l/ncmdump](https://github.com/anonymous5l/ncmdump)、[taurusxin/ncmdump](https://github.com/taurusxin/ncmdump) 以及 manalogues《NCM文件的加解密笔记》（CC BY 4.0）等公开资料；本项目在实现时主要直接参考了上表前两项。

## 许可证

本项目采用 [MIT License](LICENSE)，可自由使用、修改、分发，仅需保留版权与许可声明。第三方项目、工具各有自己的许可，见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 免责声明

本项目仅供技术学习、互操作性研究及**处理你自己已合法拥有/购买的音乐文件**，方便在自有设备上离线播放。请勿用于传播盗版、规避付费或任何违反当地法律及网易云音乐服务条款的用途。使用本工具产生的任何后果由使用者自行承担；作者不对数据丢失、文件损坏或版权问题负责。

## AI 生成声明

**本项目内容几乎全部由 AI 制作**：包括源代码、构建与辅助脚本、应用图标、README 文档、第三方致谢与测试记录；人类(干嘛)仅提出需求、确认方案并在真机上配合少量授权操作。AI 生成内容可能存在错误、疏漏或过时信息，使用前请自行审阅、测试并自行承担风险。
