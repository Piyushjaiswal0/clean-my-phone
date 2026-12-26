package com.cleanphone.debloat

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Security
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

class CleanPhoneAdbManager private constructor(
    private val privKey: PrivateKey,
    private val cert: Certificate
) : AbsAdbConnectionManager() {

    init {
        setApi(Build.VERSION.SDK_INT)
        setTimeout(15, TimeUnit.SECONDS)
        setThrowOnUnauthorised(false)
    }

    override fun getPrivateKey(): PrivateKey = privKey
    override fun getCertificate(): Certificate = cert
    override fun getDeviceName(): String = "CleanPhone"
    fun certEncoded(): ByteArray = cert.encoded

    companion object {
        private const val KEY_FILE = "adb_priv.pk8"
        private const val CERT_FILE = "adb_cert.der"

        @Volatile
        private var instance: CleanPhoneAdbManager? = null

        fun getInstance(context: Context): CleanPhoneAdbManager {
            return instance ?: synchronized(this) {
                instance ?: create(context.applicationContext).also { instance = it }
            }
        }

        fun resetInstance(context: Context): CleanPhoneAdbManager {
            return synchronized(this) {
                try { instance?.disconnect() } catch (_: Exception) {}
                val app = context.applicationContext
                File(app.filesDir, KEY_FILE).delete()
                File(app.filesDir, CERT_FILE).delete()
                instance = null
                create(app).also { instance = it }
            }
        }

        private fun create(context: Context): CleanPhoneAdbManager {
            val bcProvider = BouncyCastleProvider()
            val keyFile = File(context.filesDir, KEY_FILE)
            val certFile = File(context.filesDir, CERT_FILE)

            if (keyFile.exists() && certFile.exists()) {
                try {
                    val kf = KeyFactory.getInstance("RSA")
                    val pk = kf.generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
                    val cf = CertificateFactory.getInstance("X.509")
                    val c = cf.generateCertificate(certFile.inputStream())
                    return CleanPhoneAdbManager(pk, c)
                } catch (_: Exception) {
                    // regenerate if corrupted
                }
            }

            val kpg = KeyPairGenerator.getInstance("RSA")
            kpg.initialize(2048)
            val kp = kpg.generateKeyPair()

            val now = System.currentTimeMillis()
            val notBefore = Date(now - 24L * 60 * 60 * 1000)
            val notAfter = Date(now + 10L * 365 * 24 * 60 * 60 * 1000)
            val subject = X500Name("CN=CleanPhone")
            val serial = BigInteger.valueOf(now)
            val certBuilder = JcaX509v3CertificateBuilder(
                subject, serial, notBefore, notAfter, subject, kp.public
            )
            val signer = JcaContentSignerBuilder("SHA256withRSA")
                .setProvider(bcProvider)
                .build(kp.private)
            val certHolder = certBuilder.build(signer)
            val cert = JcaX509CertificateConverter()
                .setProvider(bcProvider)
                .getCertificate(certHolder)

            keyFile.writeBytes(kp.private.encoded)
            certFile.writeBytes(cert.encoded)
            return CleanPhoneAdbManager(kp.private, cert)
        }
    }
}

class AdbDisconnectedException(message: String, cause: Throwable? = null) : Exception(message, cause)

class AdbClient(private val context: Context) {
    val manager: CleanPhoneAdbManager get() = CleanPhoneAdbManager.getInstance(context)
    private val usb = UsbAdbTransport(context)
    private var nsdManager: NsdManager? = null
    private val listeners = mutableListOf<NsdManager.DiscoveryListener>()
    private val connectMutex = Mutex()
    val discovered = CopyOnWriteArrayList<DiscoveredEndpoint>()

    @Volatile private var useUsb: Boolean = false
    @Volatile private var lastHost: String? = null
    @Volatile private var lastPort: Int? = null
    @Volatile private var lastWasLocalAuto: Boolean = false
    @Volatile var onConnectionChanged: ((Boolean) -> Unit)? = null

    val isConnected: Boolean
        get() = if (useUsb) usb.isConnected else try { manager.isConnected } catch (_: Exception) { false }

