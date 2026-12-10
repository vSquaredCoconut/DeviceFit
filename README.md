# DeviceFit

给「端侧大模型能不能在这台手机上跑」做体检，并给出可执行的可跑配置。

第一版只做**体检 + 建议**：不下载模型、不接推理引擎，打开应用 1–3 秒即可得到一份适合截图分享的报告。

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

### 本版本明确不做

- 不下载模型；
- 不接入 MNN / llama.cpp 等推理引擎；
- 不做真实 token/s 跑分。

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
│       │   ├── RecommendationEngine.kt  # 建议与依据
│       │   ├── Models.kt                # 数据模型与格式化
│       │   └── ui/theme/Theme.kt        # 轻量浅色主题
│       └── res/                         # 图标、颜色、主题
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
- 首次构建需要网络下载 Gradle 与 AndroidX 依赖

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

这些阈值是启动参考，不是模型可运行性的最终证明；真实结果取决于推理引擎、模型文件与内存带宽。

## 后续路线

1. **GGUF 头解析**：读取真实模型的参数量、量化类型与张量布局，替换当前的档位近似，并校验文件完整性。
2. **KV cache 估算**：解析层数、KV 头数、head_dim，按上下文长度精确估算，给出「这台机器最多能开多少上下文」。
3. **真机跑分**：接入 MNN / llama.cpp 最小 demo，实测首 token 延迟与 token/s，把实测值反填到建议引擎，建立机型-配置-速度数据库。
4. **可选增强**：连续对话内存曲线、发热降频监测、一键导出报告图片、模型推荐清单。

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
- 工程位于含中文的目录，构建启用了 `android.overridePathCheck=true`；迁移到纯 ASCII 路径后可删除该行。

## 已知限制

- 合成浮点基准更偏 ALU 吞吐，真实推理还受内存带宽、缓存与量化 kernel 实现影响；
- 可用内存是瞬时快照，后台应用会显著改变结论；
- 部分 ROM 限制 `/proc`、`/sys` 读取，主频等字段可能显示「未知」；
- 权重体积与 KV cache 为量级估算，未读取模型文件；
- 本版本不验证模型能否真正加载与生成。

## 参考

- [MNN](https://github.com/alibaba/MNN)
- MNN Chat Android 应用及其设备兼容性说明
- Android 官方文档：`ActivityManager.MemoryInfo`、`EGL14`、`PackageManager` feature、`StatFs`
