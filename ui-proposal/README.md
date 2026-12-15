# DeviceFit v0.8 界面视觉审计与改版提案

> 范围：只做视觉与交互设计，不改业务逻辑、不改仓库源码。
> 依据：`MainScreen.kt`（1219 行）、`Theme.kt`、`Models.kt`、`DeviceFitViewModel.kt`、`RecommendationEngine.kt`、`ReportExporter.kt`、`docs/design.md` §7。
> 配套预览：[preview.html](preview.html)（自包含，不构建 APK 即可看）。

---

## 0. 结论先行

1. **v0.8 的问题不是"不好看"，是"一条 3300 dp 的长滚动页没有信息层级"**。9 个区块共用同一个 11sp 灰色小标题、同一种白卡片、同一种三行文本表；结论、证据、操作三类信息视觉权重几乎相等。首屏只能看到"结论 + 前 6 行设备参数"，用户要找跑分结果要滑 4 屏。
2. **最该图形化的两个数据结构已经在代码里了，但没用**：`LlamaBenchResult.rounds`（3 轮）与 `LongRunResult.chunkTps`（4 段）+ `rssSamplesMb`（5 点）。现在它们被拼成 `"13.8 / 13.5 / 13.2 / 12.8（降 7.6%）"` 一行 11sp 文本——这是整个应用里最有说服力的证据，却是视觉上最弱的元素。
3. **建议卡有内容、没出口**。4 张卡给出 `0.63B / Q5_K_M / 4 线程 / 32768 上下文`，但没有任何"复制配置 / 去跑分验证"的动作；`reason` 是 2–4 行连续长句，把"实测值 / 阈值 / 结论"混在一段里，扫读成本高。
4. **状态设计缺失**：加载只有转圈、错误整页替换（与 `design.md` "单点失败不影响报告"的口径冲突）、跑分 20–30 秒只有一个不确定进度条、禁用按钮没有专门的 disabled 配色（见 §1.3 第 12 条）。
5. **建议方向**：采用 **「临床报告 Clinical」** 骨架（浅色、严格字阶、指标网格化、结论三段式），吸收「仪表盘」的等宽数字与阈值参考带，把 **AI 诊断做成独立 Tab 而不是首页**。理由与代价见 §2、§3。

---

## 1. 现有界面盘点与问题

### 1.1 信息架构（现状）

```
Surface(Canvas)
└── 单 Column + verticalScroll          ← 无导航、无 AppBar、无 Tab
    ├── Header            品牌 + 机型 + 时间
    ├── VerdictCard       结论胶囊 / headline / summary / 一行拼接配置
    ├── 体检结果           Panel + 6 个 MetricRow（内存/处理器/GPU/存储/系统/芯片）
    ├── CPU 算力           Panel + 32sp 大数字 + 线性进度 + 3 行说明
    ├── 建议配置           4 × RecommendationCard（同构）
    ├── 模型文件（可选）   说明段 + 按钮 / 3 个 MetricRow + KV 卡 + 换模型按钮
    ├── 真机跑分           Panel + 7 个 MetricRow + 各轮文本 + 进度 + 按钮
    ├── 长序列压力测试     Panel + 5 个 MetricRow + 进度 + 按钮（与上一段几乎同构）
    ├── 本机历史跑分       Panel + 5 行记录
    ├── 风险与瓶颈         Panel + 「•」列表
    └── 说明 + 导出按钮 + 重新体检 + 版本号
```

实测页面高度约 **3200–3600 dp**（按 `MainScreen.kt` 的 padding / 字号 / 卡片数估算），相当于 4 屏以上；`docs/screenshot_*.png` 也印证需要多张截图才能覆盖一页。

### 1.2 页面 / 状态清单

| # | 界面 / 状态 | 代码位置 | 当前表现 |
| --- | --- | --- | --- |
| 1 | 加载（INSPECTING / BENCHMARKING） | `MainScreen.kt#L104-L148` | Logo + 转圈 + 一句阶段文案 |
| 2 | 错误（整页） | `MainScreen.kt#L151-L178` | Logo + 标题 + message + 再试一次 |
| 3 | 结果页首屏 | `MainScreen.kt#L206-L257` | Header + 结论卡 + 体检结果前 2 行 |
| 4 | 指标表 | `MainScreen.kt#L1119-L1176` | Panel + MetricRow（label 58dp / value / detail / divider） |
| 5 | CPU 算力 | `MainScreen.kt#L259-L318` | 32sp 数字 + 胶囊档位 + 6dp 进度条 + 3 行说明 |
| 6 | 建议卡 ×4 | `MainScreen.kt#L547-L579` | title + value 同行 + 2–4 行 reason |
| 7 | 模型空态 / 已选 | `MainScreen.kt#L581-L692` | 说明段 + 主按钮 / 两组 Panel + 次级按钮 |
| 8 | 跑分：未选 / 复制中 / 运行中 / 有结果 / 失败 | `MainScreen.kt#L694-L872` | 5 种分支挤在一个 Panel |
| 9 | 长序列：未选 / 运行中 / 有结果 / 失败 | `MainScreen.kt#L874-L1023` | 与 8 近乎同构的第二份实现 |
| 10 | 历史跑分 空态 / 有记录 | `MainScreen.kt#L1025-L1095` | 说明段 / 5 行列表 |
| 11 | 风险与瓶颈 | `MainScreen.kt#L355-L382` | 「•」+ 12sp 正文 |
| 12 | 报告长图 | `ReportExporter.kt#L24-L198` | 1080×4200 Canvas，超出即裁剪 |
| 13 | 深色模式 | `Theme.kt#L14-L30` | **不存在**，只有 `lightColorScheme` |
| 14 | AI 诊断对话 | — | **不存在**（当前只有静态 `recommendation.items[].reason`） |

> 第 14 项说明：本次要求预览"AI 诊断对话页"，仓库里没有对应实现。本提案把它定义为**离线、规则驱动、数据可追溯的诊断助手**（见 §3.5），不引入网络与云端 LLM——否则与本项目"纯离线、无网络权限"的定位直接冲突。

