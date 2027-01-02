package com.davide.allthewaytransfer.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.automirrored.filled.Note
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.ripple
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.davide.allthewaytransfer.shizuku.ShizukuManager
import com.davide.allthewaytransfer.ui.theme.AllTheWayTransferTheme
import com.davide.allthewaytransfer.AppLog
import com.davide.allthewaytransfer.CrashLog
import com.davide.allthewaytransfer.ui.theme.AppPalette
import com.davide.allthewaytransfer.ui.theme.BackgroundStyle
import com.davide.allthewaytransfer.ui.theme.ThemeMode
import com.davide.allthewaytransfer.ui.theme.isDarkTheme
import com.davide.allthewaytransfer.transfer.CategoryScanner
import com.davide.allthewaytransfer.transfer.LanDiscovery
import com.davide.allthewaytransfer.transfer.LocalHotspot
import com.davide.allthewaytransfer.transfer.LocalTransfer
import com.davide.allthewaytransfer.transfer.TransferCategory
import com.davide.allthewaytransfer.transfer.UsbTransfer
import com.davide.allthewaytransfer.transfer.WifiBand
import com.davide.allthewaytransfer.transfer.WifiDirect
import com.davide.allthewaytransfer.vpn.AdBlockFilters
import com.davide.allthewaytransfer.vpn.AdBlockVpnService
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.sin

private fun qrBitmap(content: String): Bitmap? = runCatching {
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 640, 640)
    Bitmap.createBitmap(640, 640, Bitmap.Config.RGB_565).apply {
        for (x in 0 until 640) for (y in 0 until 640)
            setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    }
}.getOrNull()

private fun openUrl(ctx: Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}


/** Card frosted/liquid glass: superficie semitrasparente, bordo luminoso sottile,
 *  angoli molto arrotondati stile Pixel. L'opacità è nel tema, abbastanza alta
 *  da mantenere il testo sempre leggibile sopra lo sfondo animato. */
@Composable
private fun GlassCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(28.dp),
    content: @Composable () -> Unit,
) {
    Card(
        // SuiteMotion: espansione a molla quando il contenuto cambia.
        modifier = modifier.suiteExpand(),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        content = { content() },
    )
}

/** Indicatore di avanzamento ondulato Material 3 Expressive (Pixel), come
 *  GuidedDebloat v2.7: percentuale grande, tre puntini animati, barra a onda. */
@Composable
private fun ExpressiveProgress(progress: Float, label: String?) {
    val transition = rememberInfiniteTransition(label = "wave")
    val phase by transition.animateFloat(0f, (2 * Math.PI).toFloat(),
        infiniteRepeatable(tween(1400), RepeatMode.Restart), label = "phase")
    val bounce by transition.animateFloat(0f, 1f,
        infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "bounce")
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${(progress.coerceIn(0f, 1f) * 100).toInt()}%",
                style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.width(12.dp))
            Canvas(Modifier.size(width = 64.dp, height = 24.dp)) {
                for (i in 0..2) {
                    val y = size.height / 2 - sin(bounce * Math.PI + i * 0.9).toFloat() * 7f
                    drawCircle(primary, radius = 7f, center = Offset(12f + i * 22f, y))
                }
            }
        }
        Canvas(Modifier.fillMaxWidth().height(28.dp)) {
            val midY = size.height / 2
            drawLine(track, Offset(0f, midY), Offset(size.width, midY),
                strokeWidth = 10f, cap = StrokeCap.Round)
            val activeWidth = size.width * progress.coerceIn(0f, 1f)
            if (activeWidth > 4f) {
                val path = Path()
                var x = 0f
                while (x <= activeWidth) {
                    val y = midY + sin(x / 28f + phase) * 7f
                    if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
                    x += 6f
                }
                drawPath(path, primary, style = Stroke(width = 10f, cap = StrokeCap.Round))
                drawCircle(primary, radius = 11f,
                    center = Offset(activeWidth, midY + sin(activeWidth / 28f + phase) * 7f))
            }
        }
        label?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

private fun categoryIcon(id: String): ImageVector = when (id) {
    "foto" -> Icons.Filled.Image
    "video" -> Icons.Filled.Movie
    "audio" -> Icons.Filled.MusicNote
    "documenti" -> Icons.Filled.Folder
    "contatti" -> Icons.Filled.Contacts
    "calendario" -> Icons.Filled.Event
    "sms" -> Icons.Filled.Sms
    "chiamate" -> Icons.Filled.Call
    "app" -> Icons.Filled.Apps
    "whatsapp" -> Icons.AutoMirrored.Filled.Chat
    else -> Icons.AutoMirrored.Filled.Note
}

