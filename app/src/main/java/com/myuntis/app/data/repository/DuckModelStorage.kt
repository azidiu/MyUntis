package com.myuntis.app.data.repository

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.nio.ByteBuffer
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

enum class DuckModelSource {
    NONE,
    BUNDLED_ASSET,
    IMPORTED_FILE
}

@Singleton
class DuckModelStorage @Inject constructor(
    @ApplicationContext private val context: Context,
    @Named("rawOkHttpClient") private val httpClient: OkHttpClient
) {
    private val importedFile: File
        get() = File(context.filesDir, ASSET_FILENAME)

    private val _modelSource = MutableStateFlow(detectSource())
    val modelSource: StateFlow<DuckModelSource> = _modelSource.asStateFlow()

    fun detectSource(): DuckModelSource {
        val assetPresent = runCatching {
            context.assets.open(ASSET_FILENAME).use { stream ->
                val header = ByteArray(4)
                val read = stream.read(header)
                read == 4 && isGlbMagic(header)
            }
        }.getOrDefault(false)
        if (assetPresent) {
            return DuckModelSource.BUNDLED_ASSET
        }
        if (importedFile.exists() && isValidGlbFile(importedFile)) {
            return DuckModelSource.IMPORTED_FILE
        }
        return DuckModelSource.NONE
    }

    fun refreshSource() {
        _modelSource.value = detectSource()
    }

    suspend fun importModelFromUri(uri: Uri): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val tmp = File(context.filesDir, "$ASSET_FILENAME.tmp")
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Datei konnte nicht geöffnet werden.")
            input.use { src ->
                tmp.outputStream().use { dst ->
                    src.copyTo(dst)
                }
            }
            validateAndCommitTempFile(tmp)
        }
    }

    suspend fun importModelFromUrl(url: String = DEFAULT_GITHUB_RAW_URL): Result<Long> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanUrl = normalizeGitHubUrl(url.trim())
                val request = Request.Builder()
                    .url(cleanUrl)
                    .get()
                    .build()
                val tmp = File(context.filesDir, "$ASSET_FILENAME.tmp")
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("Download fehlgeschlagen (HTTP ${response.code}).")
                    }
                    val body = response.body
                        ?: throw IllegalStateException("Leere Antwort vom Server.")
                    body.byteStream().use { src ->
                        tmp.outputStream().use { dst ->
                            src.copyTo(dst)
                        }
                    }
                }
                validateAndCommitTempFile(tmp)
            }
        }

    private fun validateAndCommitTempFile(tmp: File): Long {
        val len = tmp.length()
        if (len < MIN_GLB_BYTES) {
            tmp.delete()
            throw IllegalArgumentException(
                "Die Datei ist nur $len Bytes groß (kein vollständiges .glb-Modell). " +
                    "Falls sie auf GitHub liegt, lade dort bitte die echte Binärdatei hoch."
            )
        }
        val header = ByteArray(4)
        tmp.inputStream().use { it.read(header) }
        if (!isGlbMagic(header)) {
            tmp.delete()
            throw IllegalArgumentException("Die Datei hat kein gültiges .glb-Format (glTF-Header fehlt).")
        }
        if (importedFile.exists()) importedFile.delete()
        if (!tmp.renameTo(importedFile)) {
            tmp.copyTo(importedFile, overwrite = true)
            tmp.delete()
        }
        _modelSource.value = DuckModelSource.IMPORTED_FILE
        return importedFile.length()
    }

    suspend fun removeImportedModel() = withContext(Dispatchers.IO) {
        if (importedFile.exists()) importedFile.delete()
        _modelSource.value = detectSource()
    }

    suspend fun readModelBytes(): ByteBuffer? = withContext(Dispatchers.IO) {
        val bytes = when (detectSource()) {
            DuckModelSource.IMPORTED_FILE -> runCatching { importedFile.readBytes() }.getOrNull()
            DuckModelSource.BUNDLED_ASSET -> runCatching {
                context.assets.open(ASSET_FILENAME).use { it.readBytes() }
            }.getOrNull()
            DuckModelSource.NONE -> null
        } ?: return@withContext null

        ByteBuffer.allocateDirect(bytes.size).apply {
            put(bytes)
            rewind()
        }
    }

    companion object {
        const val ASSET_FILENAME = "plushy_ente.glb"
        const val DEFAULT_GITHUB_RAW_URL =
            "https://raw.githubusercontent.com/azidiu/Plush/refs/heads/main/plushy_ente.glb"
        private const val MIN_GLB_BYTES = 1024L

        internal fun normalizeGitHubUrl(url: String): String {
            // Convert https://github.com/<owner>/<repo>/blob/<branch>/<path> to raw URL
            val regex = Regex("^https://github\\.com/([^/]+)/([^/]+)/blob/(.+)$")
            val match = regex.matchEntire(url) ?: return url
            val (owner, repo, rest) = match.destructured
            return "https://raw.githubusercontent.com/$owner/$repo/$rest"
        }

        internal fun isGlbMagic(header: ByteArray): Boolean =
            header.size >= 4 &&
                header[0] == 'g'.code.toByte() &&
                header[1] == 'l'.code.toByte() &&
                header[2] == 'T'.code.toByte() &&
                header[3] == 'F'.code.toByte()

        private fun isValidGlbFile(file: File): Boolean {
            if (!file.exists() || file.length() < MIN_GLB_BYTES) return false
            val header = ByteArray(4)
            return runCatching {
                file.inputStream().use { it.read(header) == 4 && isGlbMagic(header) }
            }.getOrDefault(false)
        }
    }
}
