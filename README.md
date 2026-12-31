# NCM 转换器 · ncm2audio-android

把网易云音乐的 `.ncm` 文件在 Android 手机上**本地离线**转回可播放的 **FLAC / MP3**，保留封面与歌曲标签，支持**文件夹一键递归批量**、**重复运行时跳过已转换的输出**、**未完成输出的检测与恢复**和 **Root 私有目录扫描**。

> 只做解密与容器提取，**不重新编码**：FLAC 的音频数据逐比特原样保留，MP3 的音频帧原样保留。
> 不是转码器，也不是音乐下载器。

![version](https://img.shields.io/badge/version-v1.5.0-blue.svg)
[![release](https://img.shields.io/badge/release-v1.5.0-brightgreen.svg)](https://github.com/wtmdyslawas/ncm2audio-android/releases/latest)
![platform](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3ddc84.svg)
![size](https://img.shields.io/badge/APK-~45%20KB-lightgrey.svg)
![license](https://img.shields.io/badge/license-MIT-yellow.svg)

## 特性

- **无损提取**：`.ncm` → 原始 `FLAC` 或 `MP3`，不转码、不重编码、不改音质。
- **保留信息**：标题、艺术家、专辑、原曲信息、网易云曲目 ID、ReplayGain，以及内嵌封面（JPEG/PNG）。FLAC 写入 `VORBIS_COMMENT` / `PICTURE` 块，MP3 重写 ID3v2.4 并写入 `APIC` 帧。
- **一键转换整个文件夹**：选中目录后自动扫描其中所有 `.ncm`（大小写不敏感），可选递归子目录；勾选状态切换即自动重扫。
- **Root 模式访问私有目录**：输入 `/data/data/<包名>/...` 或 `/data/user/0/<包名>/...`，通过 root 读取其他应用沙盒里的 `.ncm`；自动处理 Android 的每应用挂载命名空间隔离（转用 `/data_mirror/data_ce/null/0/...`）。
- **轻量且克制**：压缩后的 APK 只有约 45 KB，纯 Java + Android 平台 API，**没有任何第三方运行时依赖**；仅使用系统文件选择器（SAF）与 root 管理员授权，不申请网络或存储权限。
- **可以放心重复运行的批处理**：转换前记录目标目录已有的**完整**文件名，**同名输出已完整存在就直接跳过**，不打开、不覆盖、不改写旧文件，只补转还缺的部分；成功 / 跳过 / 失败分别计数。同一批里多个同名源仍会各自得到 `name.ext`、`name (2).ext` 等文件名，不会把刚写出的文件误当成旧文件跳过。显示进度、可中途停止；单个文件失败只记录该条并继续处理其余文件；记住上次选择的输出目录（持久化 SAF 授权）。
- **未完成输出可检测、可恢复**：转换前给本次新输出打上 `<输出名>.ncm2audio-part` 标记，全部写完并关闭后才删除标记。若上次被强杀或断电留下了标记，下次开始转换前会提示检测结果，可选择「继续并替换」重新完整转换并覆盖，或「跳过半成品」保留现场并跳过；跳过时对整组唯一的同名源不会读取原 NCM 头部，避免有问题的源文件再次触发问题。
- **真机验证**：输出文件与未经过 NCM 封装的原始 FLAC / MP3 做过比特级对比，详见[验证情况](#验证情况)。

## 兼容性

| 项目 | 说明 |
|---|---|
| 最低系统 | Android 8.0（API 26） |
| 编译目标 | API 34（Android 14） |
| 实测设备 | Android 14，arm64-v8a |
| 输入格式 | 网易云音乐 `.ncm`（`CTENFDAM` 容器） |
| 输出格式 | `.ncm` 封装的 FLAC / MP3；其他可识别格式（如 ogg / m4a）仅解密提取，不写标签 |
| 权限 | 正常模式不需要手动授予存储权限；Root 模式通过 root 管理器申请 `su`；不联网 |

## 获取与安装

仓库以源码为主，不提交二进制构建产物。任选一种方式得到 APK：

1. **GitHub Releases 直接下载（推荐）**：打开 [Releases](https://github.com/wtmdyslawas/ncm2audio-android/releases/latest) 下载最新版 `ncm2audio-1.5.0.apk`。这是由 [Build APK 工作流](https://github.com/wtmdyslawas/ncm2audio-android/actions/workflows/build.yml) 从当前源码自动构建并上传的 APK，发布说明中附有文件大小与 SHA-256。每次 CI 构建都会在临时环境自动生成一把新的 Android Debug 签名；它与本地自建 APK、旧版 Release 的签名都不同，因此本版 APK 通常不能直接覆盖安装已有旧版（即使包名相同），请先备份，再用系统设置或 `adb uninstall com.ncm2audio` 卸载旧版（会清除应用内保存的目录授权偏好）后安装。若你安装的是同一份 CI 产物或自己的同一把钥匙所签版本，则可正常覆盖升级。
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
4. 重复运行同一批（或把新歌加入同一个源文件夹再选它）时，目标目录已存在的输出会记为「跳过」，只转换缺失的部分。完成提示形如「完成：成功 1，跳过 3，失败 0」。
5. 如果上次写入途中被强杀、断电等，目录里会留下未完成标记，见下方「[未完成输出（半成品）的检测与恢复](#未完成输出半成品的检测与恢复)」。

输出规则：

- 文件名沿用原 `.ncm` 文件名，只改扩展名；子目录中的文件全部**平铺**输出到同一个目录，不重建层级。
- **已经完整转换过的直接跳过**：转换开始前会记录输出目录已有的**完整**文件名（没有未完成标记的文件）。某个源的预期输出已经存在时，本轮不打开、不创建、不覆盖、不改写该文件，日志显示 `• 原路径 → 输出名（已存在，跳过）`。如果同名输出带着未完成标记，则不会被当成完整结果，而是先进入下面的未完成检测流程。手动删掉或改名完整旧输出后，下次运行会重新转换它。
- **同批里同名但目标里还没有的源才加后缀**：同一批里多个同名源且目标没有对应旧输出时，分别写为 `name.ext`、`name (2).ext`、`name (3).ext` …，不会相互覆盖，也不会被本轮刚写出的文件误跳过。为避免极端刷盘，同名源最多 999 个槽位，再多的记为失败而不覆盖。
- **序号怎么对应**：上次同名源得到 `name.ext`、`name (2).ext`…，本次同名源按顺序依次认领已有结果并跳过（只有 `name (2).ext` 时先补写 `name.ext`，下一个同名源再跳过旧 `(2)`）；新出现的同名源用下一个未占用后缀继续转换。例如上次两个同名源得到 base 与 (2)，这次有三个：前两个跳过，第三个写为 (3)。
- **判定只按输出文件名**：不比较旧文件大小、内容或标签。所以如果目录里已经有人工放置的同名文件，也会被当作「已转换」跳过。仅按文件名的另一个固有限制是：上次有多个同名源、这次只选了其中一部分时，无法判断旧文件属于哪个源，可能重新转换（并得到新后缀）或误跳过。
- 只收集 `.ncm` 文件（不区分大小写）；`.bak`、`.txt` 等其他文件静默跳过。
- 某个文件损坏或不是 NCM 时只记录失败原因并继续处理其余文件。

#### 未完成输出（半成品）的检测与恢复

为了区分「上次真正转完的输出」和「应用在写入途中被系统强杀、崩溃或断电留下的半截文件」，从 v1.5.0 起采用同目录的伴随标记文件：

1. **开始写某个新输出前**，先在输出目录创建一个零字节标记文件 `<最终输出名>.ncm2audio-part`（例如最终文件是 `歌.flac`，标记就是 `歌.flac.ncm2audio-part`）。数据仍写入最终文件名 `歌.flac`。
2. 整个文件的数据写完且文件流**正常关闭**后，才删除对应标记。最后留下的是只有 `歌.flac`、没有标记的完整输出。
3. 若写入途中进程被强杀（`catch` / `finally` 来不及运行），或者写完但还未来得及删标记，标记都会留着。下次点「开始转换」时会先扫描标记，列出检测到的数量与示例文件，并在开始写任何源之前弹出三选一对话框：
   - **继续并替换**：重新从头转换所有带标记的半成品，成功完成并关闭输出后替换旧数据、删除旧标记。这不是按字节断点续传；标签与封面也会重新写入。若最终数据文件还没创建、只有标记，也会按原最终名新建。未被标记的完整旧输出不会被覆盖，照常跳过。
   - **跳过半成品**：保留旧数据文件和标记**原样不动**，把对应输出当作已存在来跳过。若源文件名主干本身不带 ` (数字)` 后缀，且其对应的未完成输出数量**不少于**本批同一主干的源数量，则这批同名源整组直接跳过，**连原 NCM 的头部都不读取**，避免有问题的源反复触发崩溃。对于名字本身就带 ` (2)` 这类后缀的源，以及重名混合场景无法确认整组都覆盖的情况，只会退回到只读 NCM 头部来探测格式、再跳过相应的重名槽位。残留的标记会一直保留供下次识别。
   - **取消 / 返回**：不开始转换，不写任何文件，已有半成品和标记保持不变。
4. 转换中本工具自己捕获到的可处理异常（例如源文件损坏、磁盘满）：尽量先删除这次写出的半截数据文件，数据文件删除成功后再删标记；如果数据文件删不掉，则**故意保留标记**，这样下次仍能检测出来，不会被误当成完整输出。
5. 旧版本（v1.4.0 及更早）留下的输出没有标记，仍被视为完整输出并可跳过。要从旧版切换到 v1.5.0 后才能获得这层保护；不要再用旧版本处理带标记的目录。

注意：标记只按文件名识别，**不校验半成品的内容、大小或是否可播放**。如果手工删掉标记但留下截断的同名文件，它会被当作完整输出跳过；如果某个有问题的 NCM 每次都会让转换实际上一直卡住或被外部强杀，请用「跳过半成品」并在日志确认没有再打开该源。应用自身可捕获的失败通常会清理标记，不能保证所有异常退出都能留下标记。建议不要手动编辑或删除 `.ncm2audio-part` 文件，除非你确认要放弃该半成品。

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

### 真机实测（v1.5.0，2026-12-31，Android 14，arm64-v8a）

真机测试使用与上面相同的 FLAC / MP3 合成 `.ncm` 样本和已知 SHA-256 基线，在真实的 SAF 文档提供器上验证：

| 测试 | 结果 |
|---|---|
| 全新转换 · 标记生命周期 | 转换轮询期间观察到输出目录先出现 `.ncm2audio-part` 标记，全部完成后标记自动消失；界面显示 **成功 2，跳过 0，失败 0**，输出 SHA-256 与基线一致 |
| 完整输出重跑 · 跳过已有 | 界面显示 **成功 0，跳过 2，失败 0**；两个输出的大小、SHA-256、修改时间均未改变 |
| 模拟中断残留 · 检测 | 构造截断的 `test_synthetic.flac`（131072 字节，带标记）与只有零字节标记、没有数据文件的 MP3；点开始后弹窗正确列出 **2 个** 未完成输出，包含继续并替换、跳过半成品、取消三个选项 |
| 选择「跳过半成品」 | 界面显示 **成功 0，跳过 2，失败 0**；操作前后目录列表、大小、修改时间、截断文件的 SHA-256 完全一致，标记未删除，只有标记的 MP3 也没有被新建 |
| 选择「继续并替换」 | 界面显示 **成功 2，跳过 0，失败 0**；截断的 FLAC 被完整重转替换、只有标记的 MP3 新建成功，两者 SHA-256 均与基线逐一致，标记全部删除 |
| 源文件损坏时选择「跳过半成品」 | 把 `test_synthetic.ncm` 换成 64 字节的垃圾数据并留下对应半成品（另一份完整 MP3 仍存在）；界面显示 **成功 0，跳过 2，失败 0**，日志为「未完成半成品，已跳过；未读取源文件」，输出与损坏源文件的 SHA-256、修改时间均未改变，说明该场景没有去解析坏源 |

真机使用的是真实 DocumentsProvider 的文件创建、`openOutputStream(..., "rwt")` 覆盖写入与删除接口。上面的「强杀残留」是人为构造的截断文件/标记来模拟进程没来得及清理的状态；应用在正常写入时确实会创建并在完成后删除标记。测试目录和测试文件均已清理，没有改动音乐库中的正式文件。

### v1.5.0 未完成输出检测与恢复：本地 JVM 测试（回归）

- `PartialOutputsTest`：**76 通过 / 0 失败**。覆盖标记后缀与目标名解析、带标记目标始终占用输出槽位（包括只有标记、数据文件尚未创建的情况）、继续/跳过/取消的决策、完整输出与半成品混合、三种格式同名后缀识别等纯逻辑。
- `PartialRecoveryTest`：**44 通过 / 0 失败**。这是使用 Java NIO 文件系统在 JVM 上模拟 SAF 行为的端到端恢复测试，作为上述真机实测的本地回归。覆盖：
  - 正常转换 FLAC/MP3：写入期间标记存在，完成后标记全部删除，输出 SHA-256 与真机基线一致。
  - 用截断文件 + 残留标记、以及只有零字节标记没有数据文件两种情况模拟强杀后的半成品：
    - 「跳过半成品」使用故意不可解析的同名源文件验证**完全没有读取源文件**；半成品数据/大小/修改时间、标记与只有标记的空数据文件都原样保留，不新增或覆盖任何文件；无关的完整输出与未涉及的源不受影响。
    - 「继续并替换」重新转换：被截断的 FLAC 被替换为与基线逐字节一致的结果；只有标记的 MP3 新建出正确输出；完成后的标记全部删除。再次运行会全部跳过。
  - 同名多源混合场景：部分槽位是半成品、部分是已完整输出。选择替换时重转半成品并给新源分配下一个空闲后缀，完整旧输出 mtime 不变；选择跳过时半成品与完整旧输出都跳过，只剩缺的输出被转换。
  - 源文件名本身就是 `test_synthetic (2).ncm` 而目标只有 `test_synthetic.flac` 半成品时，不会被误并入 base 主干的快速跳过，仍正确转换出 `test_synthetic (2).flac`，旧的 base 半成品保持不动。
  - 模拟输出流中途抛出 `IOException`：半成品数据与标记都被自动清理，不带病留作完整输出。
- v1.4.0 的 `OutputPlanTest`（29 通过 / 0 失败）与 `SkipExistingTest`（15 通过 / 0 失败）继续全部通过，合计本轮 JVM 断言 **164 项通过 / 0 失败**。
- 本地已构建 `versionCode 7 / versionName 1.5.0` 的 `ncm2audio.apk`（**45,531 字节 / 44.5 KB**），v2/v3 签名校验通过；本地构建时 `javac` 对既有裸类型 `Comparator` 有一条 unchecked 警告，无编译错误。本地构建 APK 的 SHA-256 为 `F29E73FF7CE7EB340406F5480491BE7E273AB9038B33D11833E4E25A55F026E6`。以上真机实测通过后发布。

### v1.4.0 跳过已有输出：本地 JVM 回归（相关功能已在 v1.5.0 真机回归）

- `OutputPlanTest`：**29 通过 / 0 失败**。覆盖全新目录同批 3 个同名源全部转换（base / (2) / (3)）；旧目录只有 base、只有 (2)、只有 (3)、多个旧输出等组合；MP3 与 FLAC 独立；带点号、括号、无扩展名的名字；快照隔离；999 个槽位耗尽时明确失败。
- `SkipExistingTest`：**15 通过 / 0 失败**。它与 `ConvertTask` 使用同一个 `OutputPlan` 做决策，并实际调用 `Converter` 解密、嵌封面、写标签：
  - 第 1 轮空目录：2 个同名 FLAC 源 + 1 个 MP3 源 → **成功 3、跳过 0、失败 0**；得到 `test_synthetic.flac`、`test_synthetic (2).flac`、`test_mp3.mp3`，两个 FLAC 与 MP3 分别和 `device_out.flac` / `device_out.mp3` 基线 SHA-256 一致。
  - 第 2 轮同批重跑 → **成功 0、跳过 3、失败 0**；文件数和修改时间不变。
  - 第 3 轮再加 1 个同名 FLAC 源 → **成功 1、跳过 3、失败 0**；新文件为 `test_synthetic (3).flac`，SHA-256 与基线一致，旧输出修改时间不变。
  - 第 4 轮再原样重跑 → **成功 0、跳过 4、失败 0**。
- v1.4.0 是本地过渡版本，未单独发布；它的跳过已有输出功能已包含在 v1.5.0 中，并在上面的真机重跑中验证成功。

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
$env:ANDROID_SDK_ROOT = "<你的 Android SDK 目录>"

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
│     ├─ OutputPlan.java            批量输出命名与跳过判定（纯 Java，可单测）
│     ├─ PartialOutputs.java        .ncm2audio-part 标记解析与未完成输出判定（纯 Java，可单测）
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
- **文件夹输出会平铺**：不同子目录里的同名 `.ncm` 会变成 ` (2)` 等，不保留目录结构；重复运行时跳过只按文件名判断，不校验旧输出内容。
- **半成品保护也是基于文件名与零字节标记**：`.ncm2audio-part` 只用于识别写入是否正常完成，不能证明文件内容一定正确；被外部工具或更旧版本留下的无标记不完整文件仍会被当作完整输出。带标记的目录请使用 v1.5.0 及以上版本处理，「继续并替换」是整份重新转换而非断点续传。跳过时对整组同名源的免读源优化只覆盖能按主干与数量确认整组都有半成品的情况，混排重名会退回读取源头部以分配槽位。若半成品本身导致应用在写入阶段被强杀，可在下次用「跳过半成品」并保留其标记后再转换其余文件。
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
