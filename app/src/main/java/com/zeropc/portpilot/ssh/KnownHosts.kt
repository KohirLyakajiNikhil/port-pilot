package com.zeropc.portpilot.ssh

import android.content.Context
import android.util.Base64
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.UserInfo
import java.security.MessageDigest

/**
 * Trust-on-first-use host key verification.
 *
 * The first time a server is contacted its SHA-256 key fingerprint is saved.
 * Every later connection must present the same key, otherwise JSch aborts the
 * handshake (protecting against man-in-the-middle attacks). Users can wipe the
 * saved fingerprints in Settings after verifying a server key change.
 */
class KnownHosts(context: Context) : HostKeyRepository {
    private val prefs = context.getSharedPreferences("portpilot_known_hosts", Context.MODE_PRIVATE)

    @Synchronized
    override fun check(host: String?, key: ByteArray?): Int {
        if (host == null || key == null) return HostKeyRepository.NOT_INCLUDED
        val fp = fingerprint(key)
        val stored = prefs.getString(host, null)
        if (stored == null) {
            prefs.edit().putString(host, fp).apply()
            return HostKeyRepository.OK
        }
        return if (stored == fp) HostKeyRepository.OK else HostKeyRepository.CHANGED
    }

    @Synchronized
    override fun add(hostkey: HostKey?, ui: UserInfo?) {
        if (hostkey == null) return
        try {
            val blob = Base64.decode(hostkey.key, Base64.NO_WRAP)
            prefs.edit().putString(hostkey.host, fingerprint(blob)).apply()
        } catch (_: Exception) {
        }
    }

    @Synchronized
    override fun remove(host: String?, type: String?) {
        if (host == null) return
        prefs.edit().remove(host).apply()
    }

    @Synchronized
    override fun remove(host: String?, type: String?, key: ByteArray?) {
        if (host == null) return
        prefs.edit().remove(host).apply()
    }

    override fun getKnownHostsRepositoryID(): String = "portpilot"

    override fun getHostKey(): Array<HostKey> = emptyArray()

    override fun getHostKey(host: String?, type: String?): Array<HostKey>? = null

    fun count(): Int = prefs.all.size

    fun forgetAll() {
        prefs.edit().clear().apply()
    }

    companion object {
        fun fingerprint(key: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(key)
            val b64 = Base64.encodeToString(digest, Base64.NO_WRAP or Base64.NO_PADDING)
            return "SHA256:$b64"
        }
    }
}
