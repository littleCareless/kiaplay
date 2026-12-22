package com.shilapi.xcertplay

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.core.graphics.drawable.toBitmap
import com.shilapi.xcertplay.airplay.CarPlayMediaButton
import com.shilapi.xcertplay.compat.AudioFocusRequestCompat
import com.shilapi.xcertplay.host.R
import com.shilapi.xcertplay.hud.CarBluetoothSuspend
import com.shilapi.xcertplay.hud.OutputSettings
import com.shilapi.xcertplay.media.CarPlayNowPlaying
import com.shilapi.xcertplay.orchestration.CarPlayController
import java.util.concurrent.Executors
import java.util.concurrent.Executor
import kotlin.math.roundToInt

/**
 * Steering-wheel and other hardware media buttons for CarPlay.
 *
 * Android delivers media keys to a media session; some head units pick the session of the
 * audio-focus owner. DiPlay normally holds focus and an active session until the CarPlay session
 * ends, but focus can be disabled on head units that otherwise route physical volume buttons to
 * DiPlay. Keys go to the iPhone as CarPlay media HID presses ([CarPlayMediaButton]).
 */
internal object CarPlayMediaKeys {
    private const val TAG = "DiPlay-MediaKeys"
    private const val ACTIONS = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
        PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS

    private val mainHandler = Handler(Looper.getMainLooper())
    private val artworkQueue = NowPlayingArtworkQueue(
        worker = Executors.newSingleThreadExecutor { task ->
            Thread(task, "diplay-now-playing-artwork").apply { isDaemon = true }
        },
        main = Executor { mainHandler.post(it) },
        decode = ::decodeArtworkForCard,
        publish = ::onArtworkDecoded,
        discard = { it.bitmap.recycle() },
    )
    private var artworkOwner: Any? = null
    private val decodedArtworkIds = LinkedHashMap<Int, Int?>()
    private var initialAlbumRecovery = InitialAlbumRecovery()
    private var initialAlbumRetry: Runnable? = null
    private var controller: CarPlayController? = null
    private var session: MediaSession? = null
    private var focusRequest: AudioFocusRequestCompat? = null
    private var focusOwner: Any? = null
    private var focusEventRevision = 0L
    private var focusHeld = false
    /** Some car firmware never sends a gain callback after the phone call ends. */
    private var transientFocusInterrupted = false
    private var appContext: Context? = null
    private var mediaAudioActive = false
    /** "CarPlay audio over the car's Bluetooth" was on when the controller attached. */
    private var carBluetoothAudio = false
    /** The session only shows what is playing: no audio focus, no transport actions, keys only logged. */
    private var displayOnly = false
    /** Display-only was allowed at attach: its own switch on, and no higher-priority Bluetooth mode. */
    private var displayOnlyAllowed = false
    /** The attached session's diagnostic log. */
    private var report: (String) -> Unit = {}
    /** Asks the car's own Bluetooth player for audio focus (#1450); made on first use, replaced in tests. */
    internal var carBluetoothPlayerFocus: CarBluetoothPlayerFocus? = null
    private var nowPlaying = CarPlayNowPlaying()
    private var elapsedUpdatedAt = 0L
    private var artwork: Bitmap? = null
    private val artworkCache = LinkedHashMap<Int, Bitmap?>()
    private var placeholder: Bitmap? = null

