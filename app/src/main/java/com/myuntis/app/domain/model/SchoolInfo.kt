package com.myuntis.app.domain.model

enum class SchoolInfoBadge(val label: String) {
    FRM("FRM"),
    PDF("PDF"),
    WEB("WEB"),
    VID("VID")
}

data class SchoolInfoLink(
    val title: String,
    val url: String,
    val tags: List<String>,
    val badge: SchoolInfoBadge,
    val targetGroup: String,
    val year: String? = null
) {
    val metaLine: String
        get() = listOfNotNull(
            targetGroup.takeIf { it.isNotBlank() },
            year?.takeIf { it.isNotBlank() }
        ).joinToString(" · ")

    val homepageMetaLine: String
        get() = listOfNotNull(
            "Startseite",
            targetGroup.takeIf { it.isNotBlank() } ?: "Alle",
            year?.takeIf { it.isNotBlank() }
        ).joinToString(" · ")
}

data class SchoolInfoCategory(
    val index: Int,
    val title: String,
    val links: List<SchoolInfoLink>
) {
    val formattedNumber: String
        get() = index.toString().padStart(2, '0')

    val linkCountLabel: String
        get() = if (links.size == 1) "1 Link" else "${links.size} Links"
}

data class SchoolInfoSearchHit(
    val categoryTitle: String,
    val link: SchoolInfoLink
)

data class SchoolInfoData(
    val title: String,
    val hint: String,
    val startLinks: List<SchoolInfoLink>,
    val categories: List<SchoolInfoCategory>,
    val fromCache: Boolean = false
)

object SchoolInfoTagParser {

    private val TYPE_TAGS = setOf("formular", "pdf", "webseite", "video")
    private val YEAR_REGEX = Regex("""^\d{4}(?:/\d{2,4})?$""")

    fun resolveBadge(tags: List<String>): SchoolInfoBadge {
        val normalized = tags.map { it.trim().lowercase() }
        return when {
            "formular" in normalized -> SchoolInfoBadge.FRM
            "video" in normalized    -> SchoolInfoBadge.VID
            "webseite" in normalized -> SchoolInfoBadge.WEB
            "pdf" in normalized      -> SchoolInfoBadge.PDF
            else                     -> SchoolInfoBadge.WEB
        }
    }

    fun resolveYear(tags: List<String>): String? =
        tags.asSequence()
            .map { it.trim() }
            .firstOrNull { YEAR_REGEX.matches(it) }

    fun resolveTargetGroup(tags: List<String>): String {
        val candidate = tags.asSequence()
            .map { it.trim() }
            .firstOrNull { tag ->
                val lower = tag.lowercase()
                tag.isNotBlank() && lower !in TYPE_TAGS && !YEAR_REGEX.matches(tag)
            } ?: return ""

        return if (candidate.equals("beide", ignoreCase = true)) {
            "Alle"
        } else {
            candidate
        }
    }
}
