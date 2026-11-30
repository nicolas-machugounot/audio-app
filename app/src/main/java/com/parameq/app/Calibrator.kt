package com.parameq.app

import android.annotation.SuppressLint
import android.content.Context
import android.media.*
import android.os.Handler
import android.os.Looper
import kotlin.concurrent.thread
import kotlin.math.*

/**
 * Mesure du délai entre « le visualiseur reçoit le son » et « tu l'entends dans le casque ».
 * Référence = instants où le Visualizer détecte chaque clic (exactement ce que l'affichage utilise).
 * Mesure = tes tapotements, ou l'arrivée du clic dans le micro du téléphone.
 */
class Calibrator(private val ctx: Context) {
    companion object {
        const val SR = 48000
        const val CLICKS = 16
 const val INTERVAL_MS = 800
        private const val LEAD_MS = 700

        fun buildTrack(): AudioTrack {
            val min = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
     return AudioTrack.Builder()
  .setAudioAttributes(
      AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
          .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
         )
         .setAudioFormat(
      AudioFormat.Builder().setSampleRate(SR).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
   .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
         )
  .setBufferSizeInBytes(min * 2)
  .setTransferMode(AudioTrack.MODE_STREAM)
         .build()
 }

        /** Latence de sortie déclarée par Android (méthode cachée, inclut souvent le Bluetooth). */
        fun systemLatencyMs(): Int? = try {
     val t = buildTrack()
     val v = AudioTrack::class.java.getMethod("getLatency").invoke(t) as Int
     t.release()
     v
        } catch (e: Throwable) { null }

 /** Clic : attaque très nette (détection précise) + décroissance rapide, 1 kHz + 3,15 kHz. */
        private fun writeClick(pcm: ShortArray, start: Int) {
     val len = SR * 60 / 1000
     for (j in 0 until len) {
         if (start + j >= pcm.size) break
         val env = min(1.0, j / 24.0) * exp(-j / (SR * 0.018))
  val s = env * (0.55 * sin(2 * PI * 1000 * j / SR) + 0.35 * sin(2 * PI * 3150 * j / SR))
  pcm[start + j] = (s * 32000).toInt().toShort()
     }
 }
    }

    data class Result(val delayMs: Int, val spreadMs: Int, val count: Int, val note: String)

    private val main = Handler(Looper.getMainLooper())
    private val vizOnsets = mutableListOf<Long>()
    private val events = mutableListOf<Long>()
    private var viz: VizEngine? = null
    @Volatile var running = false
        private set
    @Volatile var progress = 0f
        private set

    fun tap(tNs: Long) { if (running) synchronized(events) { events += tNs } }

    fun stop() { running = false }

    /** Tapotement (useMic=false) ou micro (useMic=true). Retourne un message d'erreur ou null. */
    fun start(useMic: Boolean, onDone: (Result) -> Unit): String? {
        if (running) return "Mesure déjà en cours"
        synchronized(vizOnsets) { vizOnsets.clear() }
        synchronized(events) { events.clear() }
        progress = 0f

 val v = VizEngine()
 var peak = 0.0
        var wasLoud = false
        var lastOnset = 0L
        v.onWave = { t, w ->
     var acc = 0.0
     for (b in w) { val x = (b.toInt() and 0xFF) - 128; acc += (x * x).toDouble() }
     val rms = sqrt(acc / w.size)
     peak = max(peak * 0.999, rms)
     val loud = rms > max(4.0, peak * 0.3)
     if (loud && !wasLoud && t - lastOnset > 400_000_000L) {
         synchronized(vizOnsets) { vizOnsets += t }
  lastOnset = t
            }
     wasLoud = loud
        }
 v.start(asPlayed = true)?.let { return it }
        viz = v
 running = true
        if (useMic) startMic()?.let { running = false; v.stop(); return it }

        val total = SR * (LEAD_MS + CLICKS * INTERVAL_MS + 400) / 1000
 val pcm = ShortArray(total)
        for (c in 0 until CLICKS) writeClick(pcm, SR * (LEAD_MS + c * INTERVAL_MS) / 1000)

        thread(name = "calib-play") {
     val track = buildTrack()
     track.play()
     var off = 0
     while (running && off < pcm.size) {
         val n = track.write(pcm, off, min(4096, pcm.size - off))
  if (n <= 0) break
  off += n
         progress = off.toFloat() / pcm.size
            }
     Thread.sleep(900)
     runCatching { track.stop(); track.release() }
            val r = finish(useMic)
     main.post { onDone(r) }
        }
        return null
    }

