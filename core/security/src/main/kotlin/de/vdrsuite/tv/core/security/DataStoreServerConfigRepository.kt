package de.vdrsuite.tv.core.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import de.vdrsuite.tv.core.domain.model.ServerBaseUrl
import de.vdrsuite.tv.core.domain.repository.ServerConfigRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.serverConfigDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "vdr_suite_server_config",
)

/**
 * Stores non-secret server configuration (server base URL only).
 * Credentials, secrets, and pairing tokens are NEVER stored here.
 */
@Singleton
class DataStoreServerConfigRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) : ServerConfigRepository {

    override val serverBaseUrl: Flow<String?> = context.serverConfigDataStore.data.map { prefs ->
        prefs[KEY_SERVER_BASE_URL]
    }

    override suspend fun getServerBaseUrl(): String? = serverBaseUrl.first()

    override suspend fun saveServerBaseUrl(baseUrl: ServerBaseUrl) {
        context.serverConfigDataStore.edit { prefs ->
            prefs[KEY_SERVER_BASE_URL] = baseUrl.normalizedUrl
        }
    }

    override suspend fun clearServerBaseUrl() {
        context.serverConfigDataStore.edit { prefs ->
            prefs.remove(KEY_SERVER_BASE_URL)
        }
    }

    private companion object {
        val KEY_SERVER_BASE_URL = stringPreferencesKey("server_base_url")
    }
}
