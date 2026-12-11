# DeviceFit 设计说明（v0.8）

## 1. 目标与非目标

### 目标

- 在下载模型之前，用 1–3 秒回答「这台手机大概能跑多大的端侧模型」。
- 输出可执行配置：模型规模、量化档、线程数、上下文长度。
- 每条建议可解释：展示实测值、阈值与估算依据。
- 结果页适合截图：单列信息架构，结论、数据、建议、风险分区清晰。
- 适配旧设备：`minSdk 24`、零权限、无网络、无数据库。

### 非目标

- 应用内不下载模型；v0.3 起接入 llama.cpp 做真实跑分，v0.4 升级为多轮热态测量与内存/温度采样，但仅限 CPU 后端与单模型单线程组。
- 不做机型白名单或云端数据库。
- 不承诺「一定能跑」，只给出启动配置与风险提示。

## 2. 设备指标采集

### 2.1 内存

- 主路径：`ActivityManager.getMemoryInfo()`，读取 `totalMem`、`availMem`、`isLowRamDevice`。
- 回退：`totalMem <= 0` 时解析 `/proc/meminfo` 的 `MemTotal` 与 `MemAvailable`（kB → B）。
- 注意：`availMem` 是快照；系统缓存、后台进程会改变结论。

### 2.2 CPU

- 可用核数：`Runtime.getRuntime().availableProcessors()`，会尊重 cpuset 限制。
- 物理核数：统计 `/sys/devices/system/cpu/cpu[0-9]+` 目录数量。
- 主频：逐核读取 `cpufreq/cpuinfo_max_freq`，失败后读 `scaling_max_freq`，kHz → MHz；离线核读不到时跳过。
- 大小核簇：按 100 MHz 取整分组，降序展示，例如 `4×1.80 GHz + 4×1.40 GHz`。
- 性能核：主频 ≥ 全机最高主频 75% 的核数；读不到主频时取 `min(可用核, 4)`。
- CPU 型号：`/proc/cpuinfo` 的 `Hardware` / `model name`，回退 `Build.HARDWARE`。
- SoC：API 31+ 用 `Build.SOC_MODEL`，否则 `Build.HARDWARE`。

### 2.3 GPU

- GLES：通过 `EGL14` 创建 1×1 Pbuffer 上下文，查询 `GL_RENDERER`、`GL_VENDOR`、`GL_VERSION`；从 `GL_VERSION` 中提取 `OpenGL ES x.y`。EGL 失败时回退 `ActivityManager.deviceConfigurationInfo.reqGlEsVersion`。
- Vulkan：遍历 `PackageManager.systemAvailableFeatures`，读取 `android.hardware.vulkan.version` 与 `android.hardware.vulkan.level`；版本值按 `major = v >> 22`、`minor = (v >> 12) & 0x3ff` 解码。
- 所有查询均捕获异常，单点失败不影响整份报告。

### 2.4 存储与系统

- 存储：`StatFs(Environment.getDataDirectory())` 的 `totalBytes` / `availableBytes`。
- 系统：`Build.VERSION.RELEASE`、`SDK_INT`、`SUPPORTED_ABIS`、`SUPPORTED_64_BIT_ABIS`。
- ABI 为 32 位时视为硬性风险：主流端侧推理引擎通常只提供 64 位库。

## 3. 多线程浮点基准

### 3.1 工作负载

每个线程执行同一段无内存分配的浮点循环，每迭代 16 FLOPs：

```
a = a * 1.000001 + 0.500001     // 2
b = b * 0.999999 - 0.250001     // 2
c = c * 1.000002 + 0.125001     // 2
d = d * 0.999998 - 0.0625001    // 2
a += b * 0.000001               // 2
b += c * 0.000001               // 2
c += d * 0.000001               // 2
d += a * 0.000001               // 2
```

线程返回 `a + b + c + d`，主线程累加到 `AtomicReference`，避免 JIT 把计算当作死代码消除。

