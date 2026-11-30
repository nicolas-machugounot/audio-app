package com.parameq.app

import java.util.Locale
import kotlin.math.*

const val MAX_BANDS = 24

enum class FilterType(val label: String, val code: String) {
    PEAK("Cloche (Peak)", "PK"),
    LOW_SHELF("Plateau grave", "LSC"),
    HIGH_SHELF("Plateau aigu", "HSC"),
    LOW_PASS("Passe-bas", "LPQ"),
    HIGH_PASS("Passe-haut", "HPQ"),
    NOTCH("Coupe-bande", "NO"),
    BAND_PASS("Passe-bande", "BP");

    val usesGain: Boolean get() = this == PEAK || this == LOW_SHELF || this == HIGH_SHELF
}

data class ParamBand(
    val enabled: Boolean = true,
    val type: FilterType = FilterType.PEAK,
    val freq: Float = 1000f,
    val gain: Float = 0f,
    val q: Float = 1.0f,
)

data class EqState(
    val enabled: Boolean = true,
    val preampDb: Float = 0f,
    val autoPreamp: Boolean = true,
    val balance: Float = 0f,   // -1 = gauche seule, +1 = droite seule
    val presetName: String = "Plat",
    val bands: List<ParamBand> = defaultBands(),
)

data class EqPreset(val name: String, val preampDb: Float, val autoPreamp: Boolean, val bands: List<ParamBand>)

fun defaultBands(): List<ParamBand> =
    listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000).mapIndexed { i, f ->
 ParamBand(
     enabled = true,
     type = when (i) { 0 -> FilterType.LOW_SHELF; 9 -> FilterType.HIGH_SHELF; else -> FilterType.PEAK },
     freq = f.toFloat(), gain = 0f,
     q = if (i == 0 || i == 9) 0.707f else 1.41f,
        )
    }

/** Calcul exact de la réponse des filtres (biquads « Audio EQ Cookbook » de R. Bristow-Johnson). */
object Dsp {
    private const val FS = 48000.0

    fun bandDb(b: ParamBand, f: Double): Double {
        if (!b.enabled) return 0.0
 val a = 10.0.pow(b.gain / 40.0)
        val w0 = 2 * PI * b.freq.toDouble().coerceIn(10.0, 23000.0) / FS
        val cw = cos(w0)
 val sw = sin(w0)
        val alpha = sw / (2 * b.q.toDouble().coerceAtLeast(0.05))
        val sa = 2 * sqrt(a) * alpha
        // c = [b0, b1, b2, a0, a1, a2]
        val c: DoubleArray = when (b.type) {
            FilterType.PEAK -> doubleArrayOf(1 + alpha * a, -2 * cw, 1 - alpha * a, 1 + alpha / a, -2 * cw, 1 - alpha / a)
     FilterType.LOW_SHELF -> doubleArrayOf(
         a * ((a + 1) - (a - 1) * cw + sa), 2 * a * ((a - 1) - (a + 1) * cw), a * ((a + 1) - (a - 1) * cw - sa),
         (a + 1) + (a - 1) * cw + sa, -2 * ((a - 1) + (a + 1) * cw), (a + 1) + (a - 1) * cw - sa
     )
     FilterType.HIGH_SHELF -> doubleArrayOf(
         a * ((a + 1) + (a - 1) * cw + sa), -2 * a * ((a - 1) + (a + 1) * cw), a * ((a + 1) + (a - 1) * cw - sa),
  (a + 1) - (a - 1) * cw + sa, 2 * ((a - 1) - (a + 1) * cw), (a + 1) - (a - 1) * cw - sa
     )
     FilterType.LOW_PASS -> doubleArrayOf((1 - cw) / 2, 1 - cw, (1 - cw) / 2, 1 + alpha, -2 * cw, 1 - alpha)
     FilterType.HIGH_PASS -> doubleArrayOf((1 + cw) / 2, -(1 + cw), (1 + cw) / 2, 1 + alpha, -2 * cw, 1 - alpha)
     FilterType.NOTCH -> doubleArrayOf(1.0, -2 * cw, 1.0, 1 + alpha, -2 * cw, 1 - alpha)
     FilterType.BAND_PASS -> doubleArrayOf(alpha, 0.0, -alpha, 1 + alpha, -2 * cw, 1 - alpha)
        }
        val w = 2 * PI * f / FS
        val c1 = cos(w); val s1 = sin(w); val c2 = cos(2 * w); val s2 = sin(2 * w)
        val nr = c[0] + c[1] * c1 + c[2] * c2
        val ni = -(c[1] * s1 + c[2] * s2)
        val dr = c[3] + c[4] * c1 + c[5] * c2
 val di = -(c[4] * s1 + c[5] * s2)
        val mag2 = (nr * nr + ni * ni) / max(dr * dr + di * di, 1e-30)
        return 10 * log10(max(mag2, 1e-12))
    }

