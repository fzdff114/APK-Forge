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
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.net.Inet4Address
import java.net.NetworkInterface

class MainActivity : Activity() {
    private lateinit var statusView: TextView
    private lateinit var statusDot: View
    private lateinit var addressView: TextView
    private lateinit var portInput: EditText
    private lateinit var heapInput: EditText
    private lateinit var commandInput: EditText
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView

    private val backgroundColor = Color.rgb(12, 18, 30)
    private val cardColor = Color.rgb(22, 31, 48)
    private val fieldColor = Color.rgb(14, 22, 36)
    private val textColor = Color.rgb(239, 244, 252)
    private val secondaryColor = Color.rgb(151, 164, 184)
    private val accentColor = Color.rgb(75, 211, 151)
    private val borderColor = Color.rgb(47, 63, 86)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val value = intent?.getStringExtra(ServerService.EXTRA_TEXT).orEmpty()
            when (intent?.action) {
                ServerService.ACTION_LOG -> appendLog(value)
                ServerService.ACTION_STATE -> updateStatus(value)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = backgroundColor
        window.navigationBarColor = backgroundColor
        window.decorView.systemUiVisibility = 0
        buildUi()
        updateStatus(
            getSharedPreferences(ServerService.PREFS, MODE_PRIVATE)
                .getString(ServerService.KEY_STATUS, "未启动") ?: "未启动"
        )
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
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(backgroundColor)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(28))
            setBackgroundColor(backgroundColor)
        }
        scroll.addView(root)
        setContentView(scroll)

        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brandBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        brandBlock.addView(label("BEDROCK HOST", 11f, accentColor, true))
        brandBlock.addView(label("基岩服务器", 25f, textColor, true).apply {
            setPadding(0, dp(3), 0, 0)
        })
        brandRow.addView(brandBlock)
        brandRow.addView(pill("国际版 · 第一阶段", accentColor, Color.rgb(20, 55, 48)))
        root.addView(brandRow, margin(bottom = 16))

        val statusCard = card()
        val statusHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        statusDot = View(this).apply {
            background = circle(Color.rgb(126, 143, 164))
        }
        statusHeader.addView(statusDot, LinearLayout.LayoutParams(dp(9), dp(9)))
        statusView = label("未启动", 17f, textColor, true).apply {
            setPadding(dp(9), 0, 0, 0)
        }
        statusHeader.addView(statusView, LinearLayout.LayoutParams(0, -2, 1f))
        statusHeader.addView(pill("NetherNet", Color.rgb(119, 178, 255), Color.rgb(31, 48, 73)))
        statusCard.addView(statusHeader)
        addressView = label("正在读取手机局域网地址…", 12f, secondaryColor, false).apply {
            setPadding(0, dp(12), 0, 0)
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        statusCard.addView(addressView)
        root.addView(statusCard, margin(bottom = 16))

        root.addView(sectionTitle("服务器设置", "监听 TCP + UDP"), margin(bottom = 9))
        val settingsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val portCard = card().apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                rightMargin = dp(7)
            }
        }
        portCard.addView(label("服务端口", 12f, secondaryColor, false))
        portInput = field("19132", InputType.TYPE_CLASS_NUMBER)
        portCard.addView(portInput, margin(top = 8))
        portCard.addView(label("TCP 信令 / UDP 媒体", 10f, secondaryColor, false).apply {
            setPadding(0, dp(6), 0, 0)
        })
        settingsRow.addView(portCard)

        val memoryCard = card().apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                leftMargin = dp(7)
            }
        }
        memoryCard.addView(label("Java 内存", 12f, secondaryColor, false))
        heapInput = field("2048", InputType.TYPE_CLASS_NUMBER)
        memoryCard.addView(heapInput, margin(top = 8))
        memoryCard.addView(label("建议 2048 MB · 范围 1024–3072", 10f, secondaryColor, false).apply {
            setPadding(0, dp(6), 0, 0)
        })
        settingsRow.addView(memoryCard)
        root.addView(settingsRow, margin(bottom = 16))

        root.addView(sectionTitle("服务器控制", "后台运行时请勿强制结束应用"), margin(bottom = 9))
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        actions.addView(actionButton("启动国际版服务器", accentColor, Color.rgb(8, 33, 29)) {
            startServer()
        }, LinearLayout.LayoutParams(0, dp(52), 1.35f).apply {
            rightMargin = dp(6)
        })
        actions.addView(actionButton("停止", Color.rgb(38, 51, 70), textColor) {
            sendAction(ServerService.ACTION_STOP)
            updateStatus("正在停止")
        }, LinearLayout.LayoutParams(0, dp(52), 0.65f).apply {
            leftMargin = dp(6)
        })
        root.addView(actions, margin(bottom = 10))

        root.addView(actionButton("检测本机 NetherNet TCP / UDP 端口", Color.rgb(28, 43, 64), Color.rgb(185, 211, 242)) {
            testPort()
        }, LinearLayout.LayoutParams(-1, dp(46)).apply {
            bottomMargin = dp(18)
        })

        root.addView(actionButton("设置后台保活 / 解除电池优化", Color.rgb(30, 45, 62), Color.rgb(199, 218, 241)) {
            requestBackgroundRuntime()
        }, LinearLayout.LayoutParams(-1, dp(44)).apply {
            bottomMargin = dp(6)
        })
        root.addView(label("保持前台服务通知常驻；建议允许忽略电池优化。关闭管理界面不会停止服务器。", 10.5f, secondaryColor, false).apply {
            setPadding(dp(2), 0, dp(2), dp(16))
            setLineSpacing(dp(2).toFloat(), 1f)
        })

        root.addView(sectionTitle("控制台", "发送游戏管理命令"), margin(bottom = 9))
        val commandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        commandInput = field("", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS).apply {
            hint = "例如：list、time set day"
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                rightMargin = dp(8)
            }
        }
        commandRow.addView(commandInput)
        commandRow.addView(actionButton("发送", Color.rgb(38, 58, 84), textColor) {
            sendConsoleCommand()
        }, LinearLayout.LayoutParams(dp(82), dp(48)))
        root.addView(commandRow, margin(bottom = 16))

        val logHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        logHeader.addView(sectionTitle("运行日志", "实时输出"), LinearLayout.LayoutParams(0, -2, 1f))
        logHeader.addView(pill("LIVE", accentColor, Color.rgb(20, 55, 48)))
        root.addView(logHeader, margin(bottom = 8))

        val logCard = card().apply {
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        logScroll = ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(Color.rgb(8, 13, 23))
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        logView = TextView(this).apply {
            text = "BedrockHost 已就绪\n等待启动服务端…"
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.rgb(202, 218, 237))
            setLineSpacing(dp(3).toFloat(), 1f)
            setTextIsSelectable(true)
        }
        logScroll.addView(logView)
        logCard.addView(logScroll, LinearLayout.LayoutParams(-1, dp(270)))
        root.addView(logCard)

        root.addView(label("国际版基岩服务端 · PowerNukkitX 3.0.6", 10f, secondaryColor, false).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        })
    }

    private fun startServer() {
        val port = portInput.text.toString().toIntOrNull()
        val heap = heapInput.text.toString().toIntOrNull()
        if (port == null || port !in 1..65535) {
            appendLog("端口设置无效：请输入 1–65535")
            return
        }
        if (heap == null || heap !in 1024..3072) {
            appendLog("内存设置无效：请输入 1024–3072 MB")
            return
        }

        updateAddresses()
        updateStatus("正在准备")
        appendLog("提交启动请求：TCP/UDP $port，Java 最大内存 ${heap} MB")
        val intent = Intent(this, ServerService::class.java)
            .setAction(ServerService.ACTION_START)
            .putExtra(ServerService.EXTRA_PORT, port)
            .putExtra(ServerService.EXTRA_HEAP_MB, heap)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
    }

    private fun sendAction(action: String) {
        startService(Intent(this, ServerService::class.java).setAction(action))
    }

    private fun sendConsoleCommand() {
        val command = commandInput.text.toString().trim()
        if (command.isEmpty()) return
        val intent = Intent(this, ServerService::class.java)
            .setAction(ServerService.ACTION_COMMAND)
            .putExtra(ServerService.EXTRA_COMMAND, command)
        startService(intent)
        appendLog("> $command")
        commandInput.setText("")
    }

    private fun testPort() {
        val port = portInput.text.toString().toIntOrNull() ?: 19132
        appendLog("检测 127.0.0.1:$port 的 NetherNet TCP 信令与 UDP STUN 媒体端口…")
        Thread {
            val result = NetherNetProbe.check("127.0.0.1", port)
            runOnUiThread {
                appendLog("TCP 信令：" + if (result.tcp) "响应正常" else "未响应")
                appendLog("UDP STUN：" + if (result.udp) "响应正常" else "未响应")
                if (result.tcp && result.udp) {
                    updateStatus("NetherNet 端口检测通过")
                } else {
                    appendLog("本机端口检测未全部通过，请查看上方服务端日志。")
                }
            }
        }.start()
    }

    private fun requestBackgroundRuntime() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            Toast.makeText(this, "当前 Android 版本不需要此设置", Toast.LENGTH_SHORT).show()
            return
        }

        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        if (powerManager.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, "已允许应用忽略电池优化", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            val request = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:" + packageName)
            }
            startActivity(request)
        } catch (_: Exception) {
            runCatching {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }.onFailure {
                Toast.makeText(this, "请在系统电池设置中将本应用设为不限制", Toast.LENGTH_LONG).show()
            }
        }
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

        val port = portInput.text.toString().ifBlank { "19132" }
        addressView.text = if (addresses.isEmpty()) {
            "连接地址将在连接 Wi-Fi 后显示\n游戏端口：$port · TCP + UDP"
        } else {
            "局域网地址：${addresses.joinToString("  ·  ")}\n游戏端口：$port · TCP + UDP"
        }
    }

    private fun updateStatus(value: String) {
        statusView.text = value
        val running = value.contains("运行中") || value.contains("检测通过") || value.contains("响应正常")
        val starting = value.contains("正在")
        val color = when {
            running -> accentColor
            starting -> Color.rgb(255, 193, 92)
            value.contains("失败") || value.contains("退出") -> Color.rgb(255, 111, 111)
            else -> Color.rgb(126, 143, 164)
        }
        statusDot.background = circle(color)
    }

    private fun appendLog(line: String) {
        val previous = logView.text.toString().lines()
        logView.text = (previous + line).takeLast(220).joinToString("\n")
        logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(14), dp(14), dp(14))
        background = rounded(cardColor, 17, borderColor)
    }

    private fun sectionTitle(title: String, detail: String): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(label(title, 15f, textColor, true), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(label(detail, 10.5f, secondaryColor, false))
        return row
    }

    private fun field(value: String, inputTypeValue: Int): EditText {
        return EditText(this).apply {
            setSingleLine(true)
            inputType = inputTypeValue
            setText(value)
            textSize = 16f
            setTextColor(textColor)
            setHintTextColor(Color.rgb(99, 115, 138))
            setPadding(dp(12), 0, dp(12), 0)
            background = rounded(fieldColor, 11, borderColor)
        }
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun pill(value: String, foreground: Int, backgroundColor: Int): TextView =
        label(value, 10f, foreground, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = rounded(backgroundColor, 30)
        }

    private fun actionButton(
        value: String,
        backgroundColor: Int,
        foreground: Int,
        click: () -> Unit
    ): TextView = label(value, 13f, foreground, true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = rounded(backgroundColor, 13, if (backgroundColor == accentColor) accentColor else borderColor)
        isClickable = true
        isFocusable = true
        setOnClickListener { click() }
    }

    private fun circle(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    private fun rounded(color: Int, radius: Int, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun margin(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(top)
            bottomMargin = dp(bottom)
        }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