### 1.3 逐项问题（按影响排序）

| 严重度 | 问题 | 依据 | 影响 | 改法 |
| --- | --- | --- | --- | --- |
| 高 | **无页面结构，全部靠滚动** | `L206-L212` 单 `Column.verticalScroll` | 跑分/长序列是 20–30 秒的重操作，埋在页面第 7、8 段；`onRerun` 后滚动位置归零 | 首页只留"结论 + 指标 + 建议"，跑分与诊断各成为独立页（简单 `when` + `AnimatedContent`） |
| 高 | **结论卡缺量化锚点** | `L537-L542` 只有 `items.joinToString(" · ") { it.value }` | 四个值无标签，首次阅读要解码；结论卡没有"凭什么"的实测数字 | 2×2 配置格（带 label），底部加一行"依据：8 核 · 1.87 GB 可用 · 7.33 GFLOPS" |
| 高 | **该图形化的数据被拼成文本** | `L909-L926` 分段速度、`L747-L760` 3 轮速度 | 4 段折线最能证明"越生成越慢"，现在是一个字符串 | 用 `Canvas` 自绘 3 柱 + 4 点折线 + RSS 面积图（无第三方库） |
| 高 | **跑分中无确定性反馈** | `L822-L838` 不确定 `LinearProgressIndicator` | 20–30 秒无阶段、无已用时，用户容易杀掉应用 | 4 步 step list + 确定性进度（加载 0–30% / 每轮 +20% / 收尾 100%） |
| 高 | **错误态整页替换，与文档冲突** | `L73-L76` + `design.md §2.3` "单点失败不影响整份报告" | 温度/GPU 采集异常本可降级，UI 层直接丢掉全部结果 | 采集失败 → 局部"不可用"标记；只有基准失败才进错误页，并给"仅看设备信息"出口 |
| 中 | **禁用按钮无 disabled 配色** | `L851-L859`、`L1003-L1010`：`ButtonDefaults.buttonColors(containerColor = Teal)` 未覆盖 `disabledContainerColor` | 未选模型时按钮是"青底浅色字"，看起来像样式坏了，而不是"不可用" | 显式 `disabledContainerColor = surface-2 / disabledContentColor = muted`，并在按钮上方一行说明原因 |
| 中 | **指标行权重相同** | `L1133-L1176` 所有 `MetricRow` 同字号同分隔线 | "仅 32 位 ABI"这种硬门槛与 `Mali-G57 MC2` 长字符串视觉等价 | 指标改 2×3 网格卡 + 状态点（合格/注意/风险），把"风险"从文字里提出来 |
| 中 | **建议卡无动作出口** | `L547-L579` | 4 个值拿到手后无处落地；依据是 3 行连续长句 | 每条加"实测验证 →"跳跑分；依据拆成"实测 / 阈值 / 结论"三行并可折叠 |
| 中 | **重复区块** | `BenchmarkSection` 与 `LongRunSection` 结构 ~90% 相同 | 维护两份；用户也要读两遍相同的说明与按钮 | 抽 `BenchTaskCard(stepList, chart, metrics)`，两处复用 |
| 中 | **字号偏小** | `L385-L392` 11sp、`L314` 10.5sp、`L316` `Muted.copy(alpha=0.8)` | 5.5 GB 档低端机 + 户外可读性差；`Muted@80%` 在 `#F5F6F8` 上约 3.4:1，不达 WCAG AA | 正文下限 12sp、注释 11.5sp；低对比文本改用 `ink-2` 而非降 alpha |
| 中 | **深色无法一处切换** | `Theme.kt` + `L276` `Surface(color = Color(0xFFE6F7F4))`、`L551`/`L1122` `Color.White`、`L373` `0xFF374151` 等 20+ 处硬编码 | 直接加深色主题会出现"白卡 + 深底"的破碎界面 | 全部换成语义 token（`surface` / `surfaceAlt` / `ink` / `muted`），主题提供 light/dark 两套 |
| 低 | **长图与 App 两套排版** | `ReportExporter.kt#L24-L34`、`L253-L278` | 字号硬编码 58/38/30/27/25/24/23/22，与 App 内 20/16 无对应；中文用 `Typeface.DEFAULT`，与页面不一致；`MAX_HEIGHT=4200` 超出即截断 | 抽 `ReportTokens` 与页面共用数值；`Paint.setFontFeatureSettings("tnum")`；高度改为按内容动态或分页 |
| 低 | **Header 冗余** | `L473` 与 `L452` 都写版本号 | 顶部 v0.8 + 页尾 "DeviceFit v0.8" 重复 | 只保留顶部一处，页尾放"本地生成 · 无网络" |
| 低 | **触控与语义** | `L682` 「换一个模型文件」高 40dp | 低于 48dp 建议值；`LogoBox` 是纯文字 "DF"，无 `contentDescription` | 统一 48dp 最小高度；图标/Logo 加语义描述 |
| 低 | **空态靠长句说明** | `L588-L616`、`L1030-L1037` | 未选模型、无历史都是 2–3 行说明占据整卡 | 统一"虚线卡 + 一句 + 主按钮"的空态组件，纵向省 60–80 dp |

### 1.4 首屏信息覆盖率（改前 vs 改后目标）

| 指标 | v0.8 | 目标 |
| --- | --- | --- |
| 首屏（844 dp）可见的关键信息 | 结论 + 2 项设备参数 | 结论 + 4 项配置 + 6 项关键指标 + 首条建议 |
| 看到跑分结果需要的滚动距离 | ≈ 2400 dp | 0（独立页 1 次点击） |
| 结论页可扫读的数字个数 | 1（GFLOPS，在第 3 段） | 11 |
| 页面总高 | ≈ 3200–3600 dp | 首页 ≈ 1150 dp（约 1.4 屏） |

---

## 2. 三个可执行的视觉方向

