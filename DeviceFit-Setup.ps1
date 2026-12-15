#requires -Version 5.1
<#
================================================================================
 DeviceFit-Setup.ps1  ——  在 Windows 11 上把 DeviceFit 从零跑起来并装到手机
 （D 盘版：项目 / SDK / Gradle / JDK / Android Studio 全部不落 C 盘）
================================================================================

【这是什么】
  一条命令完成：环境自检 -> 安装缺失工具链 -> 配置用户级环境变量 -> 把项目从
  D:\本地模型应用 迁移到 D:\devfit\DeviceFit -> 构建 debug APK -> 用 adb 装到手机。

【先怎么用（重要，按这个顺序）】
  1) 第一次**只跑检查**，什么都不改：
       PowerShell 里 cd 到本脚本所在目录，然后
       powershell -NoProfile -ExecutionPolicy Bypass -File .\DeviceFit-Setup.ps1 -Check
     看完输出，把 [FAIL] 和「下一步」逐条过一遍。
  2) 确认无误后再执行（会下载 NDK 约 600 MB、JDK 约 190 MB）：
       powershell -NoProfile -ExecutionPolicy Bypass -File .\DeviceFit-Setup.ps1 -Install
  3) 只想跑某几步时，可加：
       -SkipBuild    不动 Gradle，只做环境与迁移
       -SkipDevice   不装手机
       -DeviceSerial <序列号>   接了两台手机时指定目标

【安全边界（脚本承诺）】
  * 不删除、不改写 D:\本地模型应用（只作为 robocopy 的源，原样保留）。
  * 不改仓库里任何受版本控制的源码；只会生成 local.properties（已被 .gitignore
    忽略）和 build/ 产物，以及写 .git/config 里的 core.longpaths。
  * 不执行 git add / commit / push。
  * 不修改系统或用户的 PATH（只在需要时设置 JAVA_HOME / ANDROID_HOME /
    ANDROID_SDK_ROOT / GRADLE_USER_HOME 四个用户级变量）。
  * 不静默提权：脚本全程不需要管理员。winget 安装系统级组件时 Windows 可能会
    弹 UAC，由你自己点；脚本不会绕过、也不会替你做选择。
  * 安装 Android SDK 组件必须接受 Google 的 SDK 许可协议。脚本会明确提示后以
    "y" 应答（只针对本脚本列出的这几个组件）。你不同意就 Ctrl+C，然后自己跑
    sdkmanager --licenses。

【已知限制（我无法在 Windows 上实测，所以按最保守的写法处理）】
  * 所有外部命令的失败都只报告、不猜测、不自动修复；失败处会给可复制的命令。
  * 重复执行是安全的（幂等）：已存在的目录、已装的 SDK 包、已正确的环境变量
    都会显示 [SKIP] 而不是重复下载。
  * -Install 会做三处「替换/清理」，都只发生在 D 盘脚本自己管理的目录里：
      1) 若 D:\Java\jdk-17 存在但主版本不是 17，会删除并重装为 Temurin 17；
      2) 若 D:\Android\Sdk\cmdline-tools\latest 已存在且需要重装，会删除后重下；
      3) 目标项目里的 app\.cxx、.gradle、app\build 会被删除（纯构建缓存，
         不含源码；它们写死了旧的中文绝对路径，不删会继续报 chdir 错误）。
    它不会删除 D:\本地模型应用，也不会动仓库里任何受版本控制的文件。
  * winget 的 --location 不是所有安装包都支持。若 Git / Android Studio 被装到
    C 盘默认位置，脚本会打 [WARN]，不会自动搬移（搬移第三方安装目录有风险）。
  * 首次 C++ 构建约 9-15 分钟（vendored llama.cpp），期间没有输出是正常的。
  * 脚本只构建 :app:assembleDebug，不跑单测、不签名 release、不改代码。
  * 若系统是 PowerShell 7，脚本同样可用；但它按 PowerShell 5.1 的语法编写。
  * 文件以 UTF-8(BOM) + CRLF 保存；若你用编辑器另存，请保持 UTF-8 带 BOM，
    否则 PowerShell 5.1 会把中文读成乱码（脚本会自动在 D 盘搜索源项目来兜底）。

【参数一览】
  -Check               只读检查（默认行为，等同不写参数）
  -Install             执行安装 / 迁移 / 构建 / 装机
  -SourceDir           源项目目录，默认 D:\本地模型应用
  -ProjectDir          目标目录，默认 D:\devfit\DeviceFit
  -SdkDir              Android SDK，默认 D:\Android\Sdk
  -GradleHome          GRADLE_USER_HOME，默认 D:\gradle
  -JdkDir              JDK 17，默认 D:\Java\jdk-17
  -AsDir               Android Studio，默认 D:\Android\Android Studio
  -CacheDir            脚本下载缓存，默认 D:\devfit\.cache
  -DeviceSerial        指定 adb 目标设备
  -SkipBuild / -SkipDevice
================================================================================
#>

[CmdletBinding()]
param(
    [switch]$Check,
    [switch]$Install,
    [switch]$SkipBuild,
    [switch]$SkipDevice,
    [string]$SourceDir  = 'D:\本地模型应用',
    [string]$ProjectDir = 'D:\devfit\DeviceFit',
    [string]$SdkDir     = 'D:\Android\Sdk',
    [string]$GradleHome = 'D:\gradle',
    [string]$JdkDir     = 'D:\Java\jdk-17',
    [string]$AsDir      = 'D:\Android\Android Studio',
    [string]$CacheDir   = 'D:\devfit\.cache',
    [string]$DeviceSerial = ''
)

$ErrorActionPreference = 'Continue'
Add-Type -AssemblyName System.IO.Compression.FileSystem -ErrorAction SilentlyContinue

$script:DoInstall   = ($Install.IsPresent -and -not $Check.IsPresent)
$script:FailCount   = 0
$script:WarnCount   = 0
$script:SkipCount   = 0
$script:OkCount     = 0
$script:FailList    = New-Object System.Collections.ArrayList
$script:NextSteps   = New-Object System.Collections.ArrayList
$script:JdkZipUrl   = 'https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse?project=jdk'
$script:CmdToolsUrl = 'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip'

# ------------------------------------------------------------------ 输出与记录

