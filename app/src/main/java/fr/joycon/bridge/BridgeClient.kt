package fr.joycon.bridge

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.joycon.switchctl.Btn
import fr.joycon.switchctl.ControllerState
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

enum class BridgeState { OFF, CONNECTING, WAITING_BRIDGE, LINKED, ERROR }

/**
 * Mode « Pont USB » : envoie l'état de la manette au pont ESP32-S3 par Wi-Fi (UDP 4242).
 * Le pont crée le réseau « Joycon-Pont » ; l'appli demande à Android de s'y connecter
 * (WifiNetworkSpecifier) et envoie ses paquets uniquement par ce réseau.
 */
class BridgeClient(private val context: Context, private val state: ControllerState) {
    companion object {
        const val SSID = "Joycon-Pont"
        const val PASSWORD = "joyconpont"
        const val PORT = 4242
        const val BRIDGE_IP = "192.168.4.1"
    }

    private val main = Handler(Looper.getMainLooper())
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    var bridgeState by mutableStateOf(BridgeState.OFF); private set
    var statusText by mutableStateOf("Pont non connecté.") ; private set
    var usbMounted by mutableStateOf(false); private set
    var usbReady by mutableStateOf(false); private set
    var motionEnabled = true

    private var network: Network? = null
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var socket: DatagramSocket? = null
    private var sender: Thread? = null
    @Volatile private var running = false
    @Volatile private var lastReplyMs = 0L

    fun fail(msg: String) {
        bridgeState = BridgeState.ERROR
        statusText = msg
    }