    /** [report] writes a line to the session's diagnostic report. */
    @Synchronized
    fun attach(context: Context, next: CarPlayController, report: (String) -> Unit = {}) {
        if (controller !== next) {
            releaseLocked()
            artworkOwner = artworkQueue.newSession()
        }
        appContext = context.applicationContext
        controller = next
        this.report = report
        // Read once per connection, as the session's audio setup reads it.
        carBluetoothAudio = AirPlayPersistence.loadCarBluetoothAudio(context.applicationContext)
        displayOnlyAllowed = displayOnlyAllowed(
            carBluetoothAudio = carBluetoothAudio,
            displayOnlyEnabled = AirPlayPersistence.loadCarBluetoothDisplayOnly(context.applicationContext),
            btSuspendDuringCarplay = AirPlayPersistence.loadBtSuspendDuringCarplay(context.applicationContext),
            phoneAudioRoute = OutputSettings.phoneAudioRoute(context.applicationContext),
        )
        if (carBluetoothAudio && AirPlayPersistence.loadCarBluetoothDisplayOnly(context.applicationContext) &&
            !displayOnlyAllowed
        ) {
            // Bluetooth pause / car phone audio take priority: the car Bluetooth link they manage
            // must not compete with a display-only session claiming to show its playback.
            Log.i(TAG, "display-only session held off: Bluetooth pause or car phone audio takes priority")
            WheelKeyLog.note("display-only session held off: Bluetooth pause or car phone audio takes priority")
        }
        GeelyWheelKeys.start(context)
        HumaxWheelKeys.start(context, next)
        next.playbackListener = { playing ->
            onIphonePlaying(next, playing)
        }
        next.nowPlayingListener = { _ -> onNowPlayingChanged(next) }
        next.artworkListener = { id, bytes -> onArtworkChanged(next, id, bytes) }
        val retained = next.nowPlayingSnapshot()
        onNowPlayingChanged(next)
        next.matchingArtworkSnapshot(retained.artworkTransferId)?.let { onArtworkChanged(next, it.id, it.bytes) }
    }

    /** Ends key handling for [expected]; a newer controller's state is left alone. */
    @Synchronized
    fun detach(expected: CarPlayController?) {
        if (expected == null || controller !== expected) return
        expected.playbackListener = null
        expected.nowPlayingListener = null
        expected.artworkListener = null
        HumaxWheelKeys.stop(expected)
        controller = null
        GeelyWheelKeys.stop()
        releaseLocked()
    }

    /** Called when CarPlay music starts or stops; may run on any thread. */
    fun onMediaAudioChanged(active: Boolean) {
        HumaxWheelKeys.mediaChanged(active)
        mainHandler.post { synchronized(this) { updateLocked(active) } }
    }

    /** The iPhone started or stopped playing; may run on any thread. */
    private fun onIphonePlaying(expected: CarPlayController, playing: Boolean) {
        if (playing) mainHandler.post {
            val askPlayer = synchronized(this) {
                if (controller !== expected) return@synchronized null
                regainFocusLocked(onIphonePlaybackResume = true)
                carBluetoothPlayerRequestLocked()
            }
            askPlayer?.invoke("iphone-playing")
        }
    }

    /**
     * The CarPlay screen is shown again (the host's onStart); main thread. With car Bluetooth audio the iPhone plays
     * on while another car app, such as the radio, keeps the sound (#1450), so coming back asks for it again.
     */
    fun onCarPlayScreenShown() {
        val askPlayer = synchronized(this) { if (nowPlaying.playing) carBluetoothPlayerRequestLocked() else null }
        askPlayer?.invoke("screen-back")
    }

    /**
     * How to ask the car's own Bluetooth player to take audio focus back, or null when KiaPlay must not: only with
     * "CarPlay audio over the car's Bluetooth", where KiaPlay plays nothing and holds no focus itself, and with
     * "Bring back the car's Bluetooth music (experimental)" on, read at each use.
     * The returned request runs outside the monitor.
     */
    private fun carBluetoothPlayerRequestLocked(): ((String) -> Unit)? {
        val context = appContext ?: return null
        if (controller == null || !carBluetoothAudio || !CarBluetoothMusicFocusSettings.load(context)) return null
        val player = carBluetoothPlayerFocus ?: CarBluetoothPlayerFocus.android(context).also { carBluetoothPlayerFocus = it }
        val sessionReport = report
        return { reason ->
            player.ask(reason) { line ->
                Log.i(TAG, line)
                sessionReport(line)
            }
        }
    }