三个方向都满足硬约束：**不引第三方图表库、不引自定义字体文件（APK 体积 + 首帧）、单色系强调、minSdk 24、无网络**。

### 方向 A —「仪表盘 Instrument」

| 维度 | 方案 |
| --- | --- |
| 配色 | 底 `#0B0F0E`；卡 `#131A18`；主色 `#35E0C8`（发光青）；警示 `#F5A524`；危险 `#FF6B5E`；正文 `#C8D6D1`，弱化 `#93A7A1` |
| 字阶 | 数字 34–44sp 等宽 tabular；标题 16sp/600；正文 12.5sp；无"小标题"，靠间距分段 |
| 卡片 | 无边框，1px 内描边 `rgba(255,255,255,.06)` + 圆角 18；卡片间 8dp，紧密 |
| 图表 | 全宽折线 + 阈值参考带（3 / 5 / 10 tok/s 三条虚线分"卡顿/可用/流畅"），端点带发光点 |
| 动效 | 数字 count-up 220ms；进度用扫描线；图表路径 300ms 描边动画 |
| 气质 | 硬核工程仪表、答辩第一眼强、截图在 GitHub README 上很抓眼 |
| 代价 | ① 深色 11–12sp 小字在低端 LCD 上可读性下降；② 长图/微信传播需要浅色版本，等于做两套；③ 现有 20+ 硬编码浅色需全量替换，改动最大；④ "发光/扫描线"在 60Hz 低端机上容易掉帧 |

### 方向 B —「临床报告 Clinical」⭐ 推荐

| 维度 | 方案 |
| --- | --- |
| 配色 | 底 `#F4F6F5`（微暖纸感）；卡 `#FFFFFF`；主色 `#0B6B60`；状态三色只用于 6dp 状态点与 3dp 左条：合格 `#0B6B60` / 注意 `#A65A0B` / 风险 `#A82B22`；正文 `#0F1A17`，次级 `#3A4744`，弱化 `#5C6B65` |
| 字阶 | 34/22/15/13/12/11 六档，全部带行高与字距；数字统一 `fontFeatureSettings="tnum"`（零成本对齐） |
| 卡片 | 白卡 + 1px `#E4E9E7` 边框 + 圆角 14；无阴影；只让"结论卡"用 8% 主色底，形成唯一视觉焦点 |
| 图表 | 单色细线 2dp + 端点 3dp 圆点 + 数值标注；无网格、无 Y 轴；高度 72–96dp |
| 动效 | 只保留 3 处：结论卡入场 180ms 位移+淡入、首屏主数字 count-up 一次、跑分分步进度；其余纯静态 |
| 气质 | 专业、可信、像一份真的体检报告；和产品名 `DeviceFit` 的"体检"隐喻一致 |
| 代价 | ① 不"炫"，质感全靠对齐/字阶/留白，执行不到位会显得平庸；② 青色克制使用后，页面缺少"视觉爆点"，答辩时需要靠图表说话；③ 长图也要同步一套，工作量中等 |

### 方向 C —「对话优先 Chat-first」

| 维度 | 方案 |
| --- | --- |
| 配色 | 同 B，但结论色块降为气泡底；强调色只出现在"发送"和"实测值" |
| 字阶 | 气泡正文 13/20，证据块 11.5/17；数字用 15/700 tnum 嵌入句中 |
| 卡片 | 消息流为主，体检结果作为"卡片消息"插入（可点开全屏） |
| 图表 | 只在"跑分"卡片消息里出现缩略图，点击展开全屏 |
| 动效 | 打字机 12ms/字（仅本地模板，一次 6–10 字），三点脉冲 ≤ 800ms |
| 气质 | 最 AI-Native，演示脚本最好讲："我直接问它为什么只能跑 1.5B" |
| 代价 | ① 信息密度低：6 项设备参数、4 项建议要塞进折叠；② 跑分、长图这种"表格 + 图"结构不适合对话流；③ 离线无 LLM，所谓"AI"是模板匹配，容易被追问"这算 AI 吗"；④ 新增输入法/滚动/状态机，工期最长，风险最高 |

### 方向对比

| | A 仪表盘 | B 临床报告 | C 对话优先 |
| --- | --- | --- | --- |
| 信息密度 | 高 | 高 | 低 |
| 首屏说服力 | 强（图形） | 强（结论+数字） | 中 |
| 截图/长图传播 | 中（深色） | 强 | 弱 |
| 低端机渲染成本 | 中（动画多） | 低 | 中 |
| 改动量（Compose） | 大 | 中 | 大 |
| 答辩叙事 | "我很硬核" | "我很可信" | "我很 AI" |

---

## 3. 推荐方向：B「临床报告」+ A 的数字 + C 的诊断页

**四条设计原则**（每条对应一个具体问题）：

1. **一屏一个结论，数字先于形容词。** 首屏只回答"能不能跑、跑多大、跑多快"，全部用可对齐的 tabular 数字。→ 解决"结论卡无量化锚点"。
2. **证据必须可见，且可展开。** 任何结论旁 4–8dp 内必有"依据"入口；展开后是"实测值 → 阈值 → 判断"三段，不是一段长句。→ 解决"建议卡无出口、依据难扫读"。
3. **图表是主角，不是装饰。** 3 轮 / 4 段 / 5 个 RSS 采样点必须画出来；每张图 ≤ 96dp 高、单色、无网格，低端机 `Canvas` 一次绘制。→ 解决"该图形化的数据被拼成文本"。
4. **状态是设计对象。** 空态、加载、错误、离线、深色各自有明确版式，不共用"一段说明 + 一个按钮"。→ 解决 §1.3 的状态缺口。

### 3.1 设计 Token

#### 颜色（Light）

