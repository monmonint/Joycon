package fr.joycon.switchctl

/** Types de manettes Switch émulées. [typeByte] = octet renvoyé par la sous-commande 0x02. */
enum class ControllerType(
    val label: String,
    val typeByte: Int,
    val btName: String,
) {
    PRO("Manette Pro", 0x03, "Pro Controller"),
    LEFT_JOYCON("Joy-Con gauche", 0x01, "Joy-Con (L)"),
    RIGHT_JOYCON("Joy-Con droit", 0x02, "Joy-Con (R)");

    val isJoyCon get() = this != PRO
}

/** Boutons logiques de la manette. */
enum class Btn {
    Y, X, B, A,
    L, ZL, R, ZR,
    MINUS, PLUS, LSTICK, RSTICK, HOME, CAPTURE,
    UP, DOWN, LEFT, RIGHT,
    SL_LEFT, SR_LEFT, SL_RIGHT, SR_RIGHT,
}
