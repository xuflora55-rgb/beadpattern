package app.beadpattern

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateInfo(
    val versionName: String,
    val notes: String,
    val apkUrl: String,
    val size: Long,
    val sha256: String?
)

/**
 * 基于 GitHub Releases 的应用内更新：
 * 1. 查询 /releases/latest，比较标签（如 v1.2.0）与当前 versionName；
 * 2. 下载 Release 里的 .apk 附件到缓存目录，校验大小与 SHA-256（GitHub 提供 digest 时）；
 * 3. 通过 FileProvider 调起系统安装器。
 * 仓库必须是公开的，否则未登录的请求拿不到 Release 附件。
 */
object Updater {
    private const val UA = "BeadPattern-Android"

    fun isConfigured(): Boolean = !BuildConfig.GITHUB_REPO.contains("OWNER")

    /** 有新版本返回 UpdateInfo，已是最新返回 null，网络/配置问题抛 IOException。 */
    fun fetchLatest(): UpdateInfo? {
        if (!isConfigured()) {
            throw IOException("未配置更新仓库（构建时需通过 -PgithubRepo=owner/repo 指定）")
        }
        val url = URL("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest")
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", UA)
        try {
            val code = conn.responseCode
            if (code == 404) throw IOException("仓库还没有发布任何版本")
            if (code != 200) throw IOException("检查更新失败（HTTP $code）")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name")
            if (tag.isEmpty()) throw IOException("Release 缺少标签")
            if (!isNewer(tag, BuildConfig.VERSION_NAME)) return null

            val assets = json.optJSONArray("assets")
            var apk: JSONObject? = null
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk", ignoreCase = true)) {
                        apk = a
                        break
                    }
                }
            }
            if (apk == null) throw IOException("最新版本 $tag 没有 APK 附件")
            val digest = apk.optString("digest")
            return UpdateInfo(
                versionName = tag.removePrefix("v").removePrefix("V"),
                notes = json.optString("body").trim(),
                apkUrl = apk.getString("browser_download_url"),
                size = apk.optLong("size", -1L),
                sha256 = if (digest.startsWith("sha256:")) digest.removePrefix("sha256:") else null
            )
        } finally {
            conn.disconnect()
        }
    }

    /** 语义化版本比较：1.10.0 > 1.9.3；忽略前缀 v 与 "-beta" 之类的后缀。 */
    fun isNewer(remote: String, local: String): Boolean {
        val a = parse(remote)
        val b = parse(local)
        val len = maxOf(a.size, b.size)
        for (i in 0 until len) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun parse(v: String): List<Int> =
        v.trim().removePrefix("v").removePrefix("V").substringBefore('-')
            .split('.').map { it.toIntOrNull() ?: 0 }

    fun download(context: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File {
        val dir = File(context.cacheDir, "updates")
        dir.mkdirs()
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "update.apk")

        val conn = URL(info.apkUrl).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("User-Agent", UA)
        try {
            if (conn.responseCode != 200) throw IOException("下载失败（HTTP ${conn.responseCode}）")
            val total = if (info.size > 0) info.size else conn.contentLengthLong
            val md = MessageDigest.getInstance("SHA-256")
            var done = 0L
            conn.inputStream.use { input ->
                out.outputStream().use { os ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        os.write(buf, 0, n)
                        md.update(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
            if (info.size > 0 && done != info.size) {
                out.delete()
                throw IOException("下载不完整，请重试")
            }
            val hex = md.digest().joinToString("") { "%02x".format(it) }
            if (info.sha256 != null && !hex.equals(info.sha256, ignoreCase = true)) {
                out.delete()
                throw IOException("安装包校验失败，已丢弃")
            }
        } finally {
            conn.disconnect()
        }
        return out
    }

    /** 调起安装器。若尚未授予“安装未知应用”权限，会跳转到设置页并返回 false。 */
    fun install(activity: Activity, apk: File): Boolean {
        if (!activity.packageManager.canRequestPackageInstalls()) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activity.packageName}")
            )
            activity.startActivity(intent)
            return false
        }
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        activity.startActivity(intent)
        return true
    }

    /** 启动时清掉上次下载的安装包 */
    fun cleanup(context: Context) {
        File(context.cacheDir, "updates").listFiles()?.forEach { it.delete() }
    }
}
