package fr.joycon.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object Versions {
    /** Extrait les nombres d'une version : "v1.2.3" → [1, 2, 3]. */
    fun parse(s: String): List<Int> {
        val core = s.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+').substringBefore(' ')
        val parts = core.split('.').map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
        return if (parts.isEmpty()) listOf(0) else parts
    }

    /** < 0 si a < b, 0 si égales, > 0 si a > b. "1.1" == "1.1.0". */
    fun compare(a: String, b: String): Int {
        val pa = parse(a); val pb = parse(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }; val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    fun isNewer(remote: String, local: String) = compare(remote, local) > 0
}

data class ReleaseInfo(
    val version: String,
    val tag: String,
    val notes: String,
    val apkUrl: String?,
    val apkName: String?,
    val apkSize: Long,
    val pageUrl: String,
)

class UpdateException(message: String) : Exception(message)

object Updater {
    const val REPO = "monmonint/Joycon"
    private const val LATEST_URL = "https://api.github.com/repos/$REPO/releases/latest"

    fun currentVersion(context: Context): String =
        try { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?" } catch (_: Exception) { "?" }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 30000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "Joycon-Android")
        return c
    }

    /** Interroge la dernière release GitHub (API publique, sans jeton). À appeler hors du thread principal. */
    fun fetchLatest(): ReleaseInfo {
        val c = open(LATEST_URL)
        c.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            val code = c.responseCode
            when {
                code == 404 -> throw UpdateException("Aucune release publiée pour l'instant.")
                code == 403 || code == 429 -> throw UpdateException("GitHub limite temporairement les requêtes. Réessaie plus tard.")
                code !in 200..299 -> throw UpdateException("Réponse inattendue du serveur (code $code).")
            }
            val json = c.inputStream.bufferedReader().use { it.readText() }
            val o = JSONObject(json)
            val tag = o.optString("tag_name", "")
            var apkUrl: String? = null
            var apkName: String? = null
            var apkSize = 0L
            val assets = o.optJSONArray("assets")
            if (assets != null) {
                // on préfère un fichier Joycon-*.apk, sinon n'importe quel .apk
                val list = (0 until assets.length()).map { assets.getJSONObject(it) }
                    .filter { it.optString("name").endsWith(".apk", ignoreCase = true) }
                val chosen = list.firstOrNull { it.optString("name").startsWith("Joycon", ignoreCase = true) } ?: list.firstOrNull()
                if (chosen != null) {
                    apkUrl = chosen.optString("browser_download_url")
                    apkName = chosen.optString("name")
                    apkSize = chosen.optLong("size", 0L)
                }
            }
            // version : depuis le tag, sinon depuis le nom du fichier
            var version = tag
            if (Versions.parse(version).all { it == 0 } && apkName != null) {
                version = apkName!!.removeSuffix(".apk").substringAfterLast('-')
            }
            return ReleaseInfo(
                version = version.trim().removePrefix("v"),
                tag = tag,
                notes = o.optString("body", "").trim(),
                apkUrl = apkUrl,
                apkName = apkName,
                apkSize = apkSize,
                pageUrl = o.optString("html_url", "https://github.com/$REPO/releases"),
            )
        } catch (e: UpdateException) {
            throw e
        } catch (e: java.net.UnknownHostException) {
            throw UpdateException("Pas de connexion Internet.")
        } catch (e: java.net.SocketTimeoutException) {
            throw UpdateException("Le serveur ne répond pas (délai dépassé).")
        } catch (e: IOException) {
            throw UpdateException("Erreur réseau : " + (e.message ?: "connexion impossible"))
        } catch (e: Exception) {
            throw UpdateException("Réponse illisible du serveur.")
        } finally {
            c.disconnect()
        }
    }

    fun updateDir(context: Context) = File(context.cacheDir, "updates").apply { mkdirs() }

    /** Télécharge l'APK dans le cache. [onProgress] reçoit une fraction 0..1 (ou -1 si taille inconnue). */
    fun download(context: Context, info: ReleaseInfo, onProgress: (Float) -> Unit, cancelled: () -> Boolean): File {
        val url = info.apkUrl ?: throw UpdateException("Cette release ne contient pas d'APK.")
        val dir = updateDir(context)
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, info.apkName ?: "Joycon-${info.version}.apk")
        val c = open(url)
        try {
            val code = c.responseCode
            if (code !in 200..299) throw UpdateException("Téléchargement impossible (code $code).")
            val total = if (c.contentLengthLong > 0) c.contentLengthLong else info.apkSize
            var done = 0L
            c.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (cancelled()) throw UpdateException("Téléchargement annulé.")
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        onProgress(if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else -1f)
                    }
                }
            }
            if (total > 0 && done != total) throw UpdateException("Téléchargement incomplet, réessaie.")
            // vérification minimale : une APK est une archive ZIP ("PK")
            val head = ByteArray(2)
            out.inputStream().use { it.read(head) }
            if (head[0] != 'P'.code.toByte() || head[1] != 'K'.code.toByte()) throw UpdateException("Le fichier téléchargé n'est pas une APK valide.")
            return out
        } catch (e: UpdateException) {
            out.delete(); throw e
        } catch (e: IOException) {
            out.delete(); throw UpdateException("Erreur pendant le téléchargement : " + (e.message ?: "connexion interrompue"))
        } finally {
            c.disconnect()
        }
    }

    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun unknownSourcesIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))

    fun installIntent(context: Context, apk: File): Intent {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", apk)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
