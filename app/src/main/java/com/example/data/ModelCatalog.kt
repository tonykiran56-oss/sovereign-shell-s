package com.example.data

import android.content.Context
import com.example.model.ComputeBackend
import com.example.model.ModelSpec
import org.json.JSONObject

/**
 * Loads the LiteRT-LM model catalog bundled in `assets/models_catalog_litert.json`.
 */
object ModelCatalog {
    const val ASSET_FILE_NAME = "models_catalog_litert.json"

    fun loadFromAssets(context: Context): List<ModelSpec> {
        return runCatching {
            val raw = context.assets.open(ASSET_FILE_NAME).bufferedReader(Charsets.UTF_8).use {
                it.readText()
            }
            val parsed = parseJson(raw)
            if (parsed.isNotEmpty()) parsed else ModelSpec.DEFAULT_CATALOG
        }.getOrDefault(ModelSpec.DEFAULT_CATALOG)
    }

    fun parseJson(json: String): List<ModelSpec> {
        val root = JSONObject(json)
        val array = root.optJSONArray("models") ?: return emptyList()
        val result = mutableListOf<ModelSpec>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            val displayName = obj.optString("displayName", "").trim()
            val fileName = obj.optString("fileName", "").trim()
            val downloadUrl = obj.optString("downloadUrl", "").trim()
            val expectedSizeBytes = obj.optLong("expectedSizeBytes", -1L)
            val expectedSha256 = obj.optString("expectedSha256", "").trim()
            val license = obj.optString("license", "").trim()
            if (
                id.isEmpty() ||
                displayName.isEmpty() ||
                fileName.isEmpty() ||
                downloadUrl.isEmpty() ||
                expectedSizeBytes <= 0L ||
                expectedSha256.isEmpty() ||
                license.isEmpty()
            ) {
                continue
            }
            val backendsArray = obj.optJSONArray("supportedBackends")
            val supportedBackends = if (backendsArray != null) {
                buildList {
                    for (j in 0 until backendsArray.length()) {
                        val rawName = backendsArray.optString(j, "").trim().uppercase()
                        val parsed = runCatching { ComputeBackend.valueOf(rawName) }.getOrNull()
                        if (parsed != null && parsed !in this) {
                            add(parsed)
                        }
                    }
                }.ifEmpty { listOf(ComputeBackend.CPU) }
            } else {
                listOf(ComputeBackend.CPU, ComputeBackend.GPU)
            }
            val revision = obj.optString("revision", "").trim()
            val recommendedMinRamGb = obj.optInt("recommendedMinRamGb", 0).coerceAtLeast(0)
            result += ModelSpec(
                id = id,
                displayName = displayName,
                fileName = fileName,
                downloadUrl = downloadUrl,
                expectedSizeBytes = expectedSizeBytes,
                expectedSha256 = expectedSha256,
                license = license,
                supportedBackends = supportedBackends,
                revision = revision,
                recommendedMinRamGb = recommendedMinRamGb,
            )
        }
        return result
    }
}
