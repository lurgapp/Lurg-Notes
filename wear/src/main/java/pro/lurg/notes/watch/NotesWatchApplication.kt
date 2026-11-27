package pro.lurg.notes.watch

import android.app.Application
import pro.lurg.notes.update.NativeApkUpdater
import pro.lurg.notes.update.NativeUpdateConfig
import pro.lurg.notes.update.NativeUpdateHost

class NotesWatchApplication : Application(), NativeUpdateHost {
    override val nativeApkUpdater by lazy {
        NativeApkUpdater(this, NativeUpdateConfig(
            appId = "notes-wear",
            packageName = BuildConfig.APPLICATION_ID,
            manifestUrl = "https://notes.lurg.pro/wear/update.json",
            apkHost = "notes.lurg.pro",
            apkPathPrefix = "/download/",
            filePrefix = "lurg-notes-wear",
            pinnedSignerSha256 = "27cc1793e4bfd5244030aa17fd7921c9d6ae1ffe7de0e5c3f5394cea44876fc6",
            installedCode = BuildConfig.VERSION_CODE,
            installedName = BuildConfig.VERSION_NAME,
            minSdk = 30,
            updateChannelId = "lurg_notes_wear_updates",
        ))
    }
}