    @SuppressLint("MissingPermission")
    fun connect() {
        if (bridgeState == BridgeState.CONNECTING || bridgeState == BridgeState.WAITING_BRIDGE || bridgeState == BridgeState.LINKED) return
        if (Build.VERSION.SDK_INT < 29) {
            bridgeState = BridgeState.ERROR
            statusText = "Ce mode demande Android 10 ou plus. Connecte-toi au Wi-Fi « $SSID » dans les réglages, puis utilise la page http://$BRIDGE_IP dans le navigateur."
            return
        }
        bridgeState = BridgeState.CONNECTING
        statusText = "Recherche du réseau « $SSID »… Accepte la demande d'Android si elle apparaît."
        val specifier = WifiNetworkSpecifier.Builder().setSsid(SSID).setWpa2Passphrase(PASSWORD).build()
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifier)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) {
                network = n
                main.post {
                    bridgeState = BridgeState.WAITING_BRIDGE
                    statusText = "Wi-Fi du pont rejoint. Attente de réponse du pont…"
                }
                startSender(n)
            }

            override fun onUnavailable() {
                main.post {
                    bridgeState = BridgeState.ERROR
                    statusText = "Connexion au réseau « $SSID » impossible ou annulée. Vérifie que le pont est branché et allumé, et que le Wi-Fi du téléphone est activé."
                }
                callback = null
            }

            override fun onLost(n: Network) {
                stopSender()
                network = null
                main.post {
                    if (bridgeState != BridgeState.OFF) {
                        bridgeState = BridgeState.ERROR
                        statusText = "Connexion au pont perdue."
                    }
                }
            }
        }
        callback = cb
        try {
            cm.requestNetwork(request, cb, 30000)
        } catch (e: Exception) {
            bridgeState = BridgeState.ERROR
            statusText = "Impossible de demander la connexion Wi-Fi : " + (e.message ?: "erreur")
        }
    }

    private fun startSender(n: Network) {
        stopSender()
        running = true
        sender = Thread {
            val sock = try {
                DatagramSocket().also { n.bindSocket(it); it.soTimeout = 5 }
            } catch (e: Exception) {
                main.post { bridgeState = BridgeState.ERROR; statusText = "Erreur réseau : " + (e.message ?: "?") }
                return@Thread
            }
            socket = sock
            val addr = try { InetAddress.getByName(BRIDGE_IP) } catch (e: Exception) { return@Thread }
            val buf = ByteArray(28)
            val rx = ByteArray(16)
            var seq = 0
            while (running) {
                buildPacket(buf)
                try { sock.send(DatagramPacket(buf, buf.size, addr, PORT)) } catch (_: Exception) {}
                // lire les réponses éventuelles
                val end = System.currentTimeMillis() + 12
                while (System.currentTimeMillis() < end) {
                    try {
                        val p = DatagramPacket(rx, rx.size)
                        sock.receive(p)
                        if (p.length >= 5 && rx[0] == 'J'.code.toByte() && rx[1] == 'S'.code.toByte()) {
                            lastReplyMs = System.currentTimeMillis()
                            val usb = rx[3].toInt() == 1
                            val ready = rx[4].toInt() == 1
                            main.post {
                                usbMounted = usb
                                usbReady = ready
                                if (running) {
                                    bridgeState = BridgeState.LINKED
                                    statusText = when {
                                        !usb -> "Pont joint, mais il n'est pas reconnu par la Switch (USB). Vérifie le câble et le réglage « Communication filaire de la manette Pro »."
                                        !ready -> "Pont joint, Switch détectée, initialisation en cours…"
                                        else -> "Pont joint · Switch connectée"
                                    }
                                }
                            }
                        }
                    } catch (_: Exception) { break }
                }
                seq++
                if (seq % 30 == 0 && lastReplyMs != 0L && System.currentTimeMillis() - lastReplyMs > 2000) {
                    main.post { if (running) { bridgeState = BridgeState.WAITING_BRIDGE; statusText = "Le pont ne répond plus…" } }
                }
                try { Thread.sleep(4) } catch (_: InterruptedException) { break }
            }
            try { sock.close() } catch (_: Exception) {}
        }.also { it.name = "joycon-bridge"; it.start() }
    }

    private fun put16(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v shr 8) and 0xFF).toByte()
    }

    private fun axis(v: Float) = Math.round(v.coerceIn(-1f, 1f) * 32767f)
    private fun clamp16(v: Float) = Math.round(v).coerceIn(-32767, 32767)

    private fun buildPacket(b: ByteArray) {
        val p = state.snapshot()
        fun on(x: Btn) = x in p
        var bits = 0
        if (on(Btn.Y)) bits = bits or (1 shl 0)
        if (on(Btn.X)) bits = bits or (1 shl 1)
        if (on(Btn.B)) bits = bits or (1 shl 2)
        if (on(Btn.A)) bits = bits or (1 shl 3)
        if (on(Btn.L)) bits = bits or (1 shl 4)
        if (on(Btn.ZL)) bits = bits or (1 shl 5)
        if (on(Btn.R)) bits = bits or (1 shl 6)
        if (on(Btn.ZR)) bits = bits or (1 shl 7)
        if (on(Btn.MINUS)) bits = bits or (1 shl 8)
        if (on(Btn.PLUS)) bits = bits or (1 shl 9)
        if (on(Btn.LSTICK)) bits = bits or (1 shl 10)
        if (on(Btn.RSTICK)) bits = bits or (1 shl 11)
        if (on(Btn.HOME)) bits = bits or (1 shl 12)
        if (on(Btn.CAPTURE)) bits = bits or (1 shl 13)
        if (on(Btn.UP)) bits = bits or (1 shl 14)
        if (on(Btn.DOWN)) bits = bits or (1 shl 15)
        if (on(Btn.LEFT)) bits = bits or (1 shl 16)
        if (on(Btn.RIGHT)) bits = bits or (1 shl 17)
        if (on(Btn.SL_LEFT) || on(Btn.SL_RIGHT)) bits = bits or (1 shl 18)
        if (on(Btn.SR_LEFT) || on(Btn.SR_RIGHT)) bits = bits or (1 shl 19)
        b[0] = 'J'.code.toByte(); b[1] = 'C'.code.toByte(); b[2] = 1
        b[3] = if (motionEnabled) 1 else 0
        for (i in 0 until 4) b[4 + i] = ((bits shr (8 * i)) and 0xFF).toByte()
        put16(b, 8, axis(state.lx)); put16(b, 10, axis(state.ly))
        put16(b, 12, axis(state.rx)); put16(b, 14, axis(state.ry))
        put16(b, 16, clamp16(state.ax * 1000f)); put16(b, 18, clamp16(state.ay * 1000f)); put16(b, 20, clamp16(state.az * 1000f))
        put16(b, 22, clamp16(state.gx * 10f)); put16(b, 24, clamp16(state.gy * 10f)); put16(b, 26, clamp16(state.gz * 10f))
    }

    private fun stopSender() {
        running = false
        sender?.interrupt()
        sender = null
        try { socket?.close() } catch (_: Exception) {}
        socket = null
    }

    fun disconnect() {
        stopSender()
        callback?.let { try { cm.unregisterNetworkCallback(it) } catch (_: Exception) {} }
        callback = null
        network = null
        bridgeState = BridgeState.OFF
        statusText = "Pont non connecté."
        usbMounted = false
        usbReady = false
        lastReplyMs = 0L
    }
}