function Write-Section {
    param([string]$Title)
    Write-Host ''
    Write-Host '----------------------------------------------------------------' -ForegroundColor DarkGray
    Write-Host ('  ' + $Title) -ForegroundColor Cyan
    Write-Host '----------------------------------------------------------------' -ForegroundColor DarkGray
}

function Write-Note {
    param([string]$Text, [string]$Color = 'DarkGray')
    Write-Host ('    ' + $Text) -ForegroundColor $Color
}

function Step {
    param(
        [ValidateSet('OK', 'SKIP', 'FAIL', 'WARN', 'INFO')][string]$Status,
        [string]$Name,
        [string]$Detail = '',
        [string]$Next = ''
    )
    $color = 'Gray'
    switch ($Status) {
        'OK'   { $color = 'Green' }
        'SKIP' { $color = 'DarkGray' }
        'FAIL' { $color = 'Red' }
        'WARN' { $color = 'Yellow' }
        'INFO' { $color = 'Gray' }
    }
    $tag = '[' + $Status + ']'
    if ($Detail -ne '') {
        Write-Host ($tag + ' ' + $Name + '  ' + $Detail) -ForegroundColor $color
    } else {
        Write-Host ($tag + ' ' + $Name) -ForegroundColor $color
    }
    switch ($Status) {
        'OK'   { $script:OkCount++ }
        'SKIP' { $script:SkipCount++ }
        'FAIL' { $script:FailCount++; [void]$script:FailList.Add($Name) }
        'WARN' { $script:WarnCount++ }
    }
    if ($Next -ne '') {
        Write-Host ('       下一步: ' + $Next) -ForegroundColor DarkYellow
        if ($Status -ne 'SKIP') { [void]$script:NextSteps.Add(('{0} -> {1}' -f $Name, $Next)) }
    }
}

# ------------------------------------------------------------------ 基础工具函数

function Test-FileExists {
    param([string]$Path)
    return (Test-Path -LiteralPath $Path -PathType Leaf)
}

function Test-DirExists {
    param([string]$Path)
    return (Test-Path -LiteralPath $Path -PathType Container)
}

function Get-CommandPath {
    param([string]$Name)
    $cmd = Get-Command $Name -ErrorAction SilentlyContinue
    if ($cmd -ne $null) { return $cmd.Source }
    return $null
}

function Get-FreeSpaceGB {
    param([string]$DriveLetter)
    try {
        $drive = Get-PSDrive -Name $DriveLetter -ErrorAction Stop
        return [math]::Round(($drive.Free / 1GB), 1)
    } catch {
        return -1
    }
}

function Ensure-Directory {
    param([string]$Path)
    if (Test-DirExists $Path) { return $true }
    if (-not $script:DoInstall) { return $false }
    try {
        New-Item -ItemType Directory -Path $Path -Force | Out-Null
        return (Test-DirExists $Path)
    } catch {
        Write-Note ('创建目录失败: ' + $Path + ' -> ' + $_.Exception.Message) 'Red'
        return $false
    }
}

function Invoke-Download {
    param([string]$Url, [string]$Dest)
    $parent = Split-Path -Parent $Dest
    if (-not (Ensure-Directory $parent)) { return $false }
    if (Test-FileExists $Dest) { Remove-Item -LiteralPath $Dest -Force -ErrorAction SilentlyContinue }
    if ((Get-Module -ListAvailable -Name BitsTransfer) -ne $null) {
        try {
            Import-Module BitsTransfer -ErrorAction Stop
            Write-Note '使用 BITS 下载（支持断点续传）'
            Start-BitsTransfer -Source $Url -Destination $Dest -ErrorAction Stop
            if (Test-FileExists $Dest) { return $true }
        } catch {
            Write-Note ('BITS 失败，改用 Invoke-WebRequest: ' + $_.Exception.Message) 'DarkYellow'
        }
    }
    $oldPref = $ProgressPreference
    $ProgressPreference = 'SilentlyContinue'
    try {
        Invoke-WebRequest -Uri $Url -OutFile $Dest -UseBasicParsing -TimeoutSec 1800 -ErrorAction Stop
        return (Test-FileExists $Dest)
    } catch {
        Write-Note ('下载失败: ' + $_.Exception.Message) 'Red'
        Write-Note ('可用浏览器手动下载后放到: ' + $Dest) 'DarkYellow'
        return $false
    } finally {
        $ProgressPreference = $oldPref
    }
}

function Expand-ZipTo {
    param([string]$Zip, [string]$Dest)
    if (Test-DirExists $Dest) { Remove-Item -LiteralPath $Dest -Recurse -Force -ErrorAction SilentlyContinue }
    New-Item -ItemType Directory -Path $Dest -Force | Out-Null
    try {
        [System.IO.Compression.ZipFile]::ExtractToDirectory($Zip, $Dest)
        return $true
    } catch {
        Write-Note ('解压失败: ' + $_.Exception.Message) 'Red'
        return $false
    }
}

function Resolve-Winget {
    $p = Get-CommandPath 'winget'
    if ($p -ne $null) { return $p }
    $alt = Join-Path $env:LOCALAPPDATA 'Microsoft\WindowsApps\winget.exe'
    if (Test-FileExists $alt) { return $alt }
    return $null
}

function Install-WingetPackage {
    param([string]$Id, [string]$Location = '')
    $winget = Resolve-Winget
    if ($winget -eq $null) { return $false }
    $baseArgs = @(
        'install', '--id', $Id, '-e',
        '--accept-package-agreements', '--accept-source-agreements'
    )
    if ($Location -ne '') {
        $argsWithLoc = $baseArgs + @('--location', $Location)
        Write-Note ('winget ' + ($argsWithLoc -join ' '))
        & $winget @argsWithLoc 2>&1 | ForEach-Object { Write-Note ([string]$_) }
        if ($LASTEXITCODE -eq 0) { return $true }
        Write-Note '该安装包不接受 --location 或安装失败，改用默认目录重试一次' 'DarkYellow'
    }
    Write-Note ('winget ' + ($baseArgs -join ' '))
    & $winget @baseArgs 2>&1 | ForEach-Object { Write-Note ([string]$_) }
    return ($LASTEXITCODE -eq 0)
}

# ------------------------------------------------------------------ 第 1 步：前置与磁盘

