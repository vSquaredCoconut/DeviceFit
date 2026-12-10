# DeviceFit 设计说明（v0.2）

## 1. 目标与非目标

### 目标

- 在下载模型之前，用 1–3 秒回答「这台手机大概能跑多大的端侧模型」。
- 输出可执行配置：模型规模、量化档、线程数、上下文长度。
- 每条建议可解释：展示实测值、阈值与估算依据。
- 结果页适合截图：单列信息架构，结论、数据、建议、风险分区清晰。
- 适配旧设备：`minSdk 24`、零权限、无网络、无数据库。

### 非目标

- 不下载模型，不接入推理引擎，不做真实 token/s 跑分（v0.2 仅解析用户本地已有的 GGUF 文件头）。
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

## 6. 界面信息架构

结果页从上到下：

1. 品牌与机型、报告时间、Android 版本；
2. 结论卡：结论标签、标题、摘要、一行核心配置；
3. 体检结果：内存、处理器、GPU、存储、系统、芯片；
4. CPU 算力：GFLOPS、档位、进度条、线程/迭代/耗时、单线程与扩展比；
5. 建议配置：四张卡，每张包含「项目 + 值 + 依据」；
6. 模型文件（可选）：未选择时是说明 + 「选择 GGUF 模型」按钮；选择后展示模型名、参数量、量化、层数/头数/原生上下文，以及 KV cache 每 1K token 开销与最大上下文；
7. 风险与瓶颈：项目符号列表；
8. 说明、重新体检按钮、版本信息。

采用浅色主题、白卡片、细边框和单一青绿色强调色，减少旧设备上的渲染负担，也便于截图传播。

## 7. 兼容性与权限

- `minSdk 24`：EGL14、`Build.SUPPORTED_ABIS`、`StatFs.totalBytes` 等 API 均可用；`Build.SOC_MODEL` 等 API 31 字段做了版本判断。
- 无危险权限：内存、CPU、GPU、存储、Build 信息均不需要用户授权；安装包中仅保留 AndroidX 自动加入的签名级动态广播权限。
- 单 Activity：屏幕旋转通过 `configChanges` 避免重建，体检状态保存在 `ViewModel`。
- 屏幕方向固定竖屏，保证截图一致。

## 8. 验证方法

- `gradlew.bat assembleDebug` 编译通过，生成 debug APK。
- 若连接真机：`adb install -r` 安装，启动后等待体检完成，截图确认页面完整、无崩溃。
- 无真机时：记录阻塞步骤（未识别设备 / 驱动 / 授权），保留编译产物与安装命令。

## 9. 后续路线

1. **真机跑分**：集成 llama.cpp / MNN 最小推理 demo，测首 token 延迟与 token/s，把实测结果回填建议引擎，形成机型数据库（需 NDK、CMake 与真实模型文件）。
2. **增强**：持续内存曲线、发热降频检测、报告图片导出、模型推荐与下载引导（后续版本再考虑）。