### 3.2 时长控制

1. 预热两轮，每轮 40 万次迭代。
2. 单线程标定 100 万次；若耗时 < 4 ms，则扩大到 800 万次。
3. `nsPerIteration = 标定耗时 / 迭代数`。
4. 目标每线程约 1.2 秒：`iterations = 1.2e9 / nsPerIteration`，限制在 500 万–1.5 亿次。
5. 线程数取 `min(可用核, 8)`。
6. 所有线程在 `CountDownLatch` 就绪后同时开始，记录墙钟时间。

### 3.3 指标

- `GFLOPS = 线程数 × 迭代数 × 16 / 耗时(ns)`（ops/ns 即 GFLOPS）。
- 单线程 GFLOPS 由标定值推算。
- 并行扩展比 = 多线程 GFLOPS / 单线程 GFLOPS。
- 档位：< 0.8 入门；< 2.0 基础；< 4.5 中等；< 9.0 较高；≥ 9.0 旗舰。

### 3.4 局限

- 浮点 ALU 吞吐不能直接换算 token/s；后者更受内存带宽、缓存命中与量化 kernel 影响。
- 短时基准可能触发瞬时 Boost，持续推理会因发热降频而低于该值。
- 不同 JIT/编译器优化会影响绝对值，趋势与档位更有参考意义。

## 4. 建议引擎

### 4.1 模型规格近似

| 规模 | Q4 权重 | Q8 权重 | KV cache / 1K token（粗估） |
| --- | --- | --- | --- |
| 0.5B | 0.35 GB | 0.60 GB | 20 MB |
| 1.5B | 1.00 GB | 1.75 GB | 64 MB |
| 3B | 2.00 GB | 3.50 GB | 128 MB |

运行时开销按 0.5–1.0 GB 预留；结论保留安全余量。

### 4.2 规模选择

```
3B   : total >= 7.5 GB && avail >= 2.5 GB && gflops >= 3.0
1.5B : total >= 3.5 GB && avail >= 1.0 GB && gflops >= 1.0
0.5B : 其余
```

依据文案会同时给出实测值、选中模型的权重大小与估算的总预算，避免只给结论。

### 4.3 量化选择

```
Q8 : total >= 12 GB && avail >= 5 GB && gflops >= 5.0
Q4 : 其余
```

Q8 的主要代价是权重体积约翻倍；在 8 GB 机型上装 3B Q8 会把可用内存压到危险区，因此门槛设得较高。

### 4.4 线程

```
cap = total < 3.5 GB 或选中 0.5B ? 2 : 4
threads = clamp(min(性能核数, cap, 可用核数), floor, 可用核数)
floor = 可用核数 >= 2 ? 2 : 1
```

推理时线程数并非越多越好：小核参与会在同步点等待大核，且系统、分词、采样也需要 CPU。上限 4 是移动端常见的安全值。

### 4.5 上下文

| 总内存 | 上下文 |
| --- | --- |
| ≥ 12 GB | 8192 |
| ≥ 6 GB | 4096 |
| ≥ 3.5 GB | 2048 |
| 其余 | 1024 |

上下文主要影响 KV cache 与注意力计算；文案中给出对应规模的 KV 量级估算。

### 4.6 结论与瓶颈

- **不建议跑**：总内存 < 2.8 GB，或算力 < 0.7 GFLOPS，或仅 32 位 ABI，或可用存储 < 700 MB。
- **勉强可跑**：总内存 < 5 GB，或算力 < 2 GFLOPS，或可用内存 < 0.9 GB。
- **可以跑**：其余情况。

瓶颈列表按以下条件生成：

- 可用内存不足选中模型 Q4 权重的 1.5 倍；
- 算力 < 1.5 GFLOPS；
- 不支持 Vulkan；
- 仅 32 位 ABI；
- 可用存储 < 700 MB；
- 可用核数 ≤ 2；
- 系统标记为 low-RAM。