    /** Publishes the iPhone's retained metadata through Android's system media session. */
    private fun onNowPlayingChanged(expected: CarPlayController) {
        mainHandler.post {
            synchronized(this) {
                if (controller !== expected) return@synchronized
                // Resolve retained state at delivery: a queued callback cannot roll a replay back.
                val update = expected.nowPlayingSnapshot()
                val previousArtwork = artwork
                if (albumTrackChanged(nowPlaying, update)) {
                    val previousId = nowPlaying.artworkTransferId
                    if (previousId != null) {
                        decodedArtworkIds.remove(previousId)
                        if (previousId != update.artworkTransferId) artworkCache.remove(previousId)
                    }
                    if (previousId == update.artworkTransferId) {
                        // Metadata can arrive after its artwork. Keep the connection's decode token;
                        // cancelling it here loses a valid in-flight cover for a reused reference.
                        initialAlbumRecovery = InitialAlbumRecovery()
                    }

                    artwork = nextArtwork(update.artworkTransferId, artworkCache, artwork)
                }
                if (nowPlaying.elapsedMillis != update.elapsedMillis) elapsedUpdatedAt = SystemClock.elapsedRealtime()
                val metadataChanged = metadataChanged(nowPlaying, update) || artwork !== previousArtwork
                nowPlaying = update
                ensureDisplayOnlyLocked()
                if (metadataChanged) ClusterMusicState.publish(update, artwork)
                updateInitialAlbumRecovery(expected)
                // The iPhone repeats NowPlayingUpdate about twice a second for the position alone.
                // Republishing the metadata each time sent a copy of the artwork through system_server

                // minutes. The position goes in the playback state.
                if (metadataChanged) session?.setMetadata(androidMetadata(update, shownArtworkLocked()))
                publishPlaybackStateLocked()
            }
        }
    }

    @Synchronized
    private fun onArtworkChanged(expected: CarPlayController, id: Int, bytes: ByteArray) {
        if (controller !== expected) return
        artworkOwner?.let { artworkQueue.submit(it, id, bytes) }
    }

    @Synchronized
    private fun onArtworkDecoded(expected: Any, id: Int, result: DecodedArtwork?) {
        val decoded = result?.bitmap
        if (artworkOwner !== expected) {
            decoded?.recycle()
            return
        }
        // Empty/corrupt transfers are not a request to clear a valid cover. Session teardown
        // clears the image explicitly. Keep recovery eligible when decoding has failed.
        if (decoded == null) {
            Log.i(TAG, "artwork decode failed reference=$id; retaining cover")
            controller?.let(::updateInitialAlbumRecovery)
            return
        }
        artworkCache.remove(id)
        artworkCache[id] = decoded
        decodedArtworkIds.remove(id)
        decodedArtworkIds[id] = null
        while (decodedArtworkIds.size > MAX_CACHED_ARTWORK) decodedArtworkIds.remove(decodedArtworkIds.keys.first())
        while (artworkCache.size > MAX_CACHED_ARTWORK) artworkCache.remove(artworkCache.keys.first())
        if (nowPlaying.artworkTransferId == id) {
            artwork = decoded
            ClusterMusicState.publish(nowPlaying, artwork)
            controller?.let(::updateInitialAlbumRecovery)
            session?.setMetadata(androidMetadata(nowPlaying, shownArtworkLocked()))
        }
    }

    private fun hasDecodedCurrentArtwork(): Boolean =
        nowPlaying.artworkTransferId?.let { decodedArtworkIds.containsKey(it) } == true

    private fun albumRecoveryEnabled(): Boolean = appContext?.let(ClusterMusicSettings::enabled) == true

    private fun logAlbumRecoveryEvents(recovery: InitialAlbumRecovery) {
        recovery.takeEvents().forEach { Log.i(TAG, "album recovery=$it") }
        if (!recovery.timerPending) {
            initialAlbumRetry?.let(mainHandler::removeCallbacks)
            initialAlbumRetry = null
        }
    }

