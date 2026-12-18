package fr.joycon

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import fr.joycon.bridge.BridgeClient
import fr.joycon.bridge.BridgeState
import fr.joycon.switchctl.ControllerType
import fr.joycon.switchctl.HidController
import fr.joycon.switchctl.HidSupport
import fr.joycon.switchctl.LinkState
import fr.joycon.switchctl.MotionSource
import fr.joycon.ui.AboutScreen
import fr.joycon.ui.BluetoothPanelState
import fr.joycon.ui.ControllerScreen
import fr.joycon.ui.UpdateBanner
import fr.joycon.ui.UpdateDialogs
import fr.joycon.ui.UpdateManager

class MainActivity : ComponentActivity() {
    private lateinit var hid: HidController
    private lateinit var motion: MotionSource
    private lateinit var updates: UpdateManager
    private lateinit var bridge: BridgeClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hid = HidController(applicationContext)
        motion = MotionSource(applicationContext, hid.state)
        updates = UpdateManager(applicationContext)
        bridge = BridgeClient(applicationContext, hid.state)
        updates.check(manual = false)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF00A5C8), secondary = Color(0xFFFF6B76))) {
                App(hid, motion, updates, bridge, onScreen = { playing -> setPlaying(playing) })
            }
        }
    }

    private fun setPlaying(playing: Boolean) {
        requestedOrientation = if (playing) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (playing) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else c.show(WindowInsetsCompat.Type.systemBars())
    }

    override fun onResume() {
        super.onResume()
        updates.onResume()
        hid.checkSupport()
        hid.refreshBtName()
    }

    override fun onDestroy() {
        super.onDestroy()
        motion.stop()
        hid.release()
        bridge.disconnect()
    }
}

private enum class Tab { HOME, HELP, ABOUT }

