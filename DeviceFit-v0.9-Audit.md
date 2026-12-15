# DeviceFit v0.9 只读审计报告

- 审计对象：`https://github.com/vSquaredCoconut/DeviceFit.git`（团队关联仓库 DeviceFit）
- 审计范围：远端全部分支与标签的检索 + 代码只读审计
- 审计人：安卓客户端工程师（Team Agent `agv2_67bd08ed...`）
- 审计日期：2026-12-15
- 代码状态：**未修改任何文件**（`git status --porcelain` 输出为空），仓库停在本地分支 `trae/agent-2a62778e7aa8c41a`，非 detached HEAD

---

## 0. 结论先行

**在远端仓库里找不到 v0.9。**

| 检索项 | 结果 |
| --- | --- |
| 远端分支（`refs/heads`） | 5 条：`main`、`trae/agent-03635ca6cac8b948`、`trae/agent-107f10fd1ade44f3`、`trae/agent-aac911c06d689df7`、`trae/agent-fb8103cfae483335`；**没有** `v0.9` / `0.9` / `release/0.9` |
| 远端标签（`refs/tags`） | **0 条**（`git ls-remote --tags origin` 返回 0 行） |
| GitHub Releases / Tags 订阅源 | `releases.atom`、`tags.atom` 均无任何条目（只有 feed 标题） |
| `main` 全部提交历史 | 10 条，版本 `0.1.0 → 0.8.0`，最后一条是 v0.8 的文档收尾 |
| 三个未合并的 `trae/agent-*` 分支 | 版本号仍是 `versionCode 8 / 0.8.0`，差异全是文档、构建脚本和图片，**没有一行业务代码** |
| README / design.md | 明确写着「v0.8 … 项目路线图至此收尾」「至此 v0.1–v0.8 路线图全部完成」，全文没有 v0.9 的计划条目 |

因此：

1. **本次审计的实际基线是 `main@fbaef64`（v0.8.0），不是 v0.9。** 下文第 5 章的六维问题清单描述的这份代码；等 v0.9 定位后，只需重算 diff 并复跑构建即可增量更新，不需要重做整套分析。
2. 构建与单测**没有执行成功**——不是"通过"，是当前沙箱缺 JDK 17 / Android SDK / NDK，属于未验证（第 4 章给了证据和可直接复制的命令）。
3. 请提供 v0.9 的确切位置（分支名 / 标签名 / commit SHA / 或另一个远端 URL），我按同一口径重跑一遍。

---

## 1. 检索过程与原始证据

### 1.1 远端引用列表（权威来源：`git ls-remote`）

```
$ git ls-remote --heads --tags origin
fbaef64f5c98ccd3e250d30cadf4f4240eb74f72	refs/heads/main
44085a95beba3eacf8e47506cd81a0a742862303	refs/heads/trae/agent-03635ca6cac8b948
6f1b096ac51ffe6ef0f5c76df3f5adb42d6fb092	refs/heads/trae/agent-107f10fd1ade44f3
38eeb9b3f05dd3f4a78b208de903021e7cf2b25f	refs/heads/trae/agent-aac911c06d689df7
fbaef64f5c98ccd3e250d30cadf4f4240eb74f72	refs/heads/trae/agent-fb8103cfae483335

$ git ls-remote --tags origin | wc -l
0
```

注：`origin/HEAD -> origin/main`。`trae/agent-fb8103cfae483335` 与 `main` 指向**同一个 commit**（fbaef64），不是独立改动。

### 1.2 GitHub Releases / Tags 订阅源（交叉验证，绕开 API 限流）

```
$ curl -sL https://github.com/vSquaredCoconut/DeviceFit/tags.atom | grep "<title>"
  <title>Tags from DeviceFit</title>          # 只有 feed 标题，无 tag 条目

$ curl -sL https://github.com/vSquaredCoconut/DeviceFit/releases.atom | grep "<title>"
  <title>Release notes from DeviceFit</title> # 只有 feed 标题，无 release 条目
```

（顺带说明：`api.github.com` 在当前出口 IP 上已被限流，所以改用 `ls-remote` 与 atom feed 作为权威证据，结论一致。）

### 1.3 提交历史与版本号演变

```
$ git log origin/main --oneline
fbaef64 docs: v0.8 GPU/Vulkan 后端评估结论（不启用），路线图收尾
857206e feat: v0.7 本机历史跑分持久化与建议回填
8306580 feat: v0.6 报告图片导出与分享
604153e feat: v0.5 长序列压力测试与内存走势
4b8feb6 feat: v0.4 多轮跑分与内存温度采样
2daf381 feat: v0.3 内置 llama.cpp CPU 真机跑分
f1e889e feat: v0.2 支持 GGUF 头解析与精确 KV 估算
222f4ac docs: 补充清后台复测数据
d9abcda docs: 补充 OPPO PHJ110 真机验证记录与结果页截图
639304d feat: 初始化 DeviceFit 端侧大模型设备体检 v0.1
```

逐 commit 的 `versionName`：

