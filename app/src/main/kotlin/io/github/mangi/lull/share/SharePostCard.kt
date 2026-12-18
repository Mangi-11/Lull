package io.github.mangi.lull.share

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.lull.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ShareTranslationMode {
    BILINGUAL,
    TRANSLATED,
    ORIGINAL,
    ;

    fun next(): ShareTranslationMode = when (this) {
        BILINGUAL -> TRANSLATED
        TRANSLATED -> ORIGINAL
        ORIGINAL -> BILINGUAL
    }
}

private data class CardPalette(
    val background: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val originalSubText: Color,
    val accent: Color,
    val divider: Color,
    val quoteBorder: Color,
    val threadLine: Color,
    val mediaPlaceholder: Color,
    val avatarBorder: Color,
)

private val LightCardPalette = CardPalette(
    background = Color(0xFFFFFFFF),
    primaryText = Color(0xFF0F1419),
    secondaryText = Color(0xFF536471),
    originalSubText = Color(0xFF536471),
    accent = Color(0xFF1D9BF0),
    divider = Color(0xFFE6ECF0),
    quoteBorder = Color(0xFFCFD9DE),
    threadLine = Color(0xFFCFD9DE),
    mediaPlaceholder = Color(0xFFEFF3F4),
    avatarBorder = Color(0x14000000),
)

private val DarkCardPalette = CardPalette(
    background = Color(0xFF000000),
    primaryText = Color(0xFFE7E9EA),
    secondaryText = Color(0xFF71767B),
    originalSubText = Color(0xFF8B98A5),
    accent = Color(0xFF1D9BF0),
    divider = Color(0xFF2F3336),
    quoteBorder = Color(0xFF2F3336),
    threadLine = Color(0xFF333639),
    mediaPlaceholder = Color(0xFF16181C),
    avatarBorder = Color(0x26FFFFFF),
)

