# DeviceFit 四周学习方案（AI-Native 工程师 · Android 方向实习）

> 适用对象：大三（2027 届），每天 2 小时，Windows 11，一台旧 Android 手机；Java/Python 约 60 分，能看懂约 60% 代码，独立编写弱，几乎无项目经历。
> 教材：DeviceFit 仓库。文中所有路径均为**仓库相对路径**，行号以当前提交 `fbaef64` 为准。
> 目标口径：一个月后达到「实习入场线」——**能跑通、能读懂、能改一小块、能讲清楚**；不承诺独立从零写完整功能。

---

## 0. 一页结论

| 周 | 主题 | 一句话目标 | 周末必须拿出的东西 |
| --- | --- | --- | --- |
| W1 | 跑通 + 读懂 | 能在自己电脑构建、在自己手机跑起来，并闭卷答对 6 个代码问题 | APK + 装机截图 + 6 题答卷 + 一张数据流图 |
| W2 | 改一小块 | 会改 UI 状态、会写纯函数单测、会提 PR、会开 CI | 5 个 commit + 3 个单测用例 + 1 个 workflow |
| W3 | 端侧推理线 | 能把 `.gguf` 解析、JNI 协议、llama.cpp 参数串成一条链 | 1 次跨层小改 + 协议表 + 数据报告 |
| W4 | AI-Native 应用线 | 能写最小 FastAPI + RAG + 工具调用，并用它做作品集 | 可运行的 lab + 2 分钟讲述 + 下月计划 |

**每天固定节奏（125 分钟）**

- 30 分钟：讲透一个概念（只读指定文件的指定行，不刷视频）
- 90 分钟：动手（先读 → 再改一小块 → 再自己写）
- 5 分钟：记录（模板见 §8）

**一条铁律**：任何一天，如果 90 分钟里没有产生「可验证的结果」（构建成功 / 日志 / 截图 / 测试通过 / commit），这一天算没学。

---

## 1. 岗位要求 × 现状：技能缺口

岗位六条线：Android/Kotlin/Compose、端侧推理、FastAPI/RAG、Vibe Coding、Git/CI、工程素养。

### 1.1 A 档：不补就做不下去（卡住当天任务，且自己诊断不出来）

| # | 缺口 | 现状证据 | 不补的后果 | 补法（周） |
| --- | --- | --- | --- | --- |
| A1 | 构建链路：JDK/Gradle/AGP/SDK/NDK/CMake 各管什么 | 没独立跑过 Android 项目；README 里「中文路径导致 ninja 失败」这类问题看不懂 | 第一天就卡死在 `assembleDebug`，报错看不懂只能问人 | W1 Day1–2 |
| A2 | Kotlin 阅读基本功：可空类型、`data class`、`enum`、`when`、`object`、扩展函数 | 能看懂 60%，但分不清 `?`/`!!`/`?:` 的语义边界 | 读 `DeviceFitViewModel` 会在 `state.copy(...)` 处断片 | W1 Day4 |
| A3 | 调试闭环：logcat、`--stacktrace`、二分定位、真机安装 | 没项目经历，遇到闪退只会「重装试试」 | 后面三周所有改动都无法自我验证 | W1 Day2–3 |
| A4 | 读代码方法：从入口找状态，从状态找数据来源 | 拿到的是一堆文件，不知道先看哪个 | 6 个阅读问题会变成「逐行翻译」，记不住 | W1 Day4–7 |
| A5 | Git 最小工作流：分支、diff、回滚、PR 描述 | 没有协作经历 | 改动不敢做（怕弄坏），也无法给面试官看过程 | W2 Day13 |

### 1.2 B 档：补了明显加分（决定面试区分度）

| # | 缺口 | 岗位为什么看 | 补法（周） |
| --- | --- | --- | --- |
| B1 | Compose 状态与重组 | Android 岗基本盘；能讲清「为什么重组」就是分水岭 | W2 Day8–9 |
| B2 | 协程与线程切换（`viewModelScope` / `withContext` / 取消） | 所有耗时操作的正确写法；面试必问 | W2 Day10 |
| B3 | 纯函数与单元测试 | 判断「会不会写可维护代码」的最快信号 | W2 Day11–12 |
| B4 | JNI 边界与 C++ 阅读 | 端侧岗位的硬门槛，也是 DeviceFit 的护城河 | W3 Day17、19–20 |
| B5 | GGUF / 量化 / llama.cpp 参数 | 端侧推理岗的核心词汇，能讲清就有话题 | W3 Day15–18 |
| B6 | HTTP / SSE / FastAPI / Pydantic | 岗位另一条线（AI 应用层），也是 Vibe Coding 的落点 | W4 Day22–23 |
| B7 | RAG 与工具调用 | AI-Native 岗的「Native」体现在能把模型接到真实能力上 | W4 Day24–25 |
| B8 | Vibe Coding 工作流（规格 → 生成 → review → 验证） | 岗位明确要求；但「会用 AI」和「敢用 AI 交付」是两回事 | W2 Day13、W4 Day27 |

### 1.3 C 档：可以后补（一个月内投入产出比低）

| # | 缺口 | 为什么现在不补 |
| --- | --- | --- |
| C1 | iOS / Swift | 岗位写 Android/iOS，但一个月只能主攻一端；第 4 周花 30 分钟了解「同一套端侧推理在 iOS 上对应 Core ML / Metal」即可 |
| C2 | Vulkan / GPU / NPU 后端 | 仓库已在 `docs/design.md` §11 论证不启用；学了也没有可验证场景 |
| C3 | Hilt / Room / 模块化架构 | DeviceFit 单模块无数据库，引入即偏离教材 |
| C4 | 高级 Kotlin（Flow 操作符、泛型、DSL、KSP） | 没有真实需求驱动，背了会忘 |
| C5 | 签名、上架、性能剖析（Perfetto） | 实习面试不考，转正后再补 |

**排序依据（一句话）**：A 档的共同点是「卡住当天任务 + 你无法自我诊断」；B 档决定面试能不能聊起来；C 档是「没有场景的纯知识」，先欠着。

### 1.4 四周覆盖矩阵（说清「达到什么程度」）

| 岗位要求 | 覆盖周 | 目标程度 |
| --- | --- | --- |
| Android / Kotlin / Compose | W1、W2 | 能读懂 → 能改 UI 状态与文案 |
| 端侧推理 | W3 | 能解释参数与指标 → 能改 1 个 native 常量并验证 |
| FastAPI / RAG | W4 | 能独立写出最小可运行版本（不是生产级） |
| Vibe Coding | W2、W4 | 有规格、有 review、有验证记录 |
| Git / CI | W2 | 能建分支、提 PR、让 CI 变绿 |
| 工程素养 | 全程 | 每天有产出、每周有复盘、不伪造数据 |

