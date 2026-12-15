package app.ranobesdl.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class Converters {
    @TypeConverter
    fun fromStatus(status: DownloadStatus): String = status.name

    @TypeConverter
    fun toStatus(value: String): DownloadStatus =
        runCatching { DownloadStatus.valueOf(value) }.getOrDefault(DownloadStatus.FAILED)

    @TypeConverter
    fun fromNovelStatus(status: NovelStatus): String = status.name

    @TypeConverter
    fun toNovelStatus(value: String): NovelStatus =
        runCatching { NovelStatus.valueOf(value) }.getOrDefault(NovelStatus.READING)
}

@Database(
    entities = [
        DownloadJobEntity::class,
        SkippedChapterEntity::class,
        LibraryBookEntity::class,
        TrackedNovelEntity::class,
        TrackedChapterEntity::class,
        NovelEpubEntity::class,
        ReaderBookmarkEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao
    abstract fun libraryDao(): LibraryDao
    abstract fun trackerDao(): TrackerDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "ranobes_dl.db",
            )
                .addMigrations(DatabaseMigrations.MIGRATION_1_2)
                .build()
    }
}
