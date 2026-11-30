@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.parameq.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlin.math.*

private val Bg = Color(0xFF0E0F13)
private val CardBg = Color(0xFF1A1C23)
private val Accent = Color(0xFF00E5FF)
private val Accent2 = Color(0xFFD500F9)
private val Warn = Color(0xFFFFB74D)
private val Err = Color(0xFFFF5252)

class MainActivity : ComponentActivity() {
    private val viz = VizEngine()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
 setContent {
     MaterialTheme(colorScheme = darkColorScheme(primary = Accent, secondary = Accent2, background = Bg, surface = Bg)) {
         Surface(Modifier.fillMaxSize(), color = Bg) { AppRoot(viz) }
     }
 }
    }

    override fun onResume() {
        super.onResume()
 if (hasNotificationAccess(this)) NowPlayingTracker.start(this)
    }

    override fun onDestroy() {
 viz.stop()
 super.onDestroy()
    }
}

// ---------- Utilitaires ----------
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

@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = CardBg), modifier = Modifier.fillMaxWidth()) {
 Column(Modifier.padding(12.dp)) {
            Text(title, fontWeight = FontWeight.Bold, color = Accent)
     Spacer(Modifier.height(6.dp))
     content()
        }
    }
}

@Composable
fun SmallBtn(t: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(36.dp)) { Text(t, fontSize = 18.sp) }
}

@Composable
fun FineSlider(
    label: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit, onMinus: (() -> Unit)? = null, onPlus: (() -> Unit)? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
 Text(label, Modifier.width(56.dp), fontSize = 13.sp)
        onMinus?.let { SmallBtn("−", it) }
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f))
 onPlus?.let { SmallBtn("+", it) }
        Text(valueText, Modifier.width(80.dp), fontSize = 13.sp)
    }
}

@Composable
fun SwitchRow(label: String, v: Boolean, on: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
 Text(label, Modifier.weight(1f), fontSize = 14.sp)
        Switch(checked = v, onCheckedChange = on)
    }
}

@Composable
fun InfoRow(k: String, v: String) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Text(k, Modifier.width(150.dp), color = Color.Gray, fontSize = 13.sp)
        Text(v, fontSize = 13.sp)
    }
}

@Composable
fun <T> ChipRow(label: String, options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    Text(label, fontSize = 13.sp, color = Color.LightGray)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (n, v) -> FilterChip(selected = v == selected, onClick = { onSelect(v) }, label = { Text(n) }) }
    }
}

@Composable
fun Small(t: String, color: Color = Color.Gray) = Text(t, fontSize = 12.sp, color = color)

// ---------- Racine ----------
@Composable
fun AppRoot(viz: VizEngine) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("Égaliseur", "Lecture", "Casque", "Synchro", "Réglages")
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp, containerColor = Bg) {
     tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
 }
        Box(Modifier.weight(1f).fillMaxWidth()) {
     when (tab) {
         0 -> EqScreen()
         1 -> PlayerScreen(viz)
  2 -> HeadsetScreen()
         3 -> SyncScreen(viz)
  else -> SettingsScreen()
     }
 }
    }
}