---

## 2. 开始前的 30 分钟准备（一次性）

1. **环境**：JDK 17；Android SDK 34 + build-tools 34.0.0 + platform-tools；NDK `26.1.10909125`；CMake `3.22.1`（版本必须对齐 `app/build.gradle.kts:9` 与 `:31`）。
2. **路径**：把仓库放到**纯 ASCII 路径**，例如 `C:\devfit-build\DeviceFit`。原因见 `README.md:181`：llama.cpp 的 ninja 构建对非 ASCII 目录不兼容。
3. **模型**：准备一个 `.gguf`（推荐 `qwen2.5-0.5b-instruct-q4_k_m.gguf`，约 491 MB，见 `README.md:256`）。没有模型，W3 的跑分只能靠单测，少一半体感。
4. **手机**：开启开发者选项 + USB 调试；`adb devices -l` 能看到设备。
5. **文件夹**（仓库外，自己建）：`notes/`（每日记录）、`shots/`（截图）、`mistakes.md`（错题本）。

> 已知风险：如果你的手机是 32 位或内存 < 3 GB，真机跑分大概率失败。降级方案：只做 W1–W2 + W3 的解析与单测部分，跑分改为「读 README 的验证记录 + 解释数据」，W4 正常进行。

---

## 3. 第一周：跑通 + 读懂（Day 1–7）

**周目标**：在自己电脑构建成功、在自己手机装上跑起来、闭卷答对 6 个代码问题。
**与现有 Week 1 任务包的对应**：任务包的四件事——环境（Day1）、构建（Day2）、装机（Day3）、6 个阅读问题（Day4–7）——本方案把它落成可验收的日单元；6 个问题按「状态机 / 采集 / 基准 / 规则 / 解析 / JNI」六层设计，与任务包同层，可直接替换题面。

> 时间账：3 天环境相关 + 4 天读码。若某天读码超时 30 分钟以上，把当天第二题顺延到 Day7，复盘压缩到 40 分钟，**不要压缩理解**。

**6 题速览（用来打勾，不代替下面的逐题阅读路径）**

| 题号 | 主题 | 主文件 | 安排 |
| --- | --- | --- | --- |
| Q1 | 状态机与单向数据流 | `DeviceFitViewModel.kt` / `MainScreen.kt` | Day 4 |
| Q2 | 采集层容错与降级 | `DeviceInspector.kt` | Day 4 |
| Q3 | 基准口径（GFLOPS 怎么算） | `CpuBenchmark.kt` | Day 5 |
| Q4 | 阈值规则推演 | `RecommendationEngine.kt` / `docs/design.md` | Day 5 |
| Q5 | GGUF 二进制解析 | `GgufParser.kt` / `GgufParserTest.kt` | Day 6 |
| Q6 | JNI 协议与返回值布局 | `llama_jni.cpp` / `LlamaBenchmark.kt` | Day 7 |

### Day 1｜环境：构建链条上每一环管什么

- **主概念**：JDK 编译代码 → Gradle 编排任务 → AGP 把 Android 规则注入 Gradle → SDK 提供平台与工具 → NDK/CMake 编译 C++。五者缺一，报错完全不同。
- **30 分钟讲透**：读 `build.gradle.kts`（根，只有插件声明）、`app/build.gradle.kts:6-33`（`compileSdk 34`、`ndkVersion`、`abiFilters arm64-v8a`、CMake 路径）、`gradle/wrapper/gradle-wrapper.properties`（Gradle 8.7 + 华为云镜像）、`gradle.properties:5-6`（`android.overridePathCheck=true` 是中文路径的临时解药）。
- **90 分钟练习**：
  1. 装齐版本，`gradlew.bat --version` 确认 Gradle 8.7 / JVM 17。
  2. 把仓库复制到 `C:\devfit-build\DeviceFit`。
  3. 用 `sdkmanager --list_installed` 抄一份已安装清单。
- **产出**：`notes/env.md`：六个版本号 + 三条安装路径 + 一条踩坑。
- **算学会**：合上电脑能说清「AGP 和 Gradle 各管什么」「`abiFilters` 为什么让 APK 只能装 64 位机」「为什么不能放在中文目录」。

### Day 2｜构建：一次 `assembleDebug` 到底做了什么

- **主概念**：Gradle 任务图。`preBuild → compileDebugKotlin → externalNativeBuildDebug（CMake+ninja 编 llama.cpp）→ packageDebug`。Kotlin 出错很快，C++ 出错很慢，所以定位顺序不同。
- **30 分钟讲透**：读 `app/build.gradle.kts:28-33`（CMake 接入口）与 `app/src/main/cpp/CMakeLists.txt:1-24`：`BUILD_SHARED_LIBS=OFF` + 关掉 tests/tools/examples/server/common/curl（见 `:10-18`），只编 CPU 后端；`add_library(devicefit_llama SHARED llama_jni.cpp)`（`:22`）说明 JNI 是唯一出口。
- **90 分钟练习**：
  1. `gradlew.bat assembleDebug --stacktrace`，首次约 9 分钟（`README.md:255`），增量约 2 分钟。
  2. 记录产物 `app/build/outputs/apk/debug/app-debug.apk` 的大小。
  3. 遇到报错，先抄完整第一段（不是最后一行），再分「Gradle 配置 / Kotlin / CMake / 链接」四类归档。
- **产出**：构建成功日志 + APK 大小 + 耗时（首次/增量各一次）。
- **算学会**：能解释「debug APK 里有什么」（dex、`.so`、资源），能说出 `libdevicefit_llama.so` 是哪一行生成的。

### Day 3｜装机：adb 是你和真机之间唯一的通道

- **主概念**：5 条命令覆盖 90% 日常：`adb devices -l` / `install -r` / `am start` / `logcat` / `am force-stop`。
- **30 分钟讲透**：读 `app/src/main/AndroidManifest.xml:11-20`（`exported="true"` 与 LAUNCHER 才允许 `am start`）；`README.md:198-202` 的安装与启动命令。
- **90 分钟练习**：
  1. 装机、启动，记录冷启动耗时。
  2. `adb logcat -s DeviceFitLlama AndroidRuntime`，另开窗口操作 App，观察日志节奏。
  3. `am force-stop` 后重启，对比「可用内存」变化（参考 `README.md:240` 的清后台复测）。
  4. 故意选一个非 `.gguf` 文件，复现错误路径（`README.md:247`），记录界面提示来自哪一行代码（`GgufParser.kt:93-95` 抛出 → `DeviceFitViewModel.kt:178-183` 捕获）。
