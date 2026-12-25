package io.github.mangi.lull.hook.share

import io.github.mangi.lull.config.LullHookConfig
import io.github.mangi.lull.share.ShareMediaItem
import io.github.mangi.lull.share.ShareParentPost
import io.github.mangi.lull.share.SharePostMetrics
import io.github.mangi.lull.share.SharePostPayload
import io.github.mangi.lull.share.ShareQuotedPost
import io.github.mangi.lull.share.ShareVerifiedType
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.time.Instant

/** 从宿主 ContextualPost 与内存翻译缓存提取跨进程可序列化的帖子快照。 */
internal object SharePostExtractor {
    private val STATUS_URL_HANDLE_REGEX = Regex("""https?://(?:x|twitter)\.com/([^/]+)/status/\d+""")
    private val TRAILING_TCO_REGEX = Regex("""(?:\s*https?://t\.co/[A-Za-z0-9]+)+\s*$""")

    fun hasParentPost(targets: ShareSheetTargets, shareSheetComponent: Any): Boolean {
        if (targets.parentPostLoader == null) return false
        val contextualPost = runCatching { targets.componentPostField.get(shareSheetComponent) }.getOrNull()
            ?: return false
        return readRepliedPostId(targets.postModel, contextualPost) != null
    }

    fun extract(targets: ShareSheetTargets, shareSheetComponent: Any): SharePostPayload? {
        val contextualPost = runCatching { targets.componentPostField.get(shareSheetComponent) }.getOrNull()
            ?: return null
        val translationCache = resolveTranslationCache(targets, shareSheetComponent)
        val model = targets.postModel
        val primaryCanonical = resolveCanonicalPost(model, contextualPost) ?: return null

        val postId = readPostId(model, primaryCanonical)
        val author = readAuthor(model, primaryCanonical)
        val text = readFormattedText(model, primaryCanonical)
        val translatedText = readCachedTranslation(targets, primaryCanonical, translationCache)
        val timestampMillis = readTimestampMillis(model, primaryCanonical)
        val media = readMedia(model, primaryCanonical)
        val metrics = readMetrics(model, primaryCanonical)
        val quotedPost = extractQuotedPost(targets, contextualPost, translationCache)
        val parentPosts = extractParentPosts(targets, shareSheetComponent, contextualPost, translationCache)

        return SharePostPayload(
            postId = postId,
            authorName = author.name,
            authorHandle = author.handle,
            authorAvatarUrl = author.avatarUrl,
            verifiedType = author.verifiedType,
            isSquareAvatar = author.isSquareAvatar,
            text = text,
            translatedText = translatedText,
            showBilingualDefault = LullHookConfig.state.bilingualTranslation,
            timestampEpochMillis = timestampMillis,
            media = media,
            quotedPost = quotedPost,
            parentPosts = parentPosts,
            metrics = metrics,
        )
    }

    private fun extractParentPosts(
        targets: ShareSheetTargets,
        shareSheetComponent: Any,
        contextualPost: Any,
        translationCache: Any?,
    ): List<ShareParentPost> {
        val loader = targets.parentPostLoader ?: return emptyList()
        val model = targets.postModel
        val firstParentId = readRepliedPostId(model, contextualPost) ?: return emptyList()
        val ancestorContextualPosts = loader.loadAncestors(
            shareSheetComponent = shareSheetComponent,
            firstRepliedPostId = firstParentId,
            resolveNextRepliedId = { parent -> readRepliedPostId(model, parent) },
        )
        return ancestorContextualPosts.mapNotNull { parentContextual ->
            val parentCanonical = resolveCanonicalPost(model, parentContextual) ?: return@mapNotNull null
            val author = readAuthor(model, parentCanonical)
            ShareParentPost(
                authorName = author.name,
                authorHandle = author.handle,
                authorAvatarUrl = author.avatarUrl,
                verifiedType = author.verifiedType,
                isSquareAvatar = author.isSquareAvatar,
                text = readFormattedText(model, parentCanonical),
                translatedText = readCachedTranslation(targets, parentCanonical, translationCache),
                timestampEpochMillis = readTimestampMillis(model, parentCanonical),
                media = readMedia(model, parentCanonical),
                quotedPost = extractQuotedPost(targets, parentContextual, translationCache),
            )
        }
    }

