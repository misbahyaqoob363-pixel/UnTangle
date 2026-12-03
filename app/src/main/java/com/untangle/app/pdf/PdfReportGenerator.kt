package com.untangle.app.pdf

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.untangle.app.data.repository.SavedAnalysisRecord
import com.untangle.app.domain.model.BehaviorFlagItem
import com.untangle.app.domain.model.BehaviorTaxonomy
import com.untangle.app.domain.model.DefaultLenses
import com.untangle.app.domain.model.FlagSeverity
import com.untangle.app.domain.parser.ChatMetrics
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

object PdfReportGenerator {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 36f
    private const val MARGIN_TOP = 38f
    private const val MARGIN_BOTTOM = 42f
    private const val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN_X * 2)

    private val INK = Color.parseColor("#0F0E17")
    private val MUTED = Color.parseColor("#475569")
    private val LIGHT_MUTED = Color.parseColor("#64748B")
    private val BORDER = Color.parseColor("#CBD5E1")
    private val SURFACE_SOFT = Color.parseColor("#F8FAFC")
    private val PURPLE = Color.parseColor("#7C3AED")
    private val PINK = Color.parseColor("#FF4D8D")
    private val MINT = Color.parseColor("#059669")
    private val MINT_BG = Color.parseColor("#ECFDF5")
    private val WARN = Color.parseColor("#D97706")
    private val WARN_BG = Color.parseColor("#FFFBEB")
    private val RED = Color.parseColor("#DC2626")
    private val RED_BG = Color.parseColor("#FEF2F2")
    private val CREAM_BG = Color.parseColor("#FFF8EE")

    fun generatePdf(context: Context, record: SavedAnalysisRecord): File {
        val reportsDir = File(context.cacheDir, "reports").apply { mkdirs() }
        val safeLens = record.relationshipType.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val outFile = File(reportsDir, "UnTangle_${safeLens}_Report.pdf")

        val document = PdfDocument()
        val state = PdfCursor(document)

        val report = record.report
        val lens = DefaultLenses.resolve(record.relationshipType)
        val score = report.overallIndicativeScore.coerceIn(0, 100)
        val dateStr = LocalDate.now().format(DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US))

        // 1. Header Banner
        state.drawHeader(
            title = "UnTangle Relationship Intelligence Report",
            subtitle = "Lens: ${lens.label}  •  Participants: ${record.personA} & ${record.personB}",
            dateStr = dateStr
        )

        // 2. Lens Alignment Notice (if applicable)
        report.lensAlignment?.let { fit ->
            if (!fit.isFit && fit.score < 50) {
                state.drawNoticeBox(
                    title = "Lens Alignment Notice (${fit.score}/100)",
                    body = "Stronger alignment with ${BehaviorTaxonomy.humanizeLabel(fit.suggestedLens)}: ${sanitize(fit.rationale)}",
                    borderColor = WARN,
                    bgColor = WARN_BG
                )
            }
        }

        // 3. Health Score & Headline Verdict
        state.drawScoreHero(
            score = score,
            verdict = sanitize(report.headlineVerdict.ifBlank { report.summary }),
            isOfflinePreview = report.isOfflinePreview
        )

        // 4. Quantitative Metrics Comparison Table
        state.drawSectionHeading("1. Quantitative Communication Metrics")
        val stats = report.stats
        val metricsRows = listOf(
            arrayOf("Metric", record.personA, record.personB, "Balance Read"),
            arrayOf("Message Volume Share", "${stats.shareA}%", "${stats.shareB}%", if (kotlin.math.abs(stats.shareA - stats.shareB) < 20) "Balanced volume" else "Volume skew"),
            arrayOf("Initiation Share (4h+ gap)", "${stats.initiationA}%", "${stats.initiationB}%", if (kotlin.math.abs(stats.initiationA - stats.initiationB) < 15) "Symmetric starts" else "Asymmetric starts"),
            arrayOf("Median Reply Latency", ChatMetrics.formatDelayMinutes(stats.medianReplyDelayA), ChatMetrics.formatDelayMinutes(stats.medianReplyDelayB), "Response cadence"),
            arrayOf("Double Texting (<=10m)", "${stats.doubleTextA}", "${stats.doubleTextB}", "Follow-up urgency"),
            arrayOf("Unanswered Rate (12h+)", "${stats.unansweredRateA}%", "${stats.unansweredRateB}%", "Closure reliability"),
            arrayOf("Questions / Apologies", "${stats.questionCountA} / ${stats.apologyCountA}", "${stats.questionCountB} / ${stats.apologyCountB}", "Curiosity & repair")
        )
        state.drawTable(metricsRows)

        // 5. Relationship Dynamics
        state.drawSectionHeading("2. Relationship Dynamics")
        val dynamicsItems = listOf(
            "Initiation Dynamic" to report.dynamics.initiationDynamic,
            "Pursue / Withdraw" to report.dynamics.pursueWithdrawDynamic,
            "Effort & Power Balance" to report.dynamics.effortAndPowerBalance,
            "Escalation Cycle" to report.dynamics.escalationCycle
        ).filter { it.second.isNotBlank() }

        for ((label, body) in dynamicsItems) {
            state.drawKeyValueCard(label, sanitize(body), PURPLE)
        }

        if (report.lensInsights.isNotEmpty()) {
            state.drawSectionHeading("3. ${lens.label} Lens Insights")
            report.lensInsights.forEach { insight ->
                val text = buildString {
                    append(sanitize(insight.observation))
                    if (insight.evidenceQuote.isNotBlank()) {
                        append("\nReceipt: \"${sanitize(insight.evidenceQuote)}\"")
                    }
                }
                state.drawKeyValueCard(BehaviorTaxonomy.humanizeLabel(insight.title), text, PINK)
            }
        }

        // 6. Behavioral Flags (Top 3 Main Flags per Category)
        val (greenFlags, watchFlags, redFlags) = BehaviorTaxonomy.extractTopFlags(report, perCategoryLimit = 3)
        state.drawSectionHeading("4. Top Behavioral Flags & Patterns")
        state.drawFlagGroup("Green Flags (${greenFlags.size})", greenFlags, MINT, MINT_BG)
        state.drawFlagGroup("Watch Out (${watchFlags.size})", watchFlags, WARN, WARN_BG)
        state.drawFlagGroup("Red Flags (${redFlags.size})", redFlags, RED, RED_BG)

        // 7. Context-Aware Tone & Intent Findings
        val toneFindings = BehaviorTaxonomy.extractToneAndIntentFindings(report).take(3)
        state.drawSectionHeading("5. Context-Aware Tone & Intent Findings (${toneFindings.size})")
        if (toneFindings.isEmpty()) {
            state.drawMutedParagraph("No contested tone or intent citations extracted for this conversation.")
        } else {
            toneFindings.forEach { finding ->
                val accent = if (finding.isHostileOrAbusive) RED else MINT
                val bg = if (finding.isHostileOrAbusive) RED_BG else MINT_BG
                val tag = if (finding.isHostileOrAbusive) "CRITICAL / HOSTILE" else "PROTECTIVE / BENIGN"
                val confPct = (finding.confidence * 100).toInt()
                val header = "$tag • ${finding.classificationLabel} (${finding.speaker} • ${confPct}% conf)"
                val multiTones = if (finding.tones.isNotEmpty()) {
                    finding.tones.joinToString(", ") { BehaviorTaxonomy.humanizeLabel(it) }
                } else finding.tone
                val multiBehaviors = if (finding.behaviors.isNotEmpty()) {
                    " | Behaviors: ${finding.behaviors.joinToString(", ") { BehaviorTaxonomy.humanizeLabel(it) }}"
                } else ""
                val details = buildString {
                    append("Tone: ${sanitize(multiTones)}${sanitize(multiBehaviors)}\n")
                    append("Intent / Reason: ${sanitize(finding.reasonBehindBehavior)}\n")
                    append("Benign Alternative: ${sanitize(finding.innocentAlternative)}\n")
                    append("Receipt: \"${sanitize(finding.quote)}\"")
                    if (finding.translation.isNotBlank()) {
                        append("\nTranslation: ${sanitize(finding.translation)}")
                    }
                }
                state.drawNoticeBox(header, details, accent, bg)
            }
        }

        if (report.behavioralEpisodes.isNotEmpty()) {
            state.drawSectionHeading("5b. Validated Behavioral Episodes (${report.behavioralEpisodes.size})")
            report.behavioralEpisodes.forEach { ep ->
                val isPos = ep.severity.equals("positive", true) || ep.severity.equals("none", true)
                val accent = if (isPos) MINT else RED
                val bg = if (isPos) MINT_BG else RED_BG
                val epHeader = "${ep.episodeId} • ${BehaviorTaxonomy.humanizeLabel(ep.episodeType)} (${(ep.confidence * 100).toInt()}%)"
                val epBody = buildString {
                    append("${sanitize(ep.summary)}\n")
                    if (ep.tones.isNotEmpty()) {
                        append("Tones: ${ep.tones.joinToString(", ") { BehaviorTaxonomy.humanizeLabel(it) }}")
                    }
                    if (ep.behaviors.isNotEmpty()) {
                        append(" | Behaviors: ${ep.behaviors.joinToString(", ") { BehaviorTaxonomy.humanizeLabel(it) }}")
                    }
                    if (ep.alternativeExplanation.isNotBlank()) {
                        append("\nBenign Alternative: ${sanitize(ep.alternativeExplanation)}")
                    }
                }.trim()
                state.drawNoticeBox(epHeader, epBody, accent, bg)
            }
        }

        if (report.wordsVsActions.isNotEmpty()) {
            state.drawSectionHeading("5c. Words vs Actions & Recurring Cycles")
            report.wordsVsActions.take(4).forEach { w ->
                val bg = if (w.status == "consistent") MINT_BG else RED_BG
                val border = if (w.status == "consistent") MINT else RED
                state.drawNoticeBox(
                    title = "${sanitize(w.speaker)} • ${w.status.uppercase()}",
                    body = "Claim (#${w.claimIndex}): \"${sanitize(w.claimQuote)}\"\nFollow-through: ${sanitize(w.subsequentBehavior)}",
                    borderColor = border,
                    bgColor = bg
                )
            }
            report.recurringCycles.take(2).forEach { c ->
                state.drawKeyValueCard(
                    sanitize("${c.patternName} (${c.occurrences}x)"),
                    sanitize("${c.steps.joinToString(" -> ")}\n${c.summary}"),
                    PURPLE
                )
            }
        }

        // 8. Action Plan
        state.drawSectionHeading("6. Tailored Action Plan")
        drawActionSection(state, "For ${record.personA}", report.actionPlan.personA, PURPLE)
        drawActionSection(state, "For ${record.personB}", report.actionPlan.personB, PINK)
        drawActionSection(state, "Together", report.actionPlan.together, MINT)
        drawActionSection(state, "Boundary Guidance", report.actionPlan.ifTreatedThisWayGuidance, WARN)

        // 9. Limitations Footer
        state.drawNoticeBox(
            title = "Analytical Scope & Caveats",
            body = sanitize(report.limitations),
            borderColor = BORDER,
            bgColor = SURFACE_SOFT
        )

        state.finish()

        FileOutputStream(outFile).use { fos ->
            document.writeTo(fos)
        }
        document.close()
        return outFile
    }

    fun sharePdf(context: Context, pdfFile: File) {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pdfFile
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "UnTangle Relationship Intelligence Report")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "Share or Save UnTangle PDF Report").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun drawActionSection(state: PdfCursor, title: String, items: List<String>, color: Int) {
        if (items.isEmpty()) return
        val body = items.joinToString("\n") { "• ${sanitize(it)}" }
        state.drawKeyValueCard(title, body, color)
    }

    private fun sanitize(input: String): String {
        return input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("\\s+\\n"), "\n")
            .trim()
    }

    private class PdfCursor(private val document: PdfDocument) {
        private var pageNumber = 0
        private var currentPage: PdfDocument.Page? = null
        private var canvas: Canvas? = null
        private var cursorY = MARGIN_TOP

        init {
            newPage()
        }

        private fun newPage() {
            currentPage?.let {
                drawPageFooter(it.canvas)
                document.finishPage(it)
            }
            pageNumber++
            val info = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            val page = document.startPage(info)
            currentPage = page
            canvas = page.canvas
            cursorY = MARGIN_TOP
        }

        private fun ensureSpace(neededHeight: Float) {
            if (cursorY + neededHeight > PAGE_HEIGHT - MARGIN_BOTTOM) {
                newPage()
            }
        }

        private fun drawPageFooter(c: Canvas) {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = LIGHT_MUTED
                textSize = 8.5f
            }
            c.drawText("UnTangle Relationship Intelligence • Confidential", MARGIN_X, PAGE_HEIGHT - 18f, paint)
            val pageText = "Page $pageNumber"
            val w = paint.measureText(pageText)
            c.drawText(pageText, PAGE_WIDTH - MARGIN_X - w, PAGE_HEIGHT - 18f, paint)
        }

        private fun buildLayout(
            text: String,
            width: Float,
            sizeSp: Float,
            color: Int,
            bold: Boolean = false
        ): StaticLayout {
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                textSize = sizeSp
                typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
            }
            return StaticLayout.Builder
                .obtain(text, 0, text.length, tp, width.toInt().coerceAtLeast(40))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(2.5f, 1.0f)
                .setIncludePad(false)
                .build()
        }

        fun drawHeader(title: String, subtitle: String, dateStr: String) {
            val titleLayout = buildLayout(title, CONTENT_WIDTH - 16f, 17f, INK, bold = true)
            val subLayout = buildLayout("$subtitle\nGenerated: $dateStr", CONTENT_WIDTH - 16f, 9.5f, MUTED)
            val boxH = titleLayout.height + subLayout.height + 24f
            ensureSpace(boxH + 12f)

            val c = canvas!!
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CREAM_BG }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = INK
                style = Paint.Style.STROKE
                strokeWidth = 1.8f
            }
            val rect = RectF(MARGIN_X, cursorY, PAGE_WIDTH - MARGIN_X, cursorY + boxH)
            c.drawRoundRect(rect, 10f, 10f, bgPaint)
            c.drawRoundRect(rect, 10f, 10f, borderPaint)

            c.save()
            c.translate(MARGIN_X + 10f, cursorY + 10f)
            titleLayout.draw(c)
            c.translate(0f, titleLayout.height + 4f)
            subLayout.draw(c)
            c.restore()

            cursorY += boxH + 14f
        }

        fun drawScoreHero(score: Int, verdict: String, isOfflinePreview: Boolean) {
            val badgeText = "$score / 100"
            val scoreColor = when {
                score >= 70 -> MINT
                score >= 45 -> WARN
                else -> RED
            }
            val verdictPrefix = if (isOfflinePreview) "[On-Device Preview] " else ""
            val vLayout = buildLayout(verdictPrefix + verdict, CONTENT_WIDTH - 115f, 10f, INK)
            val boxH = maxOf(64f, vLayout.height + 24f)
            ensureSpace(boxH + 12f)

            val c = canvas!!
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SURFACE_SOFT }
            val bd = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = BORDER
                style = Paint.Style.STROKE
                strokeWidth = 1.2f
            }
            val rect = RectF(MARGIN_X, cursorY, PAGE_WIDTH - MARGIN_X, cursorY + boxH)
            c.drawRoundRect(rect, 8f, 8f, bg)
            c.drawRoundRect(rect, 8f, 8f, bd)

            val scorePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = scoreColor
                textSize = 20f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val lblPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = MUTED
                textSize = 8f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            c.drawText("HEALTH SCORE", MARGIN_X + 12f, cursorY + 22f, lblPaint)
            c.drawText(badgeText, MARGIN_X + 12f, cursorY + 46f, scorePaint)

            val divPaint = Paint().apply { color = BORDER; strokeWidth = 1f }
            c.drawLine(MARGIN_X + 96f, cursorY + 10f, MARGIN_X + 96f, cursorY + boxH - 10f, divPaint)

            c.save()
            c.translate(MARGIN_X + 106f, cursorY + 12f)
            vLayout.draw(c)
            c.restore()

            cursorY += boxH + 14f
        }

        fun drawSectionHeading(title: String) {
            val layout = buildLayout(title.uppercase(Locale.US), CONTENT_WIDTH, 11f, INK, bold = true)
            ensureSpace(layout.height + 16f)
            val c = canvas!!
            c.save()
            c.translate(MARGIN_X, cursorY)
            layout.draw(c)
            c.restore()

            val lineY = cursorY + layout.height + 4f
            val linePaint = Paint().apply { color = INK; strokeWidth = 1.4f }
            c.drawLine(MARGIN_X, lineY, PAGE_WIDTH - MARGIN_X, lineY, linePaint)
            cursorY = lineY + 10f
        }

        fun drawKeyValueCard(title: String, body: String, accentColor: Int) {
            val innerWidth = CONTENT_WIDTH - 22f
            val tLayout = buildLayout(title, innerWidth, 10f, accentColor, bold = true)
            val bLayout = buildLayout(body, innerWidth, 9.5f, INK)
            val boxH = tLayout.height + bLayout.height + 18f
            ensureSpace(boxH + 8f)

            val c = canvas!!
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            val bd = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = BORDER
                style = Paint.Style.STROKE
                strokeWidth = 1f
            }
            val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
            val rect = RectF(MARGIN_X, cursorY, PAGE_WIDTH - MARGIN_X, cursorY + boxH)
            c.drawRoundRect(rect, 6f, 6f, bg)
            c.drawRoundRect(rect, 6f, 6f, bd)
            c.drawRect(MARGIN_X, cursorY + 3f, MARGIN_X + 4f, cursorY + boxH - 3f, bar)

            c.save()
            c.translate(MARGIN_X + 12f, cursorY + 8f)
            tLayout.draw(c)
            c.translate(0f, tLayout.height + 3f)
            bLayout.draw(c)
            c.restore()

            cursorY += boxH + 8f
        }

        fun drawNoticeBox(title: String, body: String, borderColor: Int, bgColor: Int) {
            val innerWidth = CONTENT_WIDTH - 20f
            val tLayout = buildLayout(title, innerWidth, 9.8f, borderColor, bold = true)
            val bLayout = buildLayout(body, innerWidth, 9f, INK)
            val boxH = tLayout.height + bLayout.height + 18f
            ensureSpace(boxH + 8f)

            val c = canvas!!
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
            val bd = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = borderColor
                style = Paint.Style.STROKE
                strokeWidth = 1.2f
            }
            val rect = RectF(MARGIN_X, cursorY, PAGE_WIDTH - MARGIN_X, cursorY + boxH)
            c.drawRoundRect(rect, 6f, 6f, bg)
            c.drawRoundRect(rect, 6f, 6f, bd)

            c.save()
            c.translate(MARGIN_X + 10f, cursorY + 8f)
            tLayout.draw(c)
            c.translate(0f, tLayout.height + 3f)
            bLayout.draw(c)
            c.restore()

            cursorY += boxH + 8f
        }

        fun drawFlagGroup(heading: String, items: List<BehaviorFlagItem>, accent: Int, bgColor: Int) {
            val hLayout = buildLayout(heading, CONTENT_WIDTH, 10f, accent, bold = true)
            ensureSpace(hLayout.height + 24f)
            val c = canvas!!
            c.save()
            c.translate(MARGIN_X, cursorY)
            hLayout.draw(c)
            c.restore()
            cursorY += hLayout.height + 6f

            if (items.isEmpty()) {
                drawMutedParagraph("None observed in this conversation.")
                return
            }
            items.forEach { item ->
                val title = "${item.title} (${item.speaker})"
                val body = buildString {
                    append(sanitize(item.description))
                    if (item.receiptQuote.isNotBlank()) {
                        append("\nReceipt: \"${sanitize(item.receiptQuote)}\"")
                    }
                }
                drawNoticeBox(title, body, accent, bgColor)
            }
        }

        fun drawMutedParagraph(text: String) {
            val layout = buildLayout(text, CONTENT_WIDTH - 12f, 9.2f, LIGHT_MUTED)
            ensureSpace(layout.height + 10f)
            val c = canvas!!
            c.save()
            c.translate(MARGIN_X + 4f, cursorY)
            layout.draw(c)
            c.restore()
            cursorY += layout.height + 8f
        }

        fun drawTable(rows: List<Array<String>>) {
            val colWidths = floatArrayOf(175f, 105f, 105f, CONTENT_WIDTH - 385f)
            rows.forEachIndexed { rowIdx, cols ->
                val isHeader = rowIdx == 0
                val layouts = cols.mapIndexed { colIdx, value ->
                    buildLayout(value, colWidths[colIdx] - 10f, if (isHeader) 9f else 9f, if (isHeader) INK else MUTED, bold = isHeader || colIdx == 0)
                }
                val rowH = (layouts.maxOfOrNull { it.height } ?: 14) + 12f
                ensureSpace(rowH + 2f)

                val c = canvas!!
                val bg = Paint().apply { color = if (isHeader) CREAM_BG else Color.WHITE }
                val bd = Paint().apply { color = BORDER; style = Paint.Style.STROKE; strokeWidth = 0.8f }
                c.drawRect(MARGIN_X, cursorY, PAGE_WIDTH - MARGIN_X, cursorY + rowH, bg)
                c.drawRect(MARGIN_X, cursorY, PAGE_WIDTH - MARGIN_X, cursorY + rowH, bd)

                var x = MARGIN_X + 6f
                layouts.forEachIndexed { colIdx, l ->
                    c.save()
                    c.translate(x, cursorY + 6f)
                    l.draw(c)
                    c.restore()
                    x += colWidths[colIdx]
                }
                cursorY += rowH
            }
            cursorY += 12f
        }

        fun finish() {
            currentPage?.let {
                drawPageFooter(it.canvas)
                document.finishPage(it)
            }
            currentPage = null
        }
    }
}
