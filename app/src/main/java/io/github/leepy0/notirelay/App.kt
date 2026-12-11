package io.github.leepy0.notirelay

import android.app.Application
import io.github.leepy0.notirelay.data.Prefs
import io.github.leepy0.notirelay.drive.Uploader
import io.github.leepy0.notirelay.mail.MailSync
import io.github.leepy0.notirelay.update.ApkInstaller
import io.github.leepy0.notirelay.update.UpdateJob
import io.github.leepy0.notirelay.update.Updater

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Notices.createChannels(this)
        UpdateJob.schedule(this)
        Uploader.schedule(this)
        MailSync.schedule(this)
        // 버전이 바뀌었으면(업데이트 직후) 받아 둔 APK를 지운다
        val installed = Updater.installedVersionCode(this)
        if (Prefs.get(this).lastRunVersion != installed) {
            ApkInstaller.cleanup(this)
            Prefs.update(this) { it.copy(lastRunVersion = installed) }
        }
    }
}
