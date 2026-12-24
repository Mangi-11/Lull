package io.github.mangi.lull.hook.share

import io.github.mangi.lull.config.LullHookConfig
import io.github.mangi.lull.share.ShareMediaItem
import io.github.mangi.lull.share.ShareParentPost
import io.github.mangi.lull.share.SharePostMetrics
import io.github.mangi.lull.share.SharePostPayload
import io.github.mangi.lull.share.ShareQuotedPost
import io.github.mangi.lull.share.ShareVerifiedType
import java.lang.reflect.Modifier
import java.time.Instant

/** 从宿主 ContextualPost 与内存翻译缓存提取跨进程可序列化的帖子快照。 */
internal object SharePostExtractor {
    private val STATUS_URL_HANDLE_REGEX = Regex("""https?://(?:x|twitter)\.com/([^/]+)/status/\d+""")
    private val DISPLAY_RANGE_REGEX = Regex("""startIdx=(\d+),\s*endIdx=(\d+)""")
    private val TRAILING_TCO_REGEX = Regex("""(?:\s*https?://t\.co/[A-Za-z0-9]+)+\s*$""")

    fun hasParentPost(targets: ShareSheetTargets, shareSheetComponent: Any): Boolean {
        val loader = targets.parentPostLoader ?: return false
        val contextualPost = runCatching { targets.componentPostField.get(shareSheetComponent) }.getOrNull()
            ?: return false
        return readRepliedPostId(targets.postModel, loader, contextualPost) != null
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
        val firstParentId = readRepliedPostId(model, loader, contextualPost) ?: return emptyList()
        val ancestorContextualPosts = loader.loadAncestors(
            shareSheetComponent = shareSheetComponent,
            firstRepliedPostId = firstParentId,
            resolveNextRepliedId = { parent -> readRepliedPostId(model, loader, parent) },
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
        loader: ParentPostLoader,
        contextualPost: Any,
    ): Long? {
        val canonical = resolveCanonicalPost(model, contextualPost) ?: return null
        return runCatching { loader.repliedPostIdField.get(canonical) as? Long }.getOrNull()
    }

    private fun extractQuotedPost(
        targets: ShareSheetTargets,
        contextualPost: Any,
        translationCache: Any?,
    ): ShareQuotedPost? {
        val model = targets.postModel
        val quotedContextual = model.quotedPostFieldsOnContextual
            .asReversed()
            .firstNotNullOfOrNull { field ->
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
        val delegate = runCatching { model.delegatePostFieldOnContextual.get(contextualPost) }.getOrNull()
        val canonicalType = model.canonicalPostFieldOnContextual.type
        if (delegate != null) {
            if (canonicalType.isInstance(delegate)) return delegate
            // RepostedPost 包装了被转发的 CanonicalPost
            delegate.javaClass.declaredFields
                .firstOrNull { !Modifier.isStatic(it.modifiers) && it.type == canonicalType }
                ?.apply { isAccessible = true }
                ?.let { field ->
                    runCatching { field.get(delegate) }.getOrNull()?.let { return it }
                }
        }
        return runCatching { model.canonicalPostFieldOnContextual.get(contextualPost) }.getOrNull()
    }

    private fun readPostId(model: PostModelReflector, canonicalPost: Any): String {
        val idObj = runCatching { model.postIdGetter.invoke(canonicalPost) }.getOrNull() ?: return ""
        val longField = idObj.javaClass.declaredFields.firstOrNull {
            !Modifier.isStatic(it.modifiers) && it.type == Long::class.javaPrimitiveType
        }?.apply { isAccessible = true }
        val numeric = longField?.let { runCatching { it.getLong(idObj) }.getOrNull() }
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
        val authorObj = runCatching { model.postAuthorGetter.invoke(canonicalPost) }.getOrNull()
        val postUrl = runCatching { model.postUrlGetter.invoke(canonicalPost) as? String }.getOrNull()
        val handleFromUrl = postUrl?.let { STATUS_URL_HANDLE_REGEX.find(it)?.groupValues?.getOrNull(1) }
            ?.takeUnless { it == "unavailable" }

        if (authorObj == null) {
            return AuthorSnapshot(
                name = handleFromUrl.orEmpty(),
                handle = handleFromUrl.orEmpty(),
                avatarUrl = null,
                verifiedType = ShareVerifiedType.NONE,
                isSquareAvatar = false,
            )
        }

        val name = runCatching {
            authorObj.javaClass.getMethod("getName").invoke(authorObj) as? String
        }.getOrNull().orEmpty()

        val handle = handleFromUrl ?: readHandleFromAuthor(authorObj)
        val avatarUrl = readAvatarUrl(authorObj)
        val verifiedType = readVerifiedType(authorObj)
        val isSquare = readIsSquareAvatar(authorObj)

        return AuthorSnapshot(
            name = name.ifBlank { handle },
            handle = handle,
            avatarUrl = avatarUrl,
            verifiedType = verifiedType,
            isSquareAvatar = isSquare,
        )
    }

    private fun readHandleFromAuthor(authorObj: Any): String {
        for (method in authorObj.javaClass.methods) {
            if (Modifier.isStatic(method.modifiers) || method.parameterCount != 0) continue
            if (method.returnType != String::class.java) continue
            val value = runCatching { method.invoke(authorObj) as? String }.getOrNull() ?: continue
            if (value.startsWith("@") && value.length > 1 && !value.contains(' ')) {
                return value.removePrefix("@")
            }
        }
        return ""
    }

    private fun readAvatarUrl(authorObj: Any): String? {
        for (field in authorObj.javaClass.declaredFields) {
            if (Modifier.isStatic(field.modifiers) || field.type != String::class.java) continue
            field.isAccessible = true
            val value = runCatching { field.get(authorObj) as? String }.getOrNull() ?: continue
            if (value.startsWith("http") &&
                (value.contains("profile_images") || value.contains("default_profile")) &&
                !value.contains("profile_banners")
            ) {
                return value
            }
        }
        return null
    }

    private fun readVerifiedType(authorObj: Any): ShareVerifiedType {
        for (field in authorObj.javaClass.declaredFields) {
            if (Modifier.isStatic(field.modifiers)) continue
            field.isAccessible = true
            val value = runCatching { field.get(authorObj) }.getOrNull() ?: continue
            val token = enumNameOrToString(value) ?: continue
            when (token) {
                "User" -> return ShareVerifiedType.BLUE
                "Business" -> return ShareVerifiedType.GOLD
                "Government" -> return ShareVerifiedType.GREY
                "NotVerified" -> return ShareVerifiedType.NONE
            }
        }
        return ShareVerifiedType.NONE
    }

    private fun readIsSquareAvatar(authorObj: Any): Boolean {
        for (field in authorObj.javaClass.declaredFields) {
            if (Modifier.isStatic(field.modifiers)) continue
            field.isAccessible = true
            val value = runCatching { field.get(authorObj) }.getOrNull() ?: continue
            if (enumNameOrToString(value) == "Square") return true
        }
        return false
    }

    private fun readFormattedText(model: PostModelReflector, canonicalPost: Any): String {
        val regularRaw = runCatching { model.postTextGetter.invoke(canonicalPost) as? String }.getOrNull().orEmpty()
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
            applyDisplayTextRange(regularRaw, runCatching { model.postDisplayRangeField.get(canonicalPost) }.getOrNull())
        }

        val entityList = runCatching { model.postEntityListField.get(canonicalPost) }.getOrNull()
        if (entityList != null) {
            text = replaceShortUrls(model, text, entityList)
        }
        text = TRAILING_TCO_REGEX.replace(text, "")
        return decodeHtmlEntities(text).trim()
    }

    private fun applyDisplayTextRange(raw: String, displayRangeObj: Any?): String {
        if (raw.isEmpty() || displayRangeObj == null) return raw
        val match = DISPLAY_RANGE_REGEX.find(displayRangeObj.toString()) ?: return raw
        val start = match.groupValues[1].toIntOrNull() ?: return raw
        val end = match.groupValues[2].toIntOrNull() ?: return raw
        // DisplayTextRange 按 Unicode 码点计数（与 X 宿主一致），emoji 等增补字符占 2 个 UTF-16 char。
        val codePointCount = raw.codePointCount(0, raw.length)
        if (start < 0 || end <= start || start >= codePointCount) return raw
        val charStart = raw.offsetByCodePoints(0, start)
        val charEnd = raw.offsetByCodePoints(charStart, end.coerceAtMost(codePointCount) - start)
        return raw.substring(charStart, charEnd)
    }

    private fun replaceShortUrls(model: PostModelReflector, text: String, entityList: Any): String {
        var result = text
        for (listField in model.entityListUrlListFields) {
            val list = runCatching { listField.get(entityList) as? List<*> }.getOrNull() ?: continue
            if (list.isEmpty()) continue
            val first = list.firstOrNull() ?: continue
            if (!model.urlEntityClass.isInstance(first)) continue

            val stringFields = model.urlEntityClass.declaredFields
                .filter { !Modifier.isStatic(it.modifiers) && it.type == String::class.java }
                .onEach { it.isAccessible = true }

            for (entity in list) {
                if (entity == null) continue
                val values = stringFields.mapNotNull { runCatching { it.get(entity) as? String }.getOrNull() }
                val shortUrl = values.firstOrNull {
                    it.startsWith("https://t.co/") || it.startsWith("http://t.co/")
                } ?: continue
                val displayUrl = values.firstOrNull {
                    !it.startsWith("http://") && !it.startsWith("https://") && it.isNotBlank()
                } ?: continue
                if (shortUrl in result) {
                    result = result.replace(shortUrl, displayUrl)
                }
            }
            break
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
        val postIdObj = runCatching { model.postIdGetter.invoke(canonicalPost) }.getOrNull()
            ?: return null
        val translated = runCatching { lookup.invoke(translationCache, postIdObj) }.getOrNull() ?: return null
        var text = runCatching { textField.get(translated) as? String }.getOrNull()?.trim()
            ?.takeIf { it.isNotEmpty() } ?: return null
        val entityList = runCatching { model.postEntityListField.get(canonicalPost) }.getOrNull()
        if (entityList != null) {
            text = replaceShortUrls(model, text, entityList)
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
        val field = model.postTimestampField ?: return null
        val instantObj = runCatching { field.get(canonicalPost) }.getOrNull() ?: return null
        return runCatching { Instant.parse(instantObj.toString()).toEpochMilli() }.getOrNull()
    }

    private fun readMedia(model: PostModelReflector, canonicalPost: Any): List<ShareMediaItem> {
        for (field in model.postListFields) {
            val iterable = runCatching { field.get(canonicalPost) as? Iterable<*> }.getOrNull() ?: continue
            val items = iterable.filterNotNull()
            if (items.isEmpty() || !model.mediaBaseClass.isInstance(items.first())) continue

            return items.mapNotNull { mediaObj ->
                val aspectRatio = readAspectRatio(model, mediaObj)
                when {
                    model.mediaImageClass.isInstance(mediaObj) -> {
                        val url = firstHttpStringField(mediaObj) ?: return@mapNotNull null
                        ShareMediaItem(url = url, aspectRatio = aspectRatio)
                    }
                    model.mediaGifClass.isInstance(mediaObj) -> {
                        val url = firstHttpStringField(mediaObj) ?: return@mapNotNull null
                        ShareMediaItem(url = url, aspectRatio = aspectRatio, isGif = true)
                    }
                    model.mediaVideoClass.isInstance(mediaObj) -> {
                        val previewImg = model.videoPreviewImageField?.let {
                            runCatching { it.get(mediaObj) }.getOrNull()
                        }
                        val url = previewImg?.let(::firstHttpStringField)
                            ?: firstHttpStringField(mediaObj)
                            ?: return@mapNotNull null
                        val duration = model.videoDurationField?.let {
                            runCatching { it.getLong(mediaObj) }.getOrNull()
                        }?.takeIf { it > 0L }
                        ShareMediaItem(
                            url = url,
                            aspectRatio = aspectRatio,
                            isVideo = true,
                            durationMillis = duration,
                        )
                    }
                    else -> {
                        val url = firstHttpStringField(mediaObj) ?: return@mapNotNull null
                        ShareMediaItem(url = url, aspectRatio = aspectRatio)
                    }
                }
            }
        }
        return emptyList()
    }

    private fun readAspectRatio(model: PostModelReflector, mediaObj: Any): Float {
        val ratioObj = model.mediaAspectRatioGetter?.let {
            runCatching { it.invoke(mediaObj) }.getOrNull()
        } ?: return 1.5f
        val value = model.aspectRatioFloatGetter?.let {
            runCatching { it.invoke(ratioObj) as? Float }.getOrNull()
        } ?: return 1.5f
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

        for (field in model.postListFields) {
            val iterable = runCatching { field.get(canonicalPost) as? Iterable<*> }.getOrNull() ?: continue
            val items = iterable.filterNotNull()
            if (items.isEmpty() || !model.inlineActionEntryClass.isInstance(items.first())) continue

            for (entry in items) {
                val typeObj = runCatching { model.inlineActionTypeField.get(entry) }.getOrNull() ?: continue
                val count = runCatching { model.inlineActionCountField.get(entry) as? Long }.getOrNull()
                    ?: continue
                when (enumNameOrToString(typeObj)) {
                    "Reply" -> replies = count
                    "Retweet", "UndoRetweet" -> reposts = maxOf(reposts ?: 0L, count)
                    "Favorite", "Unfavorite" -> likes = maxOf(likes ?: 0L, count)
                    "ViewCount" -> views = count
                    "AddToBookmarks", "RemoveFromBookmarks" -> bookmarks = maxOf(bookmarks ?: 0L, count)
                }
            }
            break
        }
        return SharePostMetrics(
            replies = replies,
            reposts = reposts,
            likes = likes,
            views = views,
            bookmarks = bookmarks,
        )
    }

    private fun enumNameOrToString(value: Any): String? {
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
