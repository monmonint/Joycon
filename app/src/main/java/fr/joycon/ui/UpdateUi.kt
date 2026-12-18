package fr.joycon.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import fr.joycon.update.ReleaseInfo
import fr.joycon.update.UpdateException
import fr.joycon.update.Updater
import fr.joycon.update.Versions
import java.io.File

class UpdateManager(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    val currentVersion: String = Updater.currentVersion(context)

    var checking by mutableStateOf(false); private set
    var available by mutableStateOf<ReleaseInfo?>(null); private set
    /** Fenêtre « Mise à jour disponible » affichée. */
    var showDialog by mutableStateOf(false)
    var bannerDismissed by mutableStateOf(false)
    var status by mutableStateOf<String?>(null); private set
    var downloading by mutableStateOf(false); private set
    var progress by mutableStateOf(0f); private set
    var downloadedApk by mutableStateOf<File?>(null); private set
    /** L'utilisateur doit autoriser « installer des applis inconnues ». */
    var needsInstallPermission by mutableStateOf(false)
    @Volatile private var cancelDownload = false

    /** [manual] : vérification demandée par l'utilisateur (affiche aussi « à jour » et les erreurs). */
    fun check(manual: Boolean) {
        if (checking || downloading) return
        checking = true
        if (manual) status = "Recherche d'une mise à jour…"
        Thread {
            try {
                val latest = Updater.fetchLatest()
                main.post {
                    checking = false
                    if (Versions.isNewer(latest.version, currentVersion)) {
                        available = latest
                        status = "Mise à jour disponible (v" + latest.version + ")"
                        if (manual || !bannerDismissed) showDialog = true
                        if (manual) bannerDismissed = false
                    } else {
                        available = null
                        status = if (manual) "L'application est à jour (v$currentVersion)." else null
                    }
                }
            } catch (e: Exception) {
                main.post {
                    checking = false
                    status = if (manual) "Impossible de vérifier les mises à jour : " + (e.message ?: "erreur inconnue") else null
                }
            }
        }.start()
    }

    fun startDownload() {
        val info = available ?: return
        if (downloading) return
        if (info.apkUrl == null) {
            status = "Cette version ne contient pas d'APK à télécharger. Télécharge-la depuis GitHub : " + info.pageUrl
            return
        }
        downloading = true
        progress = 0f
        cancelDownload = false
        status = "Téléchargement de la version " + info.version + "…"
        Thread {
            try {
                val f = Updater.download(context, info, { p -> main.post { progress = p } }, { cancelDownload })
                main.post {
                    downloading = false
                    downloadedApk = f
                    status = "Téléchargement terminé."
                    install()
                }
            } catch (e: Exception) {
                main.post {
                    downloading = false
                    status = if (e is UpdateException) e.message else "Échec du téléchargement : " + (e.message ?: "erreur inconnue")
                }
            }
        }.start()
    }

    fun cancelDownload() { cancelDownload = true }

    /** Lance l'installation de l'APK téléchargée, ou demande d'abord l'autorisation nécessaire. */
    fun install() {
        val f = downloadedApk ?: return
        if (!f.exists()) { status = "Le fichier téléchargé est introuvable, relance le téléchargement."; downloadedApk = null; return }
        if (!Updater.canInstall(context)) {
            needsInstallPermission = true
            return
        }
        try {
            context.startActivity(Updater.installIntent(context, f))
            status = "Confirme l'installation dans la fenêtre d'Android."
        } catch (e: Exception) {
            status = "Impossible de lancer l'installation : " + (e.message ?: "erreur inconnue")
        }
    }

    fun openUnknownSourcesSettings() {
        try {
            context.startActivity(Updater.unknownSourcesIntent(context).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            status = "Impossible d'ouvrir les réglages. Va dans Paramètres › Applications › Joycon › Installer des applis inconnues."
        }
    }

    /** Appelé quand l'appli revient au premier plan (retour des réglages). */
    fun onResume() {
        if (needsInstallPermission && downloadedApk != null && Updater.canInstall(context)) {
            needsInstallPermission = false
            install()
        }
    }
}

@Composable
fun UpdateBanner(um: UpdateManager) {
    val info = um.available ?: return
    if (um.bannerDismissed) return
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Mise à jour disponible (v" + info.version + ")", Modifier.weight(1f), color = MaterialTheme.colorScheme.secondary)
            TextButton(onClick = { um.showDialog = true }) { Text("Voir") }
            TextButton(onClick = { um.bannerDismissed = true }) { Text("✕") }
        }
    }
}