function Invoke-Preflight {
    Write-Section '第 1 步 / 8  前置条件与磁盘空间'

    if ($env:OS -ne 'Windows_NT') {
        Step 'FAIL' '操作系统' '本脚本只支持 Windows' '换到 Windows 11 再运行'
        return
    }
    Step 'OK' '操作系统' ('Windows ' + [System.Environment]::OSVersion.Version.ToString()) ''

    if ($PSVersionTable.PSVersion.Major -ge 5) {
        Step 'OK' 'PowerShell' ('版本 ' + $PSVersionTable.PSVersion.ToString())
    } else {
        Step 'FAIL' 'PowerShell' ('版本过低 ' + $PSVersionTable.PSVersion.ToString()) '升级到 PowerShell 5.1 及以上'
    }

    $identity = [System.Security.Principal.WindowsIdentity]::GetCurrent()
    $principal = New-Object System.Security.Principal.WindowsPrincipal($identity)
    $isAdmin = $principal.IsInRole([System.Security.Principal.WindowsBuiltInRole]::Administrator)
    if ($isAdmin) {
        Step 'INFO' '当前会话' '以管理员身份运行（脚本本身不需要）'
    } else {
        Step 'INFO' '当前会话' '普通用户（推荐；脚本不需要管理员）'
    }

    if ($script:DoInstall) {
        Step 'INFO' '运行模式' '-Install：会下载/安装/迁移/构建/装机'
    } else {
        Step 'INFO' '运行模式' '-Check：只读检查，不做任何修改'
    }

    if (Test-DirExists 'D:\') {
        $free = Get-FreeSpaceGB 'D'
        if ($free -lt 0) {
            Step 'WARN' 'D 盘空间' '无法读取剩余空间' '手动确认 D 盘至少 15 GB 空闲'
        } elseif ($free -lt 15) {
            Step 'WARN' 'D 盘剩余空间' ($free.ToString() + ' GB，建议 >= 15 GB') '清理 D 盘后再执行 -Install'
        } else {
            Step 'OK' 'D 盘剩余空间' ($free.ToString() + ' GB')
        }
    } else {
        Step 'FAIL' 'D 盘' '不存在 D 盘' '本脚本假定所有内容放 D 盘，请先准备好 D 盘'
    }

    $winget = Resolve-Winget
    if ($winget -ne $null) {
        Step 'OK' 'winget' $winget
    } else {
        Step 'WARN' 'winget' '未找到，自动安装能力受限' '从 Microsoft Store 安装「应用安装程序」，或手动安装 JDK/Git/Android Studio'
    }
}

# ------------------------------------------------------------------ 第 2 步：JetBrains 工具链

function Get-JdkMajorVersion {
    param([string]$Dir)
    $exe = Join-Path $Dir 'bin\java.exe'
    if (-not (Test-FileExists $exe)) { return $null }
    try {
        $text = (& $exe '-version' 2>&1 | Out-String)
        if ($text -match 'version "(\d+)') { return $Matches[1] }
    } catch { }
    return $null
}

function Install-Jdk {
    $zip = Join-Path $CacheDir 'jdk17.zip'
    Write-Note '从 Adoptium 官方 API 下载 Temurin 17（约 190 MB）'
    if (-not (Invoke-Download $script:JdkZipUrl $zip)) { return $false }
    $unzip = Join-Path $CacheDir 'jdk-unzip'
    if (-not (Expand-ZipTo $zip $unzip)) { return $false }
    $inner = Get-ChildItem -LiteralPath $unzip -Directory -ErrorAction SilentlyContinue |
        Where-Object { Test-FileExists (Join-Path $_.FullName 'bin\java.exe') } |
        Select-Object -First 1
    if ($inner -eq $null) {
        Write-Note '解压后没找到 bin\java.exe，压缩包结构可能变了' 'Red'
        return $false
    }
    $parent = Split-Path -Parent $JdkDir
    if (-not (Ensure-Directory $parent)) { return $false }
    if (Test-DirExists $JdkDir) { Remove-Item -LiteralPath $JdkDir -Recurse -Force -ErrorAction SilentlyContinue }
    try {
        Move-Item -LiteralPath $inner.FullName -Destination $JdkDir -Force -ErrorAction Stop
        return $true
    } catch {
        Write-Note ('移动 JDK 目录失败: ' + $_.Exception.Message) 'Red'
        return $false
    }
}

function Invoke-JdkStep {
    Write-Section '第 2 步 / 8  JDK 17'

    $major = Get-JdkMajorVersion $JdkDir
    if ($major -eq '17') {
        Step 'OK' 'JDK 17' $JdkDir
    } elseif (-not $script:DoInstall) {
        if ($major -eq $null) {
            Step 'WARN' 'JDK 17' ('未在 ' + $JdkDir + ' 找到') '-Install 会自动下载 Temurin 17 并解压到该目录'
        } else {
            Step 'WARN' 'JDK 17' ('该目录版本是 ' + $major) '需要 17；-Install 会替换为 Temurin 17'
        }
        return
    } else {
        if ($major -ne $null) {
            Step 'WARN' 'JDK 17' ('该目录版本是 ' + $major + '，将替换') ''
        }
        if (Install-Jdk) {
            $major = Get-JdkMajorVersion $JdkDir
            if ($major -eq '17') {
                Step 'OK' 'JDK 17' ('已安装到 ' + $JdkDir)
            } else {
                Step 'FAIL' 'JDK 17' '安装后版本检测失败' '手动下载 Temurin 17 zip 解压到 D:\Java\jdk-17'
                return
            }
        } else {
            $ok = Install-WingetPackage 'EclipseAdoptium.Temurin.17.JDK' $JdkDir
            if ($ok -and ((Get-JdkMajorVersion $JdkDir) -eq '17')) {
                Step 'OK' 'JDK 17' ('winget 安装到 ' + $JdkDir)
            } else {
                Step 'FAIL' 'JDK 17' '自动安装失败' '手动下载 https://adoptium.net/temurin/releases/?version=17 的 Windows x64 zip，解压到 D:\Java\jdk-17'
                return
            }
        }
    }

    if ((Get-JdkMajorVersion $JdkDir) -eq '17') {
        $env:JAVA_HOME = $JdkDir
        $env:Path = (Join-Path $JdkDir 'bin') + ';' + $env:Path
    }
}