    fun curveDb(bands: List<ParamBand>, f: Double): Double = bands.sumOf { bandDb(it, f) }

    fun maxBoost(bands: List<ParamBand>): Double =
 (0 until 160).maxOf { curveDb(bands, 20.0 * 1000.0.pow(it / 159.0)) }.coerceAtLeast(0.0)

    /** Préampli réellement appliqué (manuel + compensation auto du boost maximal). */
    fun effectivePreamp(s: EqState): Float =
        s.preampDb + if (s.autoPreamp) -maxBoost(s.bands.filter { it.enabled }).toFloat() else 0f

    fun centers(n: Int) = DoubleArray(n) { 20.0 * 1000.0.pow(it / (n - 1.0)) }

    /** Fréquence haute de chaque bande interne (moyenne géométrique entre deux centres). */
    fun edges(c: DoubleArray) = FloatArray(c.size) { i -> if (i == c.size - 1) 22000f else sqrt(c[i] * c[i + 1]).toFloat() }
}

object Presets {
    private fun pk(f: Float, g: Float, q: Float) = ParamBand(true, FilterType.PEAK, f, g, q)
    private fun ls(f: Float, g: Float, q: Float = 0.707f) = ParamBand(true, FilterType.LOW_SHELF, f, g, q)
    private fun hs(f: Float, g: Float, q: Float = 0.707f) = ParamBand(true, FilterType.HIGH_SHELF, f, g, q)

    val builtIn: List<EqPreset> = listOf(
        EqPreset("Plat", 0f, true, defaultBands()),
 EqPreset("Basses +", 0f, true, listOf(ls(105f, 6f))),
        EqPreset("V-shape", 0f, true, listOf(ls(90f, 5f), pk(1000f, -2f, 0.8f), hs(9000f, 4f))),
        EqPreset("Voix / podcasts", 0f, true, listOf(
     ParamBand(true, FilterType.HIGH_PASS, 80f, 0f, 0.707f), pk(250f, -2f, 1f), pk(3000f, 3f, 1f))),
        // Correction INDICATIVE : pour une vraie correction, importe le profil AutoEQ de ton modèle.
 EqPreset("Sony WH-1000XM (indicatif)", 0f, true, listOf(
     pk(200f, -3f, 0.9f), pk(3200f, 3f, 1.6f), pk(6000f, -1.5f, 3f), hs(10000f, 3f))),
    )
}

/** Import / export du format AutoEQ / EqualizerAPO (ParametricEQ.txt). */
object AutoEq {
    private val preRx = Regex("""Preamp:\s*([-+]?\d+(?:[.,]\d+)?)\s*dB""", RegexOption.IGNORE_CASE)
    private val fltRx = Regex(
        """Filter\s*\d*\s*:\s*(ON|OFF)\s+([A-Za-z]+)\s+Fc\s+([\d.,]+)\s*Hz(?:\s+Gain\s+([-+]?[\d.,]+)\s*dB)?(?:\s+Q\s+([\d.,]+))?""",
        RegexOption.IGNORE_CASE
    )

    private fun num(s: String?) = s?.replace(',', '.')?.toFloatOrNull()

    fun parse(text: String, name: String): EqPreset? {
 val bands = fltRx.findAll(text).mapNotNull { m ->
     val type = when (m.groupValues[2].uppercase()) {
         "PK", "PEQ", "MODAL" -> FilterType.PEAK
         "LS", "LSC", "LSQ" -> FilterType.LOW_SHELF
         "HS", "HSC", "HSQ" -> FilterType.HIGH_SHELF
         "LP", "LPQ" -> FilterType.LOW_PASS
         "HP", "HPQ" -> FilterType.HIGH_PASS
         "NO" -> FilterType.NOTCH
         "BP" -> FilterType.BAND_PASS
         else -> null
     } ?: return@mapNotNull null
     ParamBand(
  enabled = m.groupValues[1].equals("ON", true),
         type = type,
  freq = num(m.groupValues[3]) ?: return@mapNotNull null,
         gain = num(m.groupValues[4]) ?: 0f,
  q = num(m.groupValues[5]) ?: 0.707f,
     )
        }.toList()
        if (bands.isEmpty()) return null
        val pre = num(preRx.find(text)?.groupValues?.get(1)) ?: 0f
        return EqPreset(name, pre, false, bands.take(MAX_BANDS))
    }

    fun export(s: EqState): String = buildString {
        appendLine("Preamp: %.1f dB".format(Locale.US, Dsp.effectivePreamp(s)))
        s.bands.forEachIndexed { i, b ->
            append("Filter ${i + 1}: ${if (b.enabled) "ON" else "OFF"} ${b.type.code} Fc %.0f Hz".format(Locale.US, b.freq))
     if (b.type.usesGain) append(" Gain %.1f dB".format(Locale.US, b.gain))
     append(" Q %.2f".format(Locale.US, b.q))
     appendLine()
 }
    }
}
