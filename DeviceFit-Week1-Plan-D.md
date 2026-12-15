# DeviceFit Week 1 任务包（D 盘版，12/15 周二 – 12/21 周一）

> **本周唯一目标**：这台 Windows 11 能从零构建出 APK，旧手机能跑起来，并且你能指着代码说出「数据怎么流动」。
> **本周明确不做**：单仓重构、任何业务功能、任何 `app/src/main/cpp/llama.cpp` 改动。
>
> **本版相对上一版的唯一变化**：所有东西都落在 D 盘——项目 `D:\devfit\DeviceFit`、SDK `D:\Android\Sdk`、Gradle 用户目录 `D:\gradle`、JDK 与 Android Studio 也装 D 盘。原项目在 `D:\本地模型应用`（含中文），必须先搬走。

## 0. 三条硬规则与路径总览

1. **构建目录不能有中文和空格**。构建用 `D:\devfit\DeviceFit`；原目录 `D:\本地模型应用` 只当备份，不再在里面构建。
2. **只读源码，不改源码**。本周你新建的文件只有 `notes/week1/*.md` 和 `module-map.md`。
3. **每天固定节奏**：30 分钟微课 → 90 分钟动作 → 5 分钟记录（写进当天笔记，一条 commit）。

路径总览（后面所有命令都按这张表）：

