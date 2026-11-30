package com.livetranslate.mobile.di

import android.content.Context
import androidx.room.Room
import com.livetranslate.mobile.data.local.SubtitleDatabase
import com.livetranslate.mobile.data.local.dao.GlossaryDao
import com.livetranslate.mobile.data.local.dao.HistoryDao
import com.livetranslate.mobile.data.local.dao.VocabularyDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideSubtitleDatabase(
        @ApplicationContext context: Context,
    ): SubtitleDatabase =
        Room.databaseBuilder(context, SubtitleDatabase::class.java, SubtitleDatabase.DB_NAME)
            // PROD_CONFIG DB-05: Never enable fallbackToDestructiveMigration()
            .build()

    @Provides
    fun provideHistoryDao(db: SubtitleDatabase): HistoryDao = db.historyDao()

    @Provides
    fun provideVocabularyDao(db: SubtitleDatabase): VocabularyDao = db.vocabularyDao()

    @Provides
    fun provideGlossaryDao(db: SubtitleDatabase): GlossaryDao = db.glossaryDao()
}
