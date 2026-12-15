package com.myuntis.app.data.repository

import com.google.gson.JsonParser
import com.myuntis.app.BuildConfig
import com.myuntis.app.data.network.UntisApiService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class RemoteUpdateCandidate(
    val versionName: String,
    val versionCode: Int = 0,
    val commitSha: String = "",
    val builtAt: String = "",
    val downloadUrl: String = AppUpdateRepository.DEFAULT_APK_DOWNLOAD_URL,
    val releasePageUrl: String = AppUpdateRepository.RELEASES_PAGE_URL
)

data class UpdateEvaluationResult(
    val updateAvailable: Boolean,
    val bestCandidate: RemoteUpdateCandidate?
)

data class AppUpdateState(
    val installedVersionName: String = AppUpdateEvaluator.normalizeVersion(BuildConfig.VERSION_NAME),
    val installedVersionCode: Int = BuildConfig.VERSION_CODE,
    val installedCommit: String = BuildConfig.GIT_COMMIT,
    val updateAvailable: Boolean = false,
    val latestVersionName: String? = null,
    val latestCommitShort: String? = null,
    val builtAt: String? = null,
    val downloadUrl: String = AppUpdateRepository.DEFAULT_APK_DOWNLOAD_URL,
    val releasePageUrl: String = AppUpdateRepository.RELEASES_PAGE_URL,
    val isChecking: Boolean = false,
    val hasChecked: Boolean = false,
    val error: String? = null
) {
    val versionSummaryLine: String
        get() = if (updateAvailable) {
            val remoteVer = latestVersionName?.let { AppUpdateEvaluator.normalizeVersion(it) }
            val currentVer = installedVersionName
            when {
                !remoteVer.isNullOrBlank() &&
                    AppUpdateEvaluator.compareVersionNames(remoteVer, currentVer) > 0 ->
                    "Neue Version v$remoteVer verfügbar (installiert: v$currentVer)"
                !latestCommitShort.isNullOrBlank() ->
                    "Neuer GitHub-Build ($latestCommitShort) verfügbar"
                else -> "Ein neues Update ist auf GitHub verfügbar"
            }
        } else {
            "Aktuellste Version v$installedVersionName installiert"
        }
}

object AppUpdateEvaluator {

    private val semverRegex = Regex("""v?(\d+(?:\.\d+)*)""")

    fun normalizeVersion(raw: String?): String {
        val cleaned = raw?.trim().orEmpty().trimStart('v', 'V')
        return cleaned.ifBlank { "0.0.0" }
    }

    fun extractSemverFromTag(tagOrName: String?): String? {
        val trimmed = tagOrName?.trim().orEmpty()
        if (trimmed.equals("latest", ignoreCase = true)) return null
        return semverRegex.find(trimmed)?.groupValues?.getOrNull(1)
    }

    /**
     * Compares two dotted version strings numerically segment-by-segment (e.g. "1.10.0" > "1.2.0").
     */
    fun compareVersionNames(remote: String?, installed: String?): Int {
        val rClean = normalizeVersion(remote).substringBefore('-')
        val iClean = normalizeVersion(installed).substringBefore('-')
        val rParts = rClean.split('.').map { it.toIntOrNull() ?: 0 }
        val iParts = iClean.split('.').map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(rParts.size, iParts.size)
        for (idx in 0 until maxLen) {
            val r = rParts.getOrElse(idx) { 0 }
            val i = iParts.getOrElse(idx) { 0 }
            if (r != i) return r.compareTo(i)
        }
        return 0
    }

    fun isCandidateNewer(
        candidate: RemoteUpdateCandidate,
        installedVersionName: String,
        installedVersionCode: Int,
        installedCommit: String
    ): Boolean {
        val normalizedCandidateVer = normalizeVersion(candidate.versionName)
        val hasCandidateVer = normalizedCandidateVer != "0.0.0"
        val cmp = if (hasCandidateVer) {
            compareVersionNames(normalizedCandidateVer, installedVersionName)
        } else 0

        if (cmp > 0) return true
        if (cmp < 0) return false

        if (candidate.versionCode > installedVersionCode && installedVersionCode > 0) {
            return true
        }

        val localCommit = installedCommit.trim()
        val remoteCommit = candidate.commitSha.trim()
        if (localCommit.isNotBlank() && remoteCommit.isNotBlank() &&
            !localCommit.equals(remoteCommit, ignoreCase = true)
        ) {
            return true
        }

        return false
    }

