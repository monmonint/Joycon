package fr.joycon

import fr.joycon.switchctl.Btn
import fr.joycon.switchctl.ControllerState
import fr.joycon.switchctl.ControllerType
import fr.joycon.switchctl.SwitchProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SwitchProtocolTest {
    private val mac = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x55, 0x66)

    private fun sub(id: Int, vararg args: Int): ByteArray {
        val d = ByteArray(10 + args.size)
        d[9] = id.toByte()
        args.forEachIndexed { i, a -> d[10 + i] = a.toByte() }
        return d
    }

    @Test fun deviceInfoReportsType() {
        for (t in ControllerType.values()) {
            val p = SwitchProtocol(t, ControllerState(), mac)
            val r = p.handleOutput(0x01, sub(0x02)).single()
            assertEquals(0x21, r.id)
            assertEquals(48, r.data.size)
            assertEquals(0x82, r.data[12].toInt() and 0xFF)
            assertEquals(0x02, r.data[13].toInt() and 0xFF)
            assertEquals(t.typeByte, r.data[16].toInt() and 0xFF)
            assertEquals(0x11, r.data[18].toInt() and 0xFF)
            assertEquals(0x66, r.data[23].toInt() and 0xFF)
        }
    }

    @Test fun spiReadReturnsStickCalibration() {
        val p = SwitchProtocol(ControllerType.PRO, ControllerState(), mac)
        val r = p.handleOutput(0x01, sub(0x10, 0x3D, 0x60, 0x00, 0x00, 0x09)).single()
        assertEquals(0x90, r.data[12].toInt() and 0xFF)
        val got = (0 until 9).map { r.data[19 + it].toInt() and 0xFF }
        assertEquals(listOf(0xFF, 0xF7, 0x7F, 0x00, 0x08, 0x80, 0x00, 0x08, 0x80), got)
    }

    @Test fun buttonsAndSticksEncoded() {
        val s = ControllerState()
        s.set(Btn.A, true); s.set(Btn.ZL, true); s.set(Btn.PLUS, true)
        s.lx = 1f; s.ly = 0f
        val p = SwitchProtocol(ControllerType.PRO, s, mac)
        p.handleOutput(0x01, sub(0x03, 0x30))
        val r = p.buildPeriodicReport()
        assertEquals(0x30, r.id)
        assertEquals(0x08, r.data[2].toInt() and 0xFF) // A
        assertEquals(0x02, r.data[3].toInt() and 0xFF) // +
        assertEquals(0x80, r.data[4].toInt() and 0xFF) // ZL
        val x = (r.data[5].toInt() and 0xFF) or ((r.data[6].toInt() and 0x0F) shl 8)
        val y = ((r.data[6].toInt() shr 4) and 0x0F) or ((r.data[7].toInt() and 0xFF) shl 4)
        assertEquals(0x800 + 0x700, x)
        assertEquals(0x800, y)
    }

    @Test fun imuIncludedWhenEnabled() {
        val s = ControllerState()
        s.az = 1f
        val p = SwitchProtocol(ControllerType.PRO, s, mac)
        p.handleOutput(0x01, sub(0x03, 0x30))
        p.handleOutput(0x01, sub(0x40, 0x01))
        val r = p.buildPeriodicReport()
        val az = (r.data[16].toInt() and 0xFF) or (r.data[17].toInt() shl 8)
        assertEquals(4096, az)
        assertTrue(p.imuEnabled)
    }

    @Test fun descriptorParses() {
        // le descripteur doit commencer par Usage Page Generic Desktop / Usage Gamepad
        val d = SwitchProtocol.HID_DESCRIPTOR
        assertEquals(0x05, d[0].toInt()); assertEquals(0x01, d[1].toInt())
        assertEquals(0xC0, d.last().toInt() and 0xFF)
    }
}