- **产出**：装机截图 + 一段 logcat + 一次错误复现记录（含定位到的两个文件行号）。
- **算学会**：能说出「装不上 / 闪退 / 没日志」三种情况的排查顺序，能读出 `FATAL EXCEPTION` 的第一行。

### Day 4｜读码主概念：一条数据流（从系统到 UI）

> 今天两题：Q1 状态机、Q2 采集层。它们共用同一个方法：**先找入口，再找状态，最后找状态是谁写的**。

**30 分钟讲透（Kotlin 切片）**：可空类型 `?` 与 `?:`、`data class` 的 `copy()`、`enum class` 带参数（`Models.kt:50-66`）、`when` 表达式、`by mutableStateOf` + `private set`（`DeviceFitViewModel.kt:44-47`）、`object` 单例（`RecommendationEngine.kt:9`）。

**Q1｜为什么界面知道该显示「加载中」还是「结果页」？**

- 阅读路径：`MainActivity.kt:8-17` → `MainScreen.kt:60-102`（`when` 的三个分支，`:72-100`）→ `DeviceFitViewModel.kt:20`（`Phase` 四个值）、`:44-47`（`state`）、`:54-56`（`init` 里第一次 `runCheck()`）→ `:67-108`（三次整体替换 `state`）。
- 问题：
  1. 从点图标到结果页，`phase` 依次经历哪几个值？分别由哪一行写入？
  2. `MainScreen.kt:77` 的条件为什么必须同时判 `profile != null && benchmark != null && recommendation != null`？如果只留 `phase == DONE` 会怎样？
  3. 为什么 `state` 用 `by mutableStateOf` 而不是普通 `var`？
- 答案要点（先自己答，再看）：
  1. `INSPECTING`（`:68-75`）→ `BENCHMARKING`（`:78-86`，此时 profile 已有）→ `DONE`（`:94-108`）；异常走 `ERROR`（`:111-121`）。
  2. `ResultScreen` 的参数是非空类型（`MainScreen.kt:181-201`），Kotlin 编译器不允许把 `Recommendation?` 传进去——删掉判空会**编译不过**；如果硬加 `!!` 则是把编译期错误换成运行时崩溃。这是「可空类型在帮你兜底」的实例。
  3. `mutableStateOf` 是 Compose 的观察点：读它的 Composable 会被登记，写它才触发重组；普通 `var` 改了 UI 不知道。

**Q2｜采集层为什么到处 `runCatching`？**

- 阅读路径：`DeviceInspector.kt:24-57`（每段采集都 `runCatching{...}.getOrDefault(...)`，`:25-30`）→ `:71-86`（内存：`ActivityManager` 读不到时回退 `/proc/meminfo`）→ `:97-121`（CPU：`freqs` 为空时怎么退化，`:106-110`）→ `:109`（性能核判定 `>= maxFreq * 0.75`）→ `:123-128`（主频读不到返回 null）。
- 问题：
  1. 为什么每个采集项都要单独 `runCatching`，而不是一个大 try 包住？举一个「一个大 try 会出问题」的具体场景。
  2. 如果 `/sys/.../cpuinfo_max_freq` 全部读不到，`performanceCores` 变成多少？后续推荐线程数会怎样（对照 `RecommendationEngine.kt:70-77`）？
  3. 把 `:109` 的 `0.75` 改成 `0.5`，在你手机上「推理线程」建议会变吗？为什么？
- 答案要点：
  1. 单项失败要降级为默认值，其余项照常；一个大 try 会在 GPU 查询失败时把内存、CPU 结果一起丢掉，结论直接变「不建议跑」。真实场景：`queryEgl()`（`:170-252`）在部分 ROM 上会抛异常。
  2. `freqs.isEmpty()` → `usableCores.coerceAtMost(4)`；线程数取 `min(性能核数, 上限, 核数)`，主频未知时退化为「按核数保守取值」，文案会走 `RecommendationEngine.kt:85-91` 的分支。
  3. 阈值降低 → 更多小核被算作性能核 → 线程数可能从 4 升到 8 再被 `threadCap` 截到 4；**在 8 核机上通常看不出差别**，这正好说明「规则有多层约束」。

### Day 5｜读码主概念：从实测值到结论（数值口径）

> 今天两题：Q3 基准口径、Q4 规则推演。共同方法：**先找公式，再找输入，最后手算一遍**。

**30 分钟讲透**：`OPS_PER_ITERATION = 16.0`（`CpuBenchmark.kt:106`）从哪来；GFLOPS 的量纲（ops/ns 就是 GFLOPS）；阈值表（`docs/design.md:104-108`、`:144-146`）。

**Q3｜7.33 GFLOPS 是怎么算出来的？**

- 阅读路径：`CpuBenchmark.kt:16-73`（`:21` 预热、`:23-33` 标定与迭代数推导、`:55-58` 三把 `CountDownLatch`、`:62-63` GFLOPS）、`:85-103`（`workload` 的 8 条语句）。
- 问题：
  1. 一条语句 `a = a * 1.000001f + 0.500001f` 为什么算 2 次浮点操作？整个循环为什么是 16？
  2. `iterations = 1_200_000_000.0 / nsPerIteration`（`:32-33`）想控制什么？上下限 `5_000_000..150_000_000` 是为了防什么？
  3. 去掉 `AtomicReference sink`（`:18`、`:46`、`:81`）会发生什么？
  4. 用 `README.md:238` 的真实数据（8 线程、2502 ms、7.33 GFLOPS）反推每线程迭代数，允许 ±5% 误差。
- 答案要点：
  1. 一次乘 + 一次加 = 2 FLOPs；`workload` 里 4 条 `a = a*k + c` + 4 条 `a += b*k`，共 8 条 → 16 FLOPs/迭代。
  2. 让每线程跑约 1.2 秒的活：低端机太慢要设下限，旗舰机太快要设上限，保证总时长稳定在 1–2 秒。
  3. JIT 会把「结果没人用」的循环整段消除，GFLOPS 会虚高到离谱；`sink` 制造了数据依赖，让编译器不敢删。
  4. `iterations ≈ 7.33e9 × 2.502 / (16 × 8) ≈ 1.43e8`，即约 1.43 亿次/线程（README 记 143M 次）。

**Q4｜同一台手机，为什么结论是「1.5B · Q4 · 4 线程 · 2048」？**

