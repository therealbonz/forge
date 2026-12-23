package dev.forge.commandcenter.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.firstOrNull

private val Context.forgeSettingsDataStore by preferencesDataStore(name = "forge_connection_settings")

data class ConnectionSettings(
    val backendMode: BackendMode = BackendMode.DEMO,
    val backendUrl: String = "http://10.0.2.2:3000",
    val apiToken: String = "dev-client-token",
    val runner: ExecutionRunner = ExecutionRunner.VPS
)

interface ConnectionSettingsStore {
    suspend fun load(): ConnectionSettings?
    suspend fun save(settings: ConnectionSettings)
    suspend fun clear()
}

class NoOpConnectionSettingsStore : ConnectionSettingsStore {
    override suspend fun load(): ConnectionSettings? = null
    override suspend fun save(settings: ConnectionSettings) {}
    override suspend fun clear() {}
}

class DataStoreConnectionSettingsStore(
    private val context: Context
) : ConnectionSettingsStore {
    private object Keys {
        val BACKEND_MODE = stringPreferencesKey("backend_mode")
        val BACKEND_URL = stringPreferencesKey("backend_url")
        val ENCRYPTED_TOKEN = stringPreferencesKey("encrypted_api_token")
        val RUNNER = stringPreferencesKey("execution_runner")
    }

    override suspend fun load(): ConnectionSettings? {
        val prefs = context.forgeSettingsDataStore.data.firstOrNull() ?: return null
        val savedUrl = prefs[Keys.BACKEND_URL] ?: return null
        val mode = prefs[Keys.BACKEND_MODE]?.let { raw ->
            runCatching { BackendMode.valueOf(raw) }.getOrNull()
        } ?: BackendMode.DEMO
        val runner = prefs[Keys.RUNNER]?.let { raw ->
            runCatching { ExecutionRunner.valueOf(raw) }.getOrNull()
        } ?: ExecutionRunner.VPS
        val token = prefs[Keys.ENCRYPTED_TOKEN]?.let(SecretCipher::decrypt).orEmpty()
        return ConnectionSettings(
            backendMode = mode,
            backendUrl = savedUrl,
            apiToken = token,
            runner = runner
        )
    }

    override suspend fun save(settings: ConnectionSettings) {
        val encrypted = SecretCipher.encrypt(settings.apiToken)
        context.forgeSettingsDataStore.edit { prefs ->
            prefs[Keys.BACKEND_MODE] = settings.backendMode.name
            prefs[Keys.BACKEND_URL] = settings.backendUrl.trim()
            prefs[Keys.ENCRYPTED_TOKEN] = encrypted
            prefs[Keys.RUNNER] = settings.runner.name
        }
    }

    override suspend fun clear() {
        context.forgeSettingsDataStore.edit { it.clear() }
    }
}
