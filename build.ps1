# ============================================================================
#  build.ps1 - 校园乐跑助手 CampusRun  APK 无 Gradle 构建脚本
#  流水线：icon -> aapt2 compile -> aapt2 link -> javac -> d8 -> 塞 dex
#          -> zipalign -> apksigner -> 校验
#
#  用法：  powershell -NoProfile -ExecutionPolicy Bypass -File build.ps1
#
#  幂等：可反复运行。每次重建 build\，覆盖 dist\ 产物，keystore 已存在则跳过。
#
#  ⚠ 重要设计：本机工作区路径含中文字符（…\日常\campusrun），而 aapt2 是 C++
#     工具，对非 ASCII 路径会出错——
#       · aapt2 compile --dir <中文绝对路径>  -> 直接报 failed to open directory
#       · aapt2 link -I <中文路径/android.jar> -> 只打 WARNING "Failed to stat"，
#         仍返回 exit=0，悄悄给出缺 android.jar 的错误产物（静默失败，最坑）
#     所以脚本会先建一个纯 ASCII 的目录联接（junction）指向项目根，
#     之后所有原生工具一律走该 ASCII 路径调用。
# ============================================================================
[CmdletBinding()]
param(
    [switch]$SkipVerify,
    [switch]$Dev
)

$ErrorActionPreference = 'Continue'
$ProgressPreference    = 'SilentlyContinue'
# 控制台统一 UTF-8，避免日志里中文变问号
try { [Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false) } catch { }

$realRoot = Split-Path -Parent $MyInvocation.MyCommand.Path

# JDK 工具在中文 Windows 上会以 GBK 输出中文，被 UTF-8 控制台读成乱码。
# 强制英文消息，保证日志/报错可读。
$JOPTS = @('-J-Duser.language=en', '-J-Duser.country=US')

$script:log = New-Object System.Collections.Generic.List[string]
function Log([string]$m) {
    $line = '[{0}] {1}' -f (Get-Date -Format 'HH:mm:ss'), $m
    $script:log.Add($line) | Out-Null
    Write-Host $line
}
function Fail([string]$m) {
    Log ('  !! FAIL: ' + $m)
    throw ('BUILD FAILED: ' + $m)
}
# 运行原生 exe：合并 stdout+stderr，返回 exit code 并全部写日志
function Run([string]$exe, [string[]]$av, [string]$label) {
    Log ('$ ' + [System.IO.Path]::GetFileName($exe) + ' ' + ($av -join ' '))
    $out = & $exe @av 2>&1 | ForEach-Object {
        if ($_ -is [System.Management.Automation.ErrorRecord]) { $_.Exception.Message } else { [string]$_ }
    }
    $code = $LASTEXITCODE
    if ($out) {
        foreach ($l in $out) {
            $script:log.Add('    ' + $l) | Out-Null
            Write-Host ('    ' + $l)
        }
    }
    Log ('  -> exit=' + $code + '   (' + $label + ')')
    if ($code -ne 0) { Fail ($label + ' 退出码 ' + $code) }
}
function AssertFile([string]$p, [string]$what, [long]$minBytes = 1) {
    if (-not (Test-Path -LiteralPath $p)) { Fail ($what + ' 不存在: ' + $p) }
    $len = (Get-Item -LiteralPath $p).Length
    if ($len -lt $minBytes) { Fail ($what + ' 体积异常 (' + $len + ' < ' + $minBytes + '): ' + $p) }
    Log ('  [ok] ' + $what + ' = ' + $len + ' bytes')
    return $len
}

Log '=================================================================='
Log ' CampusRun APK 构建开始 (无 Gradle)'
Log (' 真实工作区 : ' + $realRoot)

