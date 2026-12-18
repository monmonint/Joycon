package fr.joycon.switchctl

/**
 * Mémoire SPI « virtuelle » d'une manette Switch (512 Ko, vierge = 0xFF).
 * La console lit la calibration des sticks et de la centrale inertielle via la
 * sous-commande 0x10 ; on fournit donc une calibration d'usine plausible.
 * Disposition d'après la documentation publique de rétro-ingénierie
 * (dekuNukem/Nintendo_Switch_Reverse_Engineering, spi_flash_notes.md).
 */
class SpiMemory(val type: ControllerType) {
    val data = ByteArray(0x80000) { 0xFF.toByte() }

    init {
        // 0x6012 : type d'appareil ; 0x6013 : toujours 0xA0
        data[0x6012] = type.typeByte.toByte()
        data[0x6013] = 0xA0.toByte()
        // 0x601B : 0 = couleurs par défaut
        data[0x601B] = 0x00

        // Calibration d'usine de la centrale inertielle (0x6020, 24 octets) :
        // origine accéléro 0, coefficient 0x4000 ; offset gyro 0, coefficient 0x343B.
        val imu = when (type) {
            ControllerType.PRO -> "0000000000000040004000400000000000003B343B343B34"
            else -> "000000000000004000400040000000000000E73BE73BE73B"
        }
        put(0x6020, hex(imu))

        // Calibration d'usine des sticks (centre 0x800, amplitude ~0x7FF)
        val leftStick = hex("FFF77F000880000880")
        val rightStick = hex("000880000880FFF77F")
        if (type != ControllerType.RIGHT_JOYCON) put(0x603D, leftStick)
        if (type != ControllerType.LEFT_JOYCON) put(0x6046, rightStick)

        // Couleurs : corps gris, boutons gris foncé
        put(0x6050, hex(if (type == ControllerType.PRO) "323232" else "828282"))
        put(0x6053, hex("0F0F0F"))

        // Paramètres capteur / sticks : offsets horizontaux 6 axes + paramètres sticks
        val horiz = when (type) {
            ControllerType.PRO -> "50FD0000C60F"
            ControllerType.LEFT_JOYCON -> "5E010000F10F"
            ControllerType.RIGHT_JOYCON -> "5E0100000FF0"
        }
        val stickParams = if (type == ControllerType.PRO) "0F3061AE90D9D41454411554C7799C333663"
        else "19D04CAE40E1EEE22EEEE22EB44AAB966449"
        put(0x6080, hex(horiz + stickParams))
        put(0x6098, hex(stickParams))
    }

    private fun put(off: Int, bytes: ByteArray) = System.arraycopy(bytes, 0, data, off, bytes.size)

    /** Lit [size] octets à [address] ; hors limites → 0xFF. */
    fun read(address: Int, size: Int): ByteArray {
        val out = ByteArray(size) { 0xFF.toByte() }
        for (i in 0 until size) {
            val a = address + i
            if (a in data.indices) out[i] = data[a]
        }
        return out
    }

    companion object {
        fun hex(s: String): ByteArray = ByteArray(s.length / 2) { i ->
            s.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
