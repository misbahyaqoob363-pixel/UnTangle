package com.untangle.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.untangle.app.domain.parser.LocalOfflineAnalyzer
import com.untangle.app.domain.parser.WhatsAppParser
import com.untangle.app.data.repository.SavedAnalysisRecord
import com.untangle.app.ui.theme.UnTangleTheme

@Preview(showBackground = true, widthDp = 360, heightDp = 640)
@Composable
fun WelcomeScreenLightPreview() {
    UnTangleTheme(darkTheme = false) {
        WelcomeScreen(isDarkMode = false, onToggleTheme = {}, onGetStarted = {})
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 640)
@Composable
fun WelcomeScreenDarkPreview() {
    UnTangleTheme(darkTheme = true) {
        WelcomeScreen(isDarkMode = true, onToggleTheme = {}, onGetStarted = {})
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 640)
@Composable
fun DashboardPreview() {
    val sample = """
        12/05/2025, 09:10 - Aisha: Did you sleep before your exam?
        12/05/2025, 09:14 - Zara: Barely slept tbh
        12/05/2025, 09:15 - Aisha: Why didn't you eat and sleep before your exam?! Take care of your health first!
        12/05/2025, 09:18 - Zara: Thank you for checking on me!
    """.trimIndent()
    val parsed = WhatsAppParser.parse("sample.txt", sample)
    val report = LocalOfflineAnalyzer.analyze(parsed.messages, "Aisha", "Zara", "friends")
    val record = SavedAnalysisRecord(
        id = "preview",
        personA = "Aisha",
        personB = "Zara",
        relationshipType = "friends",
        createdAt = "2026-12-01",
        healthScore = report.overallIndicativeScore,
        headlineVerdict = report.headlineVerdict,
        report = report,
        rawChatText = sample,
        contextNote = "",
        duration = "1 year",
        actionChecks = emptyMap()
    )
    UnTangleTheme(darkTheme = false) {
        SummaryDashboardScreen(
            record = record,
            onOpenFlags = {},
            onOpenAdvisor = {},
            onExportPdf = {},
            onGoHome = {}
        )
    }
}
