package com.forgefloat.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

data class ActiveSession(
    val projectId: String = DefaultSeeder.DEFAULT_PROJECT_ID,
    val chatId: String = DefaultSeeder.DEFAULT_CHAT_ID
)

@Singleton
class ActiveSessionStore @Inject constructor(
    @Named("pool") private val dataStore: DataStore<Preferences>
) {
    private val keyProject = stringPreferencesKey("active_project_id")
    private val keyChat = stringPreferencesKey("active_chat_id")

    val sessionFlow: Flow<ActiveSession> = dataStore.data.map { prefs ->
        ActiveSession(
            projectId = prefs[keyProject] ?: DefaultSeeder.DEFAULT_PROJECT_ID,
            chatId = prefs[keyChat] ?: DefaultSeeder.DEFAULT_CHAT_ID
        )
    }

    suspend fun current(): ActiveSession = sessionFlow.first()

    suspend fun setActive(projectId: String, chatId: String) {
        dataStore.edit {
            it[keyProject] = projectId
            it[keyChat] = chatId
        }
    }
}
