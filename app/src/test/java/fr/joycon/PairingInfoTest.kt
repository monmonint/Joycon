package fr.joycon

import fr.joycon.switchctl.PairingInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingInfoTest {
    @Test fun detectsSwitchName() {
        assertTrue(PairingInfo.looksLikeSwitch("Nintendo Switch"))
        assertTrue(PairingInfo.looksLikeSwitch("nintendo switch"))
        assertTrue(PairingInfo.looksLikeSwitch("Switch"))
        assertFalse(PairingInfo.looksLikeSwitch("POCO F8 Pro"))
        assertFalse(PairingInfo.looksLikeSwitch("Pro Controller"))
        assertFalse(PairingInfo.looksLikeSwitch(null))
    }

    @Test fun decodesBondStatesAndReasons() {
        assertEquals("association en cours", PairingInfo.bondStateText(11))
        assertEquals("associé", PairingInfo.bondStateText(12))
        assertEquals("non associé", PairingInfo.bondStateText(10))
        assertTrue(PairingInfo.unbondReasonText(2).contains("rejetée"))
        assertTrue(PairingInfo.unbondReasonText(8).contains("annulée par l'autre"))
        assertEquals("code 42", PairingInfo.unbondReasonText(42))
    }

    @Test fun describesDeviceClass() {
        assertEquals("0x002508 (manette de jeu)", PairingInfo.classText(0x002508))
        assertTrue(PairingInfo.classText(0x5A020C).contains("téléphone"))
    }

    @Test fun describesPairingVariant() {
        assertTrue(PairingInfo.pairingVariantText(3).contains("Associer"))
        assertTrue(PairingInfo.pairingVariantText(0).contains("PIN"))
    }
}
