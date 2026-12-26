package io.github.koyatofu.astr.body.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import io.github.koyatofu.astr.R
import io.github.koyatofu.astr.body.Organ
import io.github.koyatofu.astr.body.standing.StandingService
import io.github.koyatofu.astr.door.StopTimerReceiver
import io.github.koyatofu.astr.mind.Doing
import io.github.koyatofu.astr.mind.News
import io.github.koyatofu.astr.mind.Posture
import io.github.koyatofu.astr.mind.QuietNote
import io.github.koyatofu.astr.mind.Standing
import io.github.koyatofu.astr.mind.Timer
import io.github.koyatofu.astr.mind.toClockText
import io.github.koyatofu.astr.ui.openApp
import java.time.ZoneId
import kotlin.time.Clock

/** 通知。通知の権限がなければ、見えないだけになる。 */
class Notes(private val context: Context, private val clock: Clock) : Organ {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private var quiet: QuietNote? = null
    private var missed = emptySet<Timer>()
    private var news: News? = null

    init {
        channel(STANDING, R.string.notify_voice_channel, NotificationManager.IMPORTANCE_LOW)
        channel(QUIET, R.string.notify_quiet_channel, NotificationManager.IMPORTANCE_LOW)
        channel(NEWS, R.string.notify_news_channel, NotificationManager.IMPORTANCE_DEFAULT)
        channel(TIMER, R.string.notify_timer_channel, NotificationManager.IMPORTANCE_HIGH)
    }

    // 音は体のほかの器官が出すので、通知では鳴らさない
    private fun channel(id: String, name: Int, importance: Int) = manager.createNotificationChannel(
        NotificationChannel(id, context.getString(name), importance).apply {
            setSound(null, null)
        }
    )

    override fun take(posture: Posture) {
        if (posture.quietNote != quiet) {
            quiet = posture.quietNote
            quiet?.let(::showQuiet) ?: manager.cancel(QUIET_ID)
        }
        (posture.missedNotes - missed).forEach(::showMissed)
        missed = posture.missedNotes.toSet()
        if (posture.news != news) {
            news = posture.news
            news?.let(::showNews) ?: manager.cancel(NEWS_ID)
        }
    }

    /** 足場の通知。今していることと、終えるためのボタンを、いつも見せる。 */
    fun standing(standing: Standing): Notification {
        val name = standing.name ?: context.getString(R.string.app_name)
        val waiting = standing.doing == Doing.WAITING
        val title = when (standing.doing) {
            Doing.WAITING -> context.getString(R.string.notify_waiting, name)
            Doing.LISTENING -> context.getString(R.string.activity_listening)
            Doing.THINKING -> context.getString(R.string.activity_thinking)
            Doing.SEARCHING -> context.getString(R.string.activity_searching)
            Doing.SPEAKING -> context.getString(R.string.activity_speaking)
            Doing.LEARNING -> context.getString(R.string.notify_learning)
        }
        val note = note(STANDING, R.drawable.ic_orb).setContentTitle(title).setOngoing(true)
        when (standing.doing) {
            Doing.WAITING ->
                note.addAction(R.string.conversation_talk, StandingService.TALK)
                    .addAction(R.string.notify_stop_waiting, StandingService.STOP_WAITING)

            Doing.SPEAKING ->
                note.addAction(R.string.conversation_stop, StandingService.HUSH)
                    .addAction(R.string.conversation_end, StandingService.END)

            Doing.LISTENING, Doing.THINKING, Doing.SEARCHING ->
                note.addAction(R.string.conversation_end, StandingService.END)

            Doing.LEARNING -> Unit
        }
        if (waiting) note.setContentText(context.getString(R.string.notify_waiting_text))
        return note.build()
    }

    fun showStanding(standing: Standing) = manager.notify(STANDING_ID, standing(standing))

    /** 画面を見ていない間は、マイクの足場を自分では作れない。押してもらえば、また待てる。 */
    fun showResume(name: String?) {
        val who = name ?: context.getString(R.string.app_name)
        val note = note(STANDING, R.drawable.ic_orb)
            .setContentTitle(context.getString(R.string.notify_resume, who))
            .setContentText(context.getString(R.string.notify_resume_text))
            .setContentIntent(service(StandingService.RESUME))
            .setAutoCancel(true)
        manager.notify(RESUME_ID, note.build())
    }

    fun hideResume() = manager.cancel(RESUME_ID)

    private fun showQuiet(quiet: QuietNote) {
        val text = quiet.until
            ?.toClockText(clock.now(), ZoneId.systemDefault())
            ?.let { context.getString(R.string.notify_quiet_until, it) }
            ?: context.getString(R.string.notify_quiet_until_released)
        val note = note(QUIET, R.drawable.ic_quiet)
            .setContentTitle(context.getString(R.string.notify_quiet_title))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        // 確かめずに解除できるときだけ、ボタンを付ける
        if (quiet.releasable) note.addAction(R.string.quiet_release, StandingService.RELEASE)
        manager.notify(QUIET_ID, note.build())
    }

    private fun showMissed(timer: Timer) {
        val name = timer.label ?: context.getString(R.string.timer_no_label)
        val due = timer.dueAt.toClockText(clock.now(), ZoneId.systemDefault())
        val note = note(TIMER, R.drawable.ic_orb)
            .setContentTitle(context.getString(R.string.notify_timer_missed, name, due))
            .setAutoCancel(true)
        manager.notify("missed", timer.id.toInt(), note.build())
    }

    private fun showNews(news: News) {
        val note = note(NEWS, R.drawable.ic_orb)
            .setContentTitle(context.getString(R.string.notify_news))
            .setContentText(news.text)
            .setStyle(Notification.BigTextStyle().bigText(news.text))
            .setAutoCancel(true)
        manager.notify(NEWS_ID, note.build())
    }

    fun ringing(): Notification {
        val stop = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, StopTimerReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return note(TIMER, R.drawable.ic_orb)
            .setContentTitle(context.getString(R.string.notify_timer_ringing))
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_ALARM)
            .addAction(
                Notification.Action
                    .Builder(null, context.getString(R.string.timer_stop), stop)
                    .build()
            )
            .build()
    }

    /** 足場を作れなかったときに、同じ通知を自分で出す。 */
    fun showRinging() = manager.notify(RINGING_ID, ringing())

    fun hideRinging() = manager.cancel(RINGING_ID)

    private fun note(channel: String, icon: Int) = Notification.Builder(context, channel)
        .setSmallIcon(icon)
        .setContentIntent(context.openApp())

    private fun Notification.Builder.addAction(text: Int, action: String) = addAction(
        Notification.Action.Builder(null, context.getString(text), service(action)).build()
    )

    // 通知を押して始めた足場なら、画面を開かなくても OS がマイクを使わせてくれる
    private fun service(action: String): PendingIntent = PendingIntent.getForegroundService(
        context,
        0,
        Intent(context, StandingService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE
    )

    companion object {
        const val STANDING_ID = 1
        private const val QUIET_ID = 2
        const val RINGING_ID = 3
        private const val RESUME_ID = 4
        private const val NEWS_ID = 5
        private const val STANDING = "voice"
        private const val QUIET = "quiet"
        private const val NEWS = "news"
        private const val TIMER = "timer"
    }
}
