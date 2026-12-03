package com.untangle.app.domain.vector

import com.untangle.app.domain.model.BehaviorTaxonomy
import com.untangle.app.domain.model.ChatMessage
import com.untangle.app.domain.model.FlagSeverity
import com.untangle.app.domain.parser.KotlinForensicsEngine
import com.untangle.app.domain.parser.LocalOfflineAnalyzer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KotlinForensicsAndRagTest {

    private fun sampleConversation(): List<ChatMessage> = listOf(
        ChatMessage(1, "12/05/2025 09:00", "Aisha", "Good morning! Did you sleep well before your exam?"),
        ChatMessage(2, "12/05/2025 09:05", "Zara", "Barely slept tbh"),
        ChatMessage(3, "12/05/2025 09:06", "Aisha", "Please don't drive if you're feeling sleepy. Take care of your health!"),
        ChatMessage(4, "12/05/2025 09:08", "Zara", "I am telling you this because I care about you too, please eat something."),
        ChatMessage(5, "12/05/2025 18:10", "Zara", "Why did you ignore me earlier? Whatever, ok, busy as always"),
        ChatMessage(6, "12/05/2025 18:45", "Aisha", "I was in an exam! Don't blame me, it's only because you keep pushing."),
        ChatMessage(7, "12/05/2025 18:47", "Zara", "Agr mre vja sy hurt howa houn to dil sy mazrat, ab nahi disturb karungi goodbye"),
        ChatMessage(8, "12/05/2025 22:15", "Aisha", "Wait please don't disappear, let's talk tomorrow calmly.")
    )

    @Test
    fun `taxonomy covers 57 domains A to H flags and preserves protective concern guardrails`() {
        assertEquals(57, BehaviorTaxonomy.DOMAIN_FLAGS.size)
        assertEquals(16, BehaviorTaxonomy.TONE_LABELS.size)
        assertEquals(16, BehaviorTaxonomy.BEHAVIOR_LABELS.size)
        assertEquals(12, BehaviorTaxonomy.VERBAL_CLASSIFICATIONS.size)

        val protectiveQuotes = listOf(
            "Please don't do that, I'm worried about your safety.",
            "I am telling you this because I care about you.",
            "Don't drive if you're feeling sleepy.",
            "Please take care of your health."
        )
        for (q in protectiveQuotes) {
            assertTrue("Expected protective concern for: $q", BehaviorTaxonomy.isProtectiveConcern(q))
            val cls = BehaviorTaxonomy.classifyMessageMultiLabel(
                ChatMessage(1, "12/05/2025 10:00", "Aisha", q)
            )
            assertEquals(FlagSeverity.GREEN, cls.severity)
            assertEquals(BehaviorTaxonomy.PROTECTIVE_CONCERN_ID, cls.primaryBehaviorId)
            assertTrue("protective" in cls.tones)
        }
    }

    @Test
    fun `martyr non-apology is never graded green in offline analyzer or forensics`() {
        val msgs = sampleConversation()
        val report = LocalOfflineAnalyzer.analyze(msgs, "Aisha", "Zara", "situationship")

        assertNotNull(report.forensics)
        assertTrue(report.forensics!!.chapters.isNotEmpty())
        assertTrue(report.forensics!!.conflictLoops.isNotEmpty())
        assertTrue(report.behavioralEpisodes.isNotEmpty())

        val findings = BehaviorTaxonomy.extractToneAndIntentFindings(report)
        val martyrFinding = findings.firstOrNull { "mazrat" in it.quote.lowercase() || "disturb" in it.quote.lowercase() }
        assertNotNull("Expected martyr non-apology finding to be surfaced", martyrFinding)
        assertTrue(martyrFinding!!.isHostileOrAbusive)
        assertFalse(martyrFinding.isProtectiveOrBenign)
        assertEquals("manip_guilt_tripping", martyrFinding.classificationId)
    }

    @Test
    fun `three level vector pipeline builds session context windows and prevents duplicates`() = runBlocking {
        val msgs = sampleConversation()
        val store = InMemoryVectorIndexStore()
        val embedder = OnDeviceSemanticEmbedder(modelName = "test-model", embeddingVersion = "v1", dimension = 192)
        val episodes = KotlinForensicsEngine.extractValidatedEpisodes(msgs, "Aisha", "Zara")

        val stats1 = KotlinVectorPipeline.indexAnalysis(
            userId = "usr_1",
            analysisId = "an_1",
            messages = msgs,
            episodes = episodes,
            verifiedEvidence = emptyList(),
            store = store,
            embedder = embedder
        )

        // Messages 1-4 (09:00-09:08) and 5-8 (18:10-22:15) have >=4h gap -> split into 2 sessions
        assertEquals(msgs.size, stats1.messageVectors)
        assertTrue(stats1.contextVectors >= 2)
        assertEquals(episodes.size, stats1.episodeVectors)

        // Re-running idempotently must NOT duplicate vectors
        val stats2 = KotlinVectorPipeline.indexAnalysis(
            userId = "usr_1",
            analysisId = "an_1",
            messages = msgs,
            episodes = episodes,
            verifiedEvidence = emptyList(),
            store = store,
            embedder = embedder
        )
        assertEquals(msgs.size, store.getMessageVectors("usr_1", "an_1", "test-model", "v1").size)
        assertEquals(stats1.contextVectors, stats2.contextVectors)

        // Upgrading model/version removes stale vectors and regenerates cleanly
        val v2Embedder = OnDeviceSemanticEmbedder(modelName = "test-model", embeddingVersion = "v2", dimension = 192)
        KotlinVectorPipeline.indexAnalysis(
            userId = "usr_1",
            analysisId = "an_1",
            messages = msgs,
            episodes = episodes,
            verifiedEvidence = emptyList(),
            store = store,
            embedder = v2Embedder
        )
        assertEquals(0, store.getMessageVectors("usr_1", "an_1", "test-model", "v1").size)
        assertEquals(msgs.size, store.getMessageVectors("usr_1", "an_1", "test-model", "v2").size)
    }

    @Test
    fun `hybrid retrieval enforces strict user and analysis isolation and grounds advisor`() = runBlocking {
        val store = InMemoryVectorIndexStore()
        val embedder = OnDeviceSemanticEmbedder()

        val chatUser1 = sampleConversation()
        val chatUser2 = listOf(
            ChatMessage(1, "13/05/2025 11:00", "SecretBob", "Here is the confidential bank PIN 9988"),
            ChatMessage(2, "13/05/2025 11:02", "SecretAlice", "Never tell anyone about PIN 9988")
        )

        val ep1 = KotlinForensicsEngine.extractValidatedEpisodes(chatUser1, "Aisha", "Zara")
        val ep2 = KotlinForensicsEngine.extractValidatedEpisodes(chatUser2, "SecretBob", "SecretAlice")

        KotlinVectorPipeline.indexAnalysis("usr_alpha", "an_shared_id", chatUser1, ep1, emptyList(), store, embedder)
        KotlinVectorPipeline.indexAnalysis("usr_beta", "an_shared_id", chatUser2, ep2, emptyList(), store, embedder)

        val retrievedAlpha = KotlinHybridRetriever.retrieve(
            userId = "usr_alpha",
            analysisId = "an_shared_id",
            query = "PIN 9988 or sleep safety mazrat apology",
            store = store,
            embedder = embedder
        )
        // Must NEVER contain SecretBob's private message even when analysisId collides
        assertTrue(retrievedAlpha.messages.none { "9988" in it.entity.messageText || it.entity.senderId == "SecretBob" })
        assertTrue(retrievedAlpha.contexts.none { "9988" in it.entity.contextText })
        assertTrue(retrievedAlpha.messages.isNotEmpty())

        val report = LocalOfflineAnalyzer.analyze(chatUser1, "Aisha", "Zara", "situationship")
        val advisorResp = LocalOfflineAnalyzer.answerAdvisorOffline(
            question = "Was Zara's mazrat apology genuine or guilt tripping?",
            analysis = report,
            personA = "Aisha",
            personB = "Zara",
            messages = chatUser1,
            retrievalBundle = retrievedAlpha
        )
        assertTrue(advisorResp.retrievalUsed)
        assertTrue(advisorResp.evidenceQuotes.isNotEmpty())
        assertTrue(advisorResp.alternativeExplanations.isNotEmpty())
    }
}
