package com.cleanphone.debloat

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import kotlin.coroutines.resume

/**
 * Lightweight ADB-over-USB Host transport using Android UsbManager.
 * Supports phone-to-phone debugging over a USB-C / OTG data cable.
 */
class UsbAdbTransport(private val context: Context) {

    companion object {
        private const val ACTION_USB_PERMISSION = "com.cleanphone.debloat.USB_PERMISSION"
        private const val ADB_CLASS = 0xFF
        private const val ADB_SUBCLASS = 0x42
        private const val ADB_PROTOCOL = 0x01

        private const val A_CNXN = 0x4e584e43
        private const val A_AUTH = 0x48545541
        private const val A_OPEN = 0x4e45504f
        private const val A_OKAY = 0x59414b4f
        private const val A_CLSE = 0x45534c43
        private const val A_WRTE = 0x45545257

        private const val ADB_VERSION = 0x01000000
        private const val MAX_PAYLOAD = 4096

        private const val AUTH_TOKEN = 1
        private const val AUTH_SIGNATURE = 2
        private const val AUTH_RSAPUBLICKEY = 3

        // ASN.1 DER prefix for SHA-1 DigestInfo required by adbd AUTH_SIGNATURE
        private val SHA1_DIGEST_INFO_PREFIX = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
            0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
        )
    }

    private data class AdbPacket(
        val command: Int,
        val arg0: Int,
        val arg1: Int,
        val payload: ByteArray
    )

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val ioMutex = Mutex()
    private val nextLocalId = AtomicInteger(1)

    @Volatile private var connection: UsbDeviceConnection? = null
    @Volatile private var usbInterface: UsbInterface? = null
    @Volatile private var epIn: UsbEndpoint? = null
    @Volatile private var epOut: UsbEndpoint? = null
    @Volatile var connectedDeviceName: String? = null
        private set

    val isConnected: Boolean
        get() = connection != null && epIn != null && epOut != null

    fun findAdbDevices(): List<UsbDevice> {
        return usbManager.deviceList.values.filter { findAdbInterface(it) != null }
    }

    private fun findAdbInterface(device: UsbDevice): Triple<UsbInterface, UsbEndpoint, UsbEndpoint>? {
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.interfaceClass == ADB_CLASS &&
                intf.interfaceSubclass == ADB_SUBCLASS &&
                intf.interfaceProtocol == ADB_PROTOCOL
            ) {
                var inEp: UsbEndpoint? = null
                var outEp: UsbEndpoint? = null
                for (j in 0 until intf.endpointCount) {
                    val ep = intf.getEndpoint(j)
                    if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                        if (ep.direction == UsbConstants.USB_DIR_IN) inEp = ep
                        else if (ep.direction == UsbConstants.USB_DIR_OUT) outEp = ep
                    }
                }
                if (inEp != null && outEp != null) {
                    return Triple(intf, inEp, outEp)
                }
            }
        }
        return null
    }

    private suspend fun requestPermission(device: UsbDevice): Boolean {
        if (usbManager.hasPermission(device)) return true
        return suspendCancellableCoroutine { cont ->
            val appCtx = context.applicationContext
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    if (intent?.action == ACTION_USB_PERMISSION) {
                        try { appCtx.unregisterReceiver(this) } catch (_: Exception) {}
                        val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                        if (cont.isActive) cont.resume(granted)
                    }
                }
            }
            val filter = IntentFilter(ACTION_USB_PERMISSION)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    // System UsbManager delivers permission result; RECEIVER_EXPORTED guarantees delivery on Android 13-15
                    appCtx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
                } else {
                    appCtx.registerReceiver(receiver, filter)
                }
                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                // Explicit intent required on Android 14+ (targetSdk 34/35) when combined with FLAG_MUTABLE
                val permIntent = Intent(ACTION_USB_PERMISSION).setPackage(appCtx.packageName)
                val pi = PendingIntent.getBroadcast(appCtx, 0, permIntent, flags)
                usbManager.requestPermission(device, pi)
            } catch (t: Throwable) {
                try { appCtx.unregisterReceiver(receiver) } catch (_: Exception) {}
                if (cont.isActive) cont.resume(false)
                return@suspendCancellableCoroutine
            }
            cont.invokeOnCancellation {
                try { appCtx.unregisterReceiver(receiver) } catch (_: Exception) {}
            }
        }
    }

    suspend fun connect(targetDevice: UsbDevice? = null): Result<String> = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            disconnectLocked()
            val device = try {
                targetDevice ?: findAdbDevices().firstOrNull()
            } catch (t: Throwable) {
                return@withLock Result.failure(Exception("USB scan failed: ${t.javaClass.simpleName}: ${t.message}", t))
            }
                ?: return@withLock Result.failure(
                    IllegalStateException("No USB debugging phone detected. Connect a data cable and turn on USB debugging on the other phone.")
                )
            val triple = findAdbInterface(device)
                ?: return@withLock Result.failure(
                    IllegalStateException("Connected USB device does not expose an ADB interface. Enable USB debugging on the target phone.")
                )

            val granted = try {
                requestPermission(device)
            } catch (t: Throwable) {
                return@withLock Result.failure(Exception("USB permission prompt failed: ${t.javaClass.simpleName}: ${t.message}", t))
            }
            if (!granted) {
                return@withLock Result.failure(
                    IllegalStateException("USB permission denied. Tap Allow on the USB prompt and retry.")
                )
            }

            val conn = usbManager.openDevice(device)
                ?: return@withLock Result.failure(IllegalStateException("Could not open USB device connection."))
            val (intf, inEp, outEp) = triple
            if (!conn.claimInterface(intf, true)) {
                conn.close()
                return@withLock Result.failure(IllegalStateException("Could not claim USB ADB interface."))
            }

            connection = conn
            usbInterface = intf
            epIn = inEp
            epOut = outEp

            try {
                val (privKey, pubKeyStruct) = loadOrEnsureKeys()
                // Handshake: send A_CNXN
                writePacket(A_CNXN, ADB_VERSION, MAX_PAYLOAD, "host::CleanPhone\u0000".toByteArray(StandardCharsets.UTF_8))

                var sentSignature = false
                var sentPubKey = false
                val deadline = System.currentTimeMillis() + 30_000L

                while (System.currentTimeMillis() < deadline) {
                    val pkt = readPacket(15_000)
                        ?: throw IllegalStateException("USB ADB handshake timed out. Check 'Allow USB debugging?' on the target phone.")
                    when (pkt.command) {
                        A_CNXN -> {
                            val banner = String(pkt.payload, StandardCharsets.UTF_8).trimEnd('\u0000')
                            val label = banner.substringAfter("ro.product.model=", "").substringBefore(";")
                                .ifBlank { device.productName ?: "USB phone" }
                            connectedDeviceName = label
                            return@withLock Result.success(label)
                        }
                        A_AUTH -> {
                            if (pkt.arg0 == AUTH_TOKEN) {
                                if (!sentSignature) {
                                    sentSignature = true
                                    val sig = signAdbToken(pkt.payload, privKey)
                                    writePacket(A_AUTH, AUTH_SIGNATURE, 0, sig)
                                } else if (!sentPubKey) {
                                    sentPubKey = true
                                    writePacket(A_AUTH, AUTH_RSAPUBLICKEY, 0, pubKeyStruct)
                                } else {
                                    throw IllegalStateException("Target phone rejected USB debugging authorization.")
                                }
                            }
                        }
                    }
                }
                throw IllegalStateException("USB ADB handshake timed out waiting for authorization.")
            } catch (t: Throwable) {
                disconnectLocked()
                Result.failure(t)
            }
        }
    }

    suspend fun shell(command: String, timeoutMs: Long = 15_000L): String = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            if (!isConnected) throw AdbDisconnectedException("USB ADB disconnected. Reconnect the cable.")
            val localId = nextLocalId.getAndIncrement()
            val out = ByteArrayOutputStream()
            val openPayload = "shell:$command\u0000".toByteArray(StandardCharsets.UTF_8)
            writePacket(A_OPEN, localId, 0, openPayload)

            var remoteId = 0
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val pkt = readPacket(5_000) ?: continue
                if (pkt.arg1 != localId && pkt.command != A_CLSE) continue
                when (pkt.command) {
                    A_OKAY -> {
                        if (remoteId == 0) remoteId = pkt.arg0
                    }
                    A_WRTE -> {
                        if (pkt.payload.isNotEmpty()) out.write(pkt.payload)
                        if (remoteId == 0) remoteId = pkt.arg0
                        writePacket(A_OKAY, localId, remoteId, ByteArray(0))
                    }
                    A_CLSE -> {
                        if (pkt.arg1 == localId || (remoteId != 0 && pkt.arg0 == remoteId)) {
                            writePacket(A_CLSE, localId, if (remoteId != 0) remoteId else pkt.arg0, ByteArray(0))
                            break
                        }
                    }
                }
            }
            out.toString(StandardCharsets.UTF_8.name())
                .replace("\r\n", "\n")
                .lines()
                .filterNot { it.startsWith("* daemon not running") || it.startsWith("* daemon started successfully") }
                .joinToString("\n")
                .trim()
        }
    }

    suspend fun reboot(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            ioMutex.withLock {
                if (!isConnected) throw AdbDisconnectedException("USB ADB disconnected.")
                val localId = nextLocalId.getAndIncrement()
                writePacket(A_OPEN, localId, 0, "reboot:\u0000".toByteArray(StandardCharsets.UTF_8))
                readPacket(2_000)
                disconnectLocked()
            }
        }
    }

    fun disconnect() {
        disconnectLocked()
    }

    private fun disconnectLocked() {
        try {
            usbInterface?.let { connection?.releaseInterface(it) }
            connection?.close()
        } catch (_: Exception) {}
        connection = null
        usbInterface = null
        epIn = null
        epOut = null
        connectedDeviceName = null
    }

    private fun writePacket(command: Int, arg0: Int, arg1: Int, payload: ByteArray) {
        val conn = connection ?: throw AdbDisconnectedException("USB connection closed.")
        val out = epOut ?: throw AdbDisconnectedException("USB OUT endpoint missing.")
        var crc = 0
        for (b in payload) crc += (b.toInt() and 0xFF)
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(command)
            .putInt(arg0)
            .putInt(arg1)
            .putInt(payload.size)
            .putInt(crc)
            .putInt(command xor -1)
            .array()
        val sent = conn.bulkTransfer(out, header, header.size, 5_000)
        if (sent != 24) throw AdbDisconnectedException("USB write header failed ($sent bytes).")
        if (payload.isNotEmpty()) {
            val psent = conn.bulkTransfer(out, payload, payload.size, 5_000)
            if (psent != payload.size) throw AdbDisconnectedException("USB write payload failed ($psent/${payload.size}).")
        }
    }

    private fun readPacket(timeoutMs: Int): AdbPacket? {
        val conn = connection ?: throw AdbDisconnectedException("USB connection closed.")
        val inp = epIn ?: throw AdbDisconnectedException("USB IN endpoint missing.")
        val header = ByteArray(24)
        val got = conn.bulkTransfer(inp, header, 24, timeoutMs)
        if (got < 0) return null
        if (got < 24) throw AdbDisconnectedException("USB short header ($got bytes).")
        val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = bb.int
        val arg0 = bb.int
        val arg1 = bb.int
        val len = bb.int
        bb.int // crc
        bb.int // magic
        val payload = if (len > 0) {
            val buf = ByteArray(len)
            var offset = 0
            while (offset < len) {
                val n = conn.bulkTransfer(inp, buf, offset, len - offset, timeoutMs)
                if (n <= 0) throw AdbDisconnectedException("USB payload read interrupted ($offset/$len).")
                offset += n
            }
            buf
        } else {
            ByteArray(0)
        }
        return AdbPacket(cmd, arg0, arg1, payload)
    }

    private fun loadOrEnsureKeys(): Pair<PrivateKey, ByteArray> {
        // Ensures CleanPhoneAdbManager creates the shared RSA-2048 key pair once
        CleanPhoneAdbManager.getInstance(context)
        val keyBytes = File(context.filesDir, "adb_priv.pk8").readBytes()
        val certBytes = File(context.filesDir, "adb_cert.der").readBytes()
        val pk = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyBytes))
        val cert = CertificateFactory.getInstance("X.509").generateCertificate(certBytes.inputStream())
        val pub = cert.publicKey as RSAPublicKey
        return pk to encodeAdbPublicKey(pub)
    }

    private fun signAdbToken(token: ByteArray, privateKey: PrivateKey): ByteArray {
        val digestInfo = SHA1_DIGEST_INFO_PREFIX + token
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, privateKey)
        return cipher.doFinal(digestInfo)
    }

    private fun encodeAdbPublicKey(pub: RSAPublicKey): ByteArray {
        // Android libcrypto RSAPublicKey struct (2048-bit): 524 bytes little-endian
        val nWords = 2048 / 32
        val r32 = BigInteger.ONE.shiftLeft(32)
        val n = pub.modulus
        val n0inv = r32.subtract(n.mod(r32).modInverse(r32)).toInt()
        val rr = BigInteger.ONE.shiftLeft(2048 * 2).mod(n)

        val buf = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(nWords)
        buf.putInt(n0inv)
        var tmpN = n
        for (i in 0 until nWords) {
            buf.putInt(tmpN.and(r32.subtract(BigInteger.ONE)).toInt())
            tmpN = tmpN.shiftRight(32)
        }
        var tmpRr = rr
        for (i in 0 until nWords) {
            buf.putInt(tmpRr.and(r32.subtract(BigInteger.ONE)).toInt())
            tmpRr = tmpRr.shiftRight(32)
        }
        buf.putInt(pub.publicExponent.toInt())
        val b64 = Base64.encodeToString(buf.array(), Base64.NO_WRAP)
        return "$b64 CleanPhone@Android\u0000".toByteArray(StandardCharsets.UTF_8)
    }
}
