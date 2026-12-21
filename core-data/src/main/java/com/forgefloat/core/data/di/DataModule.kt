package com.forgefloat.core.data.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.forgefloat.core.data.db.ForgeFloatDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Provides
    @Singleton
    @Named("secrets")
    fun provideSecretsDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create {
            context.preferencesDataStoreFile("forgefloat_secrets")
        }

    @Provides
    @Singleton
    @Named("pool")
    fun providePoolDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create {
            context.preferencesDataStoreFile("forgefloat_pool")
        }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): ForgeFloatDatabase =
        Room.databaseBuilder(context, ForgeFloatDatabase::class.java, "forgefloat.db")
            .addMigrations(ForgeFloatDatabase.MIGRATION_1_2)
            .build()

    @Provides fun provideProjectDao(db: ForgeFloatDatabase) = db.projectDao()
    @Provides fun provideChatDao(db: ForgeFloatDatabase) = db.chatDao()
    @Provides fun provideTurnDao(db: ForgeFloatDatabase) = db.turnDao()
    @Provides fun provideMemoryCardDao(db: ForgeFloatDatabase) = db.memoryCardDao()
    @Provides fun provideMcpDao(db: ForgeFloatDatabase) = db.mcpDao()
    @Provides fun provideSkillDao(db: ForgeFloatDatabase) = db.skillDao()
    @Provides fun provideAgentRunDao(db: ForgeFloatDatabase) = db.agentRunDao()
    @Provides fun provideReliabilityLogDao(db: ForgeFloatDatabase) = db.reliabilityLogDao()
}
