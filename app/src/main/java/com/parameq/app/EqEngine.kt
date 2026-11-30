package com.parameq.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.math.log10

/** Applique la courbe paramétrique via DynamicsProcessing (sortie globale + sessions d'applis). */
class EqEngine {
    private val dps = HashMap<Int, DynamicsProcessing>()
    private var builtKey: Triple<Int, Boolean, Float>? = null

    @Synchronized
    fun sync(wanted: Set<Int>): String {
        val st = Store.settings.value
        val key = Triple(st.dpBands, st.favorFrequency, st.frameMs)
        if (key != builtKey) { releaseAll(); builtKey = key }
        (dps.keys - wanted).toList().forEach { id -> runCatching { dps.remove(id)?.release() } }
        val errors = mutableListOf<String>()
        for (id in wanted) {
     if (dps.containsKey(id)) continue
            try {
  dps[id] = DynamicsProcessing(Int.MAX_VALUE, id, buildConfig(st))
     } catch (e: Throwable) {
  errors += "Session $id refusée : ${e.message ?: e.javaClass.simpleName}"
            }
        }
 applyAll()
        return buildString {
     if (dps.isEmpty()) append("Aucun effet attaché (téléphone incompatible ou autre égaliseur prioritaire)")
     else append("Actif sur : " + dps.keys.sorted().joinToString { if (it == 0) "sortie globale" else "session $it" })
     if (dps.values.any { runCatching { !it.hasControl() }.getOrDefault(false) })
  append("\n Une autre appli d'effets audio a la priorité — désactive-la.")
     if (errors.isNotEmpty()) append("\n" + errors.joinToString("\n"))
        }
    }

    private fun buildConfig(st: AppSettings): DynamicsProcessing.Config =
        DynamicsProcessing.Config.Builder(
     if (st.favorFrequency) DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION
     else DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION,
     2, // stéréo
     true, st.dpBands, // pré-EQ = notre courbe
     false, 0,        // pas de compresseur multibande
     false, 0,        // pas de post-EQ
     true      // limiteur
        ).setPreferredFrameDuration(st.frameMs).build()

    private fun channelDb(att: Float): Float =
 if (att <= 0f) 0f else (20 * log10((1f - att).coerceAtLeast(0.001f).toDouble())).toFloat()

    @Synchronized
    fun applyAll() {
        if (dps.isEmpty()) return
        val s = Store.eq.value
 val st = Store.settings.value
        val centers = Dsp.centers(st.dpBands)
        val edges = Dsp.edges(centers)
 val active = s.bands.filter { it.enabled }
        val eq = DynamicsProcessing.Eq(true, true, st.dpBands)
        for (i in centers.indices) {
     val g = Dsp.curveDb(active, centers[i]).toFloat().coerceIn(-40f, 24f)
     eq.setBand(i, DynamicsProcessing.EqBand(true, edges[i], g))
        }
        val pre = Dsp.effectivePreamp(s)
        val left = pre + channelDb(s.balance)      // balance > 0 → on baisse la gauche
        val right = pre + channelDb(-s.balance)    // balance < 0 → on baisse la droite
        val lim = DynamicsProcessing.Limiter(true, st.limiterOn, 0, 1f, 60f, 10f, st.limiterThresholdDb, 0f)
 for (dp in dps.values) {
     runCatching {
         dp.setPreEqAllChannelsTo(eq)
         dp.setInputGainbyChannel(0, left)
         dp.setInputGainbyChannel(1, right)
  dp.setLimiterAllChannelsTo(lim)
  dp.enabled = s.enabled
     }
        }
    }

    @Synchronized
    fun releaseAll() {
        dps.values.forEach { runCatching { it.enabled = false; it.release() } }
        dps.clear()
    }
}

/** Service de premier plan : garde l'égaliseur actif quand l'appli est fermée. */
class EqService : Service() {
    companion object {
 const val ACTION_STOP = "com.parameq.app.STOP"
        private const val CHANNEL = "eq"
        fun start(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, EqService::class.java))
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, EqService::class.java)) }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val engine = EqEngine()
    private val receiver = SessionReceiver()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
 super.onCreate()
        goForeground()
        val filter = IntentFilter().apply {
     addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
     addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        Store.serviceRunning.value = true

        // (Re)construction des effets quand les sessions ou la config DSP changent
        scope.launch {
            combine(Store.settings, Store.sessions) { st, ses ->
         Triple(st.dpBands, st.favorFrequency, st.frameMs) to buildSet {
      if (st.globalSession) add(0)
      if (st.perAppSessions) addAll(ses)
         }
     }.distinctUntilChanged().collect { (_, wanted) ->
  Store.engineStatus.value = engine.sync(wanted)
            }
        }
 // Mise à jour de la courbe en temps réel
        scope.launch {
     combine(
  Store.eq,
         Store.settings.map { Triple(it.limiterOn, it.limiterThresholdDb, it.dpBands) }.distinctUntilChanged()
     ) { _, _ -> Unit }
         .conflate()
         .collect { engine.applyAll(); delay(15) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        return START_STICKY
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Égaliseur actif", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
     this, 1, Intent(this, EqService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
     .setSmallIcon(android.R.drawable.ic_media_play)
     .setContentTitle("ParamEQ actif")
     .setContentText("Égaliseur paramétrique appliqué à la sortie audio")
     .setContentIntent(open)
     .setOngoing(true)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_pause), "Arrêter", stop).build())
     .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
    }

    override fun onDestroy() {
        scope.cancel()
        runCatching { unregisterReceiver(receiver) }
        engine.releaseAll()
        Store.serviceRunning.value = false
 Store.engineStatus.value = "Moteur arrêté"
        super.onDestroy()
    }
}

/** Reçoit les sessions audio publiées par les lecteurs (Spotify, etc.). */
class SessionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
 val id = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, AudioEffect.ERROR)
        if (id <= 0) return
 when (intent.action) {
     AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> Store.sessions.update { it + id }
            AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> Store.sessions.update { it - id }
 }
    }
}