没有命中项时输出「未发现硬性短板」，并建议实测首 token 延迟与多轮对话内存曲线。

### 4.7 实测回填（v0.7）

`BenchmarkHistory` 用 `SharedPreferences` + JSON 保存最近 20 条跑分，字段为：时间戳、机型、模型文件名、量化类型、线程数、生成/处理 token/s、首 token 延迟，长序列记录额外带 `longTg` 与 `ctx`。

- 匹配键为模型文件名 `fileName`，取该模型最近一条记录；
- 有记录时 `RecommendationEngine.withMeasured` 先移除「未发现硬性短板」与旧的「本机实测生成」行，再追加一行实测结论，避免重复叠加；
- 建议按实测生成速度分档：< 2 token/s 建议压缩上下文或降量化，2–5 token/s 定位为短问答，≥ 5 token/s 认为可支撑多轮对话；
- 记录只在原生跑分成功后写入，解析失败、复制失败或运行异常不会产生脏数据；应用重启后从偏好设置恢复。

## 5. GGUF 模型文件解析（v0.2）

### 5.1 读取范围

用户通过系统文件选择器（`ACTION_OPEN_DOCUMENT`，不申请存储权限）选一个 `.gguf` 文件后，应用只读文件头与张量目录，**不读权重数据**：

```
magic(u32 "GGUF") + version(u32) + tensor_count(u64) + kv_count(u64)
+ { key, value_type, value } × kv_count
+ { name, n_dims, dims[], ggml_type, offset } × tensor_count
+ 对齐填充 + 张量数据
```

- 支持 GGUF v2 / v3，其他版本直接报错；
- 元数据里 `ARRAY` 类型（如 15 万条词表 `tokenizer.ggml.tokens`）只按「元素类型 + 数量」逐项 `skip`，不载入内存，避免低端机 OOM；
- 字符串长度、元素数量都设了上限校验，文件损坏时抛 `IOException` 而不是崩溃。

### 5.2 提取字段

| 字段 | 来源 | 缺失时 |
| --- | --- | --- |
| 架构 | `general.architecture` | `unknown` |
| 模型名 | `general.name` | 回退文件名 |
| 量化类型 | `general.file_type` | 按张量字节占比最大的 `ggml_type` 推断 |
| 层数 | `{arch}.block_count` | 0 |
| 嵌入维度 | `{arch}.embedding_length` | 0 |
| 注意力头数 | `{arch}.attention.head_count` | 0 |
| KV 头数 | `{arch}.attention.head_count_kv` | 回退 `head_count` |
| 原生上下文 | `{arch}.context_length` | 2048，并在界面标注「文件未声明」 |

参数量 = 各张量 `dims` 连乘之和；权重体积 = 按 GGML 类型的块布局换算（如 Q4_K 为 256 元素 / 144 字节），未知类型按 FP16 估算并标记「权重为近似值」。

### 5.3 KV cache 与上下文上限

```
head_dim      = embedding_length / head_count
kvPerToken    = 2 × block_count × head_count_kv × head_dim × 2 Byte   // K 与 V 各一份，FP16
kvBudget      = availableRam × 0.6 − weightBytes − 300 MB
maxContext    = floor(kvBudget / kvPerToken / 256) × 256，再以 context_length 封顶
```

- 0.6 是给系统缓存、临时缓冲留出的余量；300 MB 是推理运行时与分词器的经验开销，两者都是估算值，界面文案会说明；
- `maxContext < 512` 视为放不下，结论直接降级；
- 文件缺少层数 / 头数 / 维度时，KV 无法计算，界面显示「无法估算」并退回 2048 上下文。

### 5.4 结论规则（有模型时）

- **不建议跑**：权重 > 当前可用内存，或仅 32 位 ABI；
- **勉强可跑**：`maxContext < 512`，或装入后剩余内存 < 权重的 20%，或剩余 < 512 MB；
- **可以跑**：其余情况。