    private fun updateInitialAlbumRecovery(expected: CarPlayController) {
        val recovery = initialAlbumRecovery
        val schedule = recovery.observe(nowPlaying, hasDecodedCurrentArtwork(), ::albumRecoveryEnabled)
        logAlbumRecoveryEvents(recovery)
        if (!schedule) return
        initialAlbumRetry?.let(mainHandler::removeCallbacks)
        initialAlbumRetry = null
        val token = recovery.pendingToken
        Log.i(TAG, "album recovery=scheduled reference=${nowPlaying.artworkTransferId}")
        val retry = Runnable {
            synchronized(this) {
                if (controller !== expected || initialAlbumRecovery !== recovery) return@Runnable
                val begin = recovery.beginRequest(token, nowPlaying, hasDecodedCurrentArtwork(), ::albumRecoveryEnabled)
                logAlbumRecoveryEvents(recovery)
                if (!begin) return@Runnable
                artworkQueue.execute(Runnable { expected.refreshInitialNowPlaying(
                    stillNeeded = {
                        synchronized(this) {
                            val needed = controller === expected && initialAlbumRecovery === recovery &&
                                recovery.stillNeeded(token, nowPlaying, hasDecodedCurrentArtwork(), ::albumRecoveryEnabled)
                            if (initialAlbumRecovery === recovery) logAlbumRecoveryEvents(recovery)
                            needed
                        }
                    },
                    beforeSend = {
                        synchronized(this) {
                            val claimed = controller === expected && initialAlbumRecovery === recovery &&
                                recovery.claimSend(token, nowPlaying, hasDecodedCurrentArtwork(), ::albumRecoveryEnabled)
                            if (initialAlbumRecovery === recovery) logAlbumRecoveryEvents(recovery)
                            if (claimed) Log.i(TAG, "album recovery=requested reference=${nowPlaying.artworkTransferId}")
                            claimed
                        }
                    },
                    onFinished = { result ->
                        synchronized(this) {
                            if (controller === expected && initialAlbumRecovery === recovery) {
                                recovery.finished(token)
                                val state = when (result) {
                                    CarPlayController.InitialAlbumRefreshResult.SENT -> "sent"
                                    CarPlayController.InitialAlbumRefreshResult.FAILED -> "failed"
                                    else -> "skipped reason=${result.name.lowercase()}"
                                }
                                Log.i(TAG, "album recovery=$state")
                                logAlbumRecoveryEvents(recovery)
                            }
                        }
                    },
                ) })
            }
        }
        initialAlbumRetry = retry
        mainHandler.postDelayed(retry, 2000)
    }

    // Another car app (its own Spotify, the radio) took audio focus and with it the steering-wheel
    // keys. When CarPlay starts playing again it becomes the car's media source again, as any player
    // would; only the start counts, so a car source picked while the iPhone plays on is not undone.
    private fun regainFocusLocked() = regainFocusLocked(onIphonePlaybackResume = false)

    private fun regainFocusLocked(onIphonePlaybackResume: Boolean) {
        val request = focusRequest ?: return
        // Do not compete with an ongoing call. Only a fresh iPhone play transition may
        // retry a transient loss for which the head unit never sent AUDIOFOCUS_GAIN.
        if (transientFocusInterrupted && !onIphonePlaybackResume) return
        if (focusHeld && !transientFocusInterrupted) return
        val audio = appContext?.getSystemService(AudioManager::class.java) ?: return
        focusHeld = request.request(audio) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (focusHeld) {
            transientFocusInterrupted = false
            forwardGrantedFocusLocked()
        }
        Log.i(TAG, "audio focus regained=$focusHeld")
    }

    private fun updateLocked(active: Boolean) {
        val context = appContext ?: return
        if (controller == null) return
        mediaAudioActive = active
        // Media audio after all: the full session, with focus and keys, takes over.
        if (active && displayOnly) dropSessionLocked()
        if (active && session == null) start(context) else if (active) regainFocusLocked()
        publishPlaybackStateLocked()
    }

    /**
     * With "CarPlay audio over the car's Bluetooth" the iPhone opens no media audio stream, so [start]
     * never runs and other apps saw no session at all, while KiaPlay still received the title and the
     * cover (upstream DiPlay PR #1291, #1257). Behind its own switch (off by default, not verified on
     * K5/HUMAX), this session only shows what is playing, from the first title on: it requests no
     * audio focus and lists no transport actions, and its callback only logs what arrives, so play,
     * pause and skip stay with the car's own Bluetooth (AVRCP) session. Kia steering-wheel and
     * cluster handling is untouched: HumaxWheelKeys already leaves media/call keys to the car in
     * native-Bluetooth mode, and ClusterMusicState keeps its single publish path above.
     */
    private fun ensureDisplayOnlyLocked() {
        val context = appContext ?: return
        if (displayOnly && CarBluetoothSuspend.isSuspendedByUs(context)) {
            // Bluetooth pause started after attach and takes priority over showing its playback.
            dropSessionLocked()
            displayOnlyAllowed = false
            Log.i(TAG, "display-only session dropped: car Bluetooth paused by KiaPlay")
            WheelKeyLog.note("display-only session dropped: car Bluetooth paused by KiaPlay")
            return
        }
        if (!displayOnlyAllowed || session != null || nowPlaying.title.isNullOrBlank()) return
        if (CarBluetoothSuspend.isSuspendedByUs(context)) return
        displayOnly = true
        session = MediaSession(context, "KiaPlay CarPlay").apply {
            setCallback(displayOnlyCallback, mainHandler)
            setMetadata(androidMetadata(nowPlaying, shownArtworkLocked()))
            isActive = true
        }
        Log.i(TAG, "display-only session active (car Bluetooth audio)")
        WheelKeyLog.note("display-only session active (car Bluetooth audio)")
    }

