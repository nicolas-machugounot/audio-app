@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.parameq.app

// =====================================================================
// ParamEQ — refonte UI (plan v2)
// Couches DSP / données NON modifiées : Store, Dsp, EqService, VizEngine,
// Calibrator, BtInfo, AutoEq, Presets, NowPlayingTracker, VisualizerView.
// Aucune dépendance ajoutée : icônes dessinées en vecteurs, navigation
// sans navigation-compose.
// =====================================================================

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.*

// =====================================================================
// 1. Design tokens
// =====================================================================
private object P {
    // Échelle de surfaces (5 niveaux) — le visualiseur vit sur S1, pas sur du noir pur
    val S0 = Color(0xFF0B0C10)
    val S1 = Color(0xFF12141A)
    val S2 = Color(0xFF1A1D25)
    val S3 = Color(0xFF242832)
    val S4 = Color(0xFF2E3340)

    // Cyan = uniquement « actif / sélectionné / action »
    val Action = Color(0xFF00E5FF)
    val OnAction = Color(0xFF00252B)

    val Text1 = Color(0xFFECEEF2)
    val Text2 = Color(0xFFA3A9B6)     // ≥ 4.5:1 sur toutes les surfaces
    val Outline = Color(0xFF6A7080)   // ≥ 3:1 sur S0–S2 (pistes inactives, contours)
    val Warn = Color(0xFFFFB74D)
    val Err = Color(0xFFFF5252)
}

/** Chiffres tabulaires : les valeurs ne « sautent » pas pendant un réglage fin. */
private val Mono = TextStyle(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum")

// Teinte = fréquence (graves chauds → aigus bleus). Aucun cyan dans la rampe.
private val RampStops = listOf(
    20f to Color(0xFFFF6B4A),
    200f to Color(0xFFE8479A),
    1000f to Color(0xFFB04DF0),
    5000f to Color(0xFF6B6CFF),
    20000f to Color(0xFF4C8DFF),
)

fun freqColor(f: Float): Color {
    val p = freqToPos(f.coerceIn(20f, 20000f))
    for (i in 0 until RampStops.lastIndex) {
        val a = freqToPos(RampStops[i].first)
 val b = freqToPos(RampStops[i + 1].first)
        if (p <= b) return lerp(RampStops[i].second, RampStops[i + 1].second, ((p - a) / (b - a)).coerceIn(0f, 1f))
    }
    return RampStops.last().second
}

private fun rampBrush(startX: Float, endX: Float, alpha: Float = 1f): Brush {
    val stops = RampStops.map { (f, c) -> freqToPos(f) to c.copy(alpha = alpha) }.toTypedArray()
    return Brush.horizontalGradient(*stops, startX = startX, endX = endX)
}

@Composable
fun ParamEqTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
     primary = P.Action, onPrimary = P.OnAction,
     secondary = P.Action, onSecondary = P.OnAction,
     background = P.S0, onBackground = P.Text1,
     surface = P.S0, onSurface = P.Text1,
     surfaceVariant = P.S2, onSurfaceVariant = P.Text2,
     surfaceContainerLowest = P.S0, surfaceContainerLow = P.S1,
     surfaceContainer = P.S1, surfaceContainerHigh = P.S2, surfaceContainerHighest = P.S3,
     secondaryContainer = P.S3, onSecondaryContainer = P.Text1,
     outline = P.Outline, outlineVariant = P.S4,
     error = P.Err,
        ),
        content = content,
    )
}

// =====================================================================
// 2. Icônes (vecteurs intégrés : pas de glyphes texte, pas de dépendance)
// =====================================================================
private object Ic {
    private fun v(path: String, evenOdd: Boolean = false) = ImageVector.Builder(
        defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
    ).addPath(
        pathData = addPathNodes(path),
        pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
        fill = SolidColor(Color.Black),
    ).build()

    val Play by lazy { v("M8 5v14l11-7z") }
    val Pause by lazy { v("M6 19h4V5H6v14zm8-14v14h4V5h-4z") }
    val Next by lazy { v("M6 18l8.5-6L6 6v12zM16 6v12h2V6h-2z") }
    val Prev by lazy { v("M6 6h2v12H6zm3.5 6l8.5 6V6z") }
    val Add by lazy { v("M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z") }
    val Remove by lazy { v("M19 13H5v-2h14v2z") }
    val Delete by lazy { v("M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z") }
    val Check by lazy { v("M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z") }
    val DropDown by lazy { v("M7 10l5 5 5-5z") }
    val ExpandMore by lazy { v("M16.59 8.59L12 13.17 7.41 8.59 6 10l6 6 6-6z") }
    val ExpandLess by lazy { v("M12 8l-6 6 1.41 1.41L12 10.83l4.59 4.58L18 14z") }
    val ChevronRight by lazy { v("M10 6L8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z") }
    val Back by lazy { v("M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z") }
    val More by lazy { v("M12 8c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z") }
    val Tune by lazy { v("M3 17v2h6v-2H3zM3 5v2h10V5H3zm10 16v-2h8v-2h-8v-2h-2v6h2zM7 9v2H3v2h4v2h2V9H7zm14 4v-2H11v2h10zm-6-4h2V7h4V5h-4V3h-2v6z") }
    val Music by lazy { v("M12 3v10.55c-.59-.34-1.27-.55-2-.55-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4V7h4V3h-6z") }
    val Headphones by lazy { v("M12 1c-4.97 0-9 4.03-9 9v7c0 1.66 1.34 3 3 3h3v-8H5v-2c0-3.87 3.13-7 7-7s7 3.13 7 7v2h-4v8h3c1.66 0 3-1.34 3-3v-7c0-4.97-4.03-9-9-9z") }
    val Settings by lazy {
 v(
     "M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58c.18-.14.23-.41.12-.61l-1.92-3.32c-.12-.22-.37-.29-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54c-.04-.24-.24-.41-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96c-.22-.08-.47 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.64.07.94l-2.03 1.58c-.18.14-.23.41-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22.07-.47-.12-.61l-2.01-1.58zM12 15.6c-1.98 0-3.6-1.62-3.6-3.6s1.62-3.6 3.6-3.6 3.6 1.62 3.6 3.6-1.62 3.6-3.6 3.6z",
            evenOdd = true,
        )
    }
}

// =====================================================================
// 3. Activité
// =====================================================================
/** Incrémenté à chaque onResume : remplace le polling de 2 s pour rafraîchir les autorisations. */
object AppEvents { val resumed = MutableStateFlow(0) }

/** Vrai dans la version « full », faux dans « standard » (lu sans casser la compilation si le champ n'existe pas). */
val notifListenerAvailable: Boolean by lazy {
    runCatching {
        Class.forName("com.parameq.app.BuildConfig").getField("HAS_NOTIFICATION_LISTENER").getBoolean(null)
    }.getOrDefault(true)
}

class MainActivity : ComponentActivity() {
    private val viz = VizEngine()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
 enableEdgeToEdge(
     statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
     navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
 setContent {
     ParamEqTheme {
  Surface(Modifier.fillMaxSize(), color = P.S0) { AppRoot(viz) }
     }
        }
    }

    override fun onResume() {
 super.onResume()
        AppEvents.resumed.value = AppEvents.resumed.value + 1
        if (hasNotificationAccess(this)) NowPlayingTracker.start(this)
    }

    override fun onDestroy() {
        viz.stop()
        super.onDestroy()
    }
}

// =====================================================================
// 4. Utilitaires (signatures inchangées)
// =====================================================================
fun Context.hasPerm(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

fun Context.openSettings(action: String, data: Uri? = null) {
    runCatching { startActivity(Intent(action).apply { if (data != null) setData(data) }) }
        .onFailure { runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) } }
}

fun fmtHz(f: Float) = if (f >= 1000) "%.2f kHz".format(f / 1000) else "%.0f Hz".format(f)
fun fmtTime(ms: Long) = "%d:%02d".format(ms / 60000, (ms / 1000) % 60)
fun freqToPos(f: Float) = (ln(f / 20f) / ln(1000f)).coerceIn(0f, 1f)
fun posToFreq(p: Float): Float { val f = 20f * 1000f.pow(p); return if (f < 1000) f.roundToInt().toFloat() else (f / 10).roundToInt() * 10f }
fun qToPos(q: Float) = (ln(q / 0.1f) / ln(200f)).coerceIn(0f, 1f)   // Q de 0,1 à 20
fun posToQ(p: Float) = (0.1f * 200f.pow(p) * 100).roundToInt() / 100f
fun r1(v: Float) = (v * 10).roundToInt() / 10f

/** Accepte « 1,2 », « 1.2 », « 1.2k ». */
fun parseNum(s: String): Float? {
    val c = s.trim().replace(',', '.').replace(" ", "")
    val k = c.endsWith("k", ignoreCase = true)
    return (if (k) c.dropLast(1) else c).toFloatOrNull()?.let { if (k) it * 1000f else it }
}

private fun balText(b: Float) = when {
    abs(b) < 0.01f -> "Centre"
    b < 0 -> "G %.0f %%".format(-b * 100)
    else -> "D %.0f %%".format(b * 100)
}