| commit | versionName | 提交 |
| --- | --- | --- |
| 639304d | 0.1.0 | 初始化 v0.1 |
| d9abcda | 0.1.0 | 真机验证记录 |
| 222f4ac | 0.1.0 | 清后台复测数据 |
| f1e889e | 0.2.0 | GGUF 解析 |
| 2daf381 | 0.3.0 | llama.cpp 真机跑分 |
| 4b8feb6 | 0.4.0 | 多轮 + 内存温度采样 |
| 604153e | 0.5.0 | 长序列压测 |
| 8306580 | 0.6.0 | 报告图片导出 |
| 857206e | 0.7.0 | 历史跑分 + 建议回填 |
| fbaef64 | 0.8.0 | v0.8 文档收尾 |

**历史里从未出现过 0.9.x。** 也没有"删掉过 v0.9 分支"的痕迹可查（远端 reflog 不可见，但 tag/release/artifact 全空）。

### 1.4 三个未合并分支的内容核对

| 分支 | 领先 main | 与 fbaef64 的 diff | 版本号 | 内容性质 |
| --- | --- | --- | --- | --- |
| `trae/agent-03635ca6cac8b948` | 3 commit | 3 files, +2229 / -0 | 0.8.0 | `DeviceFit-Setup.ps1`、`DeviceFit-Week1-Plan.md`、`DeviceFit-Week1-Plan-D.md`（环境脚本 + 周计划文档） |
| `trae/agent-107f10fd1ade44f3` | 2 commit | 1 file, +439 / -0 | 0.8.0 | `Learning-Plan-4W.md`（四周学习计划） |
| `trae/agent-aac911c06d689df7` | 1 commit | 4 files, +0 / -0 | 0.8.0 | 4 张 jpg 截图 |

三个分支都**没有触碰 `app/src/**` 的任何 Kotlin / C++ / Gradle 文件**，所以无论把哪个当"候选 v0.9"都不成立。

### 1.5 文档自述

- `README.md`：「v0.8 … **项目路线图至此收尾**」
- `README.md` 验证章节：「至此 **v0.1–v0.8** 路线图全部完成」
- `docs/design.md` 标题：「DeviceFit 设计说明（**v0.8**）」；§10「后续路线」四条全部标注「已做 / 已评估」，没有 v0.9 条目

---

## 2. 版本号与最近提交

