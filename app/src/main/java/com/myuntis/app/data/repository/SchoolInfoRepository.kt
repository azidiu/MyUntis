package com.myuntis.app.data.repository

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.network.UntisApiService
import com.myuntis.app.domain.model.SchoolInfoCategory
import com.myuntis.app.domain.model.SchoolInfoData
import com.myuntis.app.domain.model.SchoolInfoLink
import com.myuntis.app.domain.model.SchoolInfoSearchHit
import com.myuntis.app.domain.model.SchoolInfoTagParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SchoolInfoRepository @Inject constructor(
    private val apiService: UntisApiService,
    private val dataStore: DataStoreManager
) {
    /** true if the active account belongs to BBZ "Chr. J. Tschuggmall" Brixen */
    val supportedFlow: Flow<Boolean> = combine(
        dataStore.loginCredentials,
        dataStore.accounts,
        dataStore.activeAccountId
    ) { creds, accounts, activeId ->
        val account = accounts.firstOrNull { it.id == activeId }
        SchoolInfoConfig.isSupportedSchool(creds.school, account?.schoolName.orEmpty())
    }.distinctUntilChanged()

    suspend fun getSchoolInfo(): NetworkResult<SchoolInfoData> {
        var errorText = "Schulinformationen konnten nicht geladen werden."

        try {
            val resp = apiService.getSchoolInfo(SchoolInfoConfig.URL, SchoolInfoConfig.API_KEY)
            when {
                resp.isSuccessful -> {
                    val body = resp.body()
                    val parsed = if (body != null) parse(body, fromCache = false) else null
                    if (body != null && parsed != null) {
                        dataStore.saveSchoolInfoCache(body.toString())
                        return NetworkResult.Success(parsed)
                    }
                    errorText = "Die Schulinformationen haben ein unerwartetes Format."
                }
                resp.code() == 401 || resp.code() == 403 ->
                    errorText = "Der Zugriffsschlüssel für die Schulinformationen wurde abgelehnt."
                else ->
                    errorText = "Schulinformationen nicht erreichbar (HTTP ${resp.code()})."
            }
        } catch (_: java.net.UnknownHostException) {
            errorText = "Keine Internetverbindung."
        } catch (e: Exception) {
            errorText = e.localizedMessage ?: errorText
        }

        dataStore.loadSchoolInfoCache()?.let { raw ->
            val cached = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull()
                ?.let { parse(it, fromCache = true) }
            if (cached != null) return NetworkResult.Success(cached)
        }
        return NetworkResult.Error(errorText)
    }

    companion object {
        private fun JsonElement?.text(): String =
            if (this != null && this.isJsonPrimitive) this.asString.trim() else ""

        fun parse(root: JsonObject, fromCache: Boolean = false): SchoolInfoData? {
            val startLinks = parseLinks(root.get("start"))
            val categoriesEl = root.get("kategorien")
            val categories = if (categoriesEl != null && categoriesEl.isJsonArray) {
                categoriesEl.asJsonArray.mapIndexedNotNull { idx, el ->
                    if (!el.isJsonObject) return@mapIndexedNotNull null
                    val obj = el.asJsonObject
                    val title = obj.get("titel").text()
                    val links = parseLinks(obj.get("links"))
                    if (title.isBlank() && links.isEmpty()) null
                    else SchoolInfoCategory(
                        index = idx + 1,
                        title = title,
                        links = links
                    )
                }
            } else {
                emptyList()
            }

            if (startLinks.isEmpty() && categories.isEmpty()) return null

            return SchoolInfoData(
                title = root.get("titel").text(),
                hint = root.get("hinweis").text(),
                startLinks = startLinks,
                categories = categories,
                fromCache = fromCache
            )
        }

        private fun parseLinks(el: JsonElement?): List<SchoolInfoLink> {
            if (el == null || !el.isJsonArray) return emptyList()
            return el.asJsonArray.mapNotNull { item ->
                if (!item.isJsonObject) return@mapNotNull null
                val obj = item.asJsonObject
                val title = obj.get("titel").text()
                val url = obj.get("link").text()
                if (title.isBlank() || url.isBlank()) return@mapNotNull null

                val tagsEl = obj.get("tags")
                val tags = if (tagsEl != null && tagsEl.isJsonArray) {
                    tagsEl.asJsonArray.map { it.text() }.filter { it.isNotBlank() }
                } else {
                    emptyList()
                }

                SchoolInfoLink(
                    title = title,
                    url = url,
                    tags = tags,
                    badge = SchoolInfoTagParser.resolveBadge(tags),
                    targetGroup = SchoolInfoTagParser.resolveTargetGroup(tags),
                    year = SchoolInfoTagParser.resolveYear(tags)
                )
            }
        }

        fun searchCategoryLinks(data: SchoolInfoData, query: String): List<SchoolInfoSearchHit> {
            val tokens = query.trim().lowercase()
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
            if (tokens.isEmpty()) return emptyList()

            return data.categories.flatMap { category ->
                category.links.mapNotNull { link ->
                    val haystack = buildString {
                        append(link.title.lowercase())
                        append(' ')
                        append(category.title.lowercase())
                        append(' ')
                        append(link.badge.label.lowercase())
                        append(' ')
                        append(link.tags.joinToString(" ") { it.lowercase() })
                    }
                    if (tokens.all { haystack.contains(it) }) {
                        SchoolInfoSearchHit(
                            categoryTitle = category.title,
                            link = link
                        )
                    } else {
                        null
                    }
                }
            }
        }
    }
}