| 用途 | 路径 | 说明 |
| --- | --- | --- |
| 构建用项目 | `D:\devfit\DeviceFit` | 纯 ASCII，无空格 |
| 原项目（备份） | `D:\本地模型应用` | 含中文，**不再构建**，只留作对照 |
| Android SDK | `D:\Android\Sdk` | 含 NDK / CMake / platform-tools |
| Gradle 用户目录 | `D:\gradle` | `GRADLE_USER_HOME`，缓存与 wrapper 都在这 |
| JDK 17 | `D:\Java\jdk-17` | 用 zip 包解压，不写 C 盘 |
| Android Studio | `D:\Android\Android Studio` | 安装时改目标目录 |
| 笔记（进 git） | `D:\devfit\DeviceFit\notes\week1\` | 纯文本 |
| 截图（不进 git） | `D:\devfit\shots\` | 二进制文件放仓库外 |

每天开工/收工各一条命令：

```bat
cd /d D:\devfit\DeviceFit
git status --short
```

收工时里面只应出现 `notes/` 下的新文件；出现 `app/` 下的改动就说明你手滑改了源码，先 `git restore app` 再继续。

---

## 1. 为什么必须搬家：中文路径会打断 llama.cpp 构建

- 仓库的 C++ 部分（`app/src/main/cpp/CMakeLists.txt` 用 `add_subdirectory(llama.cpp)` 静态链接 vendored llama.cpp）由 CMake 生成 `build.ninja`，再由 **ninja** 执行。
- ninja 会把工作目录写进构建文件，然后再 `chdir` 回去；路径含中文时这一步失败，报错形如：
  `ninja: error: chdir to 'D:\本地模型应用\app\.cxx\...' - No such file or directory`。
- 仓库 `gradle.properties` 里的 `android.overridePathCheck=true`（注释写着"项目位于含中文的目录（d:\本地模型应用）"）**只跳过 AGP 对项目路径的 ASCII 检查**，让 Kotlin/资源那部分能编；它**不改变 ninja 的行为**，救不了 native。
- README 的验证记录里也写了这件事：中文路径下 native 构建被 ninja 拒绝，改到 ASCII 镜像目录后才成功。

结论：**代码本身没问题，是构建工具不接受非 ASCII 工作目录**。所以要在 `D:\devfit\DeviceFit` 构建，`D:\本地模型应用` 原样留着当备份和对照。

> 想在 30 秒内亲眼看到失败原因（可选，会浪费几分钟）：在原目录执行 `gradlew.bat :app:assembleDebug`，等它走到 C++ 阶段就会报上面那条。**看过就够，不要在那边反复试。**

---

## 2. 环境搭建清单（全部 D 盘）

### 2.1 装什么、从哪下、按什么顺序

| 顺序 | 组件 | 版本 | 下载来源 | 安装要点 | 验证 |
| --- | --- | --- | --- | --- | --- |
| 1 | JDK | Temurin 17 LTS | https://adoptium.net/temurin/releases/?version=17 | 选 **Windows x64 `.zip`**（不要 msi，msi 默认装 C 盘），解压到 `D:\Java\jdk-17`，使该目录下直接有 `bin\java.exe` | `java -version` → `17.x` |
| 2 | Git for Windows | 最新 | https://git-scm.com/download/win | 安装目标目录改 `D:\Git`；一路默认 | `git --version` |
| 3 | Android Studio | 最新稳定版 | https://developer.android.google.cn/studio （国内直连） | 安装类型 **Custom**，**安装目录** 改 `D:\Android\Android Studio`，**SDK 目录** 改 `D:\Android\Sdk` | 能进欢迎页 |
| 4 | SDK Platform 34 + Build-Tools 34.0.0 + Platform-Tools | 见 §2.2 |
| 5 | NDK | **26.1.10909125** | §2.2 SDK Manager | 必须这个版本，不要「最新」 | 看 `source.properties` |
| 6 | CMake | **3.22.1** | §2.2 SDK Manager | 必须这个版本 | `D:\Android\Sdk\cmake\3.22.1\bin\cmake.exe` 存在 |

装之前先看 D 盘空间（SDK + NDK 约 6 GB，Gradle 缓存约 2 GB，构建产物约 1 GB，建议 **≥ 15 GB 空闲**）：

```powershell
Get-PSDrive -Name D | Select-Object Name, @{n='FreeGB';e={[math]::Round($_.Free/1GB,1)}}
```

### 2.2 SDK 组件的精确勾选路径

Android Studio 欢迎页 → 右下 **More Actions** → **SDK Manager**（项目内则是 `File → Settings → Languages & Frameworks → Android SDK`）。
先确认窗口顶部 **Android SDK Location** 显示的是 `D:\Android\Sdk`——不是就地改一行，要确保装完后没有 C 盘残留。

- **SDK Platforms** 页签：勾 `Android 14.0 (API 34)`。
- **SDK Tools** 页签：先勾右下角 **Show Package Details**，再勾四项：
  - `Android SDK Build-Tools 34` → **34.0.0**
  - `Android SDK Platform-Tools`
  - `NDK (Side by side)` → **26.1.10909125**（列表里能选到，别选 27.x）
  - `CMake` → **3.22.1**（别选 3.31，也别选 3.10.2）
- 点 **Apply** → 弹窗逐个勾 **Accept** → **Next**。NDK 约 600 MB。

下载失败时改用命令行逐个重试：

```bat
cd /d D:\Android\Sdk\cmdline-tools\latest\bin
sdkmanager.bat --list_installed
sdkmanager.bat "platforms;android-34" "build-tools;34.0.0" "platform-tools"
sdkmanager.bat "ndk;26.1.10909125" "cmake;3.22.1"
```

装完用 PowerShell 验证四条路径**都存在**，且都在 D 盘：

```powershell
Test-Path D:\Android\Sdk\platforms\android-34
Test-Path D:\Android\Sdk\build-tools\34.0.0
Test-Path D:\Android\Sdk\cmake\3.22.1\bin\cmake.exe
Get-Content D:\Android\Sdk\ndk\26.1.10909125\source.properties
```

最后一行必须是 `Pkg.Revision = 26.1.10909125`。AGP 是**精确匹配**版本号，差一个字符就报「No version of NDK matched」。

### 2.3 环境变量（六条，注意 GRADLE_USER_HOME）

用图形界面：`Win+R` → `sysdm.cpl` → 高级 → 环境变量。
**不要用 `setx PATH`**，它会把 PATH 截断成 1024 字符，之后很难修。

**系统变量新增（六条都要）：**

```
JAVA_HOME         = D:\Java\jdk-17
ANDROID_HOME      = D:\Android\Sdk
ANDROID_SDK_ROOT  = D:\Android\Sdk
GRADLE_USER_HOME  = D:\gradle
```

**可选，只在你想让模拟器/Android 工具链也别写 C 盘时加：**

```
ANDROID_AVD_HOME   = D:\Android\avd
ANDROID_USER_HOME  = D:\Android\.android
```

`GRADLE_USER_HOME` 是这一版的关键：它决定 Gradle 的 wrapper 下载、依赖缓存、用户级 `gradle.properties` 和 `init.gradle` 放在哪。不设它，几百 MB 缓存会回到 `C:\Users\<你>\.gradle`。

**Path 里追加（不是覆盖）三条：**

```
%JAVA_HOME%\bin
%ANDROID_HOME%\platform-tools
%ANDROID_HOME%\cmdline-tools\latest\bin
```

新开一个 PowerShell 验证（旧窗口不会刷新）：

```powershell
java -version
$env:JAVA_HOME
$env:ANDROID_HOME
$env:GRADLE_USER_HOME
adb version
where.exe java
```

判定标准：`java -version` 出 `17.x`，`where.exe java` 第一行是 `D:\Java\jdk-17\bin\java.exe`（不是 `C:\Program Files\...`）。

再把 AS 内部的 JDK 和 Gradle 用户目录也对齐：
`File → Settings → Build, Execution, Deployment → Build Tools → Gradle`
- **Gradle JDK** → `D:\Java\jdk-17`（没有就 `Add JDK` 指过去）
- **Gradle user home** 一栏应显示 `D:\gradle`；显示的是 C 盘路径说明环境变量没生效，关掉 AS 重开

### 2.4 常见报错处理

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| ninja 报 `chdir to 'D:\本地模型应用\...' - No such file or directory` | 在中文目录里构建 native | 换到 `D:\devfit\DeviceFit`；顺带删掉复制过来的 `app\.cxx`、`app\build`、`.gradle`（见 §3.3） |
| 构建日志里出现 `C:\Users\<你>\.gradle\...` | `GRADLE_USER_HOME` 没生效 | 环境变量加完**重开**终端/AS；`echo %GRADLE_USER_HOME%` 必须是 `D:\gradle` |
| NDK 下载卡在 `Downloading NDK 26.1.10909125` 后失败 | `dl.google.com` 不通或被代理干扰 | 关代理/VPN 重试；仍失败则手动下 NDK **r26b** Windows 包，解压到 `D:\Android\Sdk\ndk\26.1.10909125`，确保该目录下**直接**能看到 `source.properties`（不要多套一层 `android-ndk-r26b`） |
| `NDK at ...\26.1.10909125 did not have a source.properties file` | 解压多套了一层 | 内层内容整体上移一层 |
| `No version of NDK matched the requested version 26.1.10909125` | 装的是别的 NDK 版本 | 装精确版本；本周**不要**改 `ndkVersion` 迁就已有 NDK |
| `CMake '3.22.1' was not found in SDK, PATH, or by cmake.dir property` | SDK 里没装 3.22.1 | SDK Manager 装 `cmake;3.22.1`；不要把系统 CMake 链进 SDK 目录 |
| `SDK location not found...` | 命令行构建缺 `local.properties` | 见 §3.4 |
| 卡在 `Downloading androidx.compose...` / `Could not resolve androidx.*` | 依赖仓库慢 | 见 §2.5 |
| `Expiring Daemon because JVM heap space is exhausted` | native 编译吃内存 | 在 `D:\gradle\gradle.properties` 加 `org.gradle.jvmargs=-Xmx3072m`（用户级，不动仓库） |
| 构建十几分钟无输出，像死了 | 首次要编译 vendored llama.cpp（仓库内 2103 个源文件），README 记录约 9 分钟 | 别按 Ctrl+C，看任务管理器 CPU 是否在跑 |
| 构建极慢、文件被占用 | 杀毒软件在扫 `build/` | 加排除项：`D:\devfit`、`D:\Android\Sdk`、`D:\gradle` |
| `adb devices` 显示 `unauthorized` / `offline` | 手机上没点允许 / 线是充电线 | 解锁重插、点「始终允许」；`adb kill-server` 后重试；换数据线 |
| AS 里能编、终端不能编（或反过来） | 两边 JDK / Gradle 用户目录不一致 | 回到 §2.3 末尾 |
| `robocopy` 打印一堆错误但文件其实拷完了 | robocopy 的返回码约定特殊 | 返回码 `0`=没有要拷的、`1`=已复制成功、`≥8` 才是真失败（见 §3.2） |

### 2.5 Gradle 慢的处理顺序（按顺序做，别一上来就改配置）

1. **先确认 wrapper 镜像生效**：`gradle/wrapper/gradle-wrapper.properties` 第 3 行已是 `https://mirrors.huaweicloud.com/gradle/gradle-8.7-bin.zip`。第一次 `gradlew.bat --version` 会从这里下载约 130 MB，落到 `D:\gradle\wrapper\dists`。
2. **依赖仓库超时**：在 `D:\gradle\gradle.properties` 追加（因为 `GRADLE_USER_HOME` 已指向 D 盘，这里就是「用户级配置」的新位置，不进仓库）：

