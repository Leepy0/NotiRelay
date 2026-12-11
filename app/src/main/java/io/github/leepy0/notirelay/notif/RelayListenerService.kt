package io.github.leepy0.notirelay.notif

import android.app.Notification
import android.content.ComponentName
import android.os.Bundle
import android.os.Parcelable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import io.github.leepy0.notirelay.core.Incoming
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** 폰의 모든 알림을 받아 결제 알림만 골라 저장한다. 판정과 저장은 Collector가 한다 */
class RelayListenerService : NotificationListenerService() {

    companion object {
        private const val TAG = "RelayListener"

        /** 시스템이 이 서비스를 연결해 알림을 넘겨주고 있는지 */
        val connected = MutableStateFlow(false)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        connected.value = true
    }

    override fun onListenerDisconnected() {
        connected.value = false
        // 시스템이 연결을 끊었으면 다시 연결을 요청한다
        runCatching { requestRebind(ComponentName(this, RelayListenerService::class.java)) }
    }

    override fun onDestroy() {
        connected.value = false
        scope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val n = sbn.notification ?: return
        // 묶음 요약과 진행 중 알림(음악, 통화 등)은 내용이 겹치거나 결제와 무관하다
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0 || sbn.isOngoing) return

        val extras = n.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        // 본문 후보: 펼친 본문, 기본 본문, 대화형 알림의 마지막 메시지. 잘린 값을 피하려고 가장 긴 것을 쓴다
        val text = listOfNotNull(
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            lastMessage(extras),
        ).maxByOrNull { it.length }.orEmpty()
        if (text.isBlank()) return

        val incoming = Incoming(sbn.packageName, title, text, sbn.postTime)
        val dump = dumpExtras(extras)
        scope.launch {
            runCatching { Collector.handle(applicationContext, incoming, dump) }
                .onFailure { Log.w(TAG, "알림 처리 실패", it) }
        }
    }

    /** 대화형 알림(카카오톡, 문자)의 마지막 메시지 본문 */
    private fun lastMessage(extras: Bundle): String? = runCatching {
        val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable::class.java)
        (messages?.lastOrNull() as? Bundle)?.getCharSequence("text")?.toString()
    }.getOrNull()

    /** 원본 로그용: extras의 글자·숫자 값만 적는다 (이미지 등은 종류 이름만) */
    private fun dumpExtras(extras: Bundle): String = buildString {
        for (key in extras.keySet().sorted()) {
            val line = when (val v = runCatching { @Suppress("DEPRECATION") extras.get(key) }.getOrNull()) {
                null -> continue
                is CharSequence -> v.toString().take(500)
                is Number, is Boolean -> v.toString()
                else -> "<${v.javaClass.simpleName}>"
            }
            append(key).append(" = ").append(line).append('\n')
        }
    }.trimEnd()
}
