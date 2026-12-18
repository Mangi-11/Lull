package io.github.mangi.lull.core

interface TargetHook {
    val name: String
    val expectedHooks: Int

    fun install(context: HookContext): HookInstallResult
}
