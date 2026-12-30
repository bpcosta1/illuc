package app.illuc.android.data.auth

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.content.edit
import app.illuc.android.data.model.MapAppearance
import app.illuc.android.data.model.ActiveSession
import app.illuc.android.data.model.InstanceRole
import app.illuc.android.data.model.TemperatureUnitPreference
import app.illuc.android.data.model.ThemePreference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface SecretBox {
    fun encrypt(plaintext: String): String
    fun decrypt(ciphertext: String): String?
}

class AndroidKeystoreSecretBox(
    private val keyAlias: String = "illuc_session_master_key_v1",
) : SecretBox {

    override fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + encrypted.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)
        return Base64.getEncoder().encodeToString(combined)
    }

    override fun decrypt(ciphertext: String): String? = try {
        val combined = Base64.getDecoder().decode(ciphertext)
        if (combined.size < 2) return null
        val ivLength = combined[0].toInt() and 0xFF
        if (ivLength <= 0 || combined.size <= 1 + ivLength) return null
        val iv = combined.copyOfRange(1, 1 + ivLength)
        val encrypted = combined.copyOfRange(1 + ivLength, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        String(cipher.doFinal(encrypted), Charsets.UTF_8)
    } catch (_: Exception) {
        null
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}

interface SessionStore {
    val activeSession: StateFlow<ActiveSession?>
    val themePreference: StateFlow<ThemePreference>
    val temperatureUnitPreference: StateFlow<TemperatureUnitPreference>
    val mapAppearance: StateFlow<MapAppearance>
    val reduceTransparency: StateFlow<Boolean>
    val autoRoutingEnabled: StateFlow<Boolean>
    val lastServerUrl: StateFlow<String>

    fun loadPlanningDraft(key: String): String? = null
    fun savePlanningDraft(key: String, payload: String?) = Unit

    fun saveSession(session: ActiveSession)
    fun clearSession()
    fun setThemePreference(preference: ThemePreference)
    fun setTemperatureUnitPreference(preference: TemperatureUnitPreference)
    fun setMapAppearance(appearance: MapAppearance)
    fun setReduceTransparency(enabled: Boolean)
    fun setAutoRoutingEnabled(enabled: Boolean)
    fun setLastServerUrl(url: String)
}

@Serializable
private data class StoredSessionPayload(
    val serverUrl: String,
    val sessionId: String,
    val token: String,
    val deviceName: String? = null,
    val createdAt: String,
    val expiresAt: String,
    val namespaceKey: String,
    val userId: String = "",
    val username: String = "",
    val displayName: String = "",
    val userRole: String = "user",
)

class SecureSessionStore(
    private val prefs: SharedPreferences,
    private val secretBox: SecretBox,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SessionStore {

    private val _activeSession = MutableStateFlow(loadStoredSession())
    override val activeSession: StateFlow<ActiveSession?> = _activeSession.asStateFlow()

    private val _themePreference = MutableStateFlow(
        ThemePreference.fromStorage(prefs.getString(KEY_THEME, null)),
    )
    override val themePreference: StateFlow<ThemePreference> = _themePreference.asStateFlow()

    private val _temperatureUnitPreference = MutableStateFlow(
        TemperatureUnitPreference.fromStorage(prefs.getString(KEY_TEMPERATURE_UNIT, null)),
    )
    override val temperatureUnitPreference: StateFlow<TemperatureUnitPreference> =
        _temperatureUnitPreference.asStateFlow()

    private val _mapAppearance = MutableStateFlow(
        prefs.getString("map_appearance", null)?.let { stored ->
            runCatching { json.decodeFromString<MapAppearance>(stored) }.getOrNull()
        } ?: MapAppearance(),
    )
    override val mapAppearance: StateFlow<MapAppearance> = _mapAppearance.asStateFlow()

    private val _reduceTransparency = MutableStateFlow(
        prefs.getBoolean(KEY_REDUCE_TRANSPARENCY, false),
    )
    override val reduceTransparency: StateFlow<Boolean> = _reduceTransparency.asStateFlow()

    private val _autoRoutingEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_AUTO_ROUTING, true),
    )
    override val autoRoutingEnabled: StateFlow<Boolean> = _autoRoutingEnabled.asStateFlow()

    private val _lastServerUrl = MutableStateFlow(
        prefs.getString(KEY_LAST_SERVER_URL, "") ?: "",
    )
    override val lastServerUrl: StateFlow<String> = _lastServerUrl.asStateFlow()

    private fun planningDraftKey(key: String): String? =
        activeSession.value?.let { "planning_draft.${it.namespaceKey}.$key" }

    override fun loadPlanningDraft(key: String): String? {
        val storageKey = planningDraftKey(key) ?: return null
        return runCatching { prefs.getString(storageKey, null)?.let(secretBox::decrypt) }.getOrNull()
    }

    override fun savePlanningDraft(key: String, payload: String?) {
        val storageKey = planningDraftKey(key) ?: return
        val encrypted = if (payload == null) null else runCatching { secretBox.encrypt(payload) }.getOrNull() ?: return
        prefs.edit {
            if (encrypted == null) remove(storageKey) else putString(storageKey, encrypted)
        }
    }

    override fun saveSession(session: ActiveSession) {
        val payload = StoredSessionPayload(
            serverUrl = session.serverUrl,
            sessionId = session.sessionId,
            token = session.token,
            deviceName = session.deviceName,
            createdAt = session.createdAt,
            expiresAt = session.expiresAt,
            namespaceKey = session.namespaceKey,
            userId = session.userId,
            username = session.username,
            displayName = session.displayName,
            userRole = session.userRole.apiValue,
        )
        val encoded = json.encodeToString(StoredSessionPayload.serializer(), payload)
        val encrypted = secretBox.encrypt(encoded)
        prefs.edit {
            putString(KEY_SESSION_CIPHERTEXT, encrypted)
            putString(KEY_LAST_SERVER_URL, session.serverUrl)
        }
        _activeSession.value = session
        _lastServerUrl.value = session.serverUrl
    }

    override fun clearSession() {
        prefs.edit {
            remove(KEY_SESSION_CIPHERTEXT)
            prefs.all.keys.filter { it.startsWith("planning_draft.") }.forEach { remove(it) }
        }
        _activeSession.value = null
    }

    override fun setThemePreference(preference: ThemePreference) {
        prefs.edit { putString(KEY_THEME, preference.storageValue) }
        _themePreference.value = preference
    }

    override fun setTemperatureUnitPreference(preference: TemperatureUnitPreference) {
        prefs.edit { putString(KEY_TEMPERATURE_UNIT, preference.storageValue) }
        _temperatureUnitPreference.value = preference
    }

    override fun setMapAppearance(appearance: MapAppearance) {
        prefs.edit { putString("map_appearance", json.encodeToString(MapAppearance.serializer(), appearance)) }
        _mapAppearance.value = appearance
    }

    override fun setReduceTransparency(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_REDUCE_TRANSPARENCY, enabled) }
        _reduceTransparency.value = enabled
    }

    override fun setAutoRoutingEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_AUTO_ROUTING, enabled) }
        _autoRoutingEnabled.value = enabled
    }

    override fun setLastServerUrl(url: String) {
        prefs.edit { putString(KEY_LAST_SERVER_URL, url) }
        _lastServerUrl.value = url
    }

    private fun loadStoredSession(): ActiveSession? {
        val encrypted = prefs.getString(KEY_SESSION_CIPHERTEXT, null) ?: return null
        val decrypted = secretBox.decrypt(encrypted) ?: run {
            prefs.edit { remove(KEY_SESSION_CIPHERTEXT) }
            return null
        }
        return try {
            val payload = json.decodeFromString(StoredSessionPayload.serializer(), decrypted)
            ActiveSession(
                serverUrl = payload.serverUrl,
                sessionId = payload.sessionId,
                token = payload.token,
                deviceName = payload.deviceName,
                createdAt = payload.createdAt,
                expiresAt = payload.expiresAt,
                namespaceKey = payload.namespaceKey,
                userId = payload.userId,
                username = payload.username,
                displayName = payload.displayName,
                userRole = InstanceRole.fromApi(payload.userRole),
            )
        } catch (_: Exception) {
            prefs.edit { remove(KEY_SESSION_CIPHERTEXT) }
            null
        }
    }

    companion object {
        private const val PREFS_NAME = "illuc_secure_session_prefs"
        private const val KEY_SESSION_CIPHERTEXT = "session_ciphertext_v1"
        private const val KEY_THEME = "theme_preference"
        private const val KEY_TEMPERATURE_UNIT = "temperature_unit_preference"
        private const val KEY_REDUCE_TRANSPARENCY = "reduce_transparency"
        private const val KEY_AUTO_ROUTING = "auto_routing_enabled"
        private const val KEY_LAST_SERVER_URL = "last_server_url"

        fun create(context: Context): SecureSessionStore {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return SecureSessionStore(prefs = prefs, secretBox = AndroidKeystoreSecretBox())
        }

        fun computeNamespaceKey(
            normalizedServerUrl: String,
            sessionId: String,
            userId: String = "",
        ): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val bytes = digest.digest("$normalizedServerUrl\n$userId\n$sessionId".toByteArray(Charsets.UTF_8))
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}