- 阅读路径：`RecommendationEngine.kt:22-33`（规模三档）、`:53-54`（Q8 门槛）、`:70-77`（线程上限 `threadCap`）、`:93-98`（上下文阶梯）、`:106-114`（结论）、`Models.kt:57-65`（`CpuTier` 档位）。
- 问题：
  1. 用 `README.md:233` 的机型参数（5.5 GB 总内存、2.0 GB 可用、7.33 GFLOPS、8 核、arm64）逐行走一遍，写出每一步的布尔值。
  2. 哪一行决定「Q8 还是 Q4」？把 Q8 门槛从 12 GB 改成 6 GB 会推出什么结论，合理吗？
  3. `threadCap` 的 `else -> 4`（`:73`）改成 `3`，你手机的建议线程会变吗？为什么「线程不是越多越好」（`docs/design.md:129`）？
- 答案要点：
  1. `canRun3B = 5.5>=7.5` 假 → `canRun15B = 5.5>=3.5 && 2.0>=1.0 && 7.33>=1.0` 真 → 1.5B；`q8Allowed = 5.5>=12` 假 → Q4；`total>=3.5` 且非 0.5B → `threadCap=4`，`threads=min(8,4,8)=4`；`total>=6.0` 假、`>=3.5` 真 → 2048；结论 `RUNNABLE`（`:107-114`）。
  2. `:53` 的 `q8Allowed`。改成 6 GB 后这台机会推 Q8，但 1.5B Q8 权重约 1.75 GB，可用只剩 2.0 GB，余量 0.25 GB，极易被系统回收——所以门槛必须留安全垫。
  3. 会变成 3；但 `min()` 三层约束意味着「性能核数够、内存也够」时才会真用满上限。线程增多的代价是同步点等待 + 抢占系统线程。

### Day 6｜读码主概念：二进制格式靠「约定 + 指针」读出来

**30 分钟讲透**：GGUF 头布局（`GgufParser.kt:8-16` 的注释就是规范）；小端读取（`:194-237`）；「只读头不读权重」的意义（`docs/design.md:171-185`）。

**Q5｜一个 500 MB 的模型文件，为什么解析只要几十毫秒？**

- 阅读路径：`GgufParser.kt:89-116`（magic/version/计数校验、KV 循环）、`:111`（数组整体跳过）、`:118-145`（张量目录循环）、`:133-143`（按 block 布局换算字节）、`:147-160`（架构/层数/头数/量化标签优先级）、`:253-284`（`skipArray` 与 `skipExactly`）。
- 问题：
  1. 词表（`tokenizer.ggml.tokens`，几万个字符串）为什么只 `skip` 不读？如果读了，在 3 GB 手机上会发生什么？
  2. `:139-141` 的两行在算什么？用单测数据验证：`[2048, 1000]` 的 Q4_K 张量应得多少字节（对照 `GgufParserTest.kt:23`）。
  3. `quantLabel` 为什么优先用 `general.file_type`（`:156-160`）？`README.md:256` 里「文件名 Q4_K_M、元数据 Q5_K_M」说明了什么？
  4. 为什么「参数量」和「权重体积」是两件事（`:132` 与 `:139-143`）？
- 答案要点：
  1. 词表对「算参数量/权重体积」没贡献，读进来只是占内存；每 token 一个 `ByteArray` + `String`，几万次分配会直接把低端机推到 OOM 边缘。
  2. 元素数 = `2048×1000 = 2,048,000`；按 256 一块 → 8000 块；每块 144 字节 → `8000×144 = 1,152,000` 字节，与单测断言一致（有余数时再按比例补，见 `:139-141`）。
  3. `file_type` 是量化工具写下的「整体声明」，比「最大张量类型」更可信；文件名是人工命名，会写错，所以以元数据为准。
  4. 参数量是元素个数总和；权重体积是「按每种量化的块布局压缩后」的字节数，两者差一个 bit/参数 的系数。

### Day 7｜读码主概念：跨语言边界（JNI）+ 周复盘

**30 分钟讲透**：JNI 名字编码规则（`Java_包名_类名_方法名`）；`jobject thiz` 对应 Kotlin `object` 单例；`jdoubleArray` 是「手工序列化的结构体」；C++ 抛 `java/io/IOException` 能被 Kotlin `catch`（`llama_jni.cpp:24-29`）。

**Q6｜Kotlin 的 `DoubleArray` 和 C++ 的 `jdoubleArray` 怎么对上？**

- 阅读路径：`LlamaBenchmark.kt:135-137`（`loadLibrary`）、`:139-153`（两个 `external` 声明）、`:155-191`（解包与校验）；`llama_jni.cpp:67-70`（签名）、`:79-82`（参数夹取）、`:87`（`n_gpu_layers = 0`）、`:130-188`（每轮建 ctx → prefill → 解码）、`:193-196`（全轮失败）、`:198-214`（返回布局）。
- 问题：
  1. C++ 函数名 `Java_com_devicefit_app_LlamaBenchmark_nativeBenchmark` 是怎么从 Kotlin 代码推出来的？把包名改成 `com.demo.app` 会怎样？
  2. 返回值布局 `[loadMs, n_rounds, r1_pp, r1_tg, r1_ttft, ...]` 与 Kotlin 的 `expected = 2 + n * 3`（`LlamaBenchmark.kt:168`）如何对应？如果 C++ 多返回一个字段，Kotlin 会立刻发现吗？
  3. 首 token 延迟为什么等于「整段 prompt 的 prefill 时间」（`llama_jni.cpp:146-150`）？生成阶段（`:164-171`）为什么每次都只 `decode` 1 个 token？
  4. 如果 3 轮都建不出 `llama_context`（`:139-143`），Kotlin 侧看到的异常文案是什么？从哪一行来？
- 答案要点：
  1. 包名 + 类名/对象名 + 方法名，用 `_` 连接；包名变了函数名必须同步改，否则运行时 `UnsatisfiedLinkError`（`loadLibrary` 成功、调用时才炸）。
  2. 前 2 个是标量，之后每轮 3 个；长度校验在 `:163`、`:169`。C++ 多返回字段不会报错，只会被忽略或错位——**协议靠人守，编译器管不了**，所以要写长度校验。
  3. TTFT = 第一次 `llama_decode(整段 prompt)` 的耗时；生成阶段是自回归，每步只能算 1 个新 token（因此 TG 远低于 PP）。
  4. `IOException("所有轮次都失败（内存不足或上下文不兼容）")`，来自 `:194`；Kotlin 在 `LlamaBenchmark.kt:156-162` 拿不到结果数组时抛自己的文案。

