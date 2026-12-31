# Build NCM 转换器 (Android) without Gradle or Android Studio.
# Flow: aapt2 -> javac -> d8 -> add classes.dex -> zipalign -> apksigner
#
# Requirements on PATH: javac, keytool, python (3.8+)
# Environment (optional):
#   ANDROID_SDK_ROOT / ANDROID_HOME  Android SDK path
#   NCM2AUDIO_PYTHON                 Python executable
#   NCM2AUDIO_ANDROID_JAR            android.jar (API 34) override
# Usage:
#   pwsh -File .\build-apk.ps1
#   powershell -ExecutionPolicy Bypass -File .\build-apk.ps1
$ErrorActionPreference = 'Stop'

$PROJ  = $PSScriptRoot
$APP   = Join-Path $PROJ 'app'
$BUILD = Join-Path $PROJ 'build\apk'
$SRC   = Join-Path $APP 'src\com\ncm2audio'

# --- Locate the Android SDK -------------------------------------------------
$sdkCandidates = @()
if ($env:ANDROID_SDK_ROOT) { $sdkCandidates += $env:ANDROID_SDK_ROOT }
if ($env:ANDROID_HOME)     { $sdkCandidates += $env:ANDROID_HOME }
if ($env:LOCALAPPDATA)     { $sdkCandidates += (Join-Path $env:LOCALAPPDATA 'Android\Sdk') }
if ($env:USERPROFILE)      { $sdkCandidates += (Join-Path $env:USERPROFILE 'Android\Sdk') }
if ($env:SystemDrive)     { $sdkCandidates += (Join-Path $env:SystemDrive 'Android\android-sdk') }
$SDK = $null
foreach ($cand in $sdkCandidates) {
    if ($cand -and (Test-Path (Join-Path $cand 'build-tools'))) { $SDK = $cand; break }
}
if (-not $SDK) {
    throw '未找到 Android SDK。请设置环境变量 ANDROID_SDK_ROOT 指向 SDK 目录（含 build-tools 与 Platform 34）。'
}

# Build-Tools may sit directly in build-tools\ (as in the original dev setup)
# or in a versioned subdirectory (standard SDK / GitHub Actions layout).
$btCandidates = @((Join-Path $SDK 'build-tools'))
$btCandidates += @(Get-ChildItem (Join-Path $SDK 'build-tools') -Directory -ErrorAction SilentlyContinue |
    Sort-Object Name -Descending | ForEach-Object { $_.FullName })
$BT = $null
foreach ($dir in $btCandidates) {
    if ($dir -and (Test-Path (Join-Path $dir 'aapt2.exe'))) { $BT = $dir; break }
}
if (-not $BT) { throw '缺少 Android Build-Tools（需要 aapt2 / d8 / zipalign / apksigner）。' }
$AAPT2  = Join-Path $BT 'aapt2.exe'
$D8     = Join-Path $BT 'd8.bat'
$SIGNER = Join-Path $BT 'apksigner.bat'
$ALIGN  = Join-Path $BT 'zipalign.exe'
foreach ($p in @($AAPT2, $D8, $SIGNER, $ALIGN)) {
    if (-not (Test-Path $p)) { throw "缺少构建组件: $p" }
}

$AJAR = $env:NCM2AUDIO_ANDROID_JAR
if (-not $AJAR -or -not (Test-Path $AJAR)) {
    $AJAR = $null
    foreach ($cand in @(
        (Join-Path $SDK 'platforms\android-34\android.jar'),
        (Join-Path $SDK 'android-34\android.jar')
    )) {
        if (Test-Path $cand) { $AJAR = $cand; break }
    }
}
if (-not $AJAR) {
    $jar = Get-ChildItem $SDK -Recurse -Filter 'android.jar' -ErrorAction SilentlyContinue |
        Sort-Object FullName -Descending | Select-Object -First 1
    if ($jar) { $AJAR = $jar.FullName }
}
if (-not $AJAR) { throw '缺少 Android Platform 34 的 android.jar（请安装 platforms;android-34）。' }

# --- Locate Python -----------------------------------------------------------
$PY = $env:NCM2AUDIO_PYTHON
if (-not $PY) {
    $pyCmd = Get-Command python -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($pyCmd) { $PY = $pyCmd.Source }
}
if (-not $PY -or -not (Test-Path $PY)) { throw '未找到 Python 3，请将其加入 PATH 或设置 NCM2AUDIO_PYTHON。' }