// =====================================================================
// 5. Composants partagés
// =====================================================================
@Composable
fun Small(t: String, color: Color = P.Text2) = Text(t, fontSize = 12.sp, lineHeight = 16.sp, color = color)

@Composable
fun SectionHeader(t: String) = Text(
    t, style = MaterialTheme.typography.titleSmall, color = P.Text2,
    modifier = Modifier.padding(top = 20.dp, bottom = 6.dp).semantics { heading() },
)

@Composable
fun Group(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(P.S1)
        .padding(horizontal = 16.dp, vertical = 8.dp),
    content = content,
)

@Composable
fun InfoRow(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(k, Modifier.weight(0.45f), color = P.Text2, fontSize = 13.sp)
 Text(v, Modifier.weight(0.55f), color = P.Text1, fontSize = 13.sp)
    }
}

@Composable
fun switchColors() = SwitchDefaults.colors(
    checkedThumbColor = P.OnAction, checkedTrackColor = P.Action, checkedBorderColor = P.Action,
    uncheckedThumbColor = P.Text2, uncheckedTrackColor = P.S3, uncheckedBorderColor = P.Outline,
)

@Composable
fun sliderColors(accent: Color = P.Action) = SliderDefaults.colors(
    thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = P.Outline,
    activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
)

@Composable
fun SettingRow(
    title: String, subtitle: String? = null, onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
     .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
     .padding(vertical = 8.dp),
 verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
     Text(title, style = MaterialTheme.typography.bodyLarge, color = P.Text1)
     subtitle?.let { Small(it) }
        }
        if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
    }
}

@Composable
fun SwitchRow(label: String, v: Boolean, subtitle: String? = null, on: (Boolean) -> Unit) {
    Row(
 Modifier.fillMaxWidth().heightIn(min = 56.dp)
     .toggleable(value = v, role = Role.Switch, onValueChange = on)
     .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
 Column(Modifier.weight(1f)) {
     Text(label, style = MaterialTheme.typography.bodyLarge, color = P.Text1)
     subtitle?.let { Small(it) }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = v, onCheckedChange = null, colors = switchColors())
    }
}

@Composable
fun CollapsibleSection(
    title: String, summary: String? = null, initiallyOpen: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var open by rememberSaveable(title) { mutableStateOf(initiallyOpen) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp)
         .clickable(onClickLabel = if (open) "Replier" else "Déplier") { open = !open }
  .semantics { stateDescription = if (open) "déplié" else "replié" },
     verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
         Text(title, style = MaterialTheme.typography.titleSmall, color = P.Text1)
         summary?.let { Small(it) }
     }
     Icon(if (open) Ic.ExpandLess else Ic.ExpandMore, null, tint = P.Text2)
        }
        AnimatedVisibility(open) {
     Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
 }
    }
}

/** Choix exclusif : sélection = couleur d'action + coche (pas seulement une teinte). */
@Composable
fun <T> OptionGroup(label: String?, options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        label?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = P.Text2, modifier = Modifier.padding(bottom = 6.dp)) }
        FlowRow(
     Modifier.selectableGroup(),
     horizontalArrangement = Arrangement.spacedBy(8.dp),
     verticalArrangement = Arrangement.spacedBy(8.dp),
 ) {
     options.forEach { (name, v) ->
  val sel = v == selected
  val shape = RoundedCornerShape(24.dp)
  Row(
      Modifier.heightIn(min = 48.dp).clip(shape)
   .background(if (sel) P.Action else Color.Transparent)
          .border(1.dp, if (sel) P.Action else P.Outline, shape)
   .selectable(selected = sel, role = Role.RadioButton, onClick = { onSelect(v) })
   .padding(horizontal = 14.dp),
      verticalAlignment = Alignment.CenterVertically,
         ) {
      if (sel) {
   Icon(Ic.Check, null, Modifier.size(18.dp), tint = P.OnAction)
          Spacer(Modifier.width(6.dp))
      }
      Text(name, style = MaterialTheme.typography.labelLarge, color = if (sel) P.OnAction else P.Text1)
         }
            }
        }
    }
}

/** Bouton 48 dp : un appui = un pas, appui long = répétition qui accélère. */
@Composable
fun RepeatIconButton(icon: ImageVector, desc: String, enabled: Boolean = true, action: () -> Unit) {
    val current by rememberUpdatedState(action)
    Box(
 Modifier.size(48.dp).clip(CircleShape)
     .semantics {
         role = Role.Button
         contentDescription = desc
  if (enabled) onClick(label = desc, action = { current(); true })
     }
     .pointerInput(enabled) {
  if (!enabled) return@pointerInput
         coroutineScope {
      awaitEachGesture {
   awaitFirstDown()
   current()
   val job = launch {
       delay(420)
       var d = 90L
       while (isActive) { current(); delay(d); d = max(30L, d - 6) }
   }
   waitForUpOrCancellation()
   job.cancel()
      }
         }
     },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(P.S3), contentAlignment = Alignment.Center) {
     Icon(icon, null, Modifier.size(20.dp), tint = if (enabled) P.Text1 else P.Outline)
        }
    }
}

class ValueEdit(val unit: String, val initial: String, val apply: (Float) -> Unit)

/** Ligne de réglage unique pour toute l'appli : libellé | valeur (touchable pour saisir) / − curseur +. */
@Composable
fun ValueStepper(
    label: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit, onMinus: () -> Unit, onPlus: () -> Unit,
    accent: Color = P.Action, edit: ValueEdit? = null,
) {
    var typing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
     Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = P.Text2)
            Text(
  valueText,
  style = MaterialTheme.typography.titleMedium.merge(Mono),
         color = P.Text1,
         modifier = Modifier.clip(RoundedCornerShape(8.dp))
      .then(if (edit != null) Modifier.clickable(onClickLabel = "Saisir la valeur") { typing = true } else Modifier)
      .padding(horizontal = 8.dp, vertical = 6.dp),
     )
 }
        Row(verticalAlignment = Alignment.CenterVertically) {
     RepeatIconButton(Ic.Remove, "Diminuer $label", action = onMinus)
     Slider(
  value = value.coerceIn(range.start, range.endInclusive),
         onValueChange = onChange, valueRange = range, colors = sliderColors(accent),
  modifier = Modifier.weight(1f).semantics { contentDescription = label; stateDescription = valueText },
            )
     RepeatIconButton(Ic.Add, "Augmenter $label", action = onPlus)
        }
    }
    if (typing && edit != null) TypeValueDialog(label, edit) { typing = false }
}

@Composable
fun TypeValueDialog(label: String, edit: ValueEdit, onClose: () -> Unit) {
    var t by remember { mutableStateOf(edit.initial) }
    var err by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
 title = { Text(label) },
 text = {
     OutlinedTextField(
  value = t, onValueChange = { t = it; err = false }, singleLine = true, isError = err,
  suffix = { Text(edit.unit) },
         keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
         supportingText = if (err) ({ Text("Valeur invalide") }) else null,
     )
        },
        confirmButton = {
            TextButton(onClick = {
         val v = parseNum(t)
         if (v == null) err = true else { edit.apply(v); onClose() }
     }) { Text("OK") }
        },
 dismissButton = { TextButton(onClick = onClose) { Text("Annuler") } },
    )
}

/** Bandeau d'une ligne + aide repliable (remplace les murs de texte). */
@Composable
fun PermissionBanner(
    text: String, action: String, onAction: () -> Unit,
    help: (@Composable ColumnScope.() -> Unit)? = null,
) {
    var open by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(P.S2)
     .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
     Box(Modifier.size(8.dp).clip(CircleShape).background(P.Warn))
     Spacer(Modifier.width(10.dp))
     Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = P.Text1)
     TextButton(onClick = onAction) { Text(action) }
        }
 if (help != null) {
            Row(
  Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable { open = !open },
  verticalAlignment = Alignment.CenterVertically,
     ) {
         Spacer(Modifier.width(18.dp))
         Text("Option grisée ou introuvable ?", Modifier.weight(1f), fontSize = 13.sp, color = P.Text2)
         Icon(if (open) Ic.ExpandLess else Ic.ExpandMore, null, tint = P.Text2)
     }
            AnimatedVisibility(open) {
  Column(Modifier.padding(start = 18.dp, end = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = help)
     }
        }
    }
}

@Composable
fun StatChip(text: String, live: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
     .clickable(onClickLabel = "Détails du moteur", onClick = onClick)
     .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
 Box(Modifier.size(10.dp).clip(CircleShape).background(if (live) P.Action else P.Outline))
 Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (live) P.Text1 else P.Text2)
    }
}

