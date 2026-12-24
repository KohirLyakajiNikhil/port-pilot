package com.zeropc.portpilot.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small AES-256-GCM vault backed by the Android Keystore. Passwords, private
 * keys and passphrases are encrypted before being written to SharedPreferences.
 */
class CryptoBox {
    private val alias = "portpilot.vault.v1"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (ks.containsAlias(alias)) {
            val entry = ks.getEntry(alias, null)
            if (entry is KeyStore.SecretKeyEntry) return entry.secretKey
        }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    @Synchronized
    fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            "v1:" + Base64.encodeToString(cipher.iv + ct, Base64.NO_WRAP)
        } catch (e: Exception) {
            ""
        }
    }

    @Synchronized
    fun decrypt(value: String): String {
        if (value.isEmpty() || !value.startsWith("v1:")) return ""
        return try {
            val all = Base64.decode(value.removePrefix("v1:"), Base64.NO_WRAP)
            if (all.size <= 12) return ""
            val iv = all.copyOfRange(0, 12)
            val ct = all.copyOfRange(12, all.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (e: Exception) {
            ""
        }
    }
}

class HostStore(context: Context, private val crypto: CryptoBox) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("portpilot_hosts", Context.MODE_PRIVATE)

    fun load(): List<SshHost> {
        val raw = prefs.getString("hosts", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                SshHost(
                    id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                    name = o.optString("name"),
                    host = o.optString("host"),
                    port = o.optInt("port", 22),
                    username = o.optString("username"),
                    authType = if (o.optString("authType") == "KEY") AuthType.KEY else AuthType.PASSWORD,
                    password = crypto.decrypt(o.optString("password")),
                    privateKey = crypto.decrypt(o.optString("privateKey")),
                    passphrase = crypto.decrypt(o.optString("passphrase")),
                    keySource = o.optString("keySource"),
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(hosts: List<SshHost>) {
        val arr = JSONArray()
        hosts.forEach { h ->
            arr.put(
                JSONObject()
                    .put("id", h.id)
                    .put("name", h.name)
                    .put("host", h.host)
                    .put("port", h.port)
                    .put("username", h.username)
                    .put("authType", h.authType.name)
                    .put("password", crypto.encrypt(h.password))
                    .put("privateKey", crypto.encrypt(h.privateKey))
                    .put("passphrase", crypto.encrypt(h.passphrase))
                    .put("keySource", h.keySource)
            )
        }
        prefs.edit().putString("hosts", arr.toString()).apply()
    }
}

class TunnelStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("portpilot_tunnels", Context.MODE_PRIVATE)

    fun load(): List<TunnelRule> {
        val raw = prefs.getString("rules", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                TunnelRule(
                    id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                    hostId = o.optString("hostId"),
                    type = try {
                        TunnelType.valueOf(o.optString("type", "LOCAL"))
                    } catch (e: Exception) {
                        TunnelType.LOCAL
                    },
                    bindHost = o.optString("bindHost", "127.0.0.1"),
                    bindPort = o.optInt("bindPort", 8080),
                    targetHost = o.optString("targetHost", "127.0.0.1"),
                    targetPort = o.optInt("targetPort", 80),
                    autoStart = o.optBoolean("autoStart", false),
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(rules: List<TunnelRule>) {
        val arr = JSONArray()
        rules.forEach { r ->
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("hostId", r.hostId)
                    .put("type", r.type.name)
                    .put("bindHost", r.bindHost)
                    .put("bindPort", r.bindPort)
                    .put("targetHost", r.targetHost)
                    .put("targetPort", r.targetPort)
                    .put("autoStart", r.autoStart)
            )
        }
        prefs.edit().putString("rules", arr.toString()).apply()
    }
}

class AppPrefs(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("portpilot_prefs", Context.MODE_PRIVATE)

    var themeMode: ThemeMode
        get() = try {
            ThemeMode.valueOf(prefs.getString("theme", ThemeMode.SYSTEM.name) ?: "SYSTEM")
        } catch (e: Exception) {
            ThemeMode.SYSTEM
        }
        set(value) = prefs.edit().putString("theme", value.name).apply()

    var terminalFontSp: Float
        get() = prefs.getFloat("terminal_font", 13f).coerceIn(10f, 20f)
        set(value) = prefs.edit().putFloat("terminal_font", value.coerceIn(10f, 20f)).apply()

    var keepScreenOn: Boolean
        get() = prefs.getBoolean("keep_screen_on", false)
        set(value) = prefs.edit().putBoolean("keep_screen_on", value).apply()

    var notificationAsked: Boolean
        get() = prefs.getBoolean("notification_asked", false)
        set(value) = prefs.edit().putBoolean("notification_asked", value).apply()
}