    private fun dropSessionLocked() {
        session?.let {
            it.isActive = false
            it.release()
        }
        session = null
        displayOnly = false
    }

    /**
     * Whether the display-only session may publish. It needs both car-Bluetooth audio and its own
     * switch, and it yields to the two modes that take the car Bluetooth link over: "Pause car
     * Bluetooth during CarPlay" (CarBluetoothSuspend turns the radio off, so there is no car
     * Bluetooth playback to show) and "Car phone audio for CarPlay calls" (the Telecom phone-audio
     * state owns call routing; a now-playing session must not sit beside it claiming playback).
     */
    internal fun displayOnlyAllowed(
        carBluetoothAudio: Boolean,
        displayOnlyEnabled: Boolean,
        btSuspendDuringCarplay: Boolean,
        phoneAudioRoute: Boolean,
    ): Boolean = carBluetoothAudio && displayOnlyEnabled && !btSuspendDuringCarplay && !phoneAudioRoute

    private fun start(context: Context) {
        val expectedController = controller ?: return
        val focusDisabled = AirPlayPersistence.loadDisableMediaKeyAudioFocus(context)
        transientFocusInterrupted = false
        val granted = if (focusDisabled) {
            // Some OEMs route physical volume buttons to the focus owner. Keep an active
            // MediaSession without permanent focus so those buttons remain vehicle-owned.
            focusOwner = null
            focusRequest = null
            focusHeld = false
            false
        } else {
            val owner = Any().also { focusOwner = it }
            focusEventRevision = 0L
            val audio = context.getSystemService(AudioManager::class.java)
            val request = AudioFocusRequestCompat(
                AudioManager.AUDIOFOCUS_GAIN,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
                { change -> onFocusChanged(expectedController, owner, change) },
                mainHandler,
            )
            focusRequest = request
            (audio?.let(request::request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED).also {
                focusHeld = it
                if (it) forwardGrantedFocusLocked()
            }
        }
        session = MediaSession(context, "KiaPlay CarPlay").apply {
            setCallback(callback, mainHandler)
            setMetadata(androidMetadata(nowPlaying, shownArtworkLocked()))
            isActive = true
        }
        Log.i(TAG, "media keys active focusDisabled=$focusDisabled focusGranted=$granted")
        WheelKeyLog.note("media keys active focusDisabled=$focusDisabled focusGranted=$granted")
    }

    private fun forwardGrantedFocusLocked() {
        val expectedController = controller ?: return
        val owner = focusOwner ?: return
        val revision = focusEventRevision
        // Immediate grants do not promise a later focus callback. Defer dispatch until the caller
        // releases the media-key monitor. A newer real focus event invalidates this observation,
        // as do a controller or request replacement while the queued work waits.
        mainHandler.post { onFocusChanged(expectedController, owner, AudioManager.AUDIOFOCUS_GAIN, revision) }
    }

    private fun onFocusChanged(expectedController: CarPlayController, owner: Any, change: Int,
        grantedRevision: Long? = null) {
        val current = synchronized(this) {
            if (controller !== expectedController || focusOwner !== owner ||
                (grantedRevision != null && grantedRevision != focusEventRevision)) false
            else {
                focusEventRevision += 1
                // Only permanent loss moves media keys elsewhere; transient losses come back.
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> {
                        focusHeld = false
                        transientFocusInterrupted = false
                    }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> transientFocusInterrupted = true
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        focusHeld = true
                        transientFocusInterrupted = false
                    }
                }
                true
            }
        }
        if (!current) return
        HumaxWheelKeys.focusChanged(change)
        Log.i(TAG, "audio focus change=$change")
        WheelKeyLog.note("media keys audio focus change=$change")
        // Resolve the matching sink and invoke it outside the media-key monitor. An abandoned
        // request must never mute a newer controller, and these owners must not nest locks.
        val background = CarPlayBackgroundSession.snapshot()
        if (background?.controller === expectedController) background.sink.onMediaAudioFocusChanged(change)
    }

    private fun releaseLocked() {
        focusOwner = null
        report = {}
        artworkOwner = null
        initialAlbumRetry?.let(mainHandler::removeCallbacks)
        initialAlbumRetry = null
        initialAlbumRecovery = InitialAlbumRecovery()
        decodedArtworkIds.clear()
        artworkQueue.clear()
        dropSessionLocked()
        carBluetoothAudio = false
        displayOnlyAllowed = false
        mediaAudioActive = false
        nowPlaying = CarPlayNowPlaying()
        artwork = null
        artworkCache.clear()
        ClusterMusicState.publish(CarPlayNowPlaying(), null)
        focusRequest?.let { request -> appContext?.getSystemService(AudioManager::class.java)?.let(request::abandon) }
        focusRequest = null
        focusHeld = false
        transientFocusInterrupted = false
    }

    private fun publishPlaybackStateLocked() {
        session?.setPlaybackState(playbackState(nowPlaying, mediaAudioActive, displayOnly, elapsedUpdatedAt))
    }

    /** The session's state; a display-only session lists no actions, so apps offer no buttons for it. */
    internal fun playbackState(
        info: CarPlayNowPlaying,
        mediaAudioActive: Boolean,
        displayOnly: Boolean,
        elapsedUpdatedAt: Long,
    ): PlaybackState {
        val playing = if (info.elapsedMillis != null || info.title != null) info.playing else mediaAudioActive
        return PlaybackState.Builder()
            .setActions(if (displayOnly) 0L else ACTIONS)
            .setState(
                if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                info.elapsedMillis ?: PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                if (playing) 1f else 0f,
                // The iPhone sends elapsed time only on play, pause or seek, so Android must
                // extrapolate from when it arrived, not from this republish.
                elapsedUpdatedAt,
            )
            .build()
    }

    private fun send(index: Int, source: String) {
        // While the car's video player is on screen the wheel drives it: a CarPlay play/pause would
        // make the iPhone end the video session.
        if (CarPlayVideo.onMediaKey(index)) {
            Log.i(TAG, "media key $source -> car video player $index")
            WheelKeyLog.note("media key $source -> car video player $index")
            return
        }
        val sent = synchronized(this) { controller }?.sendMediaButton(index) ?: false
        Log.i(TAG, "media key $source -> CarPlay $index sent=$sent")
        WheelKeyLog.note("media key $source -> CarPlay $index sent=$sent")
    }

    private fun notUsed(source: String) {
        Log.i(TAG, "media key $source not used by CarPlay")
        WheelKeyLog.noteAwaitingRelease("media $source", "media key $source not used by CarPlay")
    }

    /** [timing] goes on the key's "not used" line: when its release came after its downTime. */
    private fun notUsedReleased(source: String, timing: String) {
        Log.i(TAG, "media key $source not used by CarPlay$timing")
        WheelKeyLog.released("media $source", timing)
    }

    /** A steering-wheel media key captured outside the Android key stream (Geely/Lynk). */
    internal fun onExternalMediaKey(index: Int, source: String = "geely-wheel") = send(index, source)

    /** The steering-wheel microphone key captured outside the Android key stream (Geely/Lynk). */
    internal fun onExternalSiriKey(): Boolean {
        val active = synchronized(this) { controller } ?: return false
        return runCatching { active.requestSiri() }.getOrDefault(false)
    }

    private val callback = CarPlayMediaCallback(
        notUsed = ::notUsed,
        notUsedReleased = ::notUsedReleased,
        send = ::send,
    )

    /**
     * The display-only session sends nothing to the iPhone. A key or a launcher's button that the head
     * unit hands it anyway is logged, so a report can tell it from a key the car kept (#610, #1257).
     */
    private val displayOnlyCallback = CarPlayMediaCallback(
        notUsed = ::notUsed,
        notUsedReleased = ::notUsedReleased,
    ) { _, source -> leftToCar(source) }

    private fun leftToCar(source: String) {
        Log.i(TAG, "media key $source reached the display-only session; left to the car")
        WheelKeyLog.note("media key $source reached the display-only session; left to the car")
    }

    /** Whether [next] changes what the media session's metadata shows; position and play state do not. */
    internal fun metadataChanged(previous: CarPlayNowPlaying, next: CarPlayNowPlaying): Boolean =
        previous.copy(elapsedMillis = null, playing = false) != next.copy(elapsedMillis = null, playing = false)

    internal fun androidMetadata(info: CarPlayNowPlaying, artwork: Bitmap? = null): MediaMetadata =
        MediaMetadata.Builder().apply {
            info.title?.let {
                putString(MediaMetadata.METADATA_KEY_TITLE, it)
                putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, it)
            }
            info.artist?.let {
                putString(MediaMetadata.METADATA_KEY_ARTIST, it)
                putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, it)
            }
            info.album?.let { putString(MediaMetadata.METADATA_KEY_ALBUM, it) }
            info.durationMillis?.let { putLong(MediaMetadata.METADATA_KEY_DURATION, it) }
            info.sourceApp?.let { putString(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION, it) }
            artwork?.let {
                putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it)
                putBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON, it)
            }
        }.build()

    // Without art the car draws DiPlay's bright launcher icon instead.
    private fun shownArtworkLocked(): Bitmap? =
        artwork ?: placeholder ?: appContext?.let(::placeholderArt)?.also { placeholder = it }

    internal fun placeholderArt(context: Context): Bitmap? = context
        .getDrawable(R.drawable.art_now_playing_placeholder)
        ?.toBitmap(MAX_ARTWORK_DIMENSION, MAX_ARTWORK_DIMENSION)

    /**
     * The art to show once the iPhone names transfer [id]. A pending transfer keeps [current], so the
     * placeholder does not flash between tracks.
     */
    internal fun nextArtwork(id: Int?, cache: Map<Int, Bitmap?>, current: Bitmap?): Bitmap? = when {
        id == null -> null
        cache.containsKey(id) -> cache[id]
        else -> current
    }

    private data class DecodedArtwork(val bitmap: Bitmap)

    private fun decodeArtworkForCard(bytes: ByteArray): DecodedArtwork? {
        val bitmap = decodeArtwork(bytes) ?: return null
        return DecodedArtwork(bitmap)
    }

    private fun decodeArtwork(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth !in 1..MAX_ARTWORK_SOURCE_DIMENSION ||
            bounds.outHeight !in 1..MAX_ARTWORK_SOURCE_DIMENSION
        ) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_ARTWORK_DIMENSION * 2) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null
        return squareArtwork(decoded).also { square -> if (square !== decoded) decoded.recycle() }
    }

    /**
     * Fits [source] inside a transparent square of at most [MAX_ARTWORK_DIMENSION]. Car clusters draw
     * art in a square box and stretch it, so 16:9 video thumbnails looked squashed.
     */
    internal fun squareArtwork(source: Bitmap): Bitmap {
        val largest = maxOf(source.width, source.height)
        if (source.width == source.height && largest <= MAX_ARTWORK_DIMENSION) return source
        val side = minOf(largest, MAX_ARTWORK_DIMENSION)
        val scale = side.toFloat() / largest
        val width = (source.width * scale).roundToInt().coerceAtLeast(1)
        val height = (source.height * scale).roundToInt().coerceAtLeast(1)
        val left = (side - width) / 2
        val top = (side - height) / 2
        return Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { square ->
            Canvas(square).drawBitmap(
                source,
                null,
                Rect(left, top, left + width, top + height),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )
        }
    }

    private const val MAX_ARTWORK_DIMENSION = 384
    private const val MAX_ARTWORK_SOURCE_DIMENSION = 8_192
    private const val MAX_CACHED_ARTWORK = 4
}

