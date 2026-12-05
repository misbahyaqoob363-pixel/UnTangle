package com.untangle.app.data.repository

import com.untangle.app.data.local.db.AdvisorDao
import com.untangle.app.data.local.db.AdvisorMessageEntity
import com.untangle.app.data.local.db.AnalysisDao
import com.untangle.app.data.local.db.AnalysisEntity
import com.untangle.app.data.remote.AuthProfileDto
import com.untangle.app.data.remote.PasswordUpdateRequest
import com.untangle.app.data.remote.ProfileUpdateRequest
import com.untangle.app.data.remote.SignInRequest
import com.untangle.app.data.remote.SignUpRequest
import com.untangle.app.data.remote.TangleApiService
import com.untangle.app.data.remote.TangleAuthApi
import com.untangle.app.data.remote.VercelResponseMapper
import com.untangle.app.domain.model.AdvisorChatMessage
import com.untangle.app.domain.model.AdvisorEvidence
import com.untangle.app.domain.model.ChatMessage
import com.untangle.app.domain.model.DefaultLenses
import com.untangle.app.domain.model.HealthResponse
import com.untangle.app.domain.model.ProgressResponse
import com.untangle.app.domain.model.RelationshipLens
import com.untangle.app.domain.model.Report
import com.untangle.app.domain.parser.ChatMetrics
import com.untangle.app.domain.parser.LocalOfflineAnalyzer
import com.untangle.app.domain.parser.WhatsAppParser
import com.untangle.app.domain.vector.LocalVectorRagCoordinator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import java.io.IOException
import java.time.Instant
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class SavedAnalysisRecord(
    val id: String,
    val personA: String,
    val personB: String,
    val relationshipType: String,
    val createdAt: String,
    val healthScore: Int,
    val headlineVerdict: String,
    val report: Report,
    val rawChatText: String,
    val contextNote: String,
    val duration: String,
    val actionChecks: Map<String, Boolean>
)

