package io.github.leepy0.notirelay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import io.github.leepy0.notirelay.ui.MainActivity

/** 앱이 직접 올리는 알림 (새 버전 안내 등) */
object Notices {
    private const val CH_UPDATE = "update"
    private const val ID_UPDATE = 1001

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_UPDATE, "새 버전 안내", NotificationManager.IMPORTANCE_LOW),
        )
    }

    /** 새 버전 알림. 누르면 설정 화면의 업데이트 항목으로 간다 */
    fun showUpdate(ctx: Context, title: String, text: String) {
        val open = PendingIntent.getActivity(
            ctx, 31,
            Intent(ctx, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(ctx, CH_UPDATE)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        // 알림 권한이 없으면 시스템이 조용히 무시한다
        ctx.getSystemService(NotificationManager::class.java).notify(ID_UPDATE, n)
    }
}