| Token | 值 | 用途 | 对比度 |
| --- | --- | --- | --- |
| `bg` | `#F4F6F5` | 页面底 | — |
| `surface` | `#FFFFFF` | 卡片 | — |
| `surfaceAlt` | `#EDF1EF` | 依据块 / 输入框 / 进度轨 | — |
| `line` | `#E4E9E7` | 1px 边框/分隔 | — |
| `lineStrong` | `#CFD8D4` | 虚线空态边框 | — |
| `ink` | `#0F1A17` | 主文本 / 数字 | 16.4:1 on white |
| `ink2` | `#3A4744` | 正文 / 依据 | 9.6:1 |
| `muted` | `#5C6B65` | 标签 / 注释 | 5.4:1 |
| `primary` | `#0B6B60` | 强调 / 主按钮 / 图表 | 6.3:1 on white |
| `primaryInk` | `#084E46` | 结论卡内文字 | 8.9:1 on `#E7F3F0` |
| `primarySoft` | `#E7F3F0` | 结论卡底 / 胶囊底 | — |
| `primaryLine` | `#BFDCD6` | 结论卡内描边 | — |
| `warn` / `warnSoft` | `#A65A0B` / `#FDF3E3` | 注意状态 | 4.9:1 |
| `danger` / `dangerSoft` | `#A82B22` / `#FBEDEB` | 风险 / 错误 | 5.9:1 |

#### 颜色（Dark，同一套语义）

| Token | 值 |
| --- | --- |
| `bg` | `#0B1110` |
| `surface` | `#121A18` |
| `surfaceAlt` | `#18221F` |
| `line` | `#24312D` |
| `ink` | `#E6EEEA` |
| `ink2` | `#B9C7C2` |
| `muted` | `#93A39D` |
| `primary` | `#31C0AC` |
| `primarySoft` | `#0F2B27` |
| `warn` / `danger` | `#E0A458` / `#F08A80` |

#### 字体与字阶

| Token | 字号 / 行高 / 字重 | 字距 | 用途 |
| --- | --- | --- | --- |
| `display` | 34 / 38 / 700 | -0.01em | 跑分页主 KPI |
| `h1` | 22 / 29 / 700 | 0 | 结论标题 |
| `h2` | 15 / 21 / 600 | 0 | 卡片标题、机型 |
| `h3` | 13 / 18 / 600 | 0.04em | 区块标题（"关键指标"） |
| `body` | 13 / 20 / 400 | 0 | 正文、依据 |
| `bodySm` | 12.5 / 18 / 400 | 0 | 摘要、对话 |
| `caption` | 12 / 17 / 400 | 0 | 次级说明 |
| `label` | 11 / 15 / 600 | 0.02em | 指标标签 |
| `micro` | 10.5 / 14 / 600 | 0.06em | 单位、图表轴标签 |

数字全部加 `fontFeatureSettings = "tnum"`（Compose `TextStyle(fontFeatureSettings = "tnum")`，系统默认字体即支持，零体积成本）。

#### 间距 / 圆角 / 描边 / 动效

| Token | 值 | 说明 |
| --- | --- | --- |
| `s1…s7` | 4 / 8 / 12 / 16 / 20 / 24 / 32 dp | 只允许这 7 档 |
| 页面左右 | 20 dp | 与现有 `L210` 一致，不增加改动面 |
| 卡片内边距 | 16 dp（结论卡 18） | |
| 卡片间距 | 12 dp | 现有建议卡 10dp、区块 22dp 混用 |
| 区块间距 | 28 dp（`h3` 上 28 / 下 10） | 现有 `SectionTitle` 22/10 |
| `radiusCard` | 14 dp | |
| `radiusSheet` | 18 dp | 结论卡、底部弹层 |
| `radiusChip` | 999 dp | 状态胶囊 |
| `radiusBtn` | 12 dp | |
| 描边 | 1 dp `line`；空态 1 dp 虚线 `lineStrong` | 无阴影（低端机省一层） |
| 动效时长 | 120 / 180 / 240 ms；`FastOutSlowIn` | 只用于入场与数字，无无限动画（跑分进度除外） |

#### 图表规格

| 图 | 数据 | 规格 |
| --- | --- | --- |
| 轮次柱状 | `rounds[].tgTokPerSec` | 柱宽 28dp、间距 24dp、顶部圆角 4dp、柱上数值 10.5sp；高度 88dp；`y` 上限取 `max*1.15` |
| 分段折线 | `longRun.chunkTps` | 线 2dp、点 3dp、末点标注降幅胶囊；高度 72dp |
| RSS 面积 | `rssSamplesMb` | 填充 `primary@10%`、线 1.5dp；高度 48dp，与折线共享 x 轴 |
| 阈值参考带 | 3 / 5 / 10 tok/s | 三条 1dp 虚线 `lineStrong`，仅长图与跑分页出现 |

### 3.2 屏幕级布局：首页 / 体检结论

