package com.parameq.app

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

class App : Application() {
    override fun onCreate() {
 super.onCreate()
        Store.init(this)
    }
}

data class AppSettings(
    val dpBands: Int = 64,        // résolution interne de la courbe
    val favorFrequency: Boolean = true,  // précision fréquentielle vs faible latence
    val frameMs: Float = 10f,
    val limiterOn: Boolean = true,
    val limiterThresholdDb: Float = -0.5f,
    val globalSession: Boolean = true,   // sortie globale (toutes les applis)
    val perAppSessions: Boolean = true,  // sessions publiées (Spotify…)
    val visualDelayMs: Int = 0,
    val vizMode: Int = 0,
    val vizBars: Int = 48,
    val vizSmoothing: Float = 0.55f,
    val vizGain: Float = 1f,
    val vizPeaks: Boolean = true,
)

/** État global de l'appli (partagé entre l'UI et le service). */
object Store {
    private var prefs: SharedPreferences? = null
    val eq = MutableStateFlow(EqState())
    val settings = MutableStateFlow(AppSettings())
    val userPresets = MutableStateFlow<List<EqPreset>>(emptyList())
    val nowPlaying = MutableStateFlow(NowPlaying())
    val sessions = MutableStateFlow<Set<Int>>(emptySet())
    val serviceRunning = MutableStateFlow(false)
    val engineStatus = MutableStateFlow("Moteur arrêté")

    fun init(ctx: Context) {
        val p = ctx.getSharedPreferences("parameq", Context.MODE_PRIVATE)
        prefs = p
        p.getString("eq", null)?.let { s -> runCatching { eq.value = Json.eqFrom(JSONObject(s)) } }
 p.getString("settings", null)?.let { s -> runCatching { settings.value = Json.settingsFrom(JSONObject(s)) } }
        p.getString("presets", null)?.let { s ->
     runCatching {
         val a = JSONArray(s)
  userPresets.value = (0 until a.length()).map { Json.presetFrom(a.getJSONObject(it)) }
     }
        }
    }

    fun updateEq(f: (EqState) -> EqState) {
 eq.value = f(eq.value)
        prefs?.edit()?.putString("eq", Json.eq(eq.value).toString())?.apply()
    }

    fun updateSettings(f: (AppSettings) -> AppSettings) {
 settings.value = f(settings.value)
        prefs?.edit()?.putString("settings", Json.settings(settings.value).toString())?.apply()
    }

    fun savePreset(p: EqPreset) {
        userPresets.value = userPresets.value.filter { it.name != p.name } + p
 persistPresets()
    }

    fun deletePreset(name: String) {
        userPresets.value = userPresets.value.filter { it.name != name }
 persistPresets()
    }

    private fun persistPresets() {
        val a = JSONArray().apply { userPresets.value.forEach { put(Json.preset(it)) } }
 prefs?.edit()?.putString("presets", a.toString())?.apply()
    }
}

object Json {
    private fun band(b: ParamBand) = JSONObject()
        .put("on", b.enabled).put("t", b.type.name).put("f", b.freq.toDouble())
        .put("g", b.gain.toDouble()).put("q", b.q.toDouble())

    private fun bandFrom(o: JSONObject) = ParamBand(
        enabled = o.optBoolean("on", true),
 type = runCatching { FilterType.valueOf(o.getString("t")) }.getOrDefault(FilterType.PEAK),
        freq = o.optDouble("f", 1000.0).toFloat(),
        gain = o.optDouble("g", 0.0).toFloat(),
        q = o.optDouble("q", 1.0).toFloat(),
    )

    private fun bands(l: List<ParamBand>) = JSONArray().apply { l.forEach { put(band(it)) } }
    private fun bandsFrom(a: JSONArray) = (0 until a.length()).map { bandFrom(a.getJSONObject(it)) }

    fun eq(s: EqState) = JSONObject()
        .put("en", s.enabled).put("pre", s.preampDb.toDouble()).put("auto", s.autoPreamp)
        .put("bal", s.balance.toDouble()).put("name", s.presetName).put("bands", bands(s.bands))

    fun eqFrom(o: JSONObject) = EqState(
        enabled = o.optBoolean("en", true),
        preampDb = o.optDouble("pre", 0.0).toFloat(),
        autoPreamp = o.optBoolean("auto", true),
 balance = o.optDouble("bal", 0.0).toFloat(),
 presetName = o.optString("name", "Perso"),
 bands = o.optJSONArray("bands")?.let { bandsFrom(it) } ?: defaultBands(),
    )

    fun preset(p: EqPreset) = JSONObject()
        .put("name", p.name).put("pre", p.preampDb.toDouble()).put("auto", p.autoPreamp).put("bands", bands(p.bands))

    fun presetFrom(o: JSONObject) = EqPreset(
        o.optString("name", "Perso"), o.optDouble("pre", 0.0).toFloat(),
        o.optBoolean("auto", true), o.optJSONArray("bands")?.let { bandsFrom(it) } ?: emptyList()
    )

    fun settings(s: AppSettings) = JSONObject()
        .put("dpBands", s.dpBands).put("favorFrequency", s.favorFrequency).put("frameMs", s.frameMs.toDouble())
        .put("limiterOn", s.limiterOn).put("limiterThresholdDb", s.limiterThresholdDb.toDouble())
 .put("globalSession", s.globalSession).put("perAppSessions", s.perAppSessions)
 .put("visualDelayMs", s.visualDelayMs).put("vizMode", s.vizMode).put("vizBars", s.vizBars)
        .put("vizSmoothing", s.vizSmoothing.toDouble()).put("vizGain", s.vizGain.toDouble())
        .put("vizPeaks", s.vizPeaks)

    fun settingsFrom(o: JSONObject): AppSettings {
        val d = AppSettings()
 return AppSettings(
            dpBands = o.optInt("dpBands", d.dpBands),
     favorFrequency = o.optBoolean("favorFrequency", d.favorFrequency),
     frameMs = o.optDouble("frameMs", d.frameMs.toDouble()).toFloat(),
     limiterOn = o.optBoolean("limiterOn", d.limiterOn),
            limiterThresholdDb = o.optDouble("limiterThresholdDb", d.limiterThresholdDb.toDouble()).toFloat(),
     globalSession = o.optBoolean("globalSession", d.globalSession),
     perAppSessions = o.optBoolean("perAppSessions", d.perAppSessions),
     visualDelayMs = o.optInt("visualDelayMs", d.visualDelayMs),
            vizMode = o.optInt("vizMode", d.vizMode),
     vizBars = o.optInt("vizBars", d.vizBars),
     vizSmoothing = o.optDouble("vizSmoothing", d.vizSmoothing.toDouble()).toFloat(),
            vizGain = o.optDouble("vizGain", d.vizGain.toDouble()).toFloat(),
     vizPeaks = o.optBoolean("vizPeaks", d.vizPeaks),
 )
    }
}