@Composable
fun App(hid: HidController, motion: MotionSource, updates: UpdateManager, bridge: BridgeClient, onScreen: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    var playing by remember { mutableStateOf<ControllerType?>(null) }
    var tab by remember { mutableStateOf(Tab.HOME) }
    var motionOn by remember { mutableStateOf(true) }
    var pendingStart by remember { mutableStateOf<ControllerType?>(null) }
    var askDiscoverable by remember { mutableStateOf(false) }
    var bridgeMode by remember { mutableStateOf(false) }
    var pendingAssociate by remember { mutableStateOf(false) }
    var associateAfterVisible by remember { mutableStateOf(false) }

    val discoverableLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        hid.discoverableResult = res.resultCode
        if (associateAfterVisible) {
            associateAfterVisible = false
            hid.associateWithSwitch()
        }
    }

    // Défini plus bas ; le lanceur d'autorisations ci-dessous le rappelle.
    var associate: () -> Unit = {}

    val scanPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        hid.checkSupport()
        if (pendingAssociate) {
            pendingAssociate = false
            if (res.values.all { it }) associate()
            else hid.log("Autorisation de recherche Bluetooth refusée : l'appli ne peut pas chercher la Switch. La demande d'association venant de la Switch reste journalisée.")
        }
    }


    fun requestVisible(thenAssociate: Boolean) {
        associateAfterVisible = thenAssociate
        try {
            discoverableLauncher.launch(
                Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300),
            )
        } catch (_: Exception) {
            hid.log("Impossible de demander la visibilité Bluetooth.")
            if (thenAssociate) { associateAfterVisible = false; hid.associateWithSwitch() }
        }
    }

    /** Bouton « Associer à la Switch » : rend le téléphone visible si besoin, puis lance l'association. */
    associate = {
        val missing = hid.pairingPermissions()
        if (missing.isNotEmpty()) {
            pendingAssociate = true
            scanPermLauncher.launch(missing)
        } else if (!hid.isDiscoverable()) {
            requestVisible(thenAssociate = true)
        } else {
            hid.associateWithSwitch()
        }
    }

    val bridgePermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.all { it }) {
            bridgeMode = true
            hid.state.releaseAll()
            playing = ControllerType.PRO
            bridge.connect()
        } else {
            bridge.fail("Autorisation Wi-Fi refusée : elle est nécessaire pour rejoindre le réseau « Joycon-Pont ». Tu peux aussi utiliser la page de secours http://192.168.4.1.")
        }
    }

    fun startBridge() {
        val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
        if (ctx.checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            bridgePermLauncher.launch(arrayOf(perm))
        } else {
            bridgeMode = true
            hid.state.releaseAll()
            playing = ControllerType.PRO
            bridge.connect()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val granted = res.values.all { it }
        hid.checkSupport()
        val t = pendingStart
        pendingStart = null
        if (granted && t != null) {
            hid.start(t); playing = t; askDiscoverable = true
            hid.logLocalBluetoothState()
        } else if (!granted) {
            hid.log("Autorisation Bluetooth refusée.")
        }
    }

    fun neededPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
        else emptyArray()

    fun startPlaying(t: ControllerType) {
        val missing = neededPermissions().filter { ctx.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) {
            pendingStart = t
            permissionLauncher.launch(missing.toTypedArray())
        } else {
            hid.start(t); playing = t; askDiscoverable = true
            hid.logLocalBluetoothState()
        }
    }

    LaunchedEffect(playing, bridgeMode) {
        onScreen(playing != null)
        if (playing != null && motionOn) motion.start() else motion.stop()
    }
    LaunchedEffect(motionOn, playing) {
        if (playing != null && motionOn) motion.start() else motion.stop()
    }

    if (askDiscoverable && playing != null) {
        AlertDialog(
            onDismissRequest = { askDiscoverable = false },
            title = { Text("Rendre le téléphone visible") },
            text = {
                Text(
                    "Pour que la Switch trouve le téléphone, il doit être « visible par les autres appareils » pendant quelques minutes.\n\n" +
                        "Appuie sur « Continuer », puis accepte la demande d'Android. Ensuite, sur la Switch, ouvre Manettes → « Changer le style/l'ordre ».",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    askDiscoverable = false
                    try {
                        discoverableLauncher.launch(
                            Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                                .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300),
                        )
                    } catch (_: Exception) { hid.log("Impossible de demander la visibilité Bluetooth.") }
                }) { Text("Continuer") }
            },
            dismissButton = { TextButton(onClick = { askDiscoverable = false }) { Text("Plus tard") } },
        )
    }

    val p = playing
    if (p != null && bridgeMode) {
        val bl = when (bridge.bridgeState) {
            BridgeState.LINKED -> if (bridge.usbReady) LinkState.CONNECTED else LinkState.WAITING
            BridgeState.ERROR -> LinkState.ERROR
            BridgeState.OFF -> LinkState.IDLE
            else -> LinkState.WAITING
        }
        bridge.motionEnabled = motionOn
        ControllerScreen(
            type = ControllerType.PRO,
            s = hid.state,
            link = bl,
            status = "Pont USB · " + bridge.statusText,
            motionOn = motionOn,
            onToggleMotion = { motionOn = !motionOn },
            onBack = { bridge.disconnect(); bridgeMode = false; playing = null; hid.state.releaseAll() },
        )
        return
    }
    if (p != null) {
        ControllerScreen(
            type = p,
            s = hid.state,
            link = hid.link,
            status = hid.statusText,
            motionOn = motionOn,
            onToggleMotion = { motionOn = !motionOn },
            onBack = { hid.stop(); playing = null },
            bluetooth = BluetoothPanelState(
                journal = hid.journal,
                pairStatus = hid.pairStatus,
                onAssociate = { associate() },
                onDiscoverable = { requestVisible(thenAssociate = false) },
            ),
        )
        return
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF0E1116))) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Joycon", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { tab = Tab.HOME }) { Text("Accueil") }
            TextButton(onClick = { tab = Tab.HELP }) { Text("Aide") }
            TextButton(onClick = { tab = Tab.ABOUT }) { Text("À propos") }
        }
        UpdateBanner(updates)
        UpdateDialogs(updates)
        when (tab) {
            Tab.HOME -> HomeScreen(hid, bridge, onStart = { startPlaying(it) }, onStartBridge = { startBridge() }, onDiscoverable = {
                try {
                    discoverableLauncher.launch(
                        Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300),
                    )
                } catch (_: Exception) {}
            })
            Tab.HELP -> HelpScreen()
            Tab.ABOUT -> Column(Modifier.verticalScroll(rememberScrollState())) { AboutScreen(updates) }
        }
    }
}

@Composable
private fun CardBox(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF1A1E24))) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            content()
        }
    }
}

