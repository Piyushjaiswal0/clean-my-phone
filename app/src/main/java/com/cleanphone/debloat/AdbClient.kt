package com.cleanphone.debloat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.SecureRandom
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

data class QrPairingSession(
    val serviceName: String,
    val password: String,
    val payload: String,
    val bitmap: Bitmap
)

class AdbClient(private val context: Context) {
    val manager: CleanPhoneAdbManager get() = CleanPhoneAdbManager.getInstance(context)
    private var nsdManager: NsdManager? = null
    private val listeners = mutableListOf<NsdManager.DiscoveryListener>()
    private val qrListeners = mutableListOf<NsdManager.DiscoveryListener>()
    val discovered = CopyOnWriteArrayList<DiscoveredEndpoint>()

    val isConnected: Boolean
        get() = try { manager.isConnected } catch (_: Exception) { false }

    private fun formatError(t: Throwable): String {
        val base = "${t.javaClass.simpleName}: ${t.message ?: "unknown error"}"
        val cause = t.cause?.let { " (${it.javaClass.simpleName}: ${it.message})" } ?: ""
        return base + cause
    }

    suspend fun pair(host: String, port: Int, pairingCode: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            try {
                val ok = manager.pair(host.trim(), port, pairingCode.trim())
                if (!ok) Result.failure(IllegalStateException("Pairing rejected. Check the 6-digit code and pairing port."))
                else Result.success(true)
            } catch (t: Throwable) {
                Result.failure(Exception(formatError(t), t))
            }
        }

    suspend fun connect(host: String, port: Int): Result<Boolean> =
        withContext(Dispatchers.IO) {
            val h = host.trim()
            try { manager.disconnect() } catch (_: Exception) {}
            try {
                manager.setApi(Build.VERSION.SDK_INT)
                val ok = manager.connect(h, port)
                if (ok) return@withContext Result.success(true)
            } catch (firstErr: Throwable) {
                // Retry once with Android 11 (API 30) baseline for older target phones
                try { manager.disconnect() } catch (_: Exception) {}
                try {
                    manager.setApi(30)
                    val ok2 = manager.connect(h, port)
                    if (ok2) return@withContext Result.success(true)
                } catch (_: Throwable) {
                    // fall through to report original error clearly
                } finally {
                    manager.setApi(Build.VERSION.SDK_INT)
                }
                return@withContext Result.failure(
                    Exception("${formatError(firstErr)} — check that Wireless debugging is ON and Connect Port matches the main screen (not the pairing popup).", firstErr)
                )
            }
            Result.failure(
                Exception("Connection returned false for $h:$port. Confirm pairing succeeded and Connect Port matches the main Wireless debugging screen.")
            )
        }

    suspend fun autoConnectLocal(timeoutMs: Long = 6000): Result<Boolean> =
        withContext(Dispatchers.IO) {
            try {
                try { manager.disconnect() } catch (_: Exception) {}
                val ok = manager.autoConnect(context, timeoutMs)
                if (!ok) Result.failure(IllegalStateException("No paired Wireless Debugging service found. Enable Wireless Debugging and pair first."))
                else Result.success(true)
            } catch (t: Throwable) {
                Result.failure(Exception(formatError(t), t))
            }
        }

