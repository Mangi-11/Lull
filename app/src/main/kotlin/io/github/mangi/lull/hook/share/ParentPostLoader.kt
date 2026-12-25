package io.github.mangi.lull.hook.share

import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * 通过 X 宿主自带的 PostRepository Flow 异步拉取回复帖的父帖链（优先命中本地 Room 缓存，毫秒级返回）。
 */
internal class ParentPostLoader(
    private val componentLoaderField: Field,
    private val loaderRepositoryField: Field,
    private val postRepositoryFlowMethod: Method,
    private val postIdConstructor: Constructor<*>,
    private val flowCollectMethod: Method,
    private val flowCollectorInterface: Class<*>,
    private val continuationInterface: Class<*>,
    private val emptyCoroutineContext: Any,
    private val hostUnit: Any,
    private val contextualPostClass: Class<*>,
    val repliedPostIdField: Field,
) {
    fun loadAncestors(
        shareSheetComponent: Any,
        firstRepliedPostId: Long,
        resolveNextRepliedId: (Any) -> Long?,
        maxDepth: Int = MAX_ANCESTOR_DEPTH,
    ): List<Any> {
        val loader = runCatching { componentLoaderField.get(shareSheetComponent) }.getOrNull() ?: return emptyList()
        val repository = runCatching { loaderRepositoryField.get(loader) }.getOrNull() ?: return emptyList()

        val ancestors = ArrayDeque<Any>(maxDepth)
        var currentId: Long? = firstRepliedPostId
        val visited = HashSet<Long>(maxDepth + 1)

        while (currentId != null && ancestors.size < maxDepth && visited.add(currentId)) {
            val parent = fetchSinglePost(repository, currentId) ?: break
            ancestors.addFirst(parent)
            currentId = resolveNextRepliedId(parent)
        }
        return ancestors.toList()
    }

    private fun fetchSinglePost(repository: Any, postId: Long): Any? {
        val postIdObj = runCatching { postIdConstructor.newInstance(postId) }.getOrNull() ?: return null
        val flow = runCatching { postRepositoryFlowMethod.invoke(repository, postIdObj, false) }.getOrNull()
            ?: return null

        val resultRef = AtomicReference<Any?>(null)
        val latch = CountDownLatch(1)
        val classLoader = flowCollectorInterface.classLoader

        val collectorProxy = Proxy.newProxyInstance(
            classLoader,
            arrayOf(flowCollectorInterface),
        ) { _, method, args ->
            if (method.declaringClass != Any::class.java && method.parameterCount == 2) {
                val emitted = args?.firstOrNull()
                val post = unwrapContextualPost(emitted)
                if (post != null) {
                    resultRef.compareAndSet(null, post)
                    latch.countDown()
                    throw CancellationException("Lull parent post loaded")
                }
                hostUnit
            } else {
                handleObjectMethod(method)
            }
        }

        val continuationProxy = Proxy.newProxyInstance(
            classLoader,
            arrayOf(continuationInterface),
        ) { _, method, _ ->
            when {
                method.declaringClass == Any::class.java -> handleObjectMethod(method)
                method.parameterCount == 0 -> emptyCoroutineContext
                method.parameterCount == 1 -> {
                    latch.countDown()
                    null
                }
                else -> null
            }
        }

        val collectThread = Thread {
            try {
                flowCollectMethod.invoke(flow, collectorProxy, continuationProxy)
            } catch (_: Throwable) {
                // CancellationException 属于正常提前结束 Flow
            } finally {
                if (resultRef.get() != null) {
                    latch.countDown()
                }
            }
        }.apply {
            isDaemon = true
            name = "Lull-ParentPostFetch"
            start()
        }

        latch.await(FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        if (resultRef.get() == null) {
            collectThread.interrupt()
        }
        return resultRef.get()
    }

    private fun unwrapContextualPost(value: Any?): Any? {
        if (value == null) return null
        if (contextualPostClass.isInstance(value)) return value
        // 兼容 com.x.result.c (Success(value=ContextualPost)) 包装
        for (field in value.javaClass.declaredFields) {
            if (Modifier.isStatic(field.modifiers)) continue
            field.isAccessible = true
            val inner = runCatching { field.get(value) }.getOrNull() ?: continue
            if (contextualPostClass.isInstance(inner)) return inner
        }
        return null
    }

    private fun handleObjectMethod(method: Method): Any? = when (method.name) {
        "toString" -> "LullFlowProxy"
        "hashCode" -> System.identityHashCode(this)
        "equals" -> false
        else -> null
    }

    companion object {
        private const val MAX_ANCESTOR_DEPTH = 2
        private const val FETCH_TIMEOUT_MS = 1_200L
    }
}