```properties
systemProp.org.gradle.internal.http.connectionTimeout=15000
systemProp.org.gradle.internal.http.socketTimeout=60000
```

3. **还不行再加阿里云兜底**：新建 `D:\gradle\init.gradle`（Groovy 文件，不是仓库文件）：

```groovy
settingsEvaluated { settings ->
    settings.pluginManagement.repositories {
        maven { url 'https://maven.aliyun.com/repository/gradle-plugin' }
    }
    settings.dependencyResolutionManagement.repositories {
        maven { url 'https://maven.aliyun.com/repository/google' }
        maven { url 'https://maven.aliyun.com/repository/central' }
    }
}
```

   说明：这些镜像被**追加**在仓库自带的 `google()` / `mavenCentral()` 之后，只有前面超时才会用到，所以第 2 步的短超时是配套动作。
   不要写 `allprojects { repositories { ... } }` 那种项目级仓库——本仓库 `settings.gradle.kts` 设了 `FAIL_ON_PROJECT_REPOS`，会直接构建失败。

4. **应急**：若华为云域名也不通，把 `gradle-wrapper.properties` 第 3 行临时改成 `https://mirrors.cloud.tencent.com/gradle/gradle-8.7-bin.zip`，构建成功后 `git checkout -- gradle/wrapper/gradle-wrapper.properties` 还原。这是本周唯一允许**临时**改动的仓库文件。

---

## 3. 从中文路径迁移 → 构建 → 装机

### 3.1 迁移前先确认原目录是干净的

```bat
cd /d D:\本地模型应用
git status --short
git log --oneline -1
git remote -v
```

- `git status` 必须是空的。有改动就先 `git stash`（本周只读，理论上应该是干净的）。
- 记下 `git log` 的提交号和 `git remote` 的地址，迁移后要能对上——这是「搬完没丢东西」的凭证。

> 顺手在仓库里设长路径支持（写的是 `D:\devfit\DeviceFit\.git\config`，不碰 C 盘）：
> `git config core.longpaths true`（**不要**用 `--global`，那会写 `C:\Users\<你>\.gitconfig`）

### 3.2 复制到 ASCII 路径（原目录保留）

```bat
mkdir D:\devfit
robocopy "D:\本地模型应用" "D:\devfit\DeviceFit" /E /XD build .gradle .cxx .idea /XF local.properties
```

- `/E` 复制所有子目录（含隐藏的 `.git`，历史和 remote 都会带过来）。
- `/XD build .gradle .cxx .idea` 排除**构建产物和 IDE 缓存**——这是这次迁移最重要的一刀：这些东西里写满了旧的**中文绝对路径**，带过来只会让报错继续出现。
- `/XF local.properties` 排除旧的 SDK 路径配置，等会儿重写。
- robocopy **返回码 `1` 表示"成功复制了文件"**，不是错误；只有 `≥8` 才是失败。

迁移后立刻核对：

```bat
cd /d D:\devfit\DeviceFit
dir
git status --short
git log --oneline -1
git remote -v
```

`git log` 的提交号、`git remote` 的地址要与 §3.1 记录的一致，`git status` 应为空。

### 3.3 清掉可能残留的旧路径缓存

即便 robocopy 排除了，也手动确认这三处不存在；存在就删（它们会重新生成，删了没有风险）：

```bat
if exist app\.cxx rmdir /s /q app\.cxx
if exist .gradle rmdir /s /q .gradle
if exist app\build rmdir /s /q app\build
```

另外 `git status` 里如果冒出 `app/build`、`.cxx` 之类的未跟踪目录，说明 `.gitignore` 没覆盖，先别提交，删掉再继续。

**为什么必须删**：CMake 生成的 `CMakeCache.txt` 和 `build.ninja` 里存的是绝对路径，改目录后不清理，会一边用旧路径一边报 `chdir ... No such file or directory`，看起来像"搬到 D 盘也没用"。

### 3.4 重建 local.properties 并校验工具链

用记事本新建 `D:\devfit\DeviceFit\local.properties`（已被 `.gitignore` 忽略，不会进版本库）：

```properties
sdk.dir=D\:\\Android\\Sdk
```

反斜杠要写成双份。然后逐条验证：

```bat
gradlew.bat --version
echo %GRADLE_USER_HOME%
dir D:\gradle\wrapper\dists
```

- `--version` 输出 `Gradle 8.7` + `JVM: ... version 17.x`。
- **JVM 路径必须是 `D:\Java\jdk-17`**，不是 17 就先修 `JAVA_HOME`，别往下走。
- `D:\gradle\wrapper\dists` 里应出现 `gradle-8.7-bin` 目录；如果它出现在 `C:\Users\<你>\.gradle\wrapper\dists`，说明 `GRADLE_USER_HOME` 没生效。

### 3.5 第一次构建（D 盘）

```bat
cd /d D:\devfit\DeviceFit
git switch -c week1-reading
gradlew.bat :app:assembleDebug --stacktrace
```

耗时预期：Kotlin/Compose 2–4 分钟；C++ 首次约 9 分钟（README 验证记录）；合计首次 10–15 分钟，之后增量约 2 分钟。

成功标志一，APK 存在：

```bat
dir app\build\outputs\apk\debug\app-debug.apk
```

成功标志二，native 库真的打进去了（APK 就是 zip）：

```powershell
powershell -c "Add-Type -A System.IO.Compression.FileSystem; $z=[IO.Compression.ZipFile]::OpenRead('D:\devfit\DeviceFit\app\build\outputs\apk\debug\app-debug.apk'); $z.Entries | Where-Object { $_.FullName -like 'lib/*' } | Select-Object FullName, Length"
```

必须看到 `lib/arm64-v8a/libdevicefit_llama.so`，并且**没有** `armeabi-v7a` / `x86`（本项目只出 arm64-v8a）。

成功标志三，构建日志里**没有任何中文路径**：

```bat
gradlew.bat :app:assembleDebug 2>&1 | findstr /i "本地 c:\users"
```

没有任何输出 = 干净。有输出就回头看 §3.3。

顺手跑单测（仓库只有 2 个用例，1 分钟内）：

```bat
gradlew.bat :app:testDebugUnitTest
```

报告在 `app\build\reports\tests\testDebugUnitTest\index.html`。

### 3.6 旧手机开 USB 调试（点击路径）