    fun evaluate(
        candidates: List<RemoteUpdateCandidate>,
        installedVersionName: String = BuildConfig.VERSION_NAME,
        installedVersionCode: Int = BuildConfig.VERSION_CODE,
        installedCommit: String = BuildConfig.GIT_COMMIT
    ): UpdateEvaluationResult {
        val newer = candidates.filter {
            isCandidateNewer(
                candidate = it,
                installedVersionName = installedVersionName,
                installedVersionCode = installedVersionCode,
                installedCommit = installedCommit
            )
        }
        if (newer.isEmpty()) {
            return UpdateEvaluationResult(updateAvailable = false, bestCandidate = null)
        }

        val best = newer.maxWithOrNull { a, b ->
            val vCmp = compareVersionNames(a.versionName, b.versionName)
            if (vCmp != 0) return@maxWithOrNull vCmp
            val cCmp = a.versionCode.compareTo(b.versionCode)
            if (cCmp != 0) return@maxWithOrNull cCmp
            a.commitSha.isNotBlank().compareTo(b.commitSha.isNotBlank())
        }
        return UpdateEvaluationResult(updateAvailable = best != null, bestCandidate = best)
    }

    fun parseVersionJson(rawJson: String): RemoteUpdateCandidate? {
        return runCatching {
            val obj = JsonParser.parseString(rawJson).asJsonObject
            val versionName = obj.get("versionName")?.asString?.trim().orEmpty()
            val versionCode = obj.get("versionCode")?.asInt ?: 0
            val commit = obj.get("commit")?.asString?.trim().orEmpty()
            val builtAt = obj.get("builtAt")?.asString?.trim().orEmpty()
            val apkUrl = obj.get("apkUrl")?.asString?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: AppUpdateRepository.DEFAULT_APK_DOWNLOAD_URL
            if (versionName.isBlank() && commit.isBlank() && versionCode <= 0) return null
            RemoteUpdateCandidate(
                versionName = normalizeVersion(versionName),
                versionCode = versionCode,
                commitSha = commit,
                builtAt = builtAt,
                downloadUrl = apkUrl,
                releasePageUrl = AppUpdateRepository.RELEASES_PAGE_URL
            )
        }.getOrNull()
    }

    fun parseReleasesJson(rawJson: String): List<RemoteUpdateCandidate> {
        return runCatching {
            val array = JsonParser.parseString(rawJson).asJsonArray
            array.mapNotNull { el ->
                val obj = el.asJsonObject
                val draft = obj.get("draft")?.takeIf { !it.isJsonNull }?.asBoolean == true
                val prerelease = obj.get("prerelease")?.takeIf { !it.isJsonNull }?.asBoolean == true
                if (draft || prerelease) return@mapNotNull null

                val tagName = obj.get("tag_name")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                val releaseName = obj.get("name")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                val htmlUrl = obj.get("html_url")?.takeIf { !it.isJsonNull }?.asString
                    ?: AppUpdateRepository.RELEASES_PAGE_URL
                val publishedAt = obj.get("published_at")?.takeIf { !it.isJsonNull }?.asString.orEmpty()

                val assets = obj.getAsJsonArray("assets")
                var apkUrl: String? = null
                var assetUpdatedAt = publishedAt
                assets?.forEach { assetEl ->
                    val aObj = assetEl.asJsonObject
                    val aName = aObj.get("name")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                    val dlUrl = aObj.get("browser_download_url")?.takeIf { !it.isJsonNull }?.asString
                    if (aName.endsWith(".apk", ignoreCase = true) && !dlUrl.isNullOrBlank()) {
                        apkUrl = dlUrl
                        assetUpdatedAt = aObj.get("updated_at")?.takeIf { !it.isJsonNull }?.asString
                            ?: publishedAt
                    }
                }

                val versionFromTag = extractSemverFromTag(tagName)
                    ?: extractSemverFromTag(releaseName)
                    ?: "0.0.0"

                RemoteUpdateCandidate(
                    versionName = versionFromTag,
                    versionCode = 0,
                    commitSha = "",
                    builtAt = assetUpdatedAt,
                    downloadUrl = apkUrl ?: htmlUrl,
                    releasePageUrl = htmlUrl
                )
            }
        }.getOrDefault(emptyList())
    }
}

