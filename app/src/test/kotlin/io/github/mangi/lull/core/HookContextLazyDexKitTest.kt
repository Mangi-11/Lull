package io.github.mangi.lull.core

import io.github.libxposed.api.XposedInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger

class HookContextLazyDexKitTest {
    private val stubXposed: XposedInterface = Proxy.newProxyInstance(
        XposedInterface::class.java.classLoader,
        arrayOf(XposedInterface::class.java),
    ) { _, method, _ ->
        when (method.returnType) {
            java.lang.Boolean.TYPE -> false
            java.lang.Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            String::class.java -> "stub"
            else -> null
        }
    } as XposedInterface

    @Test
    fun `lazy dexKitLoader is never invoked when all hooks hit cache`() {
        val loaderInvocations = AtomicInteger(0)
        val context = HookContext(
            xposed = stubXposed,
            classLoader = javaClass.classLoader!!,
            applicationInfo = null,
            dexKitLoader = {
                loaderInvocations.incrementAndGet()
                null
            },
        )

        val cachedHook = object : TargetHook {
            override val name = "CachedHook"
            override val expectedHooks = 1
            override fun install(context: HookContext): HookInstallResult {
                val scope = HookInstallScope(name, expectedHooks)
                scope.install("cached-stage") {
                    // Cache hit path does not read context.dexKit.
                }
                return scope.result()
            }
        }

        context.use {
            val results = HookInstaller.installAll(it, listOf(cachedHook))
            assertTrue(results.single().isComplete)
            assertFalse(it.isDexKitOpened)
        }
        assertEquals(0, loaderInvocations.get())
    }

    @Test
    fun `lazy dexKitLoader runs at most once across multiple cache-miss hooks`() {
        val loaderInvocations = AtomicInteger(0)
        val context = HookContext(
            xposed = stubXposed,
            classLoader = javaClass.classLoader!!,
            applicationInfo = null,
            dexKitLoader = {
                loaderInvocations.incrementAndGet()
                null
            },
        )

        fun cacheMissHook(hookName: String) = object : TargetHook {
            override val name = hookName
            override val expectedHooks = 1
            override fun install(context: HookContext): HookInstallResult {
                val scope = HookInstallScope(name, expectedHooks)
                scope.install("discover") {
                    assertNull(context.dexKit)
                }
                return scope.result()
            }
        }

        context.use {
            val results = HookInstaller.installAll(
                it,
                listOf(cacheMissHook("MissA"), cacheMissHook("MissB"), cacheMissHook("MissC")),
            )
            assertEquals(3, results.count { result -> result.isComplete })
        }
        assertEquals(1, loaderInvocations.get())
    }

    @Test
    fun `secondary compatibility constructor preserves direct dexKit behavior`() {
        val context = HookContext(
            xposed = stubXposed,
            classLoader = javaClass.classLoader!!,
            dexKit = null,
            applicationInfo = null,
        )
        context.use {
            assertNull(it.dexKit)
            assertFalse(it.isDexKitOpened)
        }
    }
}