```
┌ 390 × 844 ─────────────────────┐
│ 状态栏 24                                       │
│ AppBar 52   [DF 24] DeviceFit 14/600    v0.8  ↻ │
│ ─────────────────────────────────────────────── │
│ 20  OPPO PHJ110                    16 / 600      │
│     报告时间 12-15 13:04 · Android 13 (API 33)   │
│                                                  │
│ ┌ 结论卡 r18 p18  bg primarySoft ─────────────┐ │
│ │ [可以跑] 11/700 白 on primary   体检结论 10.5 │ │
│ │ 这个模型可以在这台手机上跑      22 / 29 / 700 │ │
│ │ ┌ 配置格 2×2  gap8 ─────────────────────┐   │ │
│ │ │ 模型规模     量化档位                  │   │ │
│ │ │ 0.63B        Q5_K_M                   │   │ │
│ │ │ 推理线程     上下文长度                │   │ │
│ │ │ 4 线程       32768 上下文              │   │ │
│ │ └───────────────────────────────────────┘   │ │
│ │ 按文件实测 0.63B，权重 463 MB，本机可用     │ │
│ │ 1.87 GB；建议按下方参数启动。        12.5/18 │ │
│ │ 依据：8 核 · 1.87 GB 可用 · 7.33 GFLOPS  ›  │ │
│ └──────────────────────────────────────────────┘ │
│                                                  │
│ 关键指标                          health 13/600  │
│ ┌ 内存 ────────┐ ┌ 处理器 ───────┐              │
│ │ 1.87 / 5.5 GB │ │ 8 核 2.20 GHz │  ← 2×3 网格  │
│ │ ▂▂▂▂▂▁ 34%    │ │ ▂▂▂▂▂▂▂ 70%   │              │
│ └───────────────┘ └───────────────┘              │
│ ┌ GPU ─────────┐ ┌ 存储 ─────────┐              │
│ │ Mali-G57 MC2  │ │ 78.4 GB 可用   │              │
│ └───────────────┘ └───────────────┘              │
│ ┌ 系统 ────────┐ ┌ 芯片 ─────────┐              │
│ │ API 33 · 64 位│ │ MT6833V/ZA    │              │
│ └───────────────┘ └───────────────┘              │
│                                                  │
│ 建议配置                        查看全部 4 条 ›  │
│ ┌ 模型规模   0.63B                       › ───┐ │
│ │ 文件实测值，非档位估算                       │ │
│ └──────────────────────────────────────────────┘ │
│ ┌ 量化档位   Q5_K_M                     › ───┐ │
│ │ 权重 463 MB，占可用内存 24%                  │ │
│ └──────────────────────────────────────────────┘ │
│ …（线程 / 上下文 两条）                          │
│                                                  │
│ ┌ 虚线卡：＋ 选择 .gguf 模型（可选）───────────┐ │
│ └──────────────────────────────────────────────┘ │
├──────────────────────────────────────────────────┤
│ 底部固定操作条 64   [ 开始跑分 ] [ 导出报告 ]     │
└──────────────────────────────────────────────────┘
```

关键决策：
- **结论卡是唯一有底色的卡**（`primarySoft` 8–12% 主色），其余全白。全页只有一个视觉焦点。
- **配置 2×2 网格替代拼接字符串**：每个值都有 10.5sp 标签，扫读"模型/量化/线程/上下文"四件事。
- **"依据"行**放最低处的 11sp，右侧 `›` 可展开完整阈值推导（"可用 1.87 GB → 权重 0.46 GB → KV 0.19 GB → 余量 1.22 GB"）。
- **指标卡**把 6 项参数压成 2×3 网格，每格 12dp 内边距，高度 ~74dp，比 6 行表格省 ~120dp，且带状态点与微条。
- **底部固定操作条**：`导出报告` 从页面最底部（第 11 段）移到首屏可达位置。

### 3.3 屏幕级布局：跑分详情

```
┌ AppBar 52   ←  真机跑分        [llama.cpp · CPU] │
│ 模型条  qwen2.5-0.5b-instruct-q4_k_m.gguf  换模型 │
│         Q5_K_M · 0.63B · 4 线程 · 3 轮           │
│                                                   │
│ ┌ KPI 行 3 等分，竖线分隔 ─────────────────────┐ │
│ │  13.9      34.2       3739                     │ │
│ │  tok/s     tok/s      ms         34/20/20      │ │
│ │  生成       处理       首 token                  │ │
│ └───────────────────────────────────────────────┘ │
│                                                   │
│ 各轮生成速度                    波动 ±4.9% 12/600 │
│ ┌ 柱状 88dp ────────────────────────────────┐    │
│ │   14.0    14.1    13.5                     │    │
│ │   ▇       ▇       ▇                        │    │
│ │   R1      R2      R3                       │    │
│ └────────────────────────────────────────────┘    │
│                                                   │
│ 长序列 2048 上下文 · 分段速度   降 7.6% 11/warn  │
│ ┌ 折线 72dp + RSS 面积 48dp ────────────────┐    │
│ │ 13.8 ─╮                                   │    │
│ │       ╰─ 13.5 ─╮                          │    │
│ │                ╰─ 13.2 ─╮                 │    │
│ │                         ╰─ 12.8           │    │
│ │ ░░░░░░░░░░░░░░░░░░░░ RSS 740→754 MB       │    │
│ │ 0      64     128    192    256 token      │    │
│ └────────────────────────────────────────────┘    │
│                                                   │
│ ┌ 明细（可折叠） ───────────────────────────┐    │
│ │ 加载耗时            1.00 s                 │    │
│ │ 内存驻留       405 MB  (+216)              │    │
│ │ 设备温度        不可用 · ROM 未暴露        │    │
│ └────────────────────────────────────────────┘    │
│                                                   │
│ 本机历史                       查看全部 20 条 ›   │
│ 12-15 13:04  qwen2.5-0.5b      13.9 tok/s         │
│ 12-15 12:58  qwen2.5-0.5b      13.4 tok/s  (2048) │
│                                                   │
├───────────────────────────────────────────────────┤
│ [ 重新跑分 ]              [ 导出报告 ]             │
└───────────────────────────────────────────────────┘
```

- 三个 KPI 用 34/20/20 的 **递减字阶**，一眼看出主指标是"生成速度"。
- 柱状图末轮比首轮低 >15% 时自动转 `warn` 色（当前是 4.9%，保持主色）。
- "不可用"不再是一句道歉，而是灰点 + 原因（`ROM 未暴露`），与正常值同一行对齐。

### 3.4 屏幕级布局：跑分进行中（状态）

```
┌ AppBar  ←  真机跑分 · 进行中                        │
│ ┌ 确定性进度条 4dp  62% ───────────────────────┐  │
│ └──────────────────────────────────────────────┘  │
│ ┌ 步骤列表 ───────────────────────────────────┐   │
│ │ ✓ 加载模型                    1.00 s         │   │
│ │ ✓ 处理 prompt（128 token）    3.8 s          │   │
│ │ ● 解码第 2 / 3 轮             已用 6.2 s     │   │
│ │ ○ 采样内存与温度                             │   │
│ └──────────────────────────────────────────────┘   │
│ 期间 CPU 满载，可以离开此页，跑分会在后台继续。     │
└───────────────────────────────────────────────────┘
```

### 3.5 屏幕级布局：AI 诊断对话（离线规则引擎）