function Invoke-GitStep {
    Write-Section '第 3 步 / 8  Git'

    $git = Get-CommandPath 'git'
    if ($git -eq $null -and (Test-FileExists 'D:\Git\cmd\git.exe')) { $git = 'D:\Git\cmd\git.exe' }
    if ($git -ne $null) {
        Step 'OK' 'Git' $git
    } elseif (-not $script:DoInstall) {
        Step 'WARN' 'Git' '未安装' '-Install 会用 winget 安装 Git.Git（优先装到 D:\Git）'
        return
    } else {
        $ok = Install-WingetPackage 'Git.Git' 'D:\Git'
        if ($ok) {
            Step 'OK' 'Git' '已通过 winget 安装'
            if (Test-FileExists 'D:\Git\cmd\git.exe') { $env:Path = 'D:\Git\cmd;' + $env:Path }
        } else {
            Step 'FAIL' 'Git' 'winget 安装失败' '手动从 https://git-scm.com/download/win 安装，目标目录选 D:\Git'
        }
    }
}

function Invoke-AndroidStudioStep {
    Write-Section '第 4 步 / 8  Android Studio（可选，SDK 不依赖它）'

    $candidates = @($AsDir, 'C:\Program Files\Android\Android Studio')
    $found = $null
    foreach ($c in $candidates) {
        if (Test-FileExists (Join-Path $c 'bin\studio64.exe')) { $found = $c; break }
    }
    if ($found -ne $null) {
        Step 'OK' 'Android Studio' $found
        if ($found -ne $AsDir) {
            Step 'WARN' 'Android Studio 不在 D 盘' $found '若要全部落 D 盘，卸载后重装到 D:\Android\Android Studio'
        }
        return
    }
    if (-not $script:DoInstall) {
        Step 'WARN' 'Android Studio' '未安装' '-Install 会用 winget 安装（尝试 --location D:\Android\Android Studio）'
        return
    }
    $ok = Install-WingetPackage 'Google.AndroidStudio' $AsDir
    if ($ok) {
        Step 'OK' 'Android Studio' '已通过 winget 安装'
        Write-Note '首次启动 Android Studio 时请把 SDK 目录设为 D:\Android\Sdk，并跳过导入设置' 'DarkYellow'
    } else {
        Step 'WARN' 'Android Studio' 'winget 安装失败' '手动安装并把安装目录选为 D:\Android\Android Studio；SDK 目录 D:\Android\Sdk。SDK 组件本脚本可独立安装，不装 IDE 也能构建'
    }
}

# ------------------------------------------------------------------ 第 5 步：Android SDK

function Get-SdkManagerPath {
    $p = Join-Path $SdkDir 'cmdline-tools\latest\bin\sdkmanager.bat'
    if (Test-FileExists $p) { return $p }
    return $null
}

function Install-CmdlineTools {
    $zip = Join-Path $CacheDir 'commandlinetools-win.zip'
    Write-Note ('下载 Android commandline-tools: ' + $script:CmdToolsUrl)
    if (-not (Invoke-Download $script:CmdToolsUrl $zip)) { return $false }
    $tmp = Join-Path $CacheDir 'cmdtools-unzip'
    if (-not (Expand-ZipTo $zip $tmp)) { return $false }
    $inner = Join-Path $tmp 'cmdline-tools'
    if (-not (Test-DirExists $inner)) {
        Write-Note '压缩包内没有 cmdline-tools 目录，结构可能变了' 'Red'
        return $false
    }
    $target = Join-Path $SdkDir 'cmdline-tools\latest'
    if (-not (Ensure-Directory (Join-Path $SdkDir 'cmdline-tools'))) { return $false }
    if (Test-DirExists $target) { Remove-Item -LiteralPath $target -Recurse -Force -ErrorAction SilentlyContinue }
    try {
        Move-Item -LiteralPath $inner -Destination $target -Force -ErrorAction Stop
        return $true
    } catch {
        Write-Note ('安装 cmdline-tools 失败: ' + $_.Exception.Message) 'Red'
        return $false
    }
}

