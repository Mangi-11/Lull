package io.github.mangi.lull.share

import android.graphics.Bitmap
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.lull.R
import io.github.mangi.lull.settings.SettingsTheme
import kotlinx.coroutines.launch

/**
 * 帖子分享图半透明预览页：
 * - 上方展示与最终导出像素完全一致的直角 X 风格卡片（长帖可滚动预览，导出时完整捕获）；
 * - 下方提供浅色/深色主题、互动数据、翻译模式切换，以及分享 / 保存图片 / 取消操作。
 */
class SharePostActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
        )
        val rawPayload = intent?.getStringExtra(SharePostPayload.EXTRA_PAYLOAD)
        val payload = rawPayload?.let(SharePostPayload::fromJson)
        if (payload == null) {
            finish()
            return
        }

        setContent {
            SettingsTheme {
                SharePostPreviewScreen(
                    payload = payload,
                    onDismiss = ::finish,
                )
            }
        }
    }
}

@Composable
private fun SharePostPreviewScreen(
    payload: SharePostPayload,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val systemDark = isSystemInDarkTheme()
    val chooserTitle = stringResource(R.string.share_chooser_title)

    var cardDarkTheme by remember { mutableStateOf(systemDark) }
    var showStats by remember { mutableStateOf(true) }
    var showWatermark by remember { mutableStateOf(true) }
    var visibleParentCount by remember(payload) {
        mutableStateOf(payload.parentPosts.size.coerceAtMost(1))
    }
    var translationMode by remember(payload) {
        mutableStateOf(
            if (payload.showBilingualDefault) {
                ShareTranslationMode.BILINGUAL
            } else {
                ShareTranslationMode.TRANSLATED
            },
        )
    }
    var bitmaps by remember(payload) { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    var exporting by remember { mutableStateOf(false) }

    val graphicsLayer = rememberGraphicsLayer()

    LaunchedEffect(payload) {
        bitmaps = ShareImageLoader.loadAll(payload)
    }

    suspend fun captureBitmap(): Bitmap? = runCatching {
        graphicsLayer.toImageBitmap().asAndroidBitmap()
    }.getOrNull()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xAD000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { if (!exporting) onDismiss() },
            ),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 中部可滚动预览区
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // 阴影仅作用于外层预览容器，graphicsLayer 内层导出为纯粹直角无阴影矩形
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(elevation = 14.dp, clip = false)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                            )
                            .drawWithContent {
                                graphicsLayer.record {
                                    this@drawWithContent.drawContent()
                                }
                                drawLayer(graphicsLayer)
                            },
                    ) {
                        SharePostCard(
                            payload = payload,
                            bitmaps = bitmaps,
                            darkTheme = cardDarkTheme,
                            showStats = showStats,
                            translationMode = translationMode,
                            visibleParentCount = visibleParentCount,
                            showWatermark = showWatermark,
                        )
                    }
                }
            }

            // 底部控制面板
            ShareControlSheet(
                systemDark = systemDark,
                cardDarkTheme = cardDarkTheme,
                showStats = showStats,
                hasStats = payload.metrics.hasEngagementStats,
                showWatermark = showWatermark,
                availableParentCount = payload.parentPosts.size,
                visibleParentCount = visibleParentCount,
                hasTranslation = payload.hasTranslation,
                translationMode = translationMode,
                exporting = exporting,
                onToggleCardTheme = { cardDarkTheme = !cardDarkTheme },
                onToggleStats = { showStats = !showStats },
                onToggleWatermark = { showWatermark = !showWatermark },
                onCycleParentContext = {
                    val total = payload.parentPosts.size
                    visibleParentCount = if (total <= 0) 0 else (visibleParentCount + 1) % (total + 1)
                },
                onCycleTranslationMode = { translationMode = translationMode.next() },
                onShare = {
                    if (exporting) return@ShareControlSheet
                    exporting = true
                    scope.launch {
                        val bitmap = captureBitmap()
                        if (bitmap == null) {
                            Toast.makeText(context, R.string.share_export_failed, Toast.LENGTH_SHORT).show()
                            exporting = false
                            return@launch
                        }
                        ShareImageExporter.prepareShareIntent(context, bitmap, payload.postId, chooserTitle)
                            .onSuccess { chooserIntent ->
                                context.startActivity(chooserIntent)
                            }
                            .onFailure {
                                Toast.makeText(context, R.string.share_export_failed, Toast.LENGTH_SHORT).show()
                            }
                        exporting = false
                    }
                },
                onSave = {
                    if (exporting) return@ShareControlSheet
                    exporting = true
                    scope.launch {
                        val bitmap = captureBitmap()
                        if (bitmap == null) {
                            Toast.makeText(context, R.string.share_save_failed, Toast.LENGTH_SHORT).show()
                            exporting = false
                            return@launch
                        }
                        ShareImageExporter.saveToGallery(context, bitmap, payload.postId)
                            .onSuccess {
                                Toast.makeText(context, R.string.share_saved_to_gallery, Toast.LENGTH_SHORT).show()
                                onDismiss()
                            }
                            .onFailure {
                                Toast.makeText(context, R.string.share_save_failed, Toast.LENGTH_SHORT).show()
                                exporting = false
                            }
                    }
                },
                onCancel = { if (!exporting) onDismiss() },
            )
        }
    }
}

