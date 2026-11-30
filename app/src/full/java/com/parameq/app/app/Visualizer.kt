package com.parameq.app

import android.media.audiofx.Visualizer
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.*

/**
 * Capture le son de la sortie globale (session 0) et garde un historique horodaté
 * pour pouvoir afficher les images avec un DÉLAI (compensation de la latence Bluetooth).
 */
class VizEngine {
    private var viz: Visualizer? = null
    private val lock = Any()
    private val waves = ArrayDeque<Pair<Long, ByteArray>>()
    private val ffts = ArrayDeque<Pair<Long, ByteArray>>()
    private var lastWave: ByteArray? = null
    private var lastFft: ByteArray? = null
    var samplingRateHz = 48000
        private set
    @Volatile var onWave: ((Long, ByteArray) -> Unit)? = null

    fun start(asPlayed: Boolean = false): String? {
 if (viz != null) return null
        return try {
     val v = Visualizer(0)
     v.enabled = false
     v.captureSize = Visualizer.getCaptureSizeRange()[1]
     v.scalingMode = if (asPlayed) Visualizer.SCALING_MODE_AS_PLAYED else Visualizer.SCALING_MODE_NORMALIZED
     samplingRateHz = (v.samplingRate / 1000).takeIf { it > 0 } ?: 48000
     v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
         override fun onWaveFormDataCapture(vz: Visualizer?, data: ByteArray?, rate: Int) {
      if (data == null) return
      val t = System.nanoTime()
      val copy = data.copyOf()
      onWave?.invoke(t, copy)
      push(waves, t, copy)
  }
         override fun onFftDataCapture(vz: Visualizer?, data: ByteArray?, rate: Int) {
      if (data != null) push(ffts, System.nanoTime(), data.copyOf())
         }
     }, Visualizer.getMaxCaptureRate(), true, true)
     v.enabled = true
     viz = v
     null
        } catch (e: Throwable) {
            "Visualiseur indisponible : ${e.message ?: e.javaClass.simpleName}"
 }
    }

    fun stop() {
        viz?.let { v -> runCatching { v.enabled = false; v.release() } }
 viz = null
 synchronized(lock) { waves.clear(); ffts.clear(); lastWave = null; lastFft = null }
    }

    private fun push(q: ArrayDeque<Pair<Long, ByteArray>>, t: Long, d: ByteArray) = synchronized(lock) {
        q.addLast(t to d)
        while (q.size > 300) q.removeFirst()   // ~15 s d'historique
    }

    private fun take(q: ArrayDeque<Pair<Long, ByteArray>>, delayNs: Long): ByteArray? {
        val limit = System.nanoTime() - delayNs
        var r: ByteArray? = null
        while (q.isNotEmpty() && q.first().first <= limit) r = q.removeFirst().second
        return r
    }

    fun waveAt(delayNs: Long): ByteArray? = synchronized(lock) {
 take(waves, delayNs)?.let { lastWave = it }
        lastWave
    }

    fun fftAt(delayNs: Long): ByteArray? = synchronized(lock) {
        take(ffts, delayNs)?.let { lastFft = it }
 lastFft
    }
}

/** FFT Android (octets re/im) → niveaux 0..1 répartis en échelle logarithmique. */
fun spectrum(fft: ByteArray, bars: Int, sr: Int): FloatArray {
    val out = FloatArray(bars)
    val n = fft.size / 2
    if (n < 2 || sr <= 0) return out
    val fMin = 30.0
    val fMax = min(16000.0, sr / 2.0)
    for (b in 0 until bars) {
        val f0 = fMin * (fMax / fMin).pow(b.toDouble() / bars)
        val f1 = fMin * (fMax / fMin).pow((b + 1.0) / bars)
 val i0 = (f0 * fft.size / sr).toInt().coerceIn(1, n - 1)
        val i1 = (f1 * fft.size / sr).toInt().coerceIn(i0, n - 1)
 var m = 0.0
 for (k in i0..i1) m = max(m, hypot(fft[2 * k].toDouble(), fft[2 * k + 1].toDouble()))
        out[b] = (20 * log10(m + 1.0) / 42.0).toFloat().coerceIn(0f, 1f)
    }
    return out
}

private val vizColors = listOf(Color(0xFFD500F9), Color(0xFF00E5FF))

@Composable
fun VisualizerView(engine: VizEngine, st: AppSettings, modifier: Modifier = Modifier) {
    val n = st.vizBars
    val levels = remember(n) { FloatArray(n) }
    val peaks = remember(n) { FloatArray(n) }
    var wave by remember { mutableStateOf(ByteArray(0)) }
    var frame by remember { mutableLongStateOf(0L) }

    LaunchedEffect(st) {
        while (true) {
     withFrameNanos { frame = it }
     val d = st.visualDelayMs * 1_000_000L
     val fft = engine.fftAt(d)
     val target = if (fft != null) spectrum(fft, n, engine.samplingRateHz) else FloatArray(n)
            val sm = st.vizSmoothing.coerceIn(0f, 0.95f)
     for (i in 0 until n) {
         val t = (target[i] * st.vizGain).coerceIn(0f, 1f)
         levels[i] = if (t > levels[i]) levels[i] + (t - levels[i]) * (1f - sm * 0.5f)
  else levels[i] * sm + t * (1f - sm)
         peaks[i] = max(peaks[i] - 0.006f, levels[i])
            }
     engine.waveAt(d)?.let { wave = it }
        }
    }

    Canvas(modifier) {
        frame // lu ici pour redessiner à chaque image
        val w = size.width
        val h = size.height
        when (st.vizMode) {
     1 -> { // Oscilloscope
  val p = Path()
         val wv = wave
  if (wv.size > 1) {
      for (i in wv.indices) {
   val x = i * w / (wv.size - 1)
          val y = h / 2 - ((wv[i].toInt() and 0xFF) - 128) / 128f * (h / 2) * st.vizGain.coerceAtMost(2f)
   if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
      }
         }
  drawPath(p, Brush.horizontalGradient(vizColors), style = Stroke(width = 3f))
     }
     2 -> { // Cercle
  val c = center
         val r0 = min(w, h) * 0.22f
  val maxL = min(w, h) * 0.26f
         val sw = (2 * PI * r0 / n * 0.6).toFloat()
  for (i in 0 until n) {
      val a = (2 * PI * i / n - PI / 2).toFloat()
      val l = r0 + levels[i] * maxL
      drawLine(
   Color.hsv(190f + 110f * i / n, 0.8f, 1f),
          Offset(c.x + cos(a) * r0, c.y + sin(a) * r0),
          Offset(c.x + cos(a) * l, c.y + sin(a) * l),
          strokeWidth = sw, cap = StrokeCap.Round
      )
  }
     }
     else -> { // Barres
         val bw = w / n
  val brush = Brush.verticalGradient(vizColors, 0f, h)
  for (i in 0 until n) {
      val bh = levels[i] * h
      drawRect(brush, Offset(i * bw + bw * 0.12f, h - bh), Size(bw * 0.76f, bh))
      if (st.vizPeaks) drawRect(
          Color.White.copy(alpha = 0.8f),
   Offset(i * bw + bw * 0.12f, h - peaks[i] * h - 3f), Size(bw * 0.76f, 3f)
      )
  }
     }
        }
    }
}