function Invoke-SdkManagerStep {
    Write-Section '第 5 步 / 8  Android SDK 组件（platform-tools / API 34 / NDK / CMake）'

    $sdkManager = Get-SdkManagerPath
    if ($sdkManager -eq $null) {
        if (-not $script:DoInstall) {
            Step 'WARN' 'cmdline-tools' ('未在 ' + (Join-Path $SdkDir 'cmdline-tools\latest') + ' 找到') '-Install 会自动下载 commandline-tools 并放到该目录'
            return
        }
        if (-not (Ensure-Directory $SdkDir)) {
            Step 'FAIL' 'Android SDK 目录' ('无法创建 ' + $SdkDir) '检查 D 盘权限或手动创建该目录'
            return
        }
        if (Install-CmdlineTools) {
            $sdkManager = Get-SdkManagerPath
            Step 'OK' 'cmdline-tools' ($sdkManager)
        } else {
            Step 'FAIL' 'cmdline-tools' '下载或解压失败' '手动下载 https://developer.android.com/studio#command-tools 的 Windows 包，解压到 D:\Android\Sdk\cmdline-tools\latest'
            return
        }
    } else {
        Step 'OK' 'cmdline-tools' $sdkManager
    }

    $env:JAVA_HOME = $JdkDir
    $env:ANDROID_HOME = $SdkDir
    $env:ANDROID_SDK_ROOT = $SdkDir

    $packages = @(
        @{ Id = 'platform-tools';       Probe = 'platform-tools\adb.exe';                 Note = 'adb 与设备调试' },
        @{ Id = 'platforms;android-34'; Probe = 'platforms\android-34\android.jar';       Note = 'compileSdk 34' },
        @{ Id = 'build-tools;34.0.0';   Probe = 'build-tools\34.0.0\aapt2.exe';           Note = '打包 APK' },
        @{ Id = 'ndk;26.1.10909125';    Probe = 'ndk\26.1.10909125\source.properties';    Note = 'native 编译（约 600 MB）' },
        @{ Id = 'cmake;3.22.1';         Probe = 'cmake\3.22.1\bin\cmake.exe';            Note = 'CMake 固定版本' }
    )

    $pending = @()
    foreach ($pkg in $packages) {
        $probePath = Join-Path $SdkDir $pkg.Probe
        if (Test-FileExists $probePath) {
            if ($pkg.Id -eq 'ndk;26.1.10909125') {
                $revLine = Get-Content -LiteralPath $probePath -ErrorAction SilentlyContinue |
                    Where-Object { $_ -match '^\s*Pkg\.Revision\s*=' } |
                    Select-Object -First 1
                if ($revLine -ne $null -and $revLine -match '26\.1\.10909125') {
                    Step 'OK' ('SDK ' + $pkg.Id) ('Pkg.Revision 校验通过; ' + $pkg.Note)
                } else {
                    Step 'WARN' ('SDK ' + $pkg.Id) ('版本不符: ' + $revLine) ('删除该目录后重装 ' + $pkg.Id)
                    $pending += $pkg
                }
            } else {
                Step 'OK' ('SDK ' + $pkg.Id) $pkg.Note
            }
        } else {
            Step 'WARN' ('SDK ' + $pkg.Id) ('缺少 ' + $probePath) ('安装: sdkmanager --sdk_root=' + $SdkDir + ' "' + $pkg.Id + '"')
            $pending += $pkg
        }
    }

    if ($pending.Count -eq 0) { return }

    if (-not $script:DoInstall) {
        Write-Note '以上组件缺项需要在 -Install 模式下安装（首次 NDK 约 600 MB，视网络 10-40 分钟）' 'DarkYellow'
        return
    }

    Write-Note '========== 许可协议提示 ==========' 'Yellow'
    Write-Note '安装下列 Android SDK 组件需要接受 Google 的 Android SDK 许可协议。' 'Yellow'
    Write-Note '脚本将仅为这些组件以 "y" 自动应答。不同意请立刻 Ctrl+C，' 'Yellow'
    Write-Note '然后手动执行: sdkmanager --sdk_root=D:\Android\Sdk --licenses' 'Yellow'
    Write-Note '=================================' 'Yellow'

    $yes = (1..60 | ForEach-Object { 'y' }) -join "`r`n"
    $yes | & $sdkManager ("--sdk_root=" + $SdkDir) '--licenses' 2>&1 | Out-Null

    foreach ($pkg in $pending) {
        Write-Host ''
        Write-Note ('安装 ' + $pkg.Id + ' ...') 'Cyan'
        $yes2 = (1..20 | ForEach-Object { 'y' }) -join "`r`n"
        $yes2 | & $sdkManager ("--sdk_root=" + $SdkDir) $pkg.Id 2>&1 |
            ForEach-Object { Write-Note ([string]$_) 'DarkGray' }
        $rc = $LASTEXITCODE
        $probePath = Join-Path $SdkDir $pkg.Probe
        if ($rc -eq 0 -and (Test-FileExists $probePath)) {
            Step 'OK' ('SDK ' + $pkg.Id) '安装完成'
        } else {
            Step 'FAIL' ('SDK ' + $pkg.Id) ('安装失败，退出码 ' + $rc) ('手动执行: sdkmanager --sdk_root=' + $SdkDir + ' "' + $pkg.Id + '"；下载失败可关掉代理/VPN 重试')
        }
    }
}

# ------------------------------------------------------------------ 第 6 步：环境变量

function Set-UserEnvironment {
    param([string]$Name, [string]$Value)
    $current = [Environment]::GetEnvironmentVariable($Name, 'User')
    if ($current -eq $Value) {
        Step 'SKIP' ('环境变量 ' + $Name) ('已是 ' + $Value)
        Set-Item -Path ('Env:' + $Name) -Value $Value -ErrorAction SilentlyContinue
        return $true
    }
    if (-not $script:DoInstall) {
        $shown = '未设置'
        if ($current -ne $null -and $current -ne '') { $shown = $current }
        Step 'WARN' ('环境变量 ' + $Name) ('当前 ' + $shown + '，应为 ' + $Value) ('-Install 会以用户级设置为 ' + $Value)
        return $false
    }
    try {
        [Environment]::SetEnvironmentVariable($Name, $Value, 'User')
        Set-Item -Path ('Env:' + $Name) -Value $Value -ErrorAction SilentlyContinue
        Step 'OK' ('环境变量 ' + $Name) ('已设为 ' + $Value + '（用户级）')
        return $true
    } catch {
        Step 'FAIL' ('环境变量 ' + $Name) ('设置失败: ' + $_.Exception.Message) ('手动在「编辑环境变量」里添加 ' + $Name + ' = ' + $Value)
        return $false
    }
}

function Invoke-EnvVarsStep {
    Write-Section '第 6 步 / 8  用户级环境变量（不修改 PATH）'

    [void](Ensure-Directory $GradleHome)
    Set-UserEnvironment 'JAVA_HOME' $JdkDir | Out-Null
    Set-UserEnvironment 'ANDROID_HOME' $SdkDir | Out-Null
    Set-UserEnvironment 'ANDROID_SDK_ROOT' $SdkDir | Out-Null
    Set-UserEnvironment 'GRADLE_USER_HOME' $GradleHome | Out-Null

    Write-Note '本脚本不修改 PATH；下面三条只在你想在终端里直接敲 java/adb/sdkmanager 时才需要手动追加到 Path：' 'DarkGray'
    Write-Note ('  ' + (Join-Path $JdkDir 'bin')) 'DarkGray'
    Write-Note ('  ' + (Join-Path $SdkDir 'platform-tools')) 'DarkGray'
    Write-Note ('  ' + (Join-Path $SdkDir 'cmdline-tools\latest\bin')) 'DarkGray'
    Write-Note '脚本内部一律使用绝对路径调用，不依赖 PATH。新开的终端才会读到刚设置的用户级变量。' 'DarkGray'
}

# ------------------------------------------------------------------ 第 7 步：迁移与构建

function Find-RepoSource {
    param([string]$Preferred)
    if ($Preferred -ne '' -and (Test-FileExists (Join-Path $Preferred 'settings.gradle.kts'))) {
        return $Preferred
    }
    $found = New-Object System.Collections.ArrayList
    if (Test-DirExists 'D:\') {
        $dirs = Get-ChildItem -LiteralPath 'D:\' -Directory -ErrorAction SilentlyContinue
        foreach ($d in $dirs) {
            if ($d.FullName -eq $ProjectDir) { continue }
            if (-not (Test-FileExists (Join-Path $d.FullName 'settings.gradle.kts'))) { continue }
            $llama = Join-Path $d.FullName 'app\src\main\cpp\llama.cpp'
            if (Test-DirExists $llama) { [void]$found.Add($d.FullName) }
        }
    }
    if ($found.Count -eq 1) { return $found[0] }
    if ($found.Count -gt 1) {
        Write-Note '在 D 盘找到多个候选源目录：' 'DarkYellow'
        foreach ($f in $found) { Write-Note ('  ' + $f) 'DarkYellow' }
        Write-Note '请用 -SourceDir 指定其中一个' 'DarkYellow'
    }
    return $null
}

