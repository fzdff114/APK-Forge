package com.fzdff.bedrockhost

import android.content.Context
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile

data class PreparedServer(
    val javaBin: File,
    val javaHome: File,
    val serverJar: File,
    val serverDir: File
)

/**
 * Downloads the ARM64 Android Java 21 runtime and PowerNukkitX on first use.
 * Both archives are checked against their published size and SHA-256 before use.
 * The APK itself does not bundle the server JAR or JRE.
 */
object ServerInstaller {
    private const val PNX_VERSION = "3.0.6"
    private const val PNX_SIZE = 93_876_523L
    private const val PNX_SHA256 = "10822d818c1f2c7d423092a235f3f04bd0eb915b2298b204ed1697d7a0dd9539"
    private const val JRE_SIZE = 45_100_821L
    private const val JRE_SHA256 = "c7f4ad8249091f69995f444b5b330252bd3f1b7ed7ac17794b629300e0008f27"

    private const val PNX_URL =
        "https://github.com/PowerNukkitX/PowerNukkitX/releases/download/3.0.6/powernukkitx.jar"
    private const val JRE_GITEE_URL =
        "https://gitee.com/venti1112/EdgeCubePackage-JRE/releases/download/2026-08-07/jre21-aarch64.ecpkg"
    private const val JRE_GITHUB_URL =
        "https://github.com/venti1112/EdgeCubePackage-JRE/releases/download/2026-08-07/jre21-aarch64.ecpkg"

    fun prepare(
        context: Context,
        port: Int,
        onLog: (String) -> Unit,
        onProgress: (String, Int) -> Unit
    ): PreparedServer {
        require(Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a") {
            "当前服务端运行时只支持 arm64-v8a 手机"
        }
        require(port in 1..65535) { "端口范围必须为 1–65535" }
        val root = File(context.filesDir, "bedrockhost")
        val serverDir = File(root, "server").apply { mkdirs() }
        val runtimeDir = File(root, "runtime/java-21")
        val javaBin = File(runtimeDir, "bin/java")
        val jar = File(serverDir, "powernukkitx.jar")

        if (!javaBin.isFile || !javaBin.canExecute()) {
            installJava21(context, runtimeDir, onLog, onProgress)
        } else {
            onLog("Java 21 ARM64 运行时已存在")
        }

        downloadVerified(
            target = jar,
            label = "PowerNukkitX $PNX_VERSION",
            urls = listOf(
                PNX_URL,
                "https://ghfast.top/" + PNX_URL,
                "https://gh-proxy.com/" + PNX_URL,
                "https://cdn.gh-proxy.com/" + PNX_URL
            ),
            expectedSize = PNX_SIZE,
            expectedSha256 = PNX_SHA256,
            onLog = onLog,
            onProgress = onProgress
        )

        configureServer(serverDir, port)
        return PreparedServer(javaBin, runtimeDir, jar, serverDir)
    }