1. 手机：**设置 → 关于手机 → 连点「版本号」7 次**，提示「已进入开发者模式」。
2. **设置 → 系统 → 开发者选项**（部分机型在「更多设置 / 其他设置」里）：
   - 打开 **USB 调试**
   - 打开 **USB 安装**（OPPO / realme / 一加 必须开；小米/红米还需开「USB 调试（安全设置）」，可能要登录小米账号）
   - 「默认 USB 配置」选 **传输文件 / MTP**
3. 用**能传数据**的线连电脑。手机弹「是否允许 USB 调试」→ 勾「始终允许」→ 允许。
4. 电脑验证：

```bat
adb devices -l
```

出现 `xxxxxxxx    device` 才算成功；`unauthorized` = 手机上没点允许；列表为空 = 驱动或数据线问题。

### 3.7 安装并启动

```bat
adb install -r D:\devfit\DeviceFit\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.devicefit.app/.MainActivity
```

多设备指定序列号：`adb -s xxxxxxxx install -r ...`。
看原生日志（跑分阶段才有这个 tag）：

```bat
adb logcat -s DeviceFitLlama:* AndroidRuntime:E
```

### 3.8 首次启动检查清单（逐条打勾，写进 `notes/week1/day3.md`）

1. **3 秒内**出现结论卡，无白屏、无闪退；`adb logcat -s AndroidRuntime:E` 无 `FATAL EXCEPTION`。
2. **机型行**与手机「设置 → 关于手机」的品牌+型号一致。
3. **内存**与「运行内存」一致（差 ±0.3 GB 正常，系统占一部分）。
4. **处理器**：核数、主频簇（形如 `4×2.00 GHz + 4×1.80 GHz`）与「关于手机 → 处理器」对得上。
5. **GPU**：渲染器名（如 `Mali-G57`）+ OpenGL ES 版本；Vulkan 行显示版本号或「不支持」。
6. **存储**总容量与系统「存储」页一致；ABI 为 `arm64-v8a`，64 位标记为真。
7. **CPU 算力**卡：有 GFLOPS、档位、进度条。点两次「重新体检」，GFLOPS 波动应在 20% 内（超出说明后台有干扰）。
8. **建议配置**四张卡（模型规模 / 量化档位 / 推理线程 / 上下文长度）都有「依据」文字，不是空值。
9. 未选模型时，「真机跑分」「长序列压力测试」按钮为**禁用**并带说明；历史区域显示无记录。
10. **权限与离线**：全流程**零权限弹窗**；开飞行模式 + 关 Wi-Fi 再点「重新体检」，功能完全正常。
11. 屏幕固定竖屏：手机横过来界面不旋转、结果不被重置。

截图统一存 `D:\devfit\shots\d3-first-launch.png`（不打进仓库，避免二进制进 git），笔记里写路径引用它。
模型文件本周**可选**（自备约 500 MB 的 GGUF）：

```bat
adb push D:\devfit\models\qwen2.5-0.5b-instruct-q4_k_m.gguf /sdcard/Download/
```

再在应用里点「选择 GGUF 模型」，用系统文件选择器选中它。

---

## 4. 七天日程（30 分钟微课 + 90 分钟动作 + 5 分钟记录）

| 天 | 日期 | 微课主题 | 项目动作 | 当天产出 |
| --- | --- | --- | --- | --- |
| D1 | 12/15 周二 | `val` / 字符串模板 / `when` 表达式 | 装 D 盘 JDK + AS + SDK 34 | `day1.md`（环境清单 + 阈值表）commit 1 |
| D2 | 12/16 周三 | Gradle 任务与 `build.gradle.kts` 三段结构 | NDK/CMake + 迁移到 `D:\devfit` + 首次构建 | `day2.md`（迁移与构建记录）commit 2 |
| D3 | 12/17 周四 | Compose：状态变了界面就变 | USB 调试 + 安装 + 首启 11 项检查 | `day3.md`（截图路径）commit 3 |
| D4 | 12/18 周五 | 协程三件套 launch / withContext / cancel | 阅读问题 1 | `module-map.md` 第 1 段 commit 4 |
| D5 | 12/19 周六 | Kotlin 读二进制：缓冲 + 位移拼数 | 阅读问题 2 + 跑单测 | `module-map.md` 第 2 段 commit 5 |
| D6 | 12/20 周日 | JNI 名字映射与返回数组约定 | 阅读问题 3、4（+ 可选跑分） | `module-map.md` 第 3、4 段 commit 6 |
| D7 | 12/21 周一 | 怎么让 AI 帮你读代码而不是替你写 | 阅读问题 5、6 + 收口 | 完整 `module-map.md` + 复盘 commit 7 |

> **应急预案**：如果 D2 迁移或构建失败，D3 的 90 分钟全部用来排错，装手机顺延到 D4 的动作时段；D4 的问题 1 挪到 D5 微课之后。周目标不降：**只允许推迟，不允许跳过问题 1 和问题 2**。迁移失败时你的兜底是原目录 `D:\本地模型应用` 仍然完好，可以随时重来。

---

### D1 · 12/15 周二

**微课（30 分钟）：`when` 表达式其实是一张阈值表**

- **讲透一个点**：`Models.kt:58` 的 `CpuTier.fromGflops` 用 `when { 条件 -> 值 }` 把 GFLOPS 分成入门/基础/中等/较高/旗舰五档。它不是「流程控制」，而是一张「区间 → 结果」的映射表，读它只需要找边界和返回值。
- **提炼方法**：遇到无参数 `when`，先列出所有区间边界（`< 0.8`、`< 2.0`、`< 4.5`、`< 9.0`、`else`），再列每档的返回值，中间的语法可以先跳过。
- **对应知识点**：表达式有返回值；无参数 `when`；`enum class` 带构造参数（`CpuTier` 的 `label` / `hint`）与 `data class` 的区别。
- **同类小练习（在仓库里找）**：打开 `Models.kt`，把 `CpuTier.fromGflops` 的 5 个区间和档位名抄成一张表；再找 `Format.bytes`（`Models.kt:115`），用三句话说明它按什么条件在 GB / MB / KB 之间切换。

**动作（90 分钟）**：按 §2 装 JDK 17（zip 解压到 `D:\Java\jdk-17`）+ Android Studio（装 `D:\Android\Android Studio`，SDK 指 `D:\Android\Sdk`）+ SDK 34，并配好 §2.3 的六条环境变量。下载慢就让它后台跑，NDK 与 CMake 允许顺延到 D2。
**产出**：`notes/week1/day1.md`，含 `echo %JAVA_HOME%` / `%ANDROID_HOME%` / `%GRADLE_USER_HOME%` 的输出 + 上面那张 CpuTier 表。
**commit**：`docs(week1): d1 D 盘环境变量与 CPU 档位阈值表`