foreach ($tool in @('javac', 'keytool')) {
    if (-not (Get-Command $tool -ErrorAction SilentlyContinue)) { throw "未找到 $tool，请安装 JDK（17+）并加入 PATH。" }
}

if (Test-Path $BUILD) { Remove-Item $BUILD -Recurse -Force }
New-Item -ItemType Directory -Force -Path "$BUILD\gen", "$BUILD\classes", "$BUILD\dex" | Out-Null

# The icon and debug keystore are generated locally and intentionally not committed.
$ICON = Join-Path $APP 'res\mipmap\ic_launcher.png'
if (-not (Test-Path $ICON)) {
    Write-Host '[0/7] 生成图标 (generate_icon.py)'
    & $PY (Join-Path $APP 'generate_icon.py')
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path $ICON)) { throw 'generate_icon.py 失败' }
}

Write-Host '[1/7] 编译资源 (aapt2 compile)'
& $AAPT2 compile --dir "$APP\res" -o "$BUILD\res.zip"
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile 失败' }

Write-Host '[2/7] 链接资源与清单 (aapt2 link)'
& $AAPT2 link -o "$BUILD\base.apk" -I $AJAR `
    --manifest "$APP\AndroidManifest.xml" -R "$BUILD\res.zip" `
    --java "$BUILD\gen" --auto-add-overlay `
    --min-sdk-version 26 --target-sdk-version 34 `
    --version-code 7 --version-name '1.5.0'
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link 失败' }

Write-Host '[3/7] 编译 Java (javac)'
$srcs = @(
    "$SRC\Json.java", "$SRC\NcmHeader.java", "$SRC\ImageInfo.java",
    "$SRC\FlacTagger.java", "$SRC\Mp3Tagger.java", "$SRC\Converter.java",
    "$SRC\SourceItem.java", "$SRC\RootShell.java", "$SRC\OutputPlan.java", "$SRC\PartialOutputs.java",
    "$SRC\MainActivity.java"
)
$rjava = Get-ChildItem "$BUILD\gen" -Recurse -Filter 'R.java' -ErrorAction SilentlyContinue
if ($rjava) { $srcs += $rjava[0].FullName }
& javac -nowarn -source 8 -target 8 -encoding UTF-8 -classpath $AJAR -d "$BUILD\classes" $srcs
if ($LASTEXITCODE -ne 0) { throw 'javac 失败' }

Write-Host '[4/7] 生成 classes.dex (d8)'
$classes = Get-ChildItem "$BUILD\classes\com\ncm2audio" -Filter '*.class' | ForEach-Object { $_.FullName }
& $D8 --lib $AJAR --min-api 26 --output "$BUILD\dex" $classes
if ($LASTEXITCODE -ne 0) { throw 'd8 失败' }

Write-Host '[5/7] 把 dex 塞进 APK'
& $PY (Join-Path $PROJ 'add_dex.py') "$BUILD\base.apk" "$BUILD\dex\classes.dex"
if ($LASTEXITCODE -ne 0) { throw '写入 classes.dex 失败' }

Write-Host '[6/7] 对齐 (zipalign)'
& $ALIGN -f 4 "$BUILD\base.apk" "$BUILD\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw 'zipalign 失败' }

Write-Host '[7/7] 签名 (apksigner)'
$ks = Join-Path $PROJ 'debug.keystore'
if (-not (Test-Path $ks)) {
    & keytool -genkeypair -keystore $ks -alias androiddebugkey `
        -storepass android -keypass android -keyalg RSA -keysize 2048 -validity 10000 `
        -dname 'CN=Android Debug,O=Android,C=US' | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'keytool 失败' }
}
$out = Join-Path $PROJ 'ncm2audio.apk'
if (Test-Path $out) { Remove-Item $out -Force }
& $SIGNER sign --ks $ks --ks-pass pass:android --key-pass pass:android --out $out "$BUILD\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw 'apksigner 失败' }

Write-Host ''
Write-Host 'verify:'
& $SIGNER verify $out
Write-Host ''
Write-Host ('APK ok: ' + $out + '  ' + [math]::Round((Get-Item $out).Length / 1KB, 1) + ' KB')
exit 0
