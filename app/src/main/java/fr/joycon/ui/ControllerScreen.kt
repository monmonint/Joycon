package fr.joycon.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import fr.joycon.switchctl.Btn
import fr.joycon.switchctl.ControllerState
import fr.joycon.switchctl.ControllerType
import fr.joycon.switchctl.LinkState

private val Cyan = Color(0xFF00A5C8)
private val Red = Color(0xFFE03C4A)

@Composable
private fun StatusBar(link: LinkState, text: String, onBack: () -> Unit, extra: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().background(Color(0xFF1A1E24)).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onBack) { Text("‹ Menu") }
        val c = when (link) {
            LinkState.CONNECTED -> Color(0xFF4CD964)
            LinkState.WAITING, LinkState.REGISTERING -> Color(0xFFFFCC00)
            LinkState.ERROR -> Color(0xFFFF453A)
            else -> Color.Gray
        }
        Box(Modifier.width(10.dp).height(10.dp).background(c, RoundedCornerShape(5.dp)))
        Text(text, color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp).weight(1f), maxLines = 2)
        extra()
    }
}

@Composable
private fun FaceButtons(s: ControllerState, size: androidx.compose.ui.unit.Dp = 54.dp) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        PadButton("X", size = size, onPress = { s.set(Btn.X, it) })
        Row {
            PadButton("Y", size = size, onPress = { s.set(Btn.Y, it) })
            Spacer(Modifier.width(size))
            PadButton("A", size = size, onPress = { s.set(Btn.A, it) })
        }
        PadButton("B", size = size, onPress = { s.set(Btn.B, it) })
    }
}

@Composable
private fun DirButtons(s: ControllerState, size: androidx.compose.ui.unit.Dp = 54.dp) {
    // Joy-Con gauche tenu à la verticale : les flèches sont disposées comme A/B/X/Y
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        PadButton("▲", size = size, onPress = { s.set(Btn.UP, it) })
        Row {
            PadButton("◀", size = size, onPress = { s.set(Btn.LEFT, it) })
            Spacer(Modifier.width(size))
            PadButton("▶", size = size, onPress = { s.set(Btn.RIGHT, it) })
        }
        PadButton("▼", size = size, onPress = { s.set(Btn.DOWN, it) })
    }
}

@Composable
fun ControllerScreen(
    type: ControllerType,
    s: ControllerState,
    link: LinkState,
    status: String,
    motionOn: Boolean,
    onToggleMotion: () -> Unit,
    onBack: () -> Unit,
    /** Mode Bluetooth : bouton d'association directe, état et journal. Null pour le pont USB. */
    bluetooth: BluetoothPanelState? = null,
) {
    Column(Modifier.fillMaxSize().background(Color(0xFF0E1116))) {
        StatusBar(link, status, onBack) {
            if (bluetooth != null) {
                TextButton(onClick = { bluetooth.showPanel = !bluetooth.showPanel }) {
                    Text(if (bluetooth.showPanel) "Masquer journal" else "Associer / journal")
                }
            }
            TextButton(onClick = onToggleMotion) { Text(if (motionOn) "Mouvement : oui" else "Mouvement : non") }
        }
        Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
        when (type) {
            ControllerType.PRO -> ProLayout(s)
            ControllerType.LEFT_JOYCON -> JoyConLayout(s, left = true)
            ControllerType.RIGHT_JOYCON -> JoyConLayout(s, left = false)
        }
        }
        if (bluetooth != null && bluetooth.showPanel) {
            BluetoothPanel(bluetooth, Modifier.align(Alignment.CenterEnd))
        }
        }
    }
}

/** État du panneau Bluetooth affiché par-dessus l'écran de manette. */
class BluetoothPanelState(
    val journal: List<String>,
    val pairStatus: String,
    val onAssociate: () -> Unit,
    val onDiscoverable: () -> Unit,
) {
    var showPanel by mutableStateOf(true)
}

