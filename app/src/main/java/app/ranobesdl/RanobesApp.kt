package app.ranobesdl

import android.app.Application
import app.ranobesdl.core.epub.ChapterCache
import app.ranobesdl.core.epub.EpubReader
import app.ranobesdl.core.epub.EpubStorage
import app.ranobesdl.core.network.RanobesClient
import app.ranobesdl.core.update.AppUpdateManager
import app.ranobesdl.data.db.AppDatabase
import app.ranobesdl.data.preferences.SettingsRepository
import app.ranobesdl.data.repository.DownloadRepository
import app.ranobesdl.data.repository.ReaderRepository
import app.ranobesdl.data.repository.TrackerRepository
import app.ranobesdl.service.AppUpdateWorker
import app.ranobesdl.service.DownloadNotifications
import app.ranobesdl.service.UpdateCheckWorker
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

class AppContainer(context: Application) {
    val database = AppDatabase.build(context)
    val downloadDao = database.downloadDao()
    val libraryDao = database.libraryDao()
    val trackerDao = database.trackerDao()
    val settingsRepository = SettingsRepository(context)
    val chapterCache = ChapterCache(context)
    val epubStorage = EpubStorage(context)
    val epubReader = EpubReader(context)
    val ranobesClient = RanobesClient(context)
    val appUpdateManager = AppUpdateManager(
        context = context,
        settingsRepository = settingsRepository,
    )

    val downloadRepository = DownloadRepository(
        context = context,
        downloadDao = downloadDao,
        libraryDao = libraryDao,
        ranobesClient = ranobesClient,
        chapterCache = chapterCache,
        epubStorage = epubStorage,
    )

    val trackerRepository = TrackerRepository(
        context = context,
        trackerDao = trackerDao,
        ranobesClient = ranobesClient,
        chapterCache = chapterCache,
        epubStorage = epubStorage,
        settingsRepository = settingsRepository,
    )

    val readerRepository = ReaderRepository(
        trackerDao = trackerDao,
        chapterCache = chapterCache,
        epubReader = epubReader,
        ranobesClient = ranobesClient,
    )
}

class RanobesApp : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        DownloadNotifications.ensureChannels(this)

        val interruptedMsg = getString(R.string.error_interrupted)
        appScope.launch {
            container.downloadDao.recoverInterruptedJobs(interruptedMsg)
            container.appUpdateManager.cleanOldApks()
            val settings = container.settingsRepository.settingsFlow.first()
            UpdateCheckWorker.syncSchedule(this@RanobesApp, settings.dailyUpdateCheckEnabled)
            AppUpdateWorker.syncSchedule(this@RanobesApp, settings.appUpdateAutoCheck)
        }
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient { container.ranobesClient.okHttpClient }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "cover_cache"))
                    .maxSizeBytes(100L * 1024L * 1024L)
                    .build()
            }
            .crossfade(true)
            .build()
}
