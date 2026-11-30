package com.parameq.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothCodecConfig
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.annotation.RequiresApi
import java.lang.reflect.InvocationTargetException

object BtInfo {
    data class Result(val lines: List<Pair<String, String>>, val error: String? = null)

    fun codecName(t: Int) = when (t) {
        0 -> "SBC"; 1 -> "AAC"; 2 -> "aptX"; 3 -> "aptX HD"; 4 -> "LDAC"; 5 -> "LC3"; 6 -> "Opus"
        else -> "Codec #$t"
    }

    private fun rateName(r: Int) = buildList {
        if (r and 0x1 != 0) add("44,1 kHz"); if (r and 0x2 != 0) add("48 kHz")
        if (r and 0x4 != 0) add("88,2 kHz"); if (r and 0x8 != 0) add("96 kHz")
        if (r and 0x10 != 0) add("176,4 kHz"); if (r and 0x20 != 0) add("192 kHz")
    }.joinToString().ifEmpty { "?" }

    private fun bitsName(b: Int) = buildList {
        if (b and 0x1 != 0) add("16 bits"); if (b and 0x2 != 0) add("24 bits"); if (b and 0x4 != 0) add("32 bits")
    }.joinToString().ifEmpty { "?" }

    private fun chName(c: Int) = when (c) { 1 -> "Mono"; 2 -> "Stéréo"; else -> "?" }

    private fun ldacName(v: Long) = when (v) {
        1000L -> "Qualité (990 kbps)"; 1001L -> "Normal (660 kbps)"
 1002L -> "Connexion (330 kbps)"; 1003L -> "Adaptatif (ABR)"; else -> "Par défaut"
    }

    private fun call(o: Any?, m: String): Any? = o?.let { it.javaClass.getMethod(m).invoke(it) }

    @SuppressLint("MissingPermission")
    private fun withA2dp(ctx: Context, onError: (String) -> Unit, block: (BluetoothA2dp, BluetoothDevice?) -> Unit) {
        try {
     val ad = ctx.getSystemService(BluetoothManager::class.java)?.adapter
     if (ad == null) { onError("Bluetooth indisponible"); return }
     if (!ad.isEnabled) { onError("Bluetooth désactivé"); return }
     val ok = ad.getProfileProxy(ctx.applicationContext, object : BluetoothProfile.ServiceListener {
  override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
      try {
   block(proxy as BluetoothA2dp, proxy.connectedDevices.firstOrNull())
      } catch (e: Throwable) {
          val c = (e as? InvocationTargetException)?.targetException ?: e
          onError("${c.javaClass.simpleName} : ${c.message}")
      } finally {
          runCatching { ad.closeProfileProxy(BluetoothProfile.A2DP, proxy) }
      }
         }
         override fun onServiceDisconnected(profile: Int) {}
            }, BluetoothProfile.A2DP)
     if (!ok) onError("Profil A2DP inaccessible")
        } catch (e: Throwable) {
            onError("${e.javaClass.simpleName} : ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    fun query(ctx: Context, cb: (Result) -> Unit) = withA2dp(ctx, { cb(Result(emptyList(), it)) }) { a2dp, dev ->
 if (dev == null) { cb(Result(emptyList(), "Aucun casque Bluetooth (A2DP) connecté")); return@withA2dp }
        val lines = mutableListOf<Pair<String, String>>()
 lines += "Appareil" to (runCatching { dev.name }.getOrNull() ?: dev.address)
        val status = a2dp.javaClass.getMethod("getCodecStatus", BluetoothDevice::class.java).invoke(a2dp, dev)
        if (status == null) { cb(Result(lines, "Android ne fournit pas l'état du codec")); return@withA2dp }
        val cfg = call(status, "getCodecConfig")
        if (cfg != null) {
            val type = (call(cfg, "getCodecType") as Number).toInt()
     lines += "Codec actif" to codecName(type)
     lines += "Fréquence" to rateName((call(cfg, "getSampleRate") as Number).toInt())
     lines += "Résolution" to bitsName((call(cfg, "getBitsPerSample") as Number).toInt())
            lines += "Canaux" to chName((call(cfg, "getChannelMode") as Number).toInt())
     if (type == 4) lines += "Débit LDAC" to ldacName((call(cfg, "getCodecSpecific1") as Number).toLong())
        }
        val caps = runCatching { call(status, "getCodecsSelectableCapabilities") }.getOrNull()
        val list: List<Any?> = when (caps) { is List<*> -> caps; is Array<*> -> caps.toList(); else -> emptyList() }
 val names = list.mapNotNull { c -> runCatching { codecName((call(c, "getCodecType") as Number).toInt()) }.getOrNull() }.distinct()
        if (names.isNotEmpty()) lines += "Codecs disponibles" to names.joinToString()
 cb(Result(lines))
    }

    /** Tentative de changement de codec. Souvent refusé (réservé aux applis système). */
    @RequiresApi(33)
    fun tryApply(ctx: Context, codec: Int, rate: Int, bits: Int, ldac: Long, cb: (String) -> Unit) =
 withA2dp(ctx, { cb("Refusé par Android : $it\n→ Utilise « Options pour les développeurs ».") }) { a2dp, dev ->
     if (dev == null) { cb("Aucun casque connecté"); return@withA2dp }
     val cfg = BluetoothCodecConfig.Builder()
  .setCodecType(codec)
         .setCodecPriority(BluetoothCodecConfig.CODEC_PRIORITY_HIGHEST)
         .setSampleRate(rate)
  .setBitsPerSample(bits)
  .setChannelMode(BluetoothCodecConfig.CHANNEL_MODE_STEREO)
         .setCodecSpecific1(if (codec == 4) ldac else 0L)
  .build()
     a2dp.javaClass.getMethod("setCodecConfigPreference", BluetoothDevice::class.java, BluetoothCodecConfig::class.java)
         .invoke(a2dp, dev, cfg)
     cb("Demande envoyée. Actualise dans 2–3 s pour vérifier (si rien ne change, Android l'a ignorée).")
        }
}

fun audioOutputInfo(ctx: Context): List<Pair<String, String>> {
    val am = ctx.getSystemService(AudioManager::class.java)
    val out = mutableListOf<Pair<String, String>>()
    out += "Fréquence du mixeur" to ((am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE) ?: "?") + " Hz")
    out += "Tampon de sortie" to ((am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER) ?: "?") + " échantillons")
    am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).forEach { d ->
        val type = when (d.type) {
     AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP"
     AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth LE Audio"
     AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Haut-parleur"
     AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Casque filaire"
     AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE -> "USB"
            else -> null
 } ?: return@forEach
 val rates = d.sampleRates.takeIf { it.isNotEmpty() }?.joinToString { "${it / 1000.0} k" } ?: "toutes"
        out += "$type (${d.productName})" to rates
    }
    return out
}