**Day 7 后半（60 分钟）周复盘**

1. 闭卷重做 6 题（只看题面），对照答案要点自评，≤4 题正确就把错题补进 `mistakes.md`。
2. 画一张数据流图：`MainActivity → DeviceFitApp → ViewModel.state → DeviceInspector/CpuBenchmark/GgufParser/LlamaBenchmark → RecommendationEngine → ResultScreen`，每根箭头上写「传的是什么类型」。
3. 5 分钟口述录音：「这个 App 从打开到出结论发生了什么」。
4. 建学习分支 `learn/w1`，把笔记提交（不要提交 `build/`，看 `.gitignore`）。

### 第一周验收标准（逐条打勾）

- [ ] `gradlew.bat assembleDebug` 成功，能说出 APK 路径与大小
- [ ] `adb install -r` 返回 `Success`，`am start` 能进结果页
- [ ] 能独立抓 logcat 并定位一次错误路径（写出两个文件行号）
- [ ] 6 题闭卷 ≥5 题正确
- [ ] 数据流图完成，每个类型标注正确
- [ ] 5 分钟口述不看稿，能讲清「状态机 + 采集 + 基准 + 规则」四段
- [ ] `mistakes.md` ≥6 条，且每条都有分类
- [ ] 第一个 commit（学习笔记）已提交

**没达标怎么办**：`assembleDebug` 没过，Day4–7 全部暂停，先把报错原文发我，按「Gradle 配置 / Kotlin / CMake / 链接」分类逐个拆；构建是后面三周的地基，不能带着问题往前走。

---

## 4. 第二周：改一小块（Day 8–14）

**周目标**：从「读懂」跨到「敢改」，并且改完能自己验证。只改 UI 状态、纯函数和测试，不碰 native。
**边界**：所有改动都在 `learn/w2` 分支；每天结束前 `git diff` 自查一遍，不许留着没提交的实验代码。

### Day 8｜Compose 重组：读 state 的函数会被重新执行

- **30 分钟讲透**：`DeviceFitApp`（`MainScreen.kt:60-102`）里 `val state = viewModel.state`（`:62`）是唯一数据源；`ResultScreen`（`:181-460`）参数全是值，本身无状态；`Panel`（`:1120-1132`）、`MetricRow`（`:1134-1178`）是无状态小组件。
- **90 分钟练习**：在 `ResultScreen` 函数体第一行加 `android.util.Log.d("Recompose", "ResultScreen")`；跑起来，依次触发「重新体检」「选模型」「跑分」，记录每次日志打印次数与触发源；解释为什么加载中（`LoadingScreen`）不会打印这条。
- **产出**：logcat 片段 + 10 行说明（谁写 state → 谁被重组 → 重组范围多大）。
- **算学会**：能回答「为什么 state 放 ViewModel 而不是 Composable 里」「为什么要把 `ResultScreen` 拆成很多小组件」。

### Day 9｜把「正在发生的事」映射成 UI 状态

- **30 分钟讲透**：`UiState` 里的 `copying / copyProgress / benchRunning / longRunning`（`DeviceFitViewModel.kt:22-40`）；`BenchmarkSection` 的 `ready`（`MainScreen.kt:705`）、`when` 分支（`:708-819`）、运行条（`:822-838`）、按钮文案（`:851-869`）。
- **90 分钟练习**：给长序列按钮补一句耗时提示（参考 `LongRunSection` 的 `:961-969` 已有文案，把提示提前到按钮上方），或把跑分按钮的 `copying` 状态文案改得更明确。**只改 UI，不改逻辑**。
- **产出**：1 个 commit + 前后截图。
- **算学会**：能指出「哪一行决定按钮能不能点」，并解释 `enabled = ready && !running` 两个条件各自防的是什么（防无模型、防重复点击）。

### Day 10｜协程：可取消、能换线程的顺序代码

- **30 分钟讲透**：`viewModelScope.launch`（`DeviceFitViewModel.kt:67、131、194、254`）、`withContext(Dispatchers.IO/Default)`（`:151、158、197、199`）、`CancellationException` 必须重新抛（`:109-110、176-177、233-234、293-294`）、`checkJob?.cancel()`（`:58-61`）。
- **90 分钟练习**：
  1. 在 `inspect()` 前后、`CpuBenchmark().run(...)` 前后各打一条 `Thread.currentThread().name`。
  2. 跑分进行中再点「重新体检」，观察 `benchJob?.cancel()`（`:60`）的效果与 UI 状态。
  3. 填一张时序表：主线程 / Default / IO 各发生了什么。
- **产出**：时序表 + 结论（为什么 IO 与 Default 要分开）。
- **算学会**：能说清「取消是协作式的」「`catch (Throwable)` 里为什么必须先 `catch (CancellationException) { throw it }`」（不重新抛会把取消吞掉，协程变成永不结束）。

### Day 11｜规则引擎是可测试的纯函数

- **30 分钟讲透**：`RecommendationEngine.evaluate`（`:22-185`）输入输出都是数据、无副作用；`threadsFor`（`:199-206`）、`maxContext`（`:212-221`）为什么单独抽出来（UI 也要用，`MainScreen.kt:648、661`）。
- **90 分钟练习**：
  1. 在 `bottlenecks`（`:135-171`）里新增一个条件：`context <= 1024` 时提示「上下文偏小，长文会截断」。
  2. 同步在 `docs/design.md` §4.6 的瓶颈清单里加一行（团队规范：阈值/规则变更必须同步文档）。
  3. 改 `:73` 的 `else -> 4` 为 `3`，装上看建议线程变化，写 5 行「为什么不该这么改」，然后回滚。
- **产出**：1 个 commit（瓶颈项 + 文档）+ 一份回滚记录。
- **算学会**：能解释「为什么改规则要先想清楚阈值表」，并养成「代码 + 文档一起改」的习惯。

### Day 12｜单测：给纯函数上保险

- **30 分钟讲透**：`GgufParserTest.kt:14-34`（断言结构）、`:47-81`（手工造字节）；`app/build.gradle.kts:83` 的 junit 依赖；为什么 `DeviceInspector` 难单测（依赖 Android 框架与真实文件系统）。
- **90 分钟练习**：新建 `RecommendationEngineTest`，构造三个 `DeviceProfile` + `CpuBenchmarkResult`：
  1. 2 GB 内存 / 0.5 GFLOPS / 32 位 → `NOT_RECOMMENDED`；
  2. 5.5 GB / 2.0 GB 可用 / 7.33 GFLOPS / 8 核且性能核 8 个 → `RUNNABLE`，items 依次为 `1.5B`、`Q4`、`4 线程`、`2048 上下文`；
  3. 8 GB / 2.2 GB 可用 / 3.2 GFLOPS → 规模 `1.5B`（验证 `3B` 的三重门槛少一条就不成立）。
  跑 `gradlew.bat testDebugUnitTest`。
