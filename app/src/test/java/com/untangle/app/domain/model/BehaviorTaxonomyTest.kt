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
        assertEquals(
            "manip_guilt_tripping",
            BehaviorTaxonomy.normalizeBehaviorId(
                rawBehaviorId = "accountability_genuine_repair",
                quote = "Agar kabhi hurt hua ho to dil se mazrat",
                tone = "",
                reasonBehindBehavior = ""
            )
        )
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
