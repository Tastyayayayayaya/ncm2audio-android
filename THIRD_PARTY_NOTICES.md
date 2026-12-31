# 第三方项目与致谢 / Third-Party Notices

本项目（ncm2audio-android）自身的源代码、脚本与文档采用 [MIT License](LICENSE)。
**APK 不包含任何第三方运行时库**：`app/src/com/ncm2audio/` 只为 Java 代码 + Android 平台 API。
以下列出在开发与维护过程中参考过的项目、以及构建、测试或 CI 用到的工具/服务。各自版权归原作者所有，并分别遵循其自己的许可；这些第三方项目并未因此被改变许可。

## 一、格式与算法参考

### 1. Yousj-cc/dsh-audio-converter

- 项目：<https://github.com/Yousj-cc/dsh-audio-converter>
- 许可：MIT + NO CLAUDE License（自定义的 MITNC-1.0，SPDX：`LicenseRef-MITNC-1.0`）；Copyright (c) 2026 Yousj
- 链接：<https://github.com/Yousj-cc/dsh-audio-converter/blob/main/LICENSE>
- 用途：其 `lib/crypto/ncm.js` 是 NCM 容器格式（`CTENFDAM` 文件头、AES-128-ECB 密钥/元数据、RC4-variant 密钥流）与流式解密实现的关键参考。本项目据此用 Java 重新实现了 Android 端逻辑，未打包、未链接其 JavaScript 代码或其 Node.js 依赖。
- 说明：该项目使用的 MITNC-1.0 在原 MIT 条款上增加了针对 Anthropic 关联方的排除条文。我们的实现只参考其公开的格式与算法资料并保留署名；如需复制、分发或改编该项目本身的代码，请遵守其原许可。

### 2. KaffuAlcaid/ncmBreaker

- 项目：<https://github.com/KaffuAlcaid/ncmBreaker>
- 许可：MIT
- 用途：早期 NCM classic 加密/解密流程（AES-ECB、XOR 混淆、密钥流生成）的文档与格式参考。

### 3. 其他公开的 NCM 格式资料（背景）

以下资料没有直接复制代码或原文，仅作为 NCM 格式与解密原理的背景参考：

- [anonymous5l/ncmdump](https://github.com/anonymous5l/ncmdump)
- [taurusxin/ncmdump](https://github.com/taurusxin/ncmdump)
- manalogues《NCM文件的加解密笔记》（CC BY 4.0）

## 二、构建与开发工具

| 项目 | 链接 | 许可 | 用途 |
|---|---|---|---|
| Android SDK Platform 34 | <https://developer.android.com/studio/releases/platforms> | Android SDK 条款 / Apache-2.0 | `android.jar` 提供 Android 平台 API 编译支持 |
| Android SDK Build-Tools（aapt2 / d8 / zipalign / apksigner） | <https://developer.android.com/studio> | Apache-2.0 及 Android SDK 条款 | 资源编译、字节码编译为 Dex、对齐、签名与签名校验 |
| Android SDK Platform-Tools（adb） | <https://developer.android.com/studio/releases/platform-tools> | Android SDK 条款 | 在真机上安装 APK、推送测试数据和自动化验证 |
| Eclipse Temurin / OpenJDK | <https://adoptium.net/> | GPLv2 with Classpath Exception | `javac`、`keytool` 提供 Java 编译与密钥工具链 |
| Python | <https://www.python.org/> | PSF License | 运行 `add_dex.py`（把 dex 写入 APK）与 `generate_icon.py`（用标准库生成应用图标） |
| FFmpeg / ffprobe | <https://ffmpeg.org/> | LGPL / GPL（取决于构建选项） | **仅开发期**验证：解码校验音频完整性、比对 FLAC 的 PCM MD5、核对 MP3/FLAC 的标签与封面。不包含在仓库或 APK 中，运行不需要它 |

## 三、测试与持续集成环境

| 项目 | 链接 | 许可 | 用途 |
|---|---|---|---|
| Magisk | <https://github.com/topjohnwu/Magisk> | GPL-3.0 | **仅真机测试时**用作 root 管理器，向本应用提供 `su` 授权；不是本项目的依赖，也未打包 |
| GitHub Actions | <https://github.com/features/actions> | GitHub 条款 | 自动在云端 Windows 运行环境中构建 APK 并上传 Artifact |
| actions/checkout | <https://github.com/actions/checkout> | MIT | 获取仓库源码 |
| actions/setup-java | <https://github.com/actions/setup-java> | MIT | 安装 Temurin JDK 17 |
| actions/setup-python | <https://github.com/actions/setup-python> | MIT | 安装 Python 3.12 |
| android-actions/setup-android | <https://github.com/android-actions/setup-android> | MIT | 配置 Android SDK 命令行工具 |
| actions/upload-artifact | <https://github.com/actions/upload-artifact> | MIT | 上传构建产物 `ncm2audio-apk` |

以上 CI actions 只在 GitHub Actions 工作流中使用，不会进入 APK，也不是本地构建时的必需依赖（本地只需要 JDK、Android SDK、Python 和 PowerShell）。

## 四、关于本项目的许可选择

- 本项目的原创代码采用 **MIT**：它简单、宽松，适合这种小型互操作工具，允许他人自由使用、修改、再分发或合并到其他项目，只需保留版权和许可声明。
- 使用 MIT 并不表示我们接收或重许可了上述任何第三方的代码或商标；各自许可与版权仍归各自作者。
- Android 是 Google LLC 的商标；本项目的名称「NCM 转换器」仅作描述，与网易云音乐、Google 均无关联、未获其背书。

最后更新时间：2026-12-31。