---

### D2 · 12/16 周三

**微课（30 分钟）：`gradlew.bat :app:assembleDebug` 到底做了什么**

- **讲透一个点**：`gradlew.bat` 是启动器，`:app` 是模块名，`assembleDebug` 是任务名。Gradle 会按依赖把「编译资源 → 编译 Kotlin → 编译 C++（CMake+NDK）→ 打包 APK」串成一条任务链，你只下了一个命令。它默认把缓存写到 `GRADLE_USER_HOME`，所以把那个变量指到 `D:\gradle`，整条链就不落 C 盘。
- **提炼方法**：把构建脚本读成三件事——用哪个 SDK/NDK 编、产出哪些 ABI、依赖哪些库。其余 DSL 先当注释。
- **对应知识点**：Gradle 任务与模块、`plugins {}`、`android {}`、依赖坐标 `group:artifact:version`、`GRADLE_USER_HOME` 的作用域。
- **同类小练习（在仓库里找）**：在 `app/build.gradle.kts` 里指出这四行并连行号抄下来：`compileSdk = 34`（L8）、`ndkVersion = "26.1.10909125"`（L9）、`abiFilters += "arm64-v8a"`（L19）、`version = "3.22.1"`（L31）；再在 `gradle/wrapper/gradle-wrapper.properties`（L3）找出镜像域名；最后在 `gradle.properties` 里找到 `android.overridePathCheck=true`，用一句话说明它当初为什么存在（提示：注释里写着原目录 `d:\本地模型应用`）。

**动作（90 分钟）**：装 NDK + CMake（§2.2）→ §3.1 核对原目录干净 → §3.2 robocopy 迁移 → §3.3 清缓存 → §3.4 `local.properties` + `gradlew.bat --version` → §3.5 `gradlew.bat :app:assembleDebug` → 三条成功标志。
**产出**：`day2.md` 记录 `git log` 迁移前后的提交号对照、构建耗时、APK 体积、报错原文与解决步骤（**报错原文一定要贴**）。
**commit**：`docs(week1): d2 迁移到 D:\devfit 并完成首次构建`

---

### D3 · 12/17 周四

**微课（30 分钟）：Compose 里「状态变了，界面就变」**

- **讲透一个点**：`DeviceFitViewModel.kt:44` 的 `var state by mutableStateOf(...)` 是所有界面的唯一数据源。任何 `state = ...` 赋值，都会让「读过 state」的 `@Composable` 重新执行一次。界面不操作控件，只渲染当前状态。
- **提炼方法**：找界面变化时，先找「谁给 state 赋值」，再找「哪个 @Composable 读了它」，中间的过程可以暂时不看。
- **对应知识点**：`@Composable`、状态提升、重组（recomposition）、`when (state.phase)`。
- **同类小练习（在仓库里找）**：打开 `MainScreen.kt`，从 `DeviceFitApp`（L61）往下看 `when`，回答：`Phase.INSPECTING / BENCHMARKING / ERROR / DONE` 四个值分别让用户看到哪个界面？（对应 `LoadingScreen` L105、`ErrorScreen` L151、`ResultScreen` L181。）

**动作（90 分钟）**：§3.6 开 USB 调试 → §3.7 安装启动 → §3.8 十一条检查逐条打勾 + 截图到 `D:\devfit\shots\`。
**产出**：`day3.md`（首启截图路径 + 11 条打勾 + 3 个「我还没看懂的地方」）。
**commit**：`docs(week1): d3 旧机首启检查与零权限验证`

---

### D4 · 12/18 周五

**微课（30 分钟）：协程的三个词——launch / withContext / cancel**

- **讲透一个点**：`runCheck()`（`DeviceFitViewModel.kt:58`）先 `checkJob?.cancel()`（重跑前先取消上一次），再 `viewModelScope.launch { ... }`，里面用 `withContext(Dispatchers.Default)` 把采集和跑分切到后台线程——所以界面不卡死。取消时会抛 `CancellationException`，代码在 L109 原样抛出，这是「不要吞掉取消」的标准写法。
- **提炼方法**：读异步代码先画两列——「这段在哪个线程」「这段失败/取消会怎样」，再看它有没有被 `try/catch` 包住。
- **对应知识点**：`suspend` 挂起函数、`Dispatchers.Default`（CPU 密集）vs `Dispatchers.IO`（磁盘/输入输出）、`Job` 取消、`CancellationException` 为什么必须重新抛出。
- **同类小练习（在仓库里找）**：数出 `runCheck()` 里 `state = ` 一共赋值几次、每次的 `phase` 是什么；再读 `DeviceInspector.inspect()`（L24-57），说明为什么整段包在 `withContext(Dispatchers.Default)` 里，以及 `runCatching { ... }.getOrDefault(...)` 起什么作用（L25-30）。

**动作（90 分钟）**：读 `DeviceInspector.inspect()` + `MainScreen.kt` 的 `ResultScreen`（L181）参数列表，写阅读问题 1。
**产出**：`module-map.md` 第 1 段。
**commit**：`docs(week1): 问题1 一次体检的数据流`

---

### D5 · 12/19 周六

**微课（30 分钟）：Kotlin 读二进制——一个 8 字节缓冲走天下**

- **讲透一个点**：`GgufParser.LeReader`（L194）自始至终只分配一个 `ByteArray(8)`，靠 `fill()`（L296）反复填充；`u32()` 用 `shl` + `or` 把小端字节拼成整数。**整个解析过程中没有任何一次「把文件读进内存」**。
- **提炼方法**：二进制格式 = 长度前缀 + 内容 + 「用 skip 跳过的部分」。判断会不会 OOM，只看「有没有按内容长度分配内存」。
- **对应知识点**：小端序（为什么 `buffer[0]` 是最低位）、位运算 `shl/or/and`、`input.read` 可能返回 -1 或小于请求长度（所以 `fill` 必须 while 循环）、`use` / `useLines`（`SystemProbe.kt:26`）。
- **同类小练习（在仓库里找）**：手算 `u32()`（L208-214）里 `(buffer[1].toLong() and 0xFF) shl 8` 的作用，说明 `and 0xFF` 去掉的是什么；再找 `DeviceInspector.readTextOrNull()`（L317），说明为什么读每个系统文件都要 `try/catch`。

**动作（90 分钟）**：读 `GgufParser.parse`（L89-184）+ `skipArray`（L253）+ `skipExactly`（L305）+ `docs/design.md §5.1`，写阅读问题 2；跑一次 `gradlew.bat :app:testDebugUnitTest`，看 `app/src/test/.../GgufParserTest.kt` 造了什么假文件。
**产出**：`module-map.md` 第 2 段。
**commit**：`docs(week1): 问题2 GGUF 解析不 OOM 的边界`

---

### D6 · 12/20 周日

**微课（30 分钟）：JNI——名字必须对上，数组要靠约定**

- **讲透一个点**：Kotlin 的 `private external fun nativeBenchmark(...)`（`LlamaBenchmark.kt:139`）对应 C++ 的 `Java_com_devicefit_app_LlamaBenchmark_nativeBenchmark`（`llama_jni.cpp:68`）——包名 + 类名 + 方法名用下划线连。返回值是一维 `DoubleArray`，所以两边必须约定「第几位是什么意思」（注释在 `llama_jni.cpp:198` 与 L219-220）。
- **提炼方法**：读跨语言调用，先对齐两样东西：参数表、返回数组布局。布局对不上时，现象是「值全错但不崩溃」。
- **对应知识点**：`System.loadLibrary`（L136）、`extern "C"`、`JNIEXPORT`、为什么必须把 `content://` 复制成普通文件（`DeviceFitViewModel.copyToPrivateDir` L308 的注释说明 llama.cpp 需要可 seek 的普通文件）。
- **同类小练习（在仓库里找）**：**先只看** `LlamaBenchmark.kt:184-190` 的解析代码，反推返回数组下标 0、1、2、3、4 各是什么；再翻到 `llama_jni.cpp:198-213` 对答案。错一两个很正常，把这过程写进笔记。

