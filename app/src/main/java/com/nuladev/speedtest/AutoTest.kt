package com.nuladev.speedtest

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import kotlin.concurrent.thread

/**
 * Automatic tests: Android starts this on Wi-Fi at a random time, it runs a 6-second download, saves the result
 * and plans the next one. Off unless the user turns it on.
 */
class AutoTest : JobService() {
    private val main = Handler(Looper.getMainLooper())

    override fun onStartJob(params: JobParameters): Boolean {
        active = true
        App.start(this)
        if (App.auto == 0 || !App.agreed) { active = false; return false }
        // Never at the same time as a test on the screen: skip this one
        if (App.running) { main.post { active = false; plan(this, App.auto) }; return false }
        Radio.poll()
        val link = Radio.link(Net.WIFI)
        val e = Engine(other = App.server)
        engine = e
        val count = Usage.begin(Net.WIFI)
        thread(name = "auto-test") {
            val o = runCatching { e.run(quick = true) { _, _, _ -> } }
            // Android's data count can be a second old. Counted before the job ends, because the app may be closed then.
            Thread.sleep(1300)
            main.post {
                Usage.close(count, o.getOrNull()?.bytes ?: 0)
                o.getOrNull()?.let {
                    App.add(Result(System.currentTimeMillis(), Net.WIFI, it.down, 0.0, it.ping, it.jitter, it.busyPing, it.bytes, it.city, link, auto = true))
                }
                (o.exceptionOrNull() as? Engine.Failed)?.let { App.failed(it.why) }
                // Finish first: planning the same job again would stop this one
                jobFinished(params, false)
                active = false
                engine = null
                plan(this, App.auto)
            }
        }
        return true
    }

    /** Wi-Fi went away or Android needs to stop it: the test ends, and the thread above plans the next one. */
    override fun onStopJob(params: JobParameters): Boolean {
        engine?.stop()
        return false
    }

    companion object {
        private const val ID = 1
        private var active = false
        @Volatile private var engine: Engine? = null

        /** A test on the screen goes first; the stopped one is planned again. */
        fun giveWay() { engine?.stop() }

        /** Plans the next test at a random time, or removes it when [perDay] is 0. */
        fun plan(c: Context, perDay: Int) {
            val jobs = c.getSystemService(JobScheduler::class.java) ?: return
            if (perDay == 0) { jobs.cancel(ID); return }
            jobs.schedule(
                JobInfo.Builder(ID, ComponentName(c, AutoTest::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                    .setMinimumLatency(nextWait(perDay, Math.random())).setPersisted(true).build(),
            )
        }

        /** After an update or a crash the plan can be missing. */
        fun keepPlanned(c: Context, perDay: Int) {
            if (perDay == 0 || active) return
            if (c.getSystemService(JobScheduler::class.java)?.getPendingJob(ID) == null) plan(c, perDay)
        }
    }
}