/**
 * Media-session input → CarPlay presses. Hardware keys arrive as button events and keep the toggle;
 * media controllers (not hardware keys) call [onPlay] and [onPause] with an explicit intent.
 * A button that is not a CarPlay key goes to [notUsed]: a car that sends its own code for a wheel key
 * then shows that code in the report, instead of looking like a car that sent nothing (#610).
 */
internal class CarPlayMediaCallback(
    private val notUsed: (source: String) -> Unit = {},
    private val notUsedReleased: (source: String, timing: String) -> Unit = { _, _ -> },
    private val send: (index: Int, source: String) -> Unit,
) : MediaSession.Callback() {
    private val unusedTiming = KeyHoldTiming<Int>()

    override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
        @Suppress("DEPRECATION")
        val event = mediaButtonIntent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return false
        val press = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        val index = CarPlayMediaButton.forKeyCode(event.keyCode)
        if (index == null) {
            if (press) {
                unusedTiming.pressed(event.keyCode, event)
                notUsed(KeyEvent.keyCodeToString(event.keyCode))
            } else {
                unusedTiming.after(event.keyCode, event)
                    ?.let { notUsedReleased(KeyEvent.keyCodeToString(event.keyCode), it) }
            }
            return super.onMediaButtonEvent(mediaButtonIntent)
        }
        if (press) send(index, KeyEvent.keyCodeToString(event.keyCode))
        return true
    }

    override fun onPlay() = send(CarPlayMediaButton.PLAY, "play")
    override fun onPause() = send(CarPlayMediaButton.PAUSE, "pause")
    override fun onSkipToNext() = send(CarPlayMediaButton.NEXT, "next")
    override fun onSkipToPrevious() = send(CarPlayMediaButton.PREVIOUS, "previous")
}