**动作（90 分钟）**：读 `nativeBenchmark`（L67-215，重点 L130-188 的轮次循环）写问题 3；再读 `nativeLongRun`（L221-401）写问题 4。模型已就位的话，跑一次真机跑分，把 PP / TG / 首 token / 加载耗时记下来。
**产出**：`module-map.md` 第 3、4 段。
**commit**：`docs(week1): 问题3/4 轮次重建上下文与 native RSS 采样`

---

### D7 · 12/21 周一

**微课（30 分钟）：怎么让 AI 帮你读代码，而不是替你写**

- **讲透一个点**：有效提问 = 文件路径 + 函数名 + 行号 + 一个具体问题 + 一句「只解释，不要改代码」。含糊地问「这个项目怎么跑起来的」，只会得到泛泛而谈的答案。
- **提炼方法**：先自己写 3 行猜测，再让 AI 挑错；它提到的每个文件名都点开核对一次。
- **对应知识点**：上下文给得越准，幻觉越少；AI 说「这里没有这个函数」时，先怀疑它没读到文件，而不是怀疑代码。
- **同类小练习（在仓库里找）**：用附录 B 的模板问一次「`RecommendationEngine.maxContext`（L212）里的 0.6 和 300 MB 是怎么来的」，然后翻 `docs/design.md §5.3` 核对它有没有编造。

**动作（90 分钟）**：写问题 5、6 → 把 `module-map.md` 补全成 6 段 → 录 2 分钟演示（§6.1 前三条）→ 写周复盘（3 个卡点 + 下周 3 件事）→ 决定原目录 `D:\本地模型应用` 的去留（建议改名成 `本地模型应用.bak`，免得以后误在里面构建）。
**产出**：完整 `module-map.md` + `notes/week1/retro.md`。
**commit**：`docs(week1): 问题5/6 阈值来源与 Vulkan 取舍 + 周复盘`

---

## 5. 代码阅读任务单（6 个问题，不给你答案）