// =====================================================================
// 6. Racine : barre de navigation (rail ≥ 600 dp), Synchro = écran secondaire
// =====================================================================
@Composable
fun AppRoot(viz: VizEngine) {
    var dest by rememberSaveable { mutableIntStateOf(0) }
    var sync by rememberSaveable { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    BackHandler(enabled = sync) { sync = false }

    val dests = listOf(
        "Égaliseur" to Ic.Tune, "Lecture" to Ic.Music,
        "Casque" to Ic.Headphones, "Réglages" to Ic.Settings,
    )

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        Scaffold(
     containerColor = P.S0,
            snackbarHost = { SnackbarHost(snack) },
     bottomBar = {
         if (!wide && !sync) NavigationBar(containerColor = P.S1) {
      dests.forEachIndexed { i, (label, icon) ->
   NavigationBarItem(
       selected = dest == i, onClick = { dest = i },
       icon = { Icon(icon, null) }, label = { Text(label, maxLines = 1) },
       colors = NavigationBarItemDefaults.colors(
    selectedIconColor = P.OnAction, indicatorColor = P.Action,
    selectedTextColor = P.Action,
    unselectedIconColor = P.Text2, unselectedTextColor = P.Text2,
       ),
   )
      }
         }
     },
        ) { pad ->
     Row(Modifier.fillMaxSize().padding(pad)) {
  if (wide && !sync) NavigationRail(containerColor = P.S1, windowInsets = WindowInsets(0, 0, 0, 0)) {
      dests.forEachIndexed { i, (label, icon) ->
   NavigationRailItem(
       selected = dest == i, onClick = { dest = i },
icon = { Icon(icon, null) }, label = { Text(label) },
       colors = NavigationRailItemDefaults.colors(
           selectedIconColor = P.OnAction, indicatorColor = P.Action,
    selectedTextColor = P.Action,
    unselectedIconColor = P.Text2, unselectedTextColor = P.Text2,
),
   )
      }
  }
         Box(Modifier.weight(1f).fillMaxHeight()) {
      if (sync) SyncScreen(viz, onBack = { sync = false })
      else when (dest) {
          0 -> EqScreen(snack, wide)
   1 -> PlayerScreen(viz, onOpenSync = { sync = true })
   2 -> HeadsetScreen(onOpenSync = { sync = true })
          else -> SettingsScreen()
      }
  }
     }
        }
    }
}

// =====================================================================
// 7. Égaliseur : la courbe EST l'écran
// =====================================================================
@Composable
fun EqScreen(snack: SnackbarHostState, wide: Boolean) {
    val ctx = LocalContext.current
    val eq by Store.eq.collectAsState()
    val running by Store.serviceRunning.collectAsState()
    val status by Store.engineStatus.collectAsState()
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    var sel by rememberSaveable { mutableIntStateOf(0) }
    var dialog by rememberSaveable { mutableIntStateOf(0) } // 1 sauver · 2 importer · 3 préréglages · 4 moteur
    var menu by remember { mutableStateOf(false) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { EqService.start(ctx) }

    val bands = eq.bands
    val selIdx = if (bands.isEmpty()) -1 else sel.coerceIn(0, bands.lastIndex)

    fun toggleEngine() {
        when {
     running -> EqService.stop(ctx)
     Build.VERSION.SDK_INT >= 33 && !ctx.hasPerm(Manifest.permission.POST_NOTIFICATIONS) ->
         notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
     else -> EqService.start(ctx)
        }
    }

    fun setBand(i: Int, nb: ParamBand) {
        Store.updateEq { s -> s.copy(bands = s.bands.toMutableList().also { l -> if (i in l.indices) l[i] = nb }) }
    }

    fun addBand(nb: ParamBand) {
        if (bands.size >= MAX_BANDS) return
        sel = bands.size
        Store.updateEq { s -> s.copy(bands = (s.bands + nb).take(MAX_BANDS)) }
    }

    fun deleteBand(i: Int) {
        val removed = bands.getOrNull(i) ?: return
        Store.updateEq { s -> s.copy(bands = s.bands.filterIndexed { j, _ -> j != i }) }
        sel = (i - 1).coerceAtLeast(0)
        scope.launch {
     snack.currentSnackbarData?.dismiss()
     val r = snack.showSnackbar("Bande ${i + 1} supprimée", actionLabel = "Annuler", duration = SnackbarDuration.Short)
     if (r == SnackbarResult.ActionPerformed) {
  Store.updateEq { s ->
      s.copy(bands = s.bands.toMutableList().also { it.add(i.coerceAtMost(it.size), removed) }.take(MAX_BANDS))
         }
         sel = i
     }
 }
    }

    Column(Modifier.fillMaxSize()) {
        // ---- En-tête : préréglage (titre touchable) · statut moteur · interrupteur EQ · menu ----
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 0.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
     Row(
         Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
      .clickable(onClickLabel = "Choisir un préréglage") { dialog = 3 }
      .padding(horizontal = 8.dp),
         verticalAlignment = Alignment.CenterVertically,
     ) {
  Column(Modifier.weight(1f, fill = false)) {
      Small("Préréglage")
      Text(eq.presetName, style = MaterialTheme.typography.titleMedium, color = P.Text1, maxLines = 1, overflow = TextOverflow.Ellipsis)
         }
         Icon(Ic.DropDown, null, tint = P.Text2)
     }
     StatChip(if (running) "En marche" else "Arrêté", running) { dialog = 4 }
     Switch(
         checked = eq.enabled,
  onCheckedChange = { v -> Store.updateEq { it.copy(enabled = v) } },
         colors = switchColors(),
         modifier = Modifier.semantics { contentDescription = "Égaliseur activé" },
     )
     Box {
         IconButton(onClick = { menu = true }) { Icon(Ic.More, "Plus d'actions", tint = P.Text1) }
  DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
      DropdownMenuItem(text = { Text("Sauvegarder le préréglage") }, onClick = { menu = false; dialog = 1 })
      DropdownMenuItem(text = { Text("Importer AutoEQ") }, onClick = { menu = false; dialog = 2 })
      DropdownMenuItem(text = { Text("Copier (format AutoEQ)") }, onClick = {
          menu = false
   clip.setText(AnnotatedString(AutoEq.export(eq)))
          scope.launch { snack.showSnackbar("Profil copié dans le presse-papiers") }
      })
         }
            }
        }
 if (!running) Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
     PermissionBanner("Moteur arrêté : l'EQ n'est pas appliqué", "Démarrer", { toggleEngine() })
        }

        val onSelect: (Int) -> Unit = { sel = it }
        val onAdd: (ParamBand) -> Unit = { addBand(it) }
 val onChange: (Int, ParamBand) -> Unit = { i, b -> setBand(i, b) }

        if (wide) Row(Modifier.fillMaxSize()) {
            EqCurveEditor(eq, selIdx, onSelect, onAdd, onChange, Modifier.weight(1f).fillMaxHeight().padding(12.dp))
     EqPanel(
         eq, selIdx, onSelect, { addBand(ParamBand()) }, onChange, { deleteBand(it) },
  Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
     )
        } else {
     EqCurveEditor(eq, selIdx, onSelect, onAdd, onChange, Modifier.fillMaxWidth().weight(0.47f).padding(horizontal = 8.dp, vertical = 4.dp))
     EqPanel(
         eq, selIdx, onSelect, { addBand(ParamBand()) }, onChange, { deleteBand(it) },
  Modifier.fillMaxWidth().weight(0.53f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
     )
 }
    }

    when (dialog) {
 1 -> SaveDialog(eq) { dialog = 0 }
        2 -> ImportDialog { dialog = 0 }
        3 -> PresetSheet(eq.presetName) { dialog = 0 }
        4 -> AlertDialog(
     onDismissRequest = { dialog = 0 },
     title = { Text("Moteur audio") },
     text = {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text(if (running) "Le moteur applique l'égaliseur à toute la sortie audio." else "Le moteur est arrêté : aucun traitement n'est appliqué.")
      Small(status)
         }
            },
     confirmButton = { TextButton(onClick = { toggleEngine(); dialog = 0 }) { Text(if (running) "Arrêter le moteur" else "Démarrer") } },
     dismissButton = { TextButton(onClick = { dialog = 0 }) { Text("Fermer") } },
 )
    }
}

@Composable
fun EqPanel(
    eq: EqState, selIdx: Int,
    onSelect: (Int) -> Unit, onAddDefault: () -> Unit,
    onChange: (Int, ParamBand) -> Unit, onDelete: (Int) -> Unit,
    modifier: Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
 BandChipRow(eq.bands, selIdx, onSelect, onAddDefault)
 if (selIdx >= 0) BandEditor(selIdx, eq.bands[selIdx], onChange = { onChange(selIdx, it) }, onDelete = { onDelete(selIdx) })
 else Small("Aucune bande. Touche la courbe pour en ajouter une à l'endroit voulu.")
        OutputSection(eq)
        Spacer(Modifier.height(8.dp))
    }
}

// ---------- Courbe interactive ----------
private const val CURVE_RANGE = 18f

