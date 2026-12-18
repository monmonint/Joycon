package fr.joycon.switchctl

/**
 * État courant de la manette (boutons, sticks, centrale inertielle).
 * Écrit par l'interface / les capteurs, lu par le moteur de protocole.
 */
class ControllerState {
    private val pressed = HashSet<Btn>()

    /** Stick gauche, -1..1 (x vers la droite, y vers le haut). */
    @Volatile var lx = 0f
    @Volatile var ly = 0f
    /** Stick droit, -1..1. */
    @Volatile var rx = 0f
    @Volatile var ry = 0f

    /** Accéléromètre en g, axes de la manette Switch. */
    @Volatile var ax = 0f
    @Volatile var ay = 0f
    @Volatile var az = 1f
    /** Gyroscope en degrés/s, axes de la manette Switch. */
    @Volatile var gx = 0f
    @Volatile var gy = 0f
    @Volatile var gz = 0f

    @Synchronized fun set(b: Btn, down: Boolean) { if (down) pressed.add(b) else pressed.remove(b) }
    @Synchronized fun isPressed(b: Btn) = pressed.contains(b)
    @Synchronized fun snapshot(): Set<Btn> = HashSet(pressed)
    @Synchronized fun releaseAll() { pressed.clear(); lx = 0f; ly = 0f; rx = 0f; ry = 0f }

    /** Octets 3, 4, 5 du rapport standard (0x30/0x21). */
    fun standardButtons(): ByteArray {
        val p = snapshot()
        var b3 = 0; var b4 = 0; var b5 = 0
        if (Btn.Y in p) b3 = b3 or 0x01
        if (Btn.X in p) b3 = b3 or 0x02
        if (Btn.B in p) b3 = b3 or 0x04
        if (Btn.A in p) b3 = b3 or 0x08
        if (Btn.SR_RIGHT in p) b3 = b3 or 0x10
        if (Btn.SL_RIGHT in p) b3 = b3 or 0x20
        if (Btn.R in p) b3 = b3 or 0x40
        if (Btn.ZR in p) b3 = b3 or 0x80

        if (Btn.MINUS in p) b4 = b4 or 0x01
        if (Btn.PLUS in p) b4 = b4 or 0x02
        if (Btn.RSTICK in p) b4 = b4 or 0x04
        if (Btn.LSTICK in p) b4 = b4 or 0x08
        if (Btn.HOME in p) b4 = b4 or 0x10
        if (Btn.CAPTURE in p) b4 = b4 or 0x20

        if (Btn.DOWN in p) b5 = b5 or 0x01
        if (Btn.UP in p) b5 = b5 or 0x02
        if (Btn.RIGHT in p) b5 = b5 or 0x04
        if (Btn.LEFT in p) b5 = b5 or 0x08
        if (Btn.SR_LEFT in p) b5 = b5 or 0x10
        if (Btn.SL_LEFT in p) b5 = b5 or 0x20
        if (Btn.L in p) b5 = b5 or 0x40
        if (Btn.ZL in p) b5 = b5 or 0x80
        return byteArrayOf(b3.toByte(), b4.toByte(), b5.toByte())
    }

    /** Octets 1 et 2 du rapport simple 0x3F. */
    fun simpleButtons(type: ControllerType): ByteArray {
        val p = snapshot()
        var b1 = 0; var b2 = 0
        if (Btn.DOWN in p) b1 = b1 or 0x01
        if (Btn.RIGHT in p) b1 = b1 or 0x02
        if (Btn.LEFT in p) b1 = b1 or 0x04
        if (Btn.UP in p) b1 = b1 or 0x08
        if (Btn.SL_LEFT in p || Btn.SL_RIGHT in p) b1 = b1 or 0x10
        if (Btn.SR_LEFT in p || Btn.SR_RIGHT in p) b1 = b1 or 0x20

        if (Btn.MINUS in p) b2 = b2 or 0x01
        if (Btn.PLUS in p) b2 = b2 or 0x02
        if (Btn.LSTICK in p) b2 = b2 or 0x04
        if (Btn.RSTICK in p) b2 = b2 or 0x08
        if (Btn.HOME in p) b2 = b2 or 0x10
        if (Btn.CAPTURE in p) b2 = b2 or 0x20
        if (Btn.L in p || Btn.R in p) b2 = b2 or 0x40
        if (Btn.ZL in p || Btn.ZR in p) b2 = b2 or 0x80
        // Les boutons de face sont placés selon l'orientation « sur le côté » du Joy-Con.
        when (type) {
            ControllerType.LEFT_JOYCON -> {
                if (Btn.LEFT in p) b2 = b2 or 0x01
                if (Btn.DOWN in p) b2 = b2 or 0x02
                if (Btn.UP in p) b2 = b2 or 0x04
                if (Btn.RIGHT in p) b2 = b2 or 0x08
            }
            else -> {
                if (Btn.A in p) b2 = b2 or 0x01
                if (Btn.X in p) b2 = b2 or 0x02
                if (Btn.B in p) b2 = b2 or 0x04
                if (Btn.Y in p) b2 = b2 or 0x08
            }
        }
        return byteArrayOf(b1.toByte(), b2.toByte())
    }

    companion object {
        const val STICK_CENTER = 0x800
        const val STICK_RANGE = 0x700

        /** Encode un stick -1..1 en 12 bits (centre 0x800). */
        fun encodeStick(v: Float): Int {
            val c = v.coerceIn(-1f, 1f)
            return (STICK_CENTER + Math.round(c * STICK_RANGE)).coerceIn(0, 0xFFF)
        }

        /** Écrit un stick 12 bits x/y dans 3 octets à partir de [off]. */
        fun packStick(out: ByteArray, off: Int, x: Int, y: Int) {
            out[off] = (x and 0xFF).toByte()
            out[off + 1] = (((x shr 8) and 0x0F) or ((y and 0x0F) shl 4)).toByte()
            out[off + 2] = ((y shr 4) and 0xFF).toByte()
        }

        fun putShortLE(out: ByteArray, off: Int, v: Int) {
            out[off] = (v and 0xFF).toByte()
            out[off + 1] = ((v shr 8) and 0xFF).toByte()
        }
    }
}