// ---------- Égaliseur ----------
@Composable
fun EqScreen() {
    val ctx = LocalContext.current
    val eq by Store.eq.collectAsState()
    val running by Store.serviceRunning.collectAsState()
    val status by Store.engineStatus.collectAsState()
    var dialog by remember { mutableIntStateOf(0) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { EqService.start(ctx) }
    val effPre = remember(eq) { Dsp.effectivePreamp(eq) }

    LazyColumn(
        Modifier.fillMaxSize(),
 contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
     Row(verticalAlignment = Alignment.CenterVertically) {
         Button(onClick = {
      when {
          running -> EqService.stop(ctx)
          Build.VERSION.SDK_INT >= 33 && !ctx.hasPerm(Manifest.permission.POST_NOTIFICATIONS) ->
       notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
          else -> EqService.start(ctx)
      }
         }) { Text(if (running) "Arrêter le moteur" else "Démarrer le moteur") }
         Spacer(Modifier.weight(1f))
  Text("EQ")
         Spacer(Modifier.width(6.dp))
  Switch(checked = eq.enabled, onCheckedChange = { v -> Store.updateEq { it.copy(enabled = v) } })
            }
     Small(status)
        }
        item { EqCurve(eq, Modifier.fillMaxWidth().height(190.dp)) }
        item { PresetBar(eq, onSave = { dialog = 1 }, onImport = { dialog = 2 }) }
        item {
     Section("Préamplificateur & balance") {
  FineSlider("Préampli", "%+.1f dB".format(eq.preampDb), eq.preampDb, -24f..12f,
      { v -> Store.updateEq { it.copy(preampDb = r1(v)) } },
      { Store.updateEq { it.copy(preampDb = r1((it.preampDb - 0.1f).coerceAtLeast(-24f))) } },
      { Store.updateEq { it.copy(preampDb = r1((it.preampDb + 0.1f).coerceAtMost(12f))) } })
         Row(verticalAlignment = Alignment.CenterVertically) {
      Checkbox(checked = eq.autoPreamp, onCheckedChange = { v -> Store.updateEq { it.copy(autoPreamp = v) } })
      Text("Anti-saturation auto (compense le boost maximal)", fontSize = 13.sp)
         }
  Small("Gain réellement appliqué : %+.1f dB".format(effPre))
         val bal = when {
      abs(eq.balance) < 0.01f -> "Centre"
      eq.balance < 0 -> "G %.0f %%".format(-eq.balance * 100)
      else -> "D %.0f %%".format(eq.balance * 100)
         }
         FineSlider("Balance", bal, eq.balance, -1f..1f,
      { v -> Store.updateEq { it.copy(balance = (v * 100).roundToInt() / 100f) } },
      { Store.updateEq { it.copy(balance = ((it.balance - 0.01f) * 100).roundToInt() / 100f) } },
      { Store.updateEq { it.copy(balance = ((it.balance + 0.01f) * 100).roundToInt() / 100f) } })
     }
        }
 itemsIndexed(eq.bands) { i, b ->
     BandCard(i, b,
  onChange = { nb -> Store.updateEq { s -> s.copy(bands = s.bands.toMutableList().also { l -> if (i < l.size) l[i] = nb }) } },
         onDelete = { Store.updateEq { s -> s.copy(bands = s.bands.filterIndexed { j, _ -> j != i }) } })
        }
        item {
     OutlinedButton(
  enabled = eq.bands.size < MAX_BANDS,
         onClick = { Store.updateEq { it.copy(bands = it.bands + ParamBand()) } },
         modifier = Modifier.fillMaxWidth()
     ) { Text("+ Ajouter une bande (${eq.bands.size}/$MAX_BANDS)") }
        }
    }
    if (dialog == 1) SaveDialog(eq) { dialog = 0 }
    if (dialog == 2) ImportDialog { dialog = 0 }
}

@Composable
fun EqCurve(eq: EqState, modifier: Modifier) {
    val active = remember(eq.bands) { eq.bands.filter { it.enabled } }
    val pts = remember(active) { FloatArray(240) { i -> Dsp.curveDb(active, 20.0 * 1000.0.pow(i / 239.0)).toFloat() } }
    Canvas(modifier.clip(RoundedCornerShape(12.dp)).background(CardBg)) {
 val w = size.width
 val h = size.height
        val range = 18f
        fun x(f: Float) = ln(f / 20f) / ln(1000f) * w
        fun y(db: Float) = h / 2 - db.coerceIn(-range, range) / range * (h / 2 - 6f)
 listOf(-12f, -6f, 0f, 6f, 12f).forEach { d ->
     drawLine(Color.White.copy(alpha = if (d == 0f) 0.35f else 0.1f), Offset(0f, y(d)), Offset(w, y(d)))
 }
        listOf(50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f).forEach { f ->
     drawLine(Color.White.copy(alpha = 0.1f), Offset(x(f), 0f), Offset(x(f), h))
 }
        val p = Path()
 for (i in pts.indices) {
     val px = i * w / (pts.size - 1)
     val py = y(pts[i])
     if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
 }
        drawPath(p, Brush.horizontalGradient(listOf(Accent2, Accent)), style = Stroke(width = 4f))
 active.forEach { b ->
     val f = b.freq.coerceIn(20f, 20000f)
     drawCircle(Color.White, 8f, Offset(x(f), y(Dsp.curveDb(active, f.toDouble()).toFloat())))
        }
    }
}