    private fun readRepliedPostId(
        model: PostModelReflector,
        contextualPost: Any,
    ): Long? {
        val canonical = resolveCanonicalPost(model, contextualPost) ?: return null
        return runCatching { model.postRepliedPostIdField.get(canonical) as? Long }.getOrNull()
    }

    private fun extractQuotedPost(
        targets: ShareSheetTargets,
        contextualPost: Any,
        translationCache: Any?,
    ): ShareQuotedPost? {
        val model = targets.postModel
        val quotedContextual = sequenceOf(
            model.contextualDisplayQuotedPostField,
            model.contextualQuotedPostField,
        ).firstNotNullOfOrNull { field ->
            runCatching { field.get(contextualPost) }.getOrNull()
                ?.takeIf { model.contextualPostClass.isInstance(it) }
        } ?: return null

        val quotedCanonical = resolveCanonicalPost(model, quotedContextual) ?: return null
        val author = readAuthor(model, quotedCanonical)
        val text = readFormattedText(model, quotedCanonical)
        val translatedText = readCachedTranslation(targets, quotedCanonical, translationCache)
        val timestampMillis = readTimestampMillis(model, quotedCanonical)
        val media = readMedia(model, quotedCanonical)

        return ShareQuotedPost(
            authorName = author.name,
            authorHandle = author.handle,
            authorAvatarUrl = author.avatarUrl,
            verifiedType = author.verifiedType,
            isSquareAvatar = author.isSquareAvatar,
            text = text,
            translatedText = translatedText,
            timestampEpochMillis = timestampMillis,
            media = media,
        )
    }

    private fun resolveCanonicalPost(model: PostModelReflector, contextualPost: Any): Any? {
        val reposted = runCatching { model.contextualRePostedPostField.get(contextualPost) }.getOrNull()
        if (reposted != null) {
            runCatching { model.rePostedCanonicalPostField.get(reposted) }.getOrNull()
                ?.takeIf { model.canonicalPostClass.isInstance(it) }
                ?.let { return it }
        }
        return runCatching { model.contextualCanonicalPostField.get(contextualPost) }.getOrNull()
            ?.takeIf { model.canonicalPostClass.isInstance(it) }
    }

    private fun readPostId(model: PostModelReflector, canonicalPost: Any): String {
        val idObj = runCatching { model.postIdField.get(canonicalPost) }.getOrNull() ?: return ""
        val numeric = runCatching { model.postIdValueField.getLong(idObj) }.getOrNull()
        return numeric?.toString() ?: idObj.toString().filter(Char::isDigit)
    }

    private data class AuthorSnapshot(
        val name: String,
        val handle: String,
        val avatarUrl: String?,
        val verifiedType: ShareVerifiedType,
        val isSquareAvatar: Boolean,
    )

    private fun readAuthor(model: PostModelReflector, canonicalPost: Any): AuthorSnapshot {
        val authorObj = runCatching { model.postAuthorField.get(canonicalPost) }.getOrNull()
        val handleFromUrl by lazy {
            val postUrl = runCatching { model.postStatusUrlMethod.invoke(canonicalPost) as? String }.getOrNull()
            postUrl?.let { STATUS_URL_HANDLE_REGEX.find(it)?.groupValues?.getOrNull(1) }
                ?.takeUnless { it == "unavailable" }
        }

        return when {
            authorObj != null && model.minimalUserClass.isInstance(authorObj) -> readTypedAuthor(
                authorObj = authorObj,
                nameField = model.minimalUserNameField,
                screenNameField = model.minimalUserScreenNameField,
                avatarField = model.minimalUserAvatarField,
                verifiedField = model.minimalUserVerifiedField,
                shapeField = model.minimalUserShapeField,
                fallbackHandle = { handleFromUrl },
            )
            authorObj != null && model.profileUserClass.isInstance(authorObj) -> readTypedAuthor(
                authorObj = authorObj,
                nameField = model.profileUserNameField,
                screenNameField = model.profileUserScreenNameField,
                avatarField = model.profileUserAvatarField,
                verifiedField = model.profileUserVerifiedField,
                shapeField = model.profileUserShapeField,
                fallbackHandle = { handleFromUrl },
            )
            else -> {
                val handle = handleFromUrl.orEmpty()
                AuthorSnapshot(
                    name = handle,
                    handle = handle,
                    avatarUrl = null,
                    verifiedType = ShareVerifiedType.NONE,
                    isSquareAvatar = false,
                )
            }
        }
    }

