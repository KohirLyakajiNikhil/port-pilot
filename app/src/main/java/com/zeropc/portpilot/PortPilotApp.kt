package com.zeropc.portpilot

import android.app.Application
import com.zeropc.portpilot.data.AppPrefs
import com.zeropc.portpilot.data.CryptoBox
import com.zeropc.portpilot.data.HostStore
import com.zeropc.portpilot.ssh.KnownHosts
import com.zeropc.portpilot.ssh.SshManager
import com.zeropc.portpilot.ssh.TunnelManager
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security

class AppContainer(app: Application) {
    val prefs = AppPrefs(app)
    val crypto = CryptoBox()
    val hostStore = HostStore(app, crypto)
    val knownHosts = KnownHosts(app)
    val tunnelManager = TunnelManager(app)
    val sshManager = SshManager(app, hostStore, knownHosts, tunnelManager)
}

class PortPilotApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // BouncyCastle supplies Ed25519/Ed448 support for JSch on Android.
        try {
            if (Security.getProvider("BC") == null) {
                Security.addProvider(BouncyCastleProvider())
            }
        } catch (_: Throwable) {
        }
        container = AppContainer(this)
    }
}
