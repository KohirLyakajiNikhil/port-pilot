package com.portpilot.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private val Context.sshKeysDataStore: DataStore<Preferences> by preferencesDataStore(name = "ssh_keys_datastore")

/**
 * A user-generated SSH identity key pair. `privateKey` and `passphrase` exist
 * in memory only; at rest they are encrypted with [CredentialCipher]
 * (Android Keystore AES-256-GCM), the same protection as connection secrets.
 */
data class SshKeyRecord(
    val id: String,
    val name: String,
    val algorithm: String,
    val publicKey: String,
    val fingerprint: String,
    val privateKey: String,
    val passphrase: String,
    val encrypted: Boolean,
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * On-device storage for generated SSH keys, backed by DataStore. Private key
 * material never leaves the app sandbox unencrypted.
 */
object SshKeyRepository {

    private lateinit var appContext: Context
    private val mutex = Mutex()
    private val SSH_KEYS_KEY = stringPreferencesKey("ssh_keys_json")

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    private fun requireContext(): Context {
        check(::appContext.isInitialized) { "SshKeyRepository not initialized." }
        return appContext
    }

    suspend fun listAll(): List<SshKeyRecord> = withContext(Dispatchers.IO) {
        mutex.withLock { readAll().sortedBy { it.name.lowercase() } }
    }

    suspend fun findById(id: String): SshKeyRecord? = withContext(Dispatchers.IO) {
        mutex.withLock { readAll().firstOrNull { it.id == id } }
    }

    suspend fun save(record: SshKeyRecord) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val all = readAll().filter { it.id != record.id } + record
            writeAll(all)
        }
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            writeAll(readAll().filter { it.id != id })
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        mutex.withLock {
            requireContext().sshKeysDataStore.edit { prefs -> prefs.remove(SSH_KEYS_KEY) }
        }
    }

    private suspend fun readAll(): List<SshKeyRecord> {
        val raw = requireContext().sshKeysDataStore.data.first()[SSH_KEYS_KEY] ?: return emptyList()
        val result = mutableListOf<SshKeyRecord>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i) ?: continue
                val record = fromJson(obj) ?: continue
                result.add(record)
            }
        } catch (_: Exception) {
            // Corrupt store behaves as empty; users can regenerate keys.
        }
        return result
    }

    private suspend fun writeAll(records: List<SshKeyRecord>) {
        val array = JSONArray()
        records.forEach { array.put(toJson(it)) }
        requireContext().sshKeysDataStore.edit { prefs ->
            prefs[SSH_KEYS_KEY] = array.toString()
        }
    }

    private fun toJson(record: SshKeyRecord): JSONObject {
        return JSONObject().apply {
            put("id", record.id)
            put("name", record.name)
            put("algorithm", record.algorithm)
            put("publicKey", record.publicKey)
            put("fingerprint", record.fingerprint)
            // Secrets are Keystore-encrypted before they touch disk.
            put("privateKey", CredentialCipher.encrypt(record.privateKey) ?: "")
            put("passphrase", CredentialCipher.encrypt(record.passphrase) ?: "")
            put("encrypted", record.encrypted)
            put("createdAt", record.createdAt)
        }
    }

    private fun fromJson(obj: JSONObject): SshKeyRecord? {
        val id = obj.optString("id")
        val name = obj.optString("name")
        val publicKey = obj.optString("publicKey")
        if (id.isBlank() || name.isBlank() || publicKey.isBlank()) return null
        return SshKeyRecord(
            id = id,
            name = name,
            algorithm = obj.optString("algorithm", "Ed25519"),
            publicKey = publicKey,
            fingerprint = obj.optString("fingerprint"),
            // Keystore loss (device migration, backup restore) yields "" — the
            // key becomes unusable and must be regenerated, but the store never
            // crashes.
            privateKey = CredentialCipher.decrypt(obj.optString("privateKey").ifBlank { null }) ?: "",
            passphrase = CredentialCipher.decrypt(obj.optString("passphrase").ifBlank { null }) ?: "",
            encrypted = obj.optBoolean("encrypted", false),
            createdAt = obj.optLong("createdAt", 0L)
        )
    }
}
