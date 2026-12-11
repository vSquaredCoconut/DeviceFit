# DeviceFit

给「端侧大模型能不能在这台手机上跑」做体检，并给出可执行的可跑配置。

第一版只做**体检 + 建议**：不下载模型、不接推理引擎，打开应用 1–3 秒即可得到一份适合截图分享的报告。

v0.2 起可以额外选一个本地 `.gguf` 文件，直接读出真实参数量、量化类型、层数与注意力头，把档位估算换成实测值，并算出这台机器能开多大上下文。

v0.3 内置 **llama.cpp CPU 后端**：选好模型后可以跑一次真实的 prompt 处理 + 连续解码，得到 PP token/s、TG token/s、首 token 延迟与加载耗时。

v0.4 把跑分升级为 **多轮热态测量 + 内存/温度采样**：模型只加载一次，连续跑 3 轮 PP128 / TG32，输出每轮数值与均值、波动，并在跑分前后采样进程 RSS 与设备温度，用来观察降频与内存增长。

v0.5 增加 **长序列压力测试**：固定 2048 上下文，先做 128 token prompt 处理，再连续生成 256 token，把生成切成 4 段记录分段速度与进程 RSS，直接暴露持续生成下的吞吐衰减和内存走势。

v0.6 增加 **报告图片导出**：把设备信息、结论、建议、模型与跑分结果画成一张 1080 宽的长图，保存到本地并调用系统分享面板，方便发群或存档。

v0.7 增加 **本机历史跑分**：每次短跑分或长序列测试结束后，把时间、机型、模型、量化、线程与速度写入本机偏好设置；结果页展示最近 5 条，并把实测生成速度回填到「风险与瓶颈」，替换掉纯估算的通用提示。

