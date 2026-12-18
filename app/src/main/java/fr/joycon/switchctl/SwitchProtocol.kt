package fr.joycon.switchctl

/**
 * Protocole HID Bluetooth des manettes Nintendo Switch, côté manette.
 *
 * Implémentation originale écrite à partir de la documentation publique de
 * rétro-ingénierie dekuNukem/Nintendo_Switch_Reverse_Engineering
 * (bluetooth_hid_notes.md, bluetooth_hid_subcommands_notes.md). Aucun code
 * tiers n'est repris.
 *
 * Convention : les tableaux manipulés ici sont la charge utile SANS l'octet
 * d'identifiant de rapport (l'API BluetoothHidDevice passe l'identifiant à part).
 */
class SwitchProtocol(
    val type: ControllerType,
    private val state: ControllerState,
    /** Adresse Bluetooth du téléphone, 6 octets, ordre normal (gros-boutiste). */
    private val mac: ByteArray,
    private val spi: SpiMemory = SpiMemory(type),
    private val log: (String) -> Unit = {},
) {
    /** Mode de rapport d'entrée demandé par la console (0x30, 0x3F…). */
    @Volatile var inputMode: Int = 0x3F
        private set
    @Volatile var imuEnabled = false
        private set
    @Volatile var vibrationEnabled = false
        private set
    @Volatile var playerLights = 0
        private set
    /** Vrai tant que la console n'a pas terminé l'initialisation. */
    @Volatile var pairing = true
        private set

    private val startNanos = System.nanoTime()

    data class Report(val id: Int, val data: ByteArray)

    private fun nextTimer(): Int {
        // Le minuteur réel avance d'environ 1 par 5 ms ; on le dérive de l'horloge.
        return (((System.nanoTime() - startNanos) / 5_000_000L) and 0xFF).toInt()
    }

    private fun batteryByte(): Int {
        // Niveau de batterie (quartet haut) 8 = pleine ; infos de connexion (quartet bas).
        val conn = if (type.isJoyCon) 0x06 else 0x00
        return (0x08 shl 4) or conn
    }

    /** Remplit l'en-tête commun des rapports standard (octets 1..12 du rapport, décalés de -1). */
    private fun fillStandard(d: ByteArray) {
        d[0] = nextTimer().toByte()
        d[1] = batteryByte().toByte()
        val b = state.standardButtons()
        d[2] = b[0]; d[3] = b[1]; d[4] = b[2]
        ControllerState.packStick(d, 5, ControllerState.encodeStick(state.lx), ControllerState.encodeStick(state.ly))
        ControllerState.packStick(d, 8, ControllerState.encodeStick(state.rx), ControllerState.encodeStick(state.ry))
        d[11] = 0x80.toByte() // vibrateur
    }

    /** Rapport périodique à envoyer à la console selon le mode courant. */
    fun buildPeriodicReport(): Report {
        return when (inputMode) {
            0x30, 0x31, 0x32, 0x33 -> {
                val d = ByteArray(48)
                fillStandard(d)
                if (imuEnabled) fillImu(d)
                Report(0x30, d)
            }
            else -> Report(0x3F, buildSimple())
        }
    }

    private fun buildSimple(): ByteArray {
        val d = ByteArray(11)
        val b = state.simpleButtons(type)
        d[0] = b[0]; d[1] = b[1]
        d[2] = hatFromStick(state.lx, if (type == ControllerType.LEFT_JOYCON) state.ly else state.ry)
        if (type == ControllerType.PRO) {
            // 16 bits par axe, petit-boutiste
            val vals = intArrayOf(
                ControllerState.encodeStick(state.lx) shl 4, ControllerState.encodeStick(state.ly) shl 4,
                ControllerState.encodeStick(state.rx) shl 4, ControllerState.encodeStick(state.ry) shl 4,
            )
            for (i in 0 until 4) ControllerState.putShortLE(d, 3 + i * 2, vals[i])
        } else {
            for (i in 0 until 4) ControllerState.putShortLE(d, 3 + i * 2, 0x8000)
        }
        return d
    }

    private fun hatFromStick(x: Float, y: Float): Byte {
        if (x * x + y * y < 0.25f) return 0x08
        val angle = Math.toDegrees(Math.atan2(x.toDouble(), y.toDouble())) // 0 = haut, 90 = droite
        val a = (angle + 360.0) % 360.0
        return (((a + 22.5) / 45.0).toInt() % 8).toByte()
    }

    private fun fillImu(d: ByteArray) {
        val acc = intArrayOf(accRaw(state.ax), accRaw(state.ay), accRaw(state.az))
        val gyr = intArrayOf(gyroRaw(state.gx), gyroRaw(state.gy), gyroRaw(state.gz))
        for (frame in 0 until 3) {
            val off = 12 + frame * 12
            for (i in 0 until 3) ControllerState.putShortLE(d, off + i * 2, acc[i])
            for (i in 0 until 3) ControllerState.putShortLE(d, off + 6 + i * 2, gyr[i])
        }
    }

    /**
     * Traite un rapport de sortie envoyé par la console.
     * @return les réponses à renvoyer (rapports 0x21), éventuellement vide.
     */
    fun handleOutput(reportId: Int, data: ByteArray): List<Report> {
        var id = reportId
        var d = data
        // Certains hôtes incluent l'identifiant de rapport dans les données.
        if (d.isNotEmpty() && (id == 0 || ((d[0].toInt() and 0xFF) == id && d.size > 49))) {
            id = d[0].toInt() and 0xFF
            d = d.copyOfRange(1, d.size)
        }
        return when (id) {
            0x01 -> handleSubcommand(d)
            0x10 -> emptyList() // vibration seule
            else -> { log("Rapport de sortie 0x%02X ignoré".format(id)); emptyList() }
        }
    }

    private fun handleSubcommand(d: ByteArray): List<Report> {
        if (d.size < 10) { log("Sous-commande trop courte"); return emptyList() }
        val sub = d[9].toInt() and 0xFF
        val args = d.copyOfRange(10, d.size)
        val reply = ByteArray(48)
        fillStandard(reply)
        reply[13] = sub.toByte()
        var ack = 0x80
        when (sub) {
            0x01 -> { // appairage Bluetooth manuel
                val t = if (args.isNotEmpty()) args[0].toInt() and 0xFF else 0
                when (t) {
                    0x01 -> {
                        ack = 0x81
                        reply[14] = 0x01
                        for (i in 0 until 6) reply[15 + i] = mac[5 - i]
                    }
                    0x02 -> {
                        ack = 0x81
                        for (i in 0 until 16) reply[14 + i] = 0xAA.toByte()
                    }
                    else -> ack = 0x80
                }
            }
            0x02 -> { // infos appareil
                ack = 0x82
                reply[14] = 0x04; reply[15] = 0x21 // version firmware 4.33
                reply[16] = type.typeByte.toByte()
                reply[17] = 0x02
                for (i in 0 until 6) reply[18 + i] = mac[i]
                reply[24] = 0x01
                reply[25] = 0x01
            }
            0x03 -> { // mode de rapport
                if (args.isNotEmpty()) {
                    inputMode = args[0].toInt() and 0xFF
                    log("Mode de rapport : 0x%02X".format(inputMode))
                }
            }
            0x04 -> { // temps écoulé des boutons : sert à l'attribution du joueur / style
                ack = 0x83
                // valeurs en unités de 10 ms
                if (type == ControllerType.PRO) {
                    ControllerState.putShortLE(reply, 14, 300) // L
                    ControllerState.putShortLE(reply, 16, 300) // R
                } else {
                    ControllerState.putShortLE(reply, 22, 300) // SL
                    ControllerState.putShortLE(reply, 24, 300) // SR
                }
            }
            0x10 -> { // lecture SPI
                if (args.size >= 5) {
                    ack = 0x90
                    val addr = (args[0].toInt() and 0xFF) or ((args[1].toInt() and 0xFF) shl 8) or
                        ((args[2].toInt() and 0xFF) shl 16) or ((args[3].toInt() and 0xFF) shl 24)
                    val size = (args[4].toInt() and 0xFF).coerceAtMost(0x1D)
                    for (i in 0 until 5) reply[14 + i] = args[i]
                    reply[18] = size.toByte()
                    val mem = spi.read(addr, size)
                    for (i in 0 until size) reply[19 + i] = mem[i]
                    log("Lecture SPI 0x%06X (%d octets)".format(addr, size))
                }
            }
            0x30 -> { if (args.isNotEmpty()) playerLights = args[0].toInt() and 0xFF; pairing = false }
            0x31 -> { ack = 0xB0; reply[14] = playerLights.toByte() }
            0x40 -> {
                imuEnabled = args.isNotEmpty() && args[0].toInt() == 1
                log("Centrale inertielle : " + if (imuEnabled) "activée par la console" else "désactivée")
            }
            0x48 -> { vibrationEnabled = args.isNotEmpty() && args[0].toInt() == 1 }
            0x21 -> { // configuration MCU NFC/IR
                ack = 0xA0
                reply[13] = 0x20
                val mcu = intArrayOf(0x01, 0x00, 0xFF, 0x00, 0x08, 0x00, 0x1B, 0x01)
                for (i in mcu.indices) reply[14 + i] = mcu[i].toByte()
                reply[14 + 33] = 0xC8.toByte()
            }
            0x50 -> { ack = 0xD0; ControllerState.putShortLE(reply, 14, 0x0834) } // tension batterie
            else -> { log("Sous-commande 0x%02X acquittée".format(sub)) }
        }
        reply[12] = ack.toByte()
        return listOf(Report(0x21, reply))
    }

    companion object {
        /** 1 g ≈ 4096 LSB (accéléro ±8 g). */
        fun accRaw(g: Float): Int = Math.round(g * 4096f).coerceIn(-32768, 32767)
        /** 1 °/s ≈ 14,3 LSB (gyro ±2000 °/s, 0,070 °/s par LSB). */
        fun gyroRaw(dps: Float): Int = Math.round(dps / 0.070f).coerceIn(-32768, 32767)

        /**
         * Descripteur HID des manettes Switch (Bluetooth).
         * Décrit les rapports d'entrée 0x21, 0x30-0x33, 0x3F et de sortie 0x01, 0x10-0x12.
         */
        val HID_DESCRIPTOR: ByteArray = SpiMemory.hex(
            "05010905a101" +
                "0601ff" +
                "85210921750895308102" +
                "85300930750895308102" +
                "8531093175089669018102" +
                "8532093275089669018102" +
                "8533093375089669018102" +
                "853f05091901291015002501750195108102" +
                "0501093915002507750495018142" +
                "0509750495018101" +
                "0501093009310933093416000027ffff0000751095048102" +
                "0601ff" +
                "85010901750895309102" +
                "85100910750895309102" +
                "85110911750895309102" +
                "85120912750895309102" +
                "c0"
        )
    }
}