private class CurveGeo(w: Float, h: Float, d: Float) {
    val l = 40f * d
    val r = w - 12f * d
    val t = 12f * d
    val b = h - 24f * d
    fun x(f: Float) = l + freqToPos(f.coerceIn(20f, 20000f)) * (r - l)
    fun freqAt(px: Float) = posToFreq(((px - l) / (r - l)).coerceIn(0f, 1f))
    fun y(db: Float) = t + (1f - (db.coerceIn(-CURVE_RANGE, CURVE_RANGE) + CURVE_RANGE) / (2 * CURVE_RANGE)) * (b - t)
    fun dbAt(py: Float) = r1(CURVE_RANGE - (py - t) / (b - t) * 2 * CURVE_RANGE).coerceIn(-CURVE_RANGE, CURVE_RANGE)
}

private fun nodeDb(b: ParamBand) = if (b.type.usesGain) b.gain else 0f

private fun nearestNode(bands: List<ParamBand>, g: CurveGeo, o: Offset, radius: Float): Int {
    var best = -1
    var bestD = radius
    bands.forEachIndexed { i, b ->
        val d = hypot(g.x(b.freq) - o.x, g.y(nodeDb(b)) - o.y)
        if (d <= bestD) { bestD = d; best = i }
    }
    return best
}

@Composable
fun EqCurveEditor(
    eq: EqState, selected: Int,
    onSelect: (Int) -> Unit, onAdd: (ParamBand) -> Unit, onChange: (Int, ParamBand) -> Unit,
    modifier: Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer()
    // Pendant un glissement, la bande est modifiée en mémoire (fluide) et écrite dans Store ~16×/s.
    var drag by remember { mutableStateOf<Pair<Int, ParamBand>?>(null) }
    val bands = remember(eq.bands, drag) {
 val d = drag
        if (d == null) eq.bands else eq.bands.toMutableList().also { if (d.first in it.indices) it[d.first] = d.second }
    }
    val active = remember(bands) { bands.filter { it.enabled } }
    val pts = remember(active) { FloatArray(240) { i -> Dsp.curveDb(active, 20.0 * 1000.0.pow(i / 239.0)).toFloat() } }

    val latestBands by rememberUpdatedState(bands)
    val sel by rememberUpdatedState(onSelect)
    val add by rememberUpdatedState(onAdd)
    val change by rememberUpdatedState(onChange)

    val axisStyle = TextStyle(color = P.Text2, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
    val nodeStyle = TextStyle(color = P.S0, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    val tagStyle = TextStyle(color = P.Text1, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
    val hintStyle = TextStyle(color = P.Text2, fontSize = 14.sp)

    Canvas(
 modifier
     .clip(RoundedCornerShape(16.dp))
            .background(P.S1)
     .semantics {
         contentDescription = "Courbe d'égalisation, ${active.size} bandes actives. " +
      "Utilise les pastilles et l'éditeur de bande en dessous pour modifier."
     }
     .pointerInput(Unit) {
  detectTapGestures(onTap = { o ->
      val g = CurveGeo(size.width.toFloat(), size.height.toFloat(), density)
      val i = nearestNode(latestBands, g, o, 28.dp.toPx())
      if (i >= 0) sel(i)
      else if (latestBands.size < MAX_BANDS) add(ParamBand().copy(freq = g.freqAt(o.x), gain = g.dbAt(o.y)))
         })
            }
     .pointerInput(Unit) {
         var idx = -1
         var lastCommit = 0L
  var lastDb = 0f
         fun finish() {
      val d = drag
      if (d != null) change(d.first, d.second)
      drag = null
      idx = -1
  }
         detectDragGestures(
      onDragStart = { o ->
   val g = CurveGeo(size.width.toFloat(), size.height.toFloat(), density)
   idx = nearestNode(latestBands, g, o, 32.dp.toPx())
          if (idx >= 0) {
       sel(idx)
       drag = idx to latestBands[idx]
       lastDb = nodeDb(latestBands[idx])
          }
      },
      onDragEnd = { finish() },
      onDragCancel = { finish() },
      onDrag = { ch, _ ->
          val cur = drag?.second
          if (idx >= 0 && cur != null) {
       ch.consume()
       val g = CurveGeo(size.width.toFloat(), size.height.toFloat(), density)
       val p = ch.position
       val nb = if (cur.type.usesGain) cur.copy(freq = g.freqAt(p.x), gain = g.dbAt(p.y))
       else cur.copy(freq = g.freqAt(p.x))
       if (nb.type.usesGain && (lastDb >= 0f) != (nb.gain >= 0f)) {
    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) // passage par 0 dB
       }
       lastDb = nodeDb(nb)
       drag = idx to nb
       val now = System.currentTimeMillis()
       if (now - lastCommit > 60) { lastCommit = now; change(idx, nb) }
          }
      },
         )
            },
    ) {
        val g = CurveGeo(size.width, size.height, density)
        val thin = 1.dp.toPx()

        // Grille dB + libellés
 listOf(-12f, -6f, 0f, 6f, 12f).forEach { d ->
     drawLine(Color.White.copy(alpha = if (d == 0f) 0.30f else 0.08f), Offset(g.l, g.y(d)), Offset(g.r, g.y(d)), thin)
     val txt = if (d > 0) "+${d.toInt()}" else "${d.toInt()}"
     val m = measurer.measure(txt, axisStyle)
            drawText(m, topLeft = Offset(g.l - m.size.width - 6.dp.toPx(), g.y(d) - m.size.height / 2f))
        }
 // Grille fréquences + libellés
        listOf(50f to "50", 100f to "100", 200f to "200", 500f to "500", 1000f to "1k", 2000f to "2k", 5000f to "5k", 10000f to "10k").forEach { (f, s) ->
     drawLine(Color.White.copy(alpha = 0.08f), Offset(g.x(f), g.t), Offset(g.x(f), g.b), thin)
     val m = measurer.measure(s, axisStyle)
     drawText(m, topLeft = Offset(g.x(f) - m.size.width / 2f, g.b + 4.dp.toPx()))
        }

        // Courbe + remplissage, teinte = fréquence
        val line = Path()
        val fill = Path()
        val zero = g.y(0f)
        for (i in pts.indices) {
     val px = g.l + i * (g.r - g.l) / (pts.size - 1)
     val py = g.y(pts[i])
     if (i == 0) { line.moveTo(px, py); fill.moveTo(px, zero); fill.lineTo(px, py) }
            else { line.lineTo(px, py); fill.lineTo(px, py) }
        }
        fill.lineTo(g.r, zero); fill.close()
        drawPath(fill, rampBrush(g.l, g.r, 0.22f))
        drawPath(line, rampBrush(g.l, g.r), style = Stroke(width = 2.5.dp.toPx(), join = StrokeJoin.Round))

        // Nœuds (désactivés = pointillés)
 bands.forEachIndexed { i, b ->
     val c = Offset(g.x(b.freq), g.y(nodeDb(b)))
     val col = freqColor(b.freq)
     val rad = 10.dp.toPx()
     if (b.enabled) {
  drawCircle(col, rad, c)
  val m = measurer.measure("${i + 1}", nodeStyle)
         drawText(m, topLeft = Offset(c.x - m.size.width / 2f, c.y - m.size.height / 2f))
     } else {
         drawCircle(
      col.copy(alpha = 0.7f), rad, c,
      style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))),
         )
            }
     if (i == selected) drawCircle(P.Action, rad + 5.dp.toPx(), c, style = Stroke(2.dp.toPx()))
        }

 // Étiquette de valeur de la bande sélectionnée
        bands.getOrNull(selected)?.let { b ->
     val c = Offset(g.x(b.freq), g.y(nodeDb(b)))
     val txt = if (b.type.usesGain) "${fmtHz(b.freq)} · ${"%+.1f".format(b.gain)} dB" else fmtHz(b.freq)
     val m = measurer.measure(txt, tagStyle)
     val pad = 6.dp.toPx()
     val w = m.size.width + 2 * pad
     val h = m.size.height + pad
     val x = (c.x - w / 2).coerceIn(g.l, g.r - w)
     val above = c.y - 22.dp.toPx() - h
     val y = if (above > g.t) above else c.y + 22.dp.toPx()
     drawRoundRect(P.S3, Offset(x, y), Size(w, h), CornerRadius(8.dp.toPx()))
     drawText(m, topLeft = Offset(x + pad, y + pad / 2))
 }

        if (bands.isEmpty()) {
     val m = measurer.measure("Touche la courbe pour ajouter une bande", hintStyle)
     drawText(m, topLeft = Offset((size.width - m.size.width) / 2f, g.y(6f)))
 }
    }
}

