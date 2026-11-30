package com.parameq.app

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat

data class NowPlaying(
    val active: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val app: String = "",
    val art: Bitmap? = null,
    val durationMs: Long = 0,
    val positionMs: Long = 0,
    val updateTime: Long = 0,
    val speed: Float = 1f,
    val playing: Boolean = false,
) {
    fun currentPosition(): Long {
 if (!playing || updateTime == 0L) return positionMs
        val p = (positionMs + (SystemClock.elapsedRealtime() - updateTime) * speed).toLong()
 return if (durationMs > 0) p.coerceAtMost(durationMs) else p
    }
}

/** Nécessaire pour qu'Android nous donne accès aux sessions média des autres applis. */
class MediaListener : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        NowPlayingTracker.start(this)
    }
}


fun hasNotificationAccess(ctx: Context) =
    NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

object NowPlayingFactory {
    fun create(ctx: Context): NowPlayingSource = SpotifyBroadcastSource(ctx)
}

class SpotifyBroadcastSource(private val ctx: Context) : NowPlayingSource {
    private val _state = MutableStateFlow<NowPlaying?>(null)
    override val state: StateFlow<NowPlaying?> = _state

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                META -> _state.value = NowPlaying(
                    title = i.getStringExtra("track").orEmpty(),
                    artist = i.getStringExtra("artist").orEmpty(),
                    album = i.getStringExtra("album").orEmpty(),
                    durationMs = i.getIntExtra("length", 0).toLong(),
                    isPlaying = _state.value?.isPlaying ?: true,
                    source = "Spotify")
                STATE -> _state.value = _state.value?.copy(
                    isPlaying = i.getBooleanExtra("playing", false),
                    positionMs = i.getIntExtra("playbackPosition", 0).toLong())
            }
        }
    }
    override fun start() {
        val f = IntentFilter().apply { addAction(META); addAction(STATE) }
        ContextCompat.registerReceiver(ctx, receiver, f, ContextCompat.RECEIVER_EXPORTED)
    }
    override fun stop() = ctx.unregisterReceiver(receiver)

    companion object {
        const val META = "com.spotify.music.metadatachanged"
        const val STATE = "com.spotify.music.playbackstatechanged"
    }
}


object NowPlayingTracker {
    private var msm: MediaSessionManager? = null
    private var ctrl: MediaController? = null
    private lateinit var appCtx: Context
    private val main = Handler(Looper.getMainLooper())

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
 override fun onPlaybackStateChanged(state: PlaybackState?) = refresh()
        override fun onSessionDestroyed() = refresh()
    }
    private val listener = MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list ?: emptyList()) }

    fun start(ctx: Context) {
        appCtx = ctx.applicationContext
        if (msm != null) { refresh(); return }
        val m = appCtx.getSystemService(MediaSessionManager::class.java) ?: return
        try {
     m.addOnActiveSessionsChangedListener(listener, comp(), main)
            msm = m
            refresh()
        } catch (_: SecurityException) { /* accès aux notifications pas encore accordé */ }
    }

    private fun comp() = ComponentName(appCtx, MediaListener::class.java)

    fun refresh() {
 val m = msm ?: return
        try { pick(m.getActiveSessions(comp())) } catch (_: SecurityException) {}
    }

    private fun pick(list: List<MediaController>) {
        val best = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
 if (best?.sessionToken != ctrl?.sessionToken) {
            ctrl?.unregisterCallback(callback)
     ctrl = best
     best?.registerCallback(callback, main)
 }
        publish()
    }

    private fun publish() {
        val c = ctrl
 if (c == null) { Store.nowPlaying.value = NowPlaying(); return }
        val m = c.metadata
        val s = c.playbackState
        Store.nowPlaying.value = NowPlaying(
     active = true,
     title = m?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: m?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: "",
     artist = m?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: "",
     album = m?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "",
     app = appName(c.packageName),
     art = m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
         ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART)
  ?: m?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
     durationMs = m?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0,
     positionMs = s?.position ?: 0,
     updateTime = s?.lastPositionUpdateTime ?: 0,
     speed = s?.playbackSpeed ?: 1f,
     playing = s?.state == PlaybackState.STATE_PLAYING,
        )
    }

    private fun appName(pkg: String): String = when (pkg) {
        "com.spotify.music" -> "Spotify"
        "com.google.android.youtube" -> "YouTube"
        "com.google.android.apps.youtube.music" -> "YouTube Music"
        "com.instagram.android" -> "Instagram"
 "com.zhiliaoapp.musically" -> "TikTok"
        "deezer.android.app" -> "Deezer"
 "com.soundcloud.android" -> "SoundCloud"
        "com.maxmpz.audioplayer" -> "Poweramp"
 else -> runCatching {
     val pm = appCtx.packageManager
     pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
 }.getOrDefault(pkg)
    }

    fun toggle() {
        val c = ctrl ?: return
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
    }
    fun next() { ctrl?.transportControls?.skipToNext() }
    fun prev() { ctrl?.transportControls?.skipToPrevious() }
}