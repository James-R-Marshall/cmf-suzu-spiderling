package com.cmf.suzuworld

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.zip.CRC32

@SuppressLint("MissingPermission")
class SuzuBleService : Service(), SensorEventListener {

    companion object {
        const val ACTION_START = "com.cmf.suzuworld.START"
        const val ACTION_STOP = "com.cmf.suzuworld.STOP"
        const val ACTION_INSTALL_WATCH_APP = "com.cmf.suzuworld.INSTALL_WATCH"

        val UUID_CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        val UUID_CMD_W: UUID = UUID.fromString("0000fff2-0000-1000-8000-00805f9b34fb")
        val UUID_CMD_N: UUID = UUID.fromString("0000fff1-0000-1000-8000-00805f9b34fb")
        val UUID_SHELL_W: UUID = UUID.fromString("77d4ff01-2fe2-2334-0d35-9ccd078f529c")
        val UUID_SHELL_N: UUID = UUID.fromString("77d4ff02-2fe2-2334-0d35-9ccd078f529c")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var gatt: BluetoothGatt? = null
    private var cmdWriteChar: BluetoothGattCharacteristic? = null
    private var shellWriteChar: BluetoothGattCharacteristic? = null

    private val parser = CmfCrypto.FrameParser()
    private var channelKey: ByteArray? = null
    private var suzuSlot: Int = 3

    private val sendMutex = Mutex()
    private val rxQueue = Channel<Pair<Int, ByteArray>>(Channel.UNLIMITED)
    private var pendingAckC2: Int = 0
    private var pendingAckDef: CompletableDeferred<ByteArray>? = null
    private var shellBuf = StringBuilder()
    private var secretDef: CompletableDeferred<String>? = null
    private var subQueue = ArrayDeque<BluetoothGattCharacteristic>()
    private var subDoneDef: CompletableDeferred<Boolean>? = null
    private var keepAliveJob: Job? = null

    // Hardware Step Counter state
    private var sensorManager: SensorManager? = null
    private var lastRawSteps: Float = -1f
    private var pendingStepSync: Int = 0

    override fun onCreate() {
        super.onCreate()
        WorldEngine.init(this)
        createNotificationChannel()
        registerStepSensor()

        scope.launch {
            for ((slot, msg) in rxQueue) {
                runCatching { handleWatchPacket(slot, msg) }
                    .onFailure { WorldEngine.log("Packet err: ${it.message}") }
            }
        }
        scope.launch {
            while (isActive) {
                delay(15_000L)
                WorldEngine.tickIdle(this@SuzuBleService)
                if (pendingStepSync > 0) {
                    val steps = pendingStepSync
                    pendingStepSync = 0
                    WorldEngine.syncWithServer(this@SuzuBleService, 0, steps, 0)
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopServiceClean()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_INSTALL_WATCH_APP -> {
                scope.launch { installSuzuToWatch() }
                return START_STICKY
            }
            else -> {
                startForeground(202, buildNotification("Tracking calories & linking to Suzu Watch..."))
                if (!WorldEngine.bleRunning.value) {
                    WorldEngine.bleRunning.value = true
                    scope.launch { connectWatch() }
                }
                return START_STICKY
            }
        }
    }

    override fun onDestroy() {
        stopServiceClean()
        sensorManager?.unregisterListener(this)
        scope.cancel()
        super.onDestroy()
    }

    private fun registerStepSensor() {
        runCatching {
            val sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
            sensorManager = sm
            val stepSensor = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
            if (stepSensor != null) {
                sm.registerListener(this, stepSensor, SensorManager.SENSOR_DELAY_NORMAL)
                WorldEngine.log("Phone 24/7 Step Counter active (+42 kcal per 1,000 steps).")
            } else {
                WorldEngine.log("No hardware step sensor found; using Watch HR calories.")
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_STEP_COUNTER) return
        val raw = event.values.firstOrNull() ?: return
        if (lastRawSteps < 0f) {
            lastRawSteps = raw
            return
        }
        val diff = (raw - lastRawSteps).toInt()
        if (diff in 1..500) {
            lastRawSteps = raw
            pendingStepSync += diff
            WorldEngine.recordLocalBurn(this, 0, diff, 0)
        } else if (diff < 0) {
            lastRawSteps = raw
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun stopServiceClean() {
        keepAliveJob?.cancel()
        runCatching {
            gatt?.disconnect()
            gatt?.close()
        }
        gatt = null
        WorldEngine.bleRunning.value = false
        WorldEngine.bleStatus.value = "Stopped"
        WorldEngine.log("Watch BLE sync stopped.")
    }

    private fun findWatch(adapter: BluetoothAdapter, macPref: String): BluetoothDevice? {
        val bonded = runCatching { adapter.bondedDevices.orEmpty() }.getOrDefault(emptySet())
        bonded.firstOrNull { it.address.equals(macPref, ignoreCase = true) }?.let { return it }
        bonded.firstOrNull { (it.name ?: "").startsWith("CMF Watch Pro 2", ignoreCase = true) }?.let { return it }
        return if (macPref.length == 17) {
            runCatching { adapter.getRemoteDevice(macPref.uppercase(Locale.US)) }.getOrNull()
        } else null
    }

    private suspend fun connectWatch() {
        val (mac, keyHex) = WorldEngine.getWatchPrefs(this)
        if (keyHex.length == 32) {
            channelKey = runCatching { CmfCrypto.hexToBytes(keyHex) }.getOrNull()
        }
        val bm = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = bm.adapter
        if (adapter == null || !adapter.isEnabled) {
            WorldEngine.bleStatus.value = "Bluetooth Off"
            WorldEngine.log("Turn on Bluetooth to link Suzu Watch.")
            return
        }
        val dev = findWatch(adapter, mac)
        if (dev == null) {
            WorldEngine.bleStatus.value = "Watch Not Paired"
            WorldEngine.log("Tap 'Sync Config from Spider Mommy' in the Watch tab first.")
            return
        }
        WorldEngine.bleStatus.value = "Connecting..."
        WorldEngine.log("Opening shared GATT to ${dev.name ?: dev.address}...")
        gatt?.close()
        gatt = dev.connectGatt(this, true, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                WorldEngine.bleStatus.value = "Negotiating MTU..."
                g.requestMtu(247)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                keepAliveJob?.cancel()
                WorldEngine.bleStatus.value = "Waiting for Watch..."
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) return
            val allChars = g.services.flatMap { it.characteristics }
            cmdWriteChar = allChars.firstOrNull { it.uuid == UUID_CMD_W }
            shellWriteChar = allChars.firstOrNull { it.uuid == UUID_SHELL_W }
            val cmdN = allChars.firstOrNull { it.uuid == UUID_CMD_N }
            val shellN = allChars.firstOrNull { it.uuid == UUID_SHELL_N }
            if (cmdWriteChar == null || cmdN == null) return

            scope.launch {
                subDoneDef = CompletableDeferred()
                subQueue.clear()
                listOfNotNull(cmdN, shellN).forEach { subQueue.addLast(it) }
                subscribeNext(g)
                withTimeoutOrNull(5000) { subDoneDef?.await() }
                delay(450)
                initChannelKey(g)
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            subscribeNext(g)
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            val bytes = characteristic.value ?: return
            handleNotify(characteristic.uuid, bytes)
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleNotify(characteristic.uuid, value)
        }
    }

    private fun subscribeNext(g: BluetoothGatt) {
        val next = subQueue.removeFirstOrNull()
        if (next == null) {
            subDoneDef?.complete(true)
            return
        }
        g.setCharacteristicNotification(next, true)
        val cccd = next.getDescriptor(UUID_CCCD)
        if (cccd != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            } else {
                @Suppress("DEPRECATION")
                cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                g.writeDescriptor(cccd)
            }
        } else {
            subscribeNext(g)
        }
    }

    private suspend fun initChannelKey(g: BluetoothGatt) {
        if (channelKey == null && shellWriteChar != null) {
            shellBuf.clear()
            secretDef = CompletableDeferred()
            writeRaw(g, shellWriteChar!!, "AT GETSECRET\r\n".toByteArray(Charsets.US_ASCII))
            val hex = withTimeoutOrNull(4500) { secretDef?.await() }
            if (hex != null && hex.length == 32) {
                channelKey = CmfCrypto.hexToBytes(hex)
                val (mac, _) = WorldEngine.getWatchPrefs(this)
                WorldEngine.saveConnectionPrefs(this, WorldEngine.getTailscaleUrl(this), mac, hex)
                WorldEngine.log("Cached Watch Channel Key K!")
            }
        }
        if (channelKey == null) {
            WorldEngine.bleStatus.value = "Missing Key K"
            return
        }
        val rep = stubRequest(CmfCrypto.STUB_PING, byteArrayOf(0), 3000)
        WorldEngine.bleStatus.value = if (rep != null) "Linked (Key K)" else "Listening (Key K)"
        updateNotification("Suzu Watch Linked • ${WorldEngine.state.value.todayKcal} kcal today")
        WorldEngine.log("Suzu BLE Channel Key K active alongside Nothing X & VoxBridge!")

        keepAliveJob?.cancel()
        keepAliveJob = scope.launch {
            while (isActive) {
                delay(28_000L)
                stubRequest(CmfCrypto.STUB_PING, byteArrayOf(0), 2000)
            }
        }
    }

    private fun handleNotify(uuid: UUID, data: ByteArray) {
        if (uuid == UUID_SHELL_N) {
            shellBuf.append(String(data, Charsets.US_ASCII))
            val s = shellBuf.toString()
            if (s.contains("GETSECRET:") && s.contains(",OK")) {
                secretDef?.complete(s.substringAfter("GETSECRET:").substringBefore(",OK").trim())
            }
            return
        }
        if (uuid != UUID_CMD_N) return
        val key = channelKey ?: return

        for (f in parser.feed(data)) {
            if (f.c1 != CmfCrypto.SYSTEM) continue
            if (f.c2 == CmfCrypto.STUB_EVENT) {
                val plain = CmfCrypto.decryptOrNull(key, f.body) ?: continue
                if (plain.size < 5) continue
                val fromSlot = plain[1].toInt() and 0xFF
                val appMsg = plain.copyOfRange(2, plain.size)
                // Strictly filter for Suzu 'S1' frames so VoxBridge 'V1' traffic is never touched!
                if (appMsg[0] == 'S'.code.toByte() && appMsg[1] == '1'.code.toByte()) {
                    suzuSlot = fromSlot
                    rxQueue.trySend(fromSlot to appMsg)
                }
            } else if (f.c2 == pendingAckC2) {
                val plain = CmfCrypto.decryptOrNull(key, f.body) ?: continue
                pendingAckDef?.complete(plain)
            }
        }
    }

    private suspend fun handleWatchPacket(slot: Int, msg: ByteArray) {
        val text = String(msg, Charsets.UTF_8).trim()
        if (text.startsWith("S1K,")) {
            // S1K,<seq>,<delta_mkcal>,<bpm>,<zone>,<watch_kcal>
            val p = text.removePrefix("S1K,").split(",")
            val seq = p.getOrNull(0)?.toIntOrNull() ?: 0
            val deltaMkcal = p.getOrNull(1)?.toIntOrNull() ?: 0
            val bpm = p.getOrNull(2)?.toIntOrNull() ?: 0

            val stepsDelta = pendingStepSync
            pendingStepSync = 0
            WorldEngine.recordLocalBurn(this, deltaMkcal, stepsDelta, bpm)
            if (deltaMkcal > 0 || stepsDelta > 0) {
                WorldEngine.syncWithServer(this, deltaMkcal, stepsDelta, bpm)
            }
            val s = WorldEngine.state.value
            updateNotification("Suzu • ¤${s.suzuPurseFmt} • ${s.todayKcal} kcal (${if (bpm > 0) "$bpm BPM" else "Active"})")
            val reply = "S1S,$seq,${s.coins},${s.todayKcal},${s.worldTier},${s.multX100},${s.cpsX10}"
            sendAppPacket(slot, reply.toByteArray(Charsets.US_ASCII))
            if (deltaMkcal >= 1000) {
                WorldEngine.log("Watch synced +${deltaMkcal / 1000} kcal ($bpm BPM) -> ¤${s.suzuPurseFmt}")
            }
        } else if (text.startsWith("S1T,")) {
            val p = text.removePrefix("S1T,").split(",")
            val bpm = p.getOrNull(0)?.toIntOrNull() ?: 0
            WorldEngine.log("Watch requested Suzu AI check-in ($bpm BPM)...")
            val (_, watchLine) = WorldEngine.askSuzuAi(this, "", bpm)
            val safeAscii = watchLine.map { if (it.code in 32..126) it else ' ' }.joinToString("").take(92)
            sendAppPacket(slot, ("S1M,$safeAscii").toByteArray(Charsets.US_ASCII))
            val s = WorldEngine.state.value
            sendAppPacket(slot, "S1S,0,${s.coins},${s.todayKcal},${s.worldTier},${s.multX100},${s.cpsX10}".toByteArray(Charsets.US_ASCII))
            WorldEngine.log("Suzu AI -> Watch: $safeAscii")
        }
    }

    private suspend fun installSuzuToWatch() {
        if (gatt == null || channelKey == null) {
            WorldEngine.log("Connect Watch BLE first before installing suzu.wp2app!")
            return
        }
        val pkgBytes: ByteArray = runCatching {
            val base = WorldEngine.getTailscaleUrl(this)
            if (base.isNotBlank()) {
                val client = OkHttpClient()
                val req = Request.Builder().url("$base/v1/companion/suzu.wp2app").get().build()
                client.newCall(req).execute().use { r ->
                    if (r.isSuccessful) r.body?.bytes() else null
                }
            } else null
        }.getOrNull() ?: runCatching {
            assets.open("suzu.wp2app").use { it.readBytes() }
        }.getOrElse {
            WorldEngine.log("Could not load suzu.wp2app: ${it.message}")
            return
        }

        var targetSlot = -1
        var firstFree = -1
        for (s in 0..15) {
            val info = stubRequest(CmfCrypto.STUB_INFO, byteArrayOf(s.toByte()), 2000) ?: continue
            if (info.isEmpty() || info[0].toInt() != 0) continue
            if (info.size == 1) {
                if (firstFree < 0) firstFree = s
            } else if (info.size >= 65) {
                val rawName = info.copyOfRange(9, 33)
                val nul = rawName.indexOf(0)
                val name = String(if (nul >= 0) rawName.copyOf(nul) else rawName, Charsets.UTF_8)
                if (name == "suzu") {
                    targetSlot = s
                    break
                }
            }
        }
        if (targetSlot < 0) targetSlot = if (firstFree >= 0) firstFree else 3

        val crc = CRC32().apply { update(pkgBytes) }.value.toInt()
        val beginPayload = ByteBuffer.allocate(9).order(ByteOrder.LITTLE_ENDIAN)
            .put(targetSlot.toByte()).putInt(pkgBytes.size).putInt(crc).array()

        gatt?.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
        WorldEngine.log("Installing suzu.wp2app (${pkgBytes.size} B) to Watch Slot $targetSlot (sit on watchface first!)...")
        val bRep = stubRequest(CmfCrypto.STUB_BEGIN, beginPayload, 6000)
        if (bRep == null || bRep.isEmpty() || bRep[0].toInt() != 0) {
            val code = bRep?.firstOrNull()?.toInt() ?: -1
            WorldEngine.log("Watch refused install (code=$code; if 5=BUSY, exit Custom Apps to the watchface first!).")
            return
        }

        val totalChunks = (pkgBytes.size + 127) / 128
        var offset = 0
        var idx = 0
        while (offset < pkgBytes.size) {
            val end = (offset + 128).coerceAtMost(pkgBytes.size)
            val part = pkgBytes.copyOfRange(offset, end)
            val dPayload = ByteBuffer.allocate(4 + part.size).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(offset).put(part).array()
            val dRep = stubRequest(CmfCrypto.STUB_DATA, dPayload, 5000)
            if (dRep == null || dRep.isEmpty() || dRep[0].toInt() != 0) {
                WorldEngine.log("Install failed at byte $offset")
                return
            }
            offset = end
            idx++
            if (idx % 100 == 0 || idx == totalChunks) {
                WorldEngine.log("Flashing Suzu to Watch Slot $targetSlot: ${(offset * 100) / pkgBytes.size}%")
            }
        }

        val eRep = stubRequest(CmfCrypto.STUB_END, byteArrayOf(0), 6000)
        gatt?.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_BALANCED)
        if (eRep != null && eRep.isNotEmpty() && eRep[0].toInt() == 0) {
            suzuSlot = targetSlot
            WorldEngine.log("SUCCESS! Installed Suzu to Watch Slot $targetSlot! Open Custom Apps -> suzu on your watch!")
        } else {
            WorldEngine.log("STUB_END error: ${eRep?.firstOrNull()}")
        }
    }

    private suspend fun sendAppPacket(slot: Int, appPayload: ByteArray): Boolean {
        val body = ByteArray(1 + appPayload.size)
        body[0] = (slot and 0xFF).toByte()
        System.arraycopy(appPayload, 0, body, 1, appPayload.size)
        repeat(6) {
            val rep = stubRequest(CmfCrypto.STUB_SEND, body, 1500)
            val st = rep?.firstOrNull()?.toInt() ?: -1
            if (st == 0) return true
            if (st == 8 || st == 9) delay(40) else return false
        }
        return false
    }

    private suspend fun stubRequest(c2: Int, payload: ByteArray, timeoutMs: Long): ByteArray? = sendMutex.withLock {
        val g = gatt ?: return null
        val ch = cmdWriteChar ?: return null
        val key = channelKey ?: return null
        val def = CompletableDeferred<ByteArray>()
        pendingAckC2 = c2 or 0xA000
        pendingAckDef = def
        writeRaw(g, ch, CmfCrypto.buildFrame(CmfCrypto.SYSTEM, c2, payload, key))
        val res = withTimeoutOrNull(timeoutMs) { def.await() }
        pendingAckC2 = 0
        pendingAckDef = null
        return res
    }

    private fun writeRaw(g: BluetoothGatt, ch: BluetoothGattCharacteristic, bytes: ByteArray) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(ch, bytes, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
        } else {
            @Suppress("DEPRECATION")
            ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            @Suppress("DEPRECATION")
            ch.value = bytes
            @Suppress("DEPRECATION")
            g.writeCharacteristic(ch)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel("suzu_ble", "Suzu Sanctuary Watch Sync", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, "suzu_ble")
            .setSmallIcon(android.R.drawable.star_big_on)
            .setContentTitle("Suzu Sanctuary")
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(202, buildNotification(text))
    }
}
