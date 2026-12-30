package com.example.data

import com.example.model.MemoryEntry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.sqrt

/**
 * Pure Kotlin vector serialization, similarity, content hashing, and Reciprocal Rank Fusion (RRF)
 * helpers for Stage 6.4 hybrid RAG retrieval.
 */
object VectorMath {

    /**
     * L2-normalizes [vector] so cosine similarity reduces to a dot product.
     * Returns a zero-filled copy if the norm is zero or non-finite.
     */
    fun l2Normalize(vector: FloatArray): FloatArray {
        if (vector.isEmpty()) return vector
        var sumSq = 0.0
        for (v in vector) {
            if (!v.isFinite()) return FloatArray(vector.size)
            sumSq += v.toDouble() * v.toDouble()
        }
        val norm = sqrt(sumSq)
        if (norm <= 1e-12 || !norm.isFinite()) {
            return FloatArray(vector.size)
        }
        val inv = (1.0 / norm).toFloat()
        return FloatArray(vector.size) { i -> vector[i] * inv }
    }

    /**
     * Cosine similarity between two equal-length float vectors.
     * Works safely for both unit-normalized and unnormalized inputs.
     */
    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || a.size != b.size) return 0f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val av = a[i].toDouble()
            val bv = b[i].toDouble()
            if (!av.isFinite() || !bv.isFinite()) return 0f
            dot += av * bv
            normA += av * av
            normB += bv * bv
        }
        val denom = sqrt(normA * normB)
        if (denom <= 1e-12 || !denom.isFinite()) return 0f
        return (dot / denom).toFloat().coerceIn(-1f, 1f)
    }

    /**
     * Fast dot product assuming both vectors are already L2-normalized.
     */
    fun dotNormalized(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || a.size != b.size) return 0f
        var dot = 0.0
        for (i in a.indices) {
            dot += a[i].toDouble() * b[i].toDouble()
        }
        if (!dot.isFinite()) return 0f
        return dot.toFloat().coerceIn(-1f, 1f)
    }

    /**
     * Serializes a float vector to a little-endian IEEE 754 byte array (4 bytes per element).
     */
    fun floatArrayToBlob(vector: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(vector.size * Float.SIZE_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN)
        for (v in vector) {
            buffer.putFloat(v)
        }
        return buffer.array()
    }

    /**
     * Deserializes a little-endian IEEE 754 byte array into a [FloatArray].
     * Returns an empty array if the blob size does not match [expectedDims] (when > 0) or is misaligned.
     */
    fun blobToFloatArray(blob: ByteArray, expectedDims: Int = 0): FloatArray {
        if (blob.isEmpty() || blob.size % Float.SIZE_BYTES != 0) return FloatArray(0)
        val count = blob.size / Float.SIZE_BYTES
        if (expectedDims > 0 && count != expectedDims) return FloatArray(0)
        val buffer = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(count) { buffer.getFloat() }
    }

    /**
     * Returns a stable 16-hex-char SHA-256 prefix for detecting stale document embeddings.
     */
    fun contentHash(title: String, content: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val payload = "${title.trim()}\u0000${content.trim()}".toByteArray(Charsets.UTF_8)
        val hash = digest.digest(payload)
        val sb = StringBuilder(16)
        for (i in 0 until 8) {
            sb.append("%02x".format(hash[i]))
        }
        return sb.toString()
    }

    data class ScoredRrfEntry(
        val entry: MemoryEntry,
        val rrfScore: Double,
        val bm25Rank: Int?,
        val vectorRank: Int?,
    )

    /**
     * Combines two ranked lists (BM25 lexical rank and cosine vector rank) via
     * Reciprocal Rank Fusion: `score(d) = sum(1 / (k + rank_1based))`.
     *
     * Deduplicates by [MemoryEntry.id] and sorts deterministically by RRF score descending,
     * then by best individual rank, then by `updatedAt` descending.
     */
    fun fuseWithRrf(
        bm25Ranked: List<MemoryEntry>,
        vectorRanked: List<MemoryEntry>,
        k: Int = DEFAULT_RRF_K,
        limit: Int = Int.MAX_VALUE,
    ): List<MemoryEntry> = fuseWithRrfDetailed(
        bm25Ranked = bm25Ranked,
        vectorRanked = vectorRanked,
        k = k,
        limit = limit,
    ).map { it.entry }

    fun fuseWithRrfDetailed(
        bm25Ranked: List<MemoryEntry>,
        vectorRanked: List<MemoryEntry>,
        k: Int = DEFAULT_RRF_K,
        limit: Int = Int.MAX_VALUE,
    ): List<ScoredRrfEntry> {
        if (limit <= 0) return emptyList()
        val safeK = k.coerceAtLeast(1).toDouble()
        val bm25Unique = bm25Ranked.distinctBy { it.id }
        val vectorUnique = vectorRanked.distinctBy { it.id }

        val entriesById = LinkedHashMap<String, MemoryEntry>()
        val bm25Ranks = HashMap<String, Int>()
        val vectorRanks = HashMap<String, Int>()
        val scores = HashMap<String, Double>()

        bm25Unique.forEachIndexed { idx, entry ->
            val rank = idx + 1
            entriesById.putIfAbsent(entry.id, entry)
            bm25Ranks[entry.id] = rank
            scores[entry.id] = (scores[entry.id] ?: 0.0) + (1.0 / (safeK + rank))
        }

        vectorUnique.forEachIndexed { idx, entry ->
            val rank = idx + 1
            entriesById.putIfAbsent(entry.id, entry)
            vectorRanks[entry.id] = rank
            scores[entry.id] = (scores[entry.id] ?: 0.0) + (1.0 / (safeK + rank))
        }

        return entriesById.values
            .map { entry ->
                ScoredRrfEntry(
                    entry = entry,
                    rrfScore = scores[entry.id] ?: 0.0,
                    bm25Rank = bm25Ranks[entry.id],
                    vectorRank = vectorRanks[entry.id],
                )
            }
            .sortedWith(
                compareByDescending<ScoredRrfEntry> { it.rrfScore }
                    .thenBy { minOf(it.bm25Rank ?: Int.MAX_VALUE, it.vectorRank ?: Int.MAX_VALUE) }
                    .thenByDescending { it.entry.updatedAt }
                    .thenBy { it.entry.id }
            )
            .take(limit)
    }

    const val DEFAULT_RRF_K = 60
}