- **产出**：1 个测试类，3 个用例通过；截图测试报告。
- **算学会**：能解释「为什么这三组数据能覆盖主要分支」，能说出 `assertEquals` 与 `assertTrue` 的使用边界。

### Day 13｜Git：给未来的自己留证据

- **30 分钟讲透**：读一次真实提交 `git show fbaef64 --stat`；分支/提交/回滚三件套；`.gitignore` 为什么忽略 `build/`。
- **90 分钟练习**：
  1. `git switch -c learn/w2`（若已在分支则跳过），把 Day 8–12 的改动按「一天一个 commit」整理，commit message 写「改了什么 + 为什么」。
  2. 写 1 篇 PR 描述：背景 / 改动 / 验证方式 / 风险。
  3. 用 `git diff learn/w2~3..learn/w2~2` 逐行 review 自己三天前的代码，找出 1 个可以更好的地方。
- **产出**：≥5 个 commit + 1 篇 PR 描述。
- **算学会**：不看教程完成「建分支 → 改 → 提交 → 看 diff → 回滚」。

### Day 14｜CI：自动化的「别人的电脑」

- **30 分钟讲透**：workflow 的 `on / jobs / steps / runs-on`；为什么 CI 先跑 `testDebugUnitTest`（纯 JVM，不需要真机和 NDK），而 `assembleDebug` 依赖 native 工具链、更容易红。
- **90 分钟练习**：在自己 fork 里加 `.github/workflows/android.yml`：`actions/setup-java@v4`（17）+ `./gradlew testDebugUnitTest`；先让它绿；再故意把一个断言写错，看红色 X 与失败日志；修复后再绿。
- **产出**：1 个 workflow + 「红 → 绿」两次运行截图。
- **算学会**：能解释「CI 绿 ≠ 真机能跑」，能说出哪些测试适合放 CI、哪些必须真机。

### 第二周验收标准

- [ ] 5 个 commit，每个都能说清「改了什么、为什么、怎么验证」
- [ ] `RecommendationEngineTest` 3 个用例通过
- [ ] 规则改动同步了 `docs/design.md`
- [ ] CI 跑通过一次，也见过一次失败并修复
- [ ] 能口述「重组是什么」「协程取消为什么必须重新抛」
- [ ] `mistakes.md` 累计 ≥10 条，按三类归档

---

## 5. 第三周：端侧推理线（Day 15–21）

**周目标**：把「`.gguf` 文件 → 内存估算 → JNI → llama.cpp → token/s」这条链讲通，并完成 1 次**跨层小改**。
**边界**：不改 `app/src/main/cpp/llama.cpp/` 里的第三方代码（团队规范）；只改 `llama_jni.cpp` 与 Kotlin 层。

### Day 15｜二进制格式：用测试驱动阅读

- **30 分钟讲透**：GGUF 头三段（元数据 KV / 张量目录 / 数据区），以及「只读头」的工程意义（`docs/design.md:171-185`）。
- **90 分钟练习**：给 `GgufParserTest` 增加 2 个用例：①Q8_0 张量（32 元素/34 字节）；②未知张量类型（如 99）→ 期望 `hasTensorStats == false` 且权重按 `elements * 2` 估算（`GgufParser.kt:133-136`）。跑测试。
- **产出**：2 个新用例 + 一张「字段 ← 元数据 key」来源表。
- **算学会**：能默写头布局，能解释 `LeReader.u32/u64` 为什么用位运算拼字节。

### Day 16｜量化：用更少的 bit 表示同样的权重

- **30 分钟讲透**：`blockLayout`（`GgufParser.kt:38-68`）的「块内元素数 / 每块字节数」；Q4_K = 256 元素 / 144 字节 ≈ 4.5 bit/权重；`docs/design.md:94-98` 的近似表只是量级。
- **90 分钟练习**：手算三组：①单测的 `[2048,1000]` Q4_K → 1,152,000 B；②1.5B 全 Q4_K → `1.5e9/256×144 = 843,750,000 B ≈ 804.6 MiB`，与 `README.md:246` 的 805 MB 吻合（说明该文件基本全是 Q4_K）；③0.63B 的 Q5_K_M → `630e6/256×176 ≈ 413 MiB`，而 `README.md:256` 实测 463 MB，差约 12%，用「`Q5_K_M` 是混合精度、部分张量是 Q6_K/F16」解释。
- **产出**：一页手算稿（公式 + 数字 + 差异解释）。
- **算学会**：能解释「参数量 × bit ÷ 8 ≈ 体积」，能区分 MB（十进制）与 MiB（二进制），能说清 `Q4_K_M` 的 `M`（medium，混合精度）意味着什么。

### Day 17｜JNI：一次跨语言调用 + 手工序列化

- **30 分钟讲透**：名字编码、`jobject thiz`、`jdoubleArray` 协议、`throw_io`（`llama_jni.cpp:24-29`）。
- **90 分钟练习**：做一张「协议表」：字段序号 / C++ 写入行 / Kotlin 读取行 / 校验行；再列出 5 条错误路径（模型加载失败 `:92-97`、分词失败 `:111-116`、prefill 失败 `:151-155`、全轮失败 `:193-196`、Kotlin 侧长度不足 `LlamaBenchmark.kt:169-171`）。
- **产出**：协议表 + 错误路径清单。
- **算学会**：能解释「为什么 C++ 抛的 `IOException` 能被 Kotlin 的 `catch (error: Throwable)` 接住」。

### Day 18｜llama.cpp 的 5 个参数

- **30 分钟讲透**：`n_ctx` / `n_batch` / `n_ubatch` / `n_threads` / `n_gpu_layers`（`llama_jni.cpp:131-137`、`:87`）；prefill 与 decode 的区别（`docs/design.md:241-265`）。
- **90 分钟练习**：做「参数 → 现象 → 代价」表，至少 6 行；回答：为什么 `n_ctx = 512` 就够 128+32（`:132`）；为什么 `n_gpu_layers = 0` 是产品决策而不是技术限制（`README.md:105-113`）。
- **产出**：参数表。
- **算学会**：能解释「为什么 TG 明显低于 PP」（batch 前向 vs 单 token 自回归，实测约 PP 的 40%）。