    private fun readTypedAuthor(
        authorObj: Any,
        nameField: Field,
        screenNameField: Field,
        avatarField: Field,
        verifiedField: Field,
        shapeField: Field,
        fallbackHandle: () -> String?,
    ): AuthorSnapshot {
        val rawScreenName = runCatching { screenNameField.get(authorObj) as? String }.getOrNull()
            ?.removePrefix("@")
            ?.trim()
            .orEmpty()
        val handle = rawScreenName.ifBlank { fallbackHandle().orEmpty() }
        val name = runCatching { nameField.get(authorObj) as? String }.getOrNull()
            ?.trim()
            .orEmpty()
            .ifBlank { handle }
        val avatarUrl = runCatching { avatarField.get(authorObj) as? String }.getOrNull()
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        val verifiedType = parseVerifiedType(runCatching { verifiedField.get(authorObj) }.getOrNull())
        val isSquare = enumNameOrToString(runCatching { shapeField.get(authorObj) }.getOrNull()) == "Square"
        return AuthorSnapshot(
            name = name,
            handle = handle,
            avatarUrl = avatarUrl,
            verifiedType = verifiedType,
            isSquareAvatar = isSquare,
        )
    }

    private fun parseVerifiedType(verifiedObj: Any?): ShareVerifiedType = when (enumNameOrToString(verifiedObj)) {
        "User" -> ShareVerifiedType.BLUE
        "Business" -> ShareVerifiedType.GOLD
        "Government" -> ShareVerifiedType.GREY
        else -> ShareVerifiedType.NONE
    }

    private fun readFormattedText(model: PostModelReflector, canonicalPost: Any): String {
        val regularRaw = runCatching { model.postTextField.get(canonicalPost) as? String }.getOrNull().orEmpty()
        val noteWrapper = runCatching { model.postNoteField.get(canonicalPost) }.getOrNull()
        val noteResult = noteWrapper?.let { runCatching { model.noteResultField.get(it) }.getOrNull() }
        val noteText = if (noteResult != null && model.notePostClass.isInstance(noteResult)) {
            runCatching { model.noteTextField.get(noteResult) as? String }.getOrNull()
        } else {
            null
        }

        val isNotePost = !noteText.isNullOrBlank() && noteText.length >= regularRaw.length
        var text = if (isNotePost) {
            noteText!!
        } else {
            applyDisplayTextRange(
                model = model,
                raw = regularRaw,
                displayRangeObj = runCatching { model.postDisplayRangeField.get(canonicalPost) }.getOrNull(),
            )
        }

        val entityList = runCatching { model.postEntityListField.get(canonicalPost) }.getOrNull()
        if (entityList != null) {
            text = replaceShortUrls(model, text, entityList)
        }
        text = TRAILING_TCO_REGEX.replace(text, "")
        return decodeHtmlEntities(text).trim()
    }

    private fun applyDisplayTextRange(
        model: PostModelReflector,
        raw: String,
        displayRangeObj: Any?,
    ): String {
        if (raw.isEmpty() || displayRangeObj == null) return raw
        val start = runCatching { model.displayRangeStartField.getInt(displayRangeObj) }.getOrNull() ?: return raw
        val end = runCatching { model.displayRangeEndField.getInt(displayRangeObj) }.getOrNull() ?: return raw
        // DisplayTextRange 按 Unicode 码点计数（与 X 宿主一致），emoji 等增补字符占 2 个 UTF-16 char。
        val codePointCount = raw.codePointCount(0, raw.length)
        if (start < 0 || end <= start || start >= codePointCount) return raw
        val charStart = raw.offsetByCodePoints(0, start)
        val charEnd = raw.offsetByCodePoints(charStart, end.coerceAtMost(codePointCount) - start)
        return raw.substring(charStart, charEnd)
    }