模型规模、量化档两项直接展示文件实测值，不再走 4.2 / 4.3 的档位推断；线程规则沿用 4.4。

## 6. 真机跑分与长序列（v0.5）

### 6.1 引擎集成

- 选用 llama.cpp（MIT），源码 vendored 到 `app/src/main/cpp/llama.cpp`，通过 `add_subdirectory` 静态链接；
- CMake 选项：`BUILD_SHARED_LIBS=OFF`、`LLAMA_BUILD_TESTS/TOOLS/EXAMPLES/SERVER/COMMON=OFF`、`LLAMA_CURL=OFF`、`GGML_OPENMP=OFF`、`GGML_NATIVE=OFF`；
- 仅打包 `arm64-v8a`，JNI 库 `libdevicefit_llama.so` 链接 `llama` 与 `log`；
- JNI 入口：`nativeBenchmark(path, threads, ppTokens, tgTokens, rounds) -> double[]`，布局为 `[loadMs, n_rounds, r1_pp, r1_tg, r1_ttft, r2_..., ...]`；`rounds` 在 native 侧夹到 1–10；失败抛 `IOException`。

### 6.2 模型文件路径

SAF 返回的 `content://` 流不可 seek，llama.cpp 需要普通文件：

1. 先解析 GGUF 头，拿到文件名与大小；
2. 复制到 `filesDir/models/<sanitized-name>`，1 MB 缓冲，按 1% 粒度更新进度；
3. 写到 `.part` 临时文件，校验长度后 rename；
4. 同名同尺寸文件直接复用；换模型时删除旧文件，避免多份 400 MB 占用；
5. native 层只接收绝对路径。

### 6.3 跑分流程

模型与词表、prompt token 只构建一次，之后连续跑 `rounds` 轮（默认 3，native 侧夹到 1–10）：

```
llama_backend_init()
model  = llama_model_load_from_file(path, n_gpu_layers = 0)  // 仅一次，记录 loadMs
tokens = tokenize(固定英文语料) 循环拼到 ppTokens            // 仅一次
for (r in 1..rounds):
    ctx = llama_init_from_model(model, n_ctx=512, n_batch=ppTokens, n_threads=threads)
    prefill: llama_decode(ppTokens)                          // 记录 ttftMs
    PP_r = ppTokens / ttftMs
    sampler = greedy
    循环 tgTokens 次：sample → decode(1 token)               // 记录 genMs
    TG_r = tgTokens / genMs
    释放 sampler / ctx                                        // 每轮重建 ctx，等价于清空 KV
释放 model / backend
返回 [loadMs, rounds, r1_pp, r1_tg, r1_ttft, ...]
```

- 每轮重建 `llama_context` 而非复用：该 vendored 版本未提供 `llama_kv_cache_clear`，重建 ctx 在 n_ctx=512 下开销很小，同时保证各轮相互独立、KV 状态干净；
- 线程数沿用 4.4 的规则（0.5B 级别或小内存设备 2 线程，其余最多 4）；
- 上下文固定 512，保证 128 + 32 token 放得下，KV 开销可忽略；
- greedy 采样保证结果可复现，不引入随机性；
- Kotlin 层（`LlamaBenchmark`）基于返回的各轮值计算均值、标准差，以及首轮→末轮生成速度变化（`tgDropPct`，正值为变慢）；向后兼容字段 `ppTokPerSec / tgTokPerSec / ttftMs` 返回均值。

### 6.3.1 内存与温度采样

新增 `SystemProbe`，`DeviceFitViewModel.runBenchmark` 在调 native 前后各采一次 `SystemSample(rssMb, tempC)`，附到结果上：

