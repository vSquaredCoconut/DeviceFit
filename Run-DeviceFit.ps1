#Requires -Version 5.1
<#
    DeviceFit 一键脚本  Run-DeviceFit.ps1
    流程：取分支(review-combined) -> 单元测试 -> 构建 Debug APK -> 装机 -> 抓 logcat
    适用：Windows 11 + Windows PowerShell 5.1（不需要管理员权限）
    约定：不修改业务源码、不 git commit、不删除原仓库；
          只在当前进程内设置 JAVA_HOME / PATH / Android SDK 环境变量（不使用 setx）。
    用法：右键本文件 -> “使用 PowerShell 运行”
#>

$ErrorActionPreference = 'Continue'

# ===================== 可调常量 =====================
$script:DevRoot      = 'D:\devfit'
$script:AsciiRepo    = 'D:\devfit\DeviceFit'
$script:CnRepo       = 'D:\本地模型应用'
$script:BundleName   = 'DeviceFit-combined.bundle'
$script:PatchName    = 'DeviceFit-combined.patch'
$script:ReviewBranch = 'review-combined'
$script:PatchBase    = 'fbaef64'
$script:AppId        = 'com.devicefit.app'
$script:AppActivity  = 'com.devicefit.app/.MainActivity'
$script:Stamp        = Get-Date -Format 'yyyyMMdd-HHmmss'
$script:HadFailure   = $false
$script:TranscriptOn = $false
$script:LogDir       = $null
$script:LogFile      = $null
$script:LogcatFile   = $null
$script:Repo         = $null
$script:AdbExe       = $null
$script:AdbSerial    = $null
$script:DeviceModel  = '(未知)'

# ===================== 输出小工具 =====================
function Write-Step {
    param([string]$Text)
    Write-Host ''
    Write-Host ('===== ' + $Text + ' =====') -ForegroundColor Cyan
}

function Write-Ok {
    param([string]$Text)
    Write-Host ('[OK]   ' + $Text) -ForegroundColor Green
}

function Write-Info {
    param([string]$Text)
    Write-Host ('       ' + $Text) -ForegroundColor Gray
}

function Write-Warn {
    param([string]$Text)
    Write-Host ('[WARN] ' + $Text) -ForegroundColor Yellow
}

function Write-Fail {
    param([string]$Text)
    Write-Host ('[FAIL] ' + $Text) -ForegroundColor Red
    $script:HadFailure = $true
}

# 致命错误：打印失败原因 + 可复制的手动命令，然后中断流程
function Stop-Fatal {
    param(
        [Parameter(Mandatory = $true)][string]$Message,
        [string[]]$Manual = @()
    )
    Write-Fail $Message
    if ($Manual.Count -gt 0) {
        Write-Host ''
        Write-Host '    可以手动执行下面的命令（打开 PowerShell，复制粘贴后回车）:' -ForegroundColor Yellow
        foreach ($cmd in $Manual) {
            Write-Host ('      ' + $cmd) -ForegroundColor White
        }
    }
    Write-Host ''
    Write-Host '    脚本已停在这一步，日志已保留。' -ForegroundColor Yellow
    throw ('FATAL: ' + $Message)
}

# ===================== 命令执行封装 =====================
function Invoke-Captured {
    param([string]$Exe, [string[]]$Arguments = @())
    $text = ''
    try {
        $text = (& $Exe @Arguments 2>&1 | Out-String)
    } catch {
        $text = $_.Exception.Message
        return (New-Object PSObject -Property @{ Output = $text; ExitCode = 1 })
    }
    return (New-Object PSObject -Property @{ Output = $text; ExitCode = $LASTEXITCODE })
}

function Invoke-Streamed {
    param([string]$Exe, [string[]]$Arguments = @())
    & $Exe @Arguments 2>&1 | Out-Host
    return $LASTEXITCODE
}

# ===================== 通用判断 =====================
function Test-AsciiOnly {
    param([string]$Text)
    if ($Text -match '[^\x20-\x7E]') { return $false }
    return $true
}

function Test-RepoRoot {
    param([string]$Path)
    if ([string]::IsNullOrWhiteSpace($Path)) { return $false }
    if (-not (Test-Path -LiteralPath $Path)) { return $false }
    $settings = Join-Path $Path 'settings.gradle.kts'
    $llama    = Join-Path $Path 'app\src\main\cpp\llama.cpp\CMakeLists.txt'
    if ((Test-Path -LiteralPath $settings) -and (Test-Path -LiteralPath $llama)) { return $true }
    return $false
}