    private fun replaceShortUrls(model: PostModelReflector, text: String, entityList: Any): String {
        val urls = runCatching { model.entityListUrlsField.get(entityList) as? List<*> }.getOrNull() ?: return text
        if (urls.isEmpty()) return text
        var result = text
        for (entity in urls) {
            if (entity == null || !model.urlEntityClass.isInstance(entity)) continue
            val shortUrl = runCatching { model.urlEntityUrlField.get(entity) as? String }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: continue
            val displayUrl = runCatching { model.urlEntityDisplayUrlField.get(entity) as? String }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: continue
            if (shortUrl in result) {
                result = result.replace(shortUrl, displayUrl)
            }
        }
        return result
    }

    private fun readCachedTranslation(
        targets: ShareSheetTargets,
        canonicalPost: Any,
        translationCache: Any?,
    ): String? {
        if (translationCache == null) return null
        val lookup = targets.translationCacheLookupMethod ?: return null
        val textField = targets.translatedPostTextField ?: return null
        val model = targets.postModel
        val postIdObj = runCatching { model.postIdField.get(canonicalPost) }.getOrNull() ?: return null
        val translated = runCatching { lookup.invoke(translationCache, postIdObj) }.getOrNull() ?: return null
        var text = runCatching { textField.get(translated) as? String }.getOrNull()?.trim()
            ?.takeIf { it.isNotEmpty() } ?: return null
        val translatedEntityList = targets.translatedPostEntityListField?.let {
            runCatching { it.get(translated) }.getOrNull()
        }
        if (translatedEntityList != null) {
            text = replaceShortUrls(model, text, translatedEntityList)
        }
        val postEntityList = runCatching { model.postEntityListField.get(canonicalPost) }.getOrNull()
        if (postEntityList != null) {
            text = replaceShortUrls(model, text, postEntityList)
        }
        return decodeHtmlEntities(TRAILING_TCO_REGEX.replace(text, "")).trim()
            .takeIf { it.isNotEmpty() }
    }

    private fun resolveTranslationCache(targets: ShareSheetTargets, component: Any): Any? {
        val loaderField = targets.componentTranslationLoaderField ?: return null
        val cacheField = targets.translationCacheField ?: return null
        val loader = runCatching { loaderField.get(component) }.getOrNull() ?: return null
        return runCatching { cacheField.get(loader) }.getOrNull()
    }

    private fun readTimestampMillis(model: PostModelReflector, canonicalPost: Any): Long? {
        val instantObj = runCatching { model.postTimestampField.get(canonicalPost) }.getOrNull() ?: return null
        return runCatching { Instant.parse(instantObj.toString()).toEpochMilli() }.getOrNull()
    }

    private fun readMedia(model: PostModelReflector, canonicalPost: Any): List<ShareMediaItem> {
        val iterable = runCatching { model.postMediaField.get(canonicalPost) as? Iterable<*> }.getOrNull()
            ?: return emptyList()
        return iterable.filterNotNull().mapNotNull { mediaObj ->
            if (!model.mediaBaseClass.isInstance(mediaObj)) return@mapNotNull null
            when {
                model.mediaImageClass.isInstance(mediaObj) -> {
                    val url = readHttpUrl(model.mediaImageUrlField, mediaObj)
                        ?: firstHttpStringField(mediaObj)
                        ?: return@mapNotNull null
                    val aspect = readAspectRatio(model, model.mediaImageAspectField, mediaObj)
                    ShareMediaItem(url = url, aspectRatio = aspect)
                }
                model.mediaGifClass.isInstance(mediaObj) -> {
                    val url = readHttpUrl(model.mediaGifPreviewUrlField, mediaObj)
                        ?: firstHttpStringField(mediaObj)
                        ?: return@mapNotNull null
                    val aspect = readAspectRatio(model, model.mediaGifAspectField, mediaObj)
                    ShareMediaItem(url = url, aspectRatio = aspect, isGif = true)
                }
                model.mediaVideoClass.isInstance(mediaObj) -> {
                    val previewImage = runCatching { model.mediaVideoPreviewImageField.get(mediaObj) }.getOrNull()
                    val url = previewImage?.takeIf { model.mediaImageClass.isInstance(it) }
                        ?.let { readHttpUrl(model.mediaImageUrlField, it) }
                        ?: readHttpUrl(model.mediaVideoPreviewUrlField, mediaObj)
                        ?: firstHttpStringField(mediaObj)
                        ?: return@mapNotNull null
                    val aspect = readAspectRatio(model, model.mediaVideoAspectField, mediaObj)
                    val duration = runCatching { model.mediaVideoDurationField.getLong(mediaObj) }.getOrNull()
                        ?.takeIf { it > 0L }
                    ShareMediaItem(
                        url = url,
                        aspectRatio = aspect,
                        isVideo = true,
                        durationMillis = duration,
                    )
                }
                else -> {
                    val url = firstHttpStringField(mediaObj) ?: return@mapNotNull null
                    ShareMediaItem(url = url, aspectRatio = 1.5f)
                }
            }
        }
    }