以下路径都相对 `D:\devfit\DeviceFit\app\src\main\java\com\devicefit\app\`（C++ 在 `D:\devfit\DeviceFit\app\src\main\cpp\`）。

每题只写 5–8 行，格式固定：

```
### Qn 标题
入口：
关键调用：
数据形态（输入 → 中间 → 输出）：
我没搞懂的地方：
```

规则：**先读代码，再问 AI**；「我没搞懂的地方」必须至少写一条——这份文件的用途是暴露盲区，不是交作业。刻意留空反而说明你没认真读。

### Q1 一次体检的数据流：从点击图标到结论卡，数据经过了哪些类？

- **先读**：`MainActivity.kt`（18 行，全读）→ `DeviceFitViewModel.kt`：`Phase`（L20）、`UiState`（L22-40）、`init`（L54）、`runCheck`（L58-123）→ `DeviceInspector.inspect`（L24）→ `CpuBenchmark.run`（L16）→ `RecommendationEngine.evaluate`（L22）→ `MainScreen.kt` 的 `DeviceFitApp`（L61）与 `ResultScreen`（L181）参数。
- **提示**：`state = ` 在 `runCheck` 里出现几次、`phase` 顺序是什么？为什么有模型时要走 `evaluateForModel` 而不是 `evaluate`？采集、跑分分别在哪个线程（找 `withContext`）？`UiState` 为什么每次新建而不是改字段？
- **算读懂**：能画一条 6 个箭头的链路，并说出每一步的输入类型和输出类型。

### Q2 GGUF 解析为什么不会 OOM？

- **先读**：`GgufParser.kt`：`parse`（L89-184）、`skipArray`（L253-284）、`fixedSize`（L286）、`skipExactly`（L305）、`fill`（L296）、常量 `MAX_STRING_BYTES`（L20）与 `MAX_ENTRIES`（L21）；`docs/design.md §5.1`。
- **提示**：一个 15 万条的词表数组，`skipArray` 实际读了多少字节进内存？`input.skip(n)` 和「读进 ByteArray 再扔掉」差在哪？权重数据区在整个 `parse` 里被读过吗？如果文件头声称有 10 亿个张量，哪一行会拦住它？为什么给**字符串**设 64 MB 上限、而不给数组设？
- **算读懂**：能说出「内存占用只跟张量数量和元数据长度有关，与文件大小无关」，并列举至少 2 处防线。

### Q3 跑分为什么每轮都重建 `llama_context`？

- **先读**：`llama_jni.cpp` 的 `nativeBenchmark`（L67-215），重点是 L130-188 的 `for (r = 0; r < rounds; ++r)`；对照 `docs/design.md §6.3` 的伪代码与那句关于「每轮重建」的说明。
- **提示**：`llama_model_load_from_file`（L90）、`llama_init_from_model`（L139）、`llama_free(ctx)`（L187）分别在循环内还是循环外？如果复用同一个 ctx，上一轮的 KV 会不会带到下一轮？`cparams.n_ctx = 512` 而 prompt 只有 128 + 32 token，为什么够用？每轮重建的代价有多大，作者是怎么权衡的？为什么不直接用 `llama_kv_cache_clear`？
- **算读懂**：能解释「重建 = 清空状态」这个等价关系，并说出它的代价与收益。

### Q4 长序列的 RSS 为什么在 native 层采，而不是 Kotlin 层？

- **先读**：`llama_jni.cpp`：`read_rss_mb`（L45-63）、`nativeLongRun`（L221-401），重点 L296-298 与 L344-354；`LlamaBenchmark.kt` 的 `runLong`（L193-237）与返回值解析（L211-225）；`SystemProbe.kt`（全 63 行）；`DeviceFitViewModel` 的 `runBenchmark`（L197-208）与 `runLongBenchmark`（L257-266）。
- **提示**：`llama_decode` 执行期间，Kotlin 侧能不能插进去采样？对比短跑分：RSS 只在调用前后各采一次，为什么短跑分够、长序列不够？native 读不到时返回 -1，Kotlin 怎么把它变成 `null`（L223-224）？为什么 RSS 在 native 采、温度却仍由 Kotlin 采（看 `SystemProbe.readMaxTempC` 和 native 里有没有温度代码）？
- **算读懂**：能说清「谁在什么时候能拿到数据」这个约束，而不是只说「作者这么写的」。

### Q5 「可以跑 / 勉强可跑 / 不建议跑」的阈值从哪来？

- **先读**：`RecommendationEngine.kt`：`evaluate`（L22-185）里的规模 L27-33、量化 L53-54、线程 L70-77、上下文 L93-98、结论 L106-114；`evaluateForModel`（L223-374）：`RUNTIME_RESERVE_BYTES`（L192）、`KV_BUDGET_RATIO`（L193）、`maxContext`（L212-221）、`notRecommended`/`marginal`（L245-255）；对照 `docs/design.md §4` 的表格与 `§5.4`。
- **提示**：代码里的每个数字都能在 design.md 找到出处吗？哪些是经验值（0.6、300 MB、700 MB、20%），哪些是能推出来的（KV cache、权重体积）？为什么有模型之后，7.5 GB / 3 GFLOPS 那套档位推断就不用了？`withMeasured`（L380-402）为什么先删掉「未发现硬性短板」再追加实测行？0.5B 的「20 MB / 1K」和 `Models.kt` 的 `kvBytesPerToken`（L108）哪个更可信？
- **算读懂**：能把最终结论逆向拆成 3–4 个条件，并指出这台旧机最可能命中的短板是哪一条。

### Q6 为什么不上 Vulkan？

- **先读**：`docs/design.md §11`（11.1 构建链路 / 11.2 收益 / 11.3 现状）；`README.md` L105-109；`DeviceInspector.readVulkan`（L271-301）；`llama_jni.cpp` L87 与 L241 的 `mparams.n_gpu_layers = 0`；`RecommendationEngine.kt` L150-152 与 L348-350。
- **提示**：作者给了两类理由，分别是什么？构建卡在哪三个外部依赖上？NDK 自带 `glslc` 为什么仍然不够？应用里还在采集 Vulkan 信息，这算不算自相矛盾？`n_gpu_layers = 0` 出现在几处，若哪天要开 GPU，最少要改哪几处？
- **算读懂**：能用 60 秒讲清「不是不会，是构建链断裂 + 不划算」，并说出两个具体的缺失依赖名。

> Q3 / Q4 / Q6 都落在 `app/src/main/cpp/`，这也解释了为什么源码路径必须纯 ASCII——也就是你这次搬家的根本原因。

---

## 6. 验收清单（12/21 晚自检）

### 6.1 必须能演示（对着屏幕做，不许看笔记）

- [ ] 干净终端里 `cd /d D:\devfit\DeviceFit && gradlew.bat :app:assembleDebug` 成功，能说出 APK 路径和它包含哪个 `.so`。
- [ ] `adb install -r` 装到旧机，启动到结论卡，机型 / 内存 / CPU / GPU 四项与手机设置页一致。
- [ ] 飞行模式下「重新体检」依然正常（证明零权限、纯离线）。
- [ ] 在 Android Studio 里从 `MainActivity` 一路 `Ctrl+Click` 点到 `RecommendationEngine.evaluate`，中途不迷路。
- [ ] 指出结论卡「依据」文案里哪个数字来自实测（GFLOPS / 可用内存），哪个来自阈值表。
- [ ] 说出 `app/src/main/cpp/llama.cpp` 为什么不能用中文路径构建（能报出 `chdir` 那条 ninja 错误和 `android.overridePathCheck` 的局限）。
- [ ] 说清 D 盘四处落脚点：项目、SDK、`GRADLE_USER_HOME`、JDK，并说明**为什么要设** `GRADLE_USER_HOME`（不设缓存会回 C 盘）。
- [ ] （加分，不强制）选一个 GGUF，看到参数量 / 量化 / KV 每 1K token / 建议上限，并能解释「文件元数据是 Q5_K_M 但文件名写 Q4」这种情况（README 验证记录里有真实案例）。

### 6.2 必须能口述（每题 60 秒，只看 `module-map.md` 的小标题，不看正文）

6 个阅读问题各一遍。再加四道：

- 为什么 `minSdk 24`？（提示：`docs/design.md §8`）
- 为什么只出 `arm64-v8a`？（提示：`app/build.gradle.kts` L19 + 主流推理引擎只给 64 位 + 安装包体积）
- 为什么不用数据库、不联网？（提示：产品定位是「下载模型之前先体检」）
- 为什么搬家之后必须删 `app\.cxx` 和 `app\build`？（提示：CMake/ninja 的缓存里写死了旧的绝对路径）

### 6.3 提交要求

- [ ] 至少 **5 次** commit（建议 7 次，一天一次），全部在 `week1-reading` 分支。
- [ ] 每次只 `git add notes/week1` 或 `git add module-map.md`，**不要** `git add .`。
- [ ] 提交信息格式：`docs(week1): d3 首启检查与 Compose 状态`（类型 + 范围 + 一句话）。
- [ ] `git log --oneline` 能看到 5–7 条你自己写的提交；`git diff main --stat` 只涉及 `notes/` 与 `module-map.md`。
- [ ] 迁移没丢历史：`git log --oneline -1` 与迁移前记录的提交号一致。
- [ ] 产物齐全：`notes/week1/day1..day7.md`、`module-map.md`（6 段）、`D:\devfit\shots\` 里的首启截图、`retro.md`。

### 6.4 明确「不算完成」的情况

- 只有「AS 绿色按钮能跑」，命令行构建一次都没验证过。
- 还在 `D:\本地模型应用` 里构建，或者从那里启动 AS——旧路径会继续污染结论。
- 手机跑起来了，但说不清数据从哪来。
- `module-map.md` 是 AI 生成的整段文章（特征：没有「我没搞懂的地方」这一栏、没有行号）。
- 为了让演示好看而改了业务源码。

---

## 7. 今晚就开始：第一晚 30 分钟（D 盘版）

目标：只做三件**不会失败**的事，把明天的路铺好。今晚不迁移，不构建，不动 `D:\本地模型应用`。

1. **0–10 分钟**：下载 JDK 17 → https://adoptium.net/temurin/releases/?version=17 → 选 **Windows x64 `.zip`** → 解压到 `D:\Java\jdk-17`（解压后该目录下就能看到 `bin\java.exe`）。
2. **10–20 分钟**：下载 Android Studio → https://developer.android.google.cn/studio → 双击安装。安装类型选 **Custom**：**安装目录** 改 `D:\Android\Android Studio`，**SDK 目录** 改 `D:\Android\Sdk`。安装包较大，下载慢就让它后台下，**今晚不必装完**。
3. **20–25 分钟**：PowerShell 建目录并看一眼磁盘：

```powershell
New-Item -ItemType Directory -Force D:\devfit, D:\Android, D:\Java, D:\gradle | Out-Null
Get-PSDrive -Name D | Select-Object @{n='FreeGB';e={[math]::Round($_.Free/1GB,1)}}
```

4. **25–30 分钟**：按 §2.3 先设好 `JAVA_HOME`、`ANDROID_HOME`、`GRADLE_USER_HOME` 三条（SDK 还没装完也可以先设）。新开 PowerShell 验证：

```powershell
java -version
echo %GRADLE_USER_HOME%
```

5. **最后 1 分钟**：拿起旧手机 → 设置 → 关于手机，把 **Android 版本 / 处理器核数 / 运行内存 / 存储总容量** 抄进手机备忘录（Day 3 要靠这四项和 App 显示逐条对）。顺手连点「版本号」7 次打开开发者模式——先别开 USB 调试，等 Day 3 有 APK 了再开。

**今晚结束标志**：`java -version` 出 17、`D:\Java` `D:\Android` `D:\devfit` `D:\gradle` 四个目录存在、`GRADLE_USER_HOME` 输出 `D:\gradle`、手机备忘录里有 4 个数字。
**若 AS 还没下完**：明天开机第一件事继续装，Day 2 的 90 分钟照样够用——大头是 NDK 下载、迁移和首次 C++ 编译。

---

## 附录 A：命令速查（D 盘版）

```bat
:: 环境自检
echo %JAVA_HOME% %ANDROID_HOME% %GRADLE_USER_HOME%
java -version
where.exe java
adb version