v0.8 完成 **GPU / Vulkan 后端评估**：核实了启用 vendored llama.cpp Vulkan 后端所需的构建依赖与目标设备收益，结论是当前不启用（详见 [docs/design.md §11](docs/design.md#11-gpu--vulkan-后端评估v08)），项目路线图至此收尾。

## 解决什么问题

MNN Chat 的官方说明里提到，应用主要在旗舰机上做过测试，低端设备可能直接跑不起来；MNN 仓库的 issue 中，crash 类约 **206 条**、memory 类约 **350 条**（关键词检索统计，2026-12）。很多用户是在下载完 1–2 GB 模型、导入之后才发现内存不够或 ABI 不匹配，流量和时间都已经花掉了。

DeviceFit 把判断提前：

- 先测这台手机的内存、CPU、GPU、存储、系统与 ABI；
- 用 1–2 秒的多线程浮点基准估算 CPU 算力档位；
- 直接给出模型规模（0.5B / 1.5B / 3B）、量化档（Q4 / Q8）、线程数、上下文长度；
- 每一条建议都带「依据」，结论分成「可以跑 / 勉强可跑 / 不建议跑」，并列出风险与瓶颈。

## 当前能力

### 设备体检

| 项目 | 采集方式 | 展示内容 |
| --- | --- | --- |
| 内存 | `ActivityManager.MemoryInfo`，必要时回退 `/proc/meminfo` | 总内存、可用内存、是否被系统标记为 low-RAM |
| CPU | `/sys/devices/system/cpu/*/cpufreq` + `/proc/cpuinfo` | 可用核数、物理核数、最高主频、大小核簇、性能核数 |
| GPU | EGL Pbuffer 查询 + `PackageManager` feature | `GL_RENDERER`、GLES 版本、Vulkan 版本与 level |
| 存储 | `StatFs(/data)` | 可用空间、总空间 |
| 系统 | `Build` | Android 版本、API level、SoC、ABI、是否 64 位 |

### 多线程浮点基准

- 每个线程固定执行 16 次浮点乘加/迭代，不分配对象，结果写入 `AtomicReference` 防止被 JIT 消除；
- 先做单线程标定，再按 1.2 秒目标时长推算迭代次数，兼容低端机与旗舰机；
- 输出多线程 GFLOPS、单线程 GFLOPS、并行扩展比和算力档位（入门 / 基础 / 中等 / 较高 / 旗舰）。

### 建议配置

- 模型规模：0.5B / 1.5B / 3B；
- 量化档：Q4 / Q8；
- 推理线程数：结合性能核数量与内存档位，上限 4；
- 上下文长度：1024 / 2048 / 4096 / 8192；
- 每条建议展示依据与量级估算，另附风险与瓶颈清单。

### 界面与工程

- Kotlin + Jetpack Compose，单 Activity；
- `minSdk 24`，无任何运行时权限（安装包仅有 AndroidX 自动加入的签名级动态广播权限）；
- 结果页单列布局，包含设备信息、实测数据、建议与依据，适合整屏截图；
- 轻量实现：无网络、无数据库、无图片加载库，APK 体积小。

### 模型文件解析（v0.2）

- 通过系统文件选择器选一个 `.gguf`，不申请存储权限，文件只在本地读取；
- 解析 GGUF v2/v3 的文件头与张量目录，提取架构、参数量、量化类型（Q4_K_M / Q8_0 等）、层数、注意力头数、KV 头数与原生上下文；
- 参数量按张量维度累加，权重体积按 GGML 量化块布局换算，不再是档位近似；
- 词表等大数组只跳过不加载，低端机上也不会因为解析文件而 OOM；
- 按 `2 × 层数 × KV 头数 × head_dim × 2 Byte` 计算每 token 的 KV cache，用可用内存的 60% 扣掉权重与 300 MB 运行时，反推本机最大上下文，并以文件原生上下文封顶；
- 选好模型后，「模型规模 / 量化档位 / 上下文长度」三个结论与依据全部改用实测值，结论也会按「装不装得下」重新判定。

### 真机跑分（v0.3）

- 选中的模型会先复制到应用私有目录（`filesDir/models/`），native 层需要可 seek 的普通文件；
- 通过 JNI 调用 llama.cpp C API，纯 CPU、`n_gpu_layers = 0`，上下文固定 512；
- 固定 128 token 的英文语料做一次批量前向，测处理速度（PP token/s）与首 token 延迟；
- 再用 greedy 采样连续解码 32 token，测生成速度（TG token/s）；
- 线程数沿用建议引擎（0.5B 级别或小内存设备 2 线程，其余最多 4 线程）；
- 结果页展示生成速度、处理速度、首 token、加载耗时与线程数，可重复跑分。

### 长序列压力测试（v0.5）

- 固定 `n_ctx = 2048`，先做 128 token 的 prompt 前向，再连续 greedy 生成 256 token；
- 生成过程切成 4 段，每段结束记录时间，输出分段 token/s 与首段→末段的降幅；
- 同时在 native 层采样 `/proc/self/status` 的 `VmRSS`（prefill 前 + 每段结束，共 5 个点），展示内存起始→结束、增量与峰值；
- 温度仍在调用前后由 `SystemProbe` 采样；读不到就显示「系统未暴露」，不阻断测试；
- 单次测试约 20–30 秒，界面按钮会提示耗时，可重复运行。

### 报告图片导出（v0.6）

- 页面底部「导出报告图片」按钮，把当前结果画成一张 1080 宽 PNG：品牌头、结论卡、体检结果、CPU 算力、建议配置、模型信息、真机跑分、长序列测试、页脚；
- 纯 `android.graphics.Canvas` 绘制，不引第三方库，也不需要存储权限；
- 图片写入应用缓存目录 `cache/reports/`，通过 `FileProvider` + `ACTION_SEND` 调起系统分享面板，可保存到相册或发给他人；
- 生成与写入都在后台线程，完成后 Toast 提示文件名。

### 本机历史跑分（v0.7）

- 每次「运行真机跑分」或「运行长序列测试」成功后，自动追加一条记录：时间戳、机型、模型文件名、量化类型、线程数、生成/处理 token/s、首 token 延迟；长序列记录额外保存上下文长度与长序列生成速度；
- 记录用 `SharedPreferences` + JSON 保存在本机，最多保留 20 条，界面展示最近 5 条（最新在上），不联网、不上传；
- 同一模型有实测记录时，建议引擎把「未发现硬性短板」的通用提示替换为「本机实测生成 X token/s」并给出针对性建议（低于 2 token/s 建议压缩上下文或降量化，2–5 token/s 适合短问答，5 以上可用于多轮对话）；
- 应用重启后历史仍可读取；重新选择同一模型时会立即用历史记录回填建议，不必重跑。

### GPU / Vulkan 评估结论（v0.8）

v0.3 起内置 llama.cpp 但只启用 CPU 后端（`n_gpu_layers = 0`）。v0.8 评估是否启用 `ggml-vulkan`，结论为**不启用**，原因：

- **构建链路阻塞**：`ggml-vulkan` 的 CMake 要求 `find_package(Vulkan COMPONENTS glslc REQUIRED)` 与 `find_package(SPIRV-Headers CONFIG REQUIRED)`，并在交叉编译时用宿主编译器构建 `vulkan-shaders-gen` 工具。本机 NDK 虽自带 `shader-tools/windows-x86_64/glslc.exe`，但 CMake `FindVulkan` 不会自动定位到 NDK；`SPIRV-HeadersConfig.cmake` 全机不存在；PATH 上也没有 `cl`/`gcc`/`clang` 宿主编译器（NDK 的 clang 面向 Android 三元组，产出的生成工具无法在 Windows 上运行）。打通需额外安装 Vulkan SDK、拉取 SPIRV-Headers、配备宿主 C++ 工具链，构建环境会显著膨胀。
- **收益不确定**：目标设备 Mali-G57 MC2 仅 2 执行单元，CPU 已达 13.4–13.9 token/s，小模型下 GPU 搬运开销可能抵消计算收益，低端 SoC 上常见「开 GPU 反而更慢」。
- 应用仍采集并展示 GPU 渲染器 / GLES / Vulkan 版本（如本机「Vulkan 1.1 level 1」），作为设备图形能力参考，但不接入推理。

详细分析见 [docs/design.md §11](docs/design.md#11-gpu--vulkan-后端评估v08)。

### 本版本明确不做

- 应用内不下载模型，模型需用户自行准备；
- 不联网、不上传文件；
- 只做 CPU 后端；GPU / Vulkan 后端已在 v0.8 评估（构建依赖与低端 GPU 收益均不达标，结论不启用，见 [docs/design.md §11](docs/design.md#11-gpu--vulkan-后端评估v08)），不接 NPU，也不做多模型并发。

## 体检口径

- **可用内存**：当前系统快照，受后台进程影响；建议在清理后台后复测。
- **CPU 主频**：读取每个核的 `cpuinfo_max_freq` / `scaling_max_freq`，部分 ROM 会限制读取，此时显示「主频未知」，线程数按核数保守取值。
- **性能核**：主频 ≥ 全机最高主频 75% 的核，用于估计 big.LITTLE 中适合跑推理的核。
- **GPU**：通过 EGL 创建 1×1 Pbuffer 后查询 `GL_RENDERER`；Vulkan 通过 `android.hardware.vulkan.version` / `level` feature 判断。
- **GFLOPS**：`总操作数 / 实测耗时`，1 次乘加计 2 FLOPs，共 16 FLOPs/迭代；是合成算力，不等价于 transformer token/s。
- **权重体积**：按 0.5B / 1.5B / 3B 的 Q4/Q8 常见近似值（0.35/0.60、1.0/1.75、2.0/3.5 GB）估算。
- **KV cache**：按典型层数与隐藏维度的量级粗估（20 / 64 / 128 MB 每 1K token），用于判断上下文是否放得下。

规则详情和阈值表见 [docs/design.md](docs/design.md)。

## 项目结构

```
DeviceFit/
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/devicefit/app/
│       │   ├── MainActivity.kt          # 单 Activity 入口
│       │   ├── MainScreen.kt            # Compose 结果页（适合截图）
│       │   ├── DeviceFitViewModel.kt    # 体检流程状态机
│       │   ├── DeviceInspector.kt       # 内存/CPU/GPU/存储/系统采集
│       │   ├── CpuBenchmark.kt          # 多线程浮点基准
│       │   ├── GgufParser.kt            # GGUF 头与张量目录解析
│       │   ├── LlamaBenchmark.kt        # llama.cpp JNI 跑分封装
│       │   ├── BenchmarkHistory.kt      # 本机历史跑分持久化
│       │   ├── ReportExporter.kt        # 报告长图绘制与分享
│       │   ├── SystemProbe.kt           # 进程 RSS 与设备温度采样
│       │   ├── RecommendationEngine.kt  # 建议与依据
│       │   ├── Models.kt                # 数据模型与格式化
│       │   └── ui/theme/Theme.kt        # 轻量浅色主题
│       ├── cpp/
│       │   ├── CMakeLists.txt           # 静态链接 llama.cpp（仅 CPU）
│       │   ├── llama_jni.cpp            # nativeBenchmark 实现
│       │   └── llama.cpp/               # vendored llama.cpp 源码（MIT）
│       ├── res/                         # 图标、颜色、主题
│       └── test/java/com/devicefit/app/
│           └── GgufParserTest.kt        # 合成 GGUF 的解析器单测
├── docs/
│   └── design.md                        # 采集口径、基准与建议规则
├── gradle/wrapper/
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── .gitignore
└── README.md
```

## 构建与运行

环境要求：

- JDK 17
- Android SDK：`platforms;android-34`、`build-tools;34.0.0`、`platform-tools`
- NDK `26.1.10909125`、CMake `3.22.1`（首次构建需下载约 600 MB NDK）
- 首次构建需要网络下载 Gradle 与 AndroidX 依赖

> 注意：llama.cpp 的 ninja 构建对非 ASCII 工作目录不兼容（会报 `chdir ... No such file or directory`）。项目位于含中文的路径时，Gradle/Kotlin 部分可用 `android.overridePathCheck=true` 通过，但 native 构建需要把源码镜像到 ASCII 路径（如 `C:\devfit-build\DeviceFit`）后再执行 `gradlew assembleDebug`。

```bash
# macOS / Linux
./gradlew assembleDebug

# Windows
gradlew.bat assembleDebug
```

产物路径：

```
app/build/outputs/apk/debug/app-debug.apk
```

安装到已连接的设备：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.devicefit.app/.MainActivity
```

说明：`gradle-wrapper.properties` 中的 Gradle 下载地址使用了华为云镜像，便于国内网络构建；如网络环境不同，可改回 `https://services.gradle.org/distributions/gradle-8.7-bin.zip`。

## 建议规则摘要

| 项目 | 规则 |
| --- | --- |
| 结论 | 总内存 < 2.8 GB、算力 < 0.7 GFLOPS、仅 32 位或可用存储 < 700 MB → 不建议；总内存 < 5 GB、算力 < 2 GFLOPS 或可用内存 < 0.9 GB → 勉强可跑；否则可以跑 |
| 模型规模 | 总内存 ≥ 7.5 GB 且可用 ≥ 2.5 GB 且算力 ≥ 3 GFLOPS → 3B；总内存 ≥ 3.5 GB 且可用 ≥ 1 GB 且算力 ≥ 1 GFLOPS → 1.5B；否则 0.5B |
| 量化档 | 总内存 ≥ 12 GB 且可用 ≥ 5 GB 且算力 ≥ 5 GFLOPS → Q8；否则 Q4 |
| 线程数 | 取性能核数，按内存档位限制上限（低内存 / 0.5B 为 2，其余为 4），至少 2 线程（单核设备除外） |
| 上下文 | 总内存 ≥ 12 GB → 8192；≥ 6 GB → 4096；≥ 3.5 GB → 2048；否则 1024 |
| 有模型文件时 | 规模与量化改用文件实测值；上下文 = `floor((可用内存×0.6 − 权重 − 300 MB) / KV每token / 256)×256`，再以文件原生上下文封顶；权重超过可用内存 → 不建议跑 |

这些阈值是启动参考，不是模型可运行性的最终证明；真实结果取决于推理引擎、模型文件与内存带宽。

## 后续路线

1. **真机跑分（已完成，v0.3）**：内置 llama.cpp CPU 后端，实测 PP / TG token/s、首 token 与加载耗时。
2. **多轮热态平均与内存/温度采样（已完成，v0.4）**：模型加载一次后连续跑 3 轮，输出均值/波动与首轮→末轮衰减，采样进程 RSS 与设备温度。
3. **长序列压力测试（已完成，v0.5）**：2048 上下文 + 256 token 连续生成，输出 4 段分段速度与内存走势。
4. **报告图片导出（已完成，v0.6）**：一键生成长图并通过系统分享面板导出。
5. **本机历史跑分与建议回填（已完成，v0.7）**：持久化最近 20 条跑分，展示最近 5 条，并用实测速度替换通用瓶颈提示。
6. **GPU / Vulkan 后端评估（已完成，v0.8）**：核实构建依赖与目标设备收益，结论不启用；项目路线图收尾。
7. **可选增强（未排期）**：更长上下文（4096/8192）与分钟级持续对话内存曲线、跨机型实测数据汇总。

## 验证记录（2026-12-10）

- 构建：`gradlew.bat assembleDebug` 成功（Gradle 8.7 / AGP 8.5.2 / JDK 17 / compileSdk 34），debug APK 约 8.3 MB。
- 产物校验：`aapt2 dump badging` 确认 `sdkVersion:24`、`targetSdkVersion:34`、启动 Activity 为 `com.devicefit.app.MainActivity`。
- 真机验证通过：OPPO PHJ110（`MT6833V/ZA`，Android 13 / API 33，arm64-v8a，8 核 2.20 GHz，Mali-G57 MC2，5.5 GB 内存 / 106.7 GB 存储）通过 USB 连接，`adb devices -l` 返回 `TSIRBALVKNNFVGMN device`，`adb install -r` 返回 `Success`。
  ```bash
  adb -s TSIRBALVKNNFVGMN install -r app/build/outputs/apk/debug/app-debug.apk
  adb -s TSIRBALVKNNFVGMN shell am start -n com.devicefit.app/.MainActivity
  ```
- 运行表现：冷启动 `Displayed +1s138ms`，体检与基准在 3 秒内完成，logcat 无 `FATAL` / `AndroidRuntime` 异常；多线程跑出 **7.33 GFLOPS**（8 线程、每线程 143M 次迭代、2502 ms），单线程 1.91 GFLOPS，并行扩展 3.8×，档位「较高档」。
- 页面渲染：结论卡（可以跑）、体检结果、CPU 算力、四类建议与依据全部正常显示，数值非 0、无「未知」；结论为 **1.5B · Q4 · 4 线程 · 2048 上下文**，与阈值规则推算一致。截图见 [docs/screenshot_result.png](docs/screenshot_result.png)。
- 清后台复测：`am force-stop` 后重新体检，可用内存由 1.8 GB 升至 **2.0 GB**（`/proc/meminfo` 的 MemAvailable 1.87 GB），结论与参数不变；说明 1.5B Q4 的余量判断对后台占用不敏感，规则稳定。截图见 [docs/screenshot_retest.png](docs/screenshot_retest.png)。

### v0.2 模型文件解析

- 单测：`gradlew.bat testDebugUnitTest` 通过，2 个用例（合成 GGUF 解析、非 GGUF 文件报错）。
- 构建：`gradlew.bat assembleDebug` 成功，APK 8.74 MB；同一台 PHJ110 覆盖安装 `Success`。
- 真机选文件：把合成的 563 B 测试文件 push 到 `/sdcard/Download/`，在系统文件选择器里选中后，应用解析出 `qwen2 · Q4_K_M`、参数量 **1.50B**、权重 **805 MB**、28 层 / 12 头 / KV 头 2 / head_dim 128、原生上下文 32768；KV cache 显示 **28.0 MB 每 1K token**，本机上限 **14592 上下文**，结论切换为「这个模型可以在这台手机上跑」，核心配置变为 `1.50B · Q4_K_M · 4 线程 · 14592 上下文`。
- 异常路径：误选一个 XML 文件时界面显示「解析失败：不是 GGUF 文件：文件头 magic 不匹配」，体检结论不受影响。
- 截图：[docs/screenshot_model_top.png](docs/screenshot_model_top.png)、[docs/screenshot_model.png](docs/screenshot_model.png)。
- 说明：本轮只有合成的小文件，未用官方发布的大模型验证解析耗时与真实元数据完整度。
- 工程位于含中文的目录，构建启用了 `android.overridePathCheck=true`；迁移到纯 ASCII 路径后可删除该行。

### v0.3 真机跑分

- 环境：NDK `26.1.10909125`、CMake `3.22.1`；llama.cpp 源码（gitee 镜像 master，MIT）vendored 到 `app/src/main/cpp/llama.cpp`，静态链接 arm64-v8a，`n_gpu_layers = 0`。
- 构建：中文路径下 native 构建被 ninja 拒绝（`chdir ... No such file or directory`），改为在 ASCII 镜像目录 `C:\Users\YH\.cache\devfit-build\DeviceFit` 构建成功（Gradle 8.7 / AGP 8.5.2 / JDK 17）；首次 C++ 编译约 9 分钟，增量约 2 分钟，APK **15.19 MB**。
- 模型：`Qwen/Qwen2.5-0.5B-Instruct-GGUF` 的 `qwen2.5-0.5b-instruct-q4_k_m.gguf`（491,400,032 B），`adb push` 到 `/sdcard/Download/` 后用系统文件选择器选中。注意该文件的元数据 `general.file_type = 15`（Q5_K_M），与文件名不一致；应用按元数据展示为 **Q5_K_M**、0.63B、权重 463 MB、24 层 / 14 头 / KV 头 2 / head_dim 64 / 原生上下文 32768，KV cache 12 MB 每 1K token，本机上限 32768。
- 跑分（OPPO PHJ110，4 线程，纯 CPU，`PP 128 token / TG 32 token`）：

  | 指标 | 结果 |
  | --- | --- |
  | 处理速度（PP） | **33.8 token/s** |
  | 生成速度（TG） | **13.7 token/s** |
  | 首 token 延迟 | **3785 ms** |
  | 模型加载 | **0.75 s** |

- 稳定性：安装返回 `Success`，选模型后自动复制到 `filesDir/models/`，跑分期间无崩溃，logcat 无 `FATAL` / `AndroidRuntime` 异常。截图见 [docs/screenshot_bench.png](docs/screenshot_bench.png)。
- 说明：本轮为冷启动单次测量，未做多轮平均、热态复测与发热降频观察。

### v0.4 多轮跑分与内存采样

- 改动：`nativeBenchmark` 增加 `rounds` 参数，模型与词表、prompt token 只构建一次；每轮重建 `llama_context`（n_ctx=512）后 prefill 128 + greedy 解码 32 token，返回各轮 PP / TG / 首 token 与加载耗时；Kotlin 层算均值、标准差与首轮→末轮变化。
- 系统采样：新增 `SystemProbe`，跑分前后各采一次——进程 RSS 读 `/proc/self/status` 的 `VmRSS`，设备温度取 `/sys/class/thermal` 下各 thermal_zone `temp` 的最大值；读不到就显示「系统未暴露」，不影响跑分。
- 构建：ASCII 镜像增量构建成功，单元测试通过；APK 约 16.1 MB，覆盖安装 `Success`，logcat 无 `FATAL` / `AndroidRuntime`。
- 跑分（OPPO PHJ110，4 线程，纯 CPU，PP 128 / TG 32，3 轮）：

  | 指标 | 结果 |
  | --- | --- |
  | 生成速度（TG）均值 | **13.9 token/s**（首轮 14.0 → 末轮 13.5，降 4.0%） |
  | 处理速度（PP）均值 | **34.2 token/s**（波动 ±0.2） |
  | 首 token 均值 | **3739 ms**（波动 ±17 ms） |
  | R1 / R2 / R3 生成 | 14.0 / 14.1 / 13.5 token/s |
  | R1 / R2 / R3 处理 | 34.0 / 34.3 / 34.4 token/s |
  | R1 / R2 / R3 首 token | 3763 / 3731 / 3724 ms |
  | 模型加载 | **1.00 s**（仅首轮，mmap） |
  | 内存驻留 | 峰值 **405 MB**，基线 189 MB，增量 **+216 MB** |
  | 设备温度 | 不可用（OPPO ColorOS 不向普通应用暴露可读 thermal zone） |

- 截图见 [docs/screenshot_bench4.png](docs/screenshot_bench4.png)。

### v0.5 长序列压力测试

- 改动：新增 JNI `nativeLongRun(path, threads, ctxSize, ppTokens, genTokens)`，模型只加载一次；`n_ctx = 2048`，prefill 128 token 后连续生成 256 token，生成过程切成 4 段记录分段速度；RSS 在 native 层采样（prefill 前 + 每段结束，共 5 点），避免长调用期间 Kotlin 侧取不到数。
- 构建：ASCII 镜像增量构建成功，单元测试通过；APK 约 16.0 MB，覆盖安装 `Success`，logcat 无 `FATAL` / `AndroidRuntime`。
- 结果（OPPO PHJ110，4 线程，纯 CPU，2048 上下文）：

  | 指标 | 结果 |
  | --- | --- |
  | 首 token | **3780 ms** |
  | 生成速度（256 token 均值） | **13.3 token/s** |
  | 分段速度 | **13.8 / 13.5 / 13.2 / 12.8 token/s**（首段→末段降 7.6%） |
  | 内存驻留 | 起始 **740** → 结束 **754 MB**，峰值 **754 MB**（+14 MB） |
  | 设备温度 | 不可用（ROM 不暴露 thermal zone） |

- 对比：短跑分（512 上下文、3 轮）生成均值 13.9 token/s，长序列均值 13.3、末段 12.8，说明上下文变长后注意力开销上升，末段比首段慢约 8%。
- 内存口径：v0.5 的 RSS 在生成过程中采样（模型与 2048 上下文均驻留），因此绝对值（约 750 MB）高于 v0.4 在 native 返回后采到的 405 MB，两者不可直接比较；真正有意义的是本次起始→结束的 +14 MB 增量。
- 截图见 [docs/screenshot_long.png](docs/screenshot_long.png)。

### v0.6 报告图片导出

- 改动：新增 `ReportExporter`，用 `Canvas` 画 1080 宽长图（两遍布局：先量高度铺卡片背景，再绘制），写入 `cache/reports/`，通过 `FileProvider`（authority `${applicationId}.fileprovider`）分享；清单只增加了 provider，无新增权限。
- 构建：ASCII 镜像构建成功，APK 约 16.0 MB，覆盖安装 `Success`，导出期间 logcat 无 `FATAL`。
- 真机验证：选模型 → 跑分 → 长序列 → 点「导出报告图片」，生成 `devicefit-report-20261210-223419.png`（453 KB），分享面板正常弹出；导出的图片见 [docs/screenshot_report.png](docs/screenshot_report.png)。
- 图片内容与页面一致：结论「模型可以在这台手机上跑」、0.63B · Q5_K_M · 4 线程 · 32768 上下文、CPU 7.36 GFLOPS（较高档）、3 轮跑分 14.0 token/s、长序列 13.2 token/s（分段 13.6 / 13.6 / 13.2 / 12.4，降 8.5%）、内存 +7 MB。

### v0.7 本机历史跑分与建议回填

- 改动：新增 `BenchmarkHistory`，用 `SharedPreferences` + JSON 保存最多 20 条记录；`DeviceFitViewModel` 在短跑分与长序列测试成功后追加记录并更新 `UiState.history`；`RecommendationEngine.withMeasured` 用同一模型的最近记录替换通用瓶颈提示；结果页新增「本机历史跑分」区块，展示最近 5 条。
- 构建：ASCII 镜像增量构建成功，`testDebugUnitTest` 通过；APK 约 16.0 MB，覆盖安装 `Success`，logcat 无 `FATAL` / `AndroidRuntime`。
- 真机验证（OPPO PHJ110，4 线程，纯 CPU）：
  - 短跑分 3 轮均值 **13.9 token/s**（首轮 13.9 → 末轮 14.0）、处理 34.1 token/s、首 token 3754 ms；历史区立即出现 `13.9 tok/s` 记录，「风险与瓶颈」变为「本机实测生成 13.9 token/s…」；
  - 长序列测试 **13.4 token/s**（分段 14.0 / 13.9 / 13.3 / 12.7，降 9.4%），内存起始 729 → 结束 742 MB；历史区新增带「长序列 · 2048 上下文」的记录，建议更新为 13.4 token/s；
  - `am force-stop` 后重新启动，历史记录仍能读出，证明持久化生效；重新选择同一模型后建议立即回填，无需重跑。
- 截图见 [docs/screenshot_history.png](docs/screenshot_history.png)。

### v0.8 GPU / Vulkan 后端评估（文档收尾）

- 改动：无代码 / UI 变更；版本号升至 0.8.0，README 与 [docs/design.md](docs/design.md) 新增 §11 评估结论，把路线图中的「GPU 后端」标记为已评估、不启用。
- 评估依据（只读核查，未尝试 Vulkan 构建）：
  - `ggml-vulkan/CMakeLists.txt` 依赖 `find_package(Vulkan COMPONENTS glslc REQUIRED)` 与 `find_package(SPIRV-Headers CONFIG REQUIRED)`；本机 NDK 26.1 的 `shader-tools/windows-x86_64/` 有 `glslc.exe`，但 CMake `FindVulkan` 默认不扫描 NDK，`SPIRV-HeadersConfig.cmake` 全机不存在；
  - 交叉编译还需宿主编译器构建 `vulkan-shaders-gen`，本机 PATH 上无 `cl`/`gcc`/`clang`，NDK clang 面向 Android 三元组无法产出可在 Windows 运行的宿主工具；
  - 目标设备 Mali-G57 MC2（Vulkan 1.1 level 1，2 执行单元）CPU 已达 13.4–13.9 token/s，GPU 收益不确定。
- 构建：ASCII 镜像构建成功（`testDebugUnitTest` 通过），APK 约 16.0 MB，覆盖安装 `Success`，启动后页脚显示 `DeviceFit v0.8`，logcat 无 `FATAL` / `AndroidRuntime`。
- 至此 v0.1–v0.8 路线图全部完成。

## 已知限制

- 合成浮点基准更偏 ALU 吞吐，真实推理还受内存带宽、缓存与量化 kernel 实现影响；
- 可用内存是瞬时快照，后台应用会显著改变结论；
- 部分 ROM 限制 `/proc`、`/sys` 读取，主频等字段可能显示「未知」；
- 权重体积与 KV cache 在未选择模型时为量级估算；选择 GGUF 后按文件实测，但 KV 统一按 FP16 计算，未考虑 Q8/Q4 KV 量化；
- 上下文上限里的「可用内存 60%」与「300 MB 运行时开销」是经验系数，不是推理引擎的实测值；
- 跑分只覆盖 CPU 后端，`n_ctx = 512`、固定 128 + 32 token 的短序列；不代表长上下文或持续对话性能；
- Vulkan GPU 后端经 v0.8 评估后不启用（构建依赖与低端 GPU 收益不达标），推理与跑分仅限 CPU；
- 跑分已覆盖 3 轮热态均值、波动与内存/温度采样，v0.5 的长序列测试进一步覆盖 2048 上下文 / 256 token 连续生成，但整体仍是短时测量，未覆盖 4096 以上上下文与分钟级对话；仅限 CPU；温度传感器在部分 ROM（如 OPPO ColorOS）不向普通应用暴露，此时温度显示「不可用」；
- 应用同一时间只保留一个模型副本，换模型会删除上一份；
- 历史跑分只记录最近 20 条，且以模型文件名为匹配键；改名或换文件后旧记录不会自动关联，也不做跨机型对比统计；
- 历史记录不包含内存、温度与分段明细，仅用于速度回填与快速回顾。
- 项目位于含中文的路径时，native 构建需要在 ASCII 路径下进行（见「构建与运行」）。

## 参考

- [MNN](https://github.com/alibaba/MNN)
- MNN Chat Android 应用及其设备兼容性说明
- Android 官方文档：`ActivityManager.MemoryInfo`、`EGL14`、`PackageManager` feature、`StatFs`