// ---------- Pastilles de bandes ----------
@Composable
fun BandChipRow(bands: List<ParamBand>, selected: Int, onSelect: (Int) -> Unit, onAdd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
 horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
 bands.forEachIndexed { i, b ->
     val c = freqColor(b.freq)
     val isSel = i == selected
     Box(
         Modifier.size(48.dp)
      .selectable(selected = isSel, role = Role.Tab, onClick = { onSelect(i) })
      .semantics { contentDescription = "Bande ${i + 1}, ${fmtHz(b.freq)}" + if (b.enabled) "" else ", désactivée" },
         contentAlignment = Alignment.Center,
     ) {
         Box(
      Modifier.size(44.dp)
   .then(if (isSel) Modifier.border(2.dp, P.Action, CircleShape) else Modifier)
          .padding(4.dp).clip(CircleShape)
          .background(if (b.enabled) c else P.S3)
   .then(if (!b.enabled) Modifier.border(1.5.dp, c, CircleShape) else Modifier),
      contentAlignment = Alignment.Center,
  ) {
      Text("${i + 1}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = if (b.enabled) P.S0 else c)
         }
     }
        }
        if (bands.size < MAX_BANDS) Box(
     Modifier.size(48.dp).clip(CircleShape)
         .clickable(onClickLabel = "Ajouter une bande", onClick = onAdd)
  .semantics { contentDescription = "Ajouter une bande" },
     contentAlignment = Alignment.Center,
 ) {
     Box(Modifier.size(36.dp).border(1.dp, P.Outline, CircleShape), contentAlignment = Alignment.Center) {
         Icon(Ic.Add, null, tint = P.Text1)
     }
 }
        Spacer(Modifier.width(6.dp))
 Small("${bands.size}/$MAX_BANDS")
    }
}

// ---------- Éditeur de la bande sélectionnée ----------
@Composable
fun BandEditor(i: Int, b: ParamBand, onChange: (ParamBand) -> Unit, onDelete: () -> Unit) {
    val c = freqColor(b.freq)
    var menu by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(P.S2)
     .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
     Box(Modifier.size(12.dp).clip(CircleShape).background(c))
     Spacer(Modifier.width(8.dp))
     Text("Bande ${i + 1}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = P.Text1)
     Switch(
  checked = b.enabled, onCheckedChange = { onChange(b.copy(enabled = it)) }, colors = switchColors(),
         modifier = Modifier.semantics { contentDescription = "Bande ${i + 1} active" },
     )
     IconButton(onClick = onDelete) { Icon(Ic.Delete, "Supprimer la bande ${i + 1}", tint = P.Text2) }
 }
        Box(Modifier.padding(end = 8.dp)) {
     OutlinedButton(
         onClick = { menu = true },
         border = BorderStroke(1.dp, P.Outline),
         contentPadding = PaddingValues(start = 14.dp, end = 8.dp),
         modifier = Modifier.heightIn(min = 48.dp),
     ) {
         Text("Type : ${b.type.label}", color = P.Text1)
  Spacer(Modifier.width(4.dp))
         Icon(Ic.DropDown, null, tint = P.Text2)
     }
     DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
         FilterType.entries.forEach { t ->
      DropdownMenuItem(
          text = { Text(t.label) },
   onClick = { menu = false; onChange(b.copy(type = t)) },
          leadingIcon = { if (t == b.type) Icon(Ic.Check, null, tint = P.Action) else Spacer(Modifier.size(24.dp)) },
      )
         }
     }
        }
 Column(Modifier.padding(end = 8.dp)) {
     ValueStepper(
  "Fréquence", fmtHz(b.freq), freqToPos(b.freq), 0f..1f,
         onChange = { onChange(b.copy(freq = posToFreq(it))) },
         onMinus = { onChange(b.copy(freq = (b.freq / 1.0293f).coerceAtLeast(20f))) },   // −1/24 d'octave
  onPlus = { onChange(b.copy(freq = (b.freq * 1.0293f).coerceAtMost(20000f))) },
  accent = c,
  edit = ValueEdit("Hz", "%.0f".format(b.freq)) { v -> onChange(b.copy(freq = v.coerceIn(20f, 20000f))) },
     )
     if (b.type.usesGain) ValueStepper(
  "Gain", "%+.1f dB".format(b.gain), b.gain, -24f..24f,
         onChange = { onChange(b.copy(gain = r1(it))) },
  onMinus = { onChange(b.copy(gain = r1((b.gain - 0.1f).coerceAtLeast(-24f)))) },
  onPlus = { onChange(b.copy(gain = r1((b.gain + 0.1f).coerceAtMost(24f)))) },
         accent = c,
         edit = ValueEdit("dB", "%.1f".format(b.gain)) { v -> onChange(b.copy(gain = r1(v.coerceIn(-24f, 24f)))) },
     )
     ValueStepper(
         "Q", "%.2f".format(b.q), qToPos(b.q), 0f..1f,
         onChange = { onChange(b.copy(q = posToQ(it))) },
         onMinus = { onChange(b.copy(q = ((b.q - 0.05f).coerceAtLeast(0.1f) * 100).roundToInt() / 100f)) },
         onPlus = { onChange(b.copy(q = ((b.q + 0.05f).coerceAtMost(20f) * 100).roundToInt() / 100f)) },
         accent = c,
         edit = ValueEdit("", "%.2f".format(b.q)) { v -> onChange(b.copy(q = (v.coerceIn(0.1f, 20f) * 100).roundToInt() / 100f)) },
     )
        }
    }
}

// ---------- Sortie : préampli, anti-saturation, balance (replié) ----------
@Composable
fun OutputSection(eq: EqState) {
    val eff = remember(eq) { Dsp.effectivePreamp(eq) }
    val bal = balText(eq.balance)
    CollapsibleSection("Sortie", "Préampli %+.1f dB%s · Balance %s".format(eff, if (eq.autoPreamp) " (auto)" else "", bal)) {
        ValueStepper(
     "Préampli", "%+.1f dB".format(eq.preampDb), eq.preampDb, -24f..12f,
            onChange = { v -> Store.updateEq { it.copy(preampDb = r1(v)) } },
     onMinus = { Store.updateEq { it.copy(preampDb = r1((it.preampDb - 0.1f).coerceAtLeast(-24f))) } },
     onPlus = { Store.updateEq { it.copy(preampDb = r1((it.preampDb + 0.1f).coerceAtMost(12f))) } },
     edit = ValueEdit("dB", "%.1f".format(eq.preampDb)) { v -> Store.updateEq { it.copy(preampDb = r1(v.coerceIn(-24f, 12f))) } },
        )
 SwitchRow("Anti-saturation auto", eq.autoPreamp, "Gain réellement appliqué : %+.1f dB".format(eff)) { v ->
            Store.updateEq { it.copy(autoPreamp = v) }
        }
        ValueStepper(
     "Balance", bal, eq.balance, -1f..1f,
     onChange = { v -> Store.updateEq { it.copy(balance = (v * 100).roundToInt() / 100f) } },
     onMinus = { Store.updateEq { it.copy(balance = (((it.balance - 0.01f) * 100).roundToInt() / 100f).coerceAtLeast(-1f)) } },
     onPlus = { Store.updateEq { it.copy(balance = (((it.balance + 0.01f) * 100).roundToInt() / 100f).coerceAtMost(1f)) } },
        )
    }
}

// ---------- Préréglages ----------
private fun loadPreset(p: EqPreset) = Store.updateEq {
    it.copy(bands = p.bands.take(MAX_BANDS), preampDb = p.preampDb, autoPreamp = p.autoPreamp, presetName = p.name)
}