    fun createQrPairingSession(): QrPairingSession {
        val rng = SecureRandom()
        val chars = "abcdefghjkmnpqrstuvwxyz23456789"
        val svc = "studio-" + (1..6).map { chars[rng.nextInt(chars.length)] }.joinToString("")
        val pwd = (1..8).map { rng.nextInt(10) }.joinToString("")
        val payload = "WIFI:T:ADB;S:$svc;P:$pwd;;"
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 512, 512)
        val bmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        for (x in 0 until 512) {
            for (y in 0 until 512) {
                bmp.setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
            }
        }
        return QrPairingSession(svc, pwd, payload, bmp)
    }

    fun startQrPairingListener(
        session: QrPairingSession,
        onStatus: (String) -> Unit,
        onPairedAndReady: (String, Int?) -> Unit,
        onError: (String) -> Unit
    ) {
        stopQrPairingListener()
        val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: run {
            onError("mDNS discovery unavailable on this phone.")
            return
        }
        nsdManager = nsd
        var pairedHost: String? = null
        var handledPair = false
        var handledConnect = false

        val pairListener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(type: String?, err: Int) { onError("QR pairing discovery failed ($err)") }
            override fun onStopDiscoveryFailed(type: String?, err: Int) {}
            override fun onDiscoveryStarted(type: String?) { onStatus("Waiting for target phone to scan QR…") }
            override fun onDiscoveryStopped(type: String?) {}
            override fun onServiceLost(info: NsdServiceInfo?) {}
            override fun onServiceFound(info: NsdServiceInfo?) {
                if (info == null || handledPair) return
                if (!info.serviceName.contains(session.serviceName, ignoreCase = true)) return
                @Suppress("DEPRECATION")
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(si: NsdServiceInfo?, err: Int) {}
                    override fun onServiceResolved(si: NsdServiceInfo?) {
                        if (handledPair) return
                        val host = si?.host?.hostAddress ?: return
                        val port = si.port
                        handledPair = true
                        onStatus("QR scanned! Pairing with $host:$port…")
                        Thread {
                            try {
                                val ok = manager.pair(host, port, session.password)
                                if (ok) {
                                    pairedHost = host
                                    onStatus("Paired with $host! Finding connect port…")
                                    // Give mDNS a brief moment; if connect listener already resolved it will trigger
                                    Thread.sleep(1200)
                                    if (!handledConnect) {
                                        val match = discovered.firstOrNull {
                                            it.host == host && it.serviceType.contains("connect")
                                        }
                                        if (match != null) {
                                            handledConnect = true
                                            onPairedAndReady(host, match.port)
                                        } else {
                                            onPairedAndReady(host, null)
                                        }
                                    }
                                } else {
                                    onError("QR pairing rejected by $host:$port")
                                }
                            } catch (t: Throwable) {
                                onError(formatError(t))
                            }
                        }.start()
                    }
                })
            }
        }

        val connectListener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(type: String?, err: Int) {}
            override fun onStopDiscoveryFailed(type: String?, err: Int) {}
            override fun onDiscoveryStarted(type: String?) {}
            override fun onDiscoveryStopped(type: String?) {}
            override fun onServiceLost(info: NsdServiceInfo?) {}
            override fun onServiceFound(info: NsdServiceInfo?) {
                if (info == null || handledConnect) return
                @Suppress("DEPRECATION")
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(si: NsdServiceInfo?, err: Int) {}
                    override fun onServiceResolved(si: NsdServiceInfo?) {
                        val host = si?.host?.hostAddress ?: return
                        val ep = DiscoveredEndpoint(si.serviceName ?: host, host, si.port, "_adb-tls-connect._tcp")
                        discovered.removeAll { it.host == ep.host && it.port == ep.port }
                        discovered.add(ep)
                        val target = pairedHost
                        if (target != null && host == target && !handledConnect) {
                            handledConnect = true
                            onPairedAndReady(host, si.port)
                        }
                    }
                })
            }
        }

        qrListeners.add(pairListener)
        qrListeners.add(connectListener)
        try {
            nsd.discoverServices("_adb-tls-pairing._tcp", NsdManager.PROTOCOL_DNS_SD, pairListener)
            nsd.discoverServices("_adb-tls-connect._tcp", NsdManager.PROTOCOL_DNS_SD, connectListener)
        } catch (t: Throwable) {
            onError(formatError(t))
        }
    }

    fun stopQrPairingListener() {
        val nsd = nsdManager ?: return
        qrListeners.forEach {
            try { nsd.stopServiceDiscovery(it) } catch (_: Exception) {}
        }
        qrListeners.clear()
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        try { manager.disconnect() } catch (_: Exception) {}
    }

    suspend fun shell(command: String): String = withContext(Dispatchers.IO) {
        manager.openStream("shell:$command").use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val read = try {
                    stream.read(buf, 0, buf.size)
                } catch (_: Exception) {
                    -1
                }
                if (read <= 0) break
                out.write(buf, 0, read)
            }
            out.toString(StandardCharsets.UTF_8.name())
                .replace("\r\n", "\n")
                .lines()
                .filterNot {
                    it.startsWith("* daemon not running") || it.startsWith("* daemon started successfully")
                }
                .joinToString("\n")
                .trim()
        }
    }

    suspend fun reboot(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            try {
                manager.openStream("reboot:").use { /* send reboot command */ }
            } catch (_: Exception) {
                // fallback
                shell("reboot")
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