- **进程 RSS**：读 `/proc/self/status` 的 `VmRSS`（kB → MB），反映 native 加载模型后的常驻内存增量；
- **设备温度**：遍历 `/sys/class/thermal` 下各 `thermal_zone*/temp`，取最大值（值 > 200 视为毫摄氏度，除以 1000），夹到 0–200°C；
- 任一读取失败（文件不存在、无权限、ROM 限制）对应字段返回 `null`，界面显示「系统未暴露进程 RSS」/「系统未暴露温度传感器」，不阻断跑分；
- 基线与峰值之差 `rssDeltaMb` / `tempDeltaC` 用来暴露长时间推理的内存增长与发热趋势。

### 6.4 长序列压力测试（v0.5）

短跑分（128 + 32 token、3 轮）只能反映热态稳定性，看不出长上下文与持续生成下的吞吐衰减。v0.5 增加一条独立的压力测试路径 `nativeLongRun`：

```
llama_backend_init()
model = llama_model_load_from_file(path, n_gpu_layers = 0)   // 记录 loadMs
ctx   = llama_init_from_model(model, n_ctx=2048, n_batch=128, n_threads=threads)
prefill: llama_decode(128 token)                             // 记录 ttftMs
把 256 token 的生成切成 4 段，每段结束记录时间与 /proc/self/status 的 VmRSS
连续 greedy 解码 256 token
返回 [loadMs, ctxSize, ppTokens, genTokens, ttftMs, ppTps, tgTps,
      nChunks, nSamples, chunkTps..., rssSamplesMb...]
```

- 分段速度 `chunkTps` 直接暴露「越生成越慢」的降频趋势，界面展示首段 → 末段与降幅百分比；
- RSS 在 native 层采样（prefill 前一次 + 每段结束一次，共 5 个点），避免阻塞调用期间 Kotlin 侧无法取样的问题；界面展示起始 → 结束、增量与峰值；
- Kotlin 侧 `LongRunResult` 提供 `chunkDropPct`、`rssDeltaMb`、`rssPeakMb` 等派生值，温度仍在调用前后由 `SystemProbe` 采样；
- 生成 256 token 在本机约 20–30 秒，界面按钮会明确提示耗时；上下文 2048 与建议引擎给出的档位一致，不额外占用内存。

### 6.5 口径与局限

- 已做 3 轮热态均值、标准差与首轮→末轮对照，v0.5 的长序列测试可覆盖 256 token 的持续生成，但整体仍属短时测量，不足以复现数分钟级对话的深度降频；
- 只覆盖 CPU 后端，不代表 Vulkan / NPU 性能；
- 短序列（128 + 32 token）不代表长上下文与持续对话吞吐；
- 长序列测试的上下文固定 2048，未覆盖 4096 / 8192；
- 温度依赖 `/sys/class/thermal`，部分 ROM（如 OPPO ColorOS）不向普通应用暴露可读 thermal zone，此时温度显示「不可用」；
- 结果受后台占用、温度与调度影响，差异在 10%–20% 属正常波动。

## 7. 界面信息架构

结果页从上到下：

1. 品牌与机型、报告时间、Android 版本；
2. 结论卡：结论标签、标题、摘要、一行核心配置；
3. 体检结果：内存、处理器、GPU、存储、系统、芯片；
4. CPU 算力：GFLOPS、档位、进度条、线程/迭代/耗时、单线程与扩展比；
5. 建议配置：四张卡，每张包含「项目 + 值 + 依据」；
6. 模型文件（可选）：未选择时是说明 + 「选择 GGUF 模型」按钮；选择后展示模型名、参数量、量化、层数/头数/原生上下文，以及 KV cache 每 1K token 开销与最大上下文；
7. 真机跑分：未选模型时显示说明与禁用的按钮；复制中显示进度；跑分中显示进度条；完成后展示 3 轮均值/波动、首轮→末轮变化、各轮明细、加载耗时与线程数，以及进程内存驻留与设备温度（读不到时显示「系统未暴露」），可重新跑分；
8. 长序列压力测试：固定 2048 上下文连续生成 256 token，展示首 token、整体生成速度、4 段分段速度（首段→末段与降幅）、内存走势（起始→结束、增量、峰值）与温度，可重新运行；
9. 本机历史跑分：最近 5 条记录，展示时间、模型文件名、量化、线程、长序列上下文与首 token，右侧为速度；无记录时显示说明；
10. 风险与瓶颈：项目符号列表，有实测记录时用「本机实测生成 X token/s」替换通用提示；
11. 说明、导出报告图片、重新体检按钮、版本信息。