:: 迁移（原目录只读，不动它）
robocopy "D:\本地模型应用" "D:\devfit\DeviceFit" /E /XD build .gradle .cxx .idea /XF local.properties
cd /d D:\devfit\DeviceFit
git status --short
if exist app\.cxx rmdir /s /q app\.cxx
if exist .gradle rmdir /s /q .gradle
if exist app\build rmdir /s /q app\build

:: 构建
gradlew.bat --version
dir D:\gradle\wrapper\dists
gradlew.bat :app:assembleDebug --stacktrace
gradlew.bat :app:testDebugUnitTest

:: 设备
adb devices -l
adb install -r D:\devfit\DeviceFit\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.devicefit.app/.MainActivity
adb logcat -s DeviceFitLlama:* AndroidRuntime:E
adb push D:\devfit\models\model.gguf /sdcard/Download/

:: 分支与提交（每天收工）
git status --short
git add notes/week1
git commit -m "docs(week1): d3 首启检查与 Compose 状态"
git log --oneline
```

## 附录 B：D7 用的 AI 提问模板

```
文件：D:\devfit\DeviceFit\app\src\main\java\com\devicefit\app\RecommendationEngine.kt
函数：maxContext（第 212-221 行）
问题：KV_BUDGET_RATIO = 0.6 和 RUNTIME_RESERVE_BYTES = 300MB 是怎么定出来的？
      请结合 docs/design.md §5.3 回答，并指出代码与文档不一致的地方。
约束：只解释，不要改任何文件；文档里没写的就直说「没写」，不要推测。
```

用三条反问验收它的回答：引用的行号对不对？说的数字能在仓库里搜到吗？有没有偷偷建议你改代码？

---

## 附录 C：关于「C 盘零文件」的实话

把项目、SDK、Gradle 缓存、JDK、AS 装到 D 盘后，绝大部分体积已经离开 C 盘（约 8–10 GB）。但下面这些仍会落在 C 盘，且不建议硬搬：

- Windows 临时目录 `C:\Users\<你>\AppData\Local\Temp`（Gradle/JVM 会用到）。要限制的话，给 Gradle 单独加 `systemProp.java.io.tmpdir=D:/temp`（写到 `D:\gradle\gradle.properties`），**不要**全局改 `TEMP`，那会影响安装程序。
- Android Studio 的 IDE 索引缓存（默认 `C:\Users\<你>\AppData\Local\Google\AndroidStudio*`）。介意的话在 `D:\Android\Android Studio\bin\idea.properties` 里加 `idea.config.path` / `idea.system.path` 指向 D 盘，代价是首次打开要重建索引。
- Git 的全局配置 `/\.gitconfig`。本任务包已刻意只用**仓库级** `git config core.longpaths true`，不写全局。

判定标准：不看 C 盘有没有零星文件，只看这三件事是否都在 D 盘——**构建工作目录**（`D:\devfit\DeviceFit`）、**SDK**（`D:\Android\Sdk`）、**Gradle 缓存**（`D:\gradle\caches`）。

---

说明：以上路径、函数名、行号均按 DeviceFit 仓库当前 `fbaef64` 核对；本任务包未改动仓库任何源码，也未创建 Agent 或写团队知识。本文件为 D 盘版交付件，正式路径 `/workspace/DeviceFit-Week1-Plan-D.md`，工作区内同名副本用于预览。