**定位**：把 `recommendation.items[].reason` 与 `bottlenecks` 从"静态长句"改造成**可追问、可展开证据、可执行**的对话。回答全部由本地模板 + 当前 `UiState` 数值填充，**不联网、不调用云端模型**，因此必须在页面上明确标注"本地 · 不联网"，并在每条回答里给"依据"入口，避免被质疑"这不是 AI 吧"或"瞎编的"。

```
┌ AppBar  ←  诊断助手          [本地 · 不联网]        │
│                                                   │
│ 我读到了这份体检报告：OPPO PHJ110，1.87 GB 可用    │
│ 内存，7.33 GFLOPS。结论是 0.63B · Q5_K_M · 4 线程  │
│ · 32768 上下文。可以直接问我。          13/20     │
│                                                   │
│ [为什么不是 1.5B？] [能跑到多少 tok/s？] [换 Q8？]  │
│        ↑ chips 32dp 高，primarySoft 底              │
│                                                   │
│                    ┌ 那如果换成 1.5B Q4 呢？ ────┐ │
│                    │ 12.5/18 白字 on primary     │ │
│                    └────────────────────────────┘ │
│                                                   │
│ ┌ AI 回答（白卡 r14，无气泡尖角）─────────────┐   │
│ │ 能装，但余量只剩 0.32 GB，属于"勉强可跑"。   │   │
│ │ 13/20/600                                   │   │
│ │ ┌ 依据 surfaceAlt r10 p10 ────────────────┐ │   │
│ │ │ · 可用内存 1.87 GB                      │ │   │
│ │ │ · 1.5B Q4 权重 1.00 GB                  │ │   │
│ │ │ · 运行时 + KV 预留 0.55 GB              │ │   │
│ │ │ → 余量 0.32 GB < 权重 20%，易被回收      │ │   │
│ │ └─────────────────────────────────────────┘ │   │
│ │ 复测验证 ›    换 0.5B 对比 ›                 │   │
│ │ [那 Q8 呢？] [怎么让速度上 5 tok/s？]         │   │
│ └─────────────────────────────────────────────┘   │
│                                                   │
│ [ 问点什么，比如：能不能开 4K 上下文 ]      (↑)    │
└───────────────────────────────────────────────────┘
```

设计要点：
- **三段式回答**：结论句 → 依据块（可折叠，最多 3 条）→ 动作/追问。这是防止"AI 说得很顺但没法验证"的结构性约束。
- **超范围问题不给幻觉**：问"能跑 70B 吗"，直接算差值回答"权重 40 GB，可用 1.87 GB，差 38 GB"，并给"看 0.5B 对比"。
- **不假装思考**：本地模板生成是同步的，用 120ms 淡入即可，不做打字机与三点脉冲（这三秒的假动画在低端机上只会掉帧）。
- **入口在首页第三段**，不抢结论与跑分的注意力；同时保留"AI 诊断"作为独立 Tab 的叙事价值。

### 3.6 屏幕级布局：报告长图（1080 × auto）

| 区域 | 规格 |
| --- | --- |
| 页边距 | 48 px；卡内 32 px |
| 品牌头 | DF 92px 方块 + 名称 42 + 副标题 25 + 日期右对齐 |
| 结论区 | `primarySoft` 底 r28 + 胶囊 25 + 标题 40/52 + 2×2 配置格（240×88，值 34 tnum）+ 摘要 26/38 |
| 指标 | 2×3 网格（不是 6 行表），每格 label 22 + 值 30 tnum |
| 图表 | 轮次柱状 900×220 + 长序列 900×200（含 3/5/10 tok/s 虚线参考带） |
| 建议 | 4 条：label 24 / 值 32 tnum / 依据 2 行 23 |
| 页脚 | "由 DeviceFit v0.8 在本机生成 · 无网络、无上传" |
| 高度 | **去掉 `MAX_HEIGHT=4200` 硬裁剪**，按内容计算；超过 8000 时分页 |

字体：`Typeface.create("sans-serif", NORMAL)` / `"sans-serif-medium"`，数字 `Paint.setFontFeatureSettings("tnum")`，保证与 App 内一致。

### 3.7 状态矩阵

| 状态 | 版式 | 关键文案/动作 |
| --- | --- | --- |
| 加载·采集 | 骨架（结论卡 + 6 指标格占位）+ 阶段条 0–40% | "正在读取硬件信息…"；>5s 追加"基准会短暂占满 CPU" |
| 加载·基准 | 同上，阶段条 40–100% | "多线程浮点基准 · 8 线程 · 约 1.2 s" |
| 错误·采集失败 | 局部降级：该指标显示"—"+ 灰点，页面照常出结论 | 底部一条 `warning` 行"GPU 信息读取失败 · 重试" |
| 错误·基准失败 | 整页错误但保留已采集信息 | 标题"没跑完浮点基准" + 原因 + [重试] [仅看设备信息] |
| 空态·未选模型 | 首页虚线卡（虚线 r14，高 88） | "＋ 选择 .gguf 模型（可选）" + 一行 11.5sp 价值说明 |
| 空态·无跑分 | 跑分页：模型条 + 一句 + 主按钮 | 按钮上方 11sp："预计占用 CPU 5–8 秒" |
| 空态·无历史 | 历史区一行 12sp | "完成一次跑分后自动保存在本机" |
| 跑分中 | step list + 确定性进度 | "可以离开此页" |
| 跑分失败 | 红左条卡 + 原因 + [重试] [复制错误] | 不显示 Toast 之外的信息丢失 |
| 离线 | 全局无网络提示；诊断页标"本地 · 不联网" | 导出/分享按钮不出现"上传"字样 |
| 深色 | 同版式，token 切换 | 图表线提亮到 `#31C0AC`，结论卡底 `#0F2B27` |

---

## 4. HTML 静态预览

`preview.html`：单文件、零外部依赖（无 CDN、无字体文件、无 JS 库），用手机框展示：