@Composable
private fun BluetoothPanel(b: BluetoothPanelState, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxHeight()
            .widthIn(max = 330.dp)
            .background(Color(0xE6141820))
            .padding(8.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Button(onClick = b.onAssociate, modifier = Modifier.fillMaxWidth()) { Text("Associer à la Switch") }
        if (b.pairStatus.isNotBlank()) Text(b.pairStatus, color = Color(0xFFFFCC00), fontSize = 12.sp)
        Text(
            "Astuce : quand la demande d'association apparaît, n'appuie pas tout de suite. Quitte l'écran « Changer le style/l'ordre » sur la Switch, puis appuie sur « Associer ».",
            color = Color(0xFFD0D6DC), fontSize = 11.sp,
        )
        Text(
            "Limite : depuis le système 12.0.0, la Switch refuse les appareils qui ne se présentent pas comme une manette (classe Bluetooth). Une appli sans root ne peut pas changer cela.",
            color = Color(0xFFFF9F0A), fontSize = 11.sp,
        )
        TextButton(onClick = b.onDiscoverable) { Text("Rendre le téléphone visible") }
        Text("Journal", color = Color.White, fontSize = 12.sp)
        if (b.journal.isEmpty()) Text("Aucun événement.", color = Color.Gray, fontSize = 11.sp)
        b.journal.takeLast(14).forEach {
            Text(it, color = Color(0xFFB0B8C1), fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun ProLayout(s: ControllerState) {
    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 4.dp)) {
        // Gâchettes
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WideButton("ZL", width = 80.dp, onPress = { s.set(Btn.ZL, it) })
                WideButton("L", width = 80.dp, onPress = { s.set(Btn.L, it) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                WideButton("−", width = 52.dp, height = 34.dp, onPress = { s.set(Btn.MINUS, it) })
                PadButton("▣", size = 34.dp, fontSize = 14, onPress = { s.set(Btn.CAPTURE, it) })
                PadButton("⌂", size = 34.dp, fontSize = 16, onPress = { s.set(Btn.HOME, it) })
                WideButton("+", width = 52.dp, height = 34.dp, onPress = { s.set(Btn.PLUS, it) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WideButton("R", width = 80.dp, onPress = { s.set(Btn.R, it) })
                WideButton("ZR", width = 80.dp, onPress = { s.set(Btn.ZR, it) })
            }
        }
        Row(Modifier.fillMaxSize().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            // Côté gauche
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
                StickPad(size = 140.dp, label = "Stick G", onMove = { x, y -> s.lx = x; s.ly = y })
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DPad(size = 132.dp) { u, d, l, r -> s.set(Btn.UP, u); s.set(Btn.DOWN, d); s.set(Btn.LEFT, l); s.set(Btn.RIGHT, r) }
                    PadButton("L3", size = 42.dp, fontSize = 13, onPress = { s.set(Btn.LSTICK, it) })
                }
            }
            // Côté droit
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
                FaceButtons(s, 52.dp)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PadButton("R3", size = 42.dp, fontSize = 13, onPress = { s.set(Btn.RSTICK, it) })
                    StickPad(size = 140.dp, label = "Stick D", onMove = { x, y -> s.rx = x; s.ry = y })
                }
            }
        }
    }
}

@Composable
private fun JoyConLayout(s: ControllerState, left: Boolean) {
    val accent = if (left) Cyan else Red
    Row(Modifier.fillMaxSize().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        // SL / SR sur le côté (rail)
        Column(Modifier.fillMaxHeight().padding(end = 8.dp), verticalArrangement = Arrangement.SpaceEvenly) {
            WideButton("SL", width = 56.dp, height = 110.dp, color = accent.copy(alpha = 0.6f), onPress = {
                s.set(if (left) Btn.SL_LEFT else Btn.SL_RIGHT, it)
            })
            WideButton("SR", width = 56.dp, height = 110.dp, color = accent.copy(alpha = 0.6f), onPress = {
                s.set(if (left) Btn.SR_LEFT else Btn.SR_RIGHT, it)
            })
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (left) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WideButton("ZL", width = 90.dp, onPress = { s.set(Btn.ZL, it) })
                        WideButton("L", width = 90.dp, onPress = { s.set(Btn.L, it) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WideButton("−", width = 56.dp, onPress = { s.set(Btn.MINUS, it) })
                        PadButton("▣", size = 40.dp, fontSize = 14, onPress = { s.set(Btn.CAPTURE, it) })
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WideButton("+", width = 56.dp, onPress = { s.set(Btn.PLUS, it) })
                        PadButton("⌂", size = 40.dp, fontSize = 16, onPress = { s.set(Btn.HOME, it) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WideButton("R", width = 90.dp, onPress = { s.set(Btn.R, it) })
                        WideButton("ZR", width = 90.dp, onPress = { s.set(Btn.ZR, it) })
                    }
                }
            }
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                if (left) {
                    StickPad(size = 170.dp, label = "Stick", onMove = { x, y -> s.lx = x; s.ly = y }, onPress = {})
                    PadButton("L3", size = 46.dp, fontSize = 13, onPress = { s.set(Btn.LSTICK, it) })
                    DirButtons(s, 58.dp)
                } else {
                    FaceButtons(s, 58.dp)
                    PadButton("R3", size = 46.dp, fontSize = 13, onPress = { s.set(Btn.RSTICK, it) })
                    StickPad(size = 170.dp, label = "Stick", onMove = { x, y -> s.rx = x; s.ry = y })
                }
            }
        }
        Text(
            if (left) "Joy-Con gauche" else "Joy-Con droit",
            color = accent, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(start = 6.dp),
        )
    }
}