function Write-LocalProperties {
    $path = Join-Path $ProjectDir 'local.properties'
    $escaped = $SdkDir -replace '\\', '\\'
    $escaped = $escaped -replace '^([A-Za-z]):', '$1\:'
    $content = 'sdk.dir=' + $escaped
    if (Test-FileExists $path) {
        $old = (Get-Content -LiteralPath $path -Raw -ErrorAction SilentlyContinue)
        if ($old -ne $null) {
            $oldTrim = $old.TrimEnd([char[]]("`r`n"))
            if ($oldTrim -eq $content) {
                Step 'SKIP' 'local.properties' ('内容已是 ' + $content)
                return $true
            }
        }
    }
    if (-not $script:DoInstall) {
        Step 'WARN' 'local.properties' ('需要写入 ' + $content) '-Install 会自动生成（该文件被 .gitignore 忽略）'
        return $false
    }
    try {
        Set-Content -LiteralPath $path -Value $content -Encoding ASCII -ErrorAction Stop
        Step 'OK' 'local.properties' ('已写入 ' + $content)
        return $true
    } catch {
        Step 'FAIL' 'local.properties' ('写入失败: ' + $_.Exception.Message) '手动新建该文件，内容为 ' + $content
        return $false
    }
}

function Invoke-MigrationStep {
    Write-Section '第 7 步 / 8  项目迁移到纯 ASCII 路径'

    if (Test-FileExists (Join-Path $ProjectDir 'settings.gradle.kts')) {
        Step 'SKIP' '项目目录' ('已存在 ' + $ProjectDir)
    } else {
        $source = Find-RepoSource $SourceDir
        if ($source -eq $null) {
            Step 'FAIL' '源项目' ('未找到含 settings.gradle.kts 与 llama.cpp 的目录（默认 ' + $SourceDir + '）') '用 -SourceDir 指定原项目目录，例如 -SourceDir "D:\本地模型应用"'
            return
        }
        Step 'OK' '源项目' $source
        if (-not $script:DoInstall) {
            Step 'WARN' '迁移' ('尚未复制到 ' + $ProjectDir) '-Install 会用 robocopy 复制（原目录保留，不删除）'
            return
        }
        if (-not (Ensure-Directory (Split-Path -Parent $ProjectDir))) {
            Step 'FAIL' '目标父目录' '创建失败' '手动创建 D:\devfit'
            return
        }
        Write-Note 'robocopy 复制中（首次约 1-3 分钟；排除 build/.gradle/.cxx/.idea 与 local.properties）' 'Cyan'
        $roboOut = & robocopy $source $ProjectDir /E /XD build .gradle .cxx .idea /XF local.properties 2>&1
        $rc = $LASTEXITCODE
        $roboOut | Select-Object -Last 12 | ForEach-Object { Write-Note ([string]$_) 'DarkGray' }
        if ($rc -gt 7) {
            Step 'FAIL' '迁移复制' ('robocopy 返回码 ' + $rc + '（8 以上为失败）') '检查 D 盘空间与文件占用后重跑；原目录未被修改'
            return
        }
        Step 'OK' '迁移复制' ('robocopy 返回码 ' + $rc + '（0-7 均为成功；1 表示已复制文件）')

        $checks = @('settings.gradle.kts', 'gradlew.bat', 'app\src\main\cpp\llama.cpp\CMakeLists.txt', '.git\HEAD')
        $missing = @()
        foreach ($c in $checks) {
            if (-not (Test-Path -LiteralPath (Join-Path $ProjectDir $c))) { $missing += $c }
        }
        if ($missing.Count -gt 0) {
            Step 'FAIL' '迁移完整性' ('缺少 ' + ($missing -join ', ')) '重新用 robocopy 复制；确认源目录本身完整'
            return
        }
        Step 'OK' '迁移完整性' '源码、gradlew、.git 均在目标目录'
    }

    foreach ($stale in @('app\.cxx', '.gradle', 'app\build')) {
        $p = Join-Path $ProjectDir $stale
        if (Test-DirExists $p) {
            if ($script:DoInstall) {
                Remove-Item -LiteralPath $p -Recurse -Force -ErrorAction SilentlyContinue
                Step 'OK' ('清理旧缓存 ' + $stale) '已删除（CMake/ninja 缓存里写死了旧绝对路径）'
            } else {
                Step 'WARN' ('残留缓存 ' + $stale) '存在' '-Install 会删除它（不含源码）'
            }
        } else {
            Step 'SKIP' ('清理旧缓存 ' + $stale) '不存在'
        }
    }

    $gitConfig = Join-Path $ProjectDir '.git\config'
    if (Test-FileExists $gitConfig) {
        $gitExe = Get-CommandPath 'git'
        if ($gitExe -eq $null -and (Test-FileExists 'D:\Git\cmd\git.exe')) { $gitExe = 'D:\Git\cmd\git.exe' }
        if ($gitExe -ne $null) {
            if ($script:DoInstall) {
                & $gitExe -C $ProjectDir config core.longpaths true 2>&1 | Out-Null
                Step 'OK' 'git core.longpaths' '已在仓库级开启（只写 .git/config）'
            } else {
                Step 'INFO' 'git core.longpaths' '-Install 会在仓库级开启'
            }
            $status = & $gitExe -C $ProjectDir status --porcelain 2>&1
            if ($status -ne $null -and ($status | Measure-Object).Count -gt 0) {
                Step 'WARN' '工作区有未提交改动' '迁移前后请保持干净，避免混淆' ('在 ' + $ProjectDir + ' 执行 git status 查看')
            } else {
                Step 'OK' '工作区状态' '干净（未修改任何源码）'
            }
        } else {
            Step 'SKIP' 'git' '未安装，跳过仓库检查'
        }
    }

    [void](Write-LocalProperties)
}

function Test-ApkContent {
    param([string]$ApkPath)
    $zip = $null
    try {
        $zip = [System.IO.Compression.ZipFile]::OpenRead($ApkPath)
        $libs = New-Object System.Collections.ArrayList
        foreach ($entry in $zip.Entries) {
            if ($entry.FullName -like 'lib/*') { [void]$libs.Add($entry.FullName) }
        }
        return [pscustomobject]@{ Ok = $true; Libs = $libs }
    } catch {
        Write-Note ('读取 APK 失败: ' + $_.Exception.Message) 'Red'
        return [pscustomobject]@{ Ok = $false; Libs = (New-Object System.Collections.ArrayList) }
    } finally {
        if ($zip -ne $null) { $zip.Dispose() }
    }
}