    private fun readHttpUrl(field: Field, target: Any): String? =
        runCatching { field.get(target) as? String }.getOrNull()
            ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }

    private fun readAspectRatio(model: PostModelReflector, aspectField: Field, mediaObj: Any): Float {
        val ratioObj = runCatching { aspectField.get(mediaObj) }.getOrNull() ?: return 1.5f
        val value = runCatching { model.aspectRatioFloatMethod.invoke(ratioObj) as? Float }.getOrNull() ?: return 1.5f
        return if (value.isFinite() && value > 0.1f) value.coerceIn(0.4f, 4.0f) else 1.5f
    }

    private fun firstHttpStringField(obj: Any): String? {
        for (field in obj.javaClass.declaredFields) {
            if (Modifier.isStatic(field.modifiers) || field.type != String::class.java) continue
            field.isAccessible = true
            val value = runCatching { field.get(obj) as? String }.getOrNull() ?: continue
            if (value.startsWith("https://") || value.startsWith("http://")) return value
        }
        return null
    }

    private fun readMetrics(model: PostModelReflector, canonicalPost: Any): SharePostMetrics {
        var replies: Long? = null
        var reposts: Long? = null
        var likes: Long? = null
        var views: Long? = null
        var bookmarks: Long? = null

        val entries = runCatching { model.postInlineActionsField.get(canonicalPost) as? Iterable<*> }.getOrNull()
        if (entries != null) {
            for (entry in entries) {
                if (entry == null || !model.inlineActionEntryClass.isInstance(entry)) continue
                val typeObj = runCatching { model.inlineActionTypeField.get(entry) }.getOrNull() ?: continue
                val count = runCatching { model.inlineActionCountField.get(entry) as? Long }.getOrNull() ?: continue
                when (enumNameOrToString(typeObj)) {
                    "Reply" -> replies = count
                    "Retweet", "UndoRetweet" -> reposts = maxOf(reposts ?: 0L, count)
                    "Favorite", "Unfavorite" -> likes = maxOf(likes ?: 0L, count)
                    "ViewCount" -> views = count
                    "AddToBookmarks", "RemoveFromBookmarks" -> bookmarks = maxOf(bookmarks ?: 0L, count)
                }
            }
        }
        return SharePostMetrics(
            replies = replies,
            reposts = reposts,
            likes = likes,
            views = views,
            bookmarks = bookmarks,
        )
    }

    private fun enumNameOrToString(value: Any?): String? {
        if (value == null) return null
        if (value is Enum<*>) return value.name
        val nameMethod = runCatching { value.javaClass.getMethod("name") }.getOrNull()
        if (nameMethod != null && nameMethod.returnType == String::class.java) {
            runCatching { nameMethod.invoke(value) as? String }.getOrNull()?.let { return it }
        }
        return value.toString().takeIf { it.isNotEmpty() && !it.contains('@') }
    }

    private fun decodeHtmlEntities(input: String): String = input
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
}
