package com.livetranslate.mobile.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.livetranslate.mobile.data.local.dao.GlossaryDao
import com.livetranslate.mobile.data.local.dao.HistoryDao
import com.livetranslate.mobile.data.local.dao.VocabularyDao
import com.livetranslate.mobile.data.local.entity.CustomGlossaryEntity
import com.livetranslate.mobile.data.local.entity.GlossaryTermEntity
import com.livetranslate.mobile.data.local.entity.HistorySessionEntity
import com.livetranslate.mobile.data.local.entity.HistoryUtteranceEntity
import com.livetranslate.mobile.data.local.entity.VocabularyEntryEntity
import com.livetranslate.mobile.domain.model.SyncStatus

class RoomEnumConverters {
    @TypeConverter
    fun fromSyncStatus(value: SyncStatus): String = value.name

    @TypeConverter
    fun toSyncStatus(raw: String): SyncStatus =
        runCatching { SyncStatus.valueOf(raw) }.getOrDefault(SyncStatus.LOCAL_ONLY)
}

@Database(
    entities = [
        HistorySessionEntity::class,
        HistoryUtteranceEntity::class,
        VocabularyEntryEntity::class,
        CustomGlossaryEntity::class,
        GlossaryTermEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(RoomEnumConverters::class)
abstract class SubtitleDatabase : RoomDatabase() {
    abstract fun historyDao(): HistoryDao

    abstract fun vocabularyDao(): VocabularyDao

    abstract fun glossaryDao(): GlossaryDao

    companion object {
        const val DB_NAME: String = "livetranslate_personal_v1.db"
    }
}
