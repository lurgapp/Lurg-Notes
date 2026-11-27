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
            pinnedSignerSha256 = "053fe44fabe00e67309a277918606968f6225cf1c5a1eac31448f8c620b373c0",
            installedCode = BuildConfig.VERSION_CODE,
            installedName = BuildConfig.VERSION_NAME,
            minSdk = 30,
            updateChannelId = "lurg_notes_wear_updates",
        ))
    }
}