@Composable
fun UpdateDialogs(um: UpdateManager) {
    val info = um.available
    if (um.showDialog && info != null) {
        AlertDialog(
            onDismissRequest = { if (!um.downloading) um.showDialog = false },
            title = { Text("Mise à jour disponible (v" + info.version + ")") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Version installée : v" + um.currentVersion, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    if (info.notes.isNotBlank()) {
                        Text("Notes de version :", style = MaterialTheme.typography.labelLarge)
                        Text(info.notes, style = MaterialTheme.typography.bodySmall)
                    }
                    if (um.downloading) {
                        if (um.progress >= 0f) {
                            LinearProgressIndicator(progress = { um.progress }, modifier = Modifier.fillMaxWidth())
                            Text((um.progress * 100).toInt().toString() + " %")
                        } else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    um.status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary) }
                    if (um.downloadedApk != null && !um.downloading) {
                        OutlinedButton(onClick = { um.install() }) { Text("Installer") }
                    }
                }
            },
            confirmButton = {
                if (um.downloading) TextButton(onClick = { um.cancelDownload() }) { Text("Annuler") }
                else if (um.downloadedApk == null) Button(onClick = { um.startDownload() }) { Text("Mettre à jour") }
                else TextButton(onClick = { um.showDialog = false }) { Text("Fermer") }
            },
            dismissButton = {
                if (!um.downloading) TextButton(onClick = { um.showDialog = false; um.bannerDismissed = true }) { Text("Plus tard") }
            },
        )
    }
    if (um.needsInstallPermission) {
        AlertDialog(
            onDismissRequest = { um.needsInstallPermission = false },
            title = { Text("Autorisation nécessaire") },
            text = {
                Text(
                    "Pour installer la mise à jour, Android demande d'autoriser Joycon à « Installer des applis inconnues ».\n\n" +
                        "1. Appuie sur « Ouvrir les réglages ».\n2. Active « Autoriser depuis cette source ».\n3. Reviens en arrière : l'installation reprend toute seule.",
                )
            },
            confirmButton = { TextButton(onClick = { um.openUnknownSourcesSettings() }) { Text("Ouvrir les réglages") } },
            dismissButton = { TextButton(onClick = { um.needsInstallPermission = false }) { Text("Annuler") } },
        )
    }
}

@Composable
fun AboutScreen(um: UpdateManager) {
    val ctx = LocalContext.current
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Joycon", style = MaterialTheme.typography.titleLarge)
                Text("Version installée : v" + um.currentVersion, style = MaterialTheme.typography.titleSmall)
                um.available?.let { Text("Dernière version disponible : v" + it.version, color = MaterialTheme.colorScheme.secondary) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !um.checking && !um.downloading, onClick = { um.check(manual = true) }) { Text("Vérifier les mises à jour") }
                    if (um.available != null) OutlinedButton(onClick = { um.showDialog = true }) { Text("Mettre à jour") }
                }
                if (um.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                um.status?.let { Text(it, color = MaterialTheme.colorScheme.secondary) }
                Text(
                    "La vérification se fait aussi automatiquement au lancement. Les mises à jour viennent des releases GitHub de " +
                        um.let { "monmonint/Joycon" } + " et s'installent par-dessus la version actuelle, sans perdre tes réglages.",
                    style = MaterialTheme.typography.bodySmall, color = Color.Gray,
                )
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Autorisations", style = MaterialTheme.typography.titleSmall)
                Text("Bluetooth : nécessaire pour se faire passer pour une manette. Installation d'applis : nécessaire pour les mises à jour intégrées.", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = {
                    try {
                        ctx.startActivity(
                            android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + ctx.packageName))
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    } catch (_: Exception) {}
                }) { Text("Ouvrir les réglages de l'application") }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "Le micro du téléphone n'est pas calibré : les niveaux affichés sont relatifs.",
            style = MaterialTheme.typography.bodySmall, color = Color.Gray,
        )
    }
}