/**
 * When the events of a key KiaPlay leaves alone came, for the diagnostic report. Whether a wheel
 * long press arrives at its threshold or at the release, and whether it repeats while held, is
 * what a K5/HUMAX report has to show before any key handling is built on it.
 *
 * The release reads twice: from the key's downTime, as the event is stamped, and from when its press
 * arrived here ([now], uptime). A key the car builds itself may carry no downTime, or stamp both events
 * when it sends them; the arrival gap still says when the release came. A tap sent as an instant
 * down/up pair reads "released at +0 s, arrived +0 s after the press", the same for every press, so the log
 * still counts such taps as one line. Main thread or one input thread; not synchronized.
 */
internal class KeyHoldTiming<K : Any>(private val now: () -> Long = SystemClock::uptimeMillis) {
    /** [downEventMillis] is null for a press with no downTime. */
    private class Press(val downEventMillis: Long?, val arrivedMillis: Long) {
        var repeats = 0
    }

    private val presses = LinkedHashMap<K, Press>()

    /** A first ACTION_DOWN of [key]. */
    fun pressed(key: K, event: KeyEvent) {
        presses.remove(key)
        presses[key] = Press(sinceDownTime(event), now())
        // A car that never sends a release must not grow this without bound.
        while (presses.size > MAX_KEYS) presses.remove(presses.keys.first())
    }