### Day 19｜日志：native 层唯一的开口

- **30 分钟讲透**：`LOGI/LOGE`（`:13-15`）、每轮日志（`:183-184`）、`adb logcat -s DeviceFitLlama`。
- **90 分钟练习**：在轮循环前加一条 `LOGI("ctx=%d batch=%d threads=%d tokens=%d", ...)`；增量重编（约 2 分钟）→ 装机 → 跑分 → 抓日志。
- **产出**：1 个 commit（仅日志）+ 日志截图。
- **算学会**：独立完成「改 C++ → 重编 → 装机 → 抓日志」闭环，不用问人。

### Day 20｜协议驱动 UI（本周最重要的一次跨层改动）

- **30 分钟讲透**：`chunk_count = 4`（`llama_jni.cpp:318`）→ `chunk_bounds`（`:319-325`）→ 返回数组（`:375-393`）→ Kotlin `chunkTps`（`LlamaBenchmark.kt:217-220`）→ UI 用 `chunkTps.size` 渲染（`MainScreen.kt:909-926`），**没有任何一处硬编码 4**。
- **90 分钟练习**：
  1. 只把 `:318` 的 `4` 改成 `6`，重编装机，跑长序列，确认界面自动显示「6 段」。
  2. 解释为什么 RSS 采样点数是「段数 + 1」（`:298` 先采一次，`:353` 每段结束采一次）。
  3. 想清楚：如果改的是 Kotlin 侧的 `LONG_GEN_TOKENS`（`LlamaBenchmark.kt:133`）而不是段数，界面会怎样变？
- **产出**：1 个 commit（4→6，可保留可回滚）+ 前后截图。
- **算学会**：能说清「为什么改 native 常量不用改 Kotlin/UI」——数组自带长度，UI 由数据驱动。

### Day 21｜数据要能解释，不能只报数

- **30 分钟讲透**：误差来源（`docs/design.md:296-303`）；`tgDropPct`（`LlamaBenchmark.kt:44-50`）、`rssDeltaMb`（`:52-55`）、`chunkDropPct`（`:97-103`）。
- **90 分钟练习**：自己手机跑 3 次短跑分 + 2 次长序列，填一张表（TG 均值 / 波动 / 首末降幅 / RSS 增量 / 温度是否可用），写 5 条结论，其中必须有一句「这次数据不可信，因为……」。
- **产出**：1 页数据报告（表 + 结论）。
- **算学会**：能区分「测量误差」与「真实降频」，能解释为什么绝对值不能跨设备比较（`docs/design.md:298-303`）。

### 第三周验收标准

- [ ] 能默写 GGUF 头布局与 KV cache 公式（`2 × 层数 × KV头数 × head_dim × 2B`）
- [ ] 协议表完整，5 条错误路径都能指到行号
- [ ] 完成 4→6 跨层改动并验证 UI 自动适配
- [ ] 数据报告有 3 次重复测量与 1 条「不可信」判断
- [ ] 5 分钟口述「从 .gguf 到 token/s」不看稿

---

## 6. 第四周：AI-Native 应用线 + 作品集（Day 22–28）

**周目标**：补齐岗位的另一半（FastAPI / RAG / 工具调用），并把它做成可讲的作品。
**边界**：**不要往 DeviceFit 里加网络代码**（该项目定位是「纯离线、无网络」，见团队规范）。所有练习放在仓库外的新目录 `ai-native-lab/`，DeviceFit 只作为数据与语料来源。

### Day 22｜HTTP + FastAPI + Pydantic：最小可运行

- **30 分钟讲透**：HTTP 方法/状态码；FastAPI 的「函数签名即接口文档」；Pydantic 模型做入参校验（校验失败自动 422）。
- **90 分钟练习**：在 `ai-native-lab/` 建服务：
  - `GET /health` → `{"ok": true}`
  - `POST /inspect` → 入参 `DeviceProfileIn`（total_ram_gb、avail_ram_gb、gflops、is_64bit），返回 `RecommendationOut`（verdict、scale、quant、threads、context）
  - 规则直接用 DeviceFit 的阈值表（`RecommendationEngine.kt:22-114`）翻译成 Python。
- **产出**：`uvicorn` 起服务，`curl` 两个接口都通；故意传 `gflops: "abc"` 看 422。
- **算学会**：能解释「为什么校验放 Pydantic 而不是 if/else」，能说出 200/422/500 的分工。

### Day 23｜SSE：为什么大模型对话必须流式

- **30 分钟讲透**：`text/event-stream` 分块协议；TTFT 与「首字体验」；`StreamingResponse` 的生命周期。
- **90 分钟练习**：加 `GET /chat/stream`，每 200 ms 推一段 `data: {...}\n\n`，共 10 段；用 `curl -N` 观察逐段到达；再写一个 5 行的 Python 客户端把段拼起来打印。
- **产出**：一段 `curl -N` 的实时输出录屏/文本 + 客户端脚本。
- **算学会**：能解释「流式不改变总耗时，只改变感知」，能说出 SSE 与 WebSocket 的取舍。

### Day 24｜RAG 最小闭环：检索 + 引用

- **30 分钟讲透**：切块（chunk）→ 检索（召回）→ 拼上下文 → 生成 → 引用出处；为什么「引用」比「答案」更重要。
- **90 分钟练习**：把 `docs/design.md` 按 `###` 切块（超过 500 字再按段落二次切），每块带章节号与行号范围；实现纯 Python 关键词/BM25 检索（不引入向量库），`GET /search?q=...` 返回 top3 块 + 出处；把 top3 拼进模板输出「答案 + 出处」。
- **产出**：3 个查询的检索结果截图，其中「上下文上限怎么算」必须命中 §5.3 并带出公式。
- **算学会**：能解释「为什么 RAG 的效果一半取决于切块」，能说出向量检索与关键词检索各自的失效场景。

### Day 25｜工具调用：把「模型」接到「能力」上

- **30 分钟讲透**：tool schema（name / description / parameters）；模型只输出「要调什么」，执行永远在服务端；参数校验与幂等。
- **90 分钟练习**：定义 3 个工具并实现 dispatcher：`get_device_profile()`、`compute_max_context(weight_gb, layers, kv_heads, head_dim, avail_gb)`、`explain_verdict(code)`；用固定 JSON 模拟一次 `tool_call` 走完「解析 → 校验 → 执行 → 回填」。
- **产出**：3 个工具的调用记录 + 1 次非法参数被拒的日志。
- **算学会**：能解释「为什么工具调用比让模型自由生成可靠」，能说出 description 写不好会怎样。