@Composable
fun PresetBar(eq: EqState, onSave: () -> Unit, onImport: () -> Unit) {
    val user by Store.userPresets.collectAsState()
    val clip = LocalClipboardManager.current
    var open by remember { mutableStateOf(false) }
    Section("Préréglage : ${eq.presetName}") {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
     Box {
         OutlinedButton(onClick = { open = true }) { Text("Charger") }
         DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
      Presets.builtIn.forEach { p ->
   DropdownMenuItem(text = { Text(p.name) }, onClick = { open = false; loadPreset(p) })
      }
      if (user.isNotEmpty()) HorizontalDivider()
      user.forEach { p ->
   DropdownMenuItem(
text = { Text(p.name) },
       onClick = { open = false; loadPreset(p) },
trailingIcon = { Text("✕", Modifier.clickable { Store.deletePreset(p.name) }.padding(6.dp)) }
   )
      }
  }
     }
     OutlinedButton(onClick = onSave) { Text("Sauver") }
     OutlinedButton(onClick = onImport) { Text("Importer AutoEQ") }
     OutlinedButton(onClick = { clip.setText(AnnotatedString(AutoEq.export(eq))) }) { Text("Copier") }
        }
    }
}

private fun loadPreset(p: EqPreset) = Store.updateEq {
    it.copy(bands = p.bands.take(MAX_BANDS), preampDb = p.preampDb, autoPreamp = p.autoPreamp, presetName = p.name)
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
     }) { Text("OK") }
 },
        dismissButton = { TextButton(onClick = onClose) { Text("Annuler") } }
    )
}

@Composable
fun ImportDialog(onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("AutoEQ") }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Importer AutoEQ / EqualizerAPO") },
        text = {
     Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
         Small("Colle le contenu du fichier « ParametricEQ.txt » de ton casque (ex. Sony WH-1000XM4/XM5 sur autoeq.app).")
         OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nom") }, singleLine = true)
         OutlinedTextField(
      value = text, onValueChange = { text = it },
      label = { Text("Preamp: … / Filter 1: ON PK Fc …") },
      modifier = Modifier.fillMaxWidth().height(180.dp)
  )
  err?.let { Small(it, Err) }
            }
        },
 confirmButton = {
     TextButton(onClick = {
  val p = AutoEq.parse(text, name.ifBlank { "AutoEQ" })
         if (p == null) err = "Aucun filtre reconnu."
         else {
      Store.savePreset(p)
      loadPreset(p)
      onClose()
         }
     }) { Text("Importer") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Annuler") } }
    )
}

@Composable
fun BandCard(i: Int, b: ParamBand, onChange: (ParamBand) -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Card(colors = CardDefaults.cardColors(containerColor = CardBg)) {
 Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
     Row(verticalAlignment = Alignment.CenterVertically) {
  Checkbox(checked = b.enabled, onCheckedChange = { onChange(b.copy(enabled = it)) })
         Text("Bande ${i + 1}", fontWeight = FontWeight.Bold)
         Spacer(Modifier.weight(1f))
  Box {
      TextButton(onClick = { menu = true }) { Text(b.type.label) }
      DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
   FilterType.entries.forEach { t ->
       DropdownMenuItem(text = { Text(t.label) }, onClick = { menu = false; onChange(b.copy(type = t)) })
   }
      }
  }
         TextButton(onClick = onDelete) { Text("✕") }
     }
     FineSlider("Fréq.", fmtHz(b.freq), freqToPos(b.freq), 0f..1f,
  { onChange(b.copy(freq = posToFreq(it))) },
         { onChange(b.copy(freq = (b.freq / 1.0293f).coerceAtLeast(20f))) },   // −1/24 d'octave
         { onChange(b.copy(freq = (b.freq * 1.0293f).coerceAtMost(20000f))) })
     if (b.type.usesGain) FineSlider("Gain", "%+.1f dB".format(b.gain), b.gain, -24f..24f,
         { onChange(b.copy(gain = r1(it))) },
         { onChange(b.copy(gain = r1((b.gain - 0.1f).coerceAtLeast(-24f)))) },
  { onChange(b.copy(gain = r1((b.gain + 0.1f).coerceAtMost(24f)))) })
     FineSlider("Q", "%.2f".format(b.q), qToPos(b.q), 0f..1f,
         { onChange(b.copy(q = posToQ(it))) },
         { onChange(b.copy(q = ((b.q - 0.05f).coerceAtLeast(0.1f) * 100).roundToInt() / 100f)) },
         { onChange(b.copy(q = ((b.q + 0.05f).coerceAtMost(20f) * 100).roundToInt() / 100f)) })
        }
    }
}