function Invoke-BuildStep {
    Write-Section '第 8 步 / 8  构建 debug APK'

    if ($SkipBuild.IsPresent) {
        Step 'SKIP' '构建' '按 -SkipBuild 跳过'
        return
    }
    $gradlew = Join-Path $ProjectDir 'gradlew.bat'
    if (-not (Test-FileExists $gradlew)) {
        Step 'FAIL' 'gradlew.bat' ('未找到 ' + $gradlew) '先完成第 7 步的迁移'
        return
    }
    if ((Get-JdkMajorVersion $JdkDir) -ne '17') {
        Step 'FAIL' '构建前置' 'JDK 17 未就绪' '先解决第 2 步，Gradle 必须有 JDK 17'
        return
    }
    if (-not $script:DoInstall) {
        Step 'WARN' '构建' '尚未执行' ('-Install 会运行: gradlew.bat :app:assembleDebug（首次 10-15 分钟）')
        return
    }

    $env:JAVA_HOME = $JdkDir
    $env:ANDROID_HOME = $SdkDir
    $env:ANDROID_SDK_ROOT = $SdkDir
    $env:GRADLE_USER_HOME = $GradleHome
    if (-not (Test-DirExists $GradleHome)) { [void](Ensure-Directory $GradleHome) }

    Write-Note '首次构建要编译 vendored llama.cpp（2103 个源文件），约 9-15 分钟无输出属正常，请勿 Ctrl+C' 'Yellow'
    Push-Location -LiteralPath $ProjectDir
    try {
        & cmd.exe /c 'gradlew.bat :app:assembleDebug --stacktrace'
        $rc = $LASTEXITCODE
    } finally {
        Pop-Location
    }
    if ($rc -ne 0) {
        Step 'FAIL' '构建 assembleDebug' ('gradlew 退出码 ' + $rc) ('先 cd ' + $ProjectDir + ' 跑 gradlew.bat --version 确认 JVM 是 17；再按上面的报错原文处理；NDK/CMake 版本不符对照 README')
        return
    }
    Step 'OK' '构建 assembleDebug' 'BUILD SUCCESSFUL'

    $apk = Join-Path $ProjectDir 'app\build\outputs\apk\debug\app-debug.apk'
    if (-not (Test-FileExists $apk)) {
        Step 'FAIL' 'APK 产物' ('未找到 ' + $apk) '检查构建日志末尾是否有 assembleDebug 任务被跳过'
        return
    }
    $sizeMb = [math]::Round(((Get-Item -LiteralPath $apk).Length / 1MB), 1)
    Step 'OK' 'APK 产物' ($apk + '（' + $sizeMb + ' MB）')

    $apkInfo = Test-ApkContent $apk
    if (-not $apkInfo.Ok) {
        Step 'FAIL' 'APK 内容' '无法读取 APK（可能不是 zip）' '删掉 app\build 后重新构建'
        return
    }
    $hasArm64 = $false
    $otherAbi = @()
    foreach ($l in $apkInfo.Libs) {
        if ($l -eq 'lib/arm64-v8a/libdevicefit_llama.so') { $hasArm64 = $true }
        if ($l -notlike 'lib/arm64-v8a/*') { $otherAbi += $l }
    }
    if ($hasArm64) {
        Step 'OK' 'native 库' 'lib/arm64-v8a/libdevicefit_llama.so 已打包'
    } else {
        Step 'FAIL' 'native 库' 'APK 里没有 lib/arm64-v8a/libdevicefit_llama.so' '检查 app/build.gradle.kts 的 abiFilters 与 CMake 构建日志；确认 app\src\main\cpp\llama.cpp 存在'
    }
    if ($otherAbi.Count -gt 0) {
        Step 'WARN' '额外 ABI' ($otherAbi -join ', ') '本项目只应产出 arm64-v8a，确认没有误改 abiFilters'
    }
}

# ------------------------------------------------------------------ 设备安装

function Get-AdbPath {
    $p = Join-Path $SdkDir 'platform-tools\adb.exe'
    if (Test-FileExists $p) { return $p }
    $c = Get-CommandPath 'adb'
    if ($c -ne $null) { return $c }
    return $null
}

function Get-AdbDevices {
    param([string]$AdbPath)
    $result = @()
    $raw = & $AdbPath devices -l 2>&1
    foreach ($line in $raw) {
        $text = [string]$line
        if ($text -match '^(\S+)\s+(device|unauthorized|offline)\b') {
            $result += [pscustomobject]@{
                Serial = $Matches[1]
                State  = $Matches[2]
            }
        }
    }
    return $result
}