    /** Any other event of [key]; at the release of a pressed key, the text the report adds to its press. */
    fun after(key: K, event: KeyEvent): String? {
        val press = presses[key] ?: return null
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                press.repeats++
                null
            }
            KeyEvent.ACTION_UP -> {
                presses.remove(key)
                describe(sinceDownTime(event), press.downEventMillis, now() - press.arrivedMillis, press.repeats)
            }
            else -> null
        }
    }

    companion object {
        private const val MAX_KEYS = 16

        private fun sinceDownTime(event: KeyEvent): Long? =
            if (event.downTime <= 0) null else event.eventTime - event.downTime

        internal fun describe(upMillis: Long?, downMillis: Long?, arrivedMillis: Long, repeats: Int): String = buildString {
            if (upMillis == null) append("; released, no downTime") else append("; released at +").append(span(upMillis))
            append(", arrived +").append(span(arrivedMillis)).append(" after the press")
            if (downMillis != null && downMillis >= AT_ONCE_MILLIS) append(", down event at +").append(span(downMillis))
            if (repeats > 0) append(", ").append(repeats).append(if (repeats == 1) " repeat" else " repeats")
        }

        // Coarse on purpose: a press's line must read the same for each tap, or the log loses its count.
        private fun span(millis: Long): String = when {
            millis < AT_ONCE_MILLIS -> "0 s"
            millis < 500 -> "<0.5 s"
            else -> String.format(java.util.Locale.US, "%.1f s", millis / 1000.0)
        }

        internal const val AT_ONCE_MILLIS = 50L
    }
}
