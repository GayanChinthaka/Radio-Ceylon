package com.pokerlanka.radio_ceylon.utils

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.pokerlanka.radio_ceylon.BuildConfig
import com.pokerlanka.radio_ceylon.MainActivity
import com.pokerlanka.radio_ceylon.R
import com.pokerlanka.radio_ceylon.RadioApplication
import com.pokerlanka.radio_ceylon.data.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class ReleaseInfo(
    val tagName: String,
    val name: String,
    val body: String?,
    val publishedAt: String,
    val htmlUrl: String,
    val downloadUrl: String? = null
)

object Updater {

    private const val GITHUB_REPO = "GayanChinthaka/Radio-Ceylon"
    const val GITHUB_RELEASES_URL = "https://github.com/$GITHUB_REPO/releases"
    private const val UPDATE_NOTIFICATION_ID = 2026

    /** Don't hammer the API when the app is opened repeatedly. */
    private val CHECK_THROTTLE_MS = TimeUnit.MINUTES.toMillis(15)

    /** Re-notify about the same version at most this often. */
    private val NOTIFY_COOLDOWN_MS = TimeUnit.HOURS.toMillis(12)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val semVerRegex =
        Regex("""(?i)\bv?(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?(?:\+[0-9A-Za-z.-]+)?\b""")

    private data class SemVer(
        val major: Int,
        val minor: Int,
        val patch: Int,
        val preRelease: List<String> = emptyList()
    ) : Comparable<SemVer> {
        override fun compareTo(other: SemVer): Int {
            if (major != other.major) return major.compareTo(other.major)
            if (minor != other.minor) return minor.compareTo(other.minor)
            if (patch != other.patch) return patch.compareTo(other.patch)

            // A release outranks any pre-release of the same numbers.
            val thisIsStable = preRelease.isEmpty()
            val otherIsStable = other.preRelease.isEmpty()
            if (thisIsStable && !otherIsStable) return 1
            if (!thisIsStable && otherIsStable) return -1

            val maxIndex = minOf(preRelease.size, other.preRelease.size)
            for (i in 0 until maxIndex) {
                val c = preRelease[i].compareTo(other.preRelease[i])
                if (c != 0) return c
            }
            return preRelease.size.compareTo(other.preRelease.size)
        }
    }

    private fun parseSemVerOrNull(text: String): SemVer? {
        val match = semVerRegex.find(text) ?: return null
        val major = match.groupValues.getOrNull(1)?.toIntOrNull() ?: return null
        val minor = match.groupValues.getOrNull(2)?.toIntOrNull() ?: return null
        val patch = match.groupValues.getOrNull(3)?.toIntOrNull() ?: return null
        val preRelease = match.groupValues.getOrNull(4)
            ?.takeIf { it.isNotBlank() }
            ?.split('.')
            ?.filter { it.isNotBlank() }
            ?: emptyList()
        return SemVer(major, minor, patch, preRelease)
    }

    fun isUpdateAvailable(latestVersion: String, currentVersion: String): Boolean {
        val latest = parseSemVerOrNull(latestVersion)
        val current = parseSemVerOrNull(currentVersion)
        return if (latest != null && current != null) {
            latest > current
        } else {
            latestVersion.trim() != currentVersion.trim() && latestVersion.isNotBlank()
        }
    }

    suspend fun getLatestRelease(): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("https://api.github.com/repos/$GITHUB_REPO/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "RadioCeylon-App")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        Exception("GitHub returned HTTP ${response.code}")
                    )
                }
                val body = response.body?.string()
                if (body.isNullOrBlank()) {
                    return@withContext Result.failure(Exception("Empty response from GitHub"))
                }

                val jsonObject = JSONObject(body)
                val tagName = jsonObject.optString("tag_name")
                val htmlUrl = jsonObject.optString("html_url", GITHUB_RELEASES_URL)

                var apkDownloadUrl: String? = null
                val assets = jsonObject.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                            apkDownloadUrl = asset.optString("browser_download_url")
                            break
                        }
                    }
                }

                Result.success(
                    ReleaseInfo(
                        tagName = tagName,
                        name = jsonObject.optString("name", tagName),
                        body = jsonObject.optString("body"),
                        publishedAt = formatDate(jsonObject.optString("published_at")),
                        htmlUrl = htmlUrl,
                        downloadUrl = apkDownloadUrl ?: htmlUrl
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Background check used on app start. Returns the release only when it is newer than the
     * installed build; `null` means "nothing to do" (up to date, throttled, or switched off).
     */
    suspend fun checkAutoUpdate(
        context: Context,
        force: Boolean = false
    ): Result<ReleaseInfo?> {
        val settings = SettingsRepository(context)

        if (!force && !settings.checkForUpdatesFlow.first()) {
            return Result.success(null)
        }

        val now = System.currentTimeMillis()
        if (!force && now - settings.lastUpdateCheckTimeFlow.first() < CHECK_THROTTLE_MS) {
            return Result.success(null)
        }

        val result = getLatestRelease()
        settings.setLastUpdateCheckTime(now)

        return result.fold(
            onSuccess = { release ->
                if (!isUpdateAvailable(release.tagName, BuildConfig.VERSION_NAME)) {
                    return@fold Result.success(null)
                }

                val (lastVersion, lastTime) = settings.getLastNotifiedUpdate()
                val shouldNotify = lastVersion != release.tagName ||
                    now - lastTime > NOTIFY_COOLDOWN_MS
                if (shouldNotify) {
                    showUpdateNotification(context, release)
                    settings.setLastNotifiedUpdate(release.tagName, now)
                }
                Result.success(release)
            },
            onFailure = { Result.failure(it) }
        )
    }

    fun showUpdateNotification(context: Context, release: ReleaseInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_UPDATES
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val downloadIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse(release.downloadUrl ?: release.htmlUrl)
        ).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val downloadPendingIntent = PendingIntent.getActivity(
            context,
            1,
            downloadIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val text = "Radio Ceylon ${release.tagName} is available. Tap to view and update."

        val notification = NotificationCompat.Builder(context, RadioApplication.CHANNEL_ID_UPDATES)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(context.getString(R.string.update_available_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .addAction(android.R.drawable.stat_sys_download, "Download", downloadPendingIntent)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(UPDATE_NOTIFICATION_ID, notification)
        } catch (_: Exception) {
            // Notifications are best-effort; the Updater screen still shows the release.
        }
    }

    private fun formatDate(rawDate: String): String {
        return try {
            val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val date = isoFormat.parse(rawDate) ?: return rawDate
            SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(date)
        } catch (_: Exception) {
            rawDate.take(10)
        }
    }
}
