package com.abhishek.phonedrawer.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Database(
    entities = [
        FavoriteEntity::class, RecentlyOpenedEntity::class, SearchHistoryEntity::class, SavedSearchEntity::class,
        IndexedFileEntity::class, IndexedContentEntity::class, ContentFtsEntity::class, FolderStyleEntity::class,
        ViewPreferenceEntity::class, ExplorerTabEntity::class, TransferJobEntity::class, TransferItemEntity::class,
        TrashEntity::class, PlaybackEntity::class, PlaylistEntity::class, PlaylistItemEntity::class,
        DocumentBookmarkEntity::class, ReadingPositionEntity::class, StorageSnapshotEntity::class,
        ExcludedFolderEntity::class, FileTagEntity::class, FileAssociationEntity::class, HashCacheEntity::class,
        AutomationRuleEntity::class, AutomationRunEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun library(): LibraryDao
    abstract fun relocation(): RelocationDao
    abstract fun search(): SearchDao
    abstract fun transfers(): TransferDao
    abstract fun trash(): TrashDao
    abstract fun media(): MediaDao
    abstract fun tools(): ToolsDao

    companion object {
        /** Adds tags, file associations, the hash cache and automation. Existing rows are untouched. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `file_tags` (`key` TEXT NOT NULL, `tag` TEXT NOT NULL, PRIMARY KEY(`key`, `tag`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_file_tags_tag` ON `file_tags` (`tag`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `file_associations` (`extension` TEXT NOT NULL, `target` TEXT NOT NULL, PRIMARY KEY(`extension`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `hash_cache` (`path` TEXT NOT NULL, `size` INTEGER NOT NULL, `modified` INTEGER NOT NULL, `sha256` TEXT NOT NULL, PRIMARY KEY(`path`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `automation_rules` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `spec` TEXT NOT NULL, `enabled` INTEGER NOT NULL, `lastRun` INTEGER)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `automation_runs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `ruleId` INTEGER NOT NULL, `startedAt` INTEGER NOT NULL, `succeeded` INTEGER NOT NULL, `failed` INTEGER NOT NULL, `changes` TEXT NOT NULL, `undone` INTEGER NOT NULL, `error` TEXT, FOREIGN KEY(`ruleId`) REFERENCES `automation_rules`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_automation_runs_ruleId` ON `automation_runs` (`ruleId`)")
            }
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    /** No destructive fallback: favourites, trash records and playlists must never be dropped. */
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "phone_drawer.db")
            .addMigrations(AppDatabase.MIGRATION_1_2).build()

    @Provides fun library(db: AppDatabase) = db.library()
    @Provides fun relocation(db: AppDatabase) = db.relocation()
    @Provides fun search(db: AppDatabase) = db.search()
    @Provides fun transfers(db: AppDatabase) = db.transfers()
    @Provides fun trash(db: AppDatabase) = db.trash()
    @Provides fun media(db: AppDatabase) = db.media()
    @Provides fun tools(db: AppDatabase) = db.tools()
}