@Composable
private fun QrCard(title: String, content: String, hint: String) {
    val bitmap = remember(content) { qrBitmap(content) }
    // Entrata a bolla morbida una volta sola, poi il QR resta fermo.
    var bubbleShown by remember(content) { mutableStateOf(false) }
    LaunchedEffect(content) { bubbleShown = true }
    val bubbleScale by animateFloatAsState(
        if (bubbleShown) 1f else 0.6f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "qrEntrance",
    )
    GlassCard(Modifier.fillMaxWidth().scale(bubbleScale), shape = RoundedCornerShape(36.dp)) {
        Column(
            Modifier.padding(16.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, fontWeight = FontWeight.Bold)
            if (bitmap != null) Box(
                Modifier.clip(RoundedCornerShape(24.dp)).background(Color.White).padding(12.dp)
            ) {
                Image(bitmap.asImageBitmap(), title, Modifier.size(240.dp))
            }
            Text(hint, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Disclaimer Shizuku per le applicazioni: scelta Sì/No ricordata e modificabile,
 *  procedura guidata se Sì, fallback APK manuali + elenco Play Store se No. */
@Composable
private fun ShizukuDisclaimerCard(ctx: Context, message: (String) -> Unit) {
    val prefs = remember { ctx.getSharedPreferences("transfer", Context.MODE_PRIVATE) }
    var choice by remember { mutableStateOf(prefs.getString("shizuku_choice", null)) }
    val shizukuState by ShizukuManager.state.collectAsState()
    fun setChoice(value: String) {
        choice = value
        prefs.edit().putString("shizuku_choice", value).apply()
        LocalTransfer.setAutoInstallEnabled(ctx, value == "si")
    }
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Installazione automatica delle applicazioni", fontWeight = FontWeight.Bold)
            when (choice) {
                null -> {
                    Text("Puoi installare le applicazioni in maniera totalmente automatizzata, " +
                        "ma devi prima seguire questi passaggi con Shizuku. Con Shizuku anche " +
                        "le app split (base + tutte le parti) si installano automaticamente " +
                        "complete, senza Play Store né account Google. Vuoi farlo?")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SuiteButton(onClick = { setChoice("si") }, Modifier.weight(1f)) { Text("Sì, guidami") }
                        SuiteOutlinedButton(onClick = { setChoice("no") }, Modifier.weight(1f)) { Text("No") }
                    }
                }
                "si" -> {
                    val statusText = when (shizukuState) {
                        ShizukuManager.State.READY -> "✔ Shizuku pronto: le app ricevute, split incluse complete, verranno installate automaticamente con checklist, senza Play Store."
                        ShizukuManager.State.NOT_INSTALLED -> "✖ Shizuku non installato su questo telefono."
                        ShizukuManager.State.NOT_RUNNING -> "✖ Shizuku installato ma non avviato."
                        ShizukuManager.State.NO_PERMISSION -> "✖ Shizuku avviato: manca il permesso per All the Way Transfer."
                    }
                    Text(statusText)
                    val installedCode = ShizukuManager.installedVersionCode(ctx)
                    Text("Shizuku incluso in questa app: versione " +
                        "${ShizukuManager.BUNDLED_VERSION_NAME} (offline, senza Play Store). " +
                        "Shizuku di RikkaApps, licenza Apache-2.0.",
                        style = MaterialTheme.typography.bodySmall)
                    Text("Procedura guidata:\n" +
                        "1. Installa Shizuku incluso qui sotto (oppure da Play Store/GitHub).\n" +
                        "2. Apri Shizuku e avvialo con debug wireless/ADB, oppure con root se presente.\n" +
                        "3. Concedi il permesso ad All the Way Transfer.\n" +
                        "4. Tocca Verifica: deve risultare pronto. Poi le app si installano da sole, con checklist ✔/✖ e motivo.",
                        style = MaterialTheme.typography.bodySmall)
                    if (installedCode == null ||
                        installedCode < ShizukuManager.BUNDLED_VERSION_CODE) {
                        SuiteButton(onClick = {
                            if (ShizukuManager.installBundled(ctx))
                                message("Conferma l'installazione di Shizuku: Android può " +
                                    "mostrare un avviso Play Protect, è normale per un'app " +
                                    "installata fuori dal Play Store")
                            else
                                message("Consenti a All the Way Transfer di installare app " +
                                    "sconosciute, poi tocca di nuovo il pulsante")
                        }, Modifier.fillMaxWidth()) {
                            Text(if (installedCode == null)
                                "Installa Shizuku incluso (offline, senza Play Store)"
                            else
                                "Aggiorna Shizuku con la copia inclusa " +
                                    "(${ShizukuManager.BUNDLED_VERSION_NAME})")
                        }
                        Text("Android chiederà comunque conferma: non è un'installazione " +
                            "silenziosa e potrebbe comparire l'avviso Play Protect.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SuiteOutlinedButton(onClick = {
                            openUrl(ctx, "market://details?id=${ShizukuManager.SHIZUKU_PKG}")
                        }, Modifier.weight(1f)) { Text("Shizuku Play Store") }
                        SuiteOutlinedButton(onClick = {
                            openUrl(ctx, "https://github.com/RikkaApps/Shizuku/releases")
                        }, Modifier.weight(1f)) { Text("Shizuku GitHub") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SuiteOutlinedButton(onClick = {
                            val launch = ctx.packageManager.getLaunchIntentForPackage(ShizukuManager.SHIZUKU_PKG)
                            if (launch != null) runCatching { ctx.startActivity(launch) }
                            else message("Shizuku non installato: installalo dai pulsanti qui sopra")
                        }, Modifier.weight(1f)) { Text("Apri Shizuku") }
                        SuiteOutlinedButton(onClick = {
                            if (!ShizukuManager.requestPermission())
                                message("Permesso Shizuku da concedere dentro l'app Shizuku")
                        }, Modifier.weight(1f)) { Text("Concedi permesso") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SuiteButton(onClick = { ShizukuManager.refresh() }, Modifier.weight(1f)) { Text("Verifica") }
                        SuiteTextButton(onClick = { setChoice("no") }, Modifier.weight(1f)) {
                            Text("Non voglio Shizuku")
                        }
                    }
                }
                else -> {
                    Text("Senza Shizuku le app arrivano comunque complete: anche quelle " +
                        "split, con base e tutte le parti in " +
                        "Download/AllTheWayTransfer/Applicazioni/<package>/. Dalla checklist " +
                        "puoi installarle con un tocco in un'unica sessione, anche senza " +
                        "Play Store e senza account Google (Android chiederà conferma). " +
                        "L'elenco con link al Play Store viene creato solo per le app che " +
                        "non si riescono a installare o incompatibili.")
                    SuiteTextButton(onClick = { setChoice("si") }) {
                        Text("Cambia idea: voglio l'installazione automatica")
                    }
                }
            }
        }
    }
}

/** Sezione Blocco pubblicità: AdBlock integrato VPN locale DNS portato da
 *  GuidedDebloat, con filtri configurabili e alternative AdAway/DNS privato. */
@Composable
private fun AdBlockSection(
    ctx: Context, transferRunning: Boolean,
    customDomainState: MutableState<String>,
    message: (String) -> Unit,
) {
    val vpnRunning by AdBlockVpnService.running.collectAsState()
    val blocked by AdBlockVpnService.blockedCount.collectAsState()
    val vpnLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            ctx.startService(Intent(ctx, AdBlockVpnService::class.java))
            message("AdBlock attivo: blocco pubblicità a livello DNS")
        } else message("Permesso VPN non concesso: AdBlock non attivato")
    }
    var allowShopping by remember { mutableStateOf(AdBlockFilters.allowShoppingAds(ctx)) }
    var blockDoubleClick by remember { mutableStateOf(AdBlockFilters.blockDoubleClick(ctx)) }
    var blockTracking by remember { mutableStateOf(AdBlockFilters.blockTracking(ctx)) }
    var customBlocked by remember { mutableStateOf(AdBlockFilters.customBlocked(ctx)) }
    var customAllowed by remember { mutableStateOf(AdBlockFilters.customAllowed(ctx)) }
    var customDomain by customDomainState

    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Blocco pubblicità", style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold)
            Text("AdBlock integrato (VPN locale): blocca domini pubblicitari e di " +
                "tracking a livello DNS, senza root e senza installare AdAway. " +
                "È una VPN locale sul telefono, nessun server esterno: serve solo " +
                "a bloccare i domini pubblicitari.",
                style = MaterialTheme.typography.bodyMedium)
            Text(
                if (vpnRunning) "● Attivo · $blocked richieste bloccate in questa sessione"
                else "○ Non attivo",
                fontWeight = FontWeight.Bold,
            )
            if (transferRunning && vpnRunning) {
                Text("⚠ Trasferimento in corso con AdBlock attivo: l'app è esclusa " +
                    "dalla VPN e il traffico locale non ci passa dentro, ma se la " +
                    "scoperta sulla stessa rete non trova l'altro telefono, ferma " +
                    "l'AdBlock durante il trasferimento e riattivalo dopo.",
                    style = MaterialTheme.typography.bodySmall)
            }
            SuiteButton(
                onClick = {
                    if (vpnRunning) {
                        ctx.startService(Intent(ctx, AdBlockVpnService::class.java)
                            .setAction(AdBlockVpnService.ACTION_STOP))
                        message("AdBlock disattivato")
                    } else {
                        val prepare = VpnService.prepare(ctx)
                        if (prepare != null) vpnLauncher.launch(prepare)
                        else {
                            ctx.startService(Intent(ctx, AdBlockVpnService::class.java))
                            message("AdBlock attivo: blocco pubblicità a livello DNS")
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (vpnRunning) "Disattiva AdBlock" else "Attiva AdBlock") }
            Text("Avvisi onesti: Android consente una sola VPN attiva alla volta, " +
                "quindi attivando l'AdBlock si ferma un'eventuale altra VPN. Alcune " +
                "app con DNS cifrato interno possono aggirare il blocco DNS.",
                style = MaterialTheme.typography.bodySmall)
        }
    }
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Filtri AdBlock consigliati", style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Consenti annunci shopping Google", fontWeight = FontWeight.Bold)
                    Text("Lascia aprire i link sponsorizzati con prezzi e offerte: " +
                        "googleadservices.com e www.googleadservices.com.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(allowShopping, {
                    allowShopping = it; AdBlockFilters.setAllowShoppingAds(ctx, it)
                })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Blocca DoubleClick", fontWeight = FontWeight.Bold)
                    Text("Blocca ad.doubleclick.net e la rete pubblicitaria " +
                        "DoubleClick. Se un link shopping non si apre, prova a disattivarlo.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(blockDoubleClick, {
                    blockDoubleClick = it; AdBlockFilters.setBlockDoubleClick(ctx, it)
                })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Blocca tracking e analytics", fontWeight = FontWeight.Bold)
                    Text("Filtro generale per domini pubblicitari, telemetria e " +
                        "tracciamento noti.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(blockTracking, {
                    blockTracking = it; AdBlockFilters.setBlockTracking(ctx, it)
                })
            }
            OutlinedTextField(customDomain, { customDomain = it }, Modifier.fillMaxWidth(),
                label = { Text("Dominio personalizzato, es. ads.example.com") },
                singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SuiteButton(onClick = {
                    if (customDomain.isNotBlank()) {
                        AdBlockFilters.addCustomBlocked(ctx, customDomain)
                        customBlocked = AdBlockFilters.customBlocked(ctx)
                        customDomain = ""
                    }
                }, Modifier.weight(1f)) { Text("Blocca dominio") }
                SuiteOutlinedButton(onClick = {
                    if (customDomain.isNotBlank()) {
                        AdBlockFilters.addCustomAllowed(ctx, customDomain)
                        customAllowed = AdBlockFilters.customAllowed(ctx)
                        customDomain = ""
                    }
                }, Modifier.weight(1f)) { Text("Consenti dominio") }
            }
            Text("Le eccezioni (domini consentiti e shopping Google) hanno priorità " +
                "su tutti i blocchi.",
                style = MaterialTheme.typography.bodySmall)
            if (customBlocked.isNotEmpty()) {
                Text("Domini bloccati da te", fontWeight = FontWeight.Bold)
                customBlocked.sorted().forEach { d ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(d, Modifier.weight(1f), fontSize = 13.sp)
                        SuiteIconButton(onClick = {
                            AdBlockFilters.removeCustomBlocked(ctx, d)
                            customBlocked = AdBlockFilters.customBlocked(ctx)
                        }) { Icon(Icons.Filled.Delete, "Rimuovi filtro") }
                    }
                }
            }
            if (customAllowed.isNotEmpty()) {
                Text("Domini consentiti da te", fontWeight = FontWeight.Bold)
                customAllowed.sorted().forEach { d ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(d, Modifier.weight(1f), fontSize = 13.sp)
                        SuiteIconButton(onClick = {
                            AdBlockFilters.removeCustomAllowed(ctx, d)
                            customAllowed = AdBlockFilters.customAllowed(ctx)
                        }) { Icon(Icons.Filled.Delete, "Rimuovi eccezione") }
                    }
                }
            }
        }
    }
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Alternative senza VPN integrata", style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold)
            SuiteOutlinedButton(onClick = {
                openUrl(ctx, "https://github.com/AdAway/AdAway/releases")
            }, Modifier.fillMaxWidth()) { Text("Scarica AdAway (GitHub ufficiale)") }
            SuiteOutlinedButton(onClick = {
                openUrl(ctx, "https://f-droid.org/packages/org.adaway/")
            }, Modifier.fillMaxWidth()) { Text("AdAway su F-Droid") }
            SuiteOutlinedButton(onClick = {
                openUrl(ctx, "https://adguard-dns.io/it/public-dns.html")
            }, Modifier.fillMaxWidth()) { Text("AdGuard DNS pubblico") }
            Text("DNS privato di sistema (alternativa senza VPN): Impostazioni → " +
                "Rete e Internet → DNS privato → dns.adguard-dns.com",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Sezione finale "Cose utili": Morphe (successore di ReVanced) per YouTube
 *  e YouTube Music, più PixelBoard (Gboard modificata non ufficiale).
 *  Morphe Manager ufficiale v2.11.0 pesa circa 48 MB e PixelBoard circa
 *  121 MB: troppo per includerli offline come Shizuku, quindi pulsanti
 *  verso le release ufficiali dei rispettivi progetti su GitHub. */
@Composable
private fun UsefulThingsCard(ctx: Context, message: (String) -> Unit) {
    val morphePkg = "app.morphe.manager"
    fun morpheInstalled(): Boolean =
        ctx.packageManager.getLaunchIntentForPackage(morphePkg) != null
    fun openMorpheOrDownload() {
        val launch = ctx.packageManager.getLaunchIntentForPackage(morphePkg)
        if (launch != null) {
            runCatching { ctx.startActivity(launch) }
                .onFailure { message("Impossibile aprire Morphe: ${it.message}") }
        } else {
            openUrl(ctx, "https://github.com/MorpheApp/morphe-manager/releases/latest")
            message("Scarica Morphe Manager ufficiale (circa 48 MB), installalo, " +
                "poi torna qui: il pulsante diventerà Apri Morphe")
        }
    }
    // PixelBoard si installa a fianco della Gboard originale con package
    // proprio; esiste anche la variante PixelBoard Pro.
    val pixelBoardPkgs = listOf("com.akshaykadam.pixelboard", "com.instodia.pixelboard")
    fun pixelBoardInstalled(): Boolean = pixelBoardPkgs.any { pkg ->
        runCatching { ctx.packageManager.getPackageInfo(pkg, 0) }.isSuccess
    }
    fun openKeyboardSettings() {
        runCatching {
            ctx.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }.onFailure {
            message("Impossibile aprire le impostazioni tastiera: ${it.message}")
        }
    }
    @Composable
    fun UsefulRow(
        icon: ImageVector,
        title: String,
        detail: String,
        buttonText: String? = null,
        onButton: (() -> Unit)? = null,
        secondaryText: String? = null,
        onSecondary: (() -> Unit)? = null,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, title, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Spacer(Modifier.width(10.dp))
                Text(title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            }
            Text(detail, style = MaterialTheme.typography.bodySmall)
            SuiteOutlinedButton(
                onClick = { (onButton ?: { openMorpheOrDownload() })() },
                Modifier.fillMaxWidth(),
            ) {
                Text(buttonText ?: if (morpheInstalled()) "Apri Morphe" else
                    "Scarica Morphe ufficiale (circa 48 MB)")
            }
            if (secondaryText != null && onSecondary != null) {
                SuiteOutlinedButton(onClick = onSecondary, Modifier.fillMaxWidth()) {
                    Text(secondaryText)
                }
            }
        }
    }
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Star, "Cose utili", Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Cose utili", fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium)
            }
            Text("Con Morphe (successore di ReVanced) puoi patchare alcune app " +
                "direttamente sul telefono. Morphe Manager non è incluso offline " +
                "come Shizuku perché pesa circa 48 MB e triplicherebbe questa app: " +
                "si scarica dalla release ufficiale GitHub MorpheApp/morphe-manager " +
                "(licenza GPL-3.0, sorgente su GitHub) oppure da morphe.software.",
                style = MaterialTheme.typography.bodySmall)
            UsefulRow(
                Icons.Filled.PlayArrow,
                "YouTube senza pubblicità (con Morphe)",
                "In Morphe scegli YouTube: ti guiderà a fornire l'APK originale " +
                    "nella versione supportata, poi applica le patch (niente " +
                    "pubblicità, riproduzione in background, SponsorBlock) e " +
                    "installa il risultato. Per accedere con il tuo account serve " +
                    "anche MicroG RE, come indicato da Morphe.",
            )
            UsefulRow(
                Icons.Filled.MusicNote,
                "YouTube Music senza pubblicità (con Morphe)",
                "Stessa procedura: in Morphe scegli YouTube Music, fornisci " +
                    "l'APK originale supportato guidato dall'app, patcha e " +
                    "installa. Anche qui per il login serve MicroG RE.",
            )
            UsefulRow(
                Icons.Filled.Keyboard,
                "PixelBoard: Gboard con digitazione vocale avanzata",
                "PixelBoard è una Gboard modificata non ufficiale che sblocca " +
                    "la digitazione vocale Rambler e gli strumenti di scrittura " +
                    "AI dei Pixel su telefoni non-Pixel, senza root: si installa " +
                    "a fianco della Gboard originale. Le varianti del progetto " +
                    "dichiarano anche rimozione di bloat e telemetria. " +
                    "Attenzione: è una tastiera modificata non ufficiale e vede " +
                    "tutto ciò che digiti, incluse le password: installala solo " +
                    "se ti fidi della fonte. Solo telefoni arm64, aggiornamenti " +
                    "manuali." +
                    if (pixelBoardInstalled())
                        " PixelBoard risulta già installata su questo telefono: " +
                            "attivala dalle impostazioni tastiera."
                    else "",
                buttonText = if (pixelBoardInstalled())
                    "Apri impostazioni tastiera"
                else
                    "Scarica PixelBoard ufficiale (GitHub)",
                onButton = {
                    if (pixelBoardInstalled()) openKeyboardSettings()
                    else {
                        openUrl(ctx,
                            "https://github.com/Akshayykadam/PixelBoard/releases/latest")
                        message("Scarica l'APK PixelBoard dalla release ufficiale " +
                            "GitHub, installalo, poi attivalo come tastiera")
                    }
                },
                secondaryText = "PixelBoard su GitHub",
                onSecondary = {
                    openUrl(ctx, "https://github.com/Akshayykadam/PixelBoard")
                },
            )
            Text("Avviso onesto: sono app modificate non ufficiali, il loro uso " +
                "è contro i termini dei servizi (YouTube/YouTube Music/Google) " +
                "e può comportare rischi per l'account; gli aggiornamenti vanno " +
                "rifatti a mano a ogni nuova versione. Qui non includiamo APK " +
                "già patchati, APK originali Google né PixelBoard: solo i " +
                "collegamenti ai progetti ufficiali Morphe e PixelBoard.",
                style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SuiteOutlinedButton(onClick = {
                    openUrl(ctx, "https://morphe.software")
                }, Modifier.weight(1f)) { Text("Sito Morphe") }
                SuiteOutlinedButton(onClick = {
                    openUrl(ctx, "https://github.com/MorpheApp/morphe-manager")
                }, Modifier.weight(1f)) { Text("Morphe su GitHub") }
            }
        }
    }
}


