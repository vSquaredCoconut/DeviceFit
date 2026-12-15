package com.devicefit.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devicefit.app.Format
import com.devicefit.app.GgufModelInfo
import com.devicefit.app.ui.components.DfButton
import com.devicefit.app.ui.components.DfCard
import com.devicefit.app.ui.components.DfSectionHeader
import com.devicefit.app.ui.theme.DfRadius
import com.devicefit.app.ui.theme.DfSpace
import com.devicefit.app.ui.theme.DfType
import com.devicefit.app.ui.theme.LocalDfColors

/**
 * 模型与参数页（06b）的本地配置。
 *
 * 只活在展示层：当前还没有接进 DeviceFitViewModel，跑分仍用 RecommendationEngine 的值。
 * 等接入时由 MainScreen 把这两个字段传给 runBenchmark / runLongBenchmark。
 */
data class ModelRunConfig(
    val threads: Int,
    val context: Int
)

val ModelRunConfigSaver: Saver<ModelRunConfig, Any> = listSaver<ModelRunConfig, Int>(
    save = { listOf(it.threads, it.context) },
    restore = { ModelRunConfig(it[0], it[1]) }
)

/**
 * 模型与参数页：模型卡 + 4 项运行参数 + 后果卡 + 底部固定主按钮。
 *
 * 页面自己用 rememberSaveable 持有选择，保存只回调 [onSave] 并交给调用方决定去留；
 * 不读也不写 ViewModel。量化由 .gguf 文件决定，只展示不可改。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelSettingsScreen(
    model: GgufModelInfo?,
    availableRamBytes: Long,
    cpuCores: Int,
    maxContextTokens: Int,
    recommended: ModelRunConfig,
    initial: ModelRunConfig,
    onPickModel: () -> Unit,
    onBack: () -> Unit,
    onSave: (ModelRunConfig) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalDfColors.current
    var threads by rememberSaveable { mutableIntStateOf(initial.threads) }
    var context by rememberSaveable { mutableIntStateOf(initial.context) }
    var sheet by remember { mutableStateOf<SheetKind?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    BackHandler(enabled = sheet == null) { onBack() }

    val kvBytes = model?.let { it.kvBytesPerToken() * context.toLong() } ?: 0L
    val contextLabel = contextLabel(context)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = DfSpace.gutter)
                .padding(top = DfSpace.s4),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BackButton(onBack = onBack)
            Spacer(Modifier.width(10.dp))
            Text(
                text = "模型与参数",
                modifier = Modifier.weight(1f),
                style = DfType.h2,
                color = colors.ink
            )
            Text(
                text = "恢复推荐",
                style = DfType.label,
                color = colors.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(DfRadius.inner))
                    .clickable {
                        threads = recommended.threads
                        context = recommended.context
                    }
                    .padding(horizontal = DfSpace.s2, vertical = DfSpace.s1)
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = DfSpace.gutter)
                .padding(bottom = DfSpace.s5)
        ) {
            if (model == null) {
                Spacer(Modifier.height(DfSpace.s4))
                DfCard {
                    Column(modifier = Modifier.padding(DfSpace.s4)) {
                        Text(text = "还没有选择模型", style = DfType.h2, color = colors.ink)
                        Spacer(Modifier.height(DfSpace.s1))
                        Text(
                            text = "先选一个 .gguf 文件，页面才能按文件里的层数、KV 头与量化估算内存。",
                            style = DfType.caption,
                            color = colors.ink2
                        )
                        Spacer(Modifier.height(DfSpace.s3))
                        DfButton(text = "选择 GGUF 模型", onClick = onPickModel)
                    }
                }
                Spacer(Modifier.height(DfSpace.s4))
                Text(
                    text = "应用没有网络权限，模型只能从本机导入，不做下载。",
                    style = DfType.micro,
                    color = colors.muted
                )
            } else {
                Spacer(Modifier.height(DfSpace.s2))
                ModelCard(model = model, onPickModel = onPickModel)

                DfSectionHeader(title = "运行参数", trailing = "3 项可改")
                DfCard {
                    SettingRow(
                        title = "线程数",
                        description = "${cpuCores} 核留一半给系统，再多收益小、易掉频",
                        value = "$threads",
                        onClick = { sheet = SheetKind.Threads }
                    )
                    RowDivider()
                    SettingRow(
                        title = "上下文",
                        description = "决定 KV cache 占用与长对话上限",
                        value = contextLabel,
                        onClick = { sheet = SheetKind.Context }
                    )
                    RowDivider()
                    SettingRow(
                        title = "后端",
                        description = "v0.8 不启用 Vulkan，只有 CPU",
                        value = "CPU"
                    )
                    RowDivider()
                    SettingRow(
                        title = "量化",
                        description = "由 gguf 文件决定，应用内不可改",
                        value = model.quantLabel,
                        badge = "只读"
                    )
                }

                DfSectionHeader(title = "这组参数的后果", trailing = "按 $contextLabel")
                DfCard {
                    InfoRow(label = "KV cache（$contextLabel）", value = kvText(kvBytes))
                    RowDivider()
                    InfoRow(label = "权重占内存", value = Format.bytes(model.weightBytes))
                }
                Spacer(Modifier.height(DfSpace.s2))
                Text(
                    text = "可用内存 ${Format.bytes(availableRamBytes)}；改参数只影响下一次跑分，不改结论规则表。",
                    style = DfType.caption,
                    color = colors.ink2
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bg)
        ) {
            HorizontalDivider(color = colors.line)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DfSpace.gutter)
                    .padding(top = DfSpace.s3, bottom = DfSpace.s3)
            ) {
                DfButton(
                    text = "保存并复测",
                    enabled = model != null,
                    onClick = { onSave(ModelRunConfig(threads = threads, context = context)) }
                )
                Spacer(Modifier.height(DfSpace.s2))
                Text(
                    text = "导入的模型只读，不改写、不上传",
                    modifier = Modifier.fillMaxWidth(),
                    style = DfType.micro,
                    color = colors.muted,
                    textAlign = TextAlign.Center
                )
            }
        }
    }

    val kind = sheet
    if (kind != null) {
        val choices = when (kind) {
            SheetKind.Threads -> threadChoices(threads = threads, recommended = recommended.threads, cpuCores = cpuCores)
            SheetKind.Context -> contextChoices(
                model = model,
                recommended = recommended.context,
                maxContextTokens = maxContextTokens
            )
        }
        ChoiceSheet(
            title = if (kind == SheetKind.Threads) "线程数" else "上下文长度",
            subtitle = if (kind == SheetKind.Threads) {
                "线程越多越快，但占满核心会掉频；默认留一半给系统。"
            } else {
                val per1k = model?.kvBytesPerToken()?.times(1024) ?: 0L
                val cost = if (per1k > 0L) "每 1K token ≈ ${Format.bytes(per1k)} KV" else "文件缺少层数信息，KV 无法估算"
                "$cost · 可用 ${Format.bytes(availableRamBytes)}"
            },
            choices = choices,
            initial = if (kind == SheetKind.Threads) threads else context,
            onDismiss = { sheet = null },
            onConfirm = {
                if (kind == SheetKind.Threads) threads = it else context = it
                sheet = null
            },
            sheetState = sheetState
        )
    }
}

private enum class SheetKind { Threads, Context }

private data class Choice(
    val value: Int,
    val label: String,
    val note: String,
    val badge: String? = null,
    val warn: Boolean = false
)

@Composable
private fun ModelCard(model: GgufModelInfo, onPickModel: () -> Unit) {
    val colors = LocalDfColors.current
    DfCard {
        Row(modifier = Modifier.padding(DfSpace.s3)) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(colors.surfaceAlt)
                    .border(1.dp, colors.lineStrong, RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(text = "GGUF", style = DfType.micro, color = colors.primary)
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = model.fileName,
                    style = DfType.body.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Row {
                    TagChip(Format.params(model.parameterCount))
                    Spacer(Modifier.width(5.dp))
                    TagChip(model.quantLabel)
                    quantBitNote(model.quantLabel)?.let {
                        Spacer(Modifier.width(5.dp))
                        TagChip(it)
                    }
                    Spacer(Modifier.width(5.dp))
                    TagChip(Format.bytes(model.fileSizeBytes), muted = true)
                }
                Spacer(Modifier.height(DfSpace.s1))
                Text(
                    text = "${model.blockCount} 层 · ${model.headCountKv} KV 头 · head_dim ${model.headDim} · 读文件得出",
                    style = DfType.micro,
                    color = colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        RowDivider()
        SettingRow(
            title = "更换模型",
            description = "从本机选择 .gguf 文件，不做下载",
            value = "选择文件",
            onClick = onPickModel
        )
    }
}

@Composable
private fun SettingRow(
    title: String,
    description: String,
    value: String,
    onClick: (() -> Unit)? = null,
    badge: String? = null
) {
    val colors = LocalDfColors.current
    val clickModifier = onClick?.let { callback -> Modifier.clickable { callback() } } ?: Modifier
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(clickModifier)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = DfType.body, color = colors.ink)
            Spacer(Modifier.height(2.dp))
            Text(text = description, style = DfType.micro, color = colors.muted)
        }
        Spacer(Modifier.width(DfSpace.s2))
        Text(
            text = value,
            style = DfType.body.copy(fontWeight = FontWeight.SemiBold),
            color = if (onClick != null) colors.primary else colors.muted,
            maxLines = 1
        )
        if (badge != null) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = badge,
                style = DfType.micro,
                color = colors.muted,
                modifier = Modifier
                    .clip(RoundedCornerShape(DfRadius.pill))
                    .border(1.dp, colors.line, RoundedCornerShape(DfRadius.pill))
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            )
        } else if (onClick != null) {
            Spacer(Modifier.width(6.dp))
            Text(text = "›", style = DfType.body, color = colors.lineStrong)
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val colors = LocalDfColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = DfType.caption,
            color = colors.ink2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(text = value, style = DfType.numberSmall, color = colors.ink, maxLines = 1)
    }
}

@Composable
private fun TagChip(text: String, muted: Boolean = false) {
    val colors = LocalDfColors.current
    Text(
        text = text,
        style = DfType.micro,
        color = if (muted) colors.muted else colors.primaryInk,
        modifier = Modifier
            .clip(RoundedCornerShape(DfRadius.pill))
            .background(if (muted) colors.surfaceAlt else colors.primarySoft)
            .border(
                1.dp,
                if (muted) colors.line else colors.primaryLine,
                RoundedCornerShape(DfRadius.pill)
            )
            .padding(horizontal = 7.dp, vertical = 2.dp)
    )
}

@Composable
private fun RowDivider() {
    val colors = LocalDfColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(colors.line)
    )
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    val colors = LocalDfColors.current
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(DfRadius.inner))
            .border(1.dp, colors.line, RoundedCornerShape(DfRadius.inner))
            .clickable { onBack() },
        contentAlignment = Alignment.Center
    ) {
        Text(text = "‹", fontSize = 15.sp, color = colors.ink)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChoiceSheet(
    title: String,
    subtitle: String,
    choices: List<Choice>,
    initial: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
    sheetState: androidx.compose.material3.SheetState
) {
    val colors = LocalDfColors.current
    var pending by remember { mutableIntStateOf(initial) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.ink
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = DfSpace.s5)
                .padding(bottom = DfSpace.s5)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = title, modifier = Modifier.weight(1f), style = DfType.h2, color = colors.ink)
                Text(
                    text = "取消",
                    style = DfType.label,
                    color = colors.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(DfRadius.inner))
                        .clickable { onDismiss() }
                        .padding(horizontal = DfSpace.s2, vertical = DfSpace.s1)
                )
            }
            Spacer(Modifier.height(DfSpace.s1))
            Text(text = subtitle, style = DfType.micro, color = colors.muted)
            Spacer(Modifier.height(DfSpace.s1))
            choices.forEach { choice ->
                ChoiceRow(
                    choice = choice,
                    selected = choice.value == pending,
                    onClick = { pending = choice.value }
                )
            }
            HorizontalDivider(color = colors.line)
            Spacer(Modifier.height(DfSpace.s3))
            DfButton(text = "确定", onClick = { onConfirm(pending) })
        }
    }
}

@Composable
private fun ChoiceRow(choice: Choice, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalDfColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(CircleShape)
                .background(if (selected) colors.primary else Color.Transparent)
                .border(1.dp, if (selected) colors.primary else colors.lineStrong, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(colors.primaryOn)
                )
            }
        }
        Spacer(Modifier.width(DfSpace.s3))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = choice.label, style = DfType.body, color = colors.ink)
            Spacer(Modifier.height(1.dp))
            Text(text = choice.note, style = DfType.micro, color = colors.muted)
        }
        if (choice.badge != null) {
            Spacer(Modifier.width(DfSpace.s2))
            Text(
                text = choice.badge,
                style = DfType.micro,
                color = if (choice.warn) colors.danger else colors.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(DfRadius.pill))
                    .background(if (choice.warn) colors.dangerSoft else colors.primarySoft)
                    .border(
                        1.dp,
                        if (choice.warn) colors.line else colors.primaryLine,
                        RoundedCornerShape(DfRadius.pill)
                    )
                    .padding(horizontal = 7.dp, vertical = 1.dp)
            )
        }
    }
}

private fun threadChoices(threads: Int, recommended: Int, cpuCores: Int): List<Choice> {
    val maxThreads = cpuCores.coerceAtLeast(1)
    val values = listOf(2, 3, 4, 6, 8)
        .filter { it <= maxThreads }
        .ifEmpty { listOf(1) }
        .toMutableList()
    if (threads in 1..maxThreads && threads !in values) {
        values.add(threads)
        values.sort()
    }
    return values.map { value ->
        Choice(
            value = value,
            label = "$value 线程",
            note = when (value) {
                1 -> "单核，只适合应急"
                2 -> "省电，适合长时间生成"
                3 -> "小内存机器的折中"
                4 -> "留一半核心给系统"
                6 -> "短时间冲刺，发热更高"
                else -> "全部核心，容易掉频"
            },
            badge = if (value == recommended) "推荐" else null
        )
    }
}

private fun contextChoices(
    model: GgufModelInfo?,
    recommended: Int,
    maxContextTokens: Int
): List<Choice> {
    val kvPerToken = model?.kvBytesPerToken() ?: 0L
    return listOf(512, 1024, 2048, 4096, 8192, 32768).map { tokens ->
        val overBudget = maxContextTokens > 0 && tokens > maxContextTokens
        val tier = when (tokens) {
            512 -> "只够单轮短问答"
            1024 -> "两三轮对话"
            2048 -> "长序列实测就在这档"
            4096 -> "余量够，末段略慢"
            8192 -> "占用上升，易被回收"
            else -> "文件声明的上限档"
        }
        val note = "${kvText(kvPerToken * tokens.toLong())} · " +
            if (overBudget) "超出余量，不建议" else tier
        Choice(
            value = tokens,
            label = contextLabel(tokens),
            note = note,
            badge = when {
                overBudget -> "不建议"
                tokens == recommended -> "推荐"
                else -> null
            },
            warn = overBudget
        )
    }
}

private fun contextLabel(tokens: Int): String =
    if (tokens >= 1024 && tokens % 1024 == 0) "${tokens / 1024}K" else "$tokens"

private fun kvText(bytes: Long): String =
    if (bytes > 0L) "≈ ${Format.bytes(bytes)}" else "无法估算"

private fun quantBitNote(label: String): String? {
    if (!label.startsWith("Q")) return null
    val bits = label.getOrNull(1)?.takeIf { it.isDigit() } ?: return null
    return "$bits-bit"
}