private val ENTITY_REGEX = Regex(
    """(?:https?://\S+)|(?:(?<=^|[\s(])[@#\$][\p{L}\p{N}_]+)""",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SharePostCard(
    payload: SharePostPayload,
    bitmaps: Map<String, Bitmap>,
    darkTheme: Boolean,
    showStats: Boolean,
    translationMode: ShareTranslationMode,
    visibleParentCount: Int = 0,
    showWatermark: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val palette = if (darkTheme) DarkCardPalette else LightCardPalette
    val visibleParents = remember(payload.parentPosts, visibleParentCount) {
        if (visibleParentCount > 0) payload.parentPosts.takeLast(visibleParentCount) else emptyList()
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.background)
            .padding(horizontal = 20.dp, vertical = 20.dp),
    ) {
        // 可选：上方原帖/上文（带 X 原生竖向连接线）
        visibleParents.forEachIndexed { index, parent ->
            ParentThreadPostRow(
                parent = parent,
                bitmaps = bitmaps,
                translationMode = translationMode,
                showBrandMark = index == 0,
                palette = palette,
            )
        }

        // 主贴作者行 + 右上角 X 徽标（无上文时显示于主贴右上角）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AuthorAvatar(
                bitmap = payload.authorAvatarUrl?.let(bitmaps::get),
                fallbackName = payload.authorName.ifBlank { payload.authorHandle },
                size = 44.dp,
                isSquare = payload.isSquareAvatar,
                palette = palette,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = payload.authorName.ifBlank { payload.authorHandle },
                        color = palette.primaryText,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 20.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (payload.verifiedType != ShareVerifiedType.NONE) {
                        VerifiedBadge(type = payload.verifiedType, size = 16.dp)
                    }
                }
                if (payload.authorHandle.isNotBlank()) {
                    Text(
                        text = "@${payload.authorHandle}",
                        color = palette.secondaryText,
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (visibleParents.isEmpty()) {
                Spacer(modifier = Modifier.width(10.dp))
                XBrandMark(
                    color = palette.primaryText,
                    modifier = Modifier
                        .align(Alignment.Top)
                        .padding(top = 2.dp)
                        .size(20.dp),
                )
            }
        }

        // 正文与翻译区域
        PostTextBlock(
            originalText = payload.text,
            translatedText = payload.translatedText,
            translationMode = translationMode,
            palette = palette,
            isQuoted = false,
        )

        // 主贴媒体
        if (payload.media.isNotEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            MediaGrid(
                items = payload.media.take(4),
                bitmaps = bitmaps,
                cornerRadius = 12.dp,
                palette = palette,
            )
        }

        // 引用贴
        payload.quotedPost?.let { quoted ->
            Spacer(modifier = Modifier.height(12.dp))
            QuotedPostCard(
                quoted = quoted,
                bitmaps = bitmaps,
                translationMode = translationMode,
                palette = palette,
            )
        }

        // 发布时间与查看数
        val timestampText = remember(payload.timestampEpochMillis) {
            payload.timestampEpochMillis?.let(::formatTimestamp)
        }
        val viewsCount = payload.metrics.views?.takeIf { it > 0L }
        if (timestampText != null || viewsCount != null) {
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                val metaLine = buildAnnotatedString {
                    if (timestampText != null) {
                        withStyle(SpanStyle(color = palette.secondaryText)) {
                            append(timestampText)
                        }
                    }
                    if (timestampText != null && viewsCount != null) {
                        withStyle(SpanStyle(color = palette.secondaryText)) {
                            append(" · ")
                        }
                    }
                    if (viewsCount != null) {
                        val formatted = formatCompactCount(viewsCount)
                        val viewsTemplate = stringResource(R.string.share_card_views, formatted)
                        val numberIndex = viewsTemplate.indexOf(formatted)
                        if (numberIndex >= 0) {
                            withStyle(SpanStyle(color = palette.secondaryText)) {
                                append(viewsTemplate.substring(0, numberIndex))
                            }
                            withStyle(SpanStyle(color = palette.primaryText, fontWeight = FontWeight.Bold)) {
                                append(formatted)
                            }
                            withStyle(SpanStyle(color = palette.secondaryText)) {
                                append(viewsTemplate.substring(numberIndex + formatted.length))
                            }
                        } else {
                            withStyle(SpanStyle(color = palette.secondaryText)) {
                                append(viewsTemplate)
                            }
                        }
                    }
                }
                Text(
                    text = metaLine,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                )
            }
        }

        // 互动数据栏
        if (showStats && payload.metrics.hasEngagementStats) {
            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(palette.divider),
            )
            Spacer(modifier = Modifier.height(11.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                payload.metrics.replies?.takeIf { it > 0L }?.let { count ->
                    MetricStatText(count, R.string.share_card_replies, palette)
                }
                payload.metrics.reposts?.takeIf { it > 0L }?.let { count ->
                    MetricStatText(count, R.string.share_card_reposts, palette)
                }
                payload.metrics.likes?.takeIf { it > 0L }?.let { count ->
                    MetricStatText(count, R.string.share_card_likes, palette)
                }
                payload.metrics.bookmarks?.takeIf { it > 0L }?.let { count ->
                    MetricStatText(count, R.string.share_card_bookmarks, palette)
                }
            }
        }

        // 可选：极简底部水印
        if (showWatermark) {
            Spacer(modifier = Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(palette.divider),
            )
            Spacer(modifier = Modifier.height(12.dp))
            val leftLabel = buildAnnotatedString {
                withStyle(SpanStyle(color = palette.secondaryText)) {
                    append("Shared by ")
                }
                withStyle(SpanStyle(color = palette.accent, fontWeight = FontWeight.SemiBold)) {
                    append("Lull")
                }
                withStyle(SpanStyle(color = palette.secondaryText)) {
                    append(" · ")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = leftLabel,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
                Icon(
                    imageVector = GithubMarkIcon,
                    contentDescription = null,
                    tint = palette.secondaryText,
                    modifier = Modifier.size(13.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Mangi-11/Lull",
                    color = palette.secondaryText,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
        }
    }
}

@Composable
private fun ParentThreadPostRow(
    parent: ShareParentPost,
    bitmaps: Map<String, Bitmap>,
    translationMode: ShareTranslationMode,
    showBrandMark: Boolean,
    palette: CardPalette,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
    ) {
        Column(
            modifier = Modifier
                .width(44.dp)
                .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AuthorAvatar(
                bitmap = parent.authorAvatarUrl?.let(bitmaps::get),
                fallbackName = parent.authorName.ifBlank { parent.authorHandle },
                size = 44.dp,
                isSquare = parent.isSquareAvatar,
                palette = palette,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .weight(1f)
                    .clip(RoundedCornerShape(1.dp))
                    .background(palette.threadLine),
            )
            Spacer(modifier = Modifier.height(4.dp))
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = 16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = parent.authorName.ifBlank { parent.authorHandle },
                        color = palette.primaryText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (parent.verifiedType != ShareVerifiedType.NONE) {
                        Spacer(modifier = Modifier.width(3.dp))
                        VerifiedBadge(type = parent.verifiedType, size = 15.dp)
                    }
                    if (parent.authorHandle.isNotBlank()) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "@${parent.authorHandle}",
                            color = palette.secondaryText,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (showBrandMark) {
                    Spacer(modifier = Modifier.width(8.dp))
                    XBrandMark(
                        color = palette.primaryText,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            PostTextBlock(
                originalText = parent.text,
                translatedText = parent.translatedText,
                translationMode = translationMode,
                palette = palette,
                isQuoted = true,
                topSpacing = 4.dp,
            )

            if (parent.media.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                MediaGrid(
                    items = parent.media.take(4),
                    bitmaps = bitmaps,
                    cornerRadius = 12.dp,
                    palette = palette,
                )
            }

            parent.quotedPost?.let { quoted ->
                Spacer(modifier = Modifier.height(8.dp))
                QuotedPostCard(
                    quoted = quoted,
                    bitmaps = bitmaps,
                    translationMode = translationMode,
                    palette = palette,
                )
            }
        }
    }
}

@Composable
private fun PostTextBlock(
    originalText: String,
    translatedText: String?,
    translationMode: ShareTranslationMode,
    palette: CardPalette,
    isQuoted: Boolean,
    topSpacing: Dp = if (isQuoted) 6.dp else 13.dp,
) {
    val cleanOriginal = originalText.trim()
    val cleanTranslated = translatedText?.trim()?.takeIf { it.isNotEmpty() }
    val showTranslated = cleanTranslated != null && translationMode != ShareTranslationMode.ORIGINAL
    val showOriginal = cleanOriginal.isNotEmpty() &&
        (!showTranslated || translationMode == ShareTranslationMode.BILINGUAL)

    if (!showTranslated && !showOriginal) return

    val primaryFontSize = if (isQuoted) 14.5.sp else 16.5.sp
    val primaryLineHeight = if (isQuoted) 20.5.sp else 23.5.sp
    val secondaryFontSize = if (isQuoted) 13.5.sp else 15.sp
    val secondaryLineHeight = if (isQuoted) 19.sp else 21.5.sp

    Spacer(modifier = Modifier.height(topSpacing))

    if (showTranslated) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            GrokMiniIcon(color = palette.secondaryText, modifier = Modifier.size(13.dp))
            Text(
                text = stringResource(R.string.share_card_translated_by_grok),
                color = palette.secondaryText,
                fontSize = 12.5.sp,
                lineHeight = 16.sp,
            )
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = remember(cleanTranslated, palette.accent) {
                highlightEntities(cleanTranslated, palette.accent)
            },
            color = palette.primaryText,
            fontSize = primaryFontSize,
            lineHeight = primaryLineHeight,
        )
    }

    if (showOriginal) {
        if (showTranslated) {
            Spacer(modifier = Modifier.height(if (isQuoted) 6.dp else 9.dp))
        }
        val color = if (showTranslated) palette.originalSubText else palette.primaryText
        val fontSize = if (showTranslated) secondaryFontSize else primaryFontSize
        val lineHeight = if (showTranslated) secondaryLineHeight else primaryLineHeight
        Text(
            text = remember(cleanOriginal, palette.accent) {
                highlightEntities(cleanOriginal, palette.accent)
            },
            color = color,
            fontSize = fontSize,
            lineHeight = lineHeight,
        )
    }
}

@Composable
private fun QuotedPostCard(
    quoted: ShareQuotedPost,
    bitmaps: Map<String, Bitmap>,
    translationMode: ShareTranslationMode,
    palette: CardPalette,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(BorderStroke(1.dp, palette.quoteBorder), shape)
            .padding(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            AuthorAvatar(
                bitmap = quoted.authorAvatarUrl?.let(bitmaps::get),
                fallbackName = quoted.authorName.ifBlank { quoted.authorHandle },
                size = 20.dp,
                isSquare = quoted.isSquareAvatar,
                palette = palette,
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = quoted.authorName.ifBlank { quoted.authorHandle },
                color = palette.primaryText,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (quoted.verifiedType != ShareVerifiedType.NONE) {
                Spacer(modifier = Modifier.width(3.dp))
                VerifiedBadge(type = quoted.verifiedType, size = 14.dp)
            }
            if (quoted.authorHandle.isNotBlank()) {
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "@${quoted.authorHandle}",
                    color = palette.secondaryText,
                    fontSize = 13.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        PostTextBlock(
            originalText = quoted.text,
            translatedText = quoted.translatedText,
            translationMode = translationMode,
            palette = palette,
            isQuoted = true,
        )

        if (quoted.media.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            MediaGrid(
                items = quoted.media.take(4),
                bitmaps = bitmaps,
                cornerRadius = 8.dp,
                palette = palette,
            )
        }
    }
}

@Composable
private fun MediaGrid(
    items: List<ShareMediaItem>,
    bitmaps: Map<String, Bitmap>,
    cornerRadius: Dp,
    palette: CardPalette,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val gap = 2.dp
    val containerModifier = Modifier
        .fillMaxWidth()
        .clip(shape)
        .border(BorderStroke(0.5.dp, palette.avatarBorder), shape)

    when (items.size) {
        1 -> {
            val item = items[0]
            val ratio = item.aspectRatio.coerceIn(0.75f, 2.2f)
            MediaTile(
                item = item,
                bitmap = bitmaps[item.url],
                palette = palette,
                modifier = containerModifier.aspectRatio(ratio),
            )
        }
        2 -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy(gap),
                modifier = containerModifier.aspectRatio(16f / 9f),
            ) {
                MediaTile(items[0], bitmaps[items[0].url], palette, Modifier.weight(1f).fillMaxHeight())
                MediaTile(items[1], bitmaps[items[1].url], palette, Modifier.weight(1f).fillMaxHeight())
            }
        }
        3 -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy(gap),
                modifier = containerModifier.aspectRatio(16f / 10f),
            ) {
                MediaTile(items[0], bitmaps[items[0].url], palette, Modifier.weight(1f).fillMaxHeight())
                Column(
                    verticalArrangement = Arrangement.spacedBy(gap),
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) {
                    MediaTile(items[1], bitmaps[items[1].url], palette, Modifier.weight(1f).fillMaxWidth())
                    MediaTile(items[2], bitmaps[items[2].url], palette, Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
        else -> {
            Column(
                verticalArrangement = Arrangement.spacedBy(gap),
                modifier = containerModifier.aspectRatio(16f / 10f),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) {
                    MediaTile(items[0], bitmaps[items[0].url], palette, Modifier.weight(1f).fillMaxHeight())
                    MediaTile(items[1], bitmaps[items[1].url], palette, Modifier.weight(1f).fillMaxHeight())
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) {
                    MediaTile(items[2], bitmaps[items[2].url], palette, Modifier.weight(1f).fillMaxHeight())
                    MediaTile(items[3], bitmaps[items[3].url], palette, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun MediaTile(
    item: ShareMediaItem,
    bitmap: Bitmap?,
    palette: CardPalette,
    modifier: Modifier,
) {
    Box(
        modifier = modifier.background(palette.mediaPlaceholder),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (item.isVideo) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color(0xCC1D9BF0))
                    .border(BorderStroke(2.dp, Color.White), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(18.dp)) {
                    val path = Path().apply {
                        moveTo(size.width * 0.25f, size.height * 0.14f)
                        lineTo(size.width * 0.88f, size.height * 0.50f)
                        lineTo(size.width * 0.25f, size.height * 0.86f)
                        close()
                    }
                    drawPath(path, Color.White)
                }
            }
            item.durationMillis?.takeIf { it > 0L }?.let { millis ->
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xB8000000))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = formatDuration(millis),
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        } else if (item.isGif) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xB8000000))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "GIF",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun AuthorAvatar(
    bitmap: Bitmap?,
    fallbackName: String,
    size: Dp,
    isSquare: Boolean,
    palette: CardPalette,
) {
    val shape = if (isSquare) RoundedCornerShape(size * 0.18f) else CircleShape
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(palette.mediaPlaceholder)
            .border(BorderStroke(0.5.dp, palette.avatarBorder), shape),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            val initial = fallbackName.trim().firstOrNull()?.uppercaseChar()?.toString().orEmpty()
            Text(
                text = initial,
                color = palette.secondaryText,
                fontSize = (size.value * 0.42f).sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun MetricStatText(count: Long, templateRes: Int, palette: CardPalette) {
    val formatted = formatCompactCount(count)
    val template = stringResource(templateRes, formatted)
    val index = template.indexOf(formatted)
    val styled = buildAnnotatedString {
        if (index >= 0) {
            withStyle(SpanStyle(color = palette.secondaryText)) { append(template.substring(0, index)) }
            withStyle(SpanStyle(color = palette.primaryText, fontWeight = FontWeight.Bold)) { append(formatted) }
            withStyle(SpanStyle(color = palette.secondaryText)) { append(template.substring(index + formatted.length)) }
        } else {
            withStyle(SpanStyle(color = palette.secondaryText)) { append(template) }
        }
    }
    Text(text = styled, fontSize = 14.sp, lineHeight = 18.sp)
}

@Composable
private fun VerifiedBadge(type: ShareVerifiedType, size: Dp) {
    val badgeColor = when (type) {
        ShareVerifiedType.BLUE -> Color(0xFF1D9BF0)
        ShareVerifiedType.GOLD -> Color(0xFFE2B719)
        ShareVerifiedType.GREY -> Color(0xFF829AAB)
        ShareVerifiedType.NONE -> return
    }
    Canvas(modifier = Modifier.size(size)) {
        val radius = this.size.minDimension / 2f
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        drawCircle(color = badgeColor, radius = radius * 0.94f, center = center)
        val check = Path().apply {
            moveTo(this@Canvas.size.width * 0.28f, this@Canvas.size.height * 0.52f)
            lineTo(this@Canvas.size.width * 0.44f, this@Canvas.size.height * 0.68f)
            lineTo(this@Canvas.size.width * 0.74f, this@Canvas.size.height * 0.34f)
        }
        drawPath(
            path = check,
            color = Color.White,
            style = Stroke(
                width = this.size.minDimension * 0.13f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}

@Composable
private fun XBrandMark(color: Color, modifier: Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val rightSlash = Path().apply {
            moveTo(w * 0.76f, h * 0.08f)
            lineTo(w * 0.90f, h * 0.08f)
            lineTo(w * 0.24f, h * 0.92f)
            lineTo(w * 0.10f, h * 0.92f)
            close()
        }
        drawPath(rightSlash, color)

        val leftBar = Path().apply {
            moveTo(w * 0.08f, h * 0.08f)
            lineTo(w * 0.34f, h * 0.08f)
            lineTo(w * 0.92f, h * 0.92f)
            lineTo(w * 0.66f, h * 0.92f)
            close()
        }
        drawPath(leftBar, color)

        val innerCut = Path().apply {
            moveTo(w * 0.19f, h * 0.15f)
            lineTo(w * 0.29f, h * 0.15f)
            lineTo(w * 0.81f, h * 0.85f)
            lineTo(w * 0.71f, h * 0.85f)
            close()
        }
        // 使用轻量白色/透明空心会破坏深浅背景适配，直接用描边风格的经典 X 轮廓更清晰
        val backgroundApprox = if (color.red > 0.5f) Color.Black else Color.White
        drawPath(innerCut, backgroundApprox)
    }
}

@Composable
private fun GrokMiniIcon(color: Color, modifier: Modifier) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = size.minDimension * 0.12f, cap = StrokeCap.Round)
        drawCircle(color = color, radius = size.minDimension * 0.38f, style = stroke)
        drawLine(
            color = color,
            start = Offset(size.width * 0.14f, size.height * 0.86f),
            end = Offset(size.width * 0.86f, size.height * 0.14f),
            strokeWidth = size.minDimension * 0.12f,
            cap = StrokeCap.Round,
        )
    }
}

private val GithubMarkIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "GithubMark",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 2f)
            curveTo(6.475f, 2f, 2f, 6.475f, 2f, 12f)
            curveTo(2f, 16.425f, 4.8625f, 20.1625f, 8.8375f, 21.4875f)
            curveTo(9.3375f, 21.575f, 9.525f, 21.275f, 9.525f, 21.0125f)
            curveTo(9.525f, 20.775f, 9.5125f, 19.9875f, 9.5125f, 19.15f)
            curveTo(7f, 19.6125f, 6.35f, 18.5375f, 6.15f, 17.975f)
            curveTo(6.0375f, 17.6875f, 5.55f, 16.8f, 5.125f, 16.5625f)
            curveTo(4.775f, 16.375f, 4.275f, 15.9125f, 5.1125f, 15.9f)
            curveTo(5.9f, 15.8875f, 6.4625f, 16.625f, 6.65f, 16.925f)
            curveTo(7.55f, 18.4375f, 8.9875f, 18.0125f, 9.5625f, 17.75f)
            curveTo(9.65f, 17.1f, 9.9125f, 16.6625f, 10.2f, 16.4125f)
            curveTo(7.975f, 16.1625f, 5.65f, 15.3f, 5.65f, 11.475f)
            curveTo(5.65f, 10.3875f, 6.0375f, 9.4875f, 6.675f, 8.7875f)
            curveTo(6.575f, 8.5375f, 6.225f, 7.5125f, 6.775f, 6.1375f)
            curveTo(6.775f, 6.1375f, 7.6125f, 5.875f, 9.525f, 7.1625f)
            curveTo(10.325f, 6.9375f, 11.175f, 6.825f, 12.025f, 6.825f)
            curveTo(12.875f, 6.825f, 13.725f, 6.9375f, 14.525f, 7.1625f)
            curveTo(16.4375f, 5.8625f, 17.275f, 6.1375f, 17.275f, 6.1375f)
            curveTo(17.825f, 7.5125f, 17.475f, 8.5375f, 17.375f, 8.7875f)
            curveTo(18.0125f, 9.4875f, 18.4f, 10.375f, 18.4f, 11.475f)
            curveTo(18.4f, 15.3125f, 16.0625f, 16.1625f, 13.8375f, 16.4125f)
            curveTo(14.2f, 16.725f, 14.5125f, 17.325f, 14.5125f, 18.2625f)
            curveTo(14.5125f, 19.6f, 14.5f, 20.675f, 14.5f, 21.0125f)
            curveTo(14.5f, 21.275f, 14.6875f, 21.5875f, 15.1875f, 21.4875f)
            curveTo(19.1375f, 20.1625f, 22f, 16.4125f, 22f, 12f)
            curveTo(22f, 6.475f, 17.525f, 2f, 12f, 2f)
            close()
        }
    }.build()
}

private fun highlightEntities(text: String, accent: Color): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    for (match in ENTITY_REGEX.findAll(text)) {
        val range = match.range
        if (range.first > cursor) {
            append(text.substring(cursor, range.first))
        }
        withStyle(SpanStyle(color = accent)) {
            append(match.value)
        }
        cursor = range.last + 1
    }
    if (cursor < text.length) {
        append(text.substring(cursor))
    }
}

private fun formatTimestamp(epochMillis: Long): String {
    val zoned = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
    val locale = Locale.getDefault()
    val pattern = if (locale.language == Locale.CHINESE.language) {
        "yyyy年M月d日 HH:mm"
    } else {
        "h:mm a · MMM d, yyyy"
    }
    return DateTimeFormatter.ofPattern(pattern, locale).format(zoned)
}

private fun formatCompactCount(count: Long): String {
    val locale = Locale.getDefault()
    return when {
        count >= 1_000_000L -> String.format(locale, "%.1fM", count / 1_000_000.0).removeSuffix(".0")
        count >= 10_000L -> String.format(locale, "%.1fK", count / 1_000.0).removeSuffix(".0")
        count >= 1_000L -> String.format(locale, "%.1fK", count / 1_000.0).replace(".0K", "K")
        else -> count.toString()
    }
}

private fun formatDuration(millis: Long): String {
    val totalSeconds = (millis / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}
