package com.untangle.app.domain.vector

import com.untangle.app.domain.model.BehaviorTaxonomy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.sqrt

interface EmbeddingProvider {
    val modelName: String
    val embeddingVersion: String
    val dimension: Int
    suspend fun embedBatch(texts: List<String>, taskType: String = "RETRIEVAL_DOCUMENT"): List<FloatArray>
}

/**
 * Deterministic, configurable, bilingual (English + Roman Urdu / Hinglish) dense vector embedder.
 * Combines semantic projections onto 16 Tone axes + 16 Behavior axes + signed subword/word feature hashing
 * into an L2-normalized FloatArray, with SHA-256 content-hash caching.
 */
class OnDeviceSemanticEmbedder(
    override val modelName: String = "untangle-bilingual-semantic-v1",
    override val embeddingVersion: String = "v1",
    override val dimension: Int = DEFAULT_DIM
) : EmbeddingProvider {

    companion object {
        const val DEFAULT_DIM = 192
        private const val SEMANTIC_AXES_OFFSET = 32

        private val TONE_ANCHORS: List<List<String>> = listOf(
            listOf("love", "miss you", "care", "jaan", "pyaar", "heart", "sweet"), // 0 affectionate
            listOf("here for you", "understand", "support", "proud", "samajh", "saath"), // 1 supportive
            listOf("take care", "safety", "health", "eat", "sleep", "exam", "drive sleepy", "khayal", "sehat"), // 2 protective
            listOf("don't worry", "it will be okay", "i'm here", "fixhan", "relax", "calm", "sab theek"), // 3 reassuring
            listOf("meeting", "schedule", "tomorrow", "today", "plan", "home", "time"), // 4 neutral
            listOf("annoyed", "tired of", "fed up", "gussa", "frustrated", "irritated"), // 5 frustrated
            listOf("hate", "shut up", "stupid", "pagal", "jahil", "badtameez", "kill", "regret"), // 6 angry
            listOf("brilliant", "slow clap", "just perfect", "wah", "great job sarcasm"), // 7 sarcastic
            listOf("whatever", "fine", "ok", "k", "busy", "hahaha", "time nahi"), // 8 dismissive
            listOf("you always", "you never", "what about you", "only because you", "my fault"), // 9 defensive
            listOf("pathetic", "loser", "worthless", "ghatiya", "zaleel", "bakwas", "trash"), // 10 contemptuous
            listOf("hurt", "pain", "cry", "dil toota", "broken", "sad", "lonely"), // 11 hurt
            listOf("worried", "scared", "afraid", "please reply", "seen", "ignoring", "confused"), // 12 anxious
            listOf("if i ever hurt", "dil se mazrat", "maaf kar dena", "ab nahi disturb", "khush raho"), // 13 passive_aggressive
            listOf("haha", "lol", "lmao", "kidding", "joking", "jk"), // 14 playful
            listOf("sorry", "apologize", "my mistake", "maaf", "my fault", "shouldn't have") // 15 apologetic
        )

        private val BEHAVIOR_ANCHORS: List<List<String>> = listOf(
            listOf("take care", "eat", "sleep", "health", "exam", "here for you", "khayal"), // 0 emotional_support
            listOf("i hear you", "makes sense", "tell me more", "listen", "samajh"), // 1 active_listening
            listOf("don't worry", "proud of you", "always here", "safe"), // 2 reassurance
            listOf("thank you", "appreciate", "shukriya", "both", "together"), // 3 reciprocity
            listOf("my fault", "my mistake", "i was wrong", "i apologize", "shouldn't have"), // 4 accountability
            listOf("need space", "talk tomorrow", "not comfortable", "respect", "cool off"), // 5 boundary_setting
            listOf("busy", "later", "time nahi", "ignore", "avoid", "door"), // 6 avoidance
            listOf("won't talk", "stop talking", "block", "silence", "baat nahi"), // 7 stonewalling
            listOf("only because you", "your fault", "you made me", "blame"), // 8 blame_shifting
            listOf("dil se mazrat", "ab nahi disturb", "if i ever hurt", "after all i did", "guilt"), // 9 guilt_induction
            listOf("overreacting", "too sensitive", "crazy", "imagining", "nautanki", "drama"), // 10 invalidation
            listOf("password", "location", "screen record", "who are you with", "must tell"), // 11 controlling_behavior
            listOf("suicide", "mar jaun", "khudkushi", "regret it", "ruin", "expose", "threat"), // 12 threatening_behavior
            listOf("let's fix", "start fresh", "sorry for", "olive branch", "make it right"), // 13 repair_attempts
            listOf("what about when you", "change subject", "anyway", "never mind"), // 14 deflection
            listOf("goodbye", "delete my number", "remove kr", "khatam", "chhor", "done") // 15 emotional_withdrawal
        )

        fun sha256(text: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun cosineSimilarity(a: FloatArray, b: FloatArray): Double {
            if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0.0
            var dot = 0.0
            var normA = 0.0
            var normB = 0.0
            for (i in a.indices) {
                val va = a[i].toDouble()
                val vb = b[i].toDouble()
                dot += va * vb
                normA += va * va
                normB += vb * vb
            }
            val denom = sqrt(normA) * sqrt(normB)
            return if (denom > 1e-12) dot / denom else 0.0
        }

        fun encodeFloatArray(vector: FloatArray): ByteArray {
            val buf = ByteBuffer.allocate(vector.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (v in vector) buf.putFloat(v)
            return buf.array()
        }

        fun decodeFloatArray(bytes: ByteArray): FloatArray {
            if (bytes.size < 4 || bytes.size % 4 != 0) return FloatArray(0)
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val out = FloatArray(bytes.size / 4)
            for (i in out.indices) out[i] = buf.float
            return out
        }

        fun normalizeForRetrieval(text: String): String {
            return text.lowercase(Locale.ROOT)
                .replace(Regex("""\bsy\b"""), "se")
                .replace(Regex("""\bkr\b"""), "kar")
                .replace(Regex("""\bkbe\b"""), "kabhi")
                .replace(Regex("""\bnhi\b"""), "nahi")
                .replace(Regex("""\bnii\b"""), "nahi")
                .replace(Regex("""\bmre\b"""), "mere")
                .replace(Regex("""\bagr\b"""), "agar")
                .replace(Regex("""\bu\b"""), "you")
                .replace(Regex("""\bur\b"""), "your")
                .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
        }

        fun tokenize(text: String): List<String> {
            return normalizeForRetrieval(text)
                .split(' ')
                .filter { it.length >= 2 }
        }
    }

    private val memoryCache = ConcurrentHashMap<String, FloatArray>()

    override suspend fun embedBatch(texts: List<String>, taskType: String): List<FloatArray> {
        return texts.map { embedSingle(it, taskType) }
    }

    fun embedSingle(text: String, taskType: String = "RETRIEVAL_DOCUMENT"): FloatArray {
        val norm = normalizeForRetrieval(text)
        val cacheKey = "$modelName|$embeddingVersion|$dimension|$taskType|${sha256(norm)}"
        memoryCache[cacheKey]?.let { return it }

        val dim = dimension.coerceAtLeast(64)
        val vec = FloatArray(dim)

        // 1. Semantic Tone projections (0..15)
        for (axis in TONE_ANCHORS.indices) {
            if (axis >= dim) break
            var score = 0f
            for (anchor in TONE_ANCHORS[axis]) {
                if (norm.contains(anchor)) score += 1.6f
            }
            if (score > 0f) vec[axis] += score
        }

        // 2. Semantic Behavior projections (16..31)
        for (axis in BEHAVIOR_ANCHORS.indices) {
            val idx = 16 + axis
            if (idx >= dim) break
            var score = 0f
            for (anchor in BEHAVIOR_ANCHORS[axis]) {
                if (norm.contains(anchor)) score += 1.8f
            }
            if (score > 0f) vec[idx] += score
        }

        // Guardrail boost on axis 2 (protective) & axis 16 (emotional_support)
        if (BehaviorTaxonomy.isProtectiveConcern(text)) {
            if (2 < dim) vec[2] += 2.5f
            if (16 < dim) vec[16] += 2.2f
        }
        if (BehaviorTaxonomy.isDramaNonApology(text)) {
            if (13 < dim) vec[13] += 2.4f
            if (25 < dim) vec[25] += 2.4f
        }

        // 3. Lexical unigrams, bigrams & char 3-grams hashed into remaining dims
        val tokens = tokenize(text)
        val hashSpan = (dim - SEMANTIC_AXES_OFFSET).coerceAtLeast(32)
        val offset = if (dim > SEMANTIC_AXES_OFFSET) SEMANTIC_AXES_OFFSET else 0

        for (i in tokens.indices) {
            val tok = tokens[i]
            addHashedFeature(vec, offset, hashSpan, "w:$tok", 1.0f)
            if (i + 1 < tokens.size) {
                addHashedFeature(vec, offset, hashSpan, "bg:${tok}_${tokens[i + 1]}", 1.25f)
            }
            if (tok.length >= 3) {
                for (c in 0..(tok.length - 3)) {
                    addHashedFeature(vec, offset, hashSpan, "cg:${tok.substring(c, c + 3)}", 0.35f)
                }
            }
        }

        // Slight query/document alignment smoothing
        l2NormalizeInPlace(vec)
        memoryCache[cacheKey] = vec
        return vec
    }

    private fun addHashedFeature(
        vec: FloatArray,
        offset: Int,
        span: Int,
        feature: String,
        weight: Float
    ) {
        val h = feature.hashCode()
        val bucket = offset + (abs(h) % span)
        val sign = if ((h and 1) == 0) 1f else -1f
        vec[bucket] += sign * weight
    }

    private fun l2NormalizeInPlace(vec: FloatArray) {
        var sq = 0.0
        for (v in vec) sq += v * v
        val mag = sqrt(sq).toFloat()
        if (mag > 1e-8f) {
            for (i in vec.indices) vec[i] /= mag
        }
    }
}