    private fun installJava21(
        context: Context,
        runtimeDir: File,
        onLog: (String) -> Unit,
        onProgress: (String, Int) -> Unit
    ) {
        val archive = File(context.cacheDir, "jre21-aarch64.ecpkg")
        val staging = File(runtimeDir.parentFile, ".java-21-staging")
        downloadVerified(
            target = archive,
            label = "Java 21 ARM64",
            urls = listOf(
                JRE_GITEE_URL,
                JRE_GITHUB_URL,
                "https://ghfast.top/" + JRE_GITHUB_URL,
                "https://gh-proxy.com/" + JRE_GITHUB_URL
            ),
            expectedSize = JRE_SIZE,
            expectedSha256 = JRE_SHA256,
            onLog = onLog,
            onProgress = onProgress
        )

        staging.deleteRecursively()
        staging.mkdirs()
        var extracted = 0
        val canonicalRoot = staging.canonicalFile
        ZipFile(archive).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name.trimStart('/')
                if (!name.startsWith("aarch64/")) continue
                val relative = name.removePrefix("aarch64/")
                if (relative.isBlank()) continue
                val output = File(staging, relative)
                val canonicalOutput = output.canonicalFile
                if (!canonicalOutput.path.startsWith(canonicalRoot.path + File.separator)) {
                    throw IOException("JRE 压缩包包含越界路径")
                }
                if (entry.isDirectory) {
                    output.mkdirs()
                    continue
                }
                output.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input ->
                    FileOutputStream(output).use { out -> input.copyTo(out, 64 * 1024) }
                }
                extracted++
            }
        }

        val stagedJava = File(staging, "bin/java")
        if (extracted == 0 || !stagedJava.isFile) {
            staging.deleteRecursively()
            archive.delete()
            throw IOException("Java 21 运行时解压不完整")
        }

        val old = File(runtimeDir.parentFile, "java-21.old")
        old.deleteRecursively()
        if (runtimeDir.exists() && !runtimeDir.renameTo(old)) {
            throw IOException("无法备份旧 Java 运行时目录")
        }
        if (!staging.renameTo(runtimeDir)) {
            old.renameTo(runtimeDir)
            throw IOException("无法安装 Java 21 运行时")
        }

        File(runtimeDir, "bin/java").setExecutable(true, false)
        listOf("lib/jexec", "lib/jspawnhelper").forEach { relative ->
            File(runtimeDir, relative).takeIf { it.isFile }?.setExecutable(true, false)
        }
        old.deleteRecursively()
        archive.delete()
        onLog("Java 21 ARM64 安装完成")
        onProgress("Java 21 ARM64", 100)
    }

    private fun downloadVerified(
        target: File,
        label: String,
        urls: List<String>,
        expectedSize: Long,
        expectedSha256: String,
        onLog: (String) -> Unit,
        onProgress: (String, Int) -> Unit
    ) {
        if (target.isFile && target.length() == expectedSize &&
            sha256(target).equals(expectedSha256, ignoreCase = true)
        ) {
            onLog("$label 已存在且校验通过")
            onProgress(label, 100)
            return
        }

        target.parentFile?.mkdirs()
        val partial = File(target.parentFile, target.name + ".part")
        var lastError = "没有可用下载源"

        urls.forEachIndexed { index, url ->
            try {
                partial.delete()
                onLog("下载 $label（来源 " + (index + 1) + "/" + urls.size + "）")
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 20_000
                    readTimeout = 60_000
                    setRequestProperty("User-Agent", "BedrockHost/0.1")
                }

                try {
                    val code = connection.responseCode
                    if (code !in 200..299) throw IOException("HTTP $code")
                    connection.inputStream.use { input ->
                        FileOutputStream(partial).use { output ->
                            val buffer = ByteArray(128 * 1024)
                            var total = 0L
                            var lastPercent = -1
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                total += count
                                val percent = ((total * 100) / expectedSize).toInt().coerceIn(0, 100)
                                if (percent / 5 != lastPercent / 5) {
                                    lastPercent = percent
                                    onProgress(label, percent)
                                }
                            }
                        }
                    }
                } finally {
                    connection.disconnect()
                }

                if (partial.length() != expectedSize) {
                    throw IOException("文件大小不符：收到 " + partial.length() + " 字节")
                }
                val actual = sha256(partial)
                if (!actual.equals(expectedSha256, ignoreCase = true)) {
                    throw IOException("SHA-256 校验失败")
                }

                target.delete()
                if (!partial.renameTo(target)) {
                    partial.copyTo(target, overwrite = true)
                    partial.delete()
                }
                onLog("$label 下载完成，SHA-256 校验通过")
                onProgress(label, 100)
                return
            } catch (error: Exception) {
                lastError = error.message ?: error.javaClass.simpleName
                onLog("$label 下载源失败：" + lastError)
                partial.delete()
            }
        }
        throw IOException("$label 下载失败：" + lastError)
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { byte ->
            "%02x".format(byte.toInt() and 0xff)
        }
    }

    private fun configureServer(serverDir: File, port: Int) {
        val pnx = File(serverDir, "pnx.yml")
        val lines = if (pnx.isFile) pnx.readLines().toMutableList() else mutableListOf<String>()

        patchYamlScalar(lines, listOf("settings"), "port", port.toString())
        patchYamlScalar(lines, listOf("settings"), "ip", "\"0.0.0.0\"")
        patchYamlScalar(lines, listOf("settings"), "xboxAuth", "true")

        // Disable Query so it does not occupy the listener UDP socket.
        // NetherNet then uses TCP signalling and UDP ICE media on the same
        // numeric port, as expected by current Bedrock clients.
        patchYamlScalar(lines, listOf("network-settings"), "enableQuery", "false")
        patchYamlScalar(lines, listOf("network-settings", "nethernet"), "signalingMode", "builtin")
        patchYamlScalar(lines, listOf("network-settings", "nethernet"), "udpPort", "0")

        pnx.writeText(lines.joinToString("\n") + "\n")
    }

    private fun patchYamlScalar(
        lines: MutableList<String>,
        parentPath: List<String>,
        key: String,
        value: String
    ) {
        // Ensure every parent section exists; absent fields retain PNX defaults.
        var prefix = emptyList<String>()
        for (section in parentPath) {
            val fullPath = prefix + section
            if (findYamlSection(lines, fullPath) < 0) {
                if (lines.isNotEmpty() && lines.last().isNotBlank()) lines.add("")
                lines.add(" ".repeat(prefix.size * 2) + section + ":")
            }
            prefix = fullPath
        }

        val sectionIndex = findYamlSection(lines, parentPath)
        if (sectionIndex < 0) throw IOException("无法创建 PNX 配置节：" + parentPath.joinToString("."))

        val sectionIndent = (parentPath.size - 1) * 2
        val expectedIndent = sectionIndent + 2
        val scalarRegex = Regex("^(\\\\s*)" + Regex.escape(key) + "\\\\s*:.*$")
        var targetIndex = -1
        var insertIndex = sectionIndex + 1

        while (insertIndex < lines.size) {
            val line = lines[insertIndex]
            if (line.isNotBlank() && !line.trimStart().startsWith("#")) {
                val indent = line.takeWhile { it == ' ' }.length
                if (indent <= sectionIndent) break
                if (indent == expectedIndent && scalarRegex.matches(line)) {
                    targetIndex = insertIndex
                    break
                }
            }
            insertIndex++
        }

        val newLine = " ".repeat(expectedIndent) + key + ": " + value
        if (targetIndex >= 0) {
            lines[targetIndex] = newLine
        } else {
            lines.add(insertIndex, newLine)
        }
    }

    private fun findYamlSection(lines: List<String>, path: List<String>): Int {
        val stack = mutableListOf<Pair<Int, String>>()
        val regex = Regex("^(\\\\s*)([A-Za-z0-9_-]+):\\\\s*(.*)$")
        for (index in lines.indices) {
            val line = lines[index]
            if (line.isBlank() || line.trimStart().startsWith("#")) continue
            val match = regex.matchEntire(line) ?: continue
            val indent = match.groupValues[1].length
            val name = match.groupValues[2]
            val value = match.groupValues[3]
            while (stack.isNotEmpty() && stack.last().first >= indent) stack.removeAt(stack.lastIndex)
            val parent = stack.map { it.second }
            if (parent == path.dropLast(1) && name == path.last() && value.isBlank()) {
                return index
            }
            if (value.isBlank()) stack.add(indent to name)
        }
        return -1
    }

}
