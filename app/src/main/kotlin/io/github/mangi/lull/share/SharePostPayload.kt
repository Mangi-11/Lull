package io.github.mangi.lull.share

import org.json.JSONArray
import org.json.JSONObject

enum class ShareVerifiedType {
    NONE,
    BLUE,
    GOLD,
    GREY,
    ;

    companion object {
        fun fromName(raw: String?): ShareVerifiedType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NONE
    }
}

data class ShareMediaItem(
    val url: String,
    val aspectRatio: Float = 1.5f,
    val isVideo: Boolean = false,
    val isGif: Boolean = false,
    val durationMillis: Long? = null,
)

data class SharePostMetrics(
    val replies: Long? = null,
    val reposts: Long? = null,
    val likes: Long? = null,
    val views: Long? = null,
    val bookmarks: Long? = null,
) {
    val hasEngagementStats: Boolean
        get() = listOf(replies, reposts, likes, bookmarks).any { (it ?: 0L) > 0L }
}

data class ShareQuotedPost(
    val authorName: String,
    val authorHandle: String,
    val authorAvatarUrl: String?,
    val verifiedType: ShareVerifiedType,
    val isSquareAvatar: Boolean,
    val text: String,
    val translatedText: String?,
    val timestampEpochMillis: Long?,
    val media: List<ShareMediaItem>,
)

data class ShareParentPost(
    val authorName: String,
    val authorHandle: String,
    val authorAvatarUrl: String?,
    val verifiedType: ShareVerifiedType,
    val isSquareAvatar: Boolean,
    val text: String,
    val translatedText: String?,
    val timestampEpochMillis: Long?,
    val media: List<ShareMediaItem>,
    val quotedPost: ShareQuotedPost?,
)

data class SharePostPayload(
    val postId: String,
    val authorName: String,
    val authorHandle: String,
    val authorAvatarUrl: String?,
    val verifiedType: ShareVerifiedType,
    val isSquareAvatar: Boolean,
    val text: String,
    val translatedText: String?,
    val showBilingualDefault: Boolean,
    val timestampEpochMillis: Long?,
    val media: List<ShareMediaItem>,
    val quotedPost: ShareQuotedPost?,
    val parentPosts: List<ShareParentPost> = emptyList(),
    val metrics: SharePostMetrics,
) {
    val hasTranslation: Boolean
        get() = !translatedText.isNullOrBlank() ||
            !quotedPost?.translatedText.isNullOrBlank() ||
            parentPosts.any { !it.translatedText.isNullOrBlank() || !it.quotedPost?.translatedText.isNullOrBlank() }

    fun toJson(): String = JSONObject().apply {
        put("postId", postId)
        put("authorName", authorName)
        put("authorHandle", authorHandle)
        putOpt("authorAvatarUrl", authorAvatarUrl)
        put("verifiedType", verifiedType.name)
        put("isSquareAvatar", isSquareAvatar)
        put("text", text)
        putOpt("translatedText", translatedText)
        put("showBilingualDefault", showBilingualDefault)
        if (timestampEpochMillis != null) put("timestampEpochMillis", timestampEpochMillis)
        put("media", media.toJsonArray())
        if (quotedPost != null) put("quotedPost", quotedPost.toJsonObject())
        if (parentPosts.isNotEmpty()) put("parentPosts", parentPosts.toParentJsonArray())
        put("metrics", metrics.toJsonObject())
    }.toString()

    companion object {
        const val EXTRA_PAYLOAD = "io.github.mangi.lull.extra.SHARE_POST_PAYLOAD"

        fun fromJson(raw: String): SharePostPayload? = runCatching {
            val json = JSONObject(raw)
            SharePostPayload(
                postId = json.optString("postId"),
                authorName = json.optString("authorName"),
                authorHandle = json.optString("authorHandle"),
                authorAvatarUrl = json.optNullableString("authorAvatarUrl"),
                verifiedType = ShareVerifiedType.fromName(json.optNullableString("verifiedType")),
                isSquareAvatar = json.optBoolean("isSquareAvatar", false),
                text = json.optString("text"),
                translatedText = json.optNullableString("translatedText"),
                showBilingualDefault = json.optBoolean("showBilingualDefault", true),
                timestampEpochMillis = json.optNullableLong("timestampEpochMillis"),
                media = json.optJSONArray("media").toMediaList(),
                quotedPost = json.optJSONObject("quotedPost")?.toQuotedPost(),
                parentPosts = json.optJSONArray("parentPosts").toParentList(),
                metrics = json.optJSONObject("metrics")?.toMetrics() ?: SharePostMetrics(),
            )
        }.getOrNull()
    }
}

