package com.arke.android.core.files

import com.arke.android.nativebridge.NativeArchiveItem

/** 压缩包内当前层级的一项（由扁平条目列表按前缀归并出直接子项）。 */
data class ArchiveChild(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val size: Long,
    val encrypted: Boolean = false,
)

/**
 * 把压缩包的扁平条目列表归并成 `prefix` 这一层的直接子项：
 * 目录排在前、同级按名称忽略大小写排序；隐式目录（只有文件路径、没有目录条目）也会补出来。
 * `prefix` 为空表示根层，否则应以 `/` 结尾。
 */
fun archiveChildren(items: List<NativeArchiveItem>, prefix: String): List<ArchiveChild> {
    val map = LinkedHashMap<String, ArchiveChild>()
    for (item in items) {
        if (prefix.isNotEmpty() && !item.path.startsWith(prefix)) continue
        val rest = item.path.removePrefix(prefix)
        if (rest.isEmpty()) continue
        val slash = rest.indexOf('/')
        if (slash < 0) {
            if (item.isDir) {
                map.putIfAbsent(
                    rest,
                    ArchiveChild(name = rest, path = item.path, isDir = true, size = 0),
                )
            } else {
                map[rest] = ArchiveChild(
                    name = rest,
                    path = item.path,
                    isDir = false,
                    size = item.size,
                    encrypted = item.encrypted,
                )
            }
        } else {
            val dirName = rest.substring(0, slash)
            val dirPath = prefix + dirName
            map.putIfAbsent(
                dirName,
                ArchiveChild(name = dirName, path = dirPath, isDir = true, size = 0),
            )
        }
    }
    return map.values.sortedWith(
        compareBy<ArchiveChild> { if (it.isDir) 0 else 1 }
            .thenBy { it.name.lowercase() },
    )
}