@Composable
fun PresetSheet(current: String, onClose: () -> Unit) {
    val user by Store.userPresets.collectAsState()
    var confirm by remember { mutableStateOf<EqPreset?>(null) }
    ModalBottomSheet(onDismissRequest = onClose, containerColor = P.S2) {
 LazyColumn(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            item { Box(Modifier.padding(horizontal = 24.dp)) { SectionHeader("Intégrés") } }
     items(Presets.builtIn) { p -> PresetRow(p.name, p.name == current, onClick = { loadPreset(p); onClose() }) }
     if (user.isNotEmpty()) {
  item { Box(Modifier.padding(horizontal = 24.dp)) { SectionHeader("Mes préréglages") } }
  items(user) { p ->
      PresetRow(p.name, p.name == current, onClick = { loadPreset(p); onClose() }, onDelete = { confirm = p })
         }
     }
 }
    }
    confirm?.let { p ->
        AlertDialog(
     onDismissRequest = { confirm = null },
     title = { Text("Supprimer « ${p.name} » ?") },
     text = { Text("Ce préréglage sera définitivement supprimé.") },
     confirmButton = { TextButton(onClick = { Store.deletePreset(p.name); confirm = null }) { Text("Supprimer", color = P.Err) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Annuler") } },
 )
    }
}

@Composable
private fun PresetRow(name: String, selected: Boolean, onClick: () -> Unit, onDelete: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(start = 24.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
 if (selected) Icon(Ic.Check, "Actif", tint = P.Action) else Spacer(Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
 Text(name, Modifier.weight(1f), color = P.Text1, maxLines = 1, overflow = TextOverflow.Ellipsis)
 if (onDelete != null) IconButton(onClick = onDelete) { Icon(Ic.Delete, "Supprimer $name", tint = P.Text2) }
    }
}

@Composable
fun SaveDialog(eq: EqState, onClose: () -> Unit) {
    var name by remember { mutableStateOf(eq.presetName) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Sauvegarder le préréglage") },
        text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nom") }, singleLine = true) },
        confirmButton = {
            TextButton(onClick = {
         val n = name.trim()
         if (n.isNotEmpty()) {
      Store.savePreset(EqPreset(n, eq.preampDb, eq.autoPreamp, eq.bands))
      Store.updateEq { it.copy(presetName = n) }
  }
  onClose()
     }) { Text("Sauvegarder") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Annuler") } },
    )
}

@Composable
fun ImportDialog(onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("AutoEQ") }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
 onDismissRequest = onClose,
        title = { Text("Importer AutoEQ") },
 text = {
     Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
  Small("Colle le contenu du fichier « ParametricEQ.txt » de ton casque (autoeq.app).")
  OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nom") }, singleLine = true)
  OutlinedTextField(
      value = text, onValueChange = { text = it; err = null },
      label = { Text("Preamp: … / Filter 1: ON PK Fc …") },
      isError = err != null,
      modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 220.dp),
  )
         err?.let { Small(it, P.Err) }
     }
        },
        confirmButton = {
     TextButton(onClick = {
         val p = AutoEq.parse(text, name.ifBlank { "AutoEQ" })
         if (p == null) err = "Aucun filtre reconnu."
  else { Store.savePreset(p); loadPreset(p); onClose() }
     }) { Text("Importer") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Annuler") } },
    )
}

// =====================================================================
// 8. Lecture : le visualiseur EST l'écran
// =====================================================================
@Composable
fun PlayerScreen(viz: VizEngine, onOpenSync: () -> Unit) {
    val ctx = LocalContext.current
    val np by Store.nowPlaying.collectAsState()
    val st by Store.settings.collectAsState()
    val resumed by AppEvents.resumed.collectAsState()
    var mic by remember { mutableStateOf(ctx.hasPerm(Manifest.permission.RECORD_AUDIO)) }
    val notif = remember(resumed) { hasNotificationAccess(ctx) }
    var vizErr by remember { mutableStateOf<String?>(null) }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { mic = it }

    LaunchedEffect(resumed) { mic = ctx.hasPerm(Manifest.permission.RECORD_AUDIO) }
    LaunchedEffect(notif) { if (notif) NowPlayingTracker.start(ctx) }
    if (mic) DisposableEffect(Unit) {
        vizErr = viz.start()
        onDispose { viz.stop() }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
        if (notifListenerAvailable && !notif) {
     PermissionBanner(
  "Titre en cours indisponible", "Activer",
  { ctx.openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
     ) {
  Small("Sur Android 13 et plus, l'option peut être grisée :", P.Text1)
         Small("1. Ouvre les infos de l'appli (bouton ci-dessous).")
  Small("2. Touche le menu à trois points, en haut à droite.")
         Small("3. Choisis « Autoriser les paramètres restreints ».")
         Small("4. Reviens activer ParamEQ dans « Accès aux notifications ».")
         TextButton(onClick = {
      ctx.openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
         }) { Text("Infos de l'appli") }
     }
     Spacer(Modifier.height(8.dp))
        }

        Box(
     Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(P.S1),
     contentAlignment = Alignment.Center,
        ) {
     if (mic) {
  VisualizerView(viz, st, Modifier.fillMaxSize().padding(12.dp))
         vizErr?.let { Box(Modifier.align(Alignment.TopStart).padding(12.dp)) { Small(it, P.Err) } }
     } else {
         Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Icon(Ic.Music, null, Modifier.size(40.dp), tint = P.Text2)
      Text(
          "Pour dessiner le son qui sort du téléphone, Android exige l'autorisation « micro ». Rien n'est enregistré.",
   color = P.Text1, style = MaterialTheme.typography.bodyMedium,
      )
      Button(onClick = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Autoriser le visualiseur") }
  }
     }
 }

        if (mic) FlowRow(
     Modifier.fillMaxWidth().padding(top = 8.dp),
     horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
     Box(Modifier.weight(1f, fill = false)) {
  OptionGroup(null, listOf("Barres" to 0, "Onde" to 1, "Cercle" to 2), st.vizMode) { v ->
      Store.updateSettings { it.copy(vizMode = v) }
         }
     }
     AssistChip(
         onClick = onOpenSync,
         label = { Text("Délai visuel ${st.visualDelayMs} ms · Régler") },
         border = BorderStroke(1.dp, P.Outline),
         modifier = Modifier.heightIn(min = 48.dp).padding(top = 4.dp),
     )
 }

 NowPlayingStrip(np)
    }
}

@Composable
fun NowPlayingStrip(np: NowPlaying) {
    var pos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(np) { while (true) { pos = np.currentPosition(); delay(500) } }
    val on = np.active
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        if (on && np.durationMs > 0) {
            LinearProgressIndicator(
         progress = { (pos.toFloat() / np.durationMs).coerceIn(0f, 1f) },
         color = P.Action, trackColor = P.S3,
  modifier = Modifier.fillMaxWidth().height(3.dp).semantics {
      contentDescription = "Position"; stateDescription = "${fmtTime(pos)} sur ${fmtTime(np.durationMs)}"
  },
     )
 }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
     val art = np.art
     if (on && art != null) Image(
         bitmap = art.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
         modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
            ) else Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(P.S3), contentAlignment = Alignment.Center) {
         Icon(Ic.Music, null, tint = P.Text2)
     }
     Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
         Text(
      if (on) np.title.ifBlank { "—" } else "Aucune lecture",
      style = MaterialTheme.typography.titleSmall, color = P.Text1, maxLines = 1, overflow = TextOverflow.Ellipsis,
  )
         Text(
      if (on) listOf(np.artist, np.app).filter { it.isNotBlank() }.joinToString(" · ") else "Lance Spotify, YouTube…",
      fontSize = 12.sp, color = P.Text2, maxLines = 1, overflow = TextOverflow.Ellipsis,
         )
            }
     IconButton(onClick = { NowPlayingTracker.prev() }, enabled = on) { Icon(Ic.Prev, "Piste précédente") }
            IconButton(onClick = { NowPlayingTracker.toggle() }, enabled = on) {
  Icon(if (np.playing) Ic.Pause else Ic.Play, if (np.playing) "Pause" else "Lecture")
     }
     IconButton(onClick = { NowPlayingTracker.next() }, enabled = on) { Icon(Ic.Next, "Piste suivante") }
        }
    }
}

// =====================================================================
// 9. Casque
// =====================================================================
@Composable
fun HeadsetScreen(onOpenSync: () -> Unit) {
    val ctx = LocalContext.current
    val st by Store.settings.collectAsState()
    val resumed by AppEvents.resumed.collectAsState()
    var bt by remember { mutableStateOf<BtInfo.Result?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var codec by rememberSaveable { mutableIntStateOf(4) }
    var rate by rememberSaveable { mutableIntStateOf(0x2) }
    var bits by rememberSaveable { mutableIntStateOf(0x2) }
    var ldac by rememberSaveable { mutableLongStateOf(1000L) }
    var granted by remember { mutableStateOf(Build.VERSION.SDK_INT < 31 || ctx.hasPerm(Manifest.permission.BLUETOOTH_CONNECT)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(resumed) { granted = Build.VERSION.SDK_INT < 31 || ctx.hasPerm(Manifest.permission.BLUETOOTH_CONNECT) }
    LaunchedEffect(granted, resumed) { if (granted) BtInfo.query(ctx) { bt = it } }
    val outputs = remember { audioOutputInfo(ctx) }
    val isSony = bt?.lines?.any { (_, v) ->
 v.contains("Sony", true) || v.contains("WH-1000", true) || v.contains("WF-1000", true)
    } == true

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        SectionHeader("Casque connecté")
        Group {
     if (!granted) {
  Text("Pour lire le codec et le débit du casque, autorise « Appareils à proximité ».", color = P.Text1, fontSize = 14.sp)
  TextButton(onClick = { launcher.launch(Manifest.permission.BLUETOOTH_CONNECT) }) { Text("Autoriser") }
     } else {
         bt?.error?.let { Small(it, P.Warn) }
         bt?.lines?.forEach { (k, v) -> InfoRow(k, v) }
         TextButton(onClick = { BtInfo.query(ctx) { bt = it } }) { Text("Actualiser") }
     }
        }

        Spacer(Modifier.height(12.dp))
        Group {
     SettingRow(
         "Synchronisation visuelle", "Délai actuel : ${st.visualDelayMs} ms · à refaire après un changement de codec",
  onClick = onOpenSync,
         trailing = { Icon(Ic.ChevronRight, null, tint = P.Text2) },
     )
        }

        Spacer(Modifier.height(12.dp))
        Group {
     CollapsibleSection("Codec, fréquence et débit", "Expérimental · souvent réservé aux applis système") {
  OptionGroup("Codec", listOf("SBC" to 0, "AAC" to 1, "aptX" to 2, "aptX HD" to 3, "LDAC" to 4), codec) { codec = it }
         if (codec == 4) OptionGroup("Débit LDAC", listOf("990 kbps" to 1000L, "660 kbps" to 1001L, "330 kbps" to 1002L, "Adaptatif" to 1003L), ldac) { ldac = it }
         OptionGroup("Fréquence", listOf("44,1 kHz" to 0x1, "48 kHz" to 0x2, "96 kHz" to 0x8), rate) { rate = it }
         OptionGroup("Résolution", listOf("16 bits" to 0x1, "24 bits" to 0x2, "32 bits" to 0x4), bits) { bits = it }
         Button(enabled = granted, onClick = {
      if (Build.VERSION.SDK_INT >= 33) BtInfo.tryApply(ctx, codec, rate, bits, ldac) { msg = it }
      else msg = "Nécessite Android 13 ou plus. Utilise les options pour les développeurs."
  }) { Text("Appliquer") }
         msg?.let { Small(it, P.Text1) }
         Small("Si Android refuse, règle-le dans Options pour les développeurs › Audio Bluetooth. Introuvables ? Paramètres › À propos › touche 7 fois « Numéro de build ».")
         FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      OutlinedButton(onClick = { ctx.openSettings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) }, border = BorderStroke(1.dp, P.Outline)) { Text("Options développeur") }
      OutlinedButton(onClick = { ctx.openSettings(Settings.ACTION_BLUETOOTH_SETTINGS) }, border = BorderStroke(1.dp, P.Outline)) { Text("Bluetooth") }
         }
     }
     HorizontalDivider(color = P.S3)
     CollapsibleSection(if (isSony) "Conseils Sony WH-1000XM" else "Conseils casque Bluetooth") {
         val tips = buildList {
      if (isSony) {
   add("LDAC : dans l'appli Sony (Sound Connect), choisis « Priorité à la qualité sonore ».")
   add("LDAC 990 kbps peut couper en extérieur : 660 kbps ou Adaptatif sont plus stables.")
      }
      add("Laisse l'égaliseur du casque à plat pour que ParamEQ ait le contrôle total.")
      add("La latence change selon le codec : refais la synchronisation après chaque changement.")
      add("Pour une correction précise, importe le profil AutoEQ de ton modèle exact.")
         }
  tips.forEach { Text("• $it", fontSize = 14.sp, color = P.Text1) }
            }
     HorizontalDivider(color = P.S3)
     CollapsibleSection("Sortie audio du téléphone") {
  outputs.forEach { (k, v) -> InfoRow(k, v) }
     }
 }
        Spacer(Modifier.height(16.dp))
    }
}

