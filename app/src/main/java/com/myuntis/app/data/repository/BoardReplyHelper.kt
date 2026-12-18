package com.myuntis.app.data.repository

import com.myuntis.app.data.network.model.BoardPost

/**
 * Encodes and parses thread replies on top of standard board posts without requiring
 * server-side schema changes.
 */
object BoardReplyHelper {

    private val REPLY_MARKER_REGEX = Regex("""(?:\r?\n)*\[reply:([^\]\s]+)]\s*$""")
    private const val MAX_BODY_CHARS = 4000
    private const val MAX_TITLE_CHARS = 120

    fun buildReplyTitle(parentTitle: String?): String {
        val base = parentTitle?.trim().orEmpty()
        return if (base.isEmpty()) "Re: Antwort" else "Re: $base".take(MAX_TITLE_CHARS)
    }

    fun buildReplyBody(parentId: String, text: String): String {
        val trimmed = text.trim()
        val cleanParentId = parentId.trim()
        if (cleanParentId.isEmpty()) return trimmed.take(MAX_BODY_CHARS)
        val suffix = "[reply:$cleanParentId]"
        if (trimmed.isEmpty()) return suffix
        val maxContentChars = (MAX_BODY_CHARS - suffix.length - 2).coerceAtLeast(0)
        val clipped = if (trimmed.length > maxContentChars) trimmed.take(maxContentChars).trimEnd() else trimmed
        return if (clipped.isEmpty()) suffix else "$clipped\n\n$suffix"
    }

    fun extractParentId(post: BoardPost): String? {
        val body = post.body ?: return null
        return REPLY_MARKER_REGEX.find(body)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    fun isReply(post: BoardPost): Boolean = extractParentId(post) != null

    fun cleanReplyBody(post: BoardPost): String {
        val body = post.body ?: return ""
        return REPLY_MARKER_REGEX.replace(body, "").trim()
    }

    fun groupRepliesByParent(posts: List<BoardPost>): Map<String, List<BoardPost>> {
        val grouped = LinkedHashMap<String, MutableList<BoardPost>>()
        for (post in posts) {
            if (post.deleted) continue
            val parentId = extractParentId(post) ?: continue
            grouped.getOrPut(parentId) { mutableListOf() }.add(post)
        }
        grouped.values.forEach { list ->
            list.sortWith(compareBy<BoardPost> { it.createdAt }.thenBy { it.id })
        }
        return grouped
    }
}