    /** Boucle de clics pour l'alignement visuel (jusqu'à stop()). */
    fun startLoop() {
 if (running) return
 running = true
        val pcm = ShortArray(SR * INTERVAL_MS / 1000).also { writeClick(it, 0) }
        thread(name = "calib-loop") {
     val t = buildTrack()
     t.play()
     while (running) { if (t.write(pcm, 0, pcm.size) <= 0) break }
     runCatching { t.pause(); t.flush(); t.release() }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startMic(): String? {
        val am = ctx.getSystemService(AudioManager::class.java)
        val src = if (am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true")
     MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION
 val minB = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
     AudioRecord(src, SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(minB * 4, SR))
        } catch (e: Throwable) { return "Micro indisponible : ${e.message}" }
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return "Micro indisponible" }
 // On force le micro du téléphone (pas celui du casque)
        am.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }?.let { rec.setPreferredDevice(it) }

        thread(name = "calib-mic") {
     val buf = ShortArray(480)
     val ts = AudioTimestamp()
     var read = 0L
     var noise = 0.0
     var last = 0L
     var tsF = -1L
     var tsN = 0L
     rec.startRecording()
     while (running) {
  val n = rec.read(buf, 0, buf.size)
         if (n < 0) break
  if (n == 0) continue
         if (rec.getTimestamp(ts, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
      tsF = ts.framePosition; tsN = ts.nanoTime
         }
  val now = System.nanoTime()
         for (i in 0 until n) {
      val a = abs(buf[i].toInt()).toDouble()
      val f = read + i
      if (f < SR * 4 / 10) { noise = max(noise, a); continue } // 0,4 s de bruit de fond
      if (a > max(noise * 3, 1500.0)) {
   val t = if (tsF >= 0) tsN + (f - tsF) * 1_000_000_000L / SR
   else now - (read + n - f) * 1_000_000_000L / SR
          if (t - last > 400_000_000L) { synchronized(events) { events += t }; last = t }
      }
         }
         read += n
            }
     runCatching { rec.stop() }
     rec.release()
 }
        return null
    }

    private fun finish(useMic: Boolean): Result {
 running = false
        viz?.stop(); viz = null
        Thread.sleep(150)
        val on = synchronized(vizOnsets) { vizOnsets.toList() }
        val ev = synchronized(events) { events.sorted() }
 val diffs = mutableListOf<Double>()
        for (o in on) {
     val e = ev.firstOrNull { it >= o - 150_000_000L && it <= o + 650_000_000L } ?: continue
     diffs += (e - o) / 1e6
        }
 val used = if (!useMic && diffs.size > 6) diffs.drop(3) else diffs
 if (used.size < 4) return Result(
     0, 0, used.size,
     "Pas assez de mesures (${used.size}). " + if (useMic)
         "Coupe la réduction de bruit, monte le volume et plaque l'écouteur contre le micro du bas."
     else "Coupe la musique et tape à chaque clic."
 )
        val s = used.sorted()
 val med = s[s.size / 2]
        val mad = s.map { abs(it - med) }.sorted()[s.size / 2]
        val note = when {
     med < 0 -> "Résultat négatif : Android compense déjà la latence sur ce téléphone. Garde ~0 ms et affine à l'œil."
     mad > 40 -> "Mesures dispersées : recommence pour confirmer."
     else -> "Mesure cohérente. Affine de ±10 ms avec l'alignement visuel si besoin."
        }
        return Result(med.roundToInt().coerceAtLeast(0), mad.roundToInt(), used.size, note)
    }
}