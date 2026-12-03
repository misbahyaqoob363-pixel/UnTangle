package com.untangle.app.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.untangle.app.data.local.prefs.UserPreferencesRepository
import com.untangle.app.data.repository.SavedAnalysisRecord
import com.untangle.app.data.repository.UnTangleRepository
import com.untangle.app.domain.model.AdvisorChatMessage
import com.untangle.app.domain.model.ChatMessage
import com.untangle.app.domain.model.DefaultLenses
import com.untangle.app.domain.model.ParsedChatResult
import com.untangle.app.domain.model.RelationshipLens
import com.untangle.app.domain.model.UserAccount
import com.untangle.app.domain.parser.WhatsAppParser
import com.untangle.app.pdf.PdfReportGenerator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface UiEvent {
    data class Toast(val message: String) : UiEvent
    data class Navigate(val route: String, val popUpToHome: Boolean = false) : UiEvent
}

@HiltViewModel
class MainViewModel @Inject constructor(
    private val repository: UnTangleRepository,
    private val prefs: UserPreferencesRepository
) : ViewModel() {

    val isDarkMode: StateFlow<Boolean> = prefs.isDarkMode
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val apiBaseUrl: StateFlow<String> = prefs.apiBaseUrl
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserPreferencesRepository.DEFAULT_API_URL)

    val isAuthenticated: StateFlow<Boolean> = prefs.isAuthenticated
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val hasSeenWelcome: StateFlow<Boolean> = prefs.hasSeenWelcome
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val userAccount: StateFlow<UserAccount> = prefs.userAccount
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserAccount("Explorer", "guest@untangle.app"))

    val savedAnalyses: StateFlow<List<SavedAnalysisRecord>> = repository.observeSavedAnalyses()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _lenses = MutableStateFlow(DefaultLenses.ALL)
    val lenses: StateFlow<List<RelationshipLens>> = _lenses.asStateFlow()

    private val _importedFileName = MutableStateFlow("")
    val importedFileName: StateFlow<String> = _importedFileName.asStateFlow()

    private val _importedRawText = MutableStateFlow("")
    val importedRawText: StateFlow<String> = _importedRawText.asStateFlow()

    private val _parsedChat = MutableStateFlow<ParsedChatResult?>(null)
    val parsedChat: StateFlow<ParsedChatResult?> = _parsedChat.asStateFlow()

    private val _selectedPersonA = MutableStateFlow("")
    val selectedPersonA: StateFlow<String> = _selectedPersonA.asStateFlow()

    private val _selectedPersonB = MutableStateFlow("")
    val selectedPersonB: StateFlow<String> = _selectedPersonB.asStateFlow()

    private val _selectedLensId = MutableStateFlow("situationship")
    val selectedLensId: StateFlow<String> = _selectedLensId.asStateFlow()

    private val _relationshipDuration = MutableStateFlow("")
    val relationshipDuration: StateFlow<String> = _relationshipDuration.asStateFlow()

    private val _userContextNote = MutableStateFlow("")
    val userContextNote: StateFlow<String> = _userContextNote.asStateFlow()

    private val _importError = MutableStateFlow<String?>(null)
    val importError: StateFlow<String?> = _importError.asStateFlow()

    private val _isSharedFromWhatsApp = MutableStateFlow(false)
    val isSharedFromWhatsApp: StateFlow<Boolean> = _isSharedFromWhatsApp.asStateFlow()

    private val _progressPercent = MutableStateFlow(0)
    val progressPercent: StateFlow<Int> = _progressPercent.asStateFlow()

    private val _progressMessage = MutableStateFlow("Preparing analysis...")
    val progressMessage: StateFlow<String> = _progressMessage.asStateFlow()

    private val _analysisError = MutableStateFlow<String?>(null)
    val analysisError: StateFlow<String?> = _analysisError.asStateFlow()

    private val _activeAnalysis = MutableStateFlow<SavedAnalysisRecord?>(null)
    val activeAnalysis: StateFlow<SavedAnalysisRecord?> = _activeAnalysis.asStateFlow()

    private val _activeMessages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val activeMessages: StateFlow<List<ChatMessage>> = _activeMessages.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val advisorMessages: StateFlow<List<AdvisorChatMessage>> = _activeAnalysis
        .flatMapLatest { rec ->
            if (rec == null) flowOf(emptyList()) else repository.observeAdvisorThread(rec.id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isAdvisorTyping = MutableStateFlow(false)
    val isAdvisorTyping: StateFlow<Boolean> = _isAdvisorTyping.asStateFlow()

    private val _serverStatus = MutableStateFlow<String?>(null)
    val serverStatus: StateFlow<String?> = _serverStatus.asStateFlow()

    private val _isCheckingServer = MutableStateFlow(false)
    val isCheckingServer: StateFlow<Boolean> = _isCheckingServer.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _isAuthLoading = MutableStateFlow(false)
    val isAuthLoading: StateFlow<Boolean> = _isAuthLoading.asStateFlow()

    private val _isSyncingHistory = MutableStateFlow(false)
    val isSyncingHistory: StateFlow<Boolean> = _isSyncingHistory.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>()
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    private var analysisJob: Job? = null

    init {
        viewModelScope.launch {
            _lenses.value = repository.fetchLenses()
        }
        viewModelScope.launch {
            savedAnalyses.collect { list ->
                if (_activeAnalysis.value == null && list.isNotEmpty()) {
                    selectSavedAnalysis(list.first(), navigate = false)
                }
            }
        }
    }

    fun toggleTheme() {
        viewModelScope.launch {
            prefs.setDarkMode(!isDarkMode.value)
        }
    }

    fun setDarkMode(dark: Boolean) {
        viewModelScope.launch { prefs.setDarkMode(dark) }
    }

    fun saveApiBaseUrl(url: String) {
        viewModelScope.launch {
            prefs.setApiBaseUrl(url)
            _events.emit(UiEvent.Toast("Server URL updated"))
        }
    }

    fun testServerConnection() {
        viewModelScope.launch {
            _isCheckingServer.value = true
            val res = repository.checkHealth()
            _isCheckingServer.value = false
            res.fold(
                onSuccess = { health ->
                    val vecInfo = if (health.vectorBackend.isNotBlank()) {
                        " • ${health.embeddingModel.ifBlank { "gemini-embedding-001" }} (${health.vectorBackend})"
                    } else ""
                    _serverStatus.value = "Connected • Model: ${health.model.ifBlank { "Gemini" }}$vecInfo (Key ${if (health.geminiKeySet) "ready" else "missing"})"
                },
                onFailure = { err ->
                    _serverStatus.value = "Offline: ${err.message ?: "Unreachable"}"
                }
            )
        }
    }

    fun markWelcomeSeen() {
        viewModelScope.launch {
            prefs.setHasSeenWelcome(true)
        }
    }

    fun completeAuth(name: String, email: String) {
        viewModelScope.launch {
            prefs.saveAuthSession(name, email)
        }
    }

    fun clearAuthError() {
        _authError.value = null
    }

    fun submitAuth(
        isSignUp: Boolean,
        name: String,
        email: String,
        password: String
    ) {
        if (_isAuthLoading.value) return
        viewModelScope.launch {
            _authError.value = null
            _isAuthLoading.value = true
            val res = if (isSignUp) {
                repository.signUpRemote(name.trim(), email.trim(), password)
            } else {
                repository.signInRemote(email.trim(), password)
            }
            _isAuthLoading.value = false
            res.fold(
                onSuccess = { profile ->
                    prefs.saveAuthSession(
                        name = profile.name,
                        email = profile.email,
                        bio = profile.bio,
                        role = profile.role,
                        userChar = profile.userChar,
                        themChar = profile.themChar
                    )
                    if (!isSignUp) {
                        syncHistoryFromCloud(silent = true)
                    }
                    _events.emit(UiEvent.Toast(if (isSignUp) "Account saved to Neon" else "Welcome back, ${profile.name}!"))
                    _events.emit(UiEvent.Navigate("home", popUpToHome = true))
                },
                onFailure = { err ->
                    _authError.value = err.message ?: "Authentication failed"
                }
            )
        }
    }

    fun updateProfile(
        name: String,
        bio: String,
        userChar: String,
        themChar: String
    ) {
        val current = userAccount.value
        viewModelScope.launch {
            prefs.updateProfileLocal(name.trim(), current.email, bio.trim(), userChar, themChar)
            val res = repository.updateProfileRemote(
                email = current.email,
                name = name.trim(),
                bio = bio.trim(),
                userChar = userChar,
                themChar = themChar
            )
            res.fold(
                onSuccess = { _events.emit(UiEvent.Toast("Profile saved to Neon")) },
                onFailure = { _events.emit(UiEvent.Toast("Saved locally (server offline)")) }
            )
        }
    }

    fun updatePrivacyToggles(localFirst: Boolean? = null, autoAnonymize: Boolean? = null) {
        viewModelScope.launch {
            prefs.setPrivacyToggles(localFirst, autoAnonymize)
        }
    }

    fun updatePassword(currentPassword: String, newPassword: String, onDone: (String?) -> Unit) {
        val email = userAccount.value.email
        viewModelScope.launch {
            val res = repository.updatePasswordRemote(email, currentPassword, newPassword)
            res.fold(
                onSuccess = {
                    onDone(null)
                    _events.emit(UiEvent.Toast("Password updated"))
                },
                onFailure = { err -> onDone(err.message ?: "Could not update password") }
            )
        }
    }

    fun syncHistoryFromCloud(silent: Boolean = false) {
        if (_isSyncingHistory.value) return
        viewModelScope.launch {
            _isSyncingHistory.value = true
            val res = repository.syncServerHistory()
            _isSyncingHistory.value = false
            if (!silent) {
                res.fold(
                    onSuccess = { count ->
                        val msg = if (count > 0) "Synced $count analysis(es) from Neon" else "Cloud analyses are up to date"
                        _events.emit(UiEvent.Toast(msg))
                    },
                    onFailure = { err ->
                        _events.emit(UiEvent.Toast(err.message ?: "Could not sync cloud analyses"))
                    }
                )
            }
        }
    }

    fun deleteAccount() {
        val email = userAccount.value.email
        viewModelScope.launch {
            runCatching { repository.deleteAccountRemote(email) }
            repository.clearAllLocalHistory()
            _activeAnalysis.value = null
            prefs.signOut()
            _events.emit(UiEvent.Toast("Account deleted"))
            _events.emit(UiEvent.Navigate("auth", popUpToHome = true))
        }
    }

    fun signOut() {
        viewModelScope.launch {
            prefs.signOut()
            _events.emit(UiEvent.Toast("Signed out"))
            _events.emit(UiEvent.Navigate("auth", popUpToHome = true))
        }
    }

    fun importFromUri(context: Context, uri: Uri, fromShareSheet: Boolean = false) {
        viewModelScope.launch {
            try {
                val (name, text) = withContext(Dispatchers.IO) {
                    val fileName = resolveFileName(context, uri) ?: "whatsapp_chat.txt"
                    val content = context.contentResolver.openInputStream(uri)?.use { stream ->
                        stream.readBytes().toString(Charsets.UTF_8)
                    } ?: throw IllegalArgumentException("Unable to read selected file.")
                    fileName to content
                }
                ingestChatText(name, text, fromShareSheet)
            } catch (e: Exception) {
                _importError.value = e.message ?: "Could not open chat file."
                _events.emit(UiEvent.Toast(_importError.value!!))
            }
        }
    }

    fun ingestChatText(filename: String, text: String, fromShareSheet: Boolean = false) {
        try {
            val parsed = WhatsAppParser.parse(filename, text, minMessages = 2)
            _importedFileName.value = filename
            _importedRawText.value = text
            _parsedChat.value = parsed
            _isSharedFromWhatsApp.value = fromShareSheet
            _importError.value = null

            val pA = parsed.participants.firstOrNull().orEmpty()
            val pB = parsed.participants.getOrNull(1).orEmpty()
            _selectedPersonA.value = pA
            _selectedPersonB.value = pB

            viewModelScope.launch {
                _events.emit(UiEvent.Navigate("pick_participants"))
            }
        } catch (e: Exception) {
            _importError.value = e.message ?: "Failed to parse chat transcript."
        }
    }

    fun loadSampleChat() {
        val sample = """
            12/05/2025, 09:10 - Aisha: Good morning! Did you sleep okay before your exam?
            12/05/2025, 09:14 - Zara: Barely slept tbh, was panicking at 3am 😂
            12/05/2025, 09:15 - Aisha: Zara seriously why didn't you sleep and eat properly before your exam?! Take care of your health first, grades aren't worth getting sick over!
            12/05/2025, 09:18 - Zara: Haha okay mom 😅 thank you for checking on me, needed that push
            12/05/2025, 14:40 - Zara: Exam went way better than expected!
            12/05/2025, 14:42 - Aisha: Proud of you!! Told you to trust your prep 💜
            13/05/2025, 22:15 - Aisha: Hey, free to talk for 10 mins?
            14/05/2025, 11:30 - Zara: Sorry! Was swamped with family stuff yesterday. Free tonight at 8?
            14/05/2025, 11:35 - Aisha: No worries at all, 8pm works great!
            15/05/2025, 19:00 - Zara: Running 15 mins late, traffic is wild
            15/05/2025, 19:01 - Aisha: All good, drive safe and text me when you reach!
            16/05/2025, 21:20 - Aisha: I felt a bit ignored when plans shifted last minute twice this week.
            16/05/2025, 21:26 - Zara: You're right, I am sorry for cancelling late. I'll plan my schedule better next week.
        """.trimIndent()
        ingestChatText("Sample_WhatsApp_Chat.txt", sample, fromShareSheet = false)
    }

    fun selectPersonA(name: String) {
        val participants = _parsedChat.value?.participants.orEmpty()
        if (name == _selectedPersonB.value && participants.size >= 2) {
            _selectedPersonB.value = _selectedPersonA.value
        }
        _selectedPersonA.value = name
    }

    fun selectPersonB(name: String) {
        val participants = _parsedChat.value?.participants.orEmpty()
        if (name == _selectedPersonA.value && participants.size >= 2) {
            _selectedPersonA.value = _selectedPersonB.value
        }
        _selectedPersonB.value = name
    }

    fun swapParticipants() {
        val a = _selectedPersonA.value
        val b = _selectedPersonB.value
        _selectedPersonA.value = b
        _selectedPersonB.value = a
    }

    fun selectLens(lensId: String) {
        _selectedLensId.value = lensId
    }

    fun updateDuration(value: String) {
        _relationshipDuration.value = value
    }

    fun updateContextNote(value: String) {
        _userContextNote.value = value
    }

    fun startAnalysis() {
        val parsed = _parsedChat.value ?: return
        val pA = _selectedPersonA.value
        val pB = _selectedPersonB.value
        if (pA.isBlank() || pB.isBlank() || pA == pB) {
            _importError.value = "Please select two distinct participants."
            return
        }

        _analysisError.value = null
        _progressPercent.value = 8
        _progressMessage.value = "Parsing messages & timestamps..."

        analysisJob?.cancel()
        analysisJob = viewModelScope.launch {
            _events.emit(UiEvent.Navigate("progress"))

            // Gentle progress ticks while remote request runs
            val ticker = launch {
                while (_progressPercent.value < 88) {
                    delay(900)
                    val cur = _progressPercent.value
                    if (cur < 88) _progressPercent.value = cur + 4
                }
            }

            try {
                val result = repository.runFullAnalysis(
                    filename = _importedFileName.value,
                    rawText = _importedRawText.value,
                    parsedMessages = parsed.messages,
                    personA = pA,
                    personB = pB,
                    lensId = _selectedLensId.value,
                    duration = _relationshipDuration.value,
                    contextNote = _userContextNote.value,
                    onProgress = { msg, pct ->
                        _progressMessage.value = msg
                        if (pct > _progressPercent.value) _progressPercent.value = pct
                    }
                )
                ticker.cancel()

                result.fold(
                    onSuccess = { saved ->
                        _progressPercent.value = 100
                        _progressMessage.value = "Analysis complete!"
                        setActiveRecord(saved)
                        delay(350)
                        _events.emit(UiEvent.Navigate("dashboard", popUpToHome = true))
                    },
                    onFailure = { err ->
                        if (err !is kotlinx.coroutines.CancellationException &&
                            err.message?.contains("cancelled", ignoreCase = true) != true
                        ) {
                            _analysisError.value = err.message ?: "Unable to connect to backend server."
                        }
                    }
                )
            } catch (_: kotlinx.coroutines.CancellationException) {
                ticker.cancel()
            }
        }
    }

    fun runOfflinePreview() {
        val parsed = _parsedChat.value ?: return
        val pA = _selectedPersonA.value
        val pB = _selectedPersonB.value
        if (pA.isBlank() || pB.isBlank() || pA == pB) return

        viewModelScope.launch {
            _analysisError.value = null
            _progressMessage.value = "Computing on-device behavioral preview..."
            _progressPercent.value = 75
            val saved = repository.runOnDeviceFallbackAnalysis(
                rawText = _importedRawText.value,
                parsedMessages = parsed.messages,
                personA = pA,
                personB = pB,
                lensId = _selectedLensId.value,
                duration = _relationshipDuration.value,
                contextNote = _userContextNote.value
            )
            _progressPercent.value = 100
            setActiveRecord(saved)
            _events.emit(UiEvent.Navigate("dashboard", popUpToHome = true))
        }
    }

    fun selectSavedAnalysis(record: SavedAnalysisRecord, navigate: Boolean = true) {
        setActiveRecord(record)
        if (navigate) {
            viewModelScope.launch {
                _events.emit(UiEvent.Navigate("dashboard"))
            }
        }
    }

    private fun setActiveRecord(record: SavedAnalysisRecord) {
        _activeAnalysis.value = record
        _activeMessages.value = runCatching {
            if (record.rawChatText.isNotBlank()) {
                WhatsAppParser.parse("chat.txt", record.rawChatText, minMessages = 1).messages
            } else emptyList()
        }.getOrDefault(emptyList())
    }

    fun toggleActionCheck(stepKey: String) {
        val current = _activeAnalysis.value ?: return
        viewModelScope.launch {
            val updatedChecks = repository.toggleActionStep(current.id, stepKey, current.actionChecks)
            _activeAnalysis.value = current.copy(actionChecks = updatedChecks)
        }
    }

    fun deleteAnalysis(id: String) {
        viewModelScope.launch {
            repository.deleteLocalAnalysis(id)
            if (_activeAnalysis.value?.id == id) {
                _activeAnalysis.value = savedAnalyses.value.firstOrNull { it.id != id }
            }
            _events.emit(UiEvent.Toast("Analysis deleted"))
        }
    }

    fun clearAllLocalHistory() {
        viewModelScope.launch {
            repository.clearAllLocalHistory()
            _activeAnalysis.value = null
            _events.emit(UiEvent.Toast("Local history cleared"))
        }
    }

    fun clearServerUploads() {
        viewModelScope.launch {
            val res = repository.clearServerData()
            res.fold(
                onSuccess = { _events.emit(UiEvent.Toast("Server uploads & analyses cleared")) },
                onFailure = { err -> _events.emit(UiEvent.Toast(err.message ?: "Server unreachable")) }
            )
        }
    }

    fun askAdvisor(question: String) {
        val record = _activeAnalysis.value ?: return
        val trimmed = question.trim()
        if (trimmed.isEmpty() || _isAdvisorTyping.value) return

        viewModelScope.launch {
            _isAdvisorTyping.value = true
            repository.sendAdvisorQuestion(
                record = record,
                question = trimmed,
                parsedMessages = _activeMessages.value,
                history = advisorMessages.value
            )
            _isAdvisorTyping.value = false
        }
    }

    fun clearAdvisorThread() {
        val record = _activeAnalysis.value ?: return
        viewModelScope.launch {
            repository.clearAdvisorThread(record.id)
            _events.emit(UiEvent.Toast("Advisor thread cleared"))
        }
    }

    fun exportCurrentPdf(context: Context) {
        val record = _activeAnalysis.value
        if (record == null) {
            viewModelScope.launch { _events.emit(UiEvent.Toast("Open an analysis first to export PDF")) }
            return
        }
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    PdfReportGenerator.generatePdf(context, record)
                }
                PdfReportGenerator.sharePdf(context, file)
                _events.emit(UiEvent.Toast("PDF report ready: ${file.name}"))
            } catch (e: Exception) {
                _events.emit(UiEvent.Toast("PDF export failed: ${e.message}"))
            }
        }
    }

    private fun resolveFileName(context: Context, uri: Uri): String? {
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) {
                    return cursor.getString(idx)
                }
            }
        }
        return uri.lastPathSegment
    }
}