采用浅色主题、白卡片、细边框和单一青绿色强调色，减少旧设备上的渲染负担，也便于截图传播。

### 7.1 报告图片导出（v0.6）

- `ReportExporter` 用 `Bitmap(1080 × 4200)` + `Canvas` 绘制，最后按实际内容高度裁剪；
- 卡片采用两遍布局：第一遍空跑计算内容高度，铺白色圆角背景与边框；第二遍真正绘制文字，避免背景盖住内容；
- 内容包含品牌头、结论卡（结论标签 + 标题 + 摘要 + 核心配置）、体检结果、CPU 算力、建议配置、模型信息、3 轮跑分、长序列测试与页脚；
- 图片写入 `cache/reports/devicefit-report-yyyyMMdd-HHmmss.png`，再用 `FileProvider` 生成 `content://` URI，通过 `ACTION_SEND`（`image/png` + `FLAG_GRANT_READ_URI_PERMISSION`）调起系统分享面板；
- 绘制在 `Dispatchers.Default`、写盘在 `Dispatchers.IO`，完成后 Toast 提示文件名；失败时 Toast 显示原因。

## 8. 兼容性与权限

- `minSdk 24`：EGL14、`Build.SUPPORTED_ABIS`、`StatFs.totalBytes` 等 API 均可用；`Build.SOC_MODEL` 等 API 31 字段做了版本判断。
- 无危险权限：内存、CPU、GPU、存储、Build 信息均不需要用户授权；安装包中仅保留 AndroidX 自动加入的签名级动态广播权限。
- 报告导出使用的 `FileProvider` 是应用内 `ContentProvider`，只在分享时临时授予读权限，不申请存储权限；分享图片位于应用缓存目录，系统清理缓存后失效。
- 单 Activity：屏幕旋转通过 `configChanges` 避免重建，体检状态保存在 `ViewModel`。
- 屏幕方向固定竖屏，保证截图一致。

## 9. 验证方法

- `gradlew.bat assembleDebug` 编译通过，生成 debug APK（含 `libdevicefit_llama.so`）；
- 中文路径下 native 构建会失败，需把源码镜像到 ASCII 路径后构建；
- 连接真机：`adb install -r` 安装，`adb push` 一个真实 GGUF 到 `/sdcard/Download/`，在应用内选中并跑分；
- 记录 PP / TG token/s、首 token、加载耗时与线程数，截图确认页面完整、无崩溃；
- 无真机时：记录阻塞步骤（未识别设备 / 驱动 / 授权），保留编译产物与安装命令。

## 10. 后续路线

1. **多轮热态与降频曲线（v0.4 已做 3 轮均值与内存/温度采样）**：可扩展到 5–10 轮、串联更长生成，记录速度随温度/电量的衰减。
2. **长上下文与内存曲线（v0.5 已做 2048 上下文 / 256 token 分段与 RSS 采样）**：可继续提到 4096 / 8192，观察 KV 占用与系统回收。
3. **GPU 后端（v0.8 已评估，不启用）**：结论见 §11；构建链路缺 Vulkan SDK/SPIRV-Headers/宿主编译器，且低端 GPU 收益不确定。
4. **机型数据库（v0.7 已做本机历史与建议回填）**：当前以模型文件名为键保存最近 20 条记录，用于本机速度回填；跨机型汇总与统计留作后续。

## 11. GPU / Vulkan 后端评估（v0.8）

