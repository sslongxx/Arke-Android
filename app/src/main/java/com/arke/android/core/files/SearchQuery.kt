package com.arke.android.core.files

/** 搜索框输入按空白切词；`content:` / `ext:` 等条件词原样保留，交给 arke-core 的查询语法解析。 */
fun queryTokens(query: String): List<String> =
    query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

/** 查询里是否包含某个独立的条件词（大小写不敏感，如 `type:image`）。 */
fun hasQueryToken(query: String, token: String): Boolean =
    queryTokens(query).any { it.equals(token, ignoreCase = true) }

/** 查询里是否带 `content:` 内容搜索条件（只对当前目录 / 递归的本地文件生效，全盘索引不支持）。 */
fun hasContentTerm(query: String): Boolean =
    queryTokens(query).any { it.startsWith("content:", ignoreCase = true) }
