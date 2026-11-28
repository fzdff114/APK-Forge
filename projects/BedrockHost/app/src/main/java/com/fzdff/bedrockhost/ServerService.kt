package com.fzdff.bedrockhost

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ServerService : Service() {
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var serverProcess: Process? = null
    @Volatile private var processInput: BufferedWriter? = null
    @Volatile private var launching = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action ?: ACTION_START) {
            ACTION_START -> {
                startAsForeground()
                val port = intent?.getIntExtra(EXTRA_PORT, 19132) ?: 19132
                val heap = intent?.getIntExtra(EXTRA_HEAP_MB, 1024) ?: 1024
                executor.execute { launchServer(port, heap) }
            }
            ACTION_COMMAND -> sendCommand(intent?.getStringExtra(EXTRA_COMMAND).orEmpty())
            ACTION_STOP -> stopServer()
        }
        return START_NOT_STICKY
    }

    private fun launchServer(port: Int, heapMb: Int) {
        if (launching || serverProcess?.isAlive == true) {
            emitLog("服务端已经在启动或运行")
            return
        }
        launching = true
        setStatus("正在准备")
        emitLog("准备国际版基岩服务器，端口 TCP + UDP $port")

        try {
            val prepared = ServerInstaller.prepare(
                this,
                port,
                onLog = ::emitLog,
                onProgress = { name, percent -> emitLog("[$name] $percent%") }
            )
            checkJavaRuntime(prepared.javaBin, prepared.javaHome, prepared.serverDir)
            val safeHeap = heapMb.coerceIn(1024, 3072)
            val dataChannelNative = java.io.File(applicationInfo.nativeLibraryDir, "libdatachannel-java.so")
            if (!dataChannelNative.isFile) {
                throw IllegalStateException("APK 内缺少 Android ARM64 NetherNet 原生库")
            }
            val builder = ProcessBuilder(
                prepared.javaBin.absolutePath,
                "-Xms512M",
                "-Xmx" + safeHeap + "M",
                "-XX:+UseG1GC",
                "-Dfile.encoding=UTF-8",
                "-Djava.io.tmpdir=" + cacheDir.absolutePath,
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.io=ALL-UNNAMED",
                "-Dlibdatachannel.native.datachannel-java.path=" + dataChannelNative.absolutePath,
                "-jar",
                prepared.serverJar.absolutePath,
                "--skip-setup",
                "--accept-license",
                "--language",
                "eng"
            )
            builder.directory(prepared.serverDir)
            builder.redirectErrorStream(true)
            applyRuntimeEnvironment(builder.environment(), prepared.javaHome)

            val process = builder.start()
            serverProcess = process
            processInput = process.outputStream.bufferedWriter(Charsets.UTF_8)
            acquireWakeLock()
            setStatus("服务端启动中")
            emitLog("PowerNukkitX 已启动，正在等待 NetherNet TCP / UDP 端口响应")

            Thread({
                try {
                    BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            emitLog(line)
                            if (line.contains("Done (", ignoreCase = true) ||
                                line.contains("Server started", ignoreCase = true) ||
                                line.contains("Listening", ignoreCase = true)
                            ) {
                                setStatus("服务端运行中")
                            }
                        }
                    }
                } catch (error: Exception) {
                    emitLog("读取服务端日志失败：" + (error.message ?: "未知错误"))
                }

                val exitCode = runCatching { process.waitFor() }.getOrDefault(-1)
                if (serverProcess === process) serverProcess = null
                processInput = null
                releaseWakeLock()
                setStatus(if (exitCode == 0) "已停止" else "服务端已退出（代码 $exitCode）")
                emitLog("服务端进程结束，退出代码：$exitCode")
                Handler(Looper.getMainLooper()).post {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }, "BedrockHost-log-reader").start()
        } catch (error: Exception) {
            setStatus("启动失败")
            emitLog("启动失败：" + (error.message ?: error.javaClass.simpleName))
            releaseWakeLock()
            Handler(Looper.getMainLooper()).post {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        } finally {
            launching = false
        }
    }

    private fun checkJavaRuntime(javaBin: java.io.File, javaHome: java.io.File, workDir: java.io.File) {
        val builder = ProcessBuilder(javaBin.absolutePath, "-version")
            .directory(workDir)
            .redirectErrorStream(true)
        applyRuntimeEnvironment(builder.environment(), javaHome)
        val check = builder.start()
        val output = check.inputStream.bufferedReader().use { it.readText() }
        if (!check.waitFor(15, TimeUnit.SECONDS)) {
            check.destroyForcibly()
            throw IllegalStateException("Java 21 自检超时")
        }
        if (check.exitValue() != 0) {
            throw IllegalStateException("Java 21 无法运行：" + output.take(500))
        }
        emitLog(output.trim().replace("\n", " | "))
    }

    private fun applyRuntimeEnvironment(environment: MutableMap<String, String>, javaHome: java.io.File) {
        environment["JAVA_HOME"] = javaHome.absolutePath
        environment["HOME"] = filesDir.absolutePath
        environment["TMPDIR"] = cacheDir.absolutePath
        val libraryPaths = listOf(
            java.io.File(javaHome, "lib").absolutePath,
            java.io.File(javaHome, "lib/server").absolutePath,
            java.io.File(javaHome, "lib/jli").absolutePath
        )
        val existing = environment["LD_LIBRARY_PATH"].orEmpty()
        environment["LD_LIBRARY_PATH"] = (libraryPaths + applicationInfo.nativeLibraryDir + existing)
            .filter { it.isNotBlank() }.joinToString(":")
        environment["PATH"] = java.io.File(javaHome, "bin").absolutePath + ":" + environment["PATH"].orEmpty()
    }

    private fun sendCommand(command: String) {
        if (command.isBlank()) return
        val process = serverProcess
        val writer = processInput
        if (process == null || writer == null || !process.isAlive) {
            emitLog("当前没有运行中的服务端")
            return
        }
        runCatching {
            synchronized(writer) {
                writer.write(command)
                writer.newLine()
                writer.flush()
            }
        }.onFailure {
            emitLog("命令发送失败：" + (it.message ?: "未知错误"))
        }
    }

    private fun stopServer() {
        val process = serverProcess
        val writer = processInput
        if (process == null || !process.isAlive) {
            setStatus("已停止")
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        setStatus("正在停止")
        emitLog("正在向服务端发送 stop")
        Thread({
            runCatching {
                if (writer != null) synchronized(writer) {
                    writer.write("stop")
                    writer.newLine()
                    writer.flush()
                }
            }
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                emitLog("服务端未及时退出，正在结束进程")
                process.destroy()
                if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly()
            }
            runCatching { writer?.close() }
            if (serverProcess === process) serverProcess = null
            processInput = null
            releaseWakeLock()
            setStatus("已停止")
            Handler(Looper.getMainLooper()).post {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }, "BedrockHost-stop").start()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val manager = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BedrockHost:Server").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    private fun setStatus(value: String) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_STATUS, value).apply()
        sendBroadcast(Intent(ACTION_STATE).setPackage(packageName).putExtra(EXTRA_TEXT, value))
    }

    private fun emitLog(value: String) {
        sendBroadcast(Intent(ACTION_LOG).setPackage(packageName).putExtra(EXTRA_TEXT, value))
    }

    private fun startAsForeground() {
        val notification = buildNotification("正在准备服务器")
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(message: String): Notification {
        val stopIntent = Intent(this, ServerService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this, 20, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val icon = android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_pause)
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("基岩服务器")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(icon, "停止", stopPending).build())
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Minecraft 服务端",
                NotificationManager.IMPORTANCE_LOW
            )
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        releaseWakeLock()
        runCatching { processInput?.close() }
        executor.shutdownNow()
        serverProcess?.let { if (it.isAlive) it.destroy() }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.fzdff.bedrockhost.START"
        const val ACTION_STOP = "com.fzdff.bedrockhost.STOP"
        const val ACTION_COMMAND = "com.fzdff.bedrockhost.COMMAND"
        const val ACTION_LOG = "com.fzdff.bedrockhost.LOG"
        const val ACTION_STATE = "com.fzdff.bedrockhost.STATE"
        const val EXTRA_PORT = "port"
        const val EXTRA_HEAP_MB = "heap_mb"
        const val EXTRA_COMMAND = "command"
        const val EXTRA_TEXT = "text"
        const val PREFS = "bedrockhost"
        const val KEY_STATUS = "status"
        private const val CHANNEL_ID = "bedrockhost_server"
        private const val NOTIFICATION_ID = 19132
    }
}
