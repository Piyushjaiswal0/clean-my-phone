package com.cleanphone.debloat

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import kotlinx.coroutines.Dispatchers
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
            if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
                Security.addProvider(BouncyCastleProvider())
            }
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
                .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                .build(kp.private)
            val certHolder = certBuilder.build(signer)
            val cert = JcaX509CertificateConverter()
                .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                .getCertificate(certHolder)

            keyFile.writeBytes(kp.private.encoded)
            certFile.writeBytes(cert.encoded)
            return CleanPhoneAdbManager(kp.private, cert)
        }
    }
}

class AdbClient(private val context: Context) {
    val manager: CleanPhoneAdbManager get() = CleanPhoneAdbManager.getInstance(context)
    private var nsdManager: NsdManager? = null
    private val listeners = mutableListOf<NsdManager.DiscoveryListener>()
    val discovered = CopyOnWriteArrayList<DiscoveredEndpoint>()

    val isConnected: Boolean
        get() = try { manager.isConnected } catch (_: Exception) { false }

    suspend fun pair(host: String, port: Int, pairingCode: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                val ok = manager.pair(host.trim(), port, pairingCode.trim())
                if (!ok) error("Pairing rejected. Check the 6-digit code and pairing port.")
                true
            }
        }

    suspend fun connect(host: String, port: Int): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                val ok = manager.connect(host.trim(), port)
                if (!ok) error("Could not connect to $host:$port.")
                true
            }
        }

    suspend fun autoConnectLocal(timeoutMs: Long = 6000): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                val ok = manager.autoConnect(context, timeoutMs)
                if (!ok) error("No paired Wireless Debugging service found. Enable Wireless Debugging and pair first.")
                true
            }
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