# ===================== 步骤 1：日志 =====================
function Initialize-Log {
    $logDir = Join-Path $script:DevRoot 'logs'
    if (-not (Test-Path -LiteralPath 'D:\')) {
        $logDir = Join-Path $env:USERPROFILE 'devfit\logs'
        Write-Warn ('当前机器没有 D: 盘，日志改写到: ' + $logDir)
    }
    try {
        if (-not (Test-Path -LiteralPath $logDir)) {
            New-Item -ItemType Directory -Path $logDir -Force | Out-Null
        }
    } catch {
        $logDir = Join-Path $env:TEMP 'devfit-logs'
        New-Item -ItemType Directory -Path $logDir -Force | Out-Null
        Write-Warn ('无法创建 D:\devfit\logs，日志改写到: ' + $logDir)
    }
    $script:LogDir  = $logDir
    $script:LogFile = Join-Path $logDir ('run-' + $script:Stamp + '.log')

    try {
        Start-Transcript -Path $script:LogFile -Force | Out-Null
        $script:TranscriptOn = $true
    } catch {
        Write-Warn ('Start-Transcript 失败（' + $_.Exception.Message + '），脚本继续，但不会有 run 日志文件')
    }

    Write-Host ''
    Write-Host '############################################################' -ForegroundColor Cyan
    Write-Host '#  DeviceFit 一键脚本：取分支 -> 构建 -> 装机 -> 抓日志    #' -ForegroundColor Cyan
    Write-Host '############################################################' -ForegroundColor Cyan
    Write-Host ('  时间   : ' + (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'))
    Write-Host ('  机器   : ' + $env:COMPUTERNAME + '  /  用户 ' + $env:USERNAME)
    Write-Host ('  运行时 : Windows PowerShell ' + $PSVersionTable.PSVersion.ToString())
    if ($script:TranscriptOn) {
        Write-Host ('  日志   : ' + $script:LogFile)
    } else {
        Write-Host '  日志   : (未开启，Start-Transcript 失败)'
    }
    Write-Host ''
}

# ===================== 步骤 2：找仓库 =====================
function Find-RepoRoot {
    $skipNames = @('Windows', 'Program Files', 'Program Files (x86)', 'ProgramData', 'PerfLogs',
                   'Recovery', 'System Volume Information', '$RECYCLE.BIN', 'Windows.old')

    if (Test-RepoRoot ($script:AsciiRepo)) { return $script:AsciiRepo }
    if (Test-RepoRoot ($script:CnRepo)) { return $script:CnRepo }

    Write-Info '在 D:\ 下扫描含 settings.gradle.kts + llama.cpp 的目录（最多两层）...'
    $level1 = @(Get-ChildItem -LiteralPath 'D:\' -Directory -ErrorAction SilentlyContinue)
    foreach ($d in $level1) {
        if ($skipNames -contains $d.Name) { continue }
        if ($d.Name -eq 'devfit') { continue }
        if (Test-RepoRoot ($d.FullName)) { return $d.FullName }
        $level2 = @(Get-ChildItem -LiteralPath $d.FullName -Directory -ErrorAction SilentlyContinue)
        foreach ($e in $level2) {
            if (Test-RepoRoot ($e.FullName)) { return $e.FullName }
        }
    }
    return $null
}

function Copy-RepoToAscii {
    param([string]$Source)
    $dest = $script:AsciiRepo
    Write-Warn ('仓库路径含中文/非 ASCII 字符: ' + $Source)
    Write-Info 'llama.cpp 的 native 构建不接受非 ASCII 路径，先复制到纯英文路径再构建。'
    Write-Info ('目标: ' + $dest + '   （原目录保留不删除）')
    if (-not (Test-Path -LiteralPath $script:DevRoot)) {
        New-Item -ItemType Directory -Path $script:DevRoot -Force | Out-Null
    }
    $rcArgs = @(
        $Source, $dest, '/E',
        '/XD', 'build', '.gradle', '.cxx', '.idea',
        '/XF', 'local.properties',
        '/NFL', '/NDL', '/NJH', '/NJS', '/NP', '/R:2', '/W:1'
    )
    Write-Info 'robocopy 正在复制，文件多的话需要几分钟，请不要关窗口...'
    & robocopy @rcArgs | Out-Host
    $code = $LASTEXITCODE
    if ($code -ge 8) {
        Stop-Fatal ('robocopy 复制失败（返回码 ' + $code + '）') @(
            ('robocopy "' + $Source + '" "' + $dest + '" /E /XD build .gradle .cxx .idea /XF local.properties'),
            ('Get-ChildItem "' + $dest + '"')
        )
    }
    if (-not (Test-RepoRoot ($dest))) {
        Stop-Fatal ('复制完成后 ' + $dest + ' 仍不是有效的 DeviceFit 仓库') @(
            ('robocopy "' + $Source + '" "' + $dest + '" /E'),
            ('Test-Path "' + $dest + '\settings.gradle.kts"')
        )
    }
    Write-Ok ('已复制到纯英文路径: ' + $dest)
    return $dest
}

function Resolve-Repo {
    Write-Step '步骤 1/9  定位 DeviceFit 仓库'
    $repo = Find-RepoRoot
    if (-not $repo) {
        Stop-Fatal '在 D:\devfit\DeviceFit、D:\本地模型应用、D:\ 两级目录里都没找到 DeviceFit 仓库' @(
            'D:\devfit\DeviceFit 应包含 settings.gradle.kts 和 app\src\main\cpp\llama.cpp\CMakeLists.txt',
            'git clone <仓库地址> D:\devfit\DeviceFit',
            'Get-ChildItem D:\ -Directory | Select-Object FullName'
        )
    }
    Write-Ok ('找到仓库: ' + $repo)

    if (-not (Test-AsciiOnly ($repo))) {
        $repo = Copy-RepoToAscii $repo
    } else {
        Write-Ok '仓库路径为纯 ASCII，无需复制'
    }
    if (-not (Test-AsciiOnly ($repo))) {
        Stop-Fatal ('复制后路径仍然含非 ASCII 字符: ' + $repo) @(
            '把仓库手动放到 D:\devfit\DeviceFit 后再运行本脚本',
            'Test-Path D:\devfit\DeviceFit\settings.gradle.kts'
        )
    }
    $script:Repo = $repo
}

# ===================== 步骤 3：JDK 17 =====================
function Get-JavaMajor {
    param([string]$JavaExe)
    try {
        $out = (& $JavaExe -version 2>&1 | Out-String)
    } catch {
        return 0
    }
    if ($out -match 'version "(\d+)') { return [int]$Matches[1] }
    return 0
}

function Resolve-Jdk17 {
    Write-Step '步骤 2/9  查找 JDK 17'
    $cands = New-Object System.Collections.ArrayList
    if ($env:JAVA_HOME) { [void]$cands.Add($env:JAVA_HOME) }
    [void]$cands.Add('D:\Java\jdk-17')
    $patterns = @(
        'C:\Program Files\Eclipse Adoptium\jdk-17*',
        'D:\Java\jdk-17*',
        'C:\Program Files\Java\jdk-17*'
    )
    foreach ($p in $patterns) {
        $hits = @(Get-ChildItem -Path $p -Directory -ErrorAction SilentlyContinue)
        foreach ($h in $hits) { [void]$cands.Add($h.FullName) }
    }

    $found = $null
    foreach ($c in $cands) {
        if ([string]::IsNullOrWhiteSpace($c)) { continue }
        $javaExe = Join-Path $c 'bin\java.exe'
        if (-not (Test-Path -LiteralPath $javaExe)) { continue }
        $major = Get-JavaMajor $javaExe
        if ($major -eq 17) { $found = $c; break }
        if ($major -gt 0) { Write-Info ('跳过 JDK ' + $major + '（需要 17）: ' + $c) }
    }

    if (-not $found) {
        Stop-Fatal '没有找到 JDK 17（AGP 8.5.2 必须用 JDK 17）' @(
            'powershell -ExecutionPolicy Bypass -File D:\devfit\DeviceFit-Setup.ps1 -Check',
            'winget install --id EclipseAdoptium.Temurin.17.JDK -e',
            '安装后把本脚本再双击一次（脚本会自己找 C:\Program Files\Eclipse Adoptium\jdk-17*）'
        )
    }

    Write-Ok ('使用 JDK: ' + $found)
    $env:JAVA_HOME = $found
    $jdkBin = Join-Path $found 'bin'
    if (-not ($env:PATH -like ($jdkBin + '*'))) {
        $env:PATH = $jdkBin + ';' + $env:PATH
    }
    Write-Info ('JAVA_HOME 已在本进程内设置（没有用 setx，关掉窗口就失效）: ' + $found)
    $verLine = ((& (Join-Path $jdkBin 'java.exe') -version 2>&1 | Out-String) -split '\r?\n')[0]
    Write-Info ('java -version: ' + $verLine.Trim())
}

# ===================== 步骤 4：Android SDK =====================
function Resolve-AndroidSdk {
    Write-Step '步骤 3/9  查找 Android SDK'
    $cands = @('D:\Android\Sdk', 'C:\Android\Sdk')
    if ($env:LOCALAPPDATA) { $cands += (Join-Path $env:LOCALAPPDATA 'Android\Sdk') }
    $found = $null
    foreach ($c in $cands) {
        if ([string]::IsNullOrWhiteSpace($c)) { continue }
        if (-not (Test-Path -LiteralPath $c)) { continue }
        if (Test-Path -LiteralPath (Join-Path $c 'platform-tools\adb.exe')) { $found = $c; break }
        Write-Info ('目录存在但缺少 platform-tools\adb.exe，跳过: ' + $c)
    }
    if (-not $found) {
        Stop-Fatal '没有找到可用的 Android SDK（需要 platform-tools\adb.exe）' @(
            'powershell -ExecutionPolicy Bypass -File D:\devfit\DeviceFit-Setup.ps1 -Check',
            '也可以手动安装 Android Studio 并勾选 Android SDK Platform-Tools',
            'Test-Path "D:\Android\Sdk\platform-tools\adb.exe"'
        )
    }
    Write-Ok ('使用 SDK: ' + $found)

    $lp = Join-Path $script:Repo 'local.properties'
    $lines = @()
    if (Test-Path -LiteralPath $lp) {
        $lines = @(Get-Content -LiteralPath $lp -ErrorAction SilentlyContinue | Where-Object { $_ -notmatch '^\s*sdk\.dir\s*=' })
    }
    $escaped = $found.Replace('\', '\\')
    $lines = $lines + ('sdk.dir=' + $escaped)
    try {
        Set-Content -LiteralPath $lp -Value $lines -Encoding Ascii -ErrorAction Stop
    } catch {
        Stop-Fatal ('写入 local.properties 失败: ' + $_.Exception.Message) @(
            ('Set-Content "' + $lp + '" "sdk.dir=' + $escaped + '"'),
            '检查该文件是否被其他程序占用或没有写权限'
        )
    }
    Write-Ok ('已写入 sdk.dir -> ' + $lp + '  （该文件在 .gitignore 里，不会被提交）')

    # 让 AGP 也能从环境变量找到 SDK（仅当前进程）
    $env:ANDROID_HOME = $found
    $env:ANDROID_SDK_ROOT = $found
    return $found
}

# ===================== 步骤 5：adb 与设备 =====================
function Resolve-Adb {
    param([string]$Sdk)
    $cmd = Get-Command 'adb.exe' -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    if (-not [string]::IsNullOrWhiteSpace($Sdk)) {
        $p = Join-Path $Sdk 'platform-tools\adb.exe'
        if (Test-Path -LiteralPath $p) { return $p }
    }
    return $null
}

function Invoke-Adb {
    param([string[]]$AdbArgs = @(), [switch]$Stream)
    $full = @()
    if ($script:AdbSerial) { $full += @('-s', $script:AdbSerial) }
    $full += $AdbArgs
    if ($Stream) {
        return (Invoke-Streamed $script:AdbExe $full)
    }
    return (Invoke-Captured $script:AdbExe $full)
}

function Connect-Device {
    param([string]$Sdk)
    Write-Step '步骤 4/9  检查手机连接（adb）'
    $adb = Resolve-Adb $Sdk
    if (-not $adb) {
        Stop-Fatal '没有找到 adb.exe' @(
            ('"' + (Join-Path $Sdk 'platform-tools\adb.exe') + '" version'),
            '检查 Android SDK 是否安装了 Android SDK Platform-Tools',
            'where.exe adb'
        )
    }
    $script:AdbExe = $adb
    Write-Ok ('使用 adb: ' + $adb)

    $null = Invoke-Adb -AdbArgs @('start-server')
    $res = Invoke-Adb -AdbArgs @('devices', '-l')
    Write-Info 'adb devices -l 输出:'
    Write-Host $res.Output

    $devices = @()
    foreach ($line in ($res.Output -split '\r?\n')) {
        if ($line -match '^\s*(\S+)\s+(device|unauthorized|offline|no permissions)\b') {
            $devices += (New-Object PSObject -Property @{ Serial = $Matches[1]; State = $Matches[2] })
        }
    }
    $ready  = @($devices | Where-Object { $_.State -eq 'device' })
    $unauth = @($devices | Where-Object { $_.State -eq 'unauthorized' })

    if ($ready.Count -eq 0) {
        if ($unauth.Count -gt 0) {
            Stop-Fatal ('手机已连接，但状态是 unauthorized（还没授权这台电脑）: ' + $unauth[0].Serial) @(
                '1) 解锁手机，看屏幕上的弹窗“允许 USB 调试吗？”，勾选“一律允许”后点“允许”',
                '2) 找不到弹窗就拔插数据线，或在开发者选项里点“撤销 USB 调试授权”后重新插线',
                ('"' + $adb + '" kill-server'),
                ('"' + $adb + '" start-server'),
                ('"' + $adb + '" devices -l')
            )
        }
        Stop-Fatal 'adb 没有看到任何处于 device 状态的手机' @(
            '1) 手机：设置 -> 关于手机 -> 连点“版本号”7 次打开开发者选项',
            '2) 开发者选项里打开“USB 调试”，用数据线连电脑（不是只能充电的线）',
            '3) 手机上选择“文件传输/MTP”模式，弹窗点“允许”',
            ('"' + $adb + '" devices -l')
        )
    }

    $script:AdbSerial = $ready[0].Serial
    if ($ready.Count -gt 1) {
        Write-Warn ('检测到 ' + $ready.Count + ' 台设备，只对第一台操作: ' + $script:AdbSerial)
    }
    Write-Ok ('设备已就绪: ' + $script:AdbSerial)

    $brand = ((Invoke-Adb -AdbArgs @('shell', 'getprop', 'ro.product.brand')).Output).Trim()
    $model = ((Invoke-Adb -AdbArgs @('shell', 'getprop', 'ro.product.model')).Output).Trim()
    $rel   = ((Invoke-Adb -AdbArgs @('shell', 'getprop', 'ro.build.version.release')).Output).Trim()
    $abi   = ((Invoke-Adb -AdbArgs @('shell', 'getprop', 'ro.product.cpu.abi')).Output).Trim()
    $script:DeviceModel = ($brand + ' ' + $model + ' (Android ' + $rel + ', ' + $abi + ')').Trim()
    Write-Ok ('设备型号: ' + $script:DeviceModel)
    if ($abi -ne 'arm64-v8a') {
        Write-Warn ('该 APK 只出 arm64-v8a，当前设备主 ABI 是 ' + $abi + '，安装后可能闪退')
    }
}

# ===================== 步骤 6：找 bundle / patch =====================
function Find-CombinedFile {
    $dirs = @($script:DevRoot, 'D:\', $script:CnRepo)
    if ($env:USERPROFILE) { $dirs += (Join-Path $env:USERPROFILE 'Downloads') }
    foreach ($name in @($script:BundleName, $script:PatchName)) {
        foreach ($d in $dirs) {
            if ([string]::IsNullOrWhiteSpace($d)) { continue }
            $p = Join-Path $d $name
            if (Test-Path -LiteralPath $p -PathType Leaf) {
                return (New-Object PSObject -Property @{ Path = $p; Kind = $name })
            }
        }
    }
    return $null
}

# ===================== 步骤 7：取分支 =====================
function Get-GitExe {
    $cmd = Get-Command 'git.exe' -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    return $null
}

function Update-WorkingBranch {
    param([string]$Git, [string]$File, [string]$Kind)

    # 7.1 工作区不干净先 stash（保留同学的本地改动，不丢）
    $st = Invoke-Captured $Git @('-C', $script:Repo, 'status', '--porcelain')
    $dirtyLines = @(($st.Output -split '\r?\n') | Where-Object { $_.Trim() -ne '' })
    if ($dirtyLines.Count -gt 0) {
        Write-Warn ('工作区有 ' + $dirtyLines.Count + ' 处未提交改动，先 git stash 保存')
        $sp = Invoke-Captured $Git @('-C', $script:Repo, 'stash', 'push', '-u', '-m', 'auto-save before review-combined')
        if ($sp.ExitCode -ne 0) {
            Stop-Fatal 'git stash 失败，为避免弄丢你的改动，脚本停止' @(
                ('cd "' + $script:Repo + '"'),
                'git status',
                'git stash push -u -m "auto-save before review-combined"'
            )
        }
        Write-Ok '已 stash：auto-save before review-combined（改代码后可 git stash pop 找回）'
    } else {
        Write-Ok '工作区干净，不需要 stash'
    }

    # 7.2 如果当前就在 review-combined，先切走，否则 fetch 无法更新这个分支
    $cur = (Invoke-Captured $Git @('-C', $script:Repo, 'rev-parse', '--abbrev-ref', 'HEAD')).Output.Trim()
    if ($cur -eq $script:ReviewBranch) {
        Write-Info ('当前已在 ' + $script:ReviewBranch + '，先切回 main 再重新取分支')
        $sw = Invoke-Captured $Git @('-C', $script:Repo, 'checkout', 'main')
        if ($sw.ExitCode -ne 0) {
            $sw = Invoke-Captured $Git @('-C', $script:Repo, 'checkout', '--detach', 'HEAD')
        }
        if ($sw.ExitCode -ne 0) {
            Write-Warn '暂时无法切回 main，继续尝试取分支'
        }
    }

    if ($Kind -eq $script:BundleName) {
        Write-Info ('bundle 文件: ' + $File)
        $f = Invoke-Captured $Git @('-C', $script:Repo, 'fetch', $File, 'fix/v0.8-p0:review-combined')
        if ($f.ExitCode -ne 0) {
            Write-Warn '首次 fetch 失败（通常是本地已有 review-combined 分支），改用 --force 重试'
            Write-Host $f.Output
            $f = Invoke-Captured $Git @('-C', $script:Repo, 'fetch', '--force', $File, 'fix/v0.8-p0:review-combined')
        }
        if ($f.ExitCode -ne 0) {
            Write-Host $f.Output
            Stop-Fatal 'git fetch bundle 失败' @(
                ('cd "' + $script:Repo + '"'),
                ('git fetch "' + $File + '" fix/v0.8-p0:review-combined'),
                'git branch -a'
            )
        }
        $co = Invoke-Captured $Git @('-C', $script:Repo, 'checkout', $script:ReviewBranch)
        if ($co.ExitCode -ne 0) {
            Write-Host $co.Output
            Stop-Fatal ('git checkout ' + $script:ReviewBranch + ' 失败') @(
                ('cd "' + $script:Repo + '"'),
                ('git checkout ' + $script:ReviewBranch),
                'git status'
            )
        }
    } else {
        Write-Info ('patch 文件: ' + $File)
        $co = Invoke-Captured $Git @('-C', $script:Repo, 'checkout', '-B', $script:ReviewBranch, $script:PatchBase)
        if ($co.ExitCode -ne 0) {
            Write-Host $co.Output
            Stop-Fatal ('找不到基线提交 ' + $script:PatchBase + '，无法应用 patch') @(
                ('cd "' + $script:Repo + '"'),
                ('git log --oneline -20'),
                ('git checkout -B ' + $script:ReviewBranch + ' ' + $script:PatchBase),
                '如果基线提交不存在，请改用 DeviceFit-combined.bundle'
            )
        }
        $ap = Invoke-Captured $Git @('-C', $script:Repo, 'apply', $File)
        if ($ap.ExitCode -ne 0) {
            Write-Warn 'git apply 失败，尝试 --3way 再打一次'
            Write-Host $ap.Output
            $ap = Invoke-Captured $Git @('-C', $script:Repo, 'apply', '--3way', $File)
        }
        if ($ap.ExitCode -ne 0) {
            Write-Host $ap.Output
            Stop-Fatal 'git apply patch 失败（可能有冲突）' @(
                ('cd "' + $script:Repo + '"'),
                ('git apply --check "' + $File + '"'),
                ('git apply --3way "' + $File + '"'),
                'git status',
                '（若还是失败，请优先使用 DeviceFit-combined.bundle）'
            )
        }
        Write-Ok 'patch 已应用到 review-combined'
    }

    $head = Invoke-Captured $Git @('-C', $script:Repo, 'log', '--oneline', '-3')
    Write-Ok ('当前分支: ' + $script:ReviewBranch)
    Write-Info '最近三条提交:'
    Write-Host $head.Output
}

function Resolve-Branch {
    Write-Step '步骤 5/9  取 review 分支（bundle 或 patch）'
    $git = Get-GitExe
    if (-not $git) {
        Stop-Fatal '没有找到 git.exe（需要 Git for Windows）' @(
            'winget install --id Git.Git -e',
            '安装后重现打开 PowerShell 再双击本脚本',
            'where.exe git'
        )
    }
    Write-Ok ('使用 git: ' + $git)

    $inside = Invoke-Captured $git @('-C', $script:Repo, 'rev-parse', '--is-inside-work-tree')
    if ($inside.Output -notmatch 'true') {
        Stop-Fatal ('目标目录不是 git 仓库: ' + $script:Repo) @(
            ('cd "' + $script:Repo + '"'),
            'git status',
            '如果不是仓库，请重新 clone 到 D:\devfit\DeviceFit'
        )
    }

    $file = Find-CombinedFile
    if (-not $file) {
        $dirsText = @($script:DevRoot, 'D:\', $script:CnRepo) -join ' , '
        if ($env:USERPROFILE) { $dirsText = $dirsText + ' , ' + (Join-Path $env:USERPROFILE 'Downloads') }
        Stop-Fatal ('没有找到 ' + $script:BundleName + ' 或 ' + $script:PatchName) @(
            ('把 ' + $script:BundleName + ' 放到 D:\devfit\ （推荐）'),
            ('已找过的目录: ' + $dirsText),
            ('Get-ChildItem D:\devfit -Filter *.bundle -Recurse')
        )
    }
    Write-Ok ('使用文件: ' + $file.Path + '  （类型: ' + $file.Kind + '）')
    Update-WorkingBranch -Git $git -File $file.Path -Kind $file.Kind
}

# ===================== 步骤 8：构建 =====================
function Invoke-Build {
    Write-Step '步骤 6/9  跑单元测试（:app:testDebugUnitTest）'
    $gradlew = Join-Path $script:Repo 'gradlew.bat'
    if (-not (Test-Path -LiteralPath $gradlew)) {
        Stop-Fatal ('找不到 gradlew.bat: ' + $gradlew) @(
            ('cd "' + $script:Repo + '"'),
            'dir gradlew.bat',
            '确认当前分支里有 Gradle wrapper（本脚本不会替你生成）'
        )
    }

    Push-Location $script:Repo
    try {
        Write-Info '第一条构建可能要下载 Gradle 8.7 和依赖，耗时比较久，别关窗口...'
        $code = Invoke-Streamed $gradlew @(':app:testDebugUnitTest', '--console=plain')
        if ($code -ne 0) {
            Write-Info ('测试报告: ' + (Join-Path $script:Repo 'app\build\reports\tests\testDebugUnitTest\index.html'))
            Stop-Fatal ('单元测试没通过（退出码 ' + $code + '），不再继续装机，日志保留') @(
                ('cd "' + $script:Repo + '"'),
                '.\gradlew.bat :app:testDebugUnitTest --console=plain --info',
                ('start "" "' + (Join-Path $script:Repo 'app\build\reports\tests\testDebugUnitTest\index.html') + '"')
            )
        }
        Write-Ok '单元测试通过'

        Write-Step '步骤 7/9  构建 Debug APK（:app:assembleDebug）'
        $code = Invoke-Streamed $gradlew @(':app:assembleDebug', '--console=plain', '--stacktrace')
        if ($code -ne 0) {
            Stop-Fatal ('APK 构建失败（退出码 ' + $code + '），日志保留') @(
                ('cd "' + $script:Repo + '"'),
                '.\gradlew.bat :app:assembleDebug --console=plain --stacktrace',
                '.\gradlew.bat :app:assembleDebug --console=plain --stacktrace --info'
            )
        }
        Write-Ok 'assembleDebug 成功'
    } finally {
        Pop-Location
    }
}

# ===================== 步骤 9：装机 + 抓日志 =====================
function Install-And-Log {
    Write-Step '步骤 8/9  安装并启动 App'
    $apk = Join-Path $script:Repo 'app\build\outputs\apk\debug\app-debug.apk'
    if (-not (Test-Path -LiteralPath $apk)) {
        Stop-Fatal ('没有生成 APK: ' + $apk) @(
            ('cd "' + $script:Repo + '"'),
            '.\gradlew.bat :app:assembleDebug --console=plain',
            ('dir "' + (Join-Path $script:Repo 'app\build\outputs\apk\debug') + '"')
        )
    }
    $sizeMb = [math]::Round(((Get-Item -LiteralPath $apk).Length / 1MB), 2)
    Write-Ok ('APK 存在: ' + $apk + '  (' + $sizeMb + ' MB)')

    Write-Info 'adb install -r ...'
    $ins = Invoke-Adb -AdbArgs @('install', '-r', $apk)
    Write-Host $ins.Output
    if ($ins.Output -notmatch 'Success') {
        $manual = @(
            ('"' + $script:AdbExe + '" -s ' + $script:AdbSerial + ' install -r "' + $apk + '"')
        )
        if ($ins.Output -match 'INSTALL_FAILED_UPDATE_INCOMPATIBLE|signatures do not match') {
            Write-Warn '手机上装过签名不同的同名 App，需要先卸载旧版'
            $manual += ('"' + $script:AdbExe + '" -s ' + $script:AdbSerial + ' uninstall ' + $script:AppId)
            $manual += ('"' + $script:AdbExe + '" -s ' + $script:AdbSerial + ' install -r "' + $apk + '"')
        }
        if ($ins.Output -match 'INSTALL_FAILED_INSUFFICIENT_STORAGE') {
            $manual += '手机存储空间不足，先清理空间再重试'
        }
        Stop-Fatal '安装 APK 失败' $manual
    }
    Write-Ok '安装成功'

    $start = Invoke-Adb -AdbArgs @('shell', 'am', 'start', '-n', $script:AppActivity)
    Write-Host $start.Output
    if ($start.Output -match 'Error') {
        Stop-Fatal '启动 Activity 失败' @(
            ('"' + $script:AdbExe + '" -s ' + $script:AdbSerial + ' shell am start -n ' + $script:AppActivity),
            ('"' + $script:AdbExe + '" -s ' + $script:AdbSerial + ' shell pm list packages | Select-String devicefit'),
            '检查手机是否锁屏（锁屏会导致启动失败）'
        )
    }
    Write-Ok 'App 已启动'

    Write-Step '步骤 9/9  抓 logcat'
    Write-Info '等 3 秒让 App 完成首屏...'
    Start-Sleep -Seconds 3
    $logcatFile = Join-Path $script:LogDir ('logcat-' + $script:Stamp + '.txt')
    $lc = Invoke-Adb -AdbArgs @('logcat', '-d', '-t', '300')
    try {
        $lc.Output | Out-File -LiteralPath $logcatFile -Encoding utf8 -ErrorAction Stop
        $script:LogcatFile = $logcatFile
        Write-Ok ('logcat 已保存: ' + $logcatFile)
    } catch {
        Write-Warn ('写 logcat 文件失败: ' + $_.Exception.Message)
        Write-Info '可手动执行下面的命令保存:'
        Write-Host ('"' + $script:AdbExe + '" -s ' + $script:AdbSerial + ' logcat -d -t 300 > "' + $logcatFile + '"')
    }
    $null = Invoke-Adb -AdbArgs @('shell', 'pidof', $script:AppId)
}

# ===================== 汇总 =====================
function Show-Summary {
    param([string]$Git)
    Write-Step '结果汇总'
    $apk = Join-Path $script:Repo 'app\build\outputs\apk\debug\app-debug.apk'
    $branch = ''
    $commit = ''
    if ($Git) {
        $branch = (Invoke-Captured $Git @('-C', $script:Repo, 'rev-parse', '--abbrev-ref', 'HEAD')).Output.Trim()
        $commit = (Invoke-Captured $Git @('-C', $script:Repo, 'log', '--oneline', '-1')).Output.Trim()
    }
    Write-Host ('  APK      : ' + $apk) -ForegroundColor White
    Write-Host ('  设备型号 : ' + $script:DeviceModel) -ForegroundColor White
    Write-Host ('  run 日志 : ' + $script:LogFile) -ForegroundColor White
    if ($script:LogcatFile) {
        Write-Host ('  logcat   : ' + $script:LogcatFile) -ForegroundColor White
    } else {
        Write-Host ('  logcat   : (未生成，见上面的 [WARN])') -ForegroundColor White
    }
    Write-Host ('  仓库     : ' + $script:Repo) -ForegroundColor White
    Write-Host ('  分支/提交: ' + $branch + ' / ' + $commit) -ForegroundColor White
    Write-Host ''
    Write-Host '  本脚本没有改业务源码、没有 commit、没有删原仓库。' -ForegroundColor Gray
}

# ===================== 主流程 =====================
$gitForSummary = $null
try {
    Initialize-Log

    Resolve-Repo                 # 1 找仓库（含非 ASCII 自动复制）
    Resolve-Jdk17                # 2 JDK 17
    $sdk = Resolve-AndroidSdk    # 3 Android SDK + local.properties
    Connect-Device $sdk          # 4 adb + 设备
    Resolve-Branch               # 5 bundle/patch -> review-combined
    $gitForSummary = Get-GitExe
    Invoke-Build                 # 6/7 单元测试 + assembleDebug
    Install-And-Log              # 8/9 装机 + 启动 + logcat

    Show-Summary $gitForSummary
    Write-Ok '全部步骤完成'
} catch {
    $msg = $_.Exception.Message
    if ($msg -notlike 'FATAL:*') {
        Write-Fail ('脚本出现意外错误: ' + $msg)
        Write-Info ('出错位置: ' + $_.InvocationInfo.PositionMessage)
        Write-Info '把日志发给我时请顺便说明卡在哪一步'
        $script:HadFailure = $true
    }
} finally {
    Write-Host ''
    Write-Host '------------------------------------------------------------' -ForegroundColor Cyan
    if ($script:HadFailure) {
        Write-Host '  结果: 有失败，请把日志发给我' -ForegroundColor Red
    } else {
        Write-Host '  结果: 全部成功' -ForegroundColor Green
    }
    Write-Host ('  日志目录: ' + $script:LogDir)
    Write-Host ''
    Write-Host '  把 logs 目录里的日志发给我' -ForegroundColor Yellow
    Write-Host '------------------------------------------------------------' -ForegroundColor Cyan
    if ($script:TranscriptOn) {
        try { Stop-Transcript | Out-Null } catch { }
    }
    Write-Host ''
    Read-Host '按 Enter 键关闭窗口' | Out-Null
}