// =====================================================================
// 10. Synchro : parcours guidé (écran secondaire)
// =====================================================================
@Composable
fun SyncScreen(viz: VizEngine, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val st by Store.settings.collectAsState()
    var mic by remember { mutableStateOf(ctx.hasPerm(Manifest.permission.RECORD_AUDIO)) }
    val cal = remember { Calibrator(ctx.applicationContext) }
    var mode by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var result by remember { mutableStateOf<Calibrator.Result?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var sysText by remember { mutableStateOf<String?>(null) }
    var sysVal by remember { mutableStateOf<Int?>(null) }
    var pending by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) { onDispose { cal.stop() } }
    LaunchedEffect(running) { while (running) { progress = cal.progress; delay(100) } }

    fun setDelay(v: Int) = Store.updateSettings { it.copy(visualDelayMs = v.coerceIn(0, 1500)) }
    fun stopRun() { cal.stop(); running = false }
    fun launch(m: Int) {
        result = null; err = null; mode = m
        if (m == 3) { cal.startLoop(); running = true; return }
        err = cal.start(useMic = m == 2) { r -> result = r; running = false }
        running = err == null
    }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
 mic = ok
        if (ok && pending != 0) launch(pending)
        if (!ok) err = "Autorisation micro refusée : nécessaire pour analyser le son qui sort du téléphone."
        pending = 0
    }
    // Le micro n'est demandé qu'au moment de choisir une méthode qui en a besoin.
    fun start(m: Int) {
 if (mic) launch(m) else { pending = m; micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Ic.Back, "Retour", tint = P.Text1) }
     Text("Synchronisation visuelle", style = MaterialTheme.typography.titleLarge, color = P.Text1, modifier = Modifier.semantics { heading() })
 }

        // Valeur épinglée
        Column(Modifier.fillMaxWidth().background(P.S1).padding(horizontal = 16.dp, vertical = 12.dp)) {
     Row(verticalAlignment = Alignment.Bottom) {
  Text("${st.visualDelayMs}", style = MaterialTheme.typography.displaySmall.merge(Mono), color = P.Action)
  Text(" ms", style = MaterialTheme.typography.titleMedium, color = P.Text2, modifier = Modifier.padding(bottom = 6.dp))
     }
     Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
         listOf(-10, -1, 1, 10).forEach { d ->
      OutlinedButton(
          onClick = { setDelay(st.visualDelayMs + d) },
   border = BorderStroke(1.dp, P.Outline),
   modifier = Modifier.weight(1f).heightIn(min = 48.dp),
          contentPadding = PaddingValues(0.dp),
      ) { Text(if (d > 0) "+$d" else "$d", style = Mono) }
         }
     }
            Slider(
         value = st.visualDelayMs.toFloat().coerceAtMost(800f),
         onValueChange = { setDelay(it.roundToInt()) }, valueRange = 0f..800f, colors = sliderColors(),
         modifier = Modifier.semantics { contentDescription = "Délai du visualiseur"; stateDescription = "${st.visualDelayMs} millisecondes" },
     )
     Small("Le Bluetooth retarde le son (souvent 150 à 300 ms selon le codec). Le visualiseur est retardé d'autant.")
        }

 // Mesure en cours = plein écran
 if (running && mode == 1) {
     Column(Modifier.weight(1f).fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
  Text("Tape la zone à chaque clic entendu, en rythme. Les 3 premiers sont ignorés.", color = P.Text1)
         Box(
      Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(P.S3)
          .border(2.dp, P.Action, RoundedCornerShape(20.dp))
          .semantics { contentDescription = "Zone de tapotement" }
          .pointerInput(Unit) {
       awaitEachGesture {
    val down = awaitFirstDown()
    // uptimeMillis = horloge monotone du système, même base que System.nanoTime()
    cal.tap(down.uptimeMillis * 1_000_000L)
       }
          },
      contentAlignment = Alignment.Center,
         ) { Text("TAPE ICI", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = P.Text1) }
  LinearProgressIndicator(progress = { progress }, color = P.Action, trackColor = P.S3, modifier = Modifier.fillMaxWidth())
  OutlinedButton(onClick = { stopRun() }, modifier = Modifier.fillMaxWidth()) { Text("Annuler") }
            }
        } else if (running && mode == 2) {
     Column(
         Modifier.weight(1f).fillMaxWidth().padding(24.dp),
         verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
  horizontalAlignment = Alignment.CenterHorizontally,
     ) {
         Text("Mesure en cours… ne bouge plus.", style = MaterialTheme.typography.titleMedium, color = P.Text1)
  LinearProgressIndicator(progress = { progress }, color = P.Action, trackColor = P.S3, modifier = Modifier.fillMaxWidth())
         OutlinedButton(onClick = { stopRun() }) { Text("Annuler") }
     }
 } else {
     Column(
         Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
  verticalArrangement = Arrangement.spacedBy(12.dp),
     ) {
         err?.let { Small(it, P.Err) }

         MethodCard("1", "Tapotement en rythme", "Recommandé · casque sur les oreilles, réduction de bruit permise") {
      Small("Coupe ta musique. 16 clics sont joués dans le casque : tape l'écran à chaque clic. Ne dépend pas du volume.")
      Button(onClick = { start(1) }) { Text("Commencer") }
  }

  MethodCard("2", "Alignement visuel", "Réglage fin, après le tapotement") {
      Small("Un clic est joué toutes les 0,8 s et le cercle s'allume avec le délai actuel. Ajuste −1 / +1 jusqu'à ce que flash et clic tombent ensemble.")
      Button(onClick = { if (running && mode == 3) stopRun() else start(3) }) {
          Text(if (running && mode == 3) "Arrêter" else "Commencer")
      }
      if (running && mode == 3) FlashView(viz, st.visualDelayMs, Modifier.fillMaxWidth().height(170.dp))
         }

         MethodCard("3", "Mesure au micro", "La plus précise · demande un peu de préparation") {
      Small("Un casque fermé à réduction de bruit laisse fuir très peu de son : il faut coller la source au micro.")
      Text(
   "1. Coupe la réduction de bruit.\n" +
       "2. Volume à ~70 %, pièce calme, musique coupée.\n" +
       "3. Plaque un écouteur sur le micro du bas du téléphone (près du port USB-C).\n" +
       "4. Lance la mesure et ne bouge plus pendant ~14 s.",
          fontSize = 14.sp, color = P.Text1,
      )
      Button(onClick = { start(2) }) { Text("Lancer la mesure") }
  }

  MethodCard("4", "Estimation Android", "Instantané · simple point de départ") {
      Small("Latence de sortie déclarée par le système (inclut souvent le Bluetooth).")
      Row(verticalAlignment = Alignment.CenterVertically) {
          OutlinedButton(onClick = {
       sysVal = Calibrator.systemLatencyMs()
       sysText = sysVal?.let { "$it ms" } ?: "Indisponible sur ce téléphone"
   }, border = BorderStroke(1.dp, P.Outline)) { Text("Estimer") }
   Spacer(Modifier.width(12.dp))
   sysText?.let { Text(it, Modifier.weight(1f), style = Mono, color = P.Text1) }
          sysVal?.let { v -> TextButton(onClick = { setDelay(v) }) { Text("Utiliser") } }
      }
  }
     }
 }
    }

    result?.let { r ->
        ModalBottomSheet(onDismissRequest = { result = null }, containerColor = P.S2) {
     Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
         if (r.count >= 4) {
      Text("${r.delayMs} ms", style = MaterialTheme.typography.displaySmall.merge(Mono), color = P.Action)
      Small("± ${r.spreadMs} ms · ${r.count} mesures")
         } else {
      Text("Mesure non concluante", style = MaterialTheme.typography.titleLarge, color = P.Text1)
         }
         Small(r.note, P.Text1)
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
      OutlinedButton(onClick = { val m = mode; result = null; start(m) }) { Text("Réessayer") }
      if (r.count >= 4) Button(onClick = { setDelay(r.delayMs); result = null }) { Text("Appliquer") }
  }
     }
        }
    }
}