@Singleton
class UnTangleRepository @Inject constructor(
    private val api: TangleApiService,
    private val authApi: TangleAuthApi,
    private val analysisDao: AnalysisDao,
    private val advisorDao: AdvisorDao,
    private val vectorRag: LocalVectorRagCoordinator,
    private val json: Json
) {

    fun observeSavedAnalyses(): Flow<List<SavedAnalysisRecord>> {
        return analysisDao.observeAll().map { entities ->
            entities.mapNotNull { entity -> entity.toRecordOrNull() }
        }
    }

    suspend fun getSavedAnalysis(id: String): SavedAnalysisRecord? {
        return analysisDao.getById(id)?.toRecordOrNull()
    }

    fun observeAdvisorThread(analysisId: String): Flow<List<AdvisorChatMessage>> {
        return advisorDao.observeThread(analysisId).map { list ->
            list.map { e ->
                val ev = runCatching {
                    json.decodeFromString<List<AdvisorEvidence>>(e.evidenceJson)
                }.getOrDefault(emptyList())
                AdvisorChatMessage(
                    id = e.id,
                    analysisId = e.analysisId,
                    role = e.role,
                    text = e.text,
                    timestampLabel = e.timestampLabel,
                    evidence = ev,
                    suggestedDraft = e.suggestedDraft,
                    followUpQuestion = e.followUpQuestion,
                    createdAtMillis = e.createdAtMillis
                )
            }
        }
    }

    suspend fun checkHealth(): Result<HealthResponse> = safeCall {
        runCatching { api.getHealth() }.getOrElse {
            val lenses = VercelResponseMapper.parseLenses(api.getLensesRaw())
            HealthResponse(
                ok = lenses.isNotEmpty(),
                geminiKeySet = true,
                model = "vercel-tangle-live",
                supportedRelationshipTypes = lenses.map { it.id }
            )
        }
    }

    suspend fun signUpRemote(name: String, email: String, password: String): Result<AuthProfileDto> = safeCall {
        authApi.signUp(SignUpRequest(name = name, email = email, password = password)).profile
    }

    suspend fun signInRemote(email: String, password: String): Result<AuthProfileDto> = safeCall {
        authApi.signIn(SignInRequest(email = email, password = password)).profile
    }

    suspend fun updateProfileRemote(
        email: String,
        name: String,
        bio: String,
        userChar: String,
        themChar: String
    ): Result<AuthProfileDto> = safeCall {
        authApi.updateProfile(ProfileUpdateRequest(email = email, name = name, bio = bio, userChar = userChar, themChar = themChar)).profile
    }

    suspend fun updatePasswordRemote(email: String, currentPassword: String, newPassword: String): Result<Boolean> = safeCall {
        authApi.updatePassword(PasswordUpdateRequest(email = email, currentPassword = currentPassword, newPassword = newPassword)).ok
    }

    suspend fun deleteAccountRemote(email: String): Result<Boolean> = safeCall {
        authApi.deleteAccount(email).ok
    }

    suspend fun syncServerHistory(): Result<Int> = safeCall {
        val summaries = authApi.listAnalyses()
        var synced = 0
        for (item in summaries.take(25)) {
            if (analysisDao.getById(item.id) != null) continue
            val detail = runCatching { authApi.getAnalysisDetail(item.id) }.getOrNull() ?: continue
            val rec = SavedAnalysisRecord(
                id = detail.id,
                personA = detail.personA,
                personB = detail.personB,
                relationshipType = detail.relationshipType,
                createdAt = detail.createdAt,
                healthScore = detail.report.overallIndicativeScore,
                headlineVerdict = detail.report.headlineVerdict.ifBlank { detail.report.summary },
                report = detail.report,
                rawChatText = "",
                contextNote = "",
                duration = "",
                actionChecks = emptyMap()
            )
            saveAnalysisLocally(rec)
            synced++
        }
        synced
    }

    suspend fun fetchLenses(): List<RelationshipLens> {
        return runCatching {
            val remote = VercelResponseMapper.parseLenses(api.getLensesRaw())
            if (remote.isNotEmpty()) {
                val byId = remote.associateBy { it.id }
                DefaultLenses.ALL.map { base ->
                    byId[base.id]?.copy(emoji = base.emoji, shortLabel = base.shortLabel) ?: base
                }
            } else {
                DefaultLenses.ALL
            }
        }.getOrDefault(DefaultLenses.ALL)
    }

    suspend fun pollProgress(jobId: String): ProgressResponse? = null

    suspend fun runFullAnalysis(
        filename: String,
        rawText: String,
        parsedMessages: List<ChatMessage>,
        personA: String,
        personB: String,
        lensId: String,
        duration: String,
        contextNote: String,
        onProgress: (String, Int) -> Unit
    ): Result<SavedAnalysisRecord> {
        onProgress("Computing deterministic chat metrics...", 15)
        val localStats = ChatMetrics.compute(parsedMessages, personA, personB)

        val remoteResult = safeCall {
            val fastApiHealth = runCatching { api.getHealth() }.getOrNull()
            if (fastApiHealth != null && fastApiHealth.ok) {
                onProgress("Uploading transcript to UnTangle vector engine...", 10)
                val body = rawText.toByteArray(Charsets.UTF_8).toRequestBody("text/plain".toMediaTypeOrNull())
                val part = MultipartBody.Part.createFormData("file", filename.ifBlank { "whatsapp_chat.txt" }, body)
                val uploadResp = api.uploadFile(part)
                onProgress("Creating durable analysis job...", 18)
                var job = api.startAnalysisJob(
                    com.untangle.app.domain.model.AnalyzeRequest(
                        uploadId = uploadResp.uploadId,
                        personA = personA,
                        personB = personB,
                        nameA = personA,
                        nameB = personB,
                        relationshipType = lensId,
                        contextNote = contextNote.takeIf { it.isNotBlank() }
                    )
                )
                onProgress(job.message.ifBlank { "Preparing conversation batches..." }, job.percent.coerceIn(18, 99))

                var stepCount = 0
                var consecutiveTransientErrors = 0
                while (job.status != "done" && stepCount < 250) {
                    if (job.status == "error" || job.status == "expired") {
                        throw IllegalStateException(
                            job.errorDetail?.takeIf { it.isNotBlank() }
                                ?: job.message.ifBlank { "Analysis interrupted (${job.status})." }
                        )
                    }
                    stepCount++
                    try {
                        job = api.stepAnalysisJob(job.jobId)
                        consecutiveTransientErrors = 0
                        onProgress(
                            job.message.ifBlank { "Analyzing conversation batches..." },
                            job.percent.coerceIn(18, 99)
                        )
                    } catch (stepEx: Exception) {
                        if (stepEx is kotlinx.coroutines.CancellationException) throw stepEx
                        val isTransientHttp = stepEx is retrofit2.HttpException && stepEx.code() in setOf(502, 503, 504)
                        val isTransientIo = stepEx is java.io.IOException
                        if ((isTransientHttp || isTransientIo) && consecutiveTransientErrors < 2) {
                            consecutiveTransientErrors++
                            kotlinx.coroutines.delay(1200)
                            val polled = runCatching { api.getProgress(job.jobId) }.getOrNull()
                            if (polled != null && polled.jobId.isNotBlank()) {
                                job = polled
                                onProgress(
                                    job.message.ifBlank { "Resuming analysis step..." },
                                    job.percent.coerceIn(18, 99)
                                )
                            }
                        } else {
                            throw stepEx
                        }
                    }
                }

                if (job.status == "error" || job.status == "expired") {
                    throw IllegalStateException(
                        job.errorDetail?.takeIf { it.isNotBlank() }
                            ?: job.message.ifBlank { "Analysis interrupted (${job.status})." }
                    )
                }
                if (job.status != "done" || job.reportId.isNullOrBlank()) {
                    throw IllegalStateException("Analysis did not finish in expected steps. Tap 'Retry AI Server' to resume.")
                }

                onProgress("Finalizing verified report...", 98)
                val detail = api.getAnalysisDetail(job.reportId!!)
                val mergedStats = detail.report.stats.copy(
                    medianReplyDelayA = if (detail.report.stats.medianReplyDelayA > 0.0) detail.report.stats.medianReplyDelayA else localStats.medianReplyDelayA,
                    medianReplyDelayB = if (detail.report.stats.medianReplyDelayB > 0.0) detail.report.stats.medianReplyDelayB else localStats.medianReplyDelayB,
                    unansweredRateA = if (detail.report.stats.unansweredRateA > 0.0) detail.report.stats.unansweredRateA else localStats.unansweredRateA,
                    unansweredRateB = if (detail.report.stats.unansweredRateB > 0.0) detail.report.stats.unansweredRateB else localStats.unansweredRateB
                )
                detail.id to detail.report.copy(stats = mergedStats)
            } else {
                onProgress("Connecting to live UnTangle intelligence engine...", 35)
                val payload = buildJsonObject {
                    put("chatText", rawText)
                    put("lens", lensId)
                    put("personAName", personA)
                    if (contextNote.isNotBlank()) put("context", contextNote)
                }
                onProgress("Streaming live behavioral & tone analysis...", 40)
                val responseBody = api.analyzeChatStream(payload)
                var finalRoot: JsonObject? = null
                var streamErr: String? = null

                responseBody.byteStream().bufferedReader(Charsets.UTF_8).use { reader ->
                    var line = reader.readLine()
                    while (line != null) {
                        val trimmed = line.trim()
                        if (trimmed.startsWith("data:")) {
                            val jsonStr = trimmed.removePrefix("data:").trim()
                            if (jsonStr.isNotEmpty()) {
                                val evt = runCatching { json.parseToJsonElement(jsonStr).jsonObject }.getOrNull()
                                val type = (evt?.get("type") as? JsonPrimitive)?.contentOrNull.orEmpty()
                                when (type) {
                                    "progress" -> {
                                        val msg = (evt?.get("message") as? JsonPrimitive)?.contentOrNull
                                            ?: (evt?.get("stage") as? JsonPrimitive)?.contentOrNull
                                            ?: "Analyzing conversation..."
                                        val pctDouble = (evt?.get("progress") as? JsonPrimitive)?.doubleOrNull
                                            ?: (evt?.get("pct") as? JsonPrimitive)?.doubleOrNull
                                            ?: 0.5
                                        val pct = ((pctDouble.coerceIn(0.0, 1.0)) * 85).toInt().coerceIn(20, 92)
                                        onProgress(msg, pct)
                                    }
                                    "result" -> {
                                        finalRoot = evt?.get("data")?.jsonObject
                                    }
                                    "error" -> {
                                        streamErr = (evt?.get("error") as? JsonPrimitive)?.contentOrNull ?: "Analysis failed on server"
                                    }
                                }
                            }
                        }
                        line = reader.readLine()
                    }
                }

                if (!streamErr.isNullOrBlank()) throw IllegalStateException(streamErr)
                val root = finalRoot ?: throw IllegalStateException("Analysis timed out before completing. Try a shorter chat excerpt or retry.")
                onProgress("Finalizing verified receipts & report...", 95)
                VercelResponseMapper.mapAnalyzeResponseToReport(
                    root = root,
                    personA = personA,
                    personB = personB,
                    lensId = lensId,
                    localStats = localStats
                )
            }
        }

        return remoteResult.fold(
            onSuccess = { (id, report) ->
                val record = SavedAnalysisRecord(
                    id = id,
                    personA = report.personAProfile.name.ifBlank { personA },
                    personB = report.personBProfile.name.ifBlank { personB },
                    relationshipType = report.relationshipType.ifBlank { lensId },
                    createdAt = Instant.now().toString(),
                    healthScore = report.overallIndicativeScore,
                    headlineVerdict = report.headlineVerdict.ifBlank { report.summary },
                    report = report,
                    rawChatText = rawText,
                    contextNote = contextNote,
                    duration = duration,
                    actionChecks = emptyMap()
                )
                saveAnalysisLocally(record, parsedMessages)
                onProgress("Analysis complete!", 100)
                Result.success(getSavedAnalysis(record.id) ?: record)
            },
            onFailure = { err ->
                Result.failure(err)
            }
        )
    }

    suspend fun runOnDeviceFallbackAnalysis(
        rawText: String,
        parsedMessages: List<ChatMessage>,
        personA: String,
        personB: String,
        lensId: String,
        duration: String,
        contextNote: String
    ): SavedAnalysisRecord {
        val report = LocalOfflineAnalyzer.analyze(
            messages = parsedMessages,
            personA = personA,
            personB = personB,
            lensId = lensId,
            contextNote = contextNote
        )
        val record = SavedAnalysisRecord(
            id = "local-${UUID.randomUUID()}",
            personA = personA,
            personB = personB,
            relationshipType = lensId,
            createdAt = Instant.now().toString(),
            healthScore = report.overallIndicativeScore,
            headlineVerdict = report.headlineVerdict,
            report = report,
            rawChatText = rawText,
            contextNote = contextNote,
            duration = duration,
            actionChecks = emptyMap()
        )
        saveAnalysisLocally(record, parsedMessages)
        return getSavedAnalysis(record.id) ?: record
    }

    suspend fun saveAnalysisLocally(
        record: SavedAnalysisRecord,
        parsedMessages: List<ChatMessage> = emptyList()
    ) {
        val msgs = parsedMessages.ifEmpty {
            runCatching {
                if (record.rawChatText.isNotBlank()) {
                    WhatsAppParser.parse("chat.txt", record.rawChatText, minMessages = 1).messages
                } else emptyList()
            }.getOrDefault(emptyList())
        }
        val enrichedReport = runCatching {
            vectorRag.indexAndEnrichReport(record.id, msgs, record.report)
        }.getOrDefault(record.report)

        val entity = AnalysisEntity(
            id = record.id,
            personA = record.personA,
            personB = record.personB,
            relationshipType = record.relationshipType,
            createdAt = record.createdAt,
            healthScore = record.healthScore,
            headlineVerdict = record.headlineVerdict,
            reportJson = json.encodeToString(enrichedReport),
            rawChatText = record.rawChatText,
            contextNote = record.contextNote,
            duration = record.duration,
            actionChecksJson = json.encodeToString(record.actionChecks)
        )
        analysisDao.upsert(entity)
    }

    suspend fun toggleActionStep(analysisId: String, stepKey: String, currentChecks: Map<String, Boolean>): Map<String, Boolean> {
        val updated = currentChecks.toMutableMap()
        updated[stepKey] = !(updated[stepKey] ?: false)
        analysisDao.updateActionChecks(analysisId, json.encodeToString(updated))
        return updated
    }

    suspend fun deleteLocalAnalysis(id: String) {
        analysisDao.deleteById(id)
        advisorDao.clearThread(id)
        runCatching { vectorRag.deleteForAnalysis(id) }
        runCatching { api.deleteAnalysis(id) }.onFailure {
            runCatching { api.deleteReport(id) }
        }
    }

    suspend fun clearAllLocalHistory() {
        analysisDao.deleteAll()
        advisorDao.clearAll()
    }

    suspend fun clearServerData(): Result<Boolean> = safeCall {
        api.deleteAllReports().ok
    }

    suspend fun sendAdvisorQuestion(
        record: SavedAnalysisRecord,
        question: String,
        parsedMessages: List<ChatMessage>,
        history: List<AdvisorChatMessage>
    ): AdvisorChatMessage {
        val nowTime = LocalTime.now().format(DateTimeFormatter.ofPattern("hh:mm a"))
        advisorDao.insert(
            AdvisorMessageEntity(
                analysisId = record.id,
                role = "user",
                text = question,
                timestampLabel = nowTime
            )
        )

        val msgsForRag = parsedMessages.ifEmpty {
            runCatching {
                if (record.rawChatText.isNotBlank()) {
                    WhatsAppParser.parse("chat.txt", record.rawChatText, minMessages = 1).messages
                } else emptyList()
            }.getOrDefault(emptyList())
        }
        val retrievalBundle = runCatching {
            vectorRag.retrieveForAdvisor(record.id, question, msgsForRag, record.report)
        }.getOrNull()

        val remote = safeCall {
            val payload = buildJsonObject {
                put("question", question)
                put(
                    "analysis",
                    VercelResponseMapper.buildVercelAnalysisContext(
                        report = record.report,
                        personA = record.personA,
                        personB = record.personB,
                        lensId = record.relationshipType
                    )
                )
                put("chatText", record.rawChatText.take(12000))
                put(
                    "conversationHistory",
                    buildJsonArray {
                        history.takeLast(8).forEach { turn ->
                            add(buildJsonObject {
                                put("role", turn.role)
                                put("text", turn.text)
                            })
                        }
                    }
                )
                put("conversationId", record.id)
                put("analysis_id", record.id)
                put("person_a", record.personA)
                put("person_b", record.personB)
                put("relationship_type", record.relationshipType)
            }
            api.askAdvisorRaw(payload)
        }

        val response = remote.map { remoteResp ->
            if (remoteResp.evidenceQuotes.isEmpty() && retrievalBundle != null && retrievalBundle.messages.isNotEmpty()) {
                remoteResp.copy(
                    evidenceQuotes = retrievalBundle.messages.take(3).map { hit ->
                        AdvisorEvidence(
                            speaker = hit.entity.senderId,
                            quote = hit.entity.messageText.take(140),
                            timestamp = hit.entity.timestampLabel
                        )
                    },
                    retrievalUsed = true,
                    retrievedCounts = retrievalBundle.retrievedCounts()
                )
            } else remoteResp
        }.getOrElse {
            LocalOfflineAnalyzer.answerAdvisorOffline(
                question = question,
                analysis = record.report,
                personA = record.personA,
                personB = record.personB,
                messages = msgsForRag,
                chatText = record.rawChatText,
                retrievalBundle = retrievalBundle
            )
        }

        val replyText = response.directResponse
            .ifBlank { response.recommendation }
            .ifBlank { response.understanding }
            .ifBlank { "Observe pacing and state your boundaries calmly." }

        val advisorEntity = AdvisorMessageEntity(
            analysisId = record.id,
            role = "advisor",
            text = replyText,
            timestampLabel = LocalTime.now().format(DateTimeFormatter.ofPattern("hh:mm a")),
            evidenceJson = json.encodeToString(response.evidenceQuotes),
            suggestedDraft = response.suggestedDraft,
            followUpQuestion = response.followUpQuestion
        )
        val rowId = advisorDao.insert(advisorEntity)

        return AdvisorChatMessage(
            id = rowId,
            analysisId = record.id,
            role = "advisor",
            text = replyText,
            timestampLabel = advisorEntity.timestampLabel,
            evidence = response.evidenceQuotes,
            suggestedDraft = response.suggestedDraft,
            followUpQuestion = response.followUpQuestion,
            alternativeExplanations = response.alternativeExplanations,
            retrievalUsed = response.retrievalUsed,
            createdAtMillis = advisorEntity.createdAtMillis
        )
    }

    suspend fun clearAdvisorThread(analysisId: String) {
        advisorDao.clearThread(analysisId)
    }

    private fun AnalysisEntity.toRecordOrNull(): SavedAnalysisRecord? {
        return runCatching {
            val report = json.decodeFromString<Report>(reportJson)
            val checks = runCatching { json.decodeFromString<Map<String, Boolean>>(actionChecksJson) }.getOrDefault(emptyMap())
            SavedAnalysisRecord(
                id = id,
                personA = personA,
                personB = personB,
                relationshipType = relationshipType,
                createdAt = createdAt,
                healthScore = healthScore,
                headlineVerdict = headlineVerdict,
                report = report,
                rawChatText = rawChatText,
                contextNote = contextNote,
                duration = duration,
                actionChecks = checks
            )
        }.getOrNull()
    }

    private suspend fun <T> safeCall(block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: HttpException) {
            val errBody = e.response()?.errorBody()?.string().orEmpty()
            val msg = when {
                errBody.contains("Protected by Vercel Authentication", ignoreCase = true) ||
                    errBody.contains("vercel_auth_enabled", ignoreCase = true) ->
                    "Vercel Deployment Protection is blocking API access. Turn OFF 'Vercel Authentication' in Vercel Settings."
                e.code() == 504 ->
                    "Server timed out processing this large chat (504). Tap 'Retry AI Server' or use instant 'On-Device Preview Analysis' below."
                e.code() == 502 ->
                    extractDetail(errBody) ?: "Server gateway error (502). Tap 'Retry AI Server' or use instant 'On-Device Preview Analysis' below."
                else -> extractDetail(errBody) ?: "Server returned HTTP ${e.code()}"
            }
            Result.failure(IllegalStateException(msg))
        } catch (e: java.net.SocketTimeoutException) {
            Result.failure(IOException("The server took too long to respond on this chat. Tap 'Retry AI Server' or use instant 'On-Device Preview Analysis' below."))
        } catch (_: IOException) {
            Result.failure(IOException("Cannot reach UnTangle server. Check your internet connection or use On-Device Preview below."))
        } catch (e: Exception) {
            val m = e.message.orEmpty()
            if (m.contains("<!DOCTYPE", ignoreCase = true) || m.contains("Illegal input", ignoreCase = true)) {
                Result.failure(IllegalStateException("Vercel returned an HTML login page instead of JSON. Disable 'Vercel Authentication' in Vercel Settings."))
            } else {
                Result.failure(e)
            }
        }
    }

    private fun extractDetail(body: String): String? {
        if (body.isBlank()) return null
        val regex = Regex(""""detail"\s*:\s*"([^"]+)"""")
        return regex.find(body)?.groupValues?.getOrNull(1) ?: body.take(180)
    }
}