v0.3 起内置 llama.cpp 但只启用 CPU 后端（`n_gpu_layers = 0`）。v0.8 评估是否启用 vendored llama.cpp 的 Vulkan 后端（`ggml-vulkan`），结论是**当前不启用**，理由如下。

### 11.1 构建链路阻塞

`ggml/src/ggml-vulkan/CMakeLists.txt` 的构建依赖：

- `find_package(Vulkan COMPONENTS glslc REQUIRED)`：需要 CMake `FindVulkan` 能定位的 Vulkan SDK 与 `glslc` 着色器编译器。本机 NDK `26.1.10909125` 在 `shader-tools/windows-x86_64/glslc.exe` 确实自带了 glslc，但 `FindVulkan` 默认只查 `VULKAN_SDK` 环境变量与注册表/标准安装路径，不会扫描 NDK 目录；并且交叉编译 Android 时它寻找的是**宿主机**上的 Vulkan 开发包，而非目标机的 `libvulkan.so`，定位逻辑本身不匹配。
- `find_package(SPIRV-Headers CONFIG REQUIRED)`：需要 SPIRV-Headers 的 CMake 配置包（`SPIRV-HeadersConfig.cmake`）。NDK 不提供该包，全机（`C:\Users\YH\.cache\devfit-tools` 下）也不存在，需额外拉取 KhronosGroup/SPIRV-Headers 并暴露其 CMake 配置。
- 交叉编译需要宿主编译器：`ggml-vulkan` 用 `ExternalProject_Add` 构建一个**宿主机**工具 `vulkan-shaders-gen`，在构建期调用 `glslc` 把 `.comp` 着色器编译成 SPIR-V 并生成头文件。`detect_host_compiler()` 要求宿主机上有 `cl` / `gcc` / `clang` / `clang++`；本机 PATH 上这些均未找到，而 NDK 的 `clang.exe` 是面向 Android 三元组的交叉编译器，用它产出的 `vulkan-shaders-gen` 会是 Android ELF，无法在 Windows 宿主机上执行，构建会在运行生成工具这一步失败。

要打通需要：安装 Vulkan SDK（或显式把 NDK 的 shader-tools 暴露给 `FindVulkan`）、拉取 SPIRV-Headers 并提供其 CMake 配置、配备一套 Windows 宿主编译器（MSVC 或原生 clang）来构建 shader 生成工具。这会让构建环境从「JDK + Android SDK + NDK」膨胀为「+ Vulkan SDK + SPIRV-Headers + 宿主 C++ 工具链」，且这些依赖在 CI 与国内镜像环境下都不稳定，与项目「轻量、易构建」的定位冲突，故不纳入本项目。

### 11.2 收益不确定

即便构建打通，目标设备（OPPO PHJ110，Mali-G57 MC2，Vulkan 1.1 level 1）只是一颗 2 执行单元的入门 GPU：

- CPU 已能跑到 13.4–13.9 token/s（0.63B Q5_K_M，4 线程），对这一档次模型已属可用；
- Mali-G57 的 FP16 算力有限，Vulkan 推理还要把权重与激活在系统内存与显存之间搬运，小模型下搬运开销可能抵消甚至超过 GPU 计算收益；
- `n_gpu_layers` 部分卸载需要 CPU↔GPU 协同调度，低端 SoC 上常见「开了 GPU 反而更慢」。

因此对「低端设备能不能跑、该选什么配置」这一核心问题，CPU 实测已能给出稳定、可复现的答案，Vulkan 后端的投入产出比不高。

### 11.3 应用内现状

`DeviceInspector` 已采集 GPU 渲染器、GLES 版本与 Vulkan 版本 / level（本机显示「Vulkan 1.1（level 1）」），并在「风险与瓶颈」中提示不支持 Vulkan 的设备只能 CPU 推理。这部分信息继续保留，作为判断设备图形能力的参考，但不接入实际推理。