private fun List<ShareMediaItem>.toJsonArray(): JSONArray = JSONArray().apply {
    for (item in this@toJsonArray) {
        put(
            JSONObject().apply {
                put("url", item.url)
                put("aspectRatio", item.aspectRatio.toDouble())
                put("isVideo", item.isVideo)
                put("isGif", item.isGif)
                if (item.durationMillis != null) put("durationMillis", item.durationMillis)
            },
        )
    }
}

private fun JSONArray?.toMediaList(): List<ShareMediaItem> {
    if (this == null) return emptyList()
    return buildList(length()) {
        for (index in 0 until length()) {
            val item = optJSONObject(index) ?: continue
            val url = item.optNullableString("url") ?: continue
            add(
                ShareMediaItem(
                    url = url,
                    aspectRatio = item.optDouble("aspectRatio", 1.5).toFloat().coerceIn(0.4f, 4.0f),
                    isVideo = item.optBoolean("isVideo", false),
                    isGif = item.optBoolean("isGif", false),
                    durationMillis = item.optNullableLong("durationMillis"),
                ),
            )
        }
    }
}

private fun ShareQuotedPost.toJsonObject(): JSONObject = JSONObject().apply {
    put("authorName", authorName)
    put("authorHandle", authorHandle)
    putOpt("authorAvatarUrl", authorAvatarUrl)
    put("verifiedType", verifiedType.name)
    put("isSquareAvatar", isSquareAvatar)
    put("text", text)
    putOpt("translatedText", translatedText)
    if (timestampEpochMillis != null) put("timestampEpochMillis", timestampEpochMillis)
    put("media", media.toJsonArray())
}

private fun JSONObject.toQuotedPost(): ShareQuotedPost = ShareQuotedPost(
    authorName = optString("authorName"),
    authorHandle = optString("authorHandle"),
    authorAvatarUrl = optNullableString("authorAvatarUrl"),
    verifiedType = ShareVerifiedType.fromName(optNullableString("verifiedType")),
    isSquareAvatar = optBoolean("isSquareAvatar", false),
    text = optString("text"),
    translatedText = optNullableString("translatedText"),
    timestampEpochMillis = optNullableLong("timestampEpochMillis"),
    media = optJSONArray("media").toMediaList(),
)

private fun List<ShareParentPost>.toParentJsonArray(): JSONArray = JSONArray().apply {
    for (parent in this@toParentJsonArray) {
        put(
            JSONObject().apply {
                put("authorName", parent.authorName)
                put("authorHandle", parent.authorHandle)
                putOpt("authorAvatarUrl", parent.authorAvatarUrl)
                put("verifiedType", parent.verifiedType.name)
                put("isSquareAvatar", parent.isSquareAvatar)
                put("text", parent.text)
                putOpt("translatedText", parent.translatedText)
                if (parent.timestampEpochMillis != null) put("timestampEpochMillis", parent.timestampEpochMillis)
                put("media", parent.media.toJsonArray())
                if (parent.quotedPost != null) put("quotedPost", parent.quotedPost.toJsonObject())
            },
        )
    }
}

private fun JSONArray?.toParentList(): List<ShareParentPost> {
    if (this == null) return emptyList()
    return buildList(length()) {
        for (index in 0 until length()) {
            val item = optJSONObject(index) ?: continue
            add(
                ShareParentPost(
                    authorName = item.optString("authorName"),
                    authorHandle = item.optString("authorHandle"),
                    authorAvatarUrl = item.optNullableString("authorAvatarUrl"),
                    verifiedType = ShareVerifiedType.fromName(item.optNullableString("verifiedType")),
                    isSquareAvatar = item.optBoolean("isSquareAvatar", false),
                    text = item.optString("text"),
                    translatedText = item.optNullableString("translatedText"),
                    timestampEpochMillis = item.optNullableLong("timestampEpochMillis"),
                    media = item.optJSONArray("media").toMediaList(),
                    quotedPost = item.optJSONObject("quotedPost")?.toQuotedPost(),
                ),
            )
        }
    }
}

private fun SharePostMetrics.toJsonObject(): JSONObject = JSONObject().apply {
    if (replies != null) put("replies", replies)
    if (reposts != null) put("reposts", reposts)
    if (likes != null) put("likes", likes)
    if (views != null) put("views", views)
    if (bookmarks != null) put("bookmarks", bookmarks)
}

private fun JSONObject.toMetrics(): SharePostMetrics = SharePostMetrics(
    replies = optNullableLong("replies"),
    reposts = optNullableLong("reposts"),
    likes = optNullableLong("likes"),
    views = optNullableLong("views"),
    bookmarks = optNullableLong("bookmarks"),
)

private fun JSONObject.optNullableString(key: String): String? =
    if (has(key) && !isNull(key)) optString(key).takeIf { it.isNotEmpty() } else null

private fun JSONObject.optNullableLong(key: String): Long? =
    if (has(key) && !isNull(key)) optLong(key) else null