@Composable
private fun ShareControlSheet(
    systemDark: Boolean,
    cardDarkTheme: Boolean,
    showStats: Boolean,
    hasStats: Boolean,
    showWatermark: Boolean,
    availableParentCount: Int,
    visibleParentCount: Int,
    hasTranslation: Boolean,
    translationMode: ShareTranslationMode,
    exporting: Boolean,
    onToggleCardTheme: () -> Unit,
    onToggleStats: () -> Unit,
    onToggleWatermark: () -> Unit,
    onCycleParentContext: () -> Unit,
    onCycleTranslationMode: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    val sheetBg = if (systemDark) Color(0xFF16181C) else Color(0xFFFFFFFF)
    val primaryText = if (systemDark) Color(0xFFE7E9EA) else Color(0xFF0F1419)
    val secondaryText = if (systemDark) Color(0xFF8B98A5) else Color(0xFF536471)
    val borderColor = if (systemDark) Color(0xFF2F3336) else Color(0xFFCFD9DE)
    val chipSelectedBg = if (systemDark) Color(0xFF2B2F36) else Color(0xFFEFF3F4)
    val accentBlue = Color(0xFF1D9BF0)
    val softBlueBg = if (systemDark) Color(0x291D9BF0) else Color(0x1F1D9BF0)

    Surface(
        color = sheetBg,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            // 样式微调标签栏
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            ) {
                OptionChip(
                    label = stringResource(
                        if (cardDarkTheme) R.string.share_option_dark else R.string.share_option_light,
                    ),
                    selected = true,
                    selectedBg = chipSelectedBg,
                    borderColor = borderColor,
                    textColor = primaryText,
                    onClick = onToggleCardTheme,
                )
                if (hasStats) {
                    OptionChip(
                        label = stringResource(R.string.share_option_stats),
                        selected = showStats,
                        selectedBg = chipSelectedBg,
                        borderColor = borderColor,
                        textColor = if (showStats) primaryText else secondaryText,
                        onClick = onToggleStats,
                    )
                }
                if (availableParentCount > 0) {
                    val contextSelected = visibleParentCount > 0
                    val contextLabel = if (availableParentCount > 1 && visibleParentCount > 0) {
                        stringResource(R.string.share_option_context_count, visibleParentCount)
                    } else {
                        stringResource(R.string.share_option_context)
                    }
                    OptionChip(
                        label = contextLabel,
                        selected = contextSelected,
                        selectedBg = chipSelectedBg,
                        borderColor = borderColor,
                        textColor = if (contextSelected) primaryText else secondaryText,
                        onClick = onCycleParentContext,
                    )
                }
                if (hasTranslation) {
                    val modeRes = when (translationMode) {
                        ShareTranslationMode.BILINGUAL -> R.string.share_option_translation_bilingual
                        ShareTranslationMode.TRANSLATED -> R.string.share_option_translation_translated
                        ShareTranslationMode.ORIGINAL -> R.string.share_option_translation_original
                    }
                    OptionChip(
                        label = stringResource(modeRes),
                        selected = true,
                        selectedBg = chipSelectedBg,
                        borderColor = borderColor,
                        textColor = primaryText,
                        onClick = onCycleTranslationMode,
                    )
                }
                OptionChip(
                    label = stringResource(R.string.share_option_watermark),
                    selected = showWatermark,
                    selectedBg = chipSelectedBg,
                    borderColor = borderColor,
                    textColor = if (showWatermark) primaryText else secondaryText,
                    onClick = onToggleWatermark,
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 分享 + 保存图片 主操作行
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(softBlueBg)
                        .clickable(enabled = !exporting, onClick = onShare),
                    contentAlignment = Alignment.Center,
                ) {
                    if (exporting) {
                        CircularProgressIndicator(
                            color = accentBlue,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ShareActionGlyph(color = accentBlue, modifier = Modifier.size(18.dp))
                            Text(
                                text = stringResource(R.string.share_action_share),
                                color = accentBlue,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(accentBlue)
                        .clickable(enabled = !exporting, onClick = onSave),
                    contentAlignment = Alignment.Center,
                ) {
                    if (exporting) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SaveImageGlyph(color = Color.White, modifier = Modifier.size(18.dp))
                            Text(
                                text = stringResource(R.string.share_action_save),
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 取消按钮
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(23.dp))
                    .border(BorderStroke(1.dp, borderColor), RoundedCornerShape(23.dp))
                    .clickable(enabled = !exporting, onClick = onCancel),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.share_action_cancel),
                    color = primaryText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun OptionChip(
    label: String,
    selected: Boolean,
    selectedBg: Color,
    borderColor: Color,
    textColor: Color,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) selectedBg else Color.Transparent)
            .border(BorderStroke(1.dp, if (selected) Color.Transparent else borderColor), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun ShareActionGlyph(color: Color, modifier: Modifier) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = size.minDimension * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val cx = size.width * 0.5f
        drawLine(color, Offset(cx, size.height * 0.62f), Offset(cx, size.height * 0.16f), stroke.width, StrokeCap.Round)
        drawLine(color, Offset(cx, size.height * 0.16f), Offset(size.width * 0.28f, size.height * 0.38f), stroke.width, StrokeCap.Round)
        drawLine(color, Offset(cx, size.height * 0.16f), Offset(size.width * 0.72f, size.height * 0.38f), stroke.width, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.20f, size.height * 0.56f), Offset(size.width * 0.20f, size.height * 0.84f), stroke.width, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.20f, size.height * 0.84f), Offset(size.width * 0.80f, size.height * 0.84f), stroke.width, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.80f, size.height * 0.84f), Offset(size.width * 0.80f, size.height * 0.56f), stroke.width, StrokeCap.Round)
    }
}

@Composable
private fun SaveImageGlyph(color: Color, modifier: Modifier) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = size.minDimension * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val pad = size.minDimension * 0.14f
        drawRoundRect(
            color = color,
            topLeft = Offset(pad, pad),
            size = androidx.compose.ui.geometry.Size(size.width - pad * 2f, size.height - pad * 2f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.minDimension * 0.12f),
            style = stroke,
        )
        drawCircle(
            color = color,
            radius = size.minDimension * 0.08f,
            center = Offset(size.width * 0.35f, size.height * 0.38f),
        )
        drawLine(color, Offset(size.width * 0.22f, size.height * 0.74f), Offset(size.width * 0.44f, size.height * 0.54f), stroke.width, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.44f, size.height * 0.54f), Offset(size.width * 0.58f, size.height * 0.66f), stroke.width, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.58f, size.height * 0.66f), Offset(size.width * 0.70f, size.height * 0.52f), stroke.width, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.70f, size.height * 0.52f), Offset(size.width * 0.80f, size.height * 0.68f), stroke.width, StrokeCap.Round)
    }
}