# ---- ASCII 目录联接（aapt2 无法处理中文路径） ------------------------------
Log '[stage] 准备 ASCII 路径联接'
$asciiCands = @('C:\campusrun-root', 'D:\campusrun-root', (Join-Path $env:TEMP 'campusrun-root'))
$stage = $null
foreach ($c in $asciiCands) {
    if ($c -notmatch '^[\x20-\x7E]+$') { continue }           # 候选本身必须纯 ASCII
    if (Test-Path -LiteralPath $c) {
        $tg = (Get-Item -LiteralPath $c -Force).Target
        if ($tg) { $tg = @($tg)[0] }
        if ($tg -and (($tg.TrimEnd('\')) -ieq ($realRoot.TrimEnd('\')))) { $stage = $c; break }
        cmd /c ('rmdir "' + $c + '"') 2>&1 | Out-Null         # 只删联接，不穿递归
        if (Test-Path -LiteralPath $c) { continue }
    }
    cmd /c ('mklink /J "' + $c + '" "' + $realRoot + '"') 2>&1 | Out-Null
    if (Test-Path -LiteralPath (Join-Path $c 'src\AndroidManifest.xml')) { $stage = $c; break }
}
if (-not $stage) { Fail '无法创建 ASCII 目录联接，aapt2 会因中文路径静默产出错误 APK' }
Log ('  stage root = ' + $stage + '  ->  ' + $realRoot)
$root = $stage

# ---- 路径（全部基于 ASCII stage root） -------------------------------------
$JDK = Join-Path $root 'tools\jdk17\bin'
if (-not (Test-Path (Join-Path $JDK 'javac.exe'))) {
    $JDK = Join-Path $root 'xposed\.toolchain\jdk17\bin'
}
$JAVA     = Join-Path $JDK  'java.exe'
$JAVAC    = Join-Path $JDK  'javac.exe'
$JAR_TOOL = Join-Path $JDK  'jar.exe'
$KEYTOOL  = Join-Path $JDK  'keytool.exe'
$BT       = Join-Path $root 'tools\build-tools\34.0.0'
$AAPT2    = Join-Path $BT  'aapt2.exe'
$ZIPALIGN = Join-Path $BT  'zipalign.exe'
$D8JAR    = Join-Path $BT  'lib\d8.jar'
$SIGNJAR  = Join-Path $BT  'lib\apksigner.jar'
$AJAR     = Join-Path $root 'tools\platforms\android-34\android.jar'
$MANIFEST = Join-Path $root 'src\AndroidManifest.xml'
$SRC      = Join-Path $root 'src'
$RES      = Join-Path $root 'res'
$ASSETS   = Join-Path $root 'assets'
$BUILD    = Join-Path $root 'build'
$DIST     = Join-Path $root 'dist'
$KEYS     = Join-Path $root 'keys'
$KS       = Join-Path $KEYS 'debug.keystore'
$APK_NAME  = if ($Dev) { 'CampusRun-v1.0-dev.apk' } else { 'CampusRun-v1.0.apk' }
$APK       = Join-Path $DIST $APK_NAME

$MIN_SDK   = '23'
$TARGET_SDK= '33'
$VER_CODE  = '1'
$VER_NAME  = if ($Dev) { '1.0-dev' } else { '1.0' }

Log (' JDK    : ' + $JDK)
Log (' BT     : ' + $BT)
Log (' AJAR   : ' + $AJAR)
Log '=================================================================='

# ---- 0. 前置检查 -----------------------------------------------------------
Log '[0/10] 前置工具链检查'
$must = [ordered]@{
    'java.exe'            = $JAVA
    'javac.exe'           = $JAVAC
    'jar.exe'             = $JAR_TOOL
    'keytool.exe'         = $KEYTOOL
    'aapt2.exe'           = $AAPT2
    'zipalign.exe'        = $ZIPALIGN
    'd8.jar'              = $D8JAR
    'apksigner.jar'       = $SIGNJAR
    'android.jar'         = $AJAR
    'AndroidManifest.xml' = $MANIFEST
}
foreach ($k in $must.Keys) {
    if (-not (Test-Path -LiteralPath $must[$k])) { Fail ('缺少 ' + $k + ': ' + $must[$k]) }
    Log ('  [ok] ' + $k)
}

# ---- 清理 build\ / 准备目录 ------------------------------------------------
if (Test-Path -LiteralPath $BUILD) { Remove-Item -LiteralPath $BUILD -Recurse -Force }
foreach ($d in @($BUILD, $DIST, $KEYS, (Join-Path $BUILD 'classes'), (Join-Path $BUILD 'dex'))) {
    New-Item -ItemType Directory -Force -Path $d | Out-Null
}

# ---- 1. 图标 ---------------------------------------------------------------
Log '[1/10] 检查应用图标 res\drawable\ic_launcher.png（保留 Gemini 生成图标）'
$RES_DRAWABLE = Join-Path $RES 'drawable'
$ICON = Join-Path $RES_DRAWABLE 'ic_launcher.png'
New-Item -ItemType Directory -Force -Path $RES_DRAWABLE | Out-Null
$null = AssertFile $ICON 'ic_launcher.png' 200
$FLOAT_ICON = Join-Path $RES_DRAWABLE 'ic_float_ctrl.png'
if (Test-Path -LiteralPath $FLOAT_ICON) { $null = AssertFile $FLOAT_ICON 'ic_float_ctrl.png' 200 }

# ---- 2. aapt2 compile ------------------------------------------------------
Log '[2/10] aapt2 compile --dir res -> build\res.zip'
$RESZIP = Join-Path $BUILD 'res.zip'
Run $AAPT2 @('compile', '--dir', $RES, '-o', $RESZIP) 'aapt2 compile'
$null = AssertFile $RESZIP 'res.zip' 100

# ---- 3. aapt2 link ---------------------------------------------------------
Log '[3/10] aapt2 link -> build\base.apk'
$BASEAPK = Join-Path $BUILD 'base.apk'
Run $AAPT2 @(
    'link',
    '-o', $BASEAPK,
    '-I', $AJAR,
    '--manifest', $MANIFEST,
    '-R', $RESZIP,
    '-A', $ASSETS,
    '--min-sdk-version', $MIN_SDK,
    '--target-sdk-version', $TARGET_SDK,
    '--version-code', $VER_CODE,
    '--version-name', $VER_NAME,
    '--auto-add-overlay'
) 'aapt2 link'
$null = AssertFile $BASEAPK 'base.apk' 1000

# ---- 4. javac --------------------------------------------------------------
$devLiteral = if ($Dev) { 'true' } else { 'false' }
$flagsFile = Join-Path $SRC 'java\com\yg\campusrun\BuildFlags.java'
$flagsSrc = "package com.yg.campusrun;`r`npublic final class BuildFlags { public static final boolean DEV_MODE = $devLiteral; }`r`n"
[System.IO.File]::WriteAllText($flagsFile, $flagsSrc, (New-Object System.Text.UTF8Encoding($false)))
Log ('[4/10] javac -encoding UTF-8 -source 8 -target 8 (DEV_MODE=' + $devLiteral + ')')
$JAVA_SRC = @(Get-ChildItem -LiteralPath (Join-Path $SRC 'java') -Recurse -Filter '*.java' -File |
              ForEach-Object { $_.FullName })
if ($JAVA_SRC.Count -eq 0) { Fail 'src\java 下没有 .java 源文件' }
Log ('  源文件 ' + $JAVA_SRC.Count + ' 个:')
foreach ($f in $JAVA_SRC) {
    Log ('    ' + [System.IO.Path]::GetFileName($f) + '  (' + (Get-Item -LiteralPath $f).Length + ' B)')
}
$CLASSDIR = Join-Path $BUILD 'classes'
$javacArgs = $JOPTS + @('-encoding', 'UTF-8', '-source', '8', '-target', '8',
               '-bootclasspath', $AJAR, '-d', $CLASSDIR) + $JAVA_SRC
Run $JAVAC $javacArgs 'javac'
$nClass = @(Get-ChildItem -LiteralPath $CLASSDIR -Recurse -Filter '*.class' -File -ErrorAction SilentlyContinue).Count
Log ('  生成 .class 文件 ' + $nClass + ' 个')
if ($nClass -eq 0) { Fail 'javac 没有产出任何 .class' }

# ---- 5. jar + d8 -----------------------------------------------------------
Log '[5/10] jar cf build\classes.jar  +  d8 -> build\dex\classes.dex'
$CLASSJAR = Join-Path $BUILD 'classes.jar'
Run $JAR_TOOL @('cf', $CLASSJAR, '-C', $CLASSDIR, '.') 'jar cf'
$null = AssertFile $CLASSJAR 'classes.jar' 500

$DEXDIR = Join-Path $BUILD 'dex'
Run $JAVA @('-cp', $D8JAR, 'com.android.tools.r8.D8',
            '--release', '--min-api', $MIN_SDK, '--lib', $AJAR,
            '--output', $DEXDIR, $CLASSJAR) 'd8'
$DEX = Join-Path $DEXDIR 'classes.dex'
$dexLen = AssertFile $DEX 'classes.dex' 10000
if ($dexLen -lt 40000) { Log ('  [warn] classes.dex 只有 ' + $dexLen + ' bytes，偏小（预期 >=47KB）') }

# ---- 6. 把 classes.dex 塞进 base.apk ---------------------------------------
Log '[6/10] classes.dex 写入 base.apk (ZipArchive Update) -> build\unsigned.apk'
$UNSIGNED = Join-Path $BUILD 'unsigned.apk'
Copy-Item -LiteralPath $BASEAPK -Destination $UNSIGNED -Force
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$dexBytes = [System.IO.File]::ReadAllBytes($DEX)
$zip = [System.IO.Compression.ZipFile]::Open($UNSIGNED, [System.IO.Compression.ZipArchiveMode]::Update)
$old = $zip.GetEntry('classes.dex')
if ($old) { $old.Delete() }
$entry = $zip.CreateEntry('classes.dex', [System.IO.Compression.CompressionLevel]::Optimal)
$es = $entry.Open()
$es.Write($dexBytes, 0, $dexBytes.Length)
$es.Close()
$zip.Dispose()
Log ('  classes.dex 写入 ' + $dexBytes.Length + ' bytes')
$zip2 = [System.IO.Compression.ZipFile]::OpenRead($UNSIGNED)
$chk = $zip2.Entries | Where-Object { $_.FullName -eq 'classes.dex' }
if (-not $chk) { $zip2.Dispose(); Fail 'unsigned.apk 里没有 classes.dex' }
Log ('  [ok] 回读确认 classes.dex 存在，原始 ' + $chk.Length + ' bytes')
$zip2.Dispose()
$null = AssertFile $UNSIGNED 'unsigned.apk' 10000

# ---- 7. zipalign（必须先对齐，再签名） -------------------------------------
Log '[7/10] zipalign -f -p 4 -> build\aligned.apk'
$ALIGNED = Join-Path $BUILD 'aligned.apk'
Run $ZIPALIGN @('-f', '-p', '4', $UNSIGNED, $ALIGNED) 'zipalign'
$null = AssertFile $ALIGNED 'aligned.apk' 10000

# ---- 8. keystore -----------------------------------------------------------
Log '[8/10] 签名密钥 keys\debug.keystore（已存在则跳过，绝不覆盖）'
if (Test-Path -LiteralPath $KS) {
    Log '  keystore 已存在，跳过生成'
} else {
    Run $KEYTOOL ($JOPTS + @(
        '-genkeypair',
        '-keystore', $KS,
        '-storepass', 'android',
        '-keypass', 'android',
        '-alias', 'campusrun',
        '-keyalg', 'RSA',
        '-keysize', '2048',
        '-validity', '10950',
        '-dname', 'CN=CampusRun, O=YG, C=CN'
    )) 'keytool genkeypair'
}
$null = AssertFile $KS 'debug.keystore' 500

# ---- 9. apksigner ----------------------------------------------------------
Log ('[9/10] apksigner sign -> dist\' + $APK_NAME)
if (Test-Path -LiteralPath $APK) { Remove-Item -LiteralPath $APK -Force }
Run $JAVA (@('-jar', $SIGNJAR, 'sign',
            '--ks', $KS,
            '--ks-pass', 'pass:android',
            '--key-pass', 'pass:android',
            '--ks-key-alias', 'campusrun',
            '--v4-signing-enabled', 'false',
            '--out', $APK,
            $ALIGNED)) 'apksigner sign'
$apkLen = AssertFile $APK $APK_NAME 10000

# ---- 10. 校验 --------------------------------------------------------------
Log '[10/10] 校验'
if (-not $SkipVerify) {
    Log '--- apksigner verify --verbose --print-certs ---'
    Run $JAVA @('-jar', $SIGNJAR, 'verify', '--verbose', '--print-certs', $APK) 'apksigner verify'

    Log '--- aapt2 dump badging (package / launchable / uses-permission) ---'
    $badging = & $AAPT2 'dump' 'badging' $APK 2>&1 | ForEach-Object {
        if ($_ -is [System.Management.Automation.ErrorRecord]) { $_.Exception.Message } else { [string]$_ }
    }
    $hits = $badging | Where-Object { $_ -match 'package:|launchable-activity|uses-permission|application-label|sdkVersion|targetSdkVersion' }
    foreach ($h in $hits) { $script:log.Add('    ' + $h) | Out-Null; Write-Host ('    ' + $h) }

    Log '--- zipalign -c -p 4 复核对齐 ---'
    Run $ZIPALIGN @('-c', '-p', '4', $APK) 'zipalign check'

    Log '--- APK 内 classes.dex 体积 ---'
    $z3 = [System.IO.Compression.ZipFile]::OpenRead($APK)
    $d = $z3.Entries | Where-Object { $_.FullName -eq 'classes.dex' }
    if (-not $d) { $z3.Dispose(); Fail 'dist apk 内没有 classes.dex' }
    Log ('  [ok] classes.dex in apk: 原始 ' + $d.Length + ' / 压缩后 ' + $d.CompressedLength + ' bytes')
    if ($d.Length -lt 40000) { $z3.Dispose(); Fail ('apk 内 classes.dex 只有 ' + $d.Length + ' bytes，不足 40KB') }
    $z3.Dispose()
}

Log '--- dist 目录 ---'
Get-ChildItem -LiteralPath $DIST | ForEach-Object {
    Log ('  ' + $_.Name + '   ' + $_.Length + ' bytes   ' + $_.LastWriteTime)
}

# ---- 日志落盘 --------------------------------------------------------------
$allLog  = Join-Path $BUILD 'build.log'
$script:log | Set-Content -LiteralPath $allLog -Encoding UTF8
$tailLog = Join-Path $DIST  'build.log'
$script:log | Select-Object -Last 40 | Set-Content -LiteralPath $tailLog -Encoding UTF8
Log ('完整日志 : ' + $allLog)
Log ('末尾40行 : ' + $tailLog)

Log '=================================================================='
Log (' BUILD OK -> ' + (Join-Path $realRoot ('dist\' + $APK_NAME)))
Log (' size = ' + $apkLen + ' bytes')
Log '=================================================================='