1. **v0.8 现状（对照）** — 复刻当前结构，便于并排比较；
2. **结论首屏** — 结论卡 + 2×2 配置 + 依据行；
3. **指标与建议** — 2×3 指标网格 + 可展开建议行 + 虚线空态；
4. **跑分详情** — 3 KPI + 轮次柱状 + 分段折线 + RSS 面积 + 明细 + 历史；
5. **跑分进行中** — 步骤列表 + 确定性进度；
6. **AI 诊断** — 三段式回答 + 依据块 + 追问 chips + 输入条；
7. **报告长图** — 等比缩略的 1080 宽长图；
8. **空态 / 加载 / 错误** — 三个状态框；
9. **深色首页** — 同版式切 token。

右上角有「深色预览」开关，可一键把全部手机框切到深色 token（验证"一处切换"是否成立）。
页面内的数据取自 `README.md` 的真机记录（OPPO PHJ110、7.33 GFLOPS、0.63B Q5_K_M、13.9 / 34.2 / 3739、长序列 13.8→12.8、RSS 740→754），不是编的示意数字。

打开方式：直接双击 `preview.html`（`file://` 即可），或本地起静态服务后访问 `http://localhost:8080/preview.html`。

---

## 5. Compose 落地计划

### 5.1 组件拆分（目标结构）

```
ui/
├── theme/
│   ├── Tokens.kt          Color/Spacing/Radius/Motion 常量 + light/dark ColorScheme
│   └── Type.kt            DeviceFitTypography（六档字阶 + tnum）
├── components/
│   ├── AppBar.kt          DfTopBar(title, back, trailing)
│   ├── StatusPill.kt      RUNNABLE/MARGINAL/NOT_RUNNABLE 三色胶囊
│   ├── VerdictCard.kt     结论卡（含 ConfigGrid + 依据行）
│   ├── ConfigGrid.kt      2×2 配置格
│   ├── MetricGrid.kt      MetricCell（label/value/unit/dot/microBar）
│   ├── SectionHeader.kt   13/600 + 可选右侧链接
│   ├── RecommendationRow.kt  可展开建议（实测/阈值/结论三段）
│   ├── EmptyCard.kt       虚线空态
│   ├── StepList.kt        跑分步骤 + 确定性进度
│   ├── charts/
│   │   ├── RoundBarChart.kt   3 轮柱状
│   │   ├── SegmentLineChart.kt 4 段折线
│   │   └── RssAreaChart.kt    5 点面积
│   └── ActionBar.kt       底部固定双按钮
├── screens/
│   ├── HomeScreen.kt      结论 + 指标 + 建议 + 模型入口
│   ├── BenchScreen.kt     KPI + 图表 + 明细 + 历史 + 进行中/失败
│   ├── DiagnosisScreen.kt 对话流（本地模板）
│   └── LoadingScreen.kt / ErrorScreen.kt（骨架 / 降级）
└── nav/DeviceFitNav.kt    sealed class Screen + AnimatedContent（不引 navigation-compose）
```

### 5.2 改动文件与工作量

| 文件 | 动作 | 说明 |
| --- | --- | --- |
| `ui/theme/Theme.kt` | 改造 | 补 darkColorScheme，暴露语义 token；删除 20+ 处 `Color.White`/`0xFF4B5563` 硬编码 |
| `ui/theme/Type.kt` | 新增 | 六档字阶 + `fontFeatureSettings="tnum"` |
| `MainScreen.kt` | **拆分**（1219 → 约 180） | 只保留 `DeviceFitApp` 的路由与状态分发 |
| `screens/HomeScreen.kt` | 新增 | 从原 `ResultScreen` 前半段迁移 |
| `screens/BenchScreen.kt` | 新增 | 原 `BenchmarkSection` + `LongRunSection` + `HistorySection` 合并重构 |
| `screens/DiagnosisScreen.kt` | 新增 | 对话页 + 本地回答生成（`DiagnosisEngine.kt`，纯函数，输入 `UiState`） |
| `DiagnosisEngine.kt` | 新增 | 意图匹配 + 答案模板；**只读** `Recommendation`/`Bench`/`Profile`，不改业务 |
| `ReportExporter.kt` | 重写绘制层 | 共享 token、中文 typeface、图表、动态高度；`render()` 签名不变 |
| `MainActivity.kt` | 不变 | 仍单 Activity |
| `DeviceFitViewModel.kt` | **不动** | 现有 `UiState` 已够用（见风险 3） |

工作量粗分：P0（token + 首页）→ P1（跑分页 + 图表）→ P2（诊断页）→ P3（长图 + 深色）。建议按此顺序评审，每一步都能单独出截图。

### 5.3 分阶段验收

| 阶段 | 内容 | 验收 |
| --- | --- | --- |
| P0 | Tokens + Type + 首页（结论卡/配置格/指标网格/建议行/底部条） | 首屏 844dp 内可见结论 + 4 配置 + 6 指标；无硬编码颜色 |
| P1 | 跑分页（KPI/柱状/折线/面积/明细/步骤） | 20–30 秒跑分全程有进度与阶段；真机 60fps 无掉帧；图表用 `Canvas` 无新依赖 |
| P2 | 诊断页（本地模板 + 依据块） | 8 个预设问题都返回带数值的答案；超范围问题给出差值而非编造 |
| P3 | 长图重绘 + 深色 | 长图不再裁剪；深色切换后无白卡残留；`docs/design.md §7` 同步 |

### 5.4 风险与对策

