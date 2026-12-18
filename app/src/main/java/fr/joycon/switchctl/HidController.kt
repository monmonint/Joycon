package fr.joycon.switchctl

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

enum class HidSupport { UNKNOWN, CHECKING, SUPPORTED, UNSUPPORTED, BLUETOOTH_OFF, NO_PERMISSION }

enum class LinkState { IDLE, REGISTERING, WAITING, CONNECTED, ERROR }

/**
 * Fait passer le téléphone pour une manette Switch grâce au profil Bluetooth
 * « HID Device » d'Android (BluetoothHidDevice, Android 9+).
 */
@SuppressLint("MissingPermission")
class HidController(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    private val executor = Executors.newSingleThreadExecutor()

    val state = ControllerState()

    var support by mutableStateOf(HidSupport.UNKNOWN); private set
    var link by mutableStateOf(LinkState.IDLE); private set
    var statusText by mutableStateOf("Prêt."); private set
    var hostName by mutableStateOf<String?>(null); private set
    var activeType by mutableStateOf<ControllerType?>(null); private set
    var reportsSent by mutableStateOf(0L); private set
    var lastError by mutableStateOf<String?>(null); private set
    val journal = mutableStateListOf<String>()

    private var proxy: BluetoothHidDevice? = null
    private var proxyRequested = false
    private var registered = false
    private var host: BluetoothDevice? = null
    private var protocol: SwitchProtocol? = null
    private var sender: Thread? = null
    @Volatile private var sending = false
    private var pendingType: ControllerType? = null
    private var supportTimeout: Runnable? = null
    private var originalName: String? = null
    private var renamedTo: String? = null

    private val prefs = context.getSharedPreferences("joycon", Context.MODE_PRIVATE)

    fun log(msg: String) {
        val t = SimpleDateFormat("HH:mm:ss", Locale.FRANCE).format(Date())
        main.post {
            journal.add("$t  $msg")
            while (journal.size > 200) journal.removeAt(0)
        }
    }

    private fun setStatus(s: String) { main.post { statusText = s } }

    // ---------------------------------------------------------------- profil HID

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, p: BluetoothProfile?) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            supportTimeout?.let { main.removeCallbacks(it) }
            proxy = p as? BluetoothHidDevice
            if (proxy != null) {
                support = HidSupport.SUPPORTED
                log("Profil Bluetooth HID Device disponible.")
                pendingType?.let { val t = it; pendingType = null; register(t) }
            } else {
                support = HidSupport.UNSUPPORTED
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            proxy = null
            proxyRequested = false
            registered = false
            stopSender()
            link = LinkState.IDLE
            log("Profil HID Device déconnecté (Bluetooth coupé ?).")
        }
    }

    /** Vérifie si le téléphone propose le profil Bluetooth HID Device. */
    fun checkSupport() {
        val a = adapter
        if (a == null) { support = HidSupport.UNSUPPORTED; return }
        if (!hasConnectPermission()) { support = HidSupport.NO_PERMISSION; return }
        val enabled = try { a.isEnabled } catch (e: SecurityException) { support = HidSupport.NO_PERMISSION; return }
        if (!enabled) { support = HidSupport.BLUETOOTH_OFF; return }
        if (proxy != null) { support = HidSupport.SUPPORTED; return }
        support = HidSupport.CHECKING
        try {
            val ok = a.getProfileProxy(context, profileListener, BluetoothProfile.HID_DEVICE)
            proxyRequested = ok
            if (!ok) {
                support = HidSupport.UNSUPPORTED
                log("getProfileProxy(HID_DEVICE) a été refusé : profil absent.")
                return
            }
        } catch (e: Exception) {
            support = HidSupport.UNSUPPORTED
            log("Erreur lors de la vérification du profil HID : " + e.message)
            return
        }
        supportTimeout?.let { main.removeCallbacks(it) }
        val r = Runnable {
            if (proxy == null && support == HidSupport.CHECKING) {
                support = HidSupport.UNSUPPORTED
                log("Aucune réponse du profil HID Device après 6 s : profil probablement désactivé sur ce téléphone.")
            }
        }
        supportTimeout = r
        main.postDelayed(r, 6000)
    }

    fun hasConnectPermission(): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        return context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    // ---------------------------------------------------------------- nom Bluetooth

    var btName by mutableStateOf<String?>(null); private set

    fun refreshBtName() {
        btName = try { adapter?.name } catch (_: SecurityException) { null }
    }

    /** Renomme le Bluetooth du téléphone avec le nom d'une vraie manette (aide la détection). */
    fun renameBluetooth(type: ControllerType): Boolean {
        val a = adapter ?: return false
        return try {
            if (originalName == null) originalName = prefs.getString("origName", null) ?: a.name
            prefs.edit().putString("origName", originalName).apply()
            val ok = a.setName(type.btName)
            if (ok) { renamedTo = type.btName; log("Nom Bluetooth changé en « " + type.btName + " ».") }
            refreshBtName()
            ok
        } catch (e: Exception) { log("Impossible de renommer le Bluetooth : " + e.message); false }
    }

    fun restoreBluetoothName(): Boolean {
        val a = adapter ?: return false
        val orig = originalName ?: prefs.getString("origName", null) ?: return false
        return try {
            val ok = a.setName(orig)
            if (ok) { renamedTo = null; log("Nom Bluetooth d'origine restauré (« $orig »).") }
            refreshBtName()
            ok
        } catch (e: Exception) { false }
    }

    fun savedOriginalName(): String? = originalName ?: prefs.getString("origName", null)

    // ---------------------------------------------------------------- démarrage

    private val bondReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val dev: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            when (action) {
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> onBondChanged(intent, dev)
                PairingInfo.ACTION_PAIRING_REQUEST -> onPairingRequest(intent, dev)
                BluetoothDevice.ACTION_FOUND -> onFound(intent, dev)
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> onDiscoveryFinished()
                BluetoothAdapter.ACTION_SCAN_MODE_CHANGED -> {
                    val m = intent.getIntExtra(BluetoothAdapter.EXTRA_SCAN_MODE, -1)
                    log("Visibilité Bluetooth : " + scanModeText(m))
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> log("Liaison Bluetooth ouverte avec " + label(dev) + remoteClass(dev))
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> log("Liaison Bluetooth fermée avec " + label(dev))
            }
        }
    }
    private var receiverRegistered = false

    private fun ensureReceiver() {
        if (receiverRegistered) return
        val f = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(PairingInfo.ACTION_PAIRING_REQUEST)
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothAdapter.ACTION_SCAN_MODE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(bondReceiver, f, Context.RECEIVER_EXPORTED)
            else context.registerReceiver(bondReceiver, f)
            receiverRegistered = true
        } catch (e: Exception) {
            log("Impossible d'écouter les événements Bluetooth : " + e.message)
        }
    }

    private fun label(dev: BluetoothDevice?): String {
        if (dev == null) return "?"
        val n = try { dev.name } catch (_: SecurityException) { null }
        val a = try { dev.address } catch (_: SecurityException) { null }
        return if (n != null) "« $n »" + (a?.let { " ($it)" } ?: "") else (a ?: "?")
    }

    private fun remoteClass(dev: BluetoothDevice?): String {
        val c = try { dev?.bluetoothClass?.deviceClass } catch (_: SecurityException) { null } ?: return ""
        return ", classe " + PairingInfo.classText(c)
    }

    private fun scanModeText(m: Int) = when (m) {
        BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE -> "visible par les autres appareils"
        BluetoothAdapter.SCAN_MODE_CONNECTABLE -> "connectable, mais pas visible"
        BluetoothAdapter.SCAN_MODE_NONE -> "ni visible ni connectable"
        else -> "inconnue ($m)"
    }

    private fun onBondChanged(intent: Intent, dev: BluetoothDevice?) {
        val st = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1)
        val prev = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, -1)
        val reason = intent.getIntExtra(PairingInfo.EXTRA_REASON, Int.MIN_VALUE)
        val unbond = intent.getIntExtra(PairingInfo.EXTRA_UNBOND_REASON, Int.MIN_VALUE)
        var msg = "Association avec " + label(dev) + " : " + PairingInfo.bondStateText(prev) + " → " + PairingInfo.bondStateText(st)
        if (reason != Int.MIN_VALUE) msg += ". Raison : " + PairingInfo.unbondReasonText(reason)
        if (unbond != Int.MIN_VALUE && unbond != reason) msg += ". Raison de suppression : " + PairingInfo.unbondReasonText(unbond)
        log(msg)
        val target = pairTarget
        if (dev == null || target == null || dev.address != target.address) return
        when (st) {
            BluetoothDevice.BOND_BONDED -> {
                pairStatus = "Associé à " + label(dev) + ". Connexion en manette…"
                main.postDelayed({ connectHid(dev, "après association") }, 600)
            }
            BluetoothDevice.BOND_NONE -> if (prev == BluetoothDevice.BOND_BONDING) {
                val why = when {
                    reason != Int.MIN_VALUE -> PairingInfo.unbondReasonText(reason)
                    unbond != Int.MIN_VALUE -> PairingInfo.unbondReasonText(unbond)
                    else -> "Android n'a pas donné de raison"
                }
                pairStatus = "L'association avec la Switch a échoué : $why."
                setStatus(pairStatus)
            }
        }
    }

    private fun onPairingRequest(intent: Intent, dev: BluetoothDevice?) {
        val variant = intent.getIntExtra(PairingInfo.EXTRA_PAIRING_VARIANT, -1)
        val key = intent.getIntExtra(PairingInfo.EXTRA_PAIRING_KEY, Int.MIN_VALUE)
        var msg = "Demande d'association reçue de " + label(dev) + remoteClass(dev) + " : " + PairingInfo.pairingVariantText(variant)
        if (key != Int.MIN_VALUE && key != -1 && (variant == 2 || variant == 4)) msg += " (clé %06d)".format(key)
        log(msg)
        if (pairTarget == null && dev != null) pairTarget = dev
        pairStatus = "Demande d'association de " + label(dev) + ". Astuce : quitte « Changer le style/l'ordre » sur la Switch avant d'appuyer sur « Associer »."
    }

    private fun onFound(intent: Intent, dev: BluetoothDevice?) {
        if (dev == null) return
        val n = try { dev.name ?: intent.getStringExtra(BluetoothDevice.EXTRA_NAME) } catch (_: SecurityException) { null }
        val rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE)
        log("Appareil trouvé : " + (n?.let { "« $it » " } ?: "(sans nom) ") + (try { dev.address } catch (_: SecurityException) { "" }) +
            remoteClass(dev) + if (rssi != Short.MIN_VALUE) ", signal $rssi dBm" else "")
        if (!discovering || !PairingInfo.looksLikeSwitch(n)) return
        discovering = false
        try { adapter?.cancelDiscovery() } catch (_: Exception) {}
        pairTarget = dev
        bondOrConnect(dev)
    }

    private fun onDiscoveryFinished() {
        if (!discovering) return
        discovering = false
        log("Recherche terminée : aucune Switch trouvée.")
        pairStatus = "Aucune Switch trouvée. Vérifie que la Switch est sur « Changer le style/l'ordre » et relance « Associer à la Switch ». " +
            "Si la Switch t'a déjà proposé de t'associer, suis plutôt la demande affichée par Android."
        setStatus(pairStatus)
    }

    // ---------------------------------------------------------------- association directe

    /** Appareil Switch visé par l'association en cours. */
    private var pairTarget: BluetoothDevice? = null
    private var discovering = false
    var pairStatus by mutableStateOf(""); private set

    fun hasScanPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= 31) android.Manifest.permission.BLUETOOTH_SCAN else android.Manifest.permission.ACCESS_FINE_LOCATION
        return context.checkSelfPermission(perm) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    /** Autorisations nécessaires pour l'association directe (connexion + recherche). */
    fun pairingPermissions(): Array<String> {
        val l = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 31) { l += android.Manifest.permission.BLUETOOTH_CONNECT; l += android.Manifest.permission.BLUETOOTH_SCAN }
        else l += android.Manifest.permission.ACCESS_FINE_LOCATION
        return l.filter { context.checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }.toTypedArray()
    }

    /** Classe Bluetooth locale. BluetoothAdapter.getBluetoothClass() est une API cachée : lecture par réflexion, peut échouer. */
    private fun localDeviceClass(): Int? = try {
        val bc = adapter?.javaClass?.getMethod("getBluetoothClass")?.invoke(adapter) as? android.bluetooth.BluetoothClass
        bc?.deviceClass
    } catch (_: Exception) { null }

    /** Journalise ce que le téléphone annonce lui-même en Bluetooth (classe, visibilité). */
    fun logLocalBluetoothState() {
        val a = adapter ?: return
        try {
            val cod: Int? = localDeviceClass()
            log("Téléphone : nom « " + (a.name ?: "?") + " », classe Bluetooth " +
                (cod?.let { PairingInfo.classText(it) } ?: "inconnue") + ", " + scanModeText(a.scanMode))
            if (cod != null && cod != PairingInfo.GAMEPAD_CLASS) {
                log("La Switch (système 12.0.0 et plus) n'accepte que la classe 0x002508 (manette). Une appli sans root ne peut pas changer la classe du téléphone.")
            }
        } catch (e: SecurityException) {
            log("Impossible de lire l'état Bluetooth : autorisation manquante.")
        }
        val bonded = bondedDevices()
        log("Appareils déjà associés : " + if (bonded.isEmpty()) "aucun" else bonded.joinToString { label(it) })
    }

    /** Durée de visibilité accordée par Android (0 = refusée), ou null si pas encore demandée. */
    var discoverableResult: Int? = null

    fun isDiscoverable(): Boolean = try { adapter?.scanMode == BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE } catch (_: SecurityException) { false }

    /**
     * Tente l'association directe avec la Switch :
     * profil HID enregistré → Switch déjà associée ? connexion : recherche → createBond → connexion HID.
     */
    fun associateWithSwitch() {
        ensureReceiver()
        val a = adapter
        if (a == null || !isBluetoothOn()) {
            pairStatus = "Le Bluetooth est désactivé. Active-le puis réessaie."
            log(pairStatus); return
        }
        if (!hasConnectPermission()) {
            pairStatus = "Autorisation Bluetooth manquante."
            log(pairStatus); return
        }
        log("── « Associer à la Switch » ──")
        logLocalBluetoothState()
        discoverableResult?.let { if (it <= 0) log("Visibilité refusée dans la demande d'Android.") else log("Visibilité accordée pour $it s.") }
        if (!registered) {
            log("Profil HID pas encore enregistré : enregistrement demandé.")
            pendingAssociate = true
            associateWaitStarted = System.currentTimeMillis()
            main.postDelayed({ checkPendingAssociate() }, 8000)
            if (proxy == null) { pendingType = activeType ?: ControllerType.PRO; checkSupport() }
            else register(activeType ?: ControllerType.PRO)
            pairStatus = "Préparation du profil manette…"
            return
        }
        continueAssociate()
    }

    private var pendingAssociate = false
    private var associateWaitStarted = 0L

    private fun checkPendingAssociate() {
        if (!pendingAssociate || registered) return
        if (support == HidSupport.UNSUPPORTED) {
            pendingAssociate = false
            pairStatus = "Le profil Bluetooth « HID Device » n'est pas disponible : impossible de se présenter comme manette."
            log(pairStatus)
            return
        }
        if (!isBluetoothOn()) {
            pendingAssociate = false
            pairStatus = "Le Bluetooth n'est pas actif. Active-le, puis réessaie « Associer à la Switch »."
            log(pairStatus)
            return
        }
        if (System.currentTimeMillis() - associateWaitStarted > 30000) {
            pendingAssociate = false
            pairStatus = "Le profil manette ne s'est pas enregistré après 30 s. Reviens au menu et relance la manette."
            log(pairStatus)
            return
        }
        main.postDelayed({ checkPendingAssociate() }, 4000)
    }

    private fun continueAssociate() {
        val bondedSwitch = bondedDevices().firstOrNull { d -> try { PairingInfo.looksLikeSwitch(d.name) } catch (_: SecurityException) { false } }
        if (bondedSwitch != null) {
            pairTarget = bondedSwitch
            log("La Switch est déjà associée : " + label(bondedSwitch))
            connectHid(bondedSwitch, "déjà associée")
            return
        }
        if (!hasScanPermission()) {
            pairStatus = "Autorisation de recherche Bluetooth manquante."
            log(pairStatus); return
        }
        startScan()
    }

    private fun startScan() {
        val a = adapter ?: return
        try {
            if (a.isDiscovering) a.cancelDiscovery()
            discovering = true
            val ok = a.startDiscovery()
            log(if (ok) "Recherche de la Switch en cours (environ 12 s)… Laisse la Switch sur « Changer le style/l'ordre »."
                else "Le téléphone a refusé de lancer la recherche Bluetooth.")
            pairStatus = if (ok) "Recherche de la Switch…" else "Recherche Bluetooth impossible."
            setStatus(pairStatus)
            if (!ok) discovering = false
        } catch (e: SecurityException) {
            discovering = false
            pairStatus = "Autorisation de recherche Bluetooth refusée."
            log(pairStatus)
        } catch (e: Exception) {
            discovering = false
            pairStatus = "Recherche impossible : " + (e.message ?: "erreur")
            log(pairStatus)
        }
    }

    private fun bondOrConnect(dev: BluetoothDevice) {
        val st = try { dev.bondState } catch (_: SecurityException) { BluetoothDevice.BOND_NONE }
        log("Switch trouvée : " + label(dev) + ", " + PairingInfo.bondStateText(st))
        when (st) {
            BluetoothDevice.BOND_BONDED -> connectHid(dev, "déjà associée")
            BluetoothDevice.BOND_BONDING -> { pairStatus = "Association déjà en cours avec la Switch…"; setStatus(pairStatus) }
            else -> {
                try {
                    val ok = dev.createBond()
                    log("Demande d'association (createBond) vers " + label(dev) + if (ok) " : lancée." else " : refusée par le téléphone.")
                    pairStatus = if (ok) "Association avec la Switch lancée. Si Android affiche une demande, lis l'astuce ci-dessous."
                        else "Le téléphone a refusé de lancer l'association."
                    setStatus(pairStatus)
                } catch (e: Exception) {
                    pairStatus = "Association impossible : " + (e.message ?: "erreur")
                    log(pairStatus)
                }
            }
        }
    }

    private fun connectHid(dev: BluetoothDevice, why: String) {
        val p = proxy
        if (p == null || !registered) {
            pairStatus = "Profil manette non enregistré : impossible de se connecter."
            log(pairStatus); return
        }
        try {
            val ok = p.connect(dev)
            log("Connexion manette (HID) vers " + label(dev) + " ($why)" + if (ok) " : demandée." else " : refusée par le téléphone.")
            pairStatus = if (ok) "Connexion à " + label(dev) + "…" else "Connexion refusée par le téléphone."
            setStatus(pairStatus)
        } catch (e: Exception) {
            pairStatus = "Connexion impossible : " + (e.message ?: "erreur")
            log(pairStatus)
        }
    }

    /** Démarre l'émulation du type choisi. */
    fun start(type: ControllerType) {
        lastError = null
        activeType = type
        state.releaseAll()
        ensureReceiver()
        val p = proxy
        if (p == null) {
            pendingType = type
            link = LinkState.REGISTERING
            statusText = "Préparation du profil HID…"
            checkSupport()
            return
        }
        register(type)
    }

    private fun localMac(): ByteArray {
        val manual = prefs.getString("mac", null)
        val s = manual ?: try { adapter?.address } catch (_: SecurityException) { null }
        val parts = s?.split(":")?.mapNotNull { it.toIntOrNull(16) }
        if (parts != null && parts.size == 6 && s != "02:00:00:00:00:00") {
            return ByteArray(6) { parts[it].toByte() }
        }
        // Adresse masquée par Android : adresse localement administrée stable, dérivée de l'appareil.
        val id = android.provider.Settings.Secure.getString(context.contentResolver, android.provider.Settings.Secure.ANDROID_ID) ?: "joycon"
        val h = java.security.MessageDigest.getInstance("SHA-256").digest(id.toByteArray())
        val m = ByteArray(6) { h[it] }
        m[0] = ((m[0].toInt() and 0xFE) or 0x02).toByte()
        return m
    }

    fun macString(): String = localMac().joinToString(":") { "%02X".format(it) }
    fun manualMac(): String? = prefs.getString("mac", null)
    fun setManualMac(s: String?) {
        if (s.isNullOrBlank()) prefs.edit().remove("mac").apply() else prefs.edit().putString("mac", s.uppercase()).apply()
    }

    private fun register(type: ControllerType) {
        val p = proxy ?: return
        protocol = SwitchProtocol(type, state, localMac()) { log(it) }
        if (registered) {
            try { p.unregisterApp() } catch (_: Exception) {}
            registered = false
        }
        link = LinkState.REGISTERING
        statusText = "Enregistrement comme " + type.label + "…"
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "Wireless Gamepad", "Gamepad", "Nintendo",
            0x08, // sous-classe : manette de jeu
            SwitchProtocol.HID_DESCRIPTOR,
        )
        val qos = BluetoothHidDeviceAppQosSettings(
            BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT, 800, 9, 0, 11250, BluetoothHidDeviceAppQosSettings.MAX,
        )
        try {
            val ok = p.registerApp(sdp, null, qos, executor, hidCallback)
            if (!ok) {
                link = LinkState.ERROR
                lastError = "Le téléphone a refusé l'enregistrement comme manette HID."
                statusText = lastError!!
                log(lastError!!)
            }
        } catch (e: SecurityException) {
            link = LinkState.ERROR
            lastError = "Autorisation Bluetooth refusée."
            statusText = lastError!!
        } catch (e: Exception) {
            link = LinkState.ERROR
            lastError = "Erreur d'enregistrement HID : " + (e.message ?: e.javaClass.simpleName)
            statusText = lastError!!
        }
    }

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, isRegistered: Boolean) {
            registered = isRegistered
            main.post {
                if (isRegistered) {
                    link = LinkState.WAITING
                    statusText = "Téléphone prêt comme " + (activeType?.label ?: "manette") +
                        ". Sur la Switch : Manettes → « Changer le style/l'ordre »."
                    log("Enregistré comme manette HID.")
                    if (pluggedDevice != null) log("Appareil déjà branché : " + safeName(pluggedDevice))
                    if (pendingAssociate) { pendingAssociate = false; continueAssociate() }
                } else {
                    stopSender()
                    if (link != LinkState.IDLE) {
                        link = LinkState.ERROR
                        lastError = "L'enregistrement HID a été annulé par le système."
                        statusText = lastError!!
                    }
                    log("Application HID désenregistrée.")
                }
            }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
            main.post {
                when (state) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        host = device
                        hostName = device?.let { safeName(it) }
                        link = LinkState.CONNECTED
                        statusText = "Connecté à " + (hostName ?: "la console") + "."
                        log("Connecté à " + (hostName ?: "?") + (device?.let { remoteClass(it) } ?: ""))
                    pairStatus = "Connecté à " + (hostName ?: "la console") + "."
                        startSender()
                    }
                    BluetoothProfile.STATE_CONNECTING -> { statusText = "Connexion en cours…"; log("Connexion en cours…") }
                    BluetoothProfile.STATE_DISCONNECTING -> { statusText = "Déconnexion…"; log("Déconnexion…") }
                    BluetoothProfile.STATE_DISCONNECTED -> {
                        stopSender()
                        host = null
                        if (registered) {
                            link = LinkState.WAITING
                            statusText = "Déconnecté. En attente de la Switch…"
                        }
                        log("Déconnecté de " + (device?.let { safeName(it) } ?: "?"))
                    }
                }
            }
        }

        override fun onInterruptData(device: BluetoothDevice?, reportId: Byte, data: ByteArray?) {
            val proto = protocol ?: return
            val replies = try {
                proto.handleOutput(reportId.toInt() and 0xFF, data ?: ByteArray(0))
            } catch (e: Exception) {
                log("Erreur de traitement d'un rapport : " + e.message); emptyList()
            }
            val h = proxy ?: return
            val dev = device ?: host ?: return
            for (r in replies) {
                try { h.sendReport(dev, r.id, r.data) } catch (e: Exception) { log("Envoi de réponse impossible : " + e.message) }
            }
        }

        override fun onGetReport(device: BluetoothDevice?, type: Byte, id: Byte, bufferSize: Int) {
            val h = proxy ?: return
            val dev = device ?: return
            val proto = protocol ?: return
            try {
                val r = proto.buildPeriodicReport()
                h.replyReport(dev, type, r.id.toByte(), r.data)
            } catch (_: Exception) {
                try { h.reportError(dev, BluetoothHidDevice.ERROR_RSP_UNSUPPORTED_REQ) } catch (_: Exception) {}
            }
        }

        override fun onSetReport(device: BluetoothDevice?, type: Byte, id: Byte, data: ByteArray?) {
            onInterruptData(device, id, data)
        }

        override fun onVirtualCableUnplug(device: BluetoothDevice?) {
            log("La console a demandé la déconnexion (virtual cable unplug).")
        }
    }

    private fun safeName(d: BluetoothDevice): String = try { d.name ?: d.address ?: "?" } catch (_: SecurityException) { "?" }

    // ---------------------------------------------------------------- envoi périodique

    private fun startSender() {
        stopSender()
        sending = true
        reportsSent = 0
        sender = Thread {
            var n = 0L
            var failures = 0
            while (sending) {
                val proto = protocol
                val h = proxy
                val dev = host
                if (proto != null && h != null && dev != null) {
                    val r = proto.buildPeriodicReport()
                    val ok = try { h.sendReport(dev, r.id, r.data) } catch (e: Exception) { false }
                    if (ok) { n++; failures = 0 } else failures++
                    if (n % 30 == 0L) { val v = n; main.post { reportsSent = v } }
                    if (failures == 200) log("Les rapports ne partent pas vers la console.")
                }
                val period = if ((proto?.inputMode ?: 0x3F) == 0x3F) 66L else 15L
                try { Thread.sleep(period) } catch (_: InterruptedException) { break }
            }
        }.also { it.name = "joycon-sender"; it.start() }
    }

    private fun stopSender() {
        sending = false
        sender?.interrupt()
        sender = null
    }

    /** Liste des appareils appairés, pour tenter une reconnexion. */
    fun bondedDevices(): List<BluetoothDevice> = try {
        adapter?.bondedDevices?.toList() ?: emptyList()
    } catch (_: SecurityException) { emptyList() }

    fun deviceLabel(d: BluetoothDevice): String = safeName(d)

    /** Tente de se reconnecter à un appareil déjà appairé (la console doit être allumée). */
    fun connectTo(d: BluetoothDevice) {
        val p = proxy ?: return
        if (!registered) { statusText = "Démarre d'abord l'émulation."; return }
        try {
            val ok = p.connect(d)
            log("Demande de connexion à " + safeName(d) + if (ok) "" else " refusée")
            statusText = if (ok) "Connexion à " + safeName(d) + "…" else "Connexion refusée par le téléphone."
        } catch (e: Exception) {
            statusText = "Connexion impossible : " + (e.message ?: "erreur")
        }
    }

    fun disconnect() {
        val p = proxy ?: return
        val dev = host ?: return
        try { p.disconnect(dev) } catch (_: Exception) {}
    }

    /** Arrête l'émulation et libère le profil HID. */
    fun stop() {
        stopSender()
        val p = proxy
        if (p != null) {
            try { host?.let { p.disconnect(it) } } catch (_: Exception) {}
            try { if (registered) p.unregisterApp() } catch (_: Exception) {}
        }
        registered = false
        host = null
        pendingType = null
        link = LinkState.IDLE
        statusText = "Émulation arrêtée."
        state.releaseAll()
        log("Émulation arrêtée.")
    }

    fun release() {
        stop()
        if (receiverRegistered) { try { context.unregisterReceiver(bondReceiver) } catch (_: Exception) {}; receiverRegistered = false }
        if (proxyRequested) {
            try { proxy?.let { adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, it) } } catch (_: Exception) {}
            proxyRequested = false
        }
        proxy = null
    }

    fun isBluetoothOn(): Boolean = try { adapter?.isEnabled == true } catch (_: SecurityException) { false }
}
