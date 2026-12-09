package rd.ajasociados.vigentedoc

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

/** Avisos locales de vencimiento. Todo se calcula en el teléfono. */
object Notifier {
    private const val DOCS = "docs"
    private var last = emptyList<ExpiryItem>()

    /** date = día de vencimiento guardado como medianoche UTC. */
    data class ExpiryItem(val id: String, val name: String, val date: Long, val tip: String)

    fun prefs(ctx: Context) = ctx.getSharedPreferences("vigentedoc", Context.MODE_PRIVATE)
    fun enabled(ctx: Context) = prefs(ctx).getBoolean("alerts.docs", true)
    fun setEnabled(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("alerts.docs", v).apply(); documentsChanged(ctx, last) }
    fun hour(ctx: Context) = prefs(ctx).getInt("alerts.hour", 9)
    fun setHour(ctx: Context, h: Int) { prefs(ctx).edit().putInt("alerts.hour", h).apply(); documentsChanged(ctx, last) }

    fun createChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        ctx.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(DOCS, T("Vencimiento de documentos", "Document expiry"), NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun post(ctx: Context, id: Int, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        createChannel(ctx)
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, DOCS)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open).setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(id, n) }
    }

    /**
     * Avisa 6, 3 y 1 mes antes de que venza cada documento, una semana antes y el mismo día.
     * Si ya faltan menos de 6 meses, avisa una vez enseguida.
     */
    fun documentsChanged(ctx: Context, items: List<ExpiryItem>) {
        last = items
        val wm = WorkManager.getInstance(ctx)
        wm.cancelAllWorkByTag(DOCS)
        if (!enabled(ctx)) return
        val zone = ZoneId.systemDefault()
        val today = today()
        val hour = hour(ctx)
        for (item in items) {
            val day = dayOf(item.date)
            if (day.isBefore(today)) continue   // ya vencido
            val date = longDate(item.date)
            fun at(d: java.time.LocalDate) = d.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
            listOf(Triple("m6", day.minusMonths(6), T("6 meses", "6 months")), Triple("m3", day.minusMonths(3), T("3 meses", "3 months")),
                Triple("m1", day.minusMonths(1), T("1 mes", "1 month")), Triple("w1", day.minusDays(7), T("1 semana", "1 week"))).forEach { (key, d, left) ->
                remind(wm, "doc.${item.id}.$key".hashCode(), at(d), TF("📄 {0} vence en {1}", "📄 {0} expires in {1}", item.name, left),
                    TF("Vence el {0}. {1}", "It expires on {0}. {1}", date, item.tip))
            }
            remind(wm, "doc.${item.id}.d0".hashCode(), at(day), TF("⚠️ {0} vence hoy", "⚠️ {0} expires today", item.name),
                T("A partir de mañana ya no estará vigente.", "From tomorrow it will no longer be valid."))
            if (!day.minusMonths(6).isAfter(today)) {
                val once = "docnotice.${item.id}.${item.date}"
                if (!prefs(ctx).getBoolean(once, false)) {
                    prefs(ctx).edit().putBoolean(once, true).apply()
                    post(ctx, "docnow.${item.id}".hashCode(), TF("📄 {0} vence pronto", "📄 {0} expires soon", item.name),
                        TF("Vence el {0} (en {1} días). {2}", "It expires on {0} (in {1} days). {2}", date, ChronoUnit.DAYS.between(today, day), item.tip))
                }
            }
        }
    }

    private fun remind(wm: WorkManager, id: Int, at: Long, title: String, body: String) {
        val delay = at - System.currentTimeMillis()
        if (delay <= 0) return
        wm.enqueue(OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf("id" to id, "title" to title, "body" to body))
            .addTag(DOCS).build())
    }
}

class ReminderWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        Notifier.post(applicationContext, inputData.getInt("id", 1), inputData.getString("title") ?: "", inputData.getString("body") ?: "")
        return Result.success()
    }
}