/**
 * Sezioni v1.12.0 (piano UI suite, una app alla volta, come
 * CasaLibera/SuiteLibera/VoceLibera/VideoLibera/AudioLibera/
 * FotoLibera/KaraokeLibera/TrascriviLibera/GuidedDebloat): menu
 * "Cosa vuoi fare?" in testa con stato sempre visibile e una
 * sezione alla volta. Invia e Ricevi riuniscono le sezioni
 * esistenti Passaggio completo, Trasferimento file e Cavo USB
 * come sotto-sezioni; Utility è la sezione esistente (AdBlock e
 * cose utili). Aspetto resta sull'ingranaggio flottante. Nessuna
 * funzione rimossa: la vecchia Home era solo navigazione, ora è
 * il menu in testa. La modalità codifica sezione+sotto-sezione
 * ("invia", "invia-file", "invia-cavo", "ricevi", "ricevi-file",
 * "ricevi-cavo", "utility") così Indietro, Aspetto e stato in
 * memoria restano coerenti cambiando sezione.
 */
internal enum class TransferSection(val label: String) {
    INVIA("Invia"), RICEVI("Ricevi"), UTILITY("Utility"),
}

/** Sezione principale: prima schermata e destinazione di Indietro. */
internal fun transferPrimarySection(): TransferSection = TransferSection.INVIA

/** Descrizione breve della sezione aperta, sotto "Cosa vuoi fare?". */
internal fun transferSectionHint(section: TransferSection): String =
    when (section) {
        TransferSection.INVIA -> "Invia: passaggio completo telefono → " +
            "telefono, solo i file che scegli, o cavo USB. Senza cloud."
        TransferSection.RICEVI -> "Ricevi: passaggio completo, file " +
            "scelti dal mittente, o importazione via cavo USB. " +
            "Contatti e calendario si importano da soli."
        TransferSection.UTILITY -> "Utility: blocco pubblicità, " +
            "AdAway, DNS privato e cose utili, in ordine."
    }

/** Sezione di una modalità (valori vecchi inclusi). */
internal fun transferSectionForMode(mode: String): TransferSection =
    when {
        mode.startsWith("ricevi") || mode == "cavo" -> TransferSection.RICEVI
        mode == "utility" || mode == "adblock" -> TransferSection.UTILITY
        else -> TransferSection.INVIA
    }

/** Sotto-sezione di una modalità: passaggio, file, cavo o utility. */
internal fun transferSubForMode(mode: String): String =
    when {
        mode.endsWith("-file") || mode == "file" -> "file"
        mode.endsWith("-cavo") || mode == "cavo" -> "cavo"
        mode == "utility" || mode == "adblock" -> "utility"
        else -> "passaggio"
    }

/** Normalizza modalità salvate dalle versioni precedenti. */
internal fun transferNormalizeMode(mode: String): String = when (mode) {
    "invia", "invia-file", "invia-cavo",
    "ricevi", "ricevi-file", "ricevi-cavo", "utility" -> mode
    "file" -> "invia-file"
    "cavo" -> "ricevi-cavo"
    "adblock" -> "utility"
    else -> "invia" // "home" e valori sconosciuti: azione principale
}

/** Modalità per sezione+sotto-sezione (Utility non ha sotto-sezioni). */
internal fun transferModeFor(section: TransferSection, sub: String): String =
    when (section) {
        TransferSection.UTILITY -> "utility"
        TransferSection.INVIA -> when (sub) {
            "file" -> "invia-file"; "cavo" -> "invia-cavo"; else -> "invia"
        }
        TransferSection.RICEVI -> when (sub) {
            "file" -> "ricevi-file"; "cavo" -> "ricevi-cavo"; else -> "ricevi"
        }
    }

/**
 * Destinazione di Indietro, o null per chiedere conferma uscita:
 * sotto-sezione torna al passaggio della sua sezione, sezione non
 * principale torna a Invia, Invia/passaggio chiede uscita.
 */
internal fun transferBackMode(mode: String): String? =
    when (transferNormalizeMode(mode)) {
        "invia" -> null
        "invia-file", "invia-cavo" -> "invia"
        "ricevi-file", "ricevi-cavo" -> "ricevi"
        else -> "invia" // ricevi, utility
    }