    fun findUsbDevices() = usb.findAdbDevices()

    suspend fun connectUsb(): Result<String> = withContext(Dispatchers.IO) {
        connectMutex.withLock {
            try { manager.disconnect() } catch (_: Exception) {}
            val res = usb.connect()
            res.onSuccess {
                useUsb = true
                lastHost = "usb"
                lastPort = null
                lastWasLocalAuto = false
                notifyConnected(true)
            }.onFailure {
                useUsb = false
                notifyConnected(false)
            }
            res
        }
    }

    fun getCertFingerprint(): String {
        return try {
            val certFile = File(context.filesDir, "adb_cert.der")
            val bytes = if (certFile.exists()) certFile.readBytes() else manager.certEncoded()
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            digest.joinToString(":") { "%02X".format(it) }
        } catch (_: Exception) {
            "Generated on first connect"
        }
    }

    suspend fun resetKey(): String = withContext(Dispatchers.IO) {
        clearEndpoint()
        usb.disconnect()
        CleanPhoneAdbManager.resetInstance(context)
        notifyConnected(false)
        getCertFingerprint()
    }

    fun clearEndpoint() {
        useUsb = false
        lastHost = null
        lastPort = null
        lastWasLocalAuto = false
    }

    fun rememberEndpoint(host: String, port: Int, isLocalAuto: Boolean = false) {
        useUsb = false
        lastHost = host.trim()
        lastPort = port
        lastWasLocalAuto = isLocalAuto
    }

    fun isConnectionLostError(t: Throwable): Boolean {
        var cur: Throwable? = t
        while (cur != null) {
            val msg = cur.message?.lowercase() ?: ""
            if (cur is AdbDisconnectedException ||
                msg.contains("connect() must be called first") ||
                msg.contains("broken pipe") ||
                msg.contains("socket closed") ||
                msg.contains("connection reset") ||
                msg.contains("connection refused") ||
                msg.contains("not connected") ||
                msg.contains("stream closed")
            ) return true
            cur = cur.cause
        }
        return false
    }

    private fun notifyConnected(connected: Boolean) {
        onConnectionChanged?.invoke(connected)
    }

    private fun formatError(t: Throwable): String {
        val base = "${t.javaClass.simpleName}: ${t.message ?: "unknown error"}"
        val cause = t.cause?.let { " (${it.javaClass.simpleName}: ${it.message})" } ?: ""
        return base + cause
    }

    private fun friendlyConnectError(t: Throwable, host: String?, port: Int?): String {
        val raw = buildString {
            var cur: Throwable? = t
            while (cur != null) {
                append(cur.javaClass.simpleName).append(' ').append(cur.message ?: "").append(' ')
                cur = cur.cause
            }
        }.lowercase()
        return when {
            raw.contains("econnrefused") || raw.contains("connection refused") ->
                "Could not reach ${host ?: "phone"}${if (port != null) ":$port" else ""}. Wireless debugging may have turned off or changed its port — open Connect to refresh."
            raw.contains("timeout") || raw.contains("timed out") ->
                "Connection timed out. Make sure both phones are on the same Wi-Fi and Wireless debugging is ON."
            raw.contains("ssl") || raw.contains("handshake") || raw.contains("certificate") || raw.contains("unauthor") ->
                "Pairing expired or was rejected. Tap Re-pair on the Connect screen."
            raw.contains("unknownhost") || raw.contains("noroutetohost") || raw.contains("network is unreachable") ->
                "Phone is not reachable on this Wi-Fi. Check the IP address and Wi-Fi connection."
            raw.contains("eof") || raw.contains("broken pipe") || raw.contains("connection reset") || raw.contains("socket closed") ->
                "ADB connection dropped. Tap Reconnect or toggle Wireless debugging off and on."
            else -> t.message?.takeIf { it.isNotBlank() } ?: "Could not connect over ADB. Check Wireless debugging and try again."
        }
    }

    suspend fun pair(host: String, port: Int, pairingCode: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            try {
                val ok = manager.pair(host.trim(), port, pairingCode.trim())
                if (!ok) Result.failure(IllegalStateException("Pairing rejected. Check the 6-digit code and pairing port."))
                else Result.success(true)
            } catch (t: Throwable) {
                Result.failure(Exception(friendlyConnectError(t, host.trim(), port), t))
            }
        }

