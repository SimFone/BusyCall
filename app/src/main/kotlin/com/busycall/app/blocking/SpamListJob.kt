package com.busycall.app.blocking

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import com.busycall.app.AppIdentity
import com.busycall.app.data.Prefs
import java.io.File
import java.io.IOException
import java.net.URL
import java.time.LocalDate
import javax.net.ssl.HttpsURLConnection
import kotlin.concurrent.thread

/**
 * Keeps the [SpamList] fresh while any number blocks calls: about 260 KB, daily on Wi-Fi and
 * weekly on mobile data. Nothing about the user or their calls is sent.
 */
class SpamListJob : JobService() {

    @Volatile
    private var stopped = false

    override fun onStartJob(params: JobParameters): Boolean {
        Prefs.init(this)
        val metered = (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
        if (!isDue(Prefs.spamListTime(), System.currentTimeMillis(), metered)) return false
        thread(name = "spam-list") {
            val ok = try {
                download()
                Prefs.setSpamListTime(System.currentTimeMillis())
                true
            } catch (e: IOException) {
                Log.w(TAG, "Spam list not updated: ${e.javaClass.simpleName}")
                false
            }
            // Blocking was turned off meanwhile: leave nothing behind.
            if (!Prefs.anyBlocking()) list(this).delete()
            if (!stopped) jobFinished(params, !ok)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        stopped = true
        return true // try again later
    }

    private fun download() {
        val connection = URL(AppIdentity.SPAM_LIST_URL).openConnection() as HttpsURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        try {
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            connection.inputStream.use { list(this).install(it) }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val TAG = "BusyCall"
        private const val JOB_ID = 4301
        private const val TIMEOUT_MS = 10_000
        private const val DAY_MS = 24 * 3_600_000L

        private fun list(ctx: Context) = SpamList(File(ctx.filesDir, "spam_list"))

        /** Whether [key] (a `CallFilter.keyOf`) is on the downloaded list. */
        fun isReported(ctx: Context, key: String): Boolean = list(ctx).contains(key, LocalDate.now().toEpochDay())

        /** Pure: [last] is the last download, 0 = never. A clock set back counts as due. */
        fun isDue(last: Long, now: Long, metered: Boolean): Boolean {
            // Half a day of slack: a daily job never runs exactly 24 hours apart.
            val wait = (if (metered) 7 * DAY_MS else DAY_MS) - DAY_MS / 2
            return last == 0L || now - last !in 0 until wait
        }

        /** Starts the daily check while any number blocks calls; stops it and drops the list when none does. */
        fun sync(ctx: Context) {
            val jobs = ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            if (!Prefs.anyBlocking()) {
                jobs.cancel(JOB_ID)
                list(ctx).delete()
                Prefs.setSpamListTime(0L)
                return
            }
            if (jobs.getPendingJob(JOB_ID) != null) return // scheduling again would restart its day
            jobs.schedule(
                JobInfo.Builder(JOB_ID, ComponentName(ctx, SpamListJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(DAY_MS)
                    .setPersisted(true)
                    .build(),
            )
        }
    }
}
