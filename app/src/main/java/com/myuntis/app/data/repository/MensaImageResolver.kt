package com.myuntis.app.data.repository

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale

/**
 * Resolves dish titles and optional "Bild" file names from mensa_plaene.json
 * against the https://bilder.zidiu1.com/index.json catalog.
 */
class MensaImageIndex private constructor(
    private val keyToUrl: Map<String, String>,
    private val stemToUrl: Map<String, String>
) {

    fun resolve(dish: String, bild: String? = null): String? {
        val dishKey = normalizeDishKey(dish)
        if (dishKey.isNotEmpty()) {
            keyToUrl[dishKey]?.let { return it }
        }

        val cleanBild = bild?.trim().orEmpty()
        if (cleanBild.isNotEmpty()) {
            val stem = cleanBild.substringBeforeLast('.')
            stemToUrl[stem.lowercase(Locale.ROOT)]?.let { return it }
            val bildKey = normalizeDishKey(stem.replace('_', ' '))
            if (bildKey.isNotEmpty()) {
                keyToUrl[bildKey]?.let { return it }
            }
        }
        return null
    }

    companion object {
        private val COMBINING_MARKS = Regex("\\p{InCombiningDiacriticalMarks}+")
        private val NON_ALNUM = Regex("[^a-z0-9]")

        /**
         * Normalizes a dish title before the first semicolon using the exact
         * bilder.zidiu1.com key rule:
         * split ';', lowercase, umlauts/ß -> ae/oe/ue/ss, strip diacritics, keep [a-z0-9].
         */
        fun normalizeDishKey(rawTitle: String): String {
            val head = rawTitle
                .substringBefore(';')
                .trim()
                .lowercase(Locale.ROOT)
                .replace("ä", "ae")
                .replace("ö", "oe")
                .replace("ü", "ue")
                .replace("ß", "ss")
            val normalized = Normalizer.normalize(head, Normalizer.Form.NFD)
                .replace(COMBINING_MARKS, "")
            return normalized.replace(NON_ALNUM, "")
        }

        private fun JsonElement?.text(): String =
            if (this != null && this.isJsonPrimitive) this.asString.trim() else ""

        fun fromJson(root: JsonObject): MensaImageIndex? {
            val base = root.get("base").text()
                .trimEnd('/')
                .ifBlank { MensaConfig.IMAGES_BASE_URL }

            val urlByFile = LinkedHashMap<String, String>()
            val keyToUrl = LinkedHashMap<String, String>()
            val stemToUrl = LinkedHashMap<String, String>()

            val filesEl = root.get("files")
            if (filesEl != null && filesEl.isJsonArray) {
                for (itemEl in filesEl.asJsonArray) {
                    if (!itemEl.isJsonObject) continue
                    val obj = itemEl.asJsonObject
                    val fileName = obj.get("file").text()
                    if (fileName.isBlank()) continue

                    val version = obj.get("v").text()
                    val encodedUrl = obj.get("url").text().ifBlank {
                        val encodedFile = URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
                        if (version.isNotBlank()) "$base/$encodedFile?v=$version" else "$base/$encodedFile"
                    }

                    urlByFile[fileName] = encodedUrl
                    val stem = fileName.substringBeforeLast('.')
                    if (stem.isNotBlank()) {
                        stemToUrl[stem.lowercase(Locale.ROOT)] = encodedUrl
                        val stemKey = normalizeDishKey(stem.replace('_', ' '))
                        if (stemKey.isNotEmpty()) keyToUrl.putIfAbsent(stemKey, encodedUrl)
                    }

                    val name = obj.get("name").text()
                    if (name.isNotBlank()) {
                        val nameKey = normalizeDishKey(name)
                        if (nameKey.isNotEmpty()) keyToUrl.putIfAbsent(nameKey, encodedUrl)
                    }

                    val keysEl = obj.get("keys")
                    if (keysEl != null && keysEl.isJsonArray) {
                        for (kEl in keysEl.asJsonArray) {
                            val k = kEl.text()
                            if (k.isNotBlank()) {
                                keyToUrl[k] = encodedUrl
                                val normK = normalizeDishKey(k)
                                if (normK.isNotEmpty()) keyToUrl.putIfAbsent(normK, encodedUrl)
                            }
                        }
                    }
                }
            }

            val byKeyEl = root.get("byKey")
            if (byKeyEl != null && byKeyEl.isJsonObject) {
                for ((key, fileEl) in byKeyEl.asJsonObject.entrySet()) {
                    val fileName = fileEl.text()
                    if (fileName.isBlank()) continue
                    val url = urlByFile[fileName] ?: run {
                        val encodedFile = URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
                        "$base/$encodedFile"
                    }
                    if (key.isNotBlank()) {
                        keyToUrl[key] = url
                        val normKey = normalizeDishKey(key)
                        if (normKey.isNotEmpty()) keyToUrl.putIfAbsent(normKey, url)
                    }
                }
            }

            return if (keyToUrl.isEmpty() && stemToUrl.isEmpty()) null
            else MensaImageIndex(keyToUrl = keyToUrl, stemToUrl = stemToUrl)
        }
    }
}
