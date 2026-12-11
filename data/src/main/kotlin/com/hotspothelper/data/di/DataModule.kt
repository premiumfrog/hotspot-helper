package com.hotspothelper.data.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.hotspothelper.data.db.HotspotDatabase
import com.hotspothelper.data.session.SessionFiles
import com.hotspothelper.data.storage.StorageGuard
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

// Storage singletons. Everything lives in app-private storage; nothing here talks to the network.
@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides
    @Singleton
    fun database(
        @ApplicationContext context: Context,
    ): HotspotDatabase =
        Room.databaseBuilder(context, HotspotDatabase::class.java, HotspotDatabase.NAME)
            .addMigrations(HotspotDatabase.MIGRATION_1_2)
            .build()

    @Provides
    @Singleton
    fun settingsStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("settings") }

    @Provides
    @Singleton
    fun sessionFiles(
        @ApplicationContext context: Context,
    ): SessionFiles = SessionFiles(context.filesDir)

    @Provides
    @Singleton
    fun storageGuard(
        @ApplicationContext context: Context,
    ): StorageGuard = StorageGuard(context.filesDir)
}