    suspend fun connect(host: String, port: Int): Result<Boolean> =
        withContext(Dispatchers.IO) {
            connectMutex.withLock {
                val h = host.trim()
                try { manager.disconnect() } catch (_: Exception) {}
                try {
                    manager.setApi(Build.VERSION.SDK_INT)
                    val ok = manager.connect(h, port)
                    if (ok) {
                        rememberEndpoint(h, port, isLocalAuto = false)
                        notifyConnected(true)
                        return@withLock Result.success(true)
                    }
                } catch (firstErr: Throwable) {
                    // Retry once with Android 11 (API 30) baseline for older target phones
                    try { manager.disconnect() } catch (_: Exception) {}
                    try {
                        manager.setApi(30)
                        val ok2 = manager.connect(h, port)
                        if (ok2) {
                            rememberEndpoint(h, port, isLocalAuto = false)
                            notifyConnected(true)
                            return@withLock Result.success(true)
                        }
                    } catch (_: Throwable) {
                        // fall through to report friendly error
                    } finally {
                        manager.setApi(Build.VERSION.SDK_INT)
                    }
                    notifyConnected(false)
                    return@withLock Result.failure(
                        Exception(friendlyConnectError(firstErr, h, port), firstErr)
                    )
                }
                notifyConnected(false)
                Result.failure(
                    Exception("Could not connect to $h:$port. Confirm pairing succeeded and Connect Port matches the main Wireless debugging screen.")
                )
            }
        }

    suspend fun autoConnectLocal(timeoutMs: Long = 6000): Result<Boolean> =
        withContext(Dispatchers.IO) {
            connectMutex.withLock {
                try {
                    try { manager.disconnect() } catch (_: Exception) {}
                    val ok = manager.autoConnect(context, timeoutMs)
                    if (!ok) {
                        notifyConnected(false)
                        Result.failure(IllegalStateException("No active Wireless Debugging service found. Turn on Wireless debugging and tap Connect."))
                    } else {
                        lastWasLocalAuto = true
                        lastHost = "127.0.0.1"
                        notifyConnected(true)
                        Result.success(true)
                    }
                } catch (t: Throwable) {
                    notifyConnected(false)
                    Result.failure(Exception(friendlyConnectError(t, "127.0.0.1", null), t))
                }
            }
        }

    /** Reconnects automatically if the socket dropped while app was in background. */
    suspend fun ensureConnected(forceReconnect: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        if (!forceReconnect && isConnected) return@withContext true
        if (useUsb) {
            val ok = connectUsb().isSuccess && usb.isConnected
            notifyConnected(ok)
            return@withContext ok
        }
        val h = lastHost
        val p = lastPort
        val res = when {
            lastWasLocalAuto -> autoConnectLocal(5000)
            !h.isNullOrBlank() && p != null -> connect(h, p)
            else -> Result.failure(IllegalStateException("No saved endpoint"))
        }
        val ok = res.isSuccess && isConnected
        notifyConnected(ok)
        ok
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        try { manager.disconnect() } catch (_: Exception) {}
        usb.disconnect()
        useUsb = false
        notifyConnected(false)
    }

    suspend fun shell(command: String, timeoutMs: Long = 12_000L, allowReconnect: Boolean = true): String =
        withContext(Dispatchers.IO) {
            if (useUsb) {
                if (!usb.isConnected) {
                    if (!allowReconnect || !connectUsb().isSuccess) {
                        notifyConnected(false)
                        throw AdbDisconnectedException("USB ADB disconnected. Reconnect the cable.")
                    }
                }
                return@withContext try {
                    usb.shell(command, timeoutMs)
                } catch (t: Throwable) {
                    if (isConnectionLostError(t)) notifyConnected(false)
                    throw t
                }
            }
            if (!isConnected) {
                if (!allowReconnect || !ensureConnected(forceReconnect = true)) {
                    notifyConnected(false)
                    throw AdbDisconnectedException("ADB disconnected. Tap Reconnect or go to Connect tab.")
                }
            }
            try {
                runShellOnce(command, timeoutMs)
            } catch (t: Throwable) {
                if (allowReconnect && isConnectionLostError(t) && ensureConnected(forceReconnect = true)) {
                    return@withContext runShellOnce(command, timeoutMs)
                }
                if (isConnectionLostError(t)) {
                    notifyConnected(false)
                    throw AdbDisconnectedException("ADB connection lost while running command. Tap Reconnect and retry.", t)
                }
                throw t
            }
        }

