package app.ranobesdl.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import app.ranobesdl.MainActivity
import app.ranobesdl.R
import app.ranobesdl.RanobesApp
import app.ranobesdl.core.reader.ReaderBlock
import app.ranobesdl.core.tts.TtsEngineHelper
import app.ranobesdl.core.tts.TtsSentence
import app.ranobesdl.core.tts.TtsTextChunker
import app.ranobesdl.data.repository.LoadedChapter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

enum class TtsSleepMode(val minutes: Int?) {
    OFF(null),
    MIN_15(15),
    MIN_30(30),
    MIN_45(45),
    MIN_60(60),
    END_OF_CHAPTER(0),
}

data class TtsVoiceOption(
    val name: String,
    val localeTag: String,
    val languageLabel: String,
    val displayLabel: String,
    val isNetwork: Boolean,
)

data class TtsPlaybackState(
    val isActive: Boolean = false,
    val isPlaying: Boolean = false,
    val isReady: Boolean = false,
    val novelId: Long? = null,
    val novelTitle: String = "",
    val chapterUrl: String = "",
    val chapterNumber: Int = 0,
    val chapterTitle: String = "",
    val currentBlockIndex: Int = -1,
    val currentSentenceStart: Int = -1,
    val currentSentenceEnd: Int = -1,
    val totalSentences: Int = 0,
    val hasPrevChapter: Boolean = false,
    val hasNextChapter: Boolean = false,
    val speed: Float = 1.0f,
    val pitch: Float = 1.0f,
    val selectedVoiceName: String? = null,
    val selectedLanguageTag: String? = null,
    val availableVoices: List<TtsVoiceOption> = emptyList(),
    val availableLanguages: List<Pair<String, String>> = emptyList(), // localeTag to displayName
    val sleepMode: TtsSleepMode = TtsSleepMode.OFF,
    val sleepRemainingMinutes: Int? = null,
    val autoContinue: Boolean = true,
    val googleTtsInstalled: Boolean = true,
    val voiceDataMissing: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Foreground `mediaPlayback` service powering Text-to-Speech (modeled after QuickNovel):
 * - Sentence-level splitting with gapless `QUEUE_ADD` pre-queuing and exact highlight offsets
 * - Background pre-fetch of the next chapter when nearing the end of the current chapter
 * - Prefers Google Speech Services (`com.google.android.tts`) with system fallback
 * - `MediaSessionCompat` + `MediaStyle` notification (Rewind | Stop | Pause/Play | Fast-Forward),
 *   lock-screen controls, and headset media buttons
 * - `AudioManager` focus (pauses on calls/transient loss, resumes after) + BecomingNoisy pause
 * - Partial WakeLock for reliable screen-off background playback
 * - Sleep timer (pauses countdown when playback is paused) & offline-first chapter auto-advance
 */
class TtsService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val container get() = (application as RanobesApp).container

    private var tts: TextToSpeech? = null
    private var ttsInitialized = false
    private var mediaSession: MediaSessionCompat? = null
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var sentences: List<TtsSentence> = emptyList()
    private var currentSentenceCursor: Int = 0
    private var queuedThroughIndex: Int = -1
    private var playbackGeneration: Long = 0L

    private var prevChapterUrl: String? = null
    private var nextChapterUrl: String? = null
    private var prefetchedNextChapter: LoadedChapter? = null
    private var prefetchJob: Job? = null
    private var pausedByAudioFocus: Boolean = false
    private var noisyReceiverRegistered: Boolean = false
    private var isLoadingChapter: Boolean = false

    private var sleepTimerJob: Job? = null
    private var sleepRemainingMs: Long = 0L

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && _state.value.isPlaying) {
                pausedByAudioFocus = false
                pausePlayback()
            }
        }
    }

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                pausedByAudioFocus = false
                pausePlayback()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (_state.value.isPlaying) {
                    pausedByAudioFocus = true
                    pausePlayback()
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (pausedByAudioFocus) {
                    pausedByAudioFocus = false
                    resumePlayback()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        DownloadNotifications.ensureChannels(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RanobesDL::TtsWakeLock").apply {
            setReferenceCounted(false)
        }
        setupMediaSession()
        initTtsEngine()
        activeInstance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Ensure foreground promotion happens promptly on every startForegroundService() call
        if (intent?.action != ACTION_STOP) {
            promoteForeground()
        }
        MediaButtonReceiver.handleIntent(mediaSession, intent)

        val pending = pendingStart
        if (pending != null) {
            pendingStart = null
            startChapter(
                novelId = pending.novelId,
                novelTitle = pending.novelTitle,
                chapterUrl = pending.chapterUrl,
                chapterNumber = pending.chapterNumber,
                chapterTitle = pending.chapterTitle,
                blocks = pending.blocks,
                startBlockIndex = pending.startBlockIndex,
                prevUrl = pending.prevUrl,
                nextUrl = pending.nextUrl,
            )
        }

        when (intent?.action) {
            ACTION_PLAY_PAUSE -> togglePlayPause()
            ACTION_NEXT_CHAPTER -> nextChapter()
            ACTION_PREV_CHAPTER -> previousChapter()
            ACTION_NEXT_SENTENCE -> nextSentence()
            ACTION_PREV_SENTENCE -> previousSentence()
            ACTION_STOP -> stopPlayback()
        }
        return START_NOT_STICKY
    }

    private fun setupMediaSession() {
        val mbrPending = MediaButtonReceiver.buildMediaButtonPendingIntent(
            this,
            PlaybackStateCompat.ACTION_PLAY_PAUSE,
        )
        mediaSession = MediaSessionCompat(
            this,
            "RanobesDLTtsSession",
            ComponentName(this, MediaButtonReceiver::class.java),
            mbrPending,
        ).apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onMediaButtonEvent(mediaButtonEvent: Intent?): Boolean {
                    @Suppress("DEPRECATION")
                    val keyEvent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        mediaButtonEvent?.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                    } else {
                        mediaButtonEvent?.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                    }
                    if (keyEvent != null && keyEvent.action == KeyEvent.ACTION_DOWN) {
                        when (keyEvent.keyCode) {
                            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> togglePlayPause()
                            KeyEvent.KEYCODE_MEDIA_PLAY -> resumePlayback()
                            KeyEvent.KEYCODE_MEDIA_PAUSE -> pausePlayback()
                            KeyEvent.KEYCODE_MEDIA_STOP -> stopPlayback()
                            KeyEvent.KEYCODE_MEDIA_NEXT -> nextChapter()
                            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> previousChapter()
                            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                            KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD,
                            KeyEvent.KEYCODE_MEDIA_STEP_FORWARD -> nextSentence()
                            KeyEvent.KEYCODE_MEDIA_REWIND,
                            KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD,
                            KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD -> previousSentence()
                            else -> return super.onMediaButtonEvent(mediaButtonEvent)
                        }
                        return true
                    }
                    return super.onMediaButtonEvent(mediaButtonEvent)
                }

                override fun onPlay() = resumePlayback()
                override fun onPause() = pausePlayback()
                override fun onSkipToNext() = nextChapter()
                override fun onSkipToPrevious() = previousChapter()
                override fun onFastForward() = nextSentence()
                override fun onRewind() = previousSentence()
                override fun onStop() = stopPlayback()
                override fun onCustomAction(action: String?, extras: Bundle?) {
                    if (action == ACTION_STOP) stopPlayback()
                }
            })
            isActive = true
        }
    }

    private fun initTtsEngine() {
        val hasGoogle = TtsEngineHelper.isGoogleTtsInstalled(this)
        _state.update { it.copy(googleTtsInstalled = hasGoogle) }

        val listener = TextToSpeech.OnInitListener { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsInitialized = true
                onEngineReady()
            } else if (hasGoogle) {
                tts = TextToSpeech(this) { fallbackStatus ->
                    if (fallbackStatus == TextToSpeech.SUCCESS) {
                        ttsInitialized = true
                        onEngineReady()
                    } else {
                        _state.update {
                            it.copy(
                                isReady = false,
                                voiceDataMissing = true,
                                errorMessage = getString(R.string.tts_error_init),
                            )
                        }
                    }
                }
            } else {
                _state.update {
                    it.copy(
                        isReady = false,
                        voiceDataMissing = true,
                        errorMessage = getString(R.string.tts_error_init),
                    )
                }
            }
        }

        tts = if (hasGoogle) {
            TextToSpeech(this, listener, TtsEngineHelper.GOOGLE_TTS_PACKAGE)
        } else {
            TextToSpeech(this, listener)
        }
    }

    private fun onEngineReady() {
        val engine = tts ?: return
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                val (gen, idx) = parseUtteranceId(utteranceId) ?: return
                serviceScope.launch { onUtteranceStarted(gen, idx) }
            }

            override fun onDone(utteranceId: String?) {
                val (gen, idx) = parseUtteranceId(utteranceId) ?: return
                serviceScope.launch { onUtteranceCompleted(gen, idx) }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                val (gen, idx) = parseUtteranceId(utteranceId) ?: return
                serviceScope.launch { onUtteranceCompleted(gen, idx) }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                val (gen, idx) = parseUtteranceId(utteranceId) ?: return
                serviceScope.launch { onUtteranceCompleted(gen, idx) }
            }
        })

        serviceScope.launch {
            val settings = container.settingsRepository.current()
            val voices = loadVoiceOptions(engine)
            val languages = voices
                .distinctBy { it.localeTag }
                .map { it.localeTag to it.languageLabel }
                .sortedBy { it.second }

            applyVoiceAndParams(
                engine = engine,
                speed = settings.ttsSpeed,
                pitch = settings.ttsPitch,
                voiceName = settings.ttsVoiceName,
                languageTag = settings.ttsLanguageTag,
            )
            val defaultLangStatus = engine.isLanguageAvailable(
                settings.ttsLanguageTag?.let { Locale.forLanguageTag(it) } ?: Locale.getDefault()
            )
            val missingData = defaultLangStatus == TextToSpeech.LANG_MISSING_DATA ||
                defaultLangStatus == TextToSpeech.LANG_NOT_SUPPORTED

            _state.update {
                it.copy(
                    isReady = true,
                    speed = settings.ttsSpeed,
                    pitch = settings.ttsPitch,
                    selectedVoiceName = settings.ttsVoiceName ?: engine.voice?.name,
                    selectedLanguageTag = settings.ttsLanguageTag ?: engine.voice?.locale?.toLanguageTag(),
                    availableVoices = voices,
                    availableLanguages = languages,
                    autoContinue = settings.ttsAutoContinue,
                    voiceDataMissing = missingData,
                    errorMessage = null,
                )
            }
            if (_state.value.isPlaying && sentences.isNotEmpty()) {
                speakFromCurrentCursor()
            }
        }
    }

    private fun loadVoiceOptions(engine: TextToSpeech): List<TtsVoiceOption> {
        val rawVoices: Set<Voice> = runCatching { engine.voices }.getOrNull().orEmpty()
        return rawVoices
            .filter { it.locale != null }
            .sortedWith(compareBy<Voice>({ it.locale.displayName }, { it.isNetworkConnectionRequired }, { it.name }))
            .map { v ->
                val tag = v.locale.toLanguageTag()
                val langLabel = v.locale.displayName
                val suffix = v.name.substringAfterLast('-')
                val netTag = if (v.isNetworkConnectionRequired) " · Net" else ""
                TtsVoiceOption(
                    name = v.name,
                    localeTag = tag,
                    languageLabel = langLabel,
                    displayLabel = "$langLabel ($suffix)$netTag",
                    isNetwork = v.isNetworkConnectionRequired,
                )
            }
    }

    private fun applyVoiceAndParams(
        engine: TextToSpeech,
        speed: Float,
        pitch: Float,
        voiceName: String?,
        languageTag: String?,
    ) {
        engine.setSpeechRate(speed.coerceIn(0.5f, 4.0f))
        engine.setPitch(pitch.coerceIn(0.5f, 2.0f))
        val targetVoice = voiceName?.let { name ->
            runCatching { engine.voices }.getOrNull()?.firstOrNull { it.name == name }
        }
        if (targetVoice != null) {
            engine.voice = targetVoice
        } else if (!languageTag.isNullOrBlank()) {
            engine.language = Locale.forLanguageTag(languageTag)
        }
    }

    fun startChapter(
        novelId: Long?,
        novelTitle: String,
        chapterUrl: String,
        chapterNumber: Int,
        chapterTitle: String,
        blocks: List<ReaderBlock>,
        startBlockIndex: Int,
        prevUrl: String?,
        nextUrl: String?,
    ) {
        val maxLen = runCatching { TextToSpeech.getMaxSpeechInputLength() }
            .getOrDefault(3500)
            .coerceAtMost(3500)

        val builtSentences = mutableListOf<TtsSentence>()
        blocks.filterIsInstance<ReaderBlock.Paragraph>().forEach { para ->
            builtSentences += TtsTextChunker.splitIntoSentences(
                text = para.plainText,
                blockIndex = para.index,
                maxLength = maxLen,
            )
        }
        if (builtSentences.isEmpty()) return

        sentences = builtSentences
        prevChapterUrl = prevUrl
        nextChapterUrl = nextUrl
        prefetchJob?.cancel()
        prefetchJob = null
        if (prefetchedNextChapter?.chapterUrl != nextUrl) {
            prefetchedNextChapter = null
        }
        isLoadingChapter = false

        val targetIdx = sentences.indexOfFirst { it.blockIndex >= startBlockIndex }
            .takeIf { it >= 0 } ?: 0
        currentSentenceCursor = targetIdx
        queuedThroughIndex = -1
        pausedByAudioFocus = false

        val firstSentence = sentences[currentSentenceCursor]
        _state.update {
            it.copy(
                isActive = true,
                isPlaying = true,
                novelId = novelId,
                novelTitle = novelTitle,
                chapterUrl = chapterUrl,
                chapterNumber = chapterNumber,
                chapterTitle = chapterTitle,
                currentBlockIndex = firstSentence.blockIndex,
                currentSentenceStart = firstSentence.startChar,
                currentSentenceEnd = firstSentence.endChar,
                totalSentences = sentences.size,
                hasPrevChapter = !prevUrl.isNullOrBlank(),
                hasNextChapter = !nextUrl.isNullOrBlank(),
                errorMessage = null,
            )
        }

        if (requestAudioFocus()) {
            registerNoisyReceiver()
            acquireWakeLock()
            // Update MediaSession playing state BEFORE posting foreground notification (Android 16 requirement)
            updateMediaSessionState(isPlaying = true)
            promoteForeground()
            if (ttsInitialized) {
                speakFromCurrentCursor()
            }
        }
    }

    fun togglePlayPause() {
        if (_state.value.isPlaying) pausePlayback() else resumePlayback()
    }

    fun pausePlayback() {
        playbackGeneration++
        queuedThroughIndex = -1
        tts?.stop()
        unregisterNoisyReceiver()
        releaseWakeLock()
        _state.update { it.copy(isPlaying = false) }
        updateMediaSessionState(isPlaying = false)
        refreshNotification()
    }

    fun resumePlayback() {
        if (sentences.isEmpty()) return
        if (!requestAudioFocus()) return
        registerNoisyReceiver()
        acquireWakeLock()
        _state.update { it.copy(isActive = true, isPlaying = true) }
        updateMediaSessionState(isPlaying = true)
        promoteForeground()
        if (ttsInitialized) {
            speakFromCurrentCursor()
        }
    }

    fun nextSentence() {
        if (sentences.isEmpty()) return
        if (currentSentenceCursor < sentences.lastIndex) {
            currentSentenceCursor++
            updateCurrentSentenceAndPersist()
            if (_state.value.isPlaying) speakFromCurrentCursor()
        } else {
            handleEndOfChapter()
        }
    }

    fun previousSentence() {
        if (sentences.isEmpty()) return
        if (currentSentenceCursor > 0) {
            currentSentenceCursor--
            updateCurrentSentenceAndPersist()
            if (_state.value.isPlaying) speakFromCurrentCursor()
        } else if (!prevChapterUrl.isNullOrBlank()) {
            previousChapter()
        } else if (_state.value.isPlaying) {
            speakFromCurrentCursor()
        }
    }

    fun nextChapter() {
        val nextUrl = nextChapterUrl
        if (nextUrl.isNullOrBlank()) {
            pausePlayback()
            return
        }
        loadAndStartChapter(nextUrl)
    }

    fun previousChapter() {
        val prevUrl = prevChapterUrl
        if (prevUrl.isNullOrBlank()) {
            currentSentenceCursor = 0
            updateCurrentSentenceAndPersist()
            if (_state.value.isPlaying) speakFromCurrentCursor()
            return
        }
        loadAndStartChapter(prevUrl)
    }

    fun jumpToBlock(blockIndex: Int) {
        val idx = sentences.indexOfFirst { it.blockIndex >= blockIndex }.takeIf { it >= 0 } ?: return
        currentSentenceCursor = idx
        updateCurrentSentenceAndPersist()
        if (_state.value.isPlaying) speakFromCurrentCursor()
    }

    fun updateSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 4.0f)
        tts?.setSpeechRate(clamped)
        _state.update { it.copy(speed = clamped) }
        serviceScope.launch { container.settingsRepository.setTtsSpeed(clamped) }
        if (_state.value.isPlaying) speakFromCurrentCursor()
    }

    fun updatePitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.5f, 2.0f)
        tts?.setPitch(clamped)
        _state.update { it.copy(pitch = clamped) }
        serviceScope.launch { container.settingsRepository.setTtsPitch(clamped) }
        if (_state.value.isPlaying) speakFromCurrentCursor()
    }

    fun selectLanguage(localeTag: String) {
        val matchingVoice = _state.value.availableVoices.firstOrNull {
            it.localeTag.equals(localeTag, ignoreCase = true) && !it.isNetwork
        } ?: _state.value.availableVoices.firstOrNull {
            it.localeTag.equals(localeTag, ignoreCase = true)
        }
        if (matchingVoice != null) {
            selectVoice(matchingVoice)
            return
        }
        val engine = tts
        if (engine != null) {
            applyVoiceAndParams(engine, _state.value.speed, _state.value.pitch, null, localeTag)
        }
        _state.update {
            it.copy(
                selectedLanguageTag = localeTag,
                selectedVoiceName = null,
                voiceDataMissing = false,
            )
        }
        serviceScope.launch { container.settingsRepository.setTtsVoice(null, localeTag) }
        if (_state.value.isPlaying) speakFromCurrentCursor()
    }

    fun selectVoice(option: TtsVoiceOption) {
        val engine = tts
        if (engine != null) {
            applyVoiceAndParams(engine, _state.value.speed, _state.value.pitch, option.name, option.localeTag)
        }
        _state.update {
            it.copy(
                selectedVoiceName = option.name,
                selectedLanguageTag = option.localeTag,
                voiceDataMissing = false,
            )
        }
        serviceScope.launch { container.settingsRepository.setTtsVoice(option.name, option.localeTag) }
        if (_state.value.isPlaying) speakFromCurrentCursor()
    }

    fun setAutoContinue(enabled: Boolean) {
        _state.update { it.copy(autoContinue = enabled) }
        serviceScope.launch { container.settingsRepository.setTtsAutoContinue(enabled) }
    }

    fun setSleepMode(mode: TtsSleepMode) {
        sleepTimerJob?.cancel()
        _state.update { it.copy(sleepMode = mode, sleepRemainingMinutes = mode.minutes) }
        val mins = mode.minutes ?: return
        if (mins <= 0) return // END_OF_CHAPTER handled in handleEndOfChapter()

        sleepRemainingMs = mins * 60_000L
        sleepTimerJob = serviceScope.launch {
            var lastTick = System.currentTimeMillis()
            while (isActive) {
                delay(5_000L)
                val now = System.currentTimeMillis()
                val elapsed = (now - lastTick).coerceAtLeast(0L)
                lastTick = now
                // Like QuickNovel, only count down while actively playing
                if (!_state.value.isPlaying) continue
                sleepRemainingMs -= elapsed
                if (sleepRemainingMs <= 0L) {
                    _state.update { it.copy(sleepMode = TtsSleepMode.OFF, sleepRemainingMinutes = null) }
                    pausePlayback()
                    break
                }
                val leftMins = ((sleepRemainingMs + 59_999L) / 60_000L).toInt()
                _state.update { it.copy(sleepRemainingMinutes = leftMins) }
            }
        }
    }

    fun stopPlayback() {
        playbackGeneration++
        queuedThroughIndex = -1
        sleepTimerJob?.cancel()
        prefetchJob?.cancel()
        prefetchJob = null
        prefetchedNextChapter = null
        tts?.stop()
        unregisterNoisyReceiver()
        abandonAudioFocus()
        releaseWakeLock()
        _state.update {
            it.copy(
                isActive = false,
                isPlaying = false,
                currentBlockIndex = -1,
                currentSentenceStart = -1,
                currentSentenceEnd = -1,
                sleepMode = TtsSleepMode.OFF,
                sleepRemainingMinutes = null,
            )
        }
        updateMediaSessionState(isPlaying = false)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * Speaks `sentences[currentSentenceCursor]` immediately (`QUEUE_FLUSH`) and pre-queues
     * the following sentence (`QUEUE_ADD`) for gapless transitions like QuickNovel.
     */
    private fun speakFromCurrentCursor() {
        val engine = tts ?: return
        if (!ttsInitialized || !_state.value.isPlaying) return
        if (currentSentenceCursor !in sentences.indices) {
            handleEndOfChapter()
            return
        }

        val gen = ++playbackGeneration
        val current = sentences[currentSentenceCursor]
        updateCurrentSentenceAndPersist()
        maybePrefetchNextChapter(currentSentenceCursor)

        engine.speak(
            current.speakText,
            TextToSpeech.QUEUE_FLUSH,
            null,
            buildUtteranceId(gen, currentSentenceCursor),
        )
        queuedThroughIndex = currentSentenceCursor
        enqueueNextSentenceIfNeeded(engine, gen, currentSentenceCursor + 1)
    }

    private fun enqueueNextSentenceIfNeeded(engine: TextToSpeech, gen: Long, nextIdx: Int) {
        if (gen != playbackGeneration || !_state.value.isPlaying) return
        if (nextIdx !in sentences.indices || nextIdx <= queuedThroughIndex) return
        val next = sentences[nextIdx]
        engine.speak(
            next.speakText,
            TextToSpeech.QUEUE_ADD,
            null,
            buildUtteranceId(gen, nextIdx),
        )
        queuedThroughIndex = nextIdx
    }

    private fun onUtteranceStarted(gen: Long, idx: Int) {
        if (gen != playbackGeneration || !_state.value.isPlaying) return
        if (idx !in sentences.indices) return
        if (currentSentenceCursor != idx) {
            currentSentenceCursor = idx
            updateCurrentSentenceAndPersist()
        }
        maybePrefetchNextChapter(idx)
        tts?.let { enqueueNextSentenceIfNeeded(it, gen, idx + 1) }
    }

    private fun maybePrefetchNextChapter(sentenceIdx: Int) {
        val st = _state.value
        if (!st.autoContinue || st.sleepMode == TtsSleepMode.END_OF_CHAPTER) return
        val targetUrl = nextChapterUrl
        if (targetUrl.isNullOrBlank()) return
        if (sentences.lastIndex - sentenceIdx > PREFETCH_LOOKAHEAD_SENTENCES) return
        if (prefetchedNextChapter?.chapterUrl == targetUrl || prefetchJob?.isActive == true) return

        prefetchJob = serviceScope.launch(Dispatchers.IO) {
            runCatching {
                container.readerRepository.loadChapter(
                    novelId = st.novelId,
                    chapterUrl = targetUrl,
                    fallbackNovelTitle = st.novelTitle,
                )
            }.onSuccess { loaded ->
                if (nextChapterUrl == targetUrl) {
                    prefetchedNextChapter = loaded
                }
            }
        }
    }

    private fun onUtteranceCompleted(gen: Long, idx: Int) {
        if (gen != playbackGeneration || !_state.value.isPlaying) return
        if (idx >= sentences.lastIndex) {
            handleEndOfChapter()
        } else if (queuedThroughIndex <= idx) {
            // Safety fallback if the pre-queued utterance was not enqueued
            currentSentenceCursor = idx + 1
            speakFromCurrentCursor()
        }
    }

    private fun handleEndOfChapter() {
        val st = _state.value
        if (st.sleepMode == TtsSleepMode.END_OF_CHAPTER) {
            _state.update { it.copy(sleepMode = TtsSleepMode.OFF, sleepRemainingMinutes = null) }
            pausePlayback()
            return
        }
        val nextUrl = nextChapterUrl
        if (!st.autoContinue || nextUrl.isNullOrBlank()) {
            pausePlayback()
            return
        }
        loadAndStartChapter(nextUrl)
    }

    private fun loadAndStartChapter(targetUrl: String) {
        if (isLoadingChapter) return
        isLoadingChapter = true
        val st = _state.value
        playbackGeneration++
        queuedThroughIndex = -1
        tts?.stop()

        val readyPrefetch = prefetchedNextChapter?.takeIf { it.chapterUrl == targetUrl }
        if (readyPrefetch != null) {
            prefetchedNextChapter = null
            startChapter(
                novelId = readyPrefetch.novelId,
                novelTitle = readyPrefetch.novelTitle,
                chapterUrl = readyPrefetch.chapterUrl,
                chapterNumber = readyPrefetch.chapterNumber,
                chapterTitle = readyPrefetch.title,
                blocks = readyPrefetch.blocks,
                startBlockIndex = 0,
                prevUrl = readyPrefetch.prevChapterUrl,
                nextUrl = readyPrefetch.nextChapterUrl,
            )
            return
        }

        serviceScope.launch {
            try {
                // ReaderRepository checks offline ChapterCache and saved EPUBs before network
                val loaded = container.readerRepository.loadChapter(
                    novelId = st.novelId,
                    chapterUrl = targetUrl,
                    fallbackNovelTitle = st.novelTitle,
                )
                startChapter(
                    novelId = loaded.novelId,
                    novelTitle = loaded.novelTitle,
                    chapterUrl = loaded.chapterUrl,
                    chapterNumber = loaded.chapterNumber,
                    chapterTitle = loaded.title,
                    blocks = loaded.blocks,
                    startBlockIndex = 0,
                    prevUrl = loaded.prevChapterUrl,
                    nextUrl = loaded.nextChapterUrl,
                )
            } catch (e: Exception) {
                isLoadingChapter = false
                _state.update { it.copy(errorMessage = e.message) }
                pausePlayback()
            }
        }
    }

    private fun updateCurrentSentenceAndPersist() {
        val sentence = sentences.getOrNull(currentSentenceCursor) ?: return
        val st = _state.value
        val blockChanged = st.currentBlockIndex != sentence.blockIndex
        _state.update {
            it.copy(
                currentBlockIndex = sentence.blockIndex,
                currentSentenceStart = sentence.startChar,
                currentSentenceEnd = sentence.endChar,
            )
        }
        if (blockChanged) {
            refreshNotification()
            val novelId = st.novelId
            if (novelId != null && st.chapterUrl.isNotBlank()) {
                serviceScope.launch(Dispatchers.IO) {
                    container.readerRepository.saveTtsPosition(
                        novelId = novelId,
                        chapterUrl = st.chapterUrl,
                        chapterNumber = st.chapterNumber,
                        paragraphIndex = sentence.blockIndex,
                    )
                }
            }
        }
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        ContextCompat.registerReceiver(
            this,
            becomingNoisyReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        noisyReceiverRegistered = true
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        runCatching { unregisterReceiver(becomingNoisyReceiver) }
        noisyReceiverRegistered = false
    }

    private fun requestAudioFocus(): Boolean {
        val am = audioManager ?: return true
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener(audioFocusListener)
            .build()
        audioFocusRequest = req
        return am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == false) {
            wakeLock?.acquire(4 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        if (wakeLock?.isHeld == true) {
            wakeLock?.release()
        }
    }

    private fun updateMediaSessionState(isPlaying: Boolean) {
        val st = _state.value
        val playbackState = PlaybackStateCompat.Builder()
            .setActions(
                PlaybackStateCompat.ACTION_PLAY or
                    PlaybackStateCompat.ACTION_PAUSE or
                    PlaybackStateCompat.ACTION_PLAY_PAUSE or
                    PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                    PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                    PlaybackStateCompat.ACTION_FAST_FORWARD or
                    PlaybackStateCompat.ACTION_REWIND or
                    PlaybackStateCompat.ACTION_STOP
            )
            .setState(
                if (isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN,
                if (isPlaying) st.speed else 0f,
            )
            .addCustomAction(
                ACTION_STOP,
                getString(R.string.tts_stop),
                android.R.drawable.ic_menu_close_clear_cancel,
            )
            .build()
        mediaSession?.setPlaybackState(playbackState)
        mediaSession?.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(
                    MediaMetadataCompat.METADATA_KEY_TITLE,
                    st.novelTitle.ifBlank { getString(R.string.app_name) },
                )
                .putString(
                    MediaMetadataCompat.METADATA_KEY_ARTIST,
                    st.chapterTitle.ifBlank { getString(R.string.tts_title) },
                )
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, -1L)
                .build()
        )
    }

    private fun buildNotification(): Notification {
        val st = _state.value
        val openApp = PendingIntent.getActivity(
            this,
            900,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val rewindPending = serviceActionPendingIntent(901, ACTION_PREV_SENTENCE)
        val stopPending = serviceActionPendingIntent(902, ACTION_STOP)
        val playPausePending = serviceActionPendingIntent(903, ACTION_PLAY_PAUSE)
        val forwardPending = serviceActionPendingIntent(904, ACTION_NEXT_SENTENCE)

        val playPauseIcon = if (st.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val playPauseLabel = getString(if (st.isPlaying) R.string.tts_pause else R.string.tts_play)

        return NotificationCompat.Builder(this, DownloadNotifications.CHANNEL_TTS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(st.novelTitle.ifBlank { getString(R.string.app_name) })
            .setContentText(st.chapterTitle.ifBlank { getString(R.string.tts_title) })
            .setContentIntent(openApp)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(st.isPlaying)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(
                android.R.drawable.ic_media_rew,
                getString(R.string.tts_prev_sentence),
                rewindPending,
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.tts_stop),
                stopPending,
            )
            .addAction(playPauseIcon, playPauseLabel, playPausePending)
            .addAction(
                android.R.drawable.ic_media_ff,
                getString(R.string.tts_next_sentence),
                forwardPending,
            )
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession?.sessionToken)
                    .setShowActionsInCompactView(0, 2, 3)
                    .setShowCancelButton(true)
                    .setCancelButtonIntent(stopPending)
            )
            .build()
    }

    private fun serviceActionPendingIntent(requestCode: Int, action: String): PendingIntent =
        PendingIntent.getService(
            this,
            requestCode,
            Intent(this, TtsService::class.java).apply { this.action = action },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun promoteForeground() {
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            DownloadNotifications.TTS_NOTIFICATION_ID,
            buildNotification(),
            fgType,
        )
    }

    private fun refreshNotification() {
        if (!_state.value.isActive) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(DownloadNotifications.TTS_NOTIFICATION_ID, buildNotification())
    }

    override fun onDestroy() {
        activeInstance = null
        sleepTimerJob?.cancel()
        prefetchJob?.cancel()
        prefetchedNextChapter = null
        unregisterNoisyReceiver()
        abandonAudioFocus()
        releaseWakeLock()
        tts?.setOnUtteranceProgressListener(null)
        tts?.stop()
        tts?.shutdown()
        tts = null
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val PREFETCH_LOOKAHEAD_SENTENCES = 3

        private const val ACTION_PLAY_PAUSE = "app.ranobesdl.tts.PLAY_PAUSE"
        private const val ACTION_NEXT_CHAPTER = "app.ranobesdl.tts.NEXT_CHAPTER"
        private const val ACTION_PREV_CHAPTER = "app.ranobesdl.tts.PREV_CHAPTER"
        private const val ACTION_NEXT_SENTENCE = "app.ranobesdl.tts.NEXT_SENTENCE"
        private const val ACTION_PREV_SENTENCE = "app.ranobesdl.tts.PREV_SENTENCE"
        private const val ACTION_STOP = "app.ranobesdl.tts.STOP"

        private val _state = MutableStateFlow(TtsPlaybackState())
        val state: StateFlow<TtsPlaybackState> = _state.asStateFlow()

        @Volatile
        var activeInstance: TtsService? = null
            private set

        private fun buildUtteranceId(gen: Long, index: Int): String = "g${gen}_s${index}"

        private fun parseUtteranceId(id: String?): Pair<Long, Int>? {
            if (id.isNullOrBlank() || !id.startsWith("g")) return null
            val parts = id.substring(1).split("_s")
            if (parts.size != 2) return null
            val gen = parts[0].toLongOrNull() ?: return null
            val idx = parts[1].toIntOrNull() ?: return null
            return gen to idx
        }

        fun startAndPlay(
            context: Context,
            novelId: Long?,
            novelTitle: String,
            chapterUrl: String,
            chapterNumber: Int,
            chapterTitle: String,
            blocks: List<ReaderBlock>,
            startBlockIndex: Int,
            prevUrl: String? = null,
            nextUrl: String? = null,
        ) {
            val running = activeInstance
            if (running != null) {
                running.startChapter(
                    novelId = novelId,
                    novelTitle = novelTitle,
                    chapterUrl = chapterUrl,
                    chapterNumber = chapterNumber,
                    chapterTitle = chapterTitle,
                    blocks = blocks,
                    startBlockIndex = startBlockIndex,
                    prevUrl = prevUrl,
                    nextUrl = nextUrl,
                )
            } else {
                pendingStart = PendingStartPayload(
                    novelId = novelId,
                    novelTitle = novelTitle,
                    chapterUrl = chapterUrl,
                    chapterNumber = chapterNumber,
                    chapterTitle = chapterTitle,
                    blocks = blocks,
                    startBlockIndex = startBlockIndex,
                    prevUrl = prevUrl,
                    nextUrl = nextUrl,
                )
                ContextCompat.startForegroundService(context, Intent(context, TtsService::class.java))
            }
        }

        private data class PendingStartPayload(
            val novelId: Long?,
            val novelTitle: String,
            val chapterUrl: String,
            val chapterNumber: Int,
            val chapterTitle: String,
            val blocks: List<ReaderBlock>,
            val startBlockIndex: Int,
            val prevUrl: String?,
            val nextUrl: String?,
        )

        @Volatile
        private var pendingStart: PendingStartPayload? = null
    }
}