### Day 26｜联调：把 DeviceFit 的数据变成一段结论

- **30 分钟讲透**：模板生成 vs 模型生成；把 `llm_client.py` 抽成一个函数，将来换真模型只改这一处。
- **90 分钟练习**：用 Day 21 的数据报告（手抄成 JSON）作为输入，`python report.py data.json` 输出 200 字结论：结论标签 + 三条依据 + 两条风险；输出结构固定，便于以后接前端。
- **产出**：1 条命令出报告 + 输出样例。
- **算学会**：能指出「哪一行将来要换成真实模型调用」，并解释为什么现在不接。

### Day 27｜Vibe Coding：规格 → 生成 → review → 验证

- **30 分钟讲透**：Vibe Coding 的边界——可以让 AI 写实现，但**规格、验收、review 必须自己做**；三类常见失败（幻觉 API、过度设计、悄悄改需求）。
- **90 分钟练习**：给 AI 一个任务（在 lab 里加 `GET /metrics` 统计调用次数），流程固定：先写 5 行规格与验收标准 → AI 生成 → 逐行 review（标出你不懂的每一行并追问）→ 跑测试 → 提交 PR。
- **产出**：1 个 PR + 3 条「AI 错在哪/我没看懂哪」的记录。
- **算学会**：能说出「哪类任务适合交给 AI」（样板代码、测试、文档），「哪类必须自己写」（数据口径、边界条件、协议）。

### Day 28｜作品集与讲述

- **30 分钟讲透**：面试官只关心四件事——问题真不真、方案能不能讲、证据硬不硬、边界清不清。
- **90 分钟练习**：
  1. 写 `README`（问题 / 方案 / 证据 / 局限），证据只用真实截图与数字。
  2. 画一张 5 层架构图（采集 / 基准 / 解析 / 规则 / 展示 + native）。
  3. 写并录 2 分钟讲稿：`DeviceFit 解决什么问题 → 怎么测 → 结论怎么来 → 最难的点（JNI/协议/口径）→ 哪里还不完善`。
  4. 闭卷口述 W1 的 6 道题。
- **产出**：README + 架构图 + 2 分钟录音 + 下月计划（1 页）。
- **算学会**：不看稿讲满 2 分钟；能回答「你独立做了什么」「最难的 bug 怎么定位」「如果重做会改什么」。

### 第四周验收标准

- [ ] lab 服务 3 个接口可跑（`/health`、`/inspect`、`/search`）+ SSE 1 个
- [ ] RAG 问答能带出处，且至少 1 次检索失败被你自己发现并解释
- [ ] 工具调用 3 个，非法参数被拒
- [ ] 2 分钟讲述录音完成，6 题口述 ≥5 题清楚
- [ ] 下月计划写出「补什么、怎么验证」

---

## 7. 每周复盘（30 分钟，固定四问）

1. 哪些概念能**不看资料复述**？（能复述的才叫学会）
2. 哪些题这周又错了第二次？（同一错题出现两次 = 前置知识没补，回去补那一块）
3. 哪个错题属于「调试不会」？（这类最值钱，单独整理成排查清单）
4. 下周要**砍掉**什么？（宁可少而透；砍掉的写进「以后再说」）

---

## 8. 每日 5 分钟记录模板

```markdown
## 2026-MM-DD  Day N
- 主概念：
- 我改/写了什么（文件:行）：
- 验证方式与结果（截图/日志/测试名）：
- 卡住的地方：
- 错题分类：概念没懂 / 语法不熟 / 调试不会
- 明天第一件事：
```

**错题本 `mistakes.md` 每条至少包含**：题面 → 我当时的答案 → 正确理解（带文件行号）→ 分类 → 一周后重做题号。

---

## 9. 总验收表（四周结束后自评）

| 能力 | 及格线（实习入场） | 自评 |
| --- | --- | --- |
| 构建与装机 | 能独立从零构建、装机、抓日志定位一次错误 | ☐ |
| Kotlin 阅读 | 能读懂 `DeviceFitViewModel` 全文，指出 3 个可空类型的必要性 | ☐ |
| Compose | 能解释重组触发条件，能改一个 UI 状态并验证 | ☐ |
| 协程 | 能解释 `viewModelScope` / `withContext` / 取消三件事 | ☐ |
| 测试与 Git | 能写纯函数单测、提 PR、让 CI 变绿 | ☐ |
| 端侧推理 | 能讲清 GGUF 头、量化体积、KV 公式、JNI 协议、PP/TG 差异 | ☐ |
| AI 应用层 | 能写最小 FastAPI + SSE + RAG + 工具调用 | ☐ |
| 表达 | 2 分钟讲清项目，不夸大、不伪造数据 | ☐ |

任何一项没打勾：不要进入下一周的新内容，用周末半天补这一项——四周方案是路线，不是打卡表。

---

## 10. 风险与取舍（提前说清）

1. **一个月达不到「独立开发完整功能」**。目标是「读懂 + 改一小块 + 讲清楚」，这是实习面试的诚实水位；过度承诺会在面试第一轮被问穿。
2. **iOS 只做概念了解**。第 4 周花 30 分钟搞清「同一套端侧推理在 iOS 上对应 Core ML / Metal」，其余时间投 Android。
3. **不碰 Vulkan / NPU / 模型下载 / 后端服务**。这些都在 DeviceFit 的明确非目标里（`README.md:115-119`），碰了就没有可比对的验收标准。
4. **旧手机可能跑不动跑分**。降级方案见 §2；跑分失败也要写进记录——「知道为什么失败」本身就是端侧工程能力。
5. **每天 2 小时是硬上限**。某天只完成 30 分钟概念也算进度，但要在记录里写「明天补哪一步」，不能一块概念拖三天。

---

## 11. 和团队其他角色的衔接

- **安卓客户端工程师**：W1–W2 的阅读题与 UI 改动找他 review；提问时附「文件:行号 + 我的理解 + 卡在哪一步」，不要只发报错截图。
- **端侧推理工程师**：W3 的协议表、参数表、数据报告请他挑错；重点问「我的口径哪里不对」，而不是「这段代码什么意思」。
- **大模型应用工程师**：W4 的 RAG 切块与工具 schema 请他评审；重点问「检索失败时你会怎么定位」。
- **职业规划教练**：第 2 周与第 4 周各同步一次进度，用本方案的验收表当证据，不用自我评价。

**每周固定产出（也是给团队的同步物）**：1 份周记录（做了什么 / 证据 / 卡点 / 下周计划）+ 1 个可展示的 commit 或截图。
