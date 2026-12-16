package com.myuntis.app.domain.model

enum class GradeSubjectSort(val key: String, val label: String, val shortLabel: String) {
    ALPHABETICAL("alpha", "Alphabetisch", "A–Z"),
    BEST_FIRST("best", "Gut nach Schlecht", "Gut -> Schlecht"),
    WORST_FIRST("worst", "Schlecht nach Gut", "Schlecht -> Gut");

    companion object {
        fun fromKey(raw: String?): GradeSubjectSort =
            entries.firstOrNull { it.key == raw } ?: ALPHABETICAL
    }
}
