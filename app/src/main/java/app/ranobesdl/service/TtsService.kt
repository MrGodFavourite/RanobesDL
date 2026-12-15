package app.ranobesdl.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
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
import app.ranobesdl.core.tts.TtsTextChunker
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
    val totalParagraphs: Int = 0,
    val speed: Float = 1.0f,
    val pitch: Float = 1.0f,
    val selectedVoiceName: String? = null,
    val selectedLanguageTag: String? = null,
    val availableVoices: List<TtsVoiceOption> = emptyList(),
    val sleepMode: TtsSleepMode = TtsSleepMode.OFF,
    val sleepRemainingMinutes: Int? = null,
    val autoContinue: Boolean = true,
    val googleTtsInstalled: Boolean = true,
    val voiceDataMissing: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Foreground `mediaPlayback` service powering Text-to-Speech:
 * - Prefers Google Speech Services (`com.google.android.tts`) with automatic fallback
 * - Splits long paragraphs under `TextToSpeech.getMaxSpeechInputLength()`
 * - Integrates `MediaSessionCompat` + `MediaStyle` for notification, lock screen & headset buttons
 * - Handles `AudioManager` focus (pauses on calls/transient loss, resumes when focus returns)
 * - Supports sleep timer, screen-off playback (WakeLock), and auto-continue to the next chapter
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

    private var paragraphs: List<ReaderBlock.Paragraph> = emptyList()
    private var currentParagraphCursor: Int = 0
    private var currentChunks: List<String> = emptyList()
    private var currentChunkCursor: Int = 0
    private var nextChapterUrl: String? = null
    private var pausedByAudioFocus: Boolean = false

    private var sleepTimerJob: Job? = null
    private var sleepEndTimeMs: Long = 0L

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
                nextUrl = pending.nextUrl,
            )
        }
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> togglePlayPause()
            ACTION_NEXT -> nextParagraph()
            ACTION_PREV -> previousParagraph()
            ACTION_STOP -> stopPlayback()
        }
        return START_NOT_STICKY
    }

    private fun setupMediaSession() {
        mediaSession = MediaSessionCompat(this, "RanobesDLTtsSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = resumePlayback()
                override fun onPause() = pausePlayback()
                override fun onSkipToNext() = nextParagraph()
                override fun onSkipToPrevious() = previousParagraph()
                override fun onStop() = stopPlayback()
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
                // Retry with system default engine if Google TTS failed to bind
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
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) {
                serviceScope.launch { onChunkFinished() }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                serviceScope.launch { onChunkFinished() }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                serviceScope.launch { onChunkFinished() }
            }
        })

        serviceScope.launch {
            val settings = container.settingsRepository.current()
            val voices = loadVoiceOptions(engine)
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
                    autoContinue = settings.ttsAutoContinue,
                    voiceDataMissing = missingData,
                    errorMessage = null,
                )
            }
            // If playback was queued before engine finished initializing, start now
            if (_state.value.isPlaying && paragraphs.isNotEmpty()) {
                speakCurrentParagraph()
            }
        }
    }

    private fun loadVoiceOptions(engine: TextToSpeech): List<TtsVoiceOption> {
        val rawVoices: Set<Voice> = runCatching { engine.voices }.getOrNull().orEmpty()
        return rawVoices
            .filter { !it.isNetworkConnectionRequired || it.locale != null }
            .sortedWith(compareBy<Voice>({ it.locale.displayLanguage }, { it.isNetworkConnectionRequired }, { it.name }))
            .map { v ->
                val tag = v.locale.toLanguageTag()
                val label = "${v.locale.displayName} (${v.name.substringAfterLast('-')})"
                TtsVoiceOption(
                    name = v.name,
                    localeTag = tag,
                    displayLabel = label,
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
        nextUrl: String?,
    ) {
        paragraphs = blocks.filterIsInstance<ReaderBlock.Paragraph>()
        if (paragraphs.isEmpty()) return

        nextChapterUrl = nextUrl
        val targetIdx = paragraphs.indexOfFirst { it.index >= startBlockIndex }.takeIf { it >= 0 } ?: 0
        currentParagraphCursor = targetIdx
        currentChunks = emptyList()
        currentChunkCursor = 0
        pausedByAudioFocus = false

        _state.update {
            it.copy(
                isActive = true,
                isPlaying = true,
                novelId = novelId,
                novelTitle = novelTitle,
                chapterUrl = chapterUrl,
                chapterNumber = chapterNumber,
                chapterTitle = chapterTitle,
                currentBlockIndex = paragraphs[currentParagraphCursor].index,
                totalParagraphs = paragraphs.size,
                errorMessage = null,
            )
        }

        if (requestAudioFocus()) {
            acquireWakeLock()
            promoteForeground()
            updateMediaSessionState(isPlaying = true)
            if (ttsInitialized) {
                speakCurrentParagraph()
            }
        }
    }

    fun togglePlayPause() {
        if (_state.value.isPlaying) pausePlayback() else resumePlayback()
    }

    fun pausePlayback() {
        tts?.stop()
        releaseWakeLock()
        _state.update { it.copy(isPlaying = false) }
        updateMediaSessionState(isPlaying = false)
        refreshNotification()
    }

    fun resumePlayback() {
        if (paragraphs.isEmpty()) return
        if (!requestAudioFocus()) return
        acquireWakeLock()
        _state.update { it.copy(isActive = true, isPlaying = true) }
        promoteForeground()
        updateMediaSessionState(isPlaying = true)
        if (ttsInitialized) {
            speakCurrentParagraph()
        }
    }

    fun nextParagraph() {
        if (paragraphs.isEmpty()) return
        if (currentParagraphCursor < paragraphs.lastIndex) {
            currentParagraphCursor++
            currentChunks = emptyList()
            currentChunkCursor = 0
            updateCurrentBlockAndPersist()
            if (_state.value.isPlaying) speakCurrentParagraph()
        } else {
            handleEndOfChapter()
        }
    }

    fun previousParagraph() {
        if (paragraphs.isEmpty()) return
        if (currentParagraphCursor > 0) {
            currentParagraphCursor--
            currentChunks = emptyList()
            currentChunkCursor = 0
            updateCurrentBlockAndPersist()
            if (_state.value.isPlaying) speakCurrentParagraph()
        } else if (_state.value.isPlaying) {
            currentChunkCursor = 0
            speakCurrentParagraph()
        }
    }

    fun jumpToBlock(blockIndex: Int) {
        val idx = paragraphs.indexOfFirst { it.index >= blockIndex }.takeIf { it >= 0 } ?: return
        currentParagraphCursor = idx
        currentChunks = emptyList()
        currentChunkCursor = 0
        updateCurrentBlockAndPersist()
        if (_state.value.isPlaying) speakCurrentParagraph()
    }

    fun updateSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 4.0f)
        tts?.setSpeechRate(clamped)
        _state.update { it.copy(speed = clamped) }
        serviceScope.launch { container.settingsRepository.setTtsSpeed(clamped) }
        if (_state.value.isPlaying) speakCurrentParagraph()
    }

    fun updatePitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.5f, 2.0f)
        tts?.setPitch(clamped)
        _state.update { it.copy(pitch = clamped) }
        serviceScope.launch { container.settingsRepository.setTtsPitch(clamped) }
        if (_state.value.isPlaying) speakCurrentParagraph()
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
        if (_state.value.isPlaying) speakCurrentParagraph()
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

        sleepEndTimeMs = System.currentTimeMillis() + mins * 60_000L
        sleepTimerJob = serviceScope.launch {
            while (isActive) {
                val leftMs = sleepEndTimeMs - System.currentTimeMillis()
                if (leftMs <= 0L) {
                    _state.update { it.copy(sleepMode = TtsSleepMode.OFF, sleepRemainingMinutes = null) }
                    pausePlayback()
                    break
                }
                val leftMins = ((leftMs + 59_999L) / 60_000L).toInt()
                _state.update { it.copy(sleepRemainingMinutes = leftMins) }
                delay(15_000L)
            }
        }
    }

    fun stopPlayback() {
        sleepTimerJob?.cancel()
        tts?.stop()
        abandonAudioFocus()
        releaseWakeLock()
        _state.update {
            it.copy(
                isActive = false,
                isPlaying = false,
                currentBlockIndex = -1,
                sleepMode = TtsSleepMode.OFF,
                sleepRemainingMinutes = null,
            )
        }
        updateMediaSessionState(isPlaying = false)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun speakCurrentParagraph() {
        val engine = tts ?: return
        if (!ttsInitialized || currentParagraphCursor !in paragraphs.indices) return

        val para = paragraphs[currentParagraphCursor]
        val maxLen = runCatching { TextToSpeech.getMaxSpeechInputLength() }.getOrDefault(3500)
            .coerceAtMost(3500)
        currentChunks = TtsTextChunker.split(para.plainText, maxLength = maxLen)
        currentChunkCursor = 0
        updateCurrentBlockAndPersist()
        speakCurrentChunk(engine)
    }

    private fun speakCurrentChunk(engine: TextToSpeech) {
        if (!_state.value.isPlaying) return
        val chunk = currentChunks.getOrNull(currentChunkCursor)
        if (chunk == null) {
            onParagraphCompleted()
            return
        }
        val utteranceId = "p${currentParagraphCursor}_c${currentChunkCursor}_${System.nanoTime()}"
        engine.speak(chunk, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    private fun onChunkFinished() {
        if (!_state.value.isPlaying) return
        currentChunkCursor++
        val engine = tts ?: return
        if (currentChunkCursor < currentChunks.size) {
            speakCurrentChunk(engine)
        } else {
            onParagraphCompleted()
        }
    }

    private fun onParagraphCompleted() {
        if (!_state.value.isPlaying) return
        if (currentParagraphCursor < paragraphs.lastIndex) {
            currentParagraphCursor++
            speakCurrentParagraph()
        } else {
            handleEndOfChapter()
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
        serviceScope.launch {
            try {
                val loaded = container.readerRepository.loadChapter(
                    novelId = st.novelId,
                    chapterUrl = nextUrl,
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
                    nextUrl = loaded.nextChapterUrl,
                )
            } catch (e: Exception) {
                _state.update { it.copy(errorMessage = e.message) }
                pausePlayback()
            }
        }
    }

    private fun updateCurrentBlockAndPersist() {
        val para = paragraphs.getOrNull(currentParagraphCursor) ?: return
        val st = _state.value
        _state.update { it.copy(currentBlockIndex = para.index) }
        refreshNotification()
        val novelId = st.novelId
        if (novelId != null && st.chapterUrl.isNotBlank()) {
            serviceScope.launch(Dispatchers.IO) {
                container.readerRepository.saveTtsPosition(
                    novelId = novelId,
                    chapterUrl = st.chapterUrl,
                    chapterNumber = st.chapterNumber,
                    paragraphIndex = para.index,
                )
            }
        }
    }

    private fun requestAudioFocus(): Boolean {
        val am = audioManager ?: return true
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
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
            wakeLock?.acquire(4 * 60 * 60 * 1000L) // 4h safety cap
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
                    PlaybackStateCompat.ACTION_STOP
            )
            .setState(
                if (isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN,
                st.speed,
            )
            .build()
        mediaSession?.setPlaybackState(playbackState)
        mediaSession?.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, st.chapterTitle.ifBlank { getString(R.string.app_name) })
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, st.novelTitle.ifBlank { getString(R.string.app_name) })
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

        val prevPending = serviceActionPendingIntent(901, ACTION_PREV)
        val playPausePending = serviceActionPendingIntent(902, ACTION_PLAY_PAUSE)
        val nextPending = serviceActionPendingIntent(903, ACTION_NEXT)
        val stopPending = serviceActionPendingIntent(904, ACTION_STOP)

        val playPauseIcon = if (st.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val playPauseLabel = getString(if (st.isPlaying) R.string.tts_pause else R.string.tts_play)

        return NotificationCompat.Builder(this, DownloadNotifications.CHANNEL_TTS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(st.chapterTitle.ifBlank { st.novelTitle.ifBlank { getString(R.string.app_name) } })
            .setContentText(st.novelTitle)
            .setContentIntent(openApp)
            .setOngoing(st.isPlaying)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, getString(R.string.tts_prev_paragraph), prevPending)
            .addAction(playPauseIcon, playPauseLabel, playPausePending)
            .addAction(android.R.drawable.ic_media_next, getString(R.string.tts_next_paragraph), nextPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.tts_stop), stopPending)
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession?.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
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
        abandonAudioFocus()
        releaseWakeLock()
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
        private const val ACTION_PLAY_PAUSE = "app.ranobesdl.tts.PLAY_PAUSE"
        private const val ACTION_NEXT = "app.ranobesdl.tts.NEXT"
        private const val ACTION_PREV = "app.ranobesdl.tts.PREV"
        private const val ACTION_STOP = "app.ranobesdl.tts.STOP"

        private val _state = MutableStateFlow(TtsPlaybackState())
        val state: StateFlow<TtsPlaybackState> = _state.asStateFlow()

        @Volatile
        var activeInstance: TtsService? = null
            private set

        fun startAndPlay(
            context: Context,
            novelId: Long?,
            novelTitle: String,
            chapterUrl: String,
            chapterNumber: Int,
            chapterTitle: String,
            blocks: List<ReaderBlock>,
            startBlockIndex: Int,
            nextUrl: String?,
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
            val nextUrl: String?,
        )

        @Volatile
        private var pendingStart: PendingStartPayload? = null
    }

}