@Composable
fun HomeScreen(hid: HidController, bridge: BridgeClient, onStart: (ControllerType) -> Unit, onStartBridge: () -> Unit, onDiscoverable: () -> Unit) {
    val ctx = LocalContext.current
    var showDevices by remember { mutableStateOf(false) }
    var macField by remember { mutableStateOf(hid.manualMac() ?: "") }
    var renameMsg by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        BluetoothStartCard(hid, onStart)
        BluetoothAssociateInfo()

        // Compatibilité
        CardBox("Compatibilité du téléphone") {
            val (txt, col) = when (hid.support) {
                HidSupport.SUPPORTED -> "✔ Ce téléphone propose le profil Bluetooth « HID Device » : il peut se faire passer pour une manette." to Color(0xFF4CD964)
                HidSupport.UNSUPPORTED -> ("✖ Le profil Bluetooth « HID Device » n'est pas disponible sur ce téléphone. " +
                    "Certaines surcouches (Xiaomi/HyperOS, certaines versions) le désactivent. Sans ce profil, aucune appli ne peut " +
                    "transformer le téléphone en manette Bluetooth sans root.") to Color(0xFFFF453A)
                HidSupport.BLUETOOTH_OFF -> "Le Bluetooth est désactivé. Active-le puis appuie sur « Revérifier »." to Color(0xFFFFCC00)
                HidSupport.NO_PERMISSION -> "Autorise l'accès aux « Appareils à proximité » (Bluetooth) pour vérifier la compatibilité." to Color(0xFFFFCC00)
                HidSupport.CHECKING -> "Vérification du profil HID Device…" to Color.Gray
                HidSupport.UNKNOWN -> "Compatibilité pas encore vérifiée." to Color.Gray
            }
            Text(txt, color = col)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { hid.checkSupport() }) { Text("Revérifier") }
                if (hid.support == HidSupport.BLUETOOTH_OFF) {
                    OutlinedButton(onClick = {
                        try { ctx.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                    }) { Text("Activer le Bluetooth") }
                }
                if (hid.support == HidSupport.NO_PERMISSION && Build.VERSION.SDK_INT >= 31) {
                    OutlinedButton(onClick = {
                        try {
                            ctx.startActivity(
                                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + ctx.packageName))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        } catch (_: Exception) {}
                    }) { Text("Ouvrir les réglages") }
                }
            }
        }

        CardBox("Connexion à la Switch") {
            Text(
                "1. Choisis une manette ci-dessus et accepte de rendre le téléphone visible.\n" +
                    "2. Sur la Switch : menu HOME → « Manettes » → « Changer le style/l'ordre ».\n" +
                    "3. Attends que la Switch détecte le téléphone. Si une demande d'appairage s'affiche sur le téléphone, accepte-la.\n" +
                    "4. Une fois connecté, quitte l'écran de la Switch et joue.",
                color = Color(0xFFD0D6DC), fontSize = 14.sp,
            )
            Text(
                "Limite importante : depuis la version 12.0.0 du système, la Switch vérifie que l'appareil qui se connecte se présente " +
                    "comme une manette (classe Bluetooth « périphérique/manette »). Un téléphone se présente normalement comme un téléphone, " +
                    "et une appli ne peut pas changer cela sans root. La connexion à une Switch non modifiée peut donc être refusée par la console.",
                color = Color(0xFFFFCC00), fontSize = 13.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDiscoverable) { Text("Rendre visible") }
                OutlinedButton(onClick = { showDevices = !showDevices }) { Text("Appareils appairés") }
            }
            if (showDevices) {
                val devs: List<BluetoothDevice> = hid.bondedDevices()
                if (devs.isEmpty()) Text("Aucun appareil appairé (ou autorisation Bluetooth manquante).", color = Color.Gray)
                Text("Pour se reconnecter, l'émulation doit être démarrée. Touche un appareil :", color = Color.Gray, fontSize = 12.sp)
                devs.forEach { d ->
                    TextButton(onClick = { hid.connectTo(d) }) { Text(hid.deviceLabel(d)) }
                }
            }
        }

        CardBox("Nom Bluetooth du téléphone") {
            Text("Nom actuel : " + (hid.btName ?: "inconnu"), color = Color(0xFFD0D6DC))
            Text(
                "Donner au téléphone le nom d'une vraie manette peut aider la Switch à l'accepter. Le nom d'origine est mémorisé.",
                color = Color.Gray, fontSize = 12.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { renameMsg = if (hid.renameBluetooth(ControllerType.PRO)) "Nom changé." else "Échec du changement de nom." }) { Text("Pro Controller") }
                OutlinedButton(onClick = { renameMsg = if (hid.renameBluetooth(ControllerType.LEFT_JOYCON)) "Nom changé." else "Échec du changement de nom." }) { Text("Joy-Con (L)") }
                OutlinedButton(onClick = { renameMsg = if (hid.renameBluetooth(ControllerType.RIGHT_JOYCON)) "Nom changé." else "Échec du changement de nom." }) { Text("Joy-Con (R)") }
            }
            hid.savedOriginalName()?.let { orig ->
                OutlinedButton(onClick = { renameMsg = if (hid.restoreBluetoothName()) "Nom d'origine restauré." else "Rien à restaurer." }) {
                    Text("Restaurer « $orig »")
                }
            }
            renameMsg?.let { Text(it, color = Color(0xFF4CD964)) }
        }

        CardBox("Adresse Bluetooth") {
            Text("Adresse utilisée : " + hid.macString(), color = Color(0xFFD0D6DC), fontFamily = FontFamily.Monospace)
            Text(
                "Android masque l'adresse Bluetooth réelle aux applis. Si la reconnexion automatique échoue, tu peux saisir l'adresse " +
                    "réelle (Paramètres → À propos du téléphone → État → Adresse Bluetooth).",
                color = Color.Gray, fontSize = 12.sp,
            )
            OutlinedTextField(value = macField, onValueChange = { macField = it }, label = { Text("Adresse (ex. AA:BB:CC:DD:EE:FF)") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val ok = Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$").matches(macField.trim())
                    if (ok) hid.setManualMac(macField.trim())
                }, enabled = Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$").matches(macField.trim())) { Text("Enregistrer") }
                OutlinedButton(onClick = { macField = ""; hid.setManualMac(null) }) { Text("Automatique") }
            }
        }

        CardBox("Journal") {
            if (hid.journal.isEmpty()) Text("Aucun événement.", color = Color.Gray)
            hid.journal.takeLast(40).forEach { Text(it, color = Color(0xFFB0B8C1), fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
        }
        CardBox("Mode « Pont USB » (filaire, avec une carte ESP32-S3)") {
            Text(
                "Une petite carte ESP32-S3, branchée en USB sur la Switch, se fait passer pour une manette Pro filaire. " +
                    "Le téléphone lui envoie les commandes par Wi-Fi. Ce mode ne passe pas par le Bluetooth, donc il ne dépend ni du filtre Bluetooth de la Switch ni du profil HID du téléphone.",
                color = Color(0xFFD0D6DC), fontSize = 14.sp,
            )
            Text(
                "1. Branche le pont sur la Switch (dock, ou port USB-C avec un adaptateur USB-C → USB-A).\n" +
                    "2. Sur la Switch : Paramètres → « Manettes et capteurs » → active « Communication filaire de la manette Pro ».\n" +
                    "3. Active le Wi-Fi du téléphone, puis appuie sur le bouton ci-dessous et accepte de rejoindre le réseau « Joycon-Pont ».\n" +
                    "Mot de passe du réseau, si Android le demande : joyconpont. Si le téléphone dit que ce réseau n'a pas Internet, reste connecté.",
                color = Color(0xFFB0B8C1), fontSize = 13.sp,
            )
            Button(onClick = onStartBridge) { Text("Jouer avec le pont USB") }
            if (bridge.bridgeState == BridgeState.ERROR) Text(bridge.statusText, color = Color(0xFFFF453A), fontSize = 13.sp)
            Text(
                "Secours : connecte le téléphone au Wi-Fi « Joycon-Pont » dans les réglages, puis ouvre http://192.168.4.1 dans le navigateur. Une manette tactile s'affiche (sans mouvements).",
                color = Color.Gray, fontSize = 12.sp,
            )
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
fun HelpScreen() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CardBox("Mode « Pont USB »") {
            Text(
                "Le pont est une petite carte ESP32-S3 branchée en USB sur la Switch. Elle se présente à la console comme une " +
                    "manette Pro filaire, donc la connexion ne passe pas par le Bluetooth.\n\n" +
                    "1. Installe le firmware du pont sur la carte (voir la page de flash de la release GitHub).\n" +
                    "2. Branche la carte sur la Switch par son port USB natif (celui marqué « USB », pas « COM ») : directement sur un port USB du dock, " +
                    "ou sur le port USB-C de la console en mode portable avec un adaptateur USB-C mâle → USB-A femelle (OTG).\n" +
                    "3. Sur la Switch : Paramètres de la console → « Manettes et capteurs » → active « Communication filaire de la manette Pro ».\n" +
                    "4. Dans Joycon, appuie sur « Jouer avec le pont USB » et accepte de rejoindre le réseau « Joycon-Pont » " +
                    "(mot de passe joyconpont). Si Android signale que ce réseau n'a pas Internet, choisis de rester connecté.\n" +
                    "5. L'écran de manette s'affiche. En haut, l'état doit indiquer « Pont joint · Switch connectée ».\n\n" +
                    "Secours : dans les réglages Wi-Fi du téléphone, rejoins « Joycon-Pont », puis ouvre http://192.168.4.1 dans le navigateur. " +
                    "Une manette tactile s'affiche (boutons et sticks, sans mouvements).\n\n" +
                    "Si le téléphone perd le Wi-Fi du pont, toutes les touches sont relâchées au bout d'une seconde.",
                color = Color(0xFFD0D6DC),
            )
        }
        CardBox("Mode Bluetooth direct : comment ça marche") {
            Text(
                "Joycon utilise le profil Bluetooth « HID Device » d'Android (disponible depuis Android 9) pour que le téléphone " +
                    "soit vu comme une manette. Il reproduit le protocole des manettes Nintendo Switch : boutons, sticks, " +
                    "gyroscope et accéléromètre du téléphone.",
                color = Color(0xFFD0D6DC),
            )
        }
        CardBox("Limites connues") {
            Text(
                "• Depuis le système 12.0.0, la Switch filtre les appareils selon leur classe Bluetooth. Un téléphone non rooté " +
                    "ne peut pas changer sa classe : la console peut refuser la connexion. L'appli de référence JoyCon Droid demande " +
                    "d'ailleurs un téléphone rooté pour cette raison.\n" +
                    "• Certains téléphones (surcouches constructeur) désactivent le profil HID Device. L'accueil indique le résultat du test.\n" +
                    "• Pas de vibrations (rumble) renvoyées au téléphone, pas d'amiibo.\n" +
                    "• Les mouvements sont approximatifs : l'orientation des capteurs diffère selon la manette imitée.\n" +
                    "• Rien n'a encore été testé sur un vrai téléphone, une vraie carte ni une vraie Switch.",
                color = Color(0xFFD0D6DC),
            )
        }
        CardBox("Si ça ne se connecte pas") {
            Text(
                "• Vérifie que l'accueil indique que le profil HID Device est disponible.\n" +
                    "• Vérifie que le téléphone est visible (bouton « Rendre visible »).\n" +
                    "• Sur l'écran de manette, appuie sur « Associer à la Switch » et lis le journal.\n" +
                    "• Si une demande d'association apparaît, n'appuie pas tout de suite : quitte « Changer le style/l'ordre » sur la Switch, puis appuie sur « Associer ».\n" +
                    "• Essaie de renommer le Bluetooth en « Pro Controller ».\n" +
                    "• Regarde le journal de l'accueil : il indique si la console s'est connectée puis déconnectée.",
                color = Color(0xFFD0D6DC),
            )
        }
    }
}

@Composable
private fun BluetoothStartCard(hid: HidController, onStart: (ControllerType) -> Unit) {
    CardBox("Mode Bluetooth direct (sans accessoire)") {
        Text(
            "Le téléphone se fait passer lui-même pour une manette Bluetooth et s'associe directement à la Switch. " +
                "Choisis la manette : l'écran de manette s'ouvre avec le bouton « Associer à la Switch » et le journal.",
            color = Color(0xFFD0D6DC), fontSize = 14.sp,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(modifier = Modifier.weight(1f), onClick = { onStart(ControllerType.LEFT_JOYCON) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00A5C8))) { Text("Joy-Con\ngauche") }
            Button(modifier = Modifier.weight(1f), onClick = { onStart(ControllerType.PRO) }) { Text("Manette\nPro") }
            Button(modifier = Modifier.weight(1f), onClick = { onStart(ControllerType.RIGHT_JOYCON) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE03C4A))) { Text("Joy-Con\ndroit") }
        }
        if (hid.link != LinkState.IDLE) Text("État : " + hid.statusText, color = Color(0xFFFFCC00))
        Text(
            "Limite : depuis le système 12.0.0, la Switch vérifie que l'appareil se présente comme une manette (classe Bluetooth 0x002508). " +
                "Un téléphone se présente comme un téléphone, et une appli ne peut pas changer cela sans root. L'association peut donc être refusée par la console.",
            color = Color(0xFFFFCC00), fontSize = 13.sp,
        )
    }
}

@Composable
private fun BluetoothAssociateInfo() {
    CardBox("Associer à la Switch en Bluetooth") {
        Text(
            "1. Choisis une manette ci-dessus et accepte de rendre le téléphone visible.\n" +
                "2. Sur la Switch : menu HOME → « Manettes » → « Changer le style/l'ordre ».\n" +
                "3. Sur l'écran de manette, appuie sur « Associer à la Switch ». L'appli cherche la Switch, lance l'association, puis tente la connexion.\n" +
                "4. Si Android affiche une demande d'association, n'appuie pas tout de suite : quitte l'écran « Changer le style/l'ordre » sur la Switch, puis appuie sur « Associer ».\n" +
                "5. Le journal, sur l'écran de manette et en bas de l'accueil, indique chaque étape et la raison d'un échec si Android la donne.",
            color = Color(0xFFD0D6DC), fontSize = 14.sp,
        )
    }
}
