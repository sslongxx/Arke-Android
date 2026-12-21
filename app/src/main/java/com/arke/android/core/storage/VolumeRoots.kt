package com.arke.android.core.storage

import java.io.File

/** 本机存储卷根：标签 + 目录。内部存储、可移除卷与应用专属目录统一成一列。 */
internal data class VolumeRoot(val label: String, val dir: File)

/** 本机卷根列表（顺序：内部存储、可移除卷、应用专属目录）。 */
internal fun localVolumeRoots(
    primary: File,
    removable: List<Pair<String, File>>,
    appHome: File,
): List<VolumeRoot> = buildList {
    add(VolumeRoot("内部存储", primary))
    removable.forEach { (label, dir) -> add(VolumeRoot(label, dir)) }
    add(VolumeRoot("应用专属目录", appHome))
}

/** 把绝对路径换成界面上的位置文字（如「内部存储/DCIM」）；嵌套根取最长匹配（应用专属目录优先于内部存储）。 */
internal fun displayLocation(absolutePath: String, roots: List<VolumeRoot>): String {
    val root = matchVolumeRoot(absolutePath, roots) ?: return absolutePath
    val base = root.dir.absolutePath
    if (absolutePath == base) return root.label
    return root.label + absolutePath.removePrefix(base)
}

/** 按最长前缀匹配路径所属的卷根。 */
internal fun matchVolumeRoot(path: String, roots: List<VolumeRoot>): VolumeRoot? =
    roots
        .filter { root ->
            val base = root.dir.absolutePath
            path == base || path.startsWith("$base/")
        }
        .maxByOrNull { it.dir.absolutePath.length }

/**
 * 把本机文件夹展开成「卷根 → … → 目标」的位置链，跳转后按返回键可以自然逐级向上。
 * 不在任何已知卷内时返回 null（调用方只保留目标自身）。
 */
internal fun chainToLocal(place: Place.Folder, roots: List<VolumeRoot>): List<Place.Folder>? {
    val node = place.node as? LocalNode ?: return null
    val target = node.file.absolutePath
    val match = matchVolumeRoot(target, roots) ?: return null
    val out = mutableListOf<Place.Folder>()
    out += Place.Folder(LocalNode(match.dir), title = match.label)
    val rest = target.removePrefix(match.dir.absolutePath).trim('/')
    var cur = match.dir
    if (rest.isNotEmpty()) {
        for (part in rest.split('/')) {
            if (part.isEmpty()) continue
            cur = File(cur, part)
            out += Place.Folder(LocalNode(cur))
        }
    }
    val explicitTitle = place.title
    if (out.isNotEmpty() && explicitTitle != null && explicitTitle != out.last().displayName) {
        out[out.size - 1] = Place.Folder(out.last().node, title = explicitTitle)
    }
    return out
}

/**
 * 解析界面上的路径输入为本地目录（SAF 不参与）：
 *  - 绝对路径：/storage/emulated/0/DCIM
 *  - 卷名路径：内部存储/DCIM、<SD 卡名>/Download、应用专属目录/Arke
 *  - 相对路径：../Download、子文件夹名（相对 [relativeTo]，支持 .. 与本机路径）
 */
internal fun resolveLocalPathInput(raw: String, roots: List<VolumeRoot>, relativeTo: File?): File? {
    val text = raw.trim().replace('\\', '/')
    if (text.isEmpty()) return null
    if (text.startsWith("/")) {
        val input = File(text)
        val file = runCatching { input.canonicalFile }.getOrDefault(input)
        return file.takeIf { it.isDirectory }
    }
    for (root in roots) {
        if (text == root.label) return root.dir
        if (text.startsWith("${root.label}/")) {
            val rest = text.removePrefix("${root.label}/").trim('/')
            var cur = root.dir
            for (part in rest.split('/')) {
                if (part.isEmpty() || part == ".") continue
                if (part == "..") {
                    cur = cur.parentFile ?: return null
                    continue
                }
                cur = File(cur, part)
            }
            return cur.takeIf { it.isDirectory }
        }
    }
    val base = relativeTo ?: return null
    var cur = base
    for (part in text.split('/')) {
        if (part.isEmpty() || part == ".") continue
        if (part == "..") {
            cur = cur.parentFile ?: return null
            continue
        }
        cur = File(cur, part)
    }
    return cur.takeIf { it.isDirectory }
}