| 项目 | 值 | 位置 |
| --- | --- | --- |
| `versionName` | `0.8.0` | [app/build.gradle.kts](file:///workspace/DeviceFit-ejj4nbve/app/build.gradle.kts#L16) |
| `versionCode` | `8` | [app/build.gradle.kts](file:///workspace/DeviceFit-ejj4nbve/app/build.gradle.kts#L15) |
| HEAD | `fbaef64f5c98ccd3e250d30cadf4f4240eb74f72` | `origin/main` |
| 最近提交 | `docs: v0.8 GPU/Vulkan 后端评估结论（不启用），路线图收尾` | — |
| 提交时间 / 作者 | 2026-12-11 08:57 +0800 / `savior-of-the-universe` | — |
| 提交总数 | 10（已 `--unshallow`，非浅克隆） | — |
| 应用内显示版本 | 硬编码字符串 `v0.8`（4 处，见 C6） | MainScreen / ReportExporter |

---

## 3. 与 `main` / `fbaef64` 的差异范围

| 对比 | 结果 |
| --- | --- |
| `origin/main` vs `fbaef64` | **同一 commit，0 差异**（fbaef64 就是 main 的 tip） |
| `origin/trae/agent-fb8103cfae483335` vs `main` | 0 差异（同一 commit，只是另一个 ref 名） |
| 三个 `trae/agent-*` 分支 vs `fbaef64` | 仅文档/脚本/图片，共 +2668 行，**0 行业务代码、0 行 native、0 行构建配置**，版本号仍 0.8.0 |
| 工作区 vs `origin/main` | 干净，无未提交改动 |

**结论：仓库里不存在任何可以被称为"v0.9"的代码差异。** 如果 v0.9 存在于别处（另一个 fork / 私有仓库 / 本地未推送分支 / 某台机器的工作区），需要你给出 ref 或 URL，我按 `git diff fbaef64..<v0.9>` 重算差异范围，并只审"变更部分 + 其影响面"。

---

## 4. 构建与单测结果：**未执行（环境不具备）**

### 4.1 环境探测证据

```
$ java -version
/bin/bash: line 1: java: command not found

$ echo "ANDROID_HOME=$ANDROID_HOME ANDROID_SDK_ROOT=$ANDROID_SDK_ROOT"
ANDROID_HOME= ANDROID_SDK_ROOT=

$ ls -d /usr/lib/jvm/* /opt/*jdk* /usr/local/*jdk* 2>/dev/null
（无输出）

$ ./gradlew --version
timeout: failed to run command './gradlew': 权限不够     # gradlew 权限 644，且无 JVM

$ id -u
1000                                                    # 非 root，无法 apt-get 安装 JDK/SDK
```

| 依赖 | 需求（团队规范） | 沙箱实际 |
| --- | --- | --- |
| JDK | 17 | 缺失 |
| Android SDK | 34（build-tools 34.0.0） | 缺失（无 `ANDROID_HOME`） |
| NDK / CMake | 26.1.10909125 / 3.22.1 | 缺失 |
| Gradle | 8.7（wrapper → 华为云镜像） | wrapper 存在但不可执行 |
| `gradlew` 可执行位 | 需要 `+x` | 当前 644 |

### 4.2 因此以下三条**没有结果**，不能算通过

```bash
./gradlew :app:assembleDebug          # 未执行
./gradlew :app:testDebugUnitTest      # 未执行
```

### 4.3 你在有工具链的机器上可以直接复制的验证命令

```bash
# 0) 先确保路径纯 ASCII（native 构建的硬性前提）
cd /path/to/ascii/DeviceFit
chmod +x gradlew

# 1) 单测（最快、最先跑，不触发 NDK）
./gradlew :app:testDebugUnitTest --console=plain

# 2) 只编 Kotlin（跳过 native，定位纯 Kotlin 编译错误）
./gradlew :app:compileDebugKotlin --console=plain

# 3) 完整 debug 包（含 libdevicefit_llama.so，耗时最长）
./gradlew :app:assembleDebug --console=plain

# 4) 产物位置
ls -lh app/build/outputs/apk/debug/
```

判定口径建议（写进验收清单，避免"我这儿能跑"）：`testDebugUnitTest` 中 `BUILD SUCCESSFUL` 且 `app/build/reports/tests/testDebugUnitTest/index.html` 里 failed=0；`assembleDebug` 成功后 `unzip -l app-debug.apk | grep libdevicefit_llama` 必须能看到 `lib/arm64-v8a/libdevicefit_llama.so`。

---

## 5. 六维审计（基线 `main@fbaef64` / v0.8.0）

> 规模定义：**XS** ≤1 文件且 ≤30 行；**S** 1–3 文件 / 30–150 行；**M** 3–8 文件 / 150–500 行；**L** >500 行或涉及 JNI 线程模型 / 进程模型变更。用相对规模而非日历天数，避免虚假精度。

### 5.1 正确性

| 编号 | 问题 | 证据 | 级别 | 规模 | 风险 |
| --- | --- | --- | --- | --- | --- |
| C1 | **两路 native 跑分互不互斥**：`runBenchmark` 只看 `benchRunning`，`runLongBenchmark` 只看 `longRunning`，UI 两个按钮各自独立可点。同时触发会让两个线程各自 `llama_backend_init()` / 加载一份模型 / 建一个 2048 上下文，并在结束时各自 `llama_backend_free()`。低端机上内存直接翻倍（`docs/design.md` 记录的 v0.5 单路 RSS 约 750 MB），大概率被 LMK 杀掉；`llama_backend_free()` 与另一路的 `llama_decode()` 竞争还存在 use-after-free 崩溃窗口 | [DeviceFitViewModel.kt#L192](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L192)、[#L252](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L252)、[MainScreen.kt#L853](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/MainScreen.kt#L853)、[#L1004](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/MainScreen.kt#L1004)、[llama_jni.cpp#L84-L95](file:///workspace/DeviceFit-ejj4nbve/app/src/main/cpp/llama_jni.cpp#L84-L95) | **必须修** | S | 高（崩溃 / OOM） |
| C2 | **后台线程直接写 Compose 状态**：模型复制循环在 `Dispatchers.IO` 里逐 1% 执行 `state = state.copy(copyProgress = …)`，同时主线程也在写同一个 `state`。跨线程 Snapshot 写入 + read-modify-write 竞争，可能丢更新、也可能触发快照一致性异常 | [DeviceFitViewModel.kt#L346](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L346)（所在循环 #L331-L351） | **必须修** | S | 中高（偶发、难复现） |
| C3 | **模型缓存没有生命周期管理**：只有"再选一个新模型"时才删旧文件，且显式跳过 `.part`；`modelPath` 不持久化、没有删除入口。重启应用后 `filesDir/models` 里 300–600 MB 变孤儿；复制中断留下的 `.part` 永不清理 | [DeviceFitViewModel.kt#L308-L329](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L308-L329)、[#L331-L364](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L331-L364) | **必须修** | S | 中（存储被占满后连报告导出都失败） |
| C4 | **历史记录"长序列"行显示的却是短跑分速度**：判断有 `longTgTokPerSec` 后打印的是 `tgTokPerSec`，而同一行右侧用 `displayTg`（优先长序列值）→ 一行两个矛盾数字 | [MainScreen.kt#L1060-L1064](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/MainScreen.kt#L1060-L1064)、[BenchmarkHistory.kt#L23-L25](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/BenchmarkHistory.kt#L23-L25) | **必须修** | XS | 低（但直接伤"数据可信"的定位） |
| C5 | **量化说明与实际模型不符**：`quantReason` 无条件输出"换 Q8 权重约翻倍，当前余量不足以支撑"。用户选的如果本来就叫 `Q8_0` / `F16` / `BF16`，这句话自相矛盾 | [RecommendationEngine.kt#L288-L293](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/RecommendationEngine.kt#L288-L293) | **必须修** | XS | 低–中（结论页逻辑不自洽） |
| C6 | **版本号双源**：UI 与报告里有 4 处硬编码 `v0.8`，与 `versionName` 无关联；`buildConfig` 未开启，全仓库没有一个 `BuildConfig` 引用。升到 v0.9 时页面/长图仍会写 v0.8 | [MainScreen.kt#L452](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/MainScreen.kt#L452)、[#L473](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/MainScreen.kt#L473)、[ReportExporter.kt#L56](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/ReportExporter.kt#L56)、[#L191](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/ReportExporter.kt#L191) | **必须修** | XS | 低 |
| C7 | **"物理核数"其实是逻辑核数**：`coreDirs.size` 数的是 `/sys/.../cpuN` 目录（含离线核），UI 却写"N 个物理核"。8 核机永远显示 8 个物理核 | [DeviceInspector.kt#L113](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceInspector.kt#L113)、[MainScreen.kt#L232](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/MainScreen.kt#L232) | 值得做 | XS | 低 |
| C8 | **性能核启发式会失效**：`freqs.count { it >= maxFreq * 0.75 }`，在很多机型上所有核 `cpuinfo_max_freq` 上报同值，于是全部被算作性能核，线程建议被顶到 4 线程上限 | [DeviceInspector.kt#L106-L110](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceInspector.kt#L106-L110) | 值得做 | S | 中（线程建议是本产品核心输出之一） |
| C9 | **温度口径两处偏差**：① 判定 `raw > 200` 视为毫摄氏度，但按分度上报的机型（450 = 45.0 ℃）会被算成 0.45 ℃；② 取所有 thermal zone 的最大值（常含电池/充电/GPU）却当作设备温度展示 | [SystemProbe.kt#L44-L62](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/SystemProbe.kt#L44-L62) | 值得做 | S | 中（结论页展示的是错值） |
| C10 | **mmap 语义被忽略**："权重 > 可用内存"直接判"这个模型装不进这台手机"，但默认 `use_mmap=true` 时文件不必整块驻留；且此处未扣 300 MB 运行时预留，而 `maxContext` 扣了 → 两处口径不一致 | [RecommendationEngine.kt#L245-L250](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/RecommendationEngine.kt#L245-L250) vs [#L212-L221](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/RecommendationEngine.kt#L212-L221) | 值得做 | S | 中（主打结论偏保守，会影响口碑） |
| C11 | **GGUF 张量类型表缺项**：`blockLayout` 没有 TQ1_0 / TQ2_0 / MXFP4 等，未知类型按 2 B/元素兜底。TQ/MXFP4 模型权重会被高估 3–6 倍，可误判"不建议跑" | [GgufParser.kt#L38-L68](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/GgufParser.kt#L38-L68)、[#L134-L136](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/GgufParser.kt#L134-L136) | 值得做 | XS | 低 |
| C12 | **CPU 基准超时未处理**：`doneLatch.await(90, SECONDS)` 的返回值被忽略；真超时后仍用 90 s 窗口算 GFLOPS，且 `shutdownNow()` 无法中断正在算的线程 | [CpuBenchmark.kt#L58-L63](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/CpuBenchmark.kt#L58-L63) | 以后再说 | XS | 低（迭代数封顶，实际不可达） |
| C13 | `Format.bytes(0)` 返回"未知"，把真实的 0（例如可用存储 0）显示成"未知" | [Models.kt#L116](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/Models.kt#L116) | 以后再说 | XS | 低 |

### 5.2 性能

| 编号 | 问题 | 证据 | 级别 | 规模 | 风险 |
| --- | --- | --- | --- | --- | --- |
| P1 | **跑分期间无进度、不可取消**：`LlamaBenchmark.run/runLong` 是同步 native 调用，`viewModelScope.cancel()` 只能等它自然返回；长序列 20–30 s 内 UI 只有一条不确定进度条，用户点"重新体检"后界面回 loading，而 CPU 仍在满载跑完 | [LlamaBenchmark.kt#L155-L237](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/LlamaBenchmark.kt#L155-L237)、[llama_jni.cpp#L329-L355](file:///workspace/DeviceFit-ejj4nbve/app/src/main/cpp/llama_jni.cpp#L329-L355) | 值得做 | M | 中（要额外验证 abort 后内存/上下文是否干净释放） |
| P2 | **复制进度拖着整页重组**：`copyProgress` 放在全局 `UiState` 里，`ResultScreen` 整棵读它 → 每 1% 重组整个长页面（400 MB 文件约 100 次），期间还包括 3 个 Panel + 历史列表 | [DeviceFitViewModel.kt#L30](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L30)、[#L157](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L157)、[MainScreen.kt#L68-L101](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/MainScreen.kt#L68-L101) | 值得做 | S | 低 |
| P3 | **长图绘制两处浪费**：① 换行是逐字符 `measureText`，复杂度 O(n²)；② 先分配 1080×4200（≈18 MB）常量位图再裁切，最坏同时存在两张位图 | [ReportExporter.kt#L44](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/ReportExporter.kt#L44)、[#L319-L333](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/ReportExporter.kt#L319-L333)、[#L196-L197](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/ReportExporter.kt#L196-L197) | 值得做 | S | 低（低端机导出时有 OOM 余量问题） |
| P4 | **可用内存快照陈旧**：`evaluateForModel` / `maxContext` 用的是应用启动那一刻的 `profile.availableRamBytes`；用户可能几分钟后才选模型，"最多 N 上下文"已经失真 | [DeviceFitViewModel.kt#L160-L174](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L160-L174) | 值得做 | XS | 低 |
| P5 | **native 阻塞调用占用默认线程池**：跑分放在 `Dispatchers.Default`，与 Compose/导出图的测量计算抢同一批线程；改为专用单线程 dispatcher 可顺带解决 C1 的互斥问题 | [DeviceFitViewModel.kt#L199-L201](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L199-L201) | 值得做 | S | 低 |
| P6 | CPU 基准只在线程池外的调用线程做 2 轮预热，工作线程首轮仍含 JIT/首次触页；低端机上 3 轮内波动偏大 | [CpuBenchmark.kt#L20-L22](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/CpuBenchmark.kt#L20-L22)、[#L40-L53](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/CpuBenchmark.kt#L40-L53) | 以后再说 | XS | 低 |
| P7 | 整页 `Column + verticalScroll`，所有 section 无条件组合；结果到达时全屏重组。当前数据量小、不是瓶颈，但换 `LazyColumn` 后可只重组变化块 | [MainScreen.kt#L206-L212](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/MainScreen.kt#L206-L212) | 以后再说 | M | 低 |

### 5.3 UI / UX

| 编号 | 问题 | 证据 | 级别 | 规模 | 风险 |
| --- | --- | --- | --- | --- | --- |
| U1 | **没有深色模式**：只有 `lightColorScheme`，卡片全部写死 `Color.White`，`themes.xml` 恒定 `windowLightStatusBar=true`，无 `values-night`。系统深色下会出现刺眼白块 | [Theme.kt#L15-L27](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/ui/theme/Theme.kt#L15-L27)、[MainScreen.kt#L551](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/MainScreen.kt#L551)、[#L1123](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/MainScreen.kt#L1123)、`res/values/themes.xml` | 值得做 | S | 低 |
| U2 | **文案全硬编码**：`strings.xml` 只有 `app_name`，所有中文写在 Kotlin 里，无法本地化；同一句解释在 UI 与报告中各写一份（如"可用内存 60% 扣除权重与 300 MB"），改一处不会同步另一处 | [strings.xml](file:///workspace/DeviceFit-ejj4nbve/app/src/main/res/values/strings.xml)、[MainScreen.kt#L674](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/MainScreen.kt#L674)、[RecommendationEngine.kt#L319](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/RecommendationEngine.kt#L319) | 值得做 | M | 低（纯搬运，但 diff 很大） |
| U3 | **可访问性偏弱**：正文 10.5–11.5sp，`Muted #6B7280` 压在 `#F5F6F8` 上对比度不足；"DF" 图标无 `contentDescription`；无 TalkBack 语义分组，长页面只能逐行朗读 | `Theme.kt`、`MainScreen.kt#L1191-L1206` | 值得做 | S | 低 |
| U4 | **跑分中可点"重新体检"**：界面回到 loading，但 native 仍在跑（与 P1 同源），用户会以为已经取消 | [DeviceFitViewModel.kt#L60-L61](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L60-L61) | 值得做 | 随 P1 | 中 |
| U5 | **模型解析失败时状态不自洽**：`loadModel` 的重置 copy 没清 `model`，失败后会出现"上一个模型的信息 + 新错误提示"并存 | [DeviceFitViewModel.kt#L132-L143](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L132-L143)、[#L178-L184](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L178-L184) | 值得做 | XS | 低 |
| U6 | **没有"移除模型"入口**：用户无法主动回收 300–600 MB（与 C3 同源） | 同 C3 | 值得做 | S | 中 |
| U7 | **锁竖屏**：`screenOrientation="portrait"` + 冗余的 `configChanges`，大屏/折叠屏上被拉伸；作品集里"响应式"是加分项 | [AndroidManifest.xml#L11-L13](file:///workspace/DeviceFit-ejj4nbve/app/src/main/AndroidManifest.xml#L11-L13) | 以后再说 | S | 低 |
| U8 | 启动图标是单层 `drawable`，无 `mipmap-anydpi`/自适应图标，桌面裁切后观感一般 | `res/drawable/ic_launcher.xml` | 以后再说 | XS | 低 |

### 5.4 架构

| 编号 | 问题 | 证据 | 级别 | 规模 | 风险 |
| --- | --- | --- | --- | --- | --- |
| A1 | **`UiState` 是 20 字段的万能袋**：`copying / copyProgress / benchRunning / bench / benchError / longRunning / longRun / longError` 全是可空并行位，允许"跑分中同时有错误"这类非法组合；每次更新都要把 8 个字段重新抄一遍 | [DeviceFitViewModel.kt#L22-L40](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L22-L40) | 值得做 | M | 中（改状态模型会连带改 1219 行的 MainScreen） |
| A2 | **ViewModel 兼任 repository**：SAF 复制、SharedPreferences、`/proc` 采样、JNI 调用全在一个类；`DeviceInspector` / `CpuBenchmark` 直接 `new`，`RecommendationEngine` / `BenchmarkHistory` / `SystemProbe` 是 `object` → 无注入点 | [DeviceFitViewModel.kt#L77](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L77)、[#L88](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L88)、[#L308-L365](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L308-L365) | 值得做 | M | 中 |
| A3 | **包结构扁平**：13 个 Kotlin 文件中 12 个挤在 `com.devicefit.app` 根包，只有 `ui/theme` 有子包；`MainScreen.kt` 一个文件 1219 行装下 10 个 section | `app/src/main/java/com/devicefit/app/` | 值得做 | M | 低（纯移动，但 diff 大、review 成本高） |
| A4 | **阈值常量三处漂移**：代码里 7.5 / 2.5 / 3.0 / 12.0 / 5.0 / 0.8 / 2.8 / 0.7 / 700 MB 散在 `evaluate()` 里，`README.md` 的阈值表与 `docs/design.md §4` 又各写一份自然语言版本。团队规则已要求"改阈值须同步 design.md"，目前只能靠人记 | [RecommendationEngine.kt#L27-L28](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/RecommendationEngine.kt#L27-L28)、[#L53](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/RecommendationEngine.kt#L53)、[#L106-L114](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/RecommendationEngine.kt#L106-L114)、`README.md:210` | 值得做 | S | 中（口径漂移是本产品最致命的错误类型） |
| A5 | `spec.name` 用字符串比较（`"3B"` / `"1.5B"`）当枚举用，三个 `spec05B/spec15B/spec3B` 顶层常量构成隐式枚举 | [RecommendationEngine.kt#L36-L37](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/RecommendationEngine.kt#L36-L37)、[#L72](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/RecommendationEngine.kt#L72) | 值得做 | XS | 低 |
| A6 | `gradle.properties` 里 `android.overridePathCheck=true`（还带中文注释）掩盖非 ASCII 路径问题，与团队"源码路径必须纯 ASCII"的规则相反：它让构建"看起来能过"，但 native 仍会在中文路径下失败 | `gradle.properties` | 以后再说 | XS | 低（删掉后中文路径会立刻显性失败——这正是想要的） |
| A7 | release 未开 minify/R8，16 MB 的 APK 里 Kotlin/Compose 占比可观；项目无反射/动态代理，开 R8 风险很低 | [app/build.gradle.kts#L36-L42](file:///workspace/DeviceFit-ejj4nbve/app/build.gradle.kts#L36-L42) | 以后再说 | S | 低 |
| A8 | **没有 CI**：无 `.github/`，构建与单测全靠手工（README §9 就是手工步骤清单），"测试通过"没有机器证据 | 仓库根目录 | 以后再说 | M | 中（NDK 构建要缓存，CI 成本偏高） |

### 5.5 AI 功能（这一维度的差距不是 bug，是与岗位要求的距离）

> 定位事实：当前产品是"设备体检 + 跑分工具"，`README.md` 明确把"不下载模型、不做对话"列为非目标。团队岗位要求里客户端侧的核心是 **IM 式对话、流式输出、会话管理、模型导入与选择、端侧推理状态与性能展示**。前 3 项目前**完全没有**。

| 编号 | 差距 | 证据 | 级别 | 规模 | 风险 |
| --- | --- | --- | --- | --- | --- |
| AI1 | **没有流式生成 / 对话界面**：两个 JNI 入口只返回聚合 `double[]`（`[loadMs, n, pp, tg, ttft, …]`），没有 token 回调、没有增量渲染。要贴 JD，最小增量是：JNI 增 `nativeGenerate(path, prompt, maxTokens, onToken)` + `kotlinx.coroutines.channels` 回传 + Compose 增量列表 + 停止按钮 | [llama_jni.cpp#L198-L214](file:///workspace/DeviceFit-ejj4nbve/app/src/main/cpp/llama_jni.cpp#L198-L214)、[#L375-L399](file:///workspace/DeviceFit-ejj4nbve/app/src/main/cpp/llama_jni.cpp#L375-L399) | 值得做（需你拍板定位） | L | 高（JNI 回调线程模型 / 取消 / 上下文复用 / 与现有跑分争抢同一 native 状态） |
| AI2 | **不解析 `tokenizer.chat_template`**：解析器把数组整体跳过，因此拿不到任何模型的对话模板；做对话前必须先补，否则 prompt 一定是错的 | [GgufParser.kt#L111](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/GgufParser.kt#L111) | 值得做 | S | 中（模板语法要兼容各架构） |
| AI3 | **采样参数写死 greedy**：无 temperature / top_p / repeat_penalty 暴露，演示不了"可控生成" | [llama_jni.cpp#L157-L159](file:///workspace/DeviceFit-ejj4nbve/app/src/main/cpp/llama_jni.cpp#L157-L159) | 值得做 | S | 低 |
| AI4 | 模型管理刻意只留 1 个（有注释说明是为了省存储），没有模型库 / 切换 / 多模型对比跑分 | [DeviceFitViewModel.kt#L324-L329](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L324-L329) | 以后再说 | M | 中（涉及存储策略） |
| AI5 | "能不能跑"只覆盖 CPU 浮点 + llama.cpp 吞吐，未采集 NPU（NNAPI/QNN）与内存带宽；而实际体验中带宽常是主要瓶颈 | `DeviceInspector.kt`（无相关采集） | 以后再说 | M–L | 高（需要系统 API / native 调研） |

### 5.6 可测试性

| 编号 | 问题 | 证据 | 级别 | 规模 | 风险 |
| --- | --- | --- | --- | --- | --- |
| T1 | **全仓只有 2 个单测**：`GgufParserTest` 里 2 个用例；403 行、纯函数、产出主打结论的 `RecommendationEngine` **零覆盖**；`Models` 派生属性（`headDim` / `kvBytesPerToken`）、`BenchmarkHistory` JSON 往返、`LlamaBenchmark` 映射全无测试 | [GgufParserTest.kt#L14-L45](file:///workspace/DeviceFit-ejj4nbve/app/src/test/java/com/devicefit/app/GgufParserTest.kt#L14-L45) | 值得做 | S–M | 低（纯收益） |
| T2 | **JNI 映射与调用焊死**：`values → LlamaBenchResult/LongRunResult` 的解析逻辑写死在调用 native 的同一个函数里，长度校验/异常分支无法单测。抽成 `internal fun parseBenchmark(values: DoubleArray)` 就可以覆盖 | [LlamaBenchmark.kt#L155-L191](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/LlamaBenchmark.kt#L155-L191)、[#L193-L237](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/LlamaBenchmark.kt#L193-L237) | 值得做 | S | 低 |
| T3 | **无注入点，ViewModel 不可测**：`DeviceInspector` / `CpuBenchmark` 直接 `new`，`BenchmarkHistory` / `SystemProbe` 是 `object`，无法用 fake 驱动状态机（C1/C2 这类并发 bug 本可以被测试挡住） | [DeviceFitViewModel.kt#L77](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L77)、[#L88](file:///workspace/DeviceFit-ejj4nbve/app/src/main/java/com/devicefit/app/DeviceFitViewModel.kt#L88) | 值得做 | M | 中（与 A2 一起做） |
| T4 | **单测跑不了 Android 依赖**：`BenchmarkHistory` 用 `org.json` + `Context`，`ReportExporter` 用 `Bitmap/Canvas`；`app/build.gradle.kts` 里没有 Robolectric，也没有 `kotlinx-coroutines-test`（协程目前只是 build 时由 lifecycle 传递引入） | [app/build.gradle.kts#L69-L84](file:///workspace/DeviceFit-ejj4nbve/app/build.gradle.kts#L69-L84) | 值得做 | S | 低 |
| T5 | 无覆盖率统计、无 CI 门禁（无 `.github/`），质量全靠人肉跑一次 `testDebugUnitTest` | 仓库根目录 | 值得做 | S–M | 中 |
| T6 | 无 instrumented / UI 测试（无 `androidTest` 目录），Compose 页面的布局与关键交互无回归保护 | `app/src/androidTest` 不存在 | 以后再说 | M | 中 |

---

## 6. 汇总与排序

### 6.1 必须修（P0，共 6 条；合计约 XS×3 + S×3）

| 序 | 编号 | 标题 | 维度 | 规模 | 预估改动 | 风险 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | C1 | 两路 native 跑分互斥 | 正确性 | S | ViewModel + MainScreen + JNI 加锁，约 40–60 行 | 高 |
| 2 | C2 | 后台线程写 Compose 状态 | 正确性 | S | 进度抽成独立 `MutableStateFlow`，约 30–50 行 | 中高 |
| 3 | C3 | 模型缓存生命周期 + 无删除入口 | 正确性 | S | 启动 reconcile + 移除按钮，约 50–70 行 | 中 |
| 4 | C4 | 历史"长序列"显示错值 | 正确性 | XS | 2 行 | 低 |
| 5 | C5 | 量化说明与模型不符 | 正确性 | XS | 分支改写约 15 行 | 低 |
| 6 | C6 | 版本号 4 处硬编码 | 正确性 | XS | 开 `buildConfig` + 1 个常量 + 替换 4 处，约 10 行 | 低 |

> 这 6 条的共同点：**不需要新功能、不需要改 native 算法、不依赖任何设计决策**，纯修。做完之后应用才谈得上"结论可信、能长期使用"。

### 6.2 值得做（P1，按建议执行顺序）

| 批次 | 编号 | 标题 | 维度 | 规模 | 预估改动 | 风险 |
| --- | --- | --- | --- | --- | --- | --- |
| A（顺手清） | C7 / C11 / P4 / A5 / U5 | 物理核标签、TQ/MXFP4 类型、重采内存、scale 枚举、解析失败清状态 | 正确性/架构/UX | XS×5 | 合计约 60–80 行 | 低 |
| B（状态重构） | A1 + P2 + C2 | `UiState` → sealed 子状态 + 进度独立流 | 架构/性能 | M | 150–300 行（动 ViewModel 与 MainScreen 的 section 入参） | 中 |
| C（测试护栏） | T1 + T2 + T4 | `RecommendationEngine` / 派生属性 / JSON 往返 / JNI 映射纯函数化 + Robolectric | 可测试性 | M | 新增 3–4 个测试类，250–400 行 | 低 |
| D（可观测） | P1 + U4 + P5 | native 进度回调 + abort flag + 专用 dispatcher | 性能/UX | M | JNI 40 行 + Kotlin 80 行 | 中 |
| E（结论口径） | C8 / C9 / C10 / A4 | 性能核与温度口径、mmap 语义、阈值单一来源 | 正确性/架构 | M | 120–250 行 + 同步 `docs/design.md` | **中–高**（会改变既有结论，必须同步阈值表并重跑真机对照） |
| F（打磨） | U1 / U2 / U3 / P3 / U6 | 深色模式、字符串资源化、可访问性、绘制优化 | UI/UX/性能 | M | 200–400 行 | 低 |
| G（定位决策） | AI1 + AI2 + AI3 | 流式生成 + 对话模板 + 采样参数 | AI 功能 | L | >500 行，含 JNI 新入口 | **高**（与 README 非目标冲突，需先改产品定位文档） |
| H（工程） | T3 + T5 | 构造注入 + CI 门禁 | 架构/可测试性 | M | 150–300 行 + workflow | 中（NDK CI 要缓存） |

### 6.3 以后再说（P2）

`P6` CPU 预热 · `P7` LazyColumn · `C12` 基准超时 · `C13` `Format.bytes(0)` · `U7` 横屏/大屏 · `U8` 自适应图标 · `A6` `overridePathCheck` · `A7` R8 · `A8` CI（若不做 H） · `AI4` 模型库 · `AI5` NPU/带宽 · `T6` UI 测试

### 6.4 一个必须点明的口径问题

`README.md:210` 与 `docs/design.md §4` 的阈值表、`RecommendationEngine` 的魔法数字，是**三份手工维护的同一份事实**。任何一条 E 批次改动（C8/C9/C10）都会让三者不一致，而团队规则明确要求"调整建议结论须同步 `docs/design.md` 的阈值表"。所以 A4（阈值单一来源）建议排在 E 之前做，否则每改一次结论都要人工对齐三处。

---

## 7. 需要你确认的三件事

1. **v0.9 到底在哪？** 请给其中之一：分支名 / 标签名 / commit SHA / 另一个远端 URL / 或确认它其实"只在本地未推送"。给了 ref 我就执行 `git diff fbaef64..<ref> --stat`，把第 3 章替换成真实差异范围，并只针对变更面重审。
2. **要不要我按第 6.1 章动手修 P0？** 本轮按要求只读、没改一行代码；如果要动手，我会先给每条的具体改法和验收点，再改，跑完 `assembleDebug` + `testDebugUnitTest` 给你结果。
3. **产品定位是否要往"AI 原生客户端"靠？** AI1 的 L 级改造和 README"不做对话"的非目标是直接冲突的；这个需要你先拍板（它决定作品集与岗位 JD 的贴合度），我再给方案。

---

## 附录 A：审计覆盖范围

**已读全文**：`DeviceFitViewModel.kt`(384)、`RecommendationEngine.kt`(403)、`GgufParser.kt`(319)、`LlamaBenchmark.kt`(238)、`DeviceInspector.kt`(322)、`ReportExporter.kt`(349)、`MainScreen.kt`(1219)、`Models.kt`(143)、`CpuBenchmark.kt`(108)、`SystemProbe.kt`(63)、`BenchmarkHistory.kt`(94)、`Theme.kt`(30)、`MainActivity.kt`(18)、`llama_jni.cpp`(401)、`GgufParserTest.kt`(112)、`app/build.gradle.kts`、根 `build.gradle.kts`、`settings.gradle.kts`、`gradle.properties`、`AndroidManifest.xml`、`file_paths.xml`、`themes.xml`、`strings.xml`、`README.md`、`docs/design.md` 重点章节。

**未覆盖 / 未验证**：
- 所有耗时与内存数字均**未在本沙箱复现**（无工具链、无真机）；报告中引用的 750 MB / 13.4–13.9 tok/s 等数值来自仓库文档，仅作引用，不作为本次审计的实测结论。
- `app/src/main/cpp/llama.cpp/`（vendored 第三方代码）未审计——按团队规则不应随手修改。
- 未做真机 UI 走查（无设备），第 5.3 章的 UI 问题来自代码与资源文件静态推导。
- 未验证 Play 上架合规（targetSdk 34 在 2026 年的商店政策要求已变化），这条只作为提示，未列入分级。

## 附录 B：本次用到的检索命令（可复现）

```bash
git remote -v
git ls-remote --heads --tags origin
git fetch origin '+refs/heads/*:refs/remotes/origin/*'
git fetch --unshallow origin
git log origin/main --oneline
git log origin/main -G"versionName" --oneline -- app/build.gradle.kts
for b in origin/trae/agent-*; do git diff --stat fbaef64 $b; done
for c in $(git rev-list --reverse origin/main); do \
  echo "$c $(git show $c:app/build.gradle.kts | grep versionName)"; done
curl -sL https://github.com/vSquaredCoconut/DeviceFit/tags.atom
curl -sL https://github.com/vSquaredCoconut/DeviceFit/releases.atom
git status --porcelain
```
