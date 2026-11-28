package com.fzdff.bedrockhost

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.net.Inet4Address
import java.net.NetworkInterface

class MainActivity : Activity() {
    private lateinit var statusView: TextView
    private lateinit var addressView: TextView
    private lateinit var portInput: EditText
    private lateinit var heapInput: EditText
    private lateinit var commandInput: EditText
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val value = intent?.getStringExtra(ServerService.EXTRA_TEXT).orEmpty()
            when (intent?.action) {
                ServerService.ACTION_LOG -> appendLog(value)
                ServerService.ACTION_STATE -> statusView.text = "状态：" + value
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        statusView.text = "状态：" + getSharedPreferences(ServerService.PREFS, MODE_PRIVATE)
            .getString(ServerService.KEY_STATUS, "未启动")
        updateAddresses()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 19132)
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(ServerService.ACTION_LOG)
            addAction(ServerService.ACTION_STATE)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(receiver, filter)
        }
    }

    override fun onStop() {
        runCatching { unregisterReceiver(receiver) }
        super.onStop()
    }

    private fun buildUi() {
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(24))
            setBackgroundColor(Color.rgb(244, 246, 250))
        }
        scroll.addView(root)
        setContentView(scroll)

        val title = TextView(this).apply {
            text = "基岩服务器"
            textSize = 26f
            setTextColor(Color.rgb(24, 34, 54))
            typeface = Typeface.DEFAULT_BOLD
        }
        root.addView(title)

        val subtitle = TextView(this).apply {
            text = "Android 本机国际版 Bedrock Server · PowerNukkitX 3.0.6"
            textSize = 13f
            setTextColor(Color.rgb(94, 105, 124))
            setPadding(0, dp(5), 0, dp(14))
        }
        root.addView(subtitle)

        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded("#FFFFFF", 14)
        }
        statusView = TextView(this).apply {
            text = "状态：未启动"
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(27, 42, 67))
        }
        addressView = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.rgb(75, 90, 112))
            setPadding(0, dp(8), 0, 0)
        }
        statusCard.addView(statusView)
        statusCard.addView(addressView)
        root.addView(statusCard, marginParams(top = 4, bottom = 14))

        addLabel(root, "服务端端口（UDP）")
        portInput = EditText(this).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_NUMBER
            setText("19132")
            textSize = 16f
            setPadding(dp(12), 0, dp(12), 0)
            background = rounded("#FFFFFF", 10)
        }
        root.addView(portInput, LinearLayout.LayoutParams(-1, dp(48)))

        addLabel(root, "Java 最大内存（MB）")
        heapInput = EditText(this).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_NUMBER
            setText("1024")
            textSize = 16f
            setPadding(dp(12), 0, dp(12), 0)
            background = rounded("#FFFFFF", 10)
        }
        root.addView(heapInput, LinearLayout.LayoutParams(-1, dp(48)))

        root.addView(makeButton("初始化并启动国际版服务器") { startServer() }, marginParams(top = 14, bottom = 6))
        root.addView(makeButton("停止服务器") { sendAction(ServerService.ACTION_STOP) }, marginParams(bottom = 6))
        root.addView(makeButton("检测本机 UDP / RakNet 端口") { testPort() }, marginParams(bottom = 14))

        addLabel(root, "控制台命令")
        commandInput = EditText(this).apply {
            hint = "例如：list、time set day、stop"
            setSingleLine(true)
            textSize = 14f
            setPadding(dp(12), 0, dp(12), 0)
            background = rounded("#FFFFFF", 10)
        }
        root.addView(commandInput, LinearLayout.LayoutParams(-1, dp(48)))
        root.addView(makeButton("发送命令") {
            val command = commandInput.text.toString().trim()
            if (command.isNotEmpty()) {
                val intent = Intent(this, ServerService::class.java)
                    .setAction(ServerService.ACTION_COMMAND)
                    .putExtra(ServerService.EXTRA_COMMAND, command)
                startService(intent)
                commandInput.setText("")
            }
        }, marginParams(top = 6, bottom = 14))

        addLabel(root, "服务端日志")
        logScroll = ScrollView(this).apply {
            background = rounded("#101827", 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        logView = TextView(this).apply {
            text = "等待启动。首次初始化将下载 Java 21（约 45 MB）和 PowerNukkitX（约 94 MB）。"
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.rgb(222, 230, 242))
        }
        logScroll.addView(logView)
        root.addView(logScroll, LinearLayout.LayoutParams(-1, dp(280)))
    }

    private fun startServer() {
        val port = portInput.text.toString().toIntOrNull()
        val heap = heapInput.text.toString().toIntOrNull()
        if (port == null || port !in 1..65535) {
            appendLog("端口必须在 1–65535 之间")
            return
        }
        if (heap == null || heap !in 512..2048) {
            appendLog("内存请设置为 512–2048 MB")
            return
        }
        val intent = Intent(this, ServerService::class.java)
            .setAction(ServerService.ACTION_START)
            .putExtra(ServerService.EXTRA_PORT, port)
            .putExtra(ServerService.EXTRA_HEAP_MB, heap)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
    }

    private fun sendAction(action: String) {
        startService(Intent(this, ServerService::class.java).setAction(action))
    }

    private fun testPort() {
        val port = portInput.text.toString().toIntOrNull() ?: 19132
        appendLog("正在向 127.0.0.1:$port 发送 RakNet Unconnected Ping…")
        Thread {
            val result = BedrockProbe.ping("127.0.0.1", port)
            runOnUiThread {
                if (result != null) {
                    appendLog("端口检测通过：$result（UDP $port）")
                    statusView.text = "状态：本机 RakNet 端口响应正常"
                } else {
                    appendLog("尚未收到 RakNet Pong。确认服务端已启动，并检查日志中的端口绑定错误。")
                }
            }
        }.start()
    }

    private fun updateAddresses() {
        val addresses = runCatching {
            val all = NetworkInterface.getNetworkInterfaces()
            val result = mutableListOf<String>()
            while (all.hasMoreElements()) {
                val network = all.nextElement()
                if (!network.isUp || network.isLoopback) continue
                val found = network.inetAddresses
                while (found.hasMoreElements()) {
                    val address = found.nextElement()
                    if (address is Inet4Address && !address.isLoopbackAddress) {
                        result.add(address.hostAddress ?: "")
                    }
                }
            }
            result.distinct().filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
        addressView.text = if (addresses.isEmpty()) {
            "连接地址：启动后检查手机 Wi-Fi / 局域网地址"
        } else {
            "手机局域网地址：" + addresses.joinToString("、") + "\nBedrock 端口：19132 / UDP"
        }
    }

    private fun appendLog(line: String) {
        val previous = logView.text.toString().lines()
        logView.text = (previous + line).takeLast(180).joinToString("\n")
        logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun addLabel(parent: LinearLayout, value: String) {
        parent.addView(TextView(this).apply {
            text = value
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(49, 61, 81))
            setPadding(0, dp(10), 0, dp(6))
        })
    }

    private fun makeButton(value: String, click: () -> Unit): Button {
        return Button(this).apply {
            text = value
            textSize = 14f
            setOnClickListener { click() }
        }
    }

    private fun marginParams(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(top)
            bottomMargin = dp(bottom)
        }
    }

    private fun rounded(color: String, radius: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(color))
            cornerRadius = dp(radius).toFloat()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