// ---------- Lecture + visualiseur ----------
@Composable
fun PlayerScreen(viz: VizEngine) {
    val ctx = LocalContext.current
    val np by Store.nowPlaying.collectAsState()
    val st by Store.settings.collectAsState()
    var mic by remember { mutableStateOf(ctx.hasPerm(Manifest.permission.RECORD_AUDIO)) }
    var notif by remember { mutableStateOf(hasNotificationAccess(ctx)) }
    var vizErr by remember { mutableStateOf<String?>(null) }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { mic = it }

    LaunchedEffect(Unit) {
        if (!mic) micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    LaunchedEffect(Unit) {
        while (true) {
     notif = hasNotificationAccess(ctx)
     if (notif) NowPlayingTracker.start(ctx)
     delay(2000)
 }
    }
    if (mic) DisposableEffect(Unit) {
 vizErr = viz.start()
        onDispose { viz.stop() }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (!notif) Section("Accès aux notifications requis") {
     Text("Pour afficher le titre en cours (Spotify, YouTube, Instagram…), active ParamEQ dans « Accès aux notifications ».", fontSize = 13.sp)
     Small("Android 13+ : si l'option est grisée → Infos de l'appli > ⋮ > « Autoriser les paramètres restreints ».", Warn)
     Button(onClick = { ctx.openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }) { Text("Ouvrir les réglages") }
 }
        NowPlayingCard(np)
        if (!mic) Section("Visualiseur") {
            Text("Android exige la permission « micro » pour analyser le son qui sort du téléphone. Rien n'est enregistré.", fontSize = 13.sp)
     Button(onClick = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Autoriser") }
 } else {
     VisualizerView(viz, st, Modifier.fillMaxWidth().height(280.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black))
     vizErr?.let { Small(it, Err) }
     Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
  listOf("Barres", "Onde", "Cercle").forEachIndexed { i, s ->
      FilterChip(selected = st.vizMode == i, onClick = { Store.updateSettings { it.copy(vizMode = i) } }, label = { Text(s) })
         }
     }
     Small("Délai visuel appliqué : ${st.visualDelayMs} ms (réglable dans l'onglet Synchro)")
 }
    }
}

@Composable
fun NowPlayingCard(np: NowPlaying) {
    var pos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(np) { while (true) { pos = np.currentPosition(); delay(250) } }
    Section(if (np.active) "En lecture · ${np.app}" else "Aucune lecture détectée") {
 Row(verticalAlignment = Alignment.CenterVertically) {
     val art = np.art
            if (art != null) Image(
         bitmap = art.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
  modifier = Modifier.size(84.dp).clip(RoundedCornerShape(10.dp))
     )
     else Box(Modifier.size(84.dp).clip(RoundedCornerShape(10.dp)).background(Brush.linearGradient(listOf(Accent2, Accent))))
     Spacer(Modifier.width(12.dp))
     Column(Modifier.weight(1f)) {
  Text(np.title.ifBlank { "—" }, fontWeight = FontWeight.Bold, maxLines = 2)
         Text(np.artist, color = Color.LightGray, maxLines = 1)
  Small(np.album)
     }
        }
        if (np.durationMs > 0) {
     Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(progress = { (pos.toFloat() / np.durationMs).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
     Row {
         Small(fmtTime(pos)); Spacer(Modifier.weight(1f)); Small(fmtTime(np.durationMs))
     }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
     TextButton(onClick = { NowPlayingTracker.prev() }) { Text("⏮", fontSize = 26.sp) }
     TextButton(onClick = { NowPlayingTracker.toggle() }) { Text(if (np.playing) "⏸" else "▶", fontSize = 26.sp) }
     TextButton(onClick = { NowPlayingTracker.next() }) { Text("⏭", fontSize = 26.sp) }
 }
    }
}

// ---------- Casque ----------
@Composable
fun HeadsetScreen() {
    val ctx = LocalContext.current
    var bt by remember { mutableStateOf<BtInfo.Result?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var codec by remember { mutableIntStateOf(4) }
    var rate by remember { mutableIntStateOf(0x2) }
    var bits by remember { mutableIntStateOf(0x2) }
    var ldac by remember { mutableLongStateOf(1000L) }
    var granted by remember {
 mutableStateOf(Build.VERSION.SDK_INT < 31 || ctx.hasPerm(Manifest.permission.BLUETOOTH_CONNECT))
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(granted) { if (granted) BtInfo.query(ctx) { bt = it } }
    val outputs = remember { audioOutputInfo(ctx) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Section("Casque Bluetooth") {
            if (!granted) {
         Text("Permission « Appareils à proximité » nécessaire pour lire le codec.", fontSize = 13.sp)
         Button(onClick = { launcher.launch(Manifest.permission.BLUETOOTH_CONNECT) }) { Text("Autoriser") }
     } else {
         bt?.error?.let { Small(it, Warn) }
  bt?.lines?.forEach { (k, v) -> InfoRow(k, v) }
  OutlinedButton(onClick = { BtInfo.query(ctx) { bt = it } }) { Text("Actualiser") }
     }
        }
        Section("Codec, fréquence & débit (expérimental)") {
     Small("Android réserve normalement ce réglage aux applis système. ParamEQ essaie ; si c'est refusé, passe par les Options pour les développeurs (section « Audio Bluetooth »).")
     ChipRow("Codec", listOf("SBC" to 0, "AAC" to 1, "aptX" to 2, "aptX HD" to 3, "LDAC" to 4), codec) { codec = it }
     if (codec == 4) ChipRow("Débit LDAC", listOf("990 kbps" to 1000L, "660 kbps" to 1001L, "330 kbps" to 1002L, "Adaptatif" to 1003L), ldac) { ldac = it }
     ChipRow("Fréquence", listOf("44,1 kHz" to 0x1, "48 kHz" to 0x2, "96 kHz" to 0x8), rate) { rate = it }
     ChipRow("Résolution", listOf("16 bits" to 0x1, "24 bits" to 0x2, "32 bits" to 0x4), bits) { bits = it }
     Spacer(Modifier.height(6.dp))
     Button(enabled = granted, onClick = {
         if (Build.VERSION.SDK_INT >= 33) BtInfo.tryApply(ctx, codec, rate, bits, ldac) { msg = it }
  else msg = "Nécessite Android 13+. Utilise les Options pour les développeurs."
     }) { Text("Appliquer") }
     msg?.let { Small(it, Color.LightGray) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
         OutlinedButton(
             onClick = { ctx.openSettings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) },
             modifier = Modifier.fillMaxWidth(),
         ) { Text("Options développeur") }
         OutlinedButton(
             onClick = { ctx.openSettings(Settings.ACTION_BLUETOOTH_SETTINGS) },
             modifier = Modifier.fillMaxWidth(),
         ) { Text("Bluetooth") }
            }
     Small("Options développeur introuvables ? Paramètres > À propos > tape 7 fois sur « Numéro de build ».")
        }
 Section("Conseils Sony WH-1000XM") {
     Text(
         "• LDAC : dans l'appli Sony (Sound Connect / Headphones Connect), choisis « Priorité à la qualité sonore ».\n" +
         "• Laisse l'égaliseur du casque à plat pour que ParamEQ ait le contrôle total.\n" +
         "• LDAC 990 kbps peut couper en extérieur : 660 kbps ou Adaptatif sont plus stables.\n" +
         "• La latence change selon le codec : refais la calibration (onglet Synchro) après chaque changement.\n" +
         "• Pour une correction précise : importe le profil AutoEQ de ton modèle exact (XM3, XM4, XM5…).",
  fontSize = 13.sp
     )
 }
        Section("Sortie audio du téléphone") { outputs.forEach { (k, v) -> InfoRow(k, v) } }
    }
}

// ---------- Synchro / calculateur de délai ----------
@Composable
fun SyncScreen(viz: VizEngine) {
    val ctx = LocalContext.current
    val st by Store.settings.collectAsState()
    var mic by remember { mutableStateOf(ctx.hasPerm(Manifest.permission.RECORD_AUDIO)) }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { mic = it }
    LaunchedEffect(Unit) {
        if (!mic) micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
    val cal = remember { Calibrator(ctx.applicationContext) }
    var mode by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var result by remember { mutableStateOf<Calibrator.Result?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var sysText by remember { mutableStateOf<String?>(null) }
    var sysVal by remember { mutableStateOf<Int?>(null) }

    DisposableEffect(Unit) { onDispose { cal.stop() } }
    LaunchedEffect(running) { while (running) { progress = cal.progress; delay(100) } }

    fun setDelay(v: Int) = Store.updateSettings { it.copy(visualDelayMs = v.coerceIn(0, 1500)) }
    fun launch(m: Int) {
 result = null; err = null; mode = m
        if (m == 3) { cal.startLoop(); running = true; return }
        err = cal.start(useMic = m == 2) { r -> result = r; running = false }
 running = err == null
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
 verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Section("Délai du visualiseur") {
     Text("${st.visualDelayMs} ms", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Accent)
     Slider(value = st.visualDelayMs.toFloat().coerceAtMost(800f), onValueChange = { setDelay(it.roundToInt()) }, valueRange = 0f..800f)
     Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
         listOf(-10, -1, 1, 10).forEach { d ->
      OutlinedButton(onClick = { setDelay(st.visualDelayMs + d) }) { Text(if (d > 0) "+$d" else "$d") }
  }
     }
     Small("Le Bluetooth retarde le son (souvent 150 à 300 ms selon le codec). Le visualiseur est retardé d'autant pour rester parfaitement synchro.")
 }

        if (running && mode in 1..2) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        err?.let { Small(it, Err) }
        result?.let { r ->
     Section("Résultat") {
  if (r.count >= 4) Text("${r.delayMs} ms  (± ${r.spreadMs} ms, ${r.count} mesures)", fontSize = 20.sp, fontWeight = FontWeight.Bold)
         else Text("Mesure non concluante", fontWeight = FontWeight.Bold)
         Small(r.note, Color.LightGray)
         if (r.count >= 4) Button(onClick = { setDelay(r.delayMs) }) { Text("Appliquer ${r.delayMs} ms") }
     }
        }

 if (!mic) Section("Permission micro") {
     Text("Nécessaire pour toutes les mesures (analyse du son sortant).", fontSize = 13.sp)
     Button(onClick = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Autoriser") }
 }

        Section("1 · Estimation Android (instantané)") {
     Small("Latence de sortie déclarée par le système (inclut souvent le Bluetooth). Bon point de départ, à affiner.")
     Row(verticalAlignment = Alignment.CenterVertically) {
         OutlinedButton(onClick = {
      sysVal = Calibrator.systemLatencyMs()
      sysText = sysVal?.let { "$it ms" } ?: "Indisponible sur ce téléphone"
         }) { Text("Estimer") }
         Spacer(Modifier.width(10.dp))
      sysText?.let { Text(it, Modifier.weight(1f)) }
         sysVal?.let { v -> TextButton(onClick = { setDelay(v) }) { Text("Utiliser") } }
     }
        }

        Section("2 · Tapotement en rythme (casque sur les oreilles)") {
     Small("Coupe ta musique. 16 clics sont joués dans le casque : tape la zone à chaque clic entendu, en rythme. Les 3 premiers sont ignorés. Ne dépend pas du volume : idéal avec la réduction de bruit.")
     Button(enabled = mic && !running, onClick = { launch(1) }) { Text("Démarrer") }
     if (running && mode == 1) Box(
  Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(16.dp))
      .background(Accent2.copy(alpha = 0.35f))
      .pointerInput(Unit) {
          awaitEachGesture {
       val down = awaitFirstDown()
       // uptimeMillis = horloge monotone du système, même base que System.nanoTime()
       cal.tap(down.uptimeMillis * 1_000_000L)
          }
      },
         contentAlignment = Alignment.Center
     ) { Text("TAPE ICI", fontSize = 28.sp, fontWeight = FontWeight.Bold) }
        }

        Section("3 · Mesure au micro (la plus précise)") {
     Small("Un casque fermé à réduction de bruit laisse fuir très peu de son : il faut coller la source au micro.")
     Text(
  "1. Coupe la réduction de bruit (mode Off).\n" +
         "2. Volume à ~70 %, pièce calme, musique coupée.\n" +
         "3. Retire le casque et plaque un écouteur directement sur le micro du bas du téléphone (près du port USB-C).\n" +
         "4. Lance la mesure et ne bouge plus pendant ~14 s.",
  fontSize = 13.sp
     )
     Button(enabled = mic && !running, onClick = { launch(2) }) { Text("Démarrer la mesure") }
 }

        Section("4 · Alignement visuel (réglage fin)") {
     Small("Un clic est joué toutes les 0,8 s ; le cercle s'allume via le vrai visualiseur, avec le délai actuel. Règle le délai (+/−) jusqu'à ce que flash et clic tombent ensemble.")
     Button(enabled = mic && (!running || mode == 3), onClick = {
         if (running && mode == 3) { cal.stop(); running = false } else launch(3)
     }) { Text(if (running && mode == 3) "Arrêter" else "Démarrer") }
            if (running && mode == 3) FlashView(viz, st.visualDelayMs, Modifier.fillMaxWidth().height(170.dp))
        }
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
        Box(Modifier.size(130.dp).clip(CircleShape).background(Accent.copy(alpha = 0.08f + 0.92f * level)))
    }
}

// ---------- Réglages ----------
@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val st by Store.settings.collectAsState()
    fun up(f: (AppSettings) -> AppSettings) = Store.updateSettings(f)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Section("Moteur DSP (qualité)") {
     ChipRow("Résolution de la courbe (bandes internes)", listOf("32" to 32, "64" to 64, "96" to 96, "128" to 128), st.dpBands) { v -> up { it.copy(dpBands = v) } }
     ChipRow("Priorité", listOf("Précision fréquentielle" to true, "Faible latence" to false), st.favorFrequency) { v -> up { it.copy(favorFrequency = v) } }
     ChipRow("Taille de trame", listOf("5 ms" to 5f, "10 ms" to 10f, "20 ms" to 20f), st.frameMs) { v -> up { it.copy(frameMs = v) } }
     SwitchRow("Limiteur anti-saturation", st.limiterOn) { v -> up { it.copy(limiterOn = v) } }
            if (st.limiterOn) FineSlider("Seuil", "%.1f dBFS".format(st.limiterThresholdDb), st.limiterThresholdDb, -12f..0f,
  { v -> up { it.copy(limiterThresholdDb = r1(v)) } },
  { up { it.copy(limiterThresholdDb = r1((it.limiterThresholdDb - 0.1f).coerceAtLeast(-12f))) } },
         { up { it.copy(limiterThresholdDb = r1((it.limiterThresholdDb + 0.1f).coerceAtMost(0f))) } })
     Small("Plus de bandes internes = courbe plus fidèle aux filtres étroits, un peu plus de calcul. « Faible latence » réduit le retard audio ajouté par l'EQ.")
        }
        Section("Portée de l'égaliseur") {
     SwitchRow("Sortie globale (toutes les applis)", st.globalSession) { v -> up { it.copy(globalSession = v) } }
     SwitchRow("Sessions publiées par les applis (Spotify…)", st.perAppSessions) { v -> up { it.copy(perAppSessions = v) } }
     Small("Garde les deux activés. YouTube, Instagram, TikTok ne publient pas leur session : c'est la sortie globale qui les couvre.")
        }
        Section("Visualiseur") {
     ChipRow("Nombre de barres", listOf(24, 48, 64, 96).map { "$it" to it }, st.vizBars) { v -> up { it.copy(vizBars = v) } }
     FineSlider("Lissage", "%.2f".format(st.vizSmoothing), st.vizSmoothing, 0f..0.95f, { v -> up { it.copy(vizSmoothing = v) } })
     FineSlider("Sensib.", "x%.1f".format(st.vizGain), st.vizGain, 0.3f..3f, { v -> up { it.copy(vizGain = r1(v)) } })
     SwitchRow("Afficher les crêtes", st.vizPeaks) { v -> up { it.copy(vizPeaks = v) } }
        }
        Section("Autorisations & système") {
     OutlinedButton(onClick = { ctx.openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }) { Text("Accès aux notifications") }
     OutlinedButton(onClick = { ctx.openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)) }) { Text("Infos de l'appli / autorisations") }
     OutlinedButton(onClick = { ctx.openSettings(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) }) { Text("Optimisation de batterie") }
     Small("Désactive l'optimisation de batterie pour ParamEQ, sinon Android peut couper l'égaliseur en arrière-plan.")
 }
    }
}