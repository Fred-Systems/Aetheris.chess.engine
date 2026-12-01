package com.fredsystems.aetheris.engine.process

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Installs and runs the official Stockfish Android UCI binary.
 * The release metadata is resolved at install time so the app always offers
 * the latest stable release rather than a hard-coded engine version.
 */
class StockfishEngine(private val context: Context) {
    private val engineRoot = File(context.filesDir, "engines/stockfish").apply { mkdirs() }
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var outputQueue: LinkedBlockingQueue<String>? = null
    private val recentOutput = ArrayDeque<String>()
    @Volatile private var ready = false

    fun isInstalled(): Boolean = findBinary() != null
    fun installedVersion(): String = packagedVersion()
        .ifBlank { File(engineRoot, "version.txt").takeIf { it.exists() }?.readText()?.trim().orEmpty() }

    private fun packagedBinary(): File? =
        File(context.applicationInfo.nativeLibraryDir, "libstockfish.so")
            .takeIf { it.isFile && it.canExecute() && isElf(it) }

    private fun packagedVersion(): String =
        runCatching { context.assets.open("stockfish-version.txt").bufferedReader().use { it.readText().trim() } }
            .getOrDefault("")

    suspend fun installLatest(onProgress: (String) -> Unit = {}): String = withContext(Dispatchers.IO) {
        val bundled = packagedBinary()
        if (bundled != null) {
            val version = packagedVersion().ifBlank { "Bundled Stockfish" }
            onProgress("Testing bundled Stockfish $version…")
            try {
                start(bundled)
                send("position fen rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")
                send("go depth 2 movetime 500")
                var move: String? = null
                while (move == null) {
                    val line = nextLine(10000)
                    if (line.startsWith("bestmove ")) move = line.trim().split(Regex("\\s+")).getOrNull(1)
                }
                if (move == null || !move.matches(Regex("[a-h][1-8][a-h][1-8][qrbn]?"))) {
                    error("Bundled Stockfish failed its legal-move startup test. Output: ${diagnosticOutput()}")
                }
            } finally {
                stop()
            }
            onProgress("Stockfish $version passed its startup test and is ready")
            return@withContext version
        }
        onProgress("Checking the latest official Stockfish release…")
        val release = getJson("https://api.github.com/repos/official-stockfish/Stockfish/releases/latest")
        val tag = release.optString("tag_name").ifBlank { error("Stockfish release did not include a version tag") }
        val assets = release.optJSONArray("assets") ?: error("No Stockfish release assets were found")
        val abi = Build.SUPPORTED_ABIS.firstOrNull { it == "arm64-v8a" || it == "armeabi-v7a" }
            ?: error("This device does not have a supported ARM Android ABI")
        val wanted = if (abi == "arm64-v8a") "stockfish-android-arm64-universal.tar.gz" else "stockfish-android-armv7-neon.tar.gz"
        var downloadUrl: String? = null
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            if (asset.optString("name") == wanted) {
                downloadUrl = asset.optString("browser_download_url")
                break
            }
        }
        val source = downloadUrl ?: error("The latest Stockfish release has no $abi Android build")
        val staging = File(engineRoot, "install.tmp").apply { deleteRecursively(); mkdirs() }
        val archive = File(engineRoot, "stockfish-download.tmp")
        try {
            onProgress("Downloading Stockfish $tag for $abi…")
            val connection = (URL(source).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 60000
                setRequestProperty("User-Agent", "Aetheris-Android")
            }
            connection.inputStream.use { input -> FileOutputStream(archive).use { output -> input.copyTo(output) } }
            connection.disconnect()
            onProgress("Installing Stockfish $tag…")
            extractTarGz(archive, staging)
            val binary = staging.walkTopDown().firstOrNull { file ->
                file.isFile && runCatching { FileInputStream(file).use { input -> input.read() == 0x7f && input.read() == 0x45 && input.read() == 0x4c && input.read() == 0x46 } }.getOrDefault(false)
            } ?: error("The Android Stockfish archive did not contain an executable")
            binary.setExecutable(true, true)
            onProgress("Checking Stockfish can start and return a legal move…")
            try {
                start(binary)
                send("position fen rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")
                send("go depth 2 movetime 500")
                var selfTestMove: String? = null
                while (selfTestMove == null) {
                    val line = nextLine(10000)
                    if (line.startsWith("bestmove ")) selfTestMove = line.trim().split(Regex("\\s+")).getOrNull(1)
                }
                val checkedMove = selfTestMove ?: error("Stockfish did not return a move during its startup test")
                if (checkedMove.length < 4 || checkedMove == "(none)") error("Stockfish did not pass its legal-move startup test")
            } finally {
                stop()
            }
            val installed = File(engineRoot, "current")
            installed.deleteRecursively()
            if (!staging.renameTo(installed)) error("Could not finish installing Stockfish")
            val installedBinary = installed.walkTopDown().firstOrNull { it.isFile && runCatching { FileInputStream(it).use { input -> input.read() == 0x7f && input.read() == 0x45 && input.read() == 0x4c && input.read() == 0x46 } }.getOrDefault(false) }
                ?: error("Installed Stockfish executable could not be located")
            installedBinary.setExecutable(true, true)
            File(engineRoot, "binary.path").writeText(installedBinary.absolutePath)
            File(engineRoot, "version.txt").writeText(tag)
            archive.delete()
            onProgress("Stockfish $tag installed and ready")
            tag
        } catch (e: Exception) {
            archive.delete()
            staging.deleteRecursively()
            throw e
        }
    }

    @Synchronized
    fun bestMove(fen: String, depth: Int, timeMs: Int): String {
        prepareSearch()
        send("position fen $fen")
        send("go depth ${depth.coerceIn(1, 40)} movetime ${timeMs.coerceIn(100, 30000)}")
        while (true) {
            val line = nextLine((timeMs.coerceIn(100, 30000) + 15000).toLong())
            if (line.startsWith("bestmove ")) {
                val move = line.trim().split(Regex("\\s+")).getOrNull(1)
                return move?.takeIf { it.length >= 4 && it != "(none)" }
                    ?: error("Stockfish returned no legal move. Output: ${diagnosticOutput()}")
            }
        }
    }

    @Synchronized
    fun analyze(fen: String, depth: Int, timeMs: Int, multiPv: Int): String {
        prepareSearch()
        val count = multiPv.coerceIn(1, 5)
        send("setoption name MultiPV value $count")
        send("isready")
        awaitLine("readyok")
        send("position fen $fen")
        send("go depth ${depth.coerceIn(1, 40)} movetime ${timeMs.coerceIn(100, 30000)}")
        val latest = sortedMapOf<Int, Pair<String, Int>>()
        while (true) {
            val line = nextLine((timeMs.coerceIn(100, 30000) + 15000).toLong())
            if (line.startsWith("info ")) {
                val tokens = line.trim().split(Regex("\\s+"))
                val pvIndex = tokens.indexOf("pv")
                val scoreIndex = tokens.indexOf("score")
                if (pvIndex >= 0 && scoreIndex >= 0 && pvIndex + 2 < tokens.size) {
                    val scoreType = tokens[scoreIndex + 1]
                    val scoreValue = tokens[scoreIndex + 2].toIntOrNull()
                    val multipvIndex = tokens.indexOf("multipv")
                    val lineIndex = if (multipvIndex >= 0 && multipvIndex + 1 < tokens.size) tokens[multipvIndex + 1].toIntOrNull() ?: 1 else 1
                    if (scoreValue != null) {
                        val cp = when (scoreType) {
                            "cp" -> scoreValue
                            "mate" -> if (scoreValue > 0) 30000 - scoreValue else -30000 - scoreValue
                            else -> 0
                        }
                        val pv = tokens.drop(pvIndex + 1).takeWhile { it.matches(Regex("[a-h][1-8][a-h][1-8][qrbn]?")) }
                        if (pv.isNotEmpty()) latest[lineIndex] = pv.joinToString(" ") to cp
                    }
                }
            } else if (line.startsWith("bestmove ")) {
                break
            }
        }
        if (latest.isEmpty()) error("Stockfish finished analysis without a usable principal variation. Output: ${diagnosticOutput()}")
        return latest.values.joinToString("\n") { (pv, score) -> "$pv|$score" }
    }

    private fun prepareSearch() {
        val binary = findBinary() ?: error("Stockfish is not installed. Download it from Settings first.")
        if (process?.isAlive != true || !ready) start(binary)
        send("ucinewgame")
        send("isready")
        awaitLine("readyok")
    }

    private fun start(binary: File) {
        stop()
        val p = ProcessBuilder(binary.absolutePath)
            .directory(binary.parentFile)
            .redirectErrorStream(false)
            .start()
        process = p
        writer = BufferedWriter(OutputStreamWriter(p.outputStream))
        // Capture this process's streams locally. An old reader thread must never
        // dereference a shared field that may already point at a replacement process.
        val processReader = BufferedReader(InputStreamReader(p.inputStream))
        val errorReader = BufferedReader(InputStreamReader(p.errorStream))
        val queue = LinkedBlockingQueue<String>()
        outputQueue = queue
        recentOutput.clear()
        Thread({
            try {
                while (true) {
                    val line = processReader.readLine() ?: break
                    synchronized(recentOutput) {
                        recentOutput.addLast(line)
                        while (recentOutput.size > 40) recentOutput.removeFirst()
                    }
                    queue.offer(line)
                }
            } catch (_: Exception) {
                queue.offer("__UCI_EOF__")
            } finally {
                queue.offer("__UCI_EOF__")
                runCatching { processReader.close() }
            }
        }, "Stockfish-UCI-output").apply { isDaemon = true; start() }
        Thread({
            try {
                while (errorReader.readLine() != null) { /* drain stderr */ }
            } catch (_: Exception) {
            } finally {
                runCatching { errorReader.close() }
            }
        }, "Stockfish-stderr").apply { isDaemon = true; start() }
        ready = false
        send("uci")
        awaitLine("uciok")
        send("setoption name Threads value 1")
        send("setoption name Hash value 64")
        send("isready")
        awaitLine("readyok")
        ready = true
    }

    private fun awaitLine(expected: String) {
        while (true) {
            val line = nextLine(15000)
            if (line.trim() == expected) return
        }
    }

    private fun nextLine(timeoutMs: Long): String {
        val line = outputQueue?.poll(timeoutMs, TimeUnit.MILLISECONDS)
            ?: error("Timed out waiting for Stockfish. Output: ${diagnosticOutput()}")
        if (line == "__UCI_EOF__") {
            val exit = process?.let { if (it.isAlive) "still running" else "exit code ${it.exitValue()}" } ?: "process stopped"
            error("Stockfish stopped responding ($exit). Output: ${diagnosticOutput()}")
        }
        return line
    }

    private fun diagnosticOutput(): String = synchronized(recentOutput) {
        recentOutput.toList().takeLast(12).joinToString(" | ")
    }

    private fun send(command: String) {
        val out = writer ?: error("Stockfish is not running")
        out.write(command)
        out.newLine()
        out.flush()
    }

    @Synchronized
    fun stop() {
        val oldProcess = process
        val oldWriter = writer
        runCatching { oldWriter?.write("quit\n"); oldWriter?.flush() }
        runCatching {
            if (oldProcess?.waitFor(350, TimeUnit.MILLISECONDS) == false) {
                oldProcess.destroy()
                if (!oldProcess.waitFor(350, TimeUnit.MILLISECONDS)) oldProcess.destroyForcibly()
            }
        }
        runCatching { oldWriter?.close() }
        runCatching { oldProcess?.inputStream?.close() }
        runCatching { oldProcess?.errorStream?.close() }
        runCatching { oldProcess?.outputStream?.close() }
        process = null
        writer = null
        outputQueue?.offer("__UCI_EOF__")
        outputQueue = null
        ready = false
    }

    private fun isElf(file: File): Boolean = runCatching {
        FileInputStream(file).use { input ->
            input.read() == 0x7f && input.read() == 0x45 &&
                input.read() == 0x4c && input.read() == 0x46
        }
    }.getOrDefault(false)

    private fun findBinary(): File? {
        packagedBinary()?.let { return it }
        val pathFile = File(engineRoot, "binary.path")
        val saved = pathFile.takeIf { it.exists() }?.readText()?.trim()?.let(::File)
        if (saved?.isFile == true) return saved
        return File(engineRoot, "current").walkTopDown().firstOrNull { it.isFile && runCatching { FileInputStream(it).use { input -> input.read() == 0x7f && input.read() == 0x45 && input.read() == 0x4c && input.read() == 0x46 } }.getOrDefault(false) }
    }

    private fun getJson(address: String): JSONObject {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 30000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Aetheris-Android")
        }
        return try {
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            JSONObject(body)
        } finally { connection.disconnect() }
    }

    private fun extractTarGz(archive: File, destination: File) {
        GZIPInputStream(FileInputStream(archive)).use { input ->
            val header = ByteArray(512)
            while (readBlock(input, header)) {
                if (header.all { it == 0.toByte() }) break
                val name = field(header, 0, 100)
                val prefix = field(header, 345, 155)
                val relative = listOf(prefix, name).filter { it.isNotBlank() }.joinToString("/")
                val sizeText = field(header, 124, 12).trim().trim('\u0000')
                val size = sizeText.toLongOrNull(8) ?: 0L
                val type = header[156].toInt().toChar()
                val safe = relative.replace('\\', '/').split('/').filter { it.isNotBlank() && it != "." && it != ".." }.joinToString("/")
                val target = File(destination, safe)
                if ((type == '\u0000' || type == '0') && safe.isNotBlank() && size in 1..150_000_000L) {
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { output -> copyExactly(input, output, size) }
                } else {
                    skipExactly(input, size)
                }
                val padding = (512 - (size % 512)) % 512
                skipExactly(input, padding)
            }
        }
    }

    private fun field(bytes: ByteArray, offset: Int, length: Int): String =
        bytes.copyOfRange(offset, offset + length).takeWhile { it != 0.toByte() }.toByteArray().toString(Charsets.UTF_8).trim()

    private fun readBlock(input: InputStream, block: ByteArray): Boolean {
        var offset = 0
        while (offset < block.size) {
            val count = input.read(block, offset, block.size - offset)
            if (count < 0) {
                if (offset == 0) return false
                error("Incomplete tar archive header")
            }
            offset += count
        }
        return true
    }

    private fun copyExactly(input: InputStream, output: FileOutputStream, count: Long) {
        var remaining = count
        val buffer = ByteArray(64 * 1024)
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) error("Unexpected end of Stockfish archive")
            output.write(buffer, 0, read)
            remaining -= read
        }
    }

    private fun skipExactly(input: InputStream, count: Long) {
        var remaining = count
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped > 0) remaining -= skipped
            else if (input.read() < 0) error("Unexpected end of Stockfish archive")
            else remaining--
        }
    }
}
