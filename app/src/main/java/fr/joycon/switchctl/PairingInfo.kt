package fr.joycon.switchctl

/**
 * Petites fonctions sans dépendance Android pour le journal d'appairage Bluetooth.
 * Les valeurs viennent de android.bluetooth.BluetoothDevice (constantes publiques ou cachées).
 */
object PairingInfo {
    const val ACTION_PAIRING_REQUEST = "android.bluetooth.device.action.PAIRING_REQUEST"
    const val EXTRA_PAIRING_VARIANT = "android.bluetooth.device.extra.PAIRING_VARIANT"
    const val EXTRA_PAIRING_KEY = "android.bluetooth.device.extra.PAIRING_KEY"
    /** Cachée : raison d'un changement d'association. */
    const val EXTRA_REASON = "android.bluetooth.device.extra.REASON"
    /** Cachée : raison de la suppression d'une association. */
    const val EXTRA_UNBOND_REASON = "android.bluetooth.device.extra.UNBOND_REASON"

    /** Classe Bluetooth complète d'une manette (celle qu'attend la Switch depuis 12.0.0). */
    const val GAMEPAD_CLASS = 0x002508

    fun looksLikeSwitch(name: String?): Boolean {
        val n = name?.lowercase() ?: return false
        return n.contains("nintendo switch") || n == "switch" || n.startsWith("switch ")
    }

    fun bondStateText(state: Int): String = when (state) {
        10 -> "non associé"
        11 -> "association en cours"
        12 -> "associé"
        else -> "état inconnu ($state)"
    }

    fun pairingVariantText(v: Int): String = when (v) {
        0 -> "code PIN à saisir"
        1 -> "clé à saisir"
        2 -> "confirmation d'une clé (Associer)"
        3 -> "simple consentement (Associer)"
        4 -> "affichage d'une clé"
        5 -> "affichage d'un PIN"
        6 -> "consentement hors bande"
        7 -> "PIN de 16 chiffres"
        else -> "type inconnu ($v)"
    }

    /**
     * Raisons d'échec d'association (BluetoothDevice.BOND_SUCCESS = 0, UNBOND_REASON_* = 1..9).
     * Android ne documente pas ces valeurs publiquement : le texte reste indicatif.
     */
    fun unbondReasonText(reason: Int): String = when (reason) {
        0 -> "succès"
        1 -> "échec de l'authentification (clé refusée ou différente)"
        2 -> "authentification rejetée par l'autre appareil"
        3 -> "authentification annulée sur ce téléphone"
        4 -> "l'autre appareil ne répond plus"
        5 -> "recherche d'appareils en cours"
        6 -> "délai d'authentification dépassé"
        7 -> "trop de tentatives répétées"
        8 -> "authentification annulée par l'autre appareil"
        9 -> "association supprimée"
        else -> "code $reason"
    }

    /** Décrit une classe Bluetooth complète (24 bits). */
    fun classText(cod: Int): String {
        val hex = "0x%06X".format(cod)
        val major = (cod shr 8) and 0x1F
        val minor = (cod shr 2) and 0x3F
        val kind = when {
            cod == GAMEPAD_CLASS -> "manette de jeu"
            major == 0x05 && (minor and 0x0F) == 0x02 -> "périphérique de type manette"
            major == 0x05 -> "périphérique (autre)"
            major == 0x02 -> "téléphone"
            major == 0x01 -> "ordinateur"
            major == 0x04 -> "audio/vidéo"
            major == 0x00 -> "non classé"
            else -> "autre catégorie"
        }
        return "$hex ($kind)"
    }
}
