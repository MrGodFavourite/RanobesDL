package app.ranobesdl

import android.app.Application
import app.ranobesdl.core.epub.ChapterCache
import app.ranobesdl.core.epub.EpubStorage
import app.ranobesdl.core.network.RanobesClient
import app.ranobesdl.data.db.AppDatabase
import app.ranobesdl.data.preferences.SettingsRepository
import app.ranobesdl.data.repository.DownloadRepository
import app.ranobesdl.service.DownloadNotifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Application) {
    val database = AppDatabase.build(context)
    val downloadDao = database.downloadDao()
    val libraryDao = database.libraryDao()
    val settingsRepository = SettingsRepository(context)
    val chapterCache = ChapterCache(context)
    val epubStorage = EpubStorage(context)
    val ranobesClient = RanobesClient(context)
    val downloadRepository = DownloadRepository(
        context = context,
        downloadDao = downloadDao,
        libraryDao = libraryDao,
        ranobesClient = ranobesClient,
        chapterCache = chapterCache,
        epubStorage = epubStorage,
    )
}

class RanobesApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        DownloadNotifications.ensureChannels(this)

        // If the OS killed the app mid-download, mark interrupted active jobs as PAUSED
        // so the user can resume seamlessly from cached chapters.
        val interruptedMsg = getString(R.string.error_interrupted)
        appScope.launch {
            container.downloadDao.recoverInterruptedJobs(interruptedMsg)
        }
    }
}
