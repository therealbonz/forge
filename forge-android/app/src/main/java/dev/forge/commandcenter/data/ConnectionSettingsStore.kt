package dev.forge.commandcenter.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.firstOrNull

private val Context.forgeSettingsDataStore by preferencesDataStore(name = "forge_connection_settings")

data class ConnectionSettings(
    val backendMode: BackendMode = BackendMode.DEMO,
    val backendUrl: String = "http://10.0.2.2:3000",
    val apiToken: String = "dev-client-token",
    val runner: ExecutionRunner = ExecutionRunner.VPS,
    val ftpConfig: FtpConfig = FtpConfig()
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
        val FTP_HOST = stringPreferencesKey("ftp_host")
        val FTP_PORT = stringPreferencesKey("ftp_port")
        val FTP_USERNAME = stringPreferencesKey("ftp_username")
        val ENCRYPTED_FTP_PASSWORD = stringPreferencesKey("encrypted_ftp_password")
        val FTP_USE_TLS = booleanPreferencesKey("ftp_use_tls")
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
        val ftpPassword = prefs[Keys.ENCRYPTED_FTP_PASSWORD]?.let(SecretCipher::decrypt).orEmpty()
        return ConnectionSettings(
            backendMode = mode,
            backendUrl = savedUrl,
            apiToken = token,
            runner = runner,
            ftpConfig = FtpConfig(
                host = prefs[Keys.FTP_HOST].orEmpty(),
                port = prefs[Keys.FTP_PORT] ?: "21",
                username = prefs[Keys.FTP_USERNAME].orEmpty(),
                password = ftpPassword,
                useTls = prefs[Keys.FTP_USE_TLS] ?: false
            )
        )
    }

    override suspend fun save(settings: ConnectionSettings) {
        val encryptedToken = SecretCipher.encrypt(settings.apiToken)
        val encryptedFtpPass = SecretCipher.encrypt(settings.ftpConfig.password)
        context.forgeSettingsDataStore.edit { prefs ->
            prefs[Keys.BACKEND_MODE] = settings.backendMode.name
            prefs[Keys.BACKEND_URL] = settings.backendUrl.trim()
            prefs[Keys.ENCRYPTED_TOKEN] = encryptedToken
            prefs[Keys.RUNNER] = settings.runner.name
            prefs[Keys.FTP_HOST] = settings.ftpConfig.host.trim()
            prefs[Keys.FTP_PORT] = settings.ftpConfig.port.trim().ifBlank { "21" }
            prefs[Keys.FTP_USERNAME] = settings.ftpConfig.username.trim()
            prefs[Keys.ENCRYPTED_FTP_PASSWORD] = encryptedFtpPass
            prefs[Keys.FTP_USE_TLS] = settings.ftpConfig.useTls
        }
    }

    override suspend fun clear() {
        context.forgeSettingsDataStore.edit { it.clear() }
    }
}
