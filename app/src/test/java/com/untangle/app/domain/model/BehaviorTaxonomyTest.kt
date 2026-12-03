package com.untangle.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BehaviorTaxonomyTest {

    @Test
    fun `protective scolding for exam or health is never misclassified as rudeness`() {
        val quote = "Why didn't you sleep and eat properly before your exam? Take care of your health!"
        val normalized = BehaviorTaxonomy.normalizeBehaviorId(
            rawBehaviorId = "disrespect_contempt_insults",
            quote = quote,
            tone = "Firm concern",
            reasonBehindBehavior = "Looking out for recipient's health before exam"
        )

        assertEquals(BehaviorTaxonomy.PROTECTIVE_CONCERN_ID, normalized)
        assertEquals("Protective Concern", BehaviorTaxonomy.humanizeLabel(normalized))

        val sleepDrive = BehaviorTaxonomy.normalizeBehaviorId(
            rawBehaviorId = "control_monitoring_demands",
            quote = "Don't drive if you're feeling sleepy.",
            tone = "Firm",
            reasonBehindBehavior = "Safety concern"
        )
        assertEquals(BehaviorTaxonomy.PROTECTIVE_CONCERN_ID, sleepDrive)

        assertTrue(BehaviorTaxonomy.isDramaNonApology("Agr mre vja sy khein be kbe be hurt Howa houn to Dil sy mazrat"))
        // Contextual rule: isolated conditional phrase is NOT automatically reclassified without context
        assertEquals(
            "accountability_genuine_repair",
            BehaviorTaxonomy.normalizeBehaviorId(
                rawBehaviorId = "accountability_genuine_repair",
                quote = "Agar kabhi hurt hua ho to dil se mazrat",
                tone = "",
                reasonBehindBehavior = ""
            )
        )
        // Contextual classifier flags conditional martyr apology when paired with blame-shifting follow-up
        val martyrCls = BehaviorTaxonomy.classifyMessageMultiLabel(
            message = ChatMessage(2, "20/01/25 10:02", "B", "Agar kabhi hurt hua ho to dil se mazrat, ab nii disturb karunga"),
            prevMessage = ChatMessage(1, "20/01/25 10:00", "A", "Mujhe bura laga"),
            nextMessage = ChatMessage(3, "20/01/25 10:05", "B", "Sab tumhari galti hai, you overreact")
        )
        assertEquals("manip_guilt_tripping", martyrCls.primaryBehaviorId)

        // Genuine ownership after conditional opener stays GREEN repair
        val genuineCls = BehaviorTaxonomy.classifyMessageMultiLabel(
            message = ChatMessage(2, "20/01/25 10:02", "B", "If I hurt you today, I was wrong and my mistake"),
            prevMessage = ChatMessage(1, "20/01/25 10:00", "A", "You snapped at me earlier"),
            nextMessage = ChatMessage(3, "20/01/25 10:05", "B", "Let's fix this calmly")
        )
        assertEquals("accountability_genuine_repair", genuineCls.primaryBehaviorId)
    }

    @Test
    fun `offline five level analyzer builds snapshot cycles words vs actions and counter evidence`() {
        val sample = listOf(
            ChatMessage(1, "10/01/25 20:00", "A", "Please stop joking about my work."),
            ChatMessage(2, "10/01/25 20:01", "B", "It was just a joke, why are you so sensitive?"),
            ChatMessage(3, "10/01/25 20:10", "B", "I promise I care about your feelings and won't do it again."),
            ChatMessage(4, "10/01/25 20:20", "B", "You keep making me act this way, always your fault."),
            ChatMessage(5, "11/01/25 10:00", "A", "I'm swamped right now, let's talk tomorrow calmly.")
        )
        val report = com.untangle.app.domain.parser.LocalOfflineAnalyzer.analyze(
            messages = sample,
            personA = "A",
            personB = "B",
            lensId = "situationship"
        )
        assertEquals(5, report.coverageInfo.totalMessages)
        assertEquals(100.0, report.coverageInfo.coveragePercent, 0.01)
        assertTrue(report.hiddenBehaviors.isNotEmpty())
        assertTrue(report.wordsVsActions.isNotEmpty())
        assertTrue(report.keyMoments.isNotEmpty())
        assertTrue(report.realityCheck.whatsHappening.isNotBlank())
    }

    @Test
    fun `strict verbatim verifier rejects hallucinated quotes and accepts exact matches`() {
        val messages = listOf(
            ChatMessage(1, "12/05/2025 10:00", "Aisha", "Please eat something before heading to your exam."),
            ChatMessage(2, "12/05/2025 10:05", "Zara", "Okay I will grab breakfast now.")
        )

        val verified = BehaviorTaxonomy.verifyVerbatimQuote(
            quote = "eat something before heading to your exam",
            speaker = "Aisha",
            messageIndex = 1,
            messages = messages
        )
        assertNotNull(verified)
        assertEquals(1, verified?.index)

        val hallucinated = BehaviorTaxonomy.verifyVerbatimQuote(
            quote = "You are completely useless and I hate talking to you",
            speaker = "Aisha",
            messageIndex = 1,
            messages = messages
        )
        assertNull(hallucinated)
    }

    @Test
    fun `extractFlags returns empty lists with zero fake fallback items when no flags exist`() {
        val emptyReport = Report(
            personAProfile = PersonProfileV2(name = "Alex"),
            personBProfile = PersonProfileV2(name = "Maya")
        )
        val (green, watch, red) = BehaviorTaxonomy.extractFlags(emptyReport)
        assertTrue(green.isEmpty())
        assertTrue(watch.isEmpty())
        assertTrue(red.isEmpty())
    }

    @Test
    fun `extractToneAndIntentFindings keeps protective concern benign and humanized`() {
        val report = Report(
            personAProfile = PersonProfileV2(
                name = "Aisha",
                topPatterns = listOf(
                    TopPattern(
                        behaviorLabel = "Contempt, Insults & Mockery",
                        behaviorId = "disrespect_contempt_insults",
                        count = 1,
                        evidence = listOf(
                            VerifiedEvidence(
                                messageIndex = 3,
                                timestamp = "12/05/2025 09:15",
                                speaker = "Aisha",
                                quote = "Why didn't you eat before your exam? Take care of your health first!",
                                tone = "Firm / Caring",
                                reasonBehindBehavior = "Protecting Zara's health during exam stress"
                            )
                        )
                    )
                )
            ),
            personBProfile = PersonProfileV2(name = "Zara")
        )

        val findings = BehaviorTaxonomy.extractToneAndIntentFindings(report)
        assertEquals(1, findings.size)
        assertEquals("Protective Concern", findings[0].classificationLabel)
        assertTrue(findings[0].isProtectiveOrBenign)
        assertFalse(findings[0].isHostileOrAbusive)
    }
}