/** Attività corrente per la riga di stato in testa (pura, testata). */
internal fun transferActivityLabel(
    transferRunning: Boolean, progressPercent: Int,
    usbRunning: Boolean, sessionOpen: Boolean,
    adBlockRunning: Boolean,
): String = when {
    transferRunning -> "● Trasferimento in corso · $progressPercent%"
    usbRunning -> "● Importazione via cavo USB in corso"
    sessionOpen -> "● Collegato: sessione aperta"
    adBlockRunning -> "Pronto · AdBlock attivo"
    else -> "Pronto"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun App() {
    val ctx = LocalContext.current
    val appearancePrefs = remember { ctx.getSharedPreferences("appearance", Context.MODE_PRIVATE) }
    // Migrazione preferenze Aspetto pre-suite, senza reset: palette e
    // animated_bg restano le stesse chiavi; il vecchio interruttore "glass"
    // diventa lo sfondo (vetro acceso = Cerchi vetro, spento = Minimale Pixel).
    var palette by remember {
        mutableStateOf(runCatching {
            AppPalette.valueOf(appearancePrefs.getString("palette", AppPalette.DYNAMIC.name)
                ?: AppPalette.DYNAMIC.name)
        }.getOrDefault(AppPalette.DYNAMIC))
    }
    var background by remember {
        mutableStateOf(runCatching {
            appearancePrefs.getString("background_style", null)?.let { BackgroundStyle.valueOf(it) }
                ?: if (appearancePrefs.getBoolean("glass", true)) BackgroundStyle.CERCHI
                else BackgroundStyle.MINIMALE
        }.getOrDefault(BackgroundStyle.CERCHI))
    }
    var themeMode by remember {
        mutableStateOf(runCatching {
            ThemeMode.valueOf(appearancePrefs.getString("theme_mode", ThemeMode.SISTEMA.name)
                ?: ThemeMode.SISTEMA.name)
        }.getOrDefault(ThemeMode.SISTEMA))
    }
    var glassIntensity by remember {
        mutableStateOf(appearancePrefs.getFloat("glass_intensity", 0.85f))
    }
    var animatedBackground by remember {
        mutableStateOf(appearancePrefs.getBoolean("animated_bg", true))
    }
    // SuiteMotion: Fluido predefinito, chiavi motion_enabled/motion_style
    // sulle stesse preferenze "appearance"; nessuna preferenza toccata.
    var motionEnabled by remember {
        mutableStateOf(SuiteMotionPrefs.isEnabled(ctx))
    }
    var motionStyle by remember {
        mutableStateOf(SuiteMotionPrefs.style(ctx))
    }
    // Suite v1.8: Aspetto fuori dalla navigazione, ingranaggio flottante
    // basso destra come TrascriviLibera/GuidedDebloat. Ricorda la modalità.
    var modeState by rememberSaveable(key = "transfer_mode_v112") {
        mutableStateOf("invia") }
    // Valori salvati pre-v1.12.0 (home/file/cavo/adblock) normalizzati.
    val mode = transferNormalizeMode(modeState)
    fun setMode(value: String) { modeState = transferNormalizeMode(value) }
    var showAppearance by rememberSaveable { mutableStateOf(false) }
    // Pannello rapido (v1.11.2): pressione lunga sull'ingranaggio.
    var showQuickPanel by remember { mutableStateOf(false) }
    var quickHintSeen by remember {
        mutableStateOf(appearancePrefs.getBoolean(QuickPanelLogic.HINT_KEY, false)) }
    fun dismissQuickHint() {
        quickHintSeen = true
        appearancePrefs.edit().putBoolean(QuickPanelLogic.HINT_KEY, true).apply()
    }
    var appearanceFromState by rememberSaveable { mutableStateOf("invia") }
    val appearanceFrom = transferNormalizeMode(appearanceFromState)
    var showExit by remember { mutableStateOf(false) }
    var suiteMessage by remember { mutableStateOf<String?>(null) }
    val transferRunning by LocalTransfer.running.collectAsState()
    val usbRunning by UsbTransfer.running.collectAsState()
    val modeNames = mapOf(
        "invia" to "Invia · Passaggio completo",
        "invia-file" to "Invia · Trasferimento file",
        "invia-cavo" to "Invia · Cavo USB",
        "ricevi" to "Ricevi · Passaggio completo",
        "ricevi-file" to "Ricevi · Trasferimento file",
        "ricevi-cavo" to "Ricevi · Cavo USB",
        "utility" to "Utility")
    val fileOpenRequests by FileTransferInbox.openRequests.collectAsState()
    LaunchedEffect(fileOpenRequests) {
        if (fileOpenRequests > 0) { showAppearance = false; setMode("invia-file") }
    }

    AllTheWayTransferTheme(background = background, themeMode = themeMode,
        palette = palette, glassIntensity = glassIntensity) {
        val dark = isDarkTheme(themeMode)
        val view = LocalView.current
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
        }
        // Gesture/tasto Indietro coerente con la suite: Aspetto torna alla
        // sezione di partenza; sotto-sezione torna al passaggio della sua
        // sezione; sezione non principale torna a Invia; da Invia chiede
        // conferma uscita, con avviso se un trasferimento è in corso.
        BackHandler {
            when {
                // Indietro chiude solo il pannello rapido, sezione intatta.
                showQuickPanel -> showQuickPanel = false
                showExit -> { AppLog.info("Back", "Chiudo conferma uscita"); showExit = false }
                showAppearance -> {
                    AppLog.info("Back", "Aspetto -> ${modeNames[appearanceFrom]}")
                    showAppearance = false; setMode(appearanceFrom)
                }
                transferBackMode(mode) != null -> {
                    val target = transferBackMode(mode)!!
                    AppLog.info("Back", "${modeNames[mode]} -> ${modeNames[target]}")
                    setMode(target)
                }
                else -> {
                    AppLog.info("Back", "Da Invia: chiedo conferma uscita (trasferimento=$transferRunning)")
                    showExit = true
                }
            }
        }
        if (showExit) {
            AlertDialog(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(32.dp),
                onDismissRequest = { showExit = false },
                title = { Text("Uscire da All the Way Transfer?") },
                text = {
                    Text(if (transferRunning)
                        "Trasferimento in corso: uscire lo interrompe. " +
                            "I file già ricevuti restano sul telefono."
                    else "Vuoi chiudere l'app?")
                },
                confirmButton = {
                    SuiteTextButton(onClick = {
                        AppLog.info("Back", "Uscita confermata (trasferimento=$transferRunning)")
                        showExit = false
                        if (transferRunning) LocalTransfer.cancelDownload(true)
                        (ctx as? Activity)?.finish()
                    }) { Text("Esci") }
                },
                dismissButton = {
                    SuiteTextButton(onClick = {
                        AppLog.info("Back", "Uscita annullata"); showExit = false
                    }) { Text("Annulla") }
                },
            )
        }
        var crashReport by remember { mutableStateOf(CrashLog.pending(ctx)) }
        crashReport?.let { report ->
            AlertDialog(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(32.dp),
                onDismissRequest = { CrashLog.clear(ctx); crashReport = null },
                title = { Text("Si è chiusa per un errore") },
                text = { Text("Alla scorsa apertura l'app si è arrestata. Copia il log e invialo a Nino per la correzione.\n\n" + report.take(1200)) },
                confirmButton = {
                    SuiteTextButton(onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("All the Way Transfer crash", report))
                        suiteMessage = "Log errore copiato"
                    }) { Text("Copia log") }
                },
                dismissButton = {
                    SuiteTextButton(onClick = { CrashLog.clear(ctx); crashReport = null }) { Text("Chiudi") }
                },
            )
        }
        // SuiteMotion: preset/toggle da Aspetto, scala animazioni di
        // sistema rispettata, token pre-riscaldati dopo il primo frame.
        val motionOn = motionEnabled && rememberSystemAnimationsEnabled()
        CompositionLocalProvider(
            LocalContentColor provides MaterialTheme.colorScheme.onSurface,
            LocalSuiteMotionEnabled provides motionOn,
            LocalSuiteMotionStyle provides motionStyle,
        ) {
        SuiteMotionWarmUp()
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val compact = maxHeight < 480.dp || maxWidth < 340.dp
            // Sfondo suite dietro, mai intercetta i tocchi; animazione in
            // pausa durante trasferimento (Wi-Fi o USB), con animazioni
            // interfaccia spente e in finestra piccola: mai competere con
            // progresso e operazioni.
            AppBackground(background, dark,
                animate = animatedBackground && motionOn && !transferRunning &&
                    !usbRunning && !compact)
            // Transizione SuiteMotion tra modalità e Aspetto; ferma
            // durante trasferimento Wi-Fi/USB, dove progresso e liste
            // devono restare fermi e chiari su entrambi i telefoni.
            CompositionLocalProvider(
                LocalSuiteMotionEnabled provides
                    (motionOn && !transferRunning && !usbRunning),
            ) {
            SuiteScreenTransition(
                screenKey = if (showAppearance) 99 else when (mode) {
                    "invia" -> 10; "invia-file" -> 11; "invia-cavo" -> 12
                    "ricevi" -> 20; "ricevi-file" -> 21; "ricevi-cavo" -> 22
                    else -> 30
                },
            ) {
            if (showAppearance) {
                AppearanceScreen(
                    background = background,
                    onBackground = {
                        background = it
                        appearancePrefs.edit().putString("background_style", it.name)
                            .putBoolean("glass", it != BackgroundStyle.MINIMALE).apply()
                    },
                    themeMode = themeMode,
                    onThemeMode = {
                        themeMode = it
                        appearancePrefs.edit().putString("theme_mode", it.name).apply()
                    },
                    palette = palette,
                    onPalette = {
                        palette = it
                        appearancePrefs.edit().putString("palette", it.name).apply()
                    },
                    animated = animatedBackground,
                    onAnimated = {
                        animatedBackground = it
                        appearancePrefs.edit().putBoolean("animated_bg", it).apply()
                    },
                    glassIntensity = glassIntensity,
                    onGlassIntensity = {
                        glassIntensity = it
                        appearancePrefs.edit().putFloat("glass_intensity", it).apply()
                    },
                    motionEnabled = motionEnabled,
                    onMotionEnabled = {
                        motionEnabled = it
                        SuiteMotionPrefs.setEnabled(ctx, it)
                        AppLog.info("Aspetto", "Animazioni interfaccia: $it")
                    },
                    motionStyle = motionStyle,
                    onMotionStyle = {
                        motionStyle = it
                        SuiteMotionPrefs.setStyle(ctx, it)
                        AppLog.info("Aspetto", "Stile animazioni: ${it.label}")
                    },
                    onBack = {
                        AppLog.info("Back", "Aspetto chiuso con Indietro -> ${modeNames[appearanceFrom]}")
                        showAppearance = false; setMode(appearanceFrom)
                    },
                    onMessage = { suiteMessage = it },
                )
            } else {
                AppContent(mode = mode, onModeChange = {
                    if (it != mode) AppLog.info("Nav", "${modeNames[mode]} -> ${modeNames[it]}")
                    setMode(it)
                }, suiteMessage = suiteMessage)
            }
            }
            }
            // Ingranaggio flottante Aspetto (specifica definitiva suite,
            // TrascriviLibera v1.5): QUADRATO 64dp, angoli 22dp, foreground
            // con ombra evidente 14dp, basso destra margini 18dp/24dp +
            // insets. Frosted tinta accento Monet (seme palette, o primary
            // dynamic Material You con Sistema) mescolato 22% con la
            // superficie, opacita 90%, bordo 1dp accento 55%, icona 30dp.
            // Nascosto in Aspetto e in finestra piccola/compatta.
            if (!compact && !showAppearance) {
                val scheme = MaterialTheme.colorScheme
                val accent = if (palette == AppPalette.DYNAMIC) scheme.primary else palette.seed
                val gearSurface = lerp(accent, scheme.surfaceContainerHighest, 0.22f)
                    .copy(alpha = 0.90f)
                val gearInteraction = remember {
                    androidx.compose.foundation.interaction.MutableInteractionSource()
                }
                Surface(
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .padding(WindowInsets.systemBars.asPaddingValues())
                        .padding(end = 18.dp, bottom = 24.dp)
                        .size(64.dp)
                        // SuiteMotion: pressione a molla, posizione invariata.
                        .suitePressScale(gearInteraction, small = true)
                        .clip(RoundedCornerShape(22.dp))
                        // Tocco singolo: Aspetto (invariato). Pressione
                        // lunga: pannello rapido sulla sezione corrente.
                        .combinedClickable(
                            interactionSource = gearInteraction,
                            indication = ripple(),
                            onClick = {
                                appearanceFromState = mode; showAppearance = true
                                AppLog.info("Aspetto", "Aperto da ingranaggio (da ${modeNames[mode]})")
                            },
                            onLongClick = {
                                dismissQuickHint()
                                showQuickPanel = true
                                AppLog.info("Aspetto", "Pannello rapido da ingranaggio (da ${modeNames[mode]})")
                            },
                            onLongClickLabel = "Apri pannello rapido",
                        ),
                    shape = RoundedCornerShape(22.dp),
                    color = gearSurface,
                    contentColor = if (gearSurface.luminance() > 0.45f)
                        Color(0xFF10131D) else Color.White,
                    shadowElevation = 14.dp,
                    tonalElevation = 6.dp,
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Settings,
                            contentDescription = "Impostazioni aspetto",
                            modifier = Modifier.size(30.dp))
                    }
                }
            }
            // Suggerimento una tantum sopra l'ingranaggio.
            if (!compact && !showAppearance && !showQuickPanel &&
                QuickPanelLogic.shouldShowHint(quickHintSeen)) {
                Row(
                    Modifier.align(Alignment.BottomEnd)
                        .padding(WindowInsets.systemBars.asPaddingValues())
                        .padding(end = 18.dp, bottom = 96.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme
                            .surfaceContainerHigh.copy(alpha = 0.95f))
                        .padding(start = 12.dp, end = 4.dp,
                            top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Tieni premuto: pannello rapido",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, softWrap = false)
                    SuiteIconButton(onClick = { dismissQuickHint() }) {
                        Icon(Icons.Filled.Close,
                            contentDescription = "Chiudi suggerimento",
                            modifier = Modifier.size(16.dp))
                    }
                }
            }
            // Pannello rapido sopra la sezione corrente: cambi immediati,
            // trasferimento/TV Box e sezione intatti.
            QuickPanelSheet(
                visible = showQuickPanel && !showAppearance,
                themeMode = themeMode,
                onThemeMode = {
                    themeMode = it
                    appearancePrefs.edit().putString("theme_mode", it.name).apply()
                },
                motionEnabled = motionEnabled,
                onMotionEnabled = {
                    motionEnabled = it
                    SuiteMotionPrefs.setEnabled(ctx, it)
                    AppLog.info("Aspetto", "Animazioni interfaccia: $it")
                },
                motionStyle = motionStyle,
                onMotionStyle = {
                    motionStyle = it
                    SuiteMotionPrefs.setStyle(ctx, it)
                    AppLog.info("Aspetto", "Stile animazioni: ${it.label}")
                },
                background = background,
                onBackground = {
                    background = it
                    appearancePrefs.edit().putString("background_style", it.name)
                        .putBoolean("glass", it != BackgroundStyle.MINIMALE).apply()
                },
                onOpenAppearance = {
                    showQuickPanel = false
                    appearanceFromState = mode; showAppearance = true
                },
                onDismiss = { showQuickPanel = false },
            )
        }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppContent(
    mode: String, onModeChange: (String) -> Unit,
    suiteMessage: String? = null,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var categories by remember { mutableStateOf<List<TransferCategory>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var scanning by remember { mutableStateOf(false) }
    var scannedUrl by remember { mutableStateOf<String?>(null) }

    val transferUrl by LocalTransfer.url.collectAsState()
    val transferRunning by LocalTransfer.running.collectAsState()
    val progress by LocalTransfer.progress.collectAsState()
    val progressLabel by LocalTransfer.progressLabel.collectAsState()
    val linkStatus by LocalTransfer.linkStatus.collectAsState()
    val transferLog by LocalTransfer.log.collectAsState()
    val foundPhones by LanDiscovery.found.collectAsState()
    val lanSearching by LanDiscovery.searching.collectAsState()
    val suppressedPhones by LanDiscovery.suppressed.collectAsState()
    val wifiPeers by WifiDirect.peers.collectAsState()
    val wifiStatus by WifiDirect.status.collectAsState()
    val wifiGroup by WifiDirect.groupInfo.collectAsState()
    val hotspotStatus by LocalHotspot.status.collectAsState()
    val installChecks by LocalTransfer.installChecks.collectAsState()
    val installDialogVisible by LocalTransfer.installDialogVisible.collectAsState()
    val receivedReport by LocalTransfer.receivedReport.collectAsState()
    val whatsappResult by LocalTransfer.whatsappResult.collectAsState()
    val usbRunningGlobal by UsbTransfer.running.collectAsState()
    val usbProgressGlobal by UsbTransfer.progress.collectAsState()
    val usbProgressLabelGlobal by UsbTransfer.progressLabel.collectAsState()
    val cableDevicesGlobal by UsbTransfer.cableDevices.collectAsState()

    fun rescan() {
        if (scanning) return
        scanning = true
        scope.launch {
            // Mai chiudere l'app per un errore di scansione (vecchi Android inclusi).
            val result = runCatching {
                withContext(Dispatchers.IO) { CategoryScanner.scan(ctx) }
            }.onFailure {
                AppLog.info("Scansione", "Errore: ${it.javaClass.simpleName}: ${it.message}")
                message = "Scansione non riuscita: ${it.message ?: it.javaClass.simpleName}"
            }.getOrDefault(emptyList())
            categories = result
            selected = result.map { it.id }.toSet()
            scanning = false
        }
    }
    LaunchedEffect(Unit) { rescan() }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()) { rescan() }
    fun requestDataPermissions() {
        val permissions = mutableListOf(
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.WRITE_CONTACTS,
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR,
            Manifest.permission.READ_SMS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.POST_NOTIFICATIONS,
        )
        if (Build.VERSION.SDK_INT >= 33) {
            permissions += Manifest.permission.READ_MEDIA_IMAGES
            permissions += Manifest.permission.READ_MEDIA_VIDEO
            permissions += Manifest.permission.READ_MEDIA_AUDIO
            permissions += Manifest.permission.NEARBY_WIFI_DEVICES
        } else {
            permissions += Manifest.permission.READ_EXTERNAL_STORAGE
            if (Build.VERSION.SDK_INT < 29) {
                permissions += Manifest.permission.WRITE_EXTERNAL_STORAGE
            }
            permissions += Manifest.permission.ACCESS_FINE_LOCATION
        }
        permissionLauncher.launch(permissions.toTypedArray())
    }
    fun requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT < 30) {
            message = "Su questo Android basta il permesso di lettura file (Concedi permessi)"
            return
        }
        runCatching {
            ctx.startActivity(Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${ctx.packageName}")))
            message = "Attiva «Consenti accesso a tutti i file», poi torna qui e aggiorna la scansione"
        }.onFailure {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        }
    }
    fun nearbyPermissionOk(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33)
            Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
        val ok = CategoryScanner.hasPermission(ctx, permission)
        if (!ok) permissionLauncher.launch(arrayOf(permission))
        return ok
    }

    // Ricerca automatica stessa rete in Ricevi + popup di collegamento.
    // Occupato anche in attesa QR 2 / connessione stabilita: niente popup
    // e niente nuova discovery mentre una sessione è aperta.
    var lanSearchRequested by remember { mutableStateOf(false) }
    var showNoPhoneDialog by remember { mutableStateOf(false) }
    val transferBusy = transferRunning || LocalTransfer.sessionOpen
    LaunchedEffect(mode) {
        if (mode == "ricevi" && !transferBusy) {
            lanSearchRequested = LanDiscovery.listen(reason = "ingresso in Ricevi")
        }
    }
    LaunchedEffect(transferBusy) {
        if (transferBusy) {
            showNoPhoneDialog = false
            LanDiscovery.stopListen("trasferimento attivo o sessione collegata")
        }
    }
    LaunchedEffect(lanSearching) {
        if (lanSearchRequested && !lanSearching) {
            lanSearchRequested = false
            if (foundPhones.isEmpty() && mode == "ricevi" && !transferBusy) {
                showNoPhoneDialog = true
            }
        }
    }
    // Hotspot/gruppo pronti dopo l'avvio: rigenera il QR con nome/password e IP giusto.
    LaunchedEffect(hotspotStatus, wifiGroup) {
        if (LocalHotspot.ssid != null || WifiDirect.groupFormed) {
            LocalTransfer.refreshAddressForHotspot()
        }
    }
    LaunchedEffect(scannedUrl) {
        val url = scannedUrl ?: return@LaunchedEffect
        scannedUrl = null
        if (url.startsWith("WIFI:")) {
            fun unesc(v: String) = v.replace("\\;", ";").replace("\\,", ",")
                .replace("\\:", ":").replace("\\\\", "\\")
            val ssid = Regex("S:((?:\\\\.|[^;])+)").find(url)?.groupValues?.get(1)?.let { unesc(it) }
            val pass = Regex("P:((?:\\\\.|[^;])+)").find(url)?.groupValues?.get(1)?.let { unesc(it) }
            if (ssid != null && pass != null) {
                message = "QR hotspot letto: collegamento automatico a $ssid…"
                val sec = Regex("T:([^;]*)").find(url)?.groupValues?.get(1) ?: "WPA"
                LocalTransfer.joinHotspot(ctx, ssid, pass, sec)
            } else message = "QR hotspot non valido"
            return@LaunchedEffect
        }
        val hasHotspot = url.contains("ssid=") && url.contains("pass=")
        message = if (hasHotspot) "QR letto: collegamento automatico all'hotspot temporaneo…"
            else "QR letto: collegamento automatico sulla rete locale…"
        LocalTransfer.downloadInApp(ctx, url, useWifiDirect = hasHotspot)
    }

    val selectedCategories = categories.filter { it.id in selected }
    val selectedFiles = selectedCategories.flatMap { it.files }
    val selectedBytes = selectedCategories.sumOf { it.totalBytes }

    // Sezione/sotto-sezione v1.12.0 dalla modalità; stato in memoria
    // cambiando sezione: scroll per modalità, ruolo file e dominio
    // personalizzato AdBlock vivono qui nella radice, mai azzerati
    // dal cambio sezione. Categorie/selezione sono già qui sopra.
    val section = transferSectionForMode(mode)
    val sub = transferSubForMode(mode)
    val adBlockRunning by AdBlockVpnService.running.collectAsState()
    val fileRoleState = rememberSaveable(key = "file_role") {
        mutableStateOf("invia") }
    val customDomainState = rememberSaveable(key = "utility_custom_domain") {
        mutableStateOf("") }
    val inviaScroll = rememberScrollState()
    val inviaFileScroll = rememberScrollState()
    val inviaCavoScroll = rememberScrollState()
    val riceviScroll = rememberScrollState()
    val riceviFileScroll = rememberScrollState()
    val riceviCavoScroll = rememberScrollState()
    val utilityScroll = rememberScrollState()
    val contentScroll = when (mode) {
        "invia-file" -> inviaFileScroll
        "invia-cavo" -> inviaCavoScroll
        "ricevi" -> riceviScroll
        "ricevi-file" -> riceviFileScroll
        "ricevi-cavo" -> riceviCavoScroll
        "utility" -> utilityScroll
        else -> inviaScroll
    }
    // Ruolo file e sezione sempre d'accordo: aprendo File da Invia o
    // Ricevi il ruolo segue la sezione; il selettore Invia/Ricevi
    // dentro Trasferimento file sposta anche la sezione in testa.
    LaunchedEffect(section, sub) {
        if (sub == "file") {
            val wanted = if (section == TransferSection.RICEVI) "ricevi" else "invia"
            if (fileRoleState.value != wanted) fileRoleState.value = wanted
        }
    }
    LaunchedEffect(fileRoleState.value, sub) {
        if (sub == "file") {
            val wantedSection = if (fileRoleState.value == "ricevi")
                TransferSection.RICEVI else TransferSection.INVIA
            if (wantedSection != section)
                onModeChange(transferModeFor(wantedSection, "file"))
        }
    }

    // Intestazione fissa v1.12.0 (piano UI suite): titolo, stato
    // sempre visibile e menu "Cosa vuoi fare?" con una sezione alla
    // volta. Contenuto sotto la status bar e sopra la navigation
    // bar su qualsiasi telefono (notch, punch-hole, gesture); lo
    // sfondo vetro resta edge-to-edge dietro, ingranaggio sollevato
    // sopra gli insets, ultimo contenuto raggiungibile.
    val systemInsets = WindowInsets.systemBars
        .union(WindowInsets.displayCutout).asPaddingValues()
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow
                    .copy(alpha = 0.92f))
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("All the Way Transfer",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1, softWrap = false,
                overflow = TextOverflow.Ellipsis)
            // Stato sempre visibile in testa: attività, collegamento,
            // selezione e AdBlock, qualunque sezione sia aperta.
            Text(
                transferActivityLabel(
                    transferRunning = transferRunning,
                    progressPercent = (progress * 100).toInt(),
                    usbRunning = usbRunningGlobal,
                    sessionOpen = LocalTransfer.sessionOpen,
                    adBlockRunning = adBlockRunning,
                ),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1, softWrap = false,
                overflow = TextOverflow.Ellipsis)
            Text(
                (linkStatus?.let { "$it · " } ?: "") +
                    "${selectedFiles.size} elementi selezionati · " +
                    LocalTransfer.formatSize(selectedBytes) +
                    " · AdBlock " + if (adBlockRunning) "attivo" else "spento",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("Cosa vuoi fare?",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1, softWrap = false)
            // Chip interi in FlowRow: a carattere grande vanno a capo
            // interi, etichette mai spezzate a metà parola.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TransferSection.entries.forEach { sec ->
                    SuiteFilterChip(
                        selected = section == sec,
                        onClick = {
                            // Stessa sotto-sezione nell'altra direzione
                            // (File/Cavo restano File/Cavo); da Utility
                            // si riparte dal passaggio completo.
                            onModeChange(transferModeFor(sec,
                                if (section == TransferSection.UTILITY)
                                    "passaggio" else sub))
                        },
                        leadingIcon = {
                            Icon(
                                when (sec) {
                                    TransferSection.INVIA -> Icons.Filled.Upload
                                    TransferSection.RICEVI -> Icons.Filled.Download
                                    TransferSection.UTILITY -> Icons.Filled.Build
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        label = {
                            Text(sec.label, maxLines = 1, softWrap = false)
                        },
                    )
                }
            }
            Text(transferSectionHint(section),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (section != TransferSection.UTILITY) {
                // Sotto-sezioni esistenti, una alla volta; etichette
                // intere, a capo intere a carattere grande.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        Triple("passaggio", "Passaggio completo", Icons.Filled.Home),
                        Triple("file", "Trasferimento file", Icons.Filled.Folder),
                        Triple("cavo", "Cavo USB", Icons.Filled.Usb),
                    ).forEach { (id, label, icon) ->
                        if (sub == id) {
                            SuiteButton(onClick = {
                                onModeChange(transferModeFor(section, id))
                            }) {
                                Icon(icon, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(label, maxLines = 1, softWrap = false)
                            }
                        } else {
                            SuiteOutlinedButton(onClick = {
                                onModeChange(transferModeFor(section, id))
                            }) {
                                Icon(icon, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(label, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth()
                .verticalScroll(contentScroll).padding(
                    PaddingValues(
                        start = 16.dp, end = 16.dp, top = 12.dp,
                        // Padding inferiore ampio: l'ultimo contenuto
                        // non finisce sotto l'ingranaggio flottante né
                        // compenetrato con la navbar di sistema.
                        bottom = systemInsets.calculateBottomPadding() + 108.dp,
                    )
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        suiteMessage?.let { Text(it, fontWeight = FontWeight.Bold) }
        message?.let { Text(it, fontWeight = FontWeight.Bold) }

        // Collegamento Wi-Fi attivo: il cavo si può aggiungere senza
        // interrompere la sessione. Il pulsante apre la sezione autonoma
        // Cavo USB e avvia subito la ricerca/importazione turbo.
        if (transferBusy && sub != "cavo") {
            val usbDevice = cableDevicesGlobal.firstOrNull()
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("✔ Collegato tramite Wi-Fi", fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium)
                    Text(linkStatus ?: "Sessione Wi-Fi / Wi-Fi Direct / hotspot attiva: " +
                        "il trasferimento continua anche se apri la sezione Cavo USB.",
                        style = MaterialTheme.typography.bodySmall)
                    if (transferRunning || progress > 0f) {
                        ExpressiveProgress(progress, progressLabel)
                    }
                    if (usbRunningGlobal || usbProgressGlobal > 0f) {
                        Text("Progresso combinato Wi-Fi + USB", fontWeight = FontWeight.Bold)
                        ExpressiveProgress(
                            ((progress + usbProgressGlobal) / 2f).coerceIn(0f, 1f),
                            "Wi-Fi ${(progress * 100).toInt()}% · USB ${(usbProgressGlobal * 100).toInt()}%" +
                                (usbProgressLabelGlobal?.let { " · $it" } ?: ""))
                    } else {
                        Text(when {
                            usbDevice == null -> "Cavo USB: nessun dispositivo rilevato finora. " +
                                "Collega i telefoni con cavo OTG e scegli «Trasferimento file» sull'altro telefono."
                            usbDevice.mtp -> "Cavo USB rilevato: ${usbDevice.name} · MTP sì" +
                                if (usbDevice.adb) " · Debug USB sì" else " · Debug USB no"
                            else -> "Cavo USB rilevato: ${usbDevice.name} · MTP no" +
                                if (usbDevice.adb) " · Debug USB sì" else " · Debug USB no"
                        }, style = MaterialTheme.typography.bodySmall)
                    }
                    SuiteButton(onClick = {
                        onModeChange(transferModeFor(section, "cavo"))
                        UsbTransfer.refreshDevices(ctx)
                        if (!usbRunningGlobal) UsbTransfer.importFromFirstDevice(ctx)
                    }, Modifier.fillMaxWidth(), enabled = !usbRunningGlobal) {
                        Icon(Icons.Filled.Usb, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (usbRunningGlobal) "Turbo Wi-Fi + USB in corso…"
                            else "Velocizza con cavo USB", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        // Avviso interferenza: AdBlock attivo mentre si prepara/fa un trasferimento.
        if (adBlockRunning && section != TransferSection.UTILITY) {
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("AdBlock attivo", fontWeight = FontWeight.Bold)
                    Text("L'app è esclusa dalla VPN e il traffico locale del " +
                        "trasferimento non ci passa dentro. Se però la scoperta sulla " +
                        "stessa rete non trova l'altro telefono, ferma l'AdBlock " +
                        "durante il trasferimento e riattivalo dopo.",
                        style = MaterialTheme.typography.bodySmall)
                    SuiteOutlinedButton(onClick = {
                        ctx.startService(Intent(ctx, AdBlockVpnService::class.java)
                            .setAction(AdBlockVpnService.ACTION_STOP))
                        message = "AdBlock disattivato per il trasferimento"
                    }, Modifier.fillMaxWidth()) { Text("Ferma AdBlock per il trasferimento") }
                }
            }
        }

        // Cavo USB / turbo: categoria dedicata. Un trasferimento Wi-Fi in
        // corso continua mentre importi via cavo (turbo senza duplicati).
        if (sub == "cavo") {
            val usbStatus by UsbTransfer.status.collectAsState()
            val usbDevices by UsbTransfer.devicesLabel.collectAsState()
            val cableDevices by UsbTransfer.cableDevices.collectAsState()
            val usbRunning by UsbTransfer.running.collectAsState()
            val usbProgress by UsbTransfer.progress.collectAsState()
            val usbProgressLabel by UsbTransfer.progressLabel.collectAsState()
            val usbLog by UsbTransfer.log.collectAsState()
            LaunchedEffect(mode) { UsbTransfer.refreshDevices(ctx) }
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Cavo USB", fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium)
                    Text("Questa sezione è autonoma: puoi usarla da sola per importare " +
                        "dal telefono collegato, oppure aggiungerla a un trasferimento " +
                        "Wi-Fi già collegato per lavorare in turbo senza interromperlo.",
                        style = MaterialTheme.typography.bodySmall)
                    if (transferBusy) {
                        Text("✔ Collegato tramite Wi-Fi: la sessione resta attiva mentre " +
                            "usi il cavo. Tocca «Importa via cavo» per aggiungere il canale USB.",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodySmall)
                        if (transferRunning || progress > 0f) {
                            Text("Canale Wi-Fi", fontWeight = FontWeight.Bold)
                            ExpressiveProgress(progress, progressLabel)
                        }
                    } else {
                        Text("Nessun trasferimento Wi-Fi attivo: l'importazione via cavo " +
                            "funziona comunque da sola. Per il turbo, collega prima i telefoni " +
                            "da Passaggio completo o Trasferimento file, poi torna qui: " +
                            "troverai il pulsante «Velocizza con cavo USB».",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Ruoli: il telefono NUOVO (es. TCL 50 NXTPAPER) fa da host OTG e " +
                        "importa; il telefono VECCHIO (es. Galaxy J6+) va collegato col cavo, " +
                        "sbloccato e impostato su «Trasferimento file» (MTP) nella notifica USB. " +
                        "Se il nuovo non supporta host OTG, inverti i ruoli. I file arrivano in " +
                        "Download/AllTheWayTransfer/USB divisi per categoria; quelli già presenti " +
                        "con la stessa dimensione vengono saltati.",
                        style = MaterialTheme.typography.bodySmall)
                    if (cableDevices.isEmpty()) {
                        usbDevices?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                    cableDevices.forEach { info ->
                        Text("Dispositivo collegato: ${info.name}" +
                            (info.manufacturer?.let { " · $it" } ?: ""),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodyMedium)
                        Text(if (info.mtp)
                            "✔ Trasferimento file (MTP): sì — i file si possono importare via cavo."
                            else
                            "✖ Trasferimento file (MTP): no — sull'altro telefono apri la " +
                                "notifica USB e scegli «Trasferimento file», sbloccato. " +
                                "Senza MTP l'importazione via cavo non può copiare i file.",
                            style = MaterialTheme.typography.bodySmall)
                        Text(if (info.adb)
                            "✔ Debug USB (ADB): rilevato — sull'altro telefono il debug USB è " +
                                "attivo (interfaccia ADB presente). Significa che un PC con adb " +
                                "potrebbe avviare Shizuku su quel telefono; questa app lo rileva " +
                                "ma in questa versione non lo avvia da sola via cavo (vedi sotto)."
                            else
                            "✖ Debug USB (ADB): non rilevato — sull'altro telefono il debug USB " +
                                "è spento o non esposto sul cavo. Per accenderlo: Opzioni " +
                                "sviluppatore → Debug USB. Non serve per copiare i file via MTP.",
                            style = MaterialTheme.typography.bodySmall)
                        Text("Interfacce USB: ${info.interfacesLabel}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Shizuku sul telefono vecchio (es. Galaxy J6+, Android 8.1)",
                        fontWeight = FontWeight.Bold)
                    Text("Chiaro e onesto: questa versione riconosce il Debug USB sul cavo, " +
                        "ma NON avvia Shizuku sull'altro telefono da sola. Le librerie ADB " +
                        "open-source mature parlano via rete (TCP/wireless), non via cavo USB " +
                        "da telefono a telefono; un avvio via cavo richiederebbe un client ADB " +
                        "USB con autorizzazione RSA non ancora validato su dispositivi reali, " +
                        "e non vogliamo fingere che funzioni. Per avviare Shizuku sul J6+ " +
                        "serve un PC, una volta a ogni riavvio del J6+:\n" +
                        "1. Sul J6+ installa Shizuku (copia inclusa in questa app sul telefono " +
                        "nuovo, oppure Play Store/GitHub) e apri Shizuku una volta.\n" +
                        "2. Sul J6+: Opzioni sviluppatore → attiva «Debug USB».\n" +
                        "3. Collega il J6+ al PC col cavo, sbloccato; sul J6+ accetta la " +
                        "richiesta di autorizzazione con l'impronta RSA del PC (spunta " +
                        "«Consenti sempre» se vuoi).\n" +
                        "4. Sul PC, con adb (platform-tools) installato, esegui il comando " +
                        "ufficiale qui sotto.\n" +
                        "5. Sul J6+ apri Shizuku: deve dire che è in esecuzione (adb). " +
                        "Da lì All the Way Transfer sul J6+ lo può usare.\n" +
                        "Nota: per installare automaticamente le app RICEVUTE serve Shizuku " +
                        "sul telefono che riceve. Se riceve il TCL nuovo (Android 11+), " +
                        "Shizuku si avvia lì col debug wireless, senza PC e senza cavo.",
                        style = MaterialTheme.typography.bodySmall)
                    Text(UsbTransfer.SHIZUKU_PC_COMMAND,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold)
                    SuiteOutlinedButton(onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText(
                            "Comando Shizuku", UsbTransfer.SHIZUKU_PC_COMMAND))
                        message = "Comando Shizuku copiato: incollalo sul PC collegato al telefono vecchio"
                    }, Modifier.fillMaxWidth()) {
                        Text("Copia comando per il PC")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SuiteOutlinedButton(onClick = { UsbTransfer.refreshDevices(ctx) },
                            Modifier.weight(1f)) { Text("Cerca USB", maxLines = 1, softWrap = false) }
                        SuiteButton(onClick = { UsbTransfer.importFromFirstDevice(ctx) },
                            Modifier.weight(1f), enabled = !usbRunning) {
                            Text(if (usbRunning) "Importazione…" else "Importa via cavo", maxLines = 1, softWrap = false)
                        }
                    }
                    Text("Turbo Wi-Fi + USB", fontWeight = FontWeight.Bold)
                    Text(if (transferBusy)
                        "Il Wi-Fi è già collegato: importando via cavo, i due canali " +
                            "lavorano in parallelo e si dividono i file con un registro di " +
                            "coordinamento (nome + dimensione), così nessun file viene " +
                            "trasferito due volte o scritto da entrambi."
                        else
                        "Quando un trasferimento Wi-Fi sarà collegato, da qui potrai " +
                            "aggiungere il cavo in parallelo: i file verranno divisi tra " +
                            "i due canali senza duplicati. Nel frattempo puoi importare " +
                            "subito solo via cavo.",
                        style = MaterialTheme.typography.bodySmall)
                    if (transferBusy && (usbRunning || usbProgress > 0f)) {
                        Text("Progresso combinato", fontWeight = FontWeight.Bold)
                        ExpressiveProgress(
                            ((progress + usbProgress) / 2f).coerceIn(0f, 1f),
                            "Wi-Fi ${(progress * 100).toInt()}% · USB ${(usbProgress * 100).toInt()}%")
                    }
                    if (usbRunning || usbProgress > 0f) {
                        ExpressiveProgress(usbProgress, usbProgressLabel)
                    }
                    if (usbRunning) {
                        SuiteOutlinedButton(onClick = { UsbTransfer.cancel() },
                            Modifier.fillMaxWidth()) { Text("Interrompi importazione USB") }
                    }
                    usbStatus?.let { Text(it, fontWeight = FontWeight.Bold) }
                    usbLog.takeLast(5).forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        if (mode == "invia") {
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Totale selezionato", style = MaterialTheme.typography.bodySmall)
                    Text("${selectedFiles.size} elementi · ${LocalTransfer.formatSize(selectedBytes)}",
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Tutto è preselezionato: deseleziona ciò che non vuoi trasferire.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SuiteOutlinedButton(onClick = { requestDataPermissions() }, Modifier.weight(1f)) {
                    Text("Concedi permessi")
                }
                SuiteOutlinedButton(onClick = { rescan() }, Modifier.weight(1f)) {
                    Text(if (scanning) "Scansione…" else "Aggiorna scansione")
                }
            }
            if (!CategoryScanner.allFilesAccess()) {
                SuiteOutlinedButton(onClick = { requestAllFilesAccess() }, Modifier.fillMaxWidth()) {
                    Text("Accesso a tutti i file (WhatsApp e documenti completi)")
                }
            }
            if (scanning && categories.isEmpty()) {
                Text("Scansione del telefono in corso…")
            }
            categories.forEachIndexed { index, category ->
              key(category.id) {
                var categoryShown by remember(category.id) { mutableStateOf(false) }
                LaunchedEffect(category.id) {
                    kotlinx.coroutines.delay(minOf(index * 40L, 320L))
                    categoryShown = true
                }
                AnimatedVisibility(
                    visible = categoryShown,
                    enter = fadeIn(tween(300)) + slideInVertically(tween(300)) { it / 3 },
                ) {
                GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                    Row(
                        Modifier.padding(12.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(44.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(categoryIcon(category.id), category.title,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        Spacer(Modifier.width(4.dp))
                        Checkbox(
                            checked = category.id in selected,
                            onCheckedChange = { checked ->
                                selected = if (checked) selected + category.id
                                    else selected - category.id
                            },
                        )
                        Column(Modifier.weight(1f)) {
                            Text(category.title, fontWeight = FontWeight.Bold)
                            Text("${category.files.size} elementi · " +
                                LocalTransfer.formatSize(category.totalBytes),
                                style = MaterialTheme.typography.bodySmall)
                            category.note?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                }
              }
            }
            if ("app" in selected) {
                ShizukuDisclaimerCard(ctx) { message = it }
            }
            if ("whatsapp" in selected) {
                GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("WhatsApp alla vecchia maniera", fontWeight = FontWeight.Bold)
                        Text("Prima di inviare: in WhatsApp fai un backup locale aggiornato " +
                            "(Impostazioni → Chat → Backup delle chat) e annota password o " +
                            "chiave di crittografia end-to-end se attiva. Sul nuovo telefono " +
                            "serve lo stesso numero; non cancellare nulla dal vecchio finché " +
                            "il ripristino non è verificato.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            SuiteButton(onClick = {
                if (selectedFiles.isEmpty()) {
                    message = "Nessun elemento selezionato da inviare"
                } else {
                    val address = LocalTransfer.startSend(ctx, selectedFiles)
                    message = if (address != null)
                        "Pronto a inviare sulla stessa rete: sul nuovo telefono apri Ricevi e accetta il popup, oppure inquadra il QR"
                    else "Collegati a una rete Wi-Fi oppure usa hotspot temporaneo / Wi-Fi Direct qui sotto"
                }
            }, Modifier.fillMaxWidth()) { Text("Prepara invio (stessa rete Wi-Fi)") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SuiteOutlinedButton(onClick = {
                    if (nearbyPermissionOk()) {
                        LocalHotspot.start(ctx)
                        if (selectedFiles.isNotEmpty()) LocalTransfer.startSend(ctx, selectedFiles)
                        message = "Hotspot temporaneo in avvio: sul ricevente inquadra prima il QR 1, poi il QR 2"
                    }
                }, Modifier.weight(1f)) { Text("Hotspot temporaneo") }
                SuiteOutlinedButton(onClick = {
                    if (nearbyPermissionOk()) {
                        WifiDirect.init(ctx); WifiDirect.createGroup(WifiBand.AUTO)
                        if (selectedFiles.isNotEmpty()) LocalTransfer.startSend(ctx, selectedFiles)
                        message = "Gruppo Wi-Fi Direct in creazione (mittente): sul ricevente cerca i telefoni vicini e collegati"
                    }
                }, Modifier.weight(1f)) { Text("Crea gruppo (mittente)") }
            }
        } else if (mode == "ricevi") {
            // RICEVI
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SuiteButton(onClick = {
                    val options = GmsBarcodeScannerOptions.Builder()
                        .setBarcodeFormats(Barcode.FORMAT_QR_CODE).enableAutoZoom().build()
                    GmsBarcodeScanning.getClient(ctx, options).startScan()
                        .addOnSuccessListener { barcode ->
                            val value = barcode.rawValue.orEmpty()
                            if (value.startsWith("http") || value.startsWith("WIFI:")) scannedUrl = value
                            else message = "QR letto: $value"
                        }
                        .addOnFailureListener { message = "Scansione QR fallita: ${it.message}" }
                }, Modifier.weight(1f)) { Text("Inquadra QR") }
                SuiteOutlinedButton(onClick = {
                    LanDiscovery.clearSuppression("ricerca manuale")
                    lanSearchRequested = LanDiscovery.listen(reason = "ricerca manuale")
                }, Modifier.weight(1f), enabled = !lanSearching && !transferBusy) {
                    Text(if (lanSearching) "Ricerca in corso…" else "Cerca telefoni")
                }
            }
            if (lanSearching) {
                Text("Ricerca di un telefono con All the Way Transfer sulla stessa rete Wi-Fi…",
                    style = MaterialTheme.typography.bodySmall)
            }
            foundPhones.forEach { phone ->
                SuiteOutlinedButton(onClick = {
                    LanDiscovery.markConnected(phone)
                    LocalTransfer.downloadInApp(ctx, phone.url)
                }, Modifier.fillMaxWidth(), enabled = !transferBusy) {
                    Text("📱 ${phone.name} · scarica nell'app")
                }
            }
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Contatti e calendario automatici", fontWeight = FontWeight.Bold)
                    Text("Quando arrivano, contatti e calendario vengono importati da soli " +
                        "in rubrica e nel calendario, saltando i doppioni. Servono i permessi " +
                        "di scrittura contatti e calendario su questo telefono; senza, i file " +
                        "restano in Download/AllTheWayTransfer da importare a mano.",
                        style = MaterialTheme.typography.bodySmall)
                    SuiteOutlinedButton(onClick = { requestDataPermissions() },
                        Modifier.fillMaxWidth()) {
                        Text("Concedi permessi contatti e calendario")
                    }
                }
            }
            ShizukuDisclaimerCard(ctx) { message = it }
            var autoInstall by remember { mutableStateOf(LocalTransfer.autoInstallEnabled(ctx)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Installa automaticamente le app ricevute", fontWeight = FontWeight.Bold)
                    Text("Con Shizuku attivo, le app ricevute (split incluse complete) " +
                        "vengono installate subito con checklist, senza Play Store. " +
                        "Senza Shizuku, le split si installano dal pulsante nella checklist.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(autoInstall, {
                    autoInstall = it; LocalTransfer.setAutoInstallEnabled(ctx, it)
                })
            }
            if (!CategoryScanner.allFilesAccess()) {
                SuiteOutlinedButton(onClick = { requestAllFilesAccess() }, Modifier.fillMaxWidth()) {
                    Text("Accesso a tutti i file (per collocare WhatsApp al posto giusto)")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SuiteOutlinedButton(onClick = {
                    if (nearbyPermissionOk()) { WifiDirect.init(ctx); WifiDirect.discover() }
                }, Modifier.weight(1f)) { Text("Cerca telefoni vicini") }
                SuiteOutlinedButton(onClick = {
                    if (nearbyPermissionOk()) { WifiDirect.init(ctx); WifiDirect.createGroup(WifiBand.AUTO) }
                }, Modifier.weight(1f)) { Text("Crea gruppo (mittente)") }
            }
            wifiPeers.forEach { peer ->
                SuiteOutlinedButton(onClick = { WifiDirect.connect(peer, WifiBand.AUTO) },
                    Modifier.fillMaxWidth()) {
                    Text("Collegati a ${peer.deviceName}")
                }
            }
        } else if (sub == "file") {
            FileTransferSection(onMessage = { message = it },
                roleState = fileRoleState) {
                GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Via cavo USB", fontWeight = FontWeight.Bold)
                        Text("Per importare dal vecchio telefono collegato col cavo OTG " +
                            "usa la categoria Cavo USB: ruoli, rilevamento MTP/ADB e " +
                            "importazione per categorie sono lì, in ordine.",
                            style = MaterialTheme.typography.bodySmall)
                        SuiteOutlinedButton(onClick = {
                            onModeChange(transferModeFor(section, "cavo"))
                        }, Modifier.fillMaxWidth()) { Text("Apri Cavo USB") }
                    }
                }
            }
        } else if (section == TransferSection.UTILITY) {
            AdBlockSection(ctx, transferRunning, customDomainState) { message = it }
            UsefulThingsCard(ctx) { message = it }
        }

        // QR hotspot (QR 1) + QR trasferimento (QR 2), sempre visibili in Invia.
        if (mode == "invia") {
            val ssid = LocalHotspot.ssid
            val pass = LocalHotspot.passphrase
            if (!ssid.isNullOrBlank() && !pass.isNullOrBlank()) {
                val qrType = when (LocalHotspot.security) {
                    "wpa3" -> "SAE"; "open" -> "nopass"; else -> "WPA"
                }
                QrCard("QR 1 · Hotspot temporaneo",
                    "WIFI:T:$qrType;S:$ssid;P:$pass;;",
                    "Sul ricevente: Ricevi → Inquadra QR. Poi inquadra il QR 2.")
            }
            transferUrl?.let { address ->
                QrCard("QR 2 · Trasferimento", address,
                    "Inquadra per collegarti e avviare il trasferimento.")
            }
        }

        if (sub != "file") {
            linkStatus?.let { Text("Modalità collegamento: $it", fontWeight = FontWeight.Bold) }
            hotspotStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            wifiStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            wifiGroup?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }

        if (mode != "file" && (transferRunning || progress > 0f)) {
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ExpressiveProgress(progress, progressLabel)
                    SuiteOutlinedButton(
                        onClick = { LocalTransfer.cancelDownload(true) },
                        Modifier.fillMaxWidth()) { Text("Interrompi") }
                }
            }
        }
        if (sub != "file") {
            SuiteOutlinedButton(onClick = {
                LocalTransfer.cancelDownload(true)
                WifiDirect.disconnect(); WifiDirect.unregister(ctx); LocalHotspot.stop()
                message = "Connessione chiusa"
            }, Modifier.fillMaxWidth()) { Text("Chiudi connessione Wi-Fi Direct / hotspot") }
        }

        if (installChecks.isNotEmpty()) {
            val done = installChecks.count { it.status == LocalTransfer.InstallStatus.DONE }
            SuiteOutlinedButton(onClick = { LocalTransfer.showInstallDialog() },
                Modifier.fillMaxWidth()) {
                Text("Checklist installazioni e import: $done/${installChecks.size} completati")
            }
        }
        whatsappResult?.let { result ->
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("WhatsApp: ultimo passaggio", fontWeight = FontWeight.Bold)
                    Text(result)
                    Text("Avvisi: serve lo stesso numero di telefono; le chat nuove sul " +
                        "nuovo telefono e quelle vecchie non si possono unire; non cancellare " +
                        "nulla dal vecchio telefono finché il ripristino non è verificato.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (receivedReport.isNotEmpty()) {
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Rapporto trasferimento", fontWeight = FontWeight.Bold)
                    receivedReport.takeLast(40).forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("File in Download/AllTheWayTransfer, divisi per categoria. " +
                        "Contatti e calendario vengono importati automaticamente " +
                        "(vedi righe qui sopra); SMS e registro chiamate sono export " +
                        "da consultare sul nuovo telefono.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (sub != "file") transferLog.takeLast(8).forEach {
            Text(it, style = MaterialTheme.typography.bodySmall)
        }
        }
    }

    // Popup: telefono rilevato sulla stessa rete.
    val detectedPhone = foundPhones.firstOrNull { phone ->
        phone.url != transferUrl &&
            phone.identityKeys.none { it in suppressedPhones }
    }
    if (detectedPhone != null && (mode == "ricevi" || sub == "file") && !transferBusy) {
        AlertDialog(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(32.dp),
            onDismissRequest = { LanDiscovery.dismiss(detectedPhone) },
            title = { Text("Telefono rilevato sulla stessa rete") },
            text = {
                Text("È stato rilevato ${detectedPhone.name} con All the Way Transfer " +
                    "sulla stessa rete Wi-Fi locale. Vuoi collegarti e avviare il trasferimento?")
            },
            confirmButton = {
                SuiteButton(onClick = {
                    LanDiscovery.markConnected(detectedPhone)
                    message = "Collegamento a ${detectedPhone.name} sulla stessa rete…"
                    LocalTransfer.downloadInApp(ctx, detectedPhone.url, useWifiDirect = false)
                }) { Text("Collegati") }
            },
            dismissButton = {
                SuiteTextButton(onClick = { LanDiscovery.dismiss(detectedPhone) }) { Text("Non ora") }
            },
        )
    }
    if (showNoPhoneDialog && mode == "ricevi" && !transferBusy) {
        AlertDialog(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(32.dp),
            onDismissRequest = { showNoPhoneDialog = false },
            title = { Text("Nessun telefono trovato sulla stessa rete") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Non è stato rilevato un telefono con All the Way Transfer " +
                        "sulla stessa rete Wi-Fi locale. Puoi usare una di queste alternative:")
                    SuiteOutlinedButton(onClick = {
                        showNoPhoneDialog = false
                        if (nearbyPermissionOk()) {
                            WifiDirect.init(ctx); WifiDirect.discover()
                            message = "Ricerca Wi-Fi Direct avviata: sull'altro telefono tocca Crea gruppo (mittente)"
                        }
                    }, Modifier.fillMaxWidth()) { Text("Usa Wi-Fi Direct") }
                    SuiteOutlinedButton(onClick = {
                        showNoPhoneDialog = false
                        message = "Hotspot temporaneo: sull'altro telefono tocca Invia → " +
                            "Hotspot temporaneo, poi qui inquadra prima il QR 1 e poi il QR 2"
                    }, Modifier.fillMaxWidth()) { Text("Usa hotspot temporaneo") }
                    SuiteOutlinedButton(onClick = {
                        showNoPhoneDialog = false
                        LanDiscovery.clearSuppression("ricerca manuale da popup")
                        lanSearchRequested = LanDiscovery.listen(reason = "ricerca manuale da popup")
                    }, Modifier.fillMaxWidth()) { Text("Cerca ancora sulla stessa rete") }
                }
            },
            confirmButton = {
                SuiteTextButton(onClick = { showNoPhoneDialog = false }) { Text("Chiudi") }
            },
        )
    }
    if (installDialogVisible && installChecks.isNotEmpty()) {
        AlertDialog(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(32.dp),
            onDismissRequest = { LocalTransfer.dismissInstallDialog() },
            title = { Text("Installazioni e import automatici") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    installChecks.forEach { check ->
                        val icon = when (check.status) {
                            LocalTransfer.InstallStatus.WAITING -> "⏳"
                            LocalTransfer.InstallStatus.INSTALLING -> "🔄"
                            LocalTransfer.InstallStatus.DONE -> "✔"
                            LocalTransfer.InstallStatus.FAILED -> "✖"
                            LocalTransfer.InstallStatus.SKIPPED -> "—"
                        }
                        Column {
                            Text("$icon ${check.name}", fontWeight = FontWeight.Bold)
                            Text(check.detail, style = MaterialTheme.typography.bodySmall)
                            if (check.actionLabel != null && check.actionPackage != null) {
                                SuiteButton(
                                    onClick = {
                                        LocalTransfer.installSplitManually(check.actionPackage)
                                    },
                                    Modifier.fillMaxWidth(),
                                ) { Text(check.actionLabel) }
                            }
                        }
                    }
                    Text("Le app non installate restano complete in " +
                        "Download/AllTheWayTransfer/Applicazioni (le split nella cartella " +
                        "del loro package) e finiscono nell'elenco Play Store di riserva " +
                        "app-da-reinstallare-playstore.html, creato solo per loro.",
                        style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                SuiteButton(onClick = { LocalTransfer.dismissInstallDialog() }) { Text("Chiudi") }
            },
        )
    }
}
