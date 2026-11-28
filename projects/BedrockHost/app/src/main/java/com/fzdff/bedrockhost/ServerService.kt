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

/**
 * The server is owned by this foreground service, not by MainActivity.
 * Closing the Activity or removing its recent-task card does not stop the server.
 * Android may recreate this service after a normal process reclaim because it
 * returns START_STICKY and restores the saved launch configuration.
 */
class ServerService : Service() {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var serverProcess: Process? = null
    @Volatile private var processInput: BufferedWriter? = null
    @Volatile private var launching = false
    @Volatile private var stopping = false
    @Volatile private var restartAttempts = 0
    @Volatile private var serverPort = 19132
    @Volatile private var serverHeapMb = 2048

    private var wakeLock: PowerManager.WakeLock? = null
    private var foregroundStarted = false
    private var restartRunnable: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (launching || serverProcess?.isAlive == true) {
                    emitLog("服务端已经运行或正在准备；如需更改端口，请先停止服务器")
                    return START_STICKY
                }
                serverPort = intent.getIntExtra(EXTRA_PORT, 19132)
                serverHeapMb = intent.getIntExtra(EXTRA_HEAP_MB, 2048)
                persistLaunchSettings()
                stopping = false
                restartAttempts = 0
                cancelScheduledRestart()
                startAsForeground("正在准备国际版服务器")
                acquireWakeLock()
                executor.execute { launchServer(serverPort, serverHeapMb) }
            }

            ACTION_STOP -> {
                stopping = true
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putBoolean(KEY_DESIRED_RUNNING, false)
                    .apply()
                cancelScheduledRestart()
                stopServer()
                return START_NOT_STICKY
            }

            ACTION_COMMAND -> {
                val command = intent.getStringExtra(EXTRA_COMMAND).orEmpty()
                if (serverProcess?.isAlive == true) {
                    sendCommand(command)
                } else if (isDesiredRunning()) {
                    serverPort = savedPort()
                    serverHeapMb = savedHeap()
                    stopping = false
                    startAsForeground("正在恢复服务器")
                    acquireWakeLock()
                    executor.execute { launchServer(serverPort, serverHeapMb) }
                    emitLog("服务端进程暂不可用，已安排恢复")
                } else {
                    emitLog("当前没有运行中的服务端")
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
            }

            else -> {
                // Android can call onStartCommand with a null Intent after a START_STICKY restart.
                if (isDesiredRunning()) {
                    serverPort = savedPort()
                    serverHeapMb = savedHeap()
                    stopping = false
                    startAsForeground("Android 正在恢复服务器")
                    acquireWakeLock()
                    executor.execute { launchServer(serverPort, serverHeapMb) }
                    emitLog("收到系统恢复请求，按上次保存的端口和内存配置重新开服")
                } else {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
            }
        }
        return START_STICKY
    }

    private fun persistLaunchSettings() {
        val saved = getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putInt(KEY_PORT, serverPort)
            .putInt(KEY_HEAP_MB, serverHeapMb)
            .putBoolean(KEY_DESIRED_RUNNING, true)
            .commit()
        if (!saved) {
            emitLog("警告：服务器启动配置未能写入磁盘，系统重建服务时可能无法恢复上次配置")
        }
    }

    private fun savedPort(): Int =
        getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_PORT, 19132)

    private fun savedHeap(): Int =
        getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_HEAP_MB, 2048)

    private fun isDesiredRunning(): Boolean =
        getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_DESIRED_RUNNING, false) && !stopping

    private fun launchServer(port: Int, heapMb: Int) {
        if (!isDesiredRunning()) {
            mainHandler.post { finishServiceIfIdle() }
            return
        }
        if (launching || serverProcess?.isAlive == true) {
            emitLog("启动请求已忽略：服务端进程正在运行")
            return
        }

        launching = true
        acquireWakeLock()
        setStatus("正在检查端口")
        emitLog("检查 TCP $port 和 UDP $port 是否可用")

        try {
            PortAvailability.requireAvailable(port)
            if (!isDesiredRunning()) return

            setStatus("正在准备运行环境")
            val prepared = ServerInstaller.prepare(
                this,
                port,
                onLog = ::emitLog,
                onProgress = { name, percent ->
                    emitLog("[$name] $percent%")
                }
            )
            if (!isDesiredRunning()) return

            checkJavaRuntime(prepared.javaBin, prepared.javaHome, prepared.serverDir)
            if (!isDesiredRunning()) return

            val safeHeap = heapMb.coerceIn(1024, 3072)
            val nativeLibrary = java.io.File(applicationInfo.nativeLibraryDir, "libdatachannel-java.so")
            if (!nativeLibrary.isFile) {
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
                "--add-opens=java.base/java.net=ALL-UNNAMED",
                "--enable-native-access=ALL-UNNAMED",
                "-Dlibdatachannel.native.datachannel-java.path=" + nativeLibrary.absolutePath,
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
            setStatus("服务器进程已启动，正在验证 TCP/UDP 端口")
            updateNotification("正在启动 · TCP/UDP " + port)
            emitLog("PowerNukkitX 已启动；等待 NetherNet TCP 信令和 UDP 媒体响应")

            startProcessLogReader(process, port, safeHeap)
            startPortMonitor(process, port)
        } catch (error: Exception) {
            releaseWakeLock()
            val message = error.message ?: error.javaClass.simpleName
            emitLog("启动失败：" + message)
            setStatus("启动失败：" + message.take(70))
            updateNotification("启动失败 · 打开管理界面查看日志")
        } finally {
            launching = false
            if (!isDesiredRunning()) {
                mainHandler.post { finishServiceIfIdle() }
            }
        }
    }

    private fun startProcessLogReader(process: Process, port: Int, heapMb: Int) {
        Thread({
            try {
                BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        emitLog(line)
                        if (line.contains("NetherNet signalling listening", ignoreCase = true)) {
                            setStatus("NetherNet 信令已监听，正在检查 UDP")
                        } else if (line.contains("Done (", ignoreCase = true) ||
                            line.contains("Server started", ignoreCase = true)
                        ) {
                            emitLog("服务端初始化完成，正在执行 TCP/UDP 实际探测")
                        }
                    }
                }
            } catch (error: Exception) {
                emitLog("读取服务端日志失败：" + (error.message ?: "未知错误"))
            }

            val exitCode = runCatching { process.waitFor() }.getOrDefault(-1)
            if (serverProcess === process) {
                serverProcess = null
                processInput = null
            }
            emitLog("服务端进程退出，代码：" + exitCode)

            if (isDesiredRunning()) {
                val delay = nextRestartDelay()
                releaseWakeLock()
                setStatus("服务异常退出 · " + (delay / 1000) + " 秒后自动重启")
                updateNotification("服务异常退出 · " + (delay / 1000) + " 秒后恢复")
                scheduleRestart(port, heapMb, delay)
            } else {
                releaseWakeLock()
                setStatus("已停止")
                mainHandler.post { finishServiceIfIdle() }
            }
        }, "BedrockHost-log-reader").start()
    }

    private fun startPortMonitor(process: Process, port: Int) {
        Thread({
            repeat(45) {
                if (!process.isAlive || !isDesiredRunning()) return@Thread

                val result = NetherNetProbe.check("127.0.0.1", port, 1200)
                if (result.tcp && result.udp) {
                    restartAttempts = 0
                    setStatus("服务器运行中 · TCP/UDP 均已响应")
                    updateNotification("服务器运行中 · TCP/UDP " + port)
                    emitLog("端口验收通过：TCP 信令和 UDP STUN 均有响应")
                    return@Thread
                }
                Thread.sleep(1000)
            }

            if (process.isAlive && isDesiredRunning()) {
                setStatus("服务端进程运行中 · 端口尚未全部通过")
                emitLog("端口探测超时：请检查 PNX 日志、NetherNet 初始化和系统网络限制")
            }
        }, "BedrockHost-port-monitor").start()
    }

    private fun nextRestartDelay(): Long {
        val attempt = (restartAttempts + 1).coerceAtMost(4)
        restartAttempts = attempt
        return (5_000L shl (attempt - 1)).coerceAtMost(30_000L)
    }

    private fun scheduleRestart(port: Int, heapMb: Int, delayMs: Long) {
        mainHandler.post {
            if (!isDesiredRunning() || restartRunnable != null) return@post
            restartRunnable = Runnable {
                restartRunnable = null
                if (isDesiredRunning()) {
                    acquireWakeLock()
                    executor.execute { launchServer(port, heapMb) }
                }
            }
            mainHandler.postDelayed(restartRunnable!!, delayMs)
        }
    }

    private fun cancelScheduledRestart() {
        mainHandler.post {
            restartRunnable?.let { mainHandler.removeCallbacks(it) }
            restartRunnable = null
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
        if (command.trim().equals("stop", ignoreCase = true)) {
            stopping = true
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putBoolean(KEY_DESIRED_RUNNING, false)
                .commit()
            cancelScheduledRestart()
        }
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
            if (launching) {
                emitLog("正在停止初始化；初始化任务结束后不会再启动服务端")
                return
            }
            releaseWakeLock()
            setStatus("已停止")
            finishServiceIfIdle()
            return
        }

        setStatus("正在停止")
        updateNotification("正在安全停止服务器")
        emitLog("正在向服务端发送 stop 命令")
        Thread({
            runCatching {
                if (writer != null) synchronized(writer) {
                    writer.write("stop")
                    writer.newLine()
                    writer.flush()
                }
            }
            if (!process.waitFor(20, TimeUnit.SECONDS)) {
                emitLog("服务端没有在 20 秒内退出，正在结束服务端进程")
                process.destroy()
                if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly()
            }
            runCatching { writer?.close() }
            if (serverProcess === process) serverProcess = null
            processInput = null
            releaseWakeLock()
            setStatus("已停止")
            mainHandler.post { finishServiceIfIdle() }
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

    private fun finishServiceIfIdle() {
        if (isDesiredRunning() || launching || serverProcess?.isAlive == true) return
        releaseWakeLock()
        foregroundStarted = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun setStatus(value: String) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_STATUS, value).apply()
        sendBroadcast(Intent(ACTION_STATE).setPackage(packageName).putExtra(EXTRA_TEXT, value))
        updateNotification(value)
    }

    private fun emitLog(value: String) {
        sendBroadcast(Intent(ACTION_LOG).setPackage(packageName).putExtra(EXTRA_TEXT, value))
    }

    private fun startAsForeground(message: String) {
        val notification = buildNotification(message)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        foregroundStarted = true
    }

    private fun updateNotification(message: String) {
        if (!foregroundStarted) return
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(message.take(120)))
    }

    private fun buildNotification(message: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val openPending = PendingIntent.getActivity(
            this, 10, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, ServerService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this, 20, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val icon = android.graphics.drawable.Icon.createWithResource(
            this,
            android.R.drawable.ic_media_pause
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("基岩服务器 · 后台运行")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(icon, "停止服务器", stopPending).build())
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Minecraft 服务端常驻运行",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "服务器运行期间保持通知常驻，关闭管理界面不会停止服务器"
                setShowBadge(false)
            }
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(channel)
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Do not stop the foreground server when the user swipes away the Activity task.
        if (isDesiredRunning()) {
            emitLog("管理界面已从最近任务移除；前台服务器服务继续运行")
            updateNotification("后台运行中 · 关闭管理界面不会停止服务器")
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        cancelScheduledRestart()
        releaseWakeLock()
        runCatching { processInput?.close() }
        if (!isDesiredRunning()) {
            serverProcess?.let { if (it.isAlive) it.destroy() }
        }
        executor.shutdownNow()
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
        const val KEY_PORT = "server_port"
        const val KEY_HEAP_MB = "server_heap_mb"
        const val KEY_DESIRED_RUNNING = "desired_running"
        private const val CHANNEL_ID = "bedrockhost_server"
        private const val NOTIFICATION_ID = 19132
    }
}
