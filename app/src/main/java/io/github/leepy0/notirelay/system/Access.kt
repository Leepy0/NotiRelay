package io.github.leepy0.notirelay.system

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import io.github.leepy0.notirelay.notif.RelayListenerService

/** 권한 상태 확인과 시스템 설정 화면 열기 */
object Access {

    /** 설정에서 이 앱의 알림 접근이 켜져 있는지 */
    fun notificationAccess(ctx: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    /** 이 앱의 알림 접근 설정을 바로 연다. 기기가 지원하지 않으면 알림 접근 목록을 연다 */
    fun openNotificationAccess(ctx: Context) {
        val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(
                Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                ComponentName(ctx, RelayListenerService::class.java).flattenToString(),
            )
        if (!start(ctx, detail)) start(ctx, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    /** 앱 정보 화면 (직접 설치한 앱은 여기 ⋮ 메뉴에서 "제한된 설정 허용"을 눌러야 알림 접근을 켤 수 있다) */
    fun openAppInfo(ctx: Context) {
        start(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
    }

    /** 배터리 최적화에서 제외되어 있는지 (제외해야 화면이 꺼져 있어도 업로드가 밀리지 않는다) */
    fun batteryExempt(ctx: Context): Boolean =
        ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

    /** 배터리 최적화 제외를 묻는 시스템 창을 연다 */
    fun requestBatteryExempt(ctx: Context) {
        val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
        if (!start(ctx, ask)) start(ctx, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }

    private fun start(ctx: Context, intent: Intent): Boolean =
        runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
}