1. **`ResultScreen` 有 18 个参数**。拆分时会继续膨胀。对策：子页直接接收 `UiState`（或 `HomeUiModel`/`BenchUiModel` 两个不可变视图模型），由 `DeviceFitApp` 做一次映射；不改 `DeviceFitViewModel`。
2. **Canvas 图表在低端机掉帧**。对策：图表数据是 3–5 个点，`Canvas` 里只画路径，不放进 `LazyColumn` 的滚动项里做动画；禁止 `infiniteRepeatable`；深色/浅色切换不重建路径。
3. **深色模式是"半深色"陷阱**。`Color.White` 在 `Panel`、`RecommendationCard`、`VerdictCard` 的胶囊、`MeterRow` 等处硬编码。对策：P0 阶段就先跑一遍 `grep -n "Color(0x\|Color.White"`，全部换成 `MaterialTheme.colorScheme` 或 `DfColors` 语义值，再开始改版式。
4. **`ReportExporter` 是手写 Canvas 布局**，共享 token 后容易出现"页面改了、长图没改"。对策：把字号/间距/色值抽到 `ReportTokens`，并在 P3 用同一份真机数据出图对比；`MAX_HEIGHT` 改动态高度。
5. **AI 诊断的可信度风险**。离线环境无法接 LLM，模板回答一旦被当成"AI 能力"宣传，答辩时会被追问。对策：页面显式标注"本地规则引擎"，每条答案强制带"依据"块与数值来源；`DiagnosisEngine` 单测覆盖 8 个预设问题与 2 个超范围问题。
6. **`minSdk 24` 与字体特性**。`fontFeatureSettings` 在 Compose 走 `Typeface`，API 21+ 支持；`Paint.setFontFeatureSettings` 亦为 API 21+。不需要额外依赖或字体文件。
7. **不改业务逻辑**。结论、阈值、瓶颈文案仍由 `RecommendationEngine` 产出；UI 只做"分组 + 展开"，不新增计算。若需要"余量 = 可用 − 权重 − 预留"，只在 UI 层用现有字段做展示，不写入 `Recommendation`。

### 5.5 关键代码片段（示意，未写入仓库）

Token 与字阶只在一处定义，页面与长图共用：

```kotlin
// ui/theme/Tokens.kt
object DfSpace { val s1 = 4.dp; val s2 = 8.dp; val s3 = 12.dp; val s4 = 16.dp
                 val s5 = 20.dp; val s6 = 24.dp; val s7 = 32.dp }
object DfRadius { val card = 14.dp; val sheet = 18.dp; val btn = 12.dp }

data class DfColors(
    val bg: Color, val surface: Color, val surfaceAlt: Color, val line: Color,
    val ink: Color, val ink2: Color, val muted: Color,
    val primary: Color, val primaryInk: Color, val primarySoft: Color,
    val warn: Color, val danger: Color, val ok: Color
)

val LightDf = DfColors(
    bg = Color(0xFFF4F6F5), surface = Color.White, surfaceAlt = Color(0xFFEDF1EF),
    line = Color(0xFFE4E9E7), ink = Color(0xFF0F1A17), ink2 = Color(0xFF3A4744),
    muted = Color(0xFF5C6B65), primary = Color(0xFF0B6B60), primaryInk = Color(0xFF084E46),
    primarySoft = Color(0xFFE7F3F0), warn = Color(0xFFA65A0B),
    danger = Color(0xFFA82B22), ok = Color(0xFF0B6B60)
)

// ui/theme/Type.kt —— 数字统一 tabular，系统字体自带，无需引字体文件
val DfNumber = TextStyle(fontSize = 34.sp, lineHeight = 38.sp,
    fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
```

图表不引库，一个 `Canvas` 画 3 个点就够（数据量确定，无需动画）：

```kotlin
@Composable
fun RoundBarChart(values: List<Double>, modifier: Modifier = Modifier) {
    val max = (values.maxOrNull() ?: 1.0) * 1.15
    val color = LocalDfColors.current.primary
    Canvas(modifier.fillMaxWidth().height(88.dp)) {
        val baseline = size.height - 14.dp.toPx()
        val slot = size.width / values.size
        values.forEachIndexed { i, v ->
            val h = (v / max * (baseline - 12.dp.toPx())).toFloat()
            drawRoundRect(
                color = color,
                topLeft = Offset(slot * i + slot / 2 - 18.dp.toPx(), baseline - h),
                size = Size(36.dp.toPx(), h),
                cornerRadius = CornerRadius(4.dp.toPx())
            )
            // 柱上数值：drawIntoCanvas + nativeCanvas.drawText，10.5sp + tnum
        }
        drawLine(LocalDfColors.current.line, Offset(0f, baseline), Offset(size.width, baseline))
    }
}
```

导航不引 `navigation-compose`（省依赖 + 省首帧），一个密封类足够：

```kotlin
sealed interface DfScreen { data object Home : DfScreen; data object Bench : DfScreen
                            data object Diagnosis : DfScreen }
// DeviceFitApp 内
AnimatedContent(targetState = screen, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }) { s ->
    when (s) {
        DfScreen.Home -> HomeScreen(state, onOpenBench = { screen = DfScreen.Bench }, ...)
        DfScreen.Bench -> BenchScreen(state, ...)
        DfScreen.Diagnosis -> DiagnosisScreen(state, ...)
    }
}
```

---

## 6. 附录：一眼可查的对照

| 现状 | 改版 | 解决的问题 |
| --- | --- | --- |
| `1.5B · Q4 · 4 线程 · 2048 上下文` 一行文本 | 2×2 带标签配置格 | 首次阅读要解码 |
| 6 行指标表 + 分隔线 | 2×3 指标网格 + 状态点 + 微条 | 权重相同、扫读慢、纵向太长 |
| 4 张同构建议卡（~440dp） | 4 行可展开建议（~220dp）+ "查看全部" | 信息密度、依据可读性、无动作出口 |
| 分段速度拼成字符串 | 4 点折线 + RSS 面积 | 最有说服力的证据没画出来 |
| 不确定进度条 | 4 步 step list + 确定性进度 | 20–30 秒无反馈 |
| 整页错误 | 局部分级降级 | 与 `design.md` 口径冲突 |
| 导出按钮在页尾 | 底部固定操作条 | 首屏可达 |
| 无诊断 | 独立 Tab + 三段式回答 | 把静态依据变成可追问的证据 |
| 仅浅色 | 双 token | 夜间/OLED 可用，且一处切换 |
