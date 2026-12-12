package com.myuntis.app.data.repository

object SchoolInfoConfig {
    const val URL = "https://api.zidiu1.com/api/read/Informationen.json"

    // Read-only key. It can only read this one JSON, so it is fine in the code.
    const val API_KEY = "mYH5bWRmxnOthbq_tUfNl-mwjgTR5wYcrY68I4RJvfc"

    private val LOGIN_NAMES = setOf("lbs-brixen")
    private val NAME_PARTS  = listOf("tschuggmall")

    fun isSupportedSchool(loginName: String, displayName: String): Boolean {
        val login = loginName.trim().lowercase()
        val name  = displayName.trim().lowercase()
        return login in LOGIN_NAMES || NAME_PARTS.any { login.contains(it) || name.contains(it) }
    }
}
