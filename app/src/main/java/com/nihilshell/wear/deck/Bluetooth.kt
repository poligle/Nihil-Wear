package com.nihilshell.wear.deck

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelUuid
import android.os.SystemClock
import com.nihilshell.wear.core.Ble
import com.nihilshell.wear.core.Http
import com.nihilshell.wear.core.TlsPipe
import org.json.JSONObject
import java.io.Closeable
import java.net.NoRouteToHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * The computer over Bluetooth LE, straight to it, when no network reaches it
 * (docs/deck.md in Nihil-Shell, Without a network): found by the UUID its key
 * makes for the epoch (its pin's, before it gave a key), and an LE channel
 * (L2CAP) to it on the PSM it gave, with nothing to pair in the watch's
 * settings. On the channel go the same TLS, the pin checked, and the same HTTP
 * as over a network. Blocking: off the main thread.
 */
object Bluetooth {
    val PERMISSIONS = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    const val HOST = "nihil"

    private const val LOOK = 5000L          // to find the computer, which announces itself every second or so
    private const val CONNECT = 6000L       // for a channel to open
    private const val HANDSHAKE = 9000L
    private const val AGAIN = 20_000L       // after the computer wasn't found or didn't open, before trying again
    private const val PASSED = 3 * 60_000L  // a device that failed the pin, passed over this long

    private class Seen(val pin: String, val device: BluetoothDevice, val until: Long)

    /** The computer as one look found it, for the network test: in how long, its signal (dBm) and its PHY. */
    class Found(val device: BluetoothDevice, val after: Long, val rssi: Int, val phy: Int)

    /** A channel with TLS on it, how long each took, and the most a packet carries each way. */
    class Channel(val pipe: TlsPipe, val connect: Long, val handshake: Long, val send: Int?, val receive: Int?) : Closeable {
        override fun close() = pipe.close()
    }

    @Volatile
    private var seen: Seen? = null

    @Volatile
    private var missed = 0L

    @Volatile
    private var misses = 0

    private val looking = Any()
    private val passed = HashMap<String, Long>()
    private val clock = Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "nihil-bluetooth").apply { isDaemon = true } }

    fun allowed(context: Context): Boolean = PERMISSIONS.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /** A request on a channel open to the computer, and its answer. */
    fun ask(pipe: TlsPipe, port: Int, method: String, path: String, body: String? = null, token: String? = null): Http.Response {
        pipe.output.write(Http.request(method, path, HOST, port, token, body))
        pipe.output.flush()
        return Http.read(pipe.input)
    }

    /** What the computer says of its Bluetooth ({"psm", "key", "epoch", "uuid"}), if it is a way to it. */
    fun said(ble: JSONObject?, pin: String): Ble.Said? =
        ble?.let { Ble.said(it.optInt("psm", 0), it.optString("key"), it.optLong("epoch"), it.optString("uuid"), pin) }

    /**
     * A channel to the computer with TLS on it, the pin checked; null when Bluetooth is off, not
     * allowed, or the computer isn't near. Once it has missed twice in a row, only a [look] looks again.
     * A device found is used while its UUID lasts; one that doesn't open is looked for again, and
     * one that fails the pin, as anything near can announce the UUID it heard, is passed over a while.
     */
    @SuppressLint("MissingPermission")
    fun open(context: Context, beacon: Ble.Beacon, psm: Int, look: Boolean = true): TlsPipe? {
        if (!allowed(context) || SystemClock.elapsedRealtime() - missed < AGAIN || (!look && misses >= 2)) return null
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        if (!adapter.isEnabled) return null
        var device = known(beacon.pin)
        var socket = device?.let { channel(it, psm) }
        if (socket == null) {
            seen = null
            device = find(adapter, beacon)
            socket = device?.let { channel(it, psm) }
        }
        if (device == null || socket == null) {
            seen = null
            return miss()
        }
        return try {
            secured(socket, beacon.pin).also { misses = 0 }
        } catch (e: Exception) {
            seen = null
            if (Ble.impostor(e)) synchronized(passed) { passed[device.address] = SystemClock.elapsedRealtime() + PASSED }
            miss()
        }
    }

    /** One look, timed, for the network test; null when nothing announced the computer. */
    fun scan(adapter: BluetoothAdapter, beacon: Ble.Beacon): Found? {
        val start = SystemClock.elapsedRealtime()
        val (result, _) = synchronized(looking) { look(adapter, beacon) } ?: return null
        return Found(result.device, SystemClock.elapsedRealtime() - start, result.rssi, result.primaryPhy)
    }

    /** A channel to [device] and TLS on it, each timed, for the network test; what failed, thrown. */
    @SuppressLint("MissingPermission")
    fun timed(device: BluetoothDevice, psm: Int, pin: String): Channel {
        val start = System.nanoTime()
        val socket = channel(device, psm) ?: throw NoRouteToHostException("no channel")
        val connected = System.nanoTime()
        val pipe = secured(socket, pin)
        return Channel(pipe, Link.millis(start, connected), Link.millis(connected, System.nanoTime()), socket.maxTransmitPacketSize, socket.maxReceivePacketSize)
    }

    /** TLS on the channel, the pin checked; closed and thrown when it fails. */
    private fun secured(socket: BluetoothSocket, pin: String): TlsPipe {
        val engine = Link.tls(pin).createSSLEngine(HOST, 443).apply { useClientMode = true }
        val pipe = TlsPipe(engine, socket.inputStream, socket.outputStream) { socket.close() }
        // Before the pin is checked the other side is anyone: it has HANDSHAKE in all, however it drips.
        val stop = clock.schedule({ pipe.close() }, HANDSHAKE, TimeUnit.MILLISECONDS)
        return try {
            pipe.handshake()
            pipe
        } catch (e: Exception) {
            pipe.close()
            throw e
        } finally {
            stop.cancel(false)
        }
    }

    private fun known(pin: String): BluetoothDevice? = seen?.takeIf { it.pin == pin && SystemClock.elapsedRealtime() < it.until }?.device

    private fun passed(address: String): Boolean = synchronized(passed) {
        val now = SystemClock.elapsedRealtime()
        passed.values.removeAll { it <= now }
        address in passed
    }

    private fun miss(): TlsPipe? {
        missed = SystemClock.elapsedRealtime()
        misses++
        return null
    }

    /** The device the computer was last found at while its UUID lasts, or a look for it. */
    private fun find(adapter: BluetoothAdapter, beacon: Ble.Beacon): BluetoothDevice? {
        synchronized(looking) {
            known(beacon.pin)?.let { return it }
            val (result, epoch) = look(adapter, beacon) ?: return null
            seen = Seen(beacon.pin, result.device, SystemClock.elapsedRealtime() + Ble.lasts(epoch, beacon.skew, System.currentTimeMillis()))
            return result.device
        }
    }

    /**
     * Looks for the computer's advertisement, one look at a time (holding [looking]): Android allows
     * an app only a few a minute. The UUIDs are made again for each look, so one after the turn of an
     * epoch has the new ones. What announced one first, and the epoch of its UUID.
     */
    @SuppressLint("MissingPermission")
    private fun look(adapter: BluetoothAdapter, beacon: Ble.Beacon): Pair<ScanResult, Long>? {
        val scanner = adapter.bluetoothLeScanner ?: return null
        val wanted = Ble.uuids(beacon, System.currentTimeMillis())
        val found = AtomicReference<ScanResult?>()
        val done = CountDownLatch(1)
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                if (passed(result.device.address)) return
                found.compareAndSet(null, result)
                done.countDown()
            }

            override fun onScanFailed(errorCode: Int) = done.countDown()
        }
        val filters = wanted.keys.map { ScanFilter.Builder().setServiceUuid(ParcelUuid(it)).build() }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        try {
            scanner.startScan(filters, settings, callback)
        } catch (e: RuntimeException) {
            return null
        }
        done.await(LOOK, TimeUnit.MILLISECONDS)
        runCatching { scanner.stopScan(callback) }
        val result = found.get() ?: return null
        return result to (result.scanRecord?.serviceUuids?.firstNotNullOfOrNull { wanted[it.uuid] } ?: -1L)
    }

    /** An LE channel to the device; insecure, as Android calls one with no bonding: TLS is the check. */
    @SuppressLint("MissingPermission")
    private fun channel(device: BluetoothDevice, psm: Int): BluetoothSocket? {
        val socket = try {
            device.createInsecureL2capChannel(psm)
        } catch (e: Exception) {
            return null
        }
        val stop = clock.schedule({ runCatching { socket.close() } }, CONNECT, TimeUnit.MILLISECONDS)
        return try {
            socket.connect()
            socket
        } catch (e: Exception) {
            runCatching { socket.close() }
            null
        } finally {
            stop.cancel(false)
        }
    }
}