@Singleton
class AppUpdateRepository @Inject constructor(
    private val apiService: UntisApiService
) {
    private val checkMutex = Mutex()
    private val _state = MutableStateFlow(AppUpdateState())
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    private val _showStartupPrompt = MutableStateFlow(false)
    val showStartupPrompt: StateFlow<Boolean> = _showStartupPrompt.asStateFlow()

    @Volatile
    private var startupPromptShown = false

    @Volatile
    private var startupCheckStarted = false

    fun dismissStartupPrompt() {
        _showStartupPrompt.value = false
    }

    suspend fun checkOnStartup() {
        if (startupCheckStarted) return
        startupCheckStarted = true
        checkForUpdates(force = false, allowPrompt = true)
    }

    suspend fun checkNow() {
        checkForUpdates(force = true, allowPrompt = false)
    }

    private suspend fun checkForUpdates(force: Boolean, allowPrompt: Boolean) {
        checkMutex.withLock {
            if (!force && _state.value.hasChecked) return
            _state.update { it.copy(isChecking = true, error = null) }

            try {
                val candidates = mutableListOf<RemoteUpdateCandidate>()
                var anyNetworkSuccess = false

                // 1. Primary: version.json attached to GitHub Release "latest" (CDN, no API rate limit)
                val versionJsonRaw = withContext(Dispatchers.IO) {
                    runCatching { apiService.getRawJson(LATEST_VERSION_JSON_URL) }
                        .getOrNull()
                        ?.let { resp ->
                            val text = if (resp.isSuccessful) resp.body()?.string() else {
                                resp.body()?.close()
                                null
                            }
                            text
                        }
                }
                if (!versionJsonRaw.isNullOrBlank()) {
                    anyNetworkSuccess = true
                    AppUpdateEvaluator.parseVersionJson(versionJsonRaw)?.let { candidates.add(it) }
                }

                // 2. Secondary: GitHub Releases API (also catches versioned release tags like v1.0.1)
                val releasesRaw = withContext(Dispatchers.IO) {
                    runCatching { apiService.getRawJson(RELEASES_API_URL) }
                        .getOrNull()
                        ?.let { resp ->
                            val text = if (resp.isSuccessful) resp.body()?.string() else {
                                resp.body()?.close()
                                null
                            }
                            text
                        }
                }
                if (!releasesRaw.isNullOrBlank()) {
                    anyNetworkSuccess = true
                    candidates.addAll(AppUpdateEvaluator.parseReleasesJson(releasesRaw))
                }

                val evaluation = AppUpdateEvaluator.evaluate(candidates)
                val best = evaluation.bestCandidate

                _state.update { current ->
                    current.copy(
                        updateAvailable = evaluation.updateAvailable,
                        latestVersionName = best?.versionName?.takeIf { it != "0.0.0" }
                            ?: current.installedVersionName,
                        latestCommitShort = best?.commitSha?.takeIf { it.isNotBlank() }?.take(7),
                        builtAt = best?.builtAt?.takeIf { it.isNotBlank() },
                        downloadUrl = best?.downloadUrl ?: DEFAULT_APK_DOWNLOAD_URL,
                        releasePageUrl = best?.releasePageUrl ?: RELEASES_PAGE_URL,
                        isChecking = false,
                        hasChecked = true,
                        error = if (!anyNetworkSuccess) "Update-Prüfung fehlgeschlagen" else null
                    )
                }

                if (evaluation.updateAvailable && allowPrompt && !startupPromptShown) {
                    startupPromptShown = true
                    _showStartupPrompt.value = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update {
                    it.copy(
                        isChecking = false,
                        hasChecked = true,
                        error = "Update-Prüfung fehlgeschlagen"
                    )
                }
            }
        }
    }

    companion object {
        const val LATEST_VERSION_JSON_URL =
            "https://github.com/azidiu/MyUntis/releases/download/latest/version.json"
        const val RELEASES_API_URL =
            "https://api.github.com/repos/azidiu/MyUntis/releases?per_page=5"
        const val DEFAULT_APK_DOWNLOAD_URL =
            "https://github.com/azidiu/MyUntis/releases/download/latest/MyUntis.apk"
        const val RELEASES_PAGE_URL =
            "https://github.com/azidiu/MyUntis/releases"
    }
}
