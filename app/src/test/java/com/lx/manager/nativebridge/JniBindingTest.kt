package com.lx.manager.nativebridge

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 改名/重构护栏：Rust 桥接导出的 JNI 符号必须与 Kotlin 包名和 [ArkeNative] 的 external 方法一一对应。
 * 0.17.0 改包名（com.arke.android → com.lx.manager）时 Rust 侧符号没有同步改，
 * 导致原生调用全部抛 UnsatisfiedLinkError 并被各处 runCatching 吞掉（表现为全盘索引不可用等）。
 */
class JniBindingTest {

    @Test
    fun rustExportsEveryNativeMethodForCurrentPackage() {
        val repo = findRepoRoot()
        val kotlin = File(repo, "app/src/main/java/com/lx/manager/nativebridge/ArkeNative.kt").readText()
        val methods = Regex("""external fun\s+(\w+)""").findAll(kotlin).map { it.groupValues[1] }.toList()
        assertTrue("应从 ArkeNative.kt 读到 external 方法", methods.size >= 30)

        val rust = File(repo, "rust/arke-android-bridge/src/lib.rs").readText()
        val exported = Regex("""fn\s+(Java_\w+)""").findAll(rust).map { it.groupValues[1] }.toSet()
        val prefix = "Java_com_lx_manager_nativebridge_ArkeNative_"
        val missing = methods.filter { prefix + it !in exported }
        assertTrue("Rust 未导出这些 JNI 符号（包名与 lib.rs 是否同步？）：$missing", missing.isEmpty())
        val stale = exported.filter { it.contains("_ArkeNative_") && !it.startsWith(prefix) }
        assertTrue("lib.rs 中仍有旧包名的 ArkeNative 符号：$stale", stale.isEmpty())
    }

    private fun findRepoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(4) {
            val current = dir ?: return@repeat
            if (File(current, "rust/arke-android-bridge/src/lib.rs").isFile &&
                File(current, "app/src/main/java/com/lx/manager/nativebridge/ArkeNative.kt").isFile
            ) {
                return current
            }
            dir = current.parentFile
        }
        error("找不到仓库根目录（需要 rust/ 与 app/）")
    }
}