@Composable
private fun MethodCard(n: String, title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(P.S1).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
 Row(verticalAlignment = Alignment.CenterVertically) {
     Box(Modifier.size(28.dp).clip(CircleShape).background(P.S3), contentAlignment = Alignment.Center) {
  Text(n, style = MaterialTheme.typography.labelLarge, color = P.Text1)
     }
     Spacer(Modifier.width(12.dp))
     Column {
  Text(title, style = MaterialTheme.typography.titleMedium, color = P.Text1, modifier = Modifier.semantics { heading() })
         Small(subtitle)
            }
        }
 content()
    }
}

@Composable
fun FlashView(viz: VizEngine, delayMs: Int, modifier: Modifier) {
    var level by remember { mutableFloatStateOf(0f) }
    DisposableEffect(Unit) {
 viz.start(asPlayed = true)
 onDispose { viz.stop() }
    }
    LaunchedEffect(delayMs) {
        while (true) {
     withFrameNanos { }
     val w = viz.waveAt(delayMs * 1_000_000L)
     if (w != null && w.isNotEmpty()) {
  var acc = 0.0
         for (b in w) { val x = (b.toInt() and 0xFF) - 128; acc += (x * x).toDouble() }
  val rms = sqrt(acc / w.size).toFloat()
  level = max(level * 0.85f, (rms / 30f).coerceIn(0f, 1f))
     } else level *= 0.85f
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.size(130.dp).clip(CircleShape).background(P.Action.copy(alpha = 0.08f + 0.92f * level)))
    }
}

// =====================================================================
// 11. Réglages + liste de configuration
// =====================================================================
@Composable
fun SettingsScreen() {
    val st by Store.settings.collectAsState()
    fun up(f: (AppSettings) -> AppSettings) = Store.updateSettings(f)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
 SectionHeader("Configuration")
 Group { SetupChecklist() }

        SectionHeader("Portée de l'égaliseur")
        Group {
     SwitchRow("Sortie globale", st.globalSession, "Toutes les applis, y compris YouTube et Instagram") { v -> up { it.copy(globalSession = v) } }
     SwitchRow("Sessions publiées par les applis", st.perAppSessions, "Spotify et lecteurs compatibles. Garde les deux activés.") { v -> up { it.copy(perAppSessions = v) } }
        }

 SectionHeader("Visualiseur")
        Group {
            OptionGroup("Nombre de barres", listOf(24, 48, 64, 96).map { "$it" to it }, st.vizBars) { v -> up { it.copy(vizBars = v) } }
     ValueStepper(
         "Lissage", "%.2f".format(st.vizSmoothing), st.vizSmoothing, 0f..0.95f,
         onChange = { v -> up { it.copy(vizSmoothing = (v * 100).roundToInt() / 100f) } },
         onMinus = { up { it.copy(vizSmoothing = ((it.vizSmoothing - 0.05f).coerceAtLeast(0f) * 100).roundToInt() / 100f) } },
  onPlus = { up { it.copy(vizSmoothing = ((it.vizSmoothing + 0.05f).coerceAtMost(0.95f) * 100).roundToInt() / 100f) } },
     )
     ValueStepper(
         "Sensibilité", "×%.1f".format(st.vizGain), st.vizGain, 0.3f..3f,
         onChange = { v -> up { it.copy(vizGain = r1(v)) } },
         onMinus = { up { it.copy(vizGain = r1((it.vizGain - 0.1f).coerceAtLeast(0.3f))) } },
         onPlus = { up { it.copy(vizGain = r1((it.vizGain + 0.1f).coerceAtMost(3f))) } },
            )
     SwitchRow("Afficher les crêtes", st.vizPeaks) { v -> up { it.copy(vizPeaks = v) } }
        }

        SectionHeader("Avancé")
        Group {
     CollapsibleSection(
         "Moteur DSP",
         "${st.dpBands} bandes internes · trame ${st.frameMs.roundToInt()} ms · limiteur ${if (st.limiterOn) "actif" else "coupé"}",
            ) {
         OptionGroup("Résolution de la courbe", listOf("32" to 32, "64" to 64, "96" to 96, "128" to 128), st.dpBands) { v -> up { it.copy(dpBands = v) } }
         OptionGroup("Priorité", listOf("Précision fréquentielle" to true, "Faible latence" to false), st.favorFrequency) { v -> up { it.copy(favorFrequency = v) } }
  OptionGroup("Taille de trame", listOf("5 ms" to 5f, "10 ms" to 10f, "20 ms" to 20f), st.frameMs) { v -> up { it.copy(frameMs = v) } }
  SwitchRow("Limiteur anti-saturation", st.limiterOn) { v -> up { it.copy(limiterOn = v) } }
         if (st.limiterOn) ValueStepper(
      "Seuil du limiteur", "%.1f dBFS".format(st.limiterThresholdDb), st.limiterThresholdDb, -12f..0f,
      onChange = { v -> up { it.copy(limiterThresholdDb = r1(v)) } },
      onMinus = { up { it.copy(limiterThresholdDb = r1((it.limiterThresholdDb - 0.1f).coerceAtLeast(-12f))) } },
      onPlus = { up { it.copy(limiterThresholdDb = r1((it.limiterThresholdDb + 0.1f).coerceAtMost(0f))) } },
  )
  Small("Plus de bandes internes = courbe plus fidèle aux filtres étroits, un peu plus de calcul. « Faible latence » réduit le retard ajouté par l'EQ.")
     }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
fun SetupChecklist() {
    val ctx = LocalContext.current
    val resumed by AppEvents.resumed.collectAsState()
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        AppEvents.resumed.value = AppEvents.resumed.value + 1
    }
    val postNotif = remember(resumed) { Build.VERSION.SDK_INT < 33 || ctx.hasPerm(Manifest.permission.POST_NOTIFICATIONS) }
    val listener = remember(resumed) { hasNotificationAccess(ctx) }
    val mic = remember(resumed) { ctx.hasPerm(Manifest.permission.RECORD_AUDIO) }
    val nearby = remember(resumed) { Build.VERSION.SDK_INT < 31 || ctx.hasPerm(Manifest.permission.BLUETOOTH_CONNECT) }
    val battery = remember(resumed) {
 ctx.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(ctx.packageName) == true
    }

    CheckRow("Notifications de l'appli", "Garde le moteur actif en arrière-plan", postNotif) {
        if (Build.VERSION.SDK_INT >= 33) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    if (notifListenerAvailable) CheckRow("Accès aux notifications", "Titre en cours (Spotify, YouTube…)", listener) {
        ctx.openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }
    CheckRow("Microphone", "Visualiseur et calibrage. Rien n'est enregistré.", mic) {
        permLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
    CheckRow("Appareils à proximité", "Lire le codec du casque", nearby) {
        if (Build.VERSION.SDK_INT >= 31) permLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
    }
    CheckRow("Batterie sans restriction", "Évite qu'Android coupe l'égaliseur", battery) {
 ctx.openSettings(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    }
    SettingRow(
        "Infos de l'appli", "Autorisations refusées, paramètres restreints",
        onClick = { ctx.openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)) },
 trailing = { Icon(Ic.ChevronRight, null, tint = P.Text2) },
    )
}

@Composable
private fun CheckRow(title: String, subtitle: String, ok: Boolean, onFix: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 6.dp)
     .semantics(mergeDescendants = true) { stateDescription = if (ok) "activé" else "à activer" },
 verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
     Text(title, style = MaterialTheme.typography.bodyLarge, color = P.Text1)
            Small(subtitle)
        }
 if (ok) Row(verticalAlignment = Alignment.CenterVertically) {
     Icon(Ic.Check, null, tint = P.Action)
     Spacer(Modifier.width(4.dp))
     Text("OK", color = P.Text2, style = MaterialTheme.typography.labelLarge)
 } else TextButton(onClick = onFix) { Text("Activer") }
    }
}