    private fun runShellOnce(command: String, timeoutMs: Long): String {
        val stream = manager.openStream("shell:$command")
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        val watchdog = Thread {
            try {
                Thread.sleep(timeoutMs)
                if (!done.get()) {
                    try { stream.close() } catch (_: Exception) {}
                }
            } catch (_: InterruptedException) {}
        }.apply { isDaemon = true; start() }

        try {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (!stream.isClosed) {
                val read = try {
                    stream.read(buf, 0, buf.size)
                } catch (_: Exception) {
                    -1
                }
                if (read <= 0) break
                out.write(buf, 0, read)
            }
            return out.toString(StandardCharsets.UTF_8.name())
                .replace("\r\n", "\n")
                .lines()
                .filterNot {
                    it.startsWith("* daemon not running") || it.startsWith("* daemon started successfully")
                }
                .joinToString("\n")
                .trim()
        } finally {
            done.set(true)
            watchdog.interrupt()
            try { stream.close() } catch (_: Exception) {}
        }
    }

    suspend fun reboot(): Result<Unit> = withContext(Dispatchers.IO) {
        if (useUsb) {
            val res = usb.reboot()
            notifyConnected(false)
            return@withContext res
        }
        runCatching {
            if (!isConnected && !ensureConnected(forceReconnect = true)) {
                throw AdbDisconnectedException("ADB disconnected. Connect first to reboot.")
            }
            try {
                manager.openStream("reboot:").use { /* send reboot command */ }
            } catch (_: Exception) {
                shell("reboot", allowReconnect = false)
            } finally {
                notifyConnected(false)
            }
            Unit
        }
    }

    fun startDiscovery(onUpdate: (List<DiscoveredEndpoint>) -> Unit) {
        stopDiscovery()
        val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        nsdManager = nsd
        discovered.clear()

        listOf("_adb-tls-connect._tcp", "_adb-tls-pairing._tcp").forEach { serviceType ->
            val listener = object : NsdManager.DiscoveryListener {
                override fun onStartDiscoveryFailed(type: String?, errorCode: Int) {}
                override fun onStopDiscoveryFailed(type: String?, errorCode: Int) {}
                override fun onDiscoveryStarted(type: String?) {}
                override fun onDiscoveryStopped(type: String?) {}
                override fun onServiceLost(info: NsdServiceInfo?) {
                    val name = info?.serviceName ?: return
                    discovered.removeAll { it.name == name && it.serviceType == serviceType }
                    onUpdate(discovered.toList())
                }

                override fun onServiceFound(info: NsdServiceInfo?) {
                    if (info == null) return
                    try {
                        @Suppress("DEPRECATION")
                        nsd.resolveService(info, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(si: NsdServiceInfo?, err: Int) {}
                            override fun onServiceResolved(si: NsdServiceInfo?) {
                                val h = si?.host?.hostAddress ?: return
                                val ep = DiscoveredEndpoint(
                                    name = si.serviceName ?: h,
                                    host = h,
                                    port = si.port,
                                    serviceType = serviceType
                                )
                                discovered.removeAll { it.host == ep.host && it.port == ep.port }
                                discovered.add(ep)
                                onUpdate(discovered.toList())
                            }
                        })
                    } catch (_: Exception) {}
                }
            }
            listeners.add(listener)
            try {
                nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
            } catch (_: Exception) {}
        }
    }

    fun stopDiscovery() {
        val nsd = nsdManager ?: return
        listeners.forEach {
            try { nsd.stopServiceDiscovery(it) } catch (_: Exception) {}
        }
        listeners.clear()
    }
}