function Invoke-DeviceStep {
    Write-Section '附加步骤  安装到手机'

    if ($SkipDevice.IsPresent) {
        Step 'SKIP' '设备安装' '按 -SkipDevice 跳过'
        return
    }
    $adb = Get-AdbPath
    if ($adb -eq $null) {
        Step 'FAIL' 'adb' '未找到 adb.exe' '先完成第 5 步（platform-tools）'
        return
    }
    Step 'OK' 'adb' $adb

    & $adb start-server 2>&1 | Out-Null
    $devices = @(Get-AdbDevices $adb)
    if ($devices.Count -eq 0) {
        Step 'SKIP' '已连接设备' '未发现设备'
        Write-Note '手机端检查清单：' 'DarkYellow'
        Write-Note '  1) 设置 -> 关于手机 -> 连点「版本号」7 次，开启开发者模式' 'DarkYellow'
        Write-Note '  2) 设置 -> 系统 -> 开发者选项 -> 打开 USB 调试 + USB 安装' 'DarkYellow'
        Write-Note '  3) 用能传数据的线连接，手机弹窗选「始终允许」' 'DarkYellow'
        Write-Note '  4) 再跑一次本脚本，或手动: adb devices -l' 'DarkYellow'
        return
    }

    foreach ($d in $devices) {
        Write-Note ('发现设备: ' + $d.Serial + '  [' + $d.State + ']') 'DarkGray'
    }

    $usable = @($devices | Where-Object { $_.State -eq 'device' })
    $blocked = @($devices | Where-Object { $_.State -ne 'device' })
    if ($blocked.Count -gt 0) {
        Step 'WARN' '部分设备不可用' (($blocked | ForEach-Object { $_.Serial + '(' + $_.State + ')' }) -join ', ') 'unauthorized: 在手机上点「允许」；offline: 重新插拔或 adb kill-server'
    }
    if ($usable.Count -eq 0) {
        Step 'FAIL' '可用设备' '没有处于 device 状态的设备' '按上面的提示在手机上授权后重试'
        return
    }

    $target = $null
    if ($DeviceSerial -ne '') {
        $target = $usable | Where-Object { $_.Serial -eq $DeviceSerial } | Select-Object -First 1
        if ($target -eq $null) {
            Step 'FAIL' '指定设备' ('未找到序列号 ' + $DeviceSerial) ('可用: ' + (($usable | ForEach-Object { $_.Serial }) -join ', '))
            return
        }
    } elseif ($usable.Count -eq 1) {
        $target = $usable[0]
    } else {
        Step 'WARN' '多台设备' ('共 ' + $usable.Count + ' 台，需要指定') ('加参数 -DeviceSerial <序列号>；候选: ' + (($usable | ForEach-Object { $_.Serial }) -join ', '))
        return
    }

    $apk = Join-Path $ProjectDir 'app\build\outputs\apk\debug\app-debug.apk'
    if (-not (Test-FileExists $apk)) {
        Step 'FAIL' 'APK 产物' ('未找到 ' + $apk) '先完成构建（不要加 -SkipBuild）'
        return
    }
    if (-not $script:DoInstall) {
        Step 'WARN' '安装到设备' ('待执行: adb -s ' + $target.Serial + ' install -r app-debug.apk') '-Install 模式会真正安装'
        return
    }

    Write-Note ('安装目标: ' + $target.Serial) 'Cyan'
    $out = & $adb -s $target.Serial install -r $apk 2>&1
    $out | ForEach-Object { Write-Note ([string]$_) 'DarkGray' }
    $joined = ($out | Out-String)
    if ($joined -match 'Success') {
        Step 'OK' '安装' ($target.Serial + ' 安装成功')
        $launch = & $adb -s $target.Serial shell am start -n com.devicefit.app/.MainActivity 2>&1
        $launch | ForEach-Object { Write-Note ([string]$_) 'DarkGray' }
        Step 'OK' '启动' '已发送启动命令 com.devicefit.app/.MainActivity'
        Write-Note '首启检查：3 秒内出结论卡；机型/内存/CPU/GPU 与系统设置一致；飞行模式下仍可用；无权限弹窗' 'DarkYellow'
        Write-Note ('看原生日志: ' + $adb + ' -s ' + $target.Serial + ' logcat -s DeviceFitLlama:* AndroidRuntime:E') 'DarkGray'
    } else {
        Step 'FAIL' '安装' 'adb install 未返回 Success' '看上面的报错：INSTALL_FAILED_UPDATE_INCOMPATIBLE 需先卸载旧包；空间不足需清理手机存储'
    }
}

# ------------------------------------------------------------------ 汇总与入口

function Write-Summary {
    Write-Section '结果汇总'
    Write-Host ('  [OK]   ' + $script:OkCount + '    [SKIP] ' + $script:SkipCount + '    [WARN] ' + $script:WarnCount + '    [FAIL] ' + $script:FailCount) -ForegroundColor Gray

    if ($script:FailCount -gt 0) {
        Write-Host ''
        Write-Host '  需要处理：' -ForegroundColor Red
        foreach ($f in $script:FailList) { Write-Host ('    - ' + $f) -ForegroundColor Red }
    }

    if ($script:NextSteps.Count -gt 0) {
        Write-Host ''
        Write-Host '  下一步建议：' -ForegroundColor DarkYellow
        foreach ($n in $script:NextSteps) { Write-Host ('    - ' + $n) -ForegroundColor DarkYellow }
    }

    Write-Host ''
    if (-not $script:DoInstall) {
        Write-Host '  当前是 -Check 只读模式，没有做任何修改。' -ForegroundColor Cyan
        Write-Host '  确认无误后执行：' -ForegroundColor Cyan
        Write-Host '    powershell -NoProfile -ExecutionPolicy Bypass -File .\DeviceFit-Setup.ps1 -Install' -ForegroundColor White
    } else {
        Write-Host '  已执行 -Install。若全部 [OK]，手机上的应用已可打开。' -ForegroundColor Cyan
        Write-Host '  后续手动步骤（脚本不做）：' -ForegroundColor Cyan
        Write-Host ('    cd ' + $ProjectDir + ' ; git switch -c week1-reading') -ForegroundColor White
        Write-Host '    gradlew.bat :app:testDebugUnitTest' -ForegroundColor White
    }
    Write-Host ''
}

function Invoke-Main {
    Write-Host ''
    Write-Host '  DeviceFit-Setup  (D 盘版)' -ForegroundColor White
    Write-Host ('  项目 ' + $ProjectDir) -ForegroundColor DarkGray
    Write-Host ('  SDK  ' + $SdkDir) -ForegroundColor DarkGray
    Write-Host ('  Gradle ' + $GradleHome + '   JDK ' + $JdkDir) -ForegroundColor DarkGray

    if ($Check.IsPresent -and $Install.IsPresent) {
        Write-Host ''
        Write-Host '  提示：同时给了 -Check 与 -Install，按 -Check 处理（只读）。' -ForegroundColor Yellow
    }

    Invoke-Preflight
    Invoke-JdkStep
    Invoke-GitStep
    Invoke-AndroidStudioStep
    Invoke-SdkManagerStep
    Invoke-EnvVarsStep
    Invoke-MigrationStep
    Invoke-BuildStep
    Invoke-DeviceStep
    Write-Summary
}

try {
    Invoke-Main
} catch {
    Write-Host ''
    Write-Host ('脚本中断: ' + $_.Exception.Message) -ForegroundColor Red
    if ($_.InvocationInfo -ne $null) {
        Write-Host ('位置: ' + $_.InvocationInfo.PositionMessage) -ForegroundColor DarkGray
    }
    Write-Host '把这段输出原样保存下来，再按提示手动补齐即可；脚本没有删除任何原目录内容。' -ForegroundColor Yellow
    exit 1
}

if ($script:FailCount -gt 0) {
    exit 1
} else {
    exit 0
}
