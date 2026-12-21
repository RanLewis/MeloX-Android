package com.lladlam.melox.ui.theme

import android.content.Context
import android.graphics.Typeface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.lladlam.melox.core.network.MeloXHttpClient
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request

/** PingFangSC TTFs provided by refinec/PingFangSC, pinned to one source commit. */
internal object MeloXPingFangFont {
    private const val SourceCommit = "ec0d24064c7573bea6416b00d719d4ba5342a452"
    private const val BaseUrl = "https://raw.githubusercontent.com/refinec/PingFangSC/$SourceCommit/ttf/"
    private const val FontDirectory = "PingFangSC"
    private const val MarkerName = ".installed"
    private const val RegularName = "PingFangSC-Regular.ttf"
    private const val MediumName = "PingFangSC-Medium.ttf"
    private const val SemiboldName = "PingFangSC-Semibold.ttf"
    private const val MaxFontBytes = 12L * 1024 * 1024

    val SourceUrl: String = BaseUrl

    private val fonts = listOf(
        FontSpec(RegularName, 10_968_108L, "b869cf204e9ac1cfa405505a2bf33f85e474cd0ba954dc9c09ad2cb6e62bd82b"),
        FontSpec(MediumName, 10_922_964L, "1028e6f1eea66710015fbef51f98db2480c414fbcf87528a85fef9ef6c69a994"),
        FontSpec(SemiboldName, 10_898_260L, "5c0378b28840c91a5d9c9f6257a60abdff87e4db49fa793f8b2dfd3eae4686ed"),
    )
    private val downloadBytes = fonts.sumOf(FontSpec::expectedBytes)
    val DownloadBytes: Long get() = downloadBytes
    private val markerContents = buildString {
        appendLine(SourceCommit)
        fonts.forEach { appendLine("${it.fileName}:${it.expectedBytes}:${it.sha256}") }
    }

    @Volatile private var familyCache: FontFamily? = null
    @Volatile private var typefaceCache: Map<Int, Typeface>? = null
    private val downloadMutex = Mutex()
    private val verifiedBytes = AtomicLong(0L)

    /** Invalidates Compose typography and Canvas lyric typefaces after install/removal. */
    var revision by mutableIntStateOf(0)
        private set

    private data class FontSpec(val fileName: String, val expectedBytes: Long, val sha256: String)

    data class InstalledFonts internal constructor(
        val regular: File,
        val medium: File,
        val semibold: File,
    )

    /** Compatibility helper for the settings screen: all weights must be provisioned. */
    fun fontFile(context: Context): File? = fontFiles(context)?.regular

    /** Returns installed files only after their pinned manifest and lengths match. */
    fun fontFiles(context: Context): InstalledFonts? {
        val directory = fontDirectory(context)
        val marker = File(directory, MarkerName)
        if (!marker.isFile || runCatching { marker.readText() != markerContents }.getOrDefault(true)) return null
        val files = fonts.associateWith { File(directory, it.fileName) }
        if (fonts.any { spec -> files.getValue(spec).let { !it.isFile || it.length() != spec.expectedBytes } }) return null
        return InstalledFonts(
            regular = files.getValue(fonts[0]),
            medium = files.getValue(fonts[1]),
            semibold = files.getValue(fonts[2]),
        )
    }

    fun fontFamily(context: Context): FontFamily? {
        familyCache?.let { return it }
        val installed = fontFiles(context) ?: return null
        return runCatching {
            FontFamily(
                Font(installed.regular, FontWeight.Normal),
                Font(installed.medium, FontWeight.Medium),
                Font(installed.semibold, FontWeight.SemiBold),
                Font(installed.semibold, FontWeight.Bold),
            )
        }.getOrNull()?.also { familyCache = it }
    }

    /** Base CJK typeface for Android Canvas lyric rendering at the nearest available weight. */
    fun typeface(context: Context, weight: FontWeight = FontWeight.Normal): Typeface? {
        val installed = fontFiles(context) ?: return null
        val weightKey = when {
            weight.weight >= FontWeight.SemiBold.weight -> FontWeight.SemiBold.weight
            weight.weight >= FontWeight.Medium.weight -> FontWeight.Medium.weight
            else -> FontWeight.Normal.weight
        }
        typefaceCache?.get(weightKey)?.let { return it }
        val source = when (weightKey) {
            FontWeight.SemiBold.weight -> installed.semibold
            FontWeight.Medium.weight -> installed.medium
            else -> installed.regular
        }
        val typeface = runCatching { Typeface.createFromFile(source) }.getOrNull() ?: return null
        val cache = typefaceCache.orEmpty() + (weightKey to typeface)
        typefaceCache = cache
        return typeface
    }

    suspend fun ensureDownloaded(
        context: Context,
        onProgress: ((downloaded: Long, total: Long) -> Unit)? = null,
    ): Result<InstalledFonts> {
        val result = downloadMutex.withLock { download(context.applicationContext, onProgress) }
        if (result.isSuccess) {
            familyCache = null
            typefaceCache = null
            revision++
        }
        return result
    }

    private suspend fun download(
        context: Context,
        onProgress: ((downloaded: Long, total: Long) -> Unit)?,
    ): Result<InstalledFonts> = withContext(Dispatchers.IO) {
        fontFiles(context)?.let { return@withContext Result.success(it) }
        val directory = fontDirectory(context)
        if (!directory.exists() && !directory.mkdirs()) {
            return@withContext Result.failure(IllegalStateException("无法创建 PingFangSC 字体目录"))
        }
        File(directory, MarkerName).delete()
        verifiedBytes.set(0L)
        onProgress?.invoke(0L, downloadBytes)
        val result = runCatching {
            for (spec in fonts) {
                currentCoroutineContext().ensureActive()
                val target = File(directory, spec.fileName)
                if (isVerified(target, spec)) {
                    verifiedBytes.addAndGet(spec.expectedBytes)
                    onProgress?.invoke(verifiedBytes.get(), downloadBytes)
                    continue
                }
                val part = File(directory, "${spec.fileName}.part")
                part.delete()
                downloadFont(spec, part) { current ->
                    onProgress?.invoke(verifiedBytes.get() + current, downloadBytes)
                }
                check(part.length() == spec.expectedBytes) { "PingFangSC 字体文件长度异常：${spec.fileName}" }
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    check(target.length() == spec.expectedBytes)
                    part.delete()
                }
                verifiedBytes.addAndGet(spec.expectedBytes)
                onProgress?.invoke(verifiedBytes.get(), downloadBytes)
            }
            writeInstallMarker(directory)
            checkNotNull(fontFiles(context)) { "PingFangSC 字体安装校验失败" }
        }
        if (result.isFailure) {
            File(directory, MarkerName).delete()
            directory.listFiles()?.filter { it.name.endsWith(".part") }?.forEach(File::delete)
            val error = result.exceptionOrNull()
            if (error is CancellationException) throw error
        }
        result
    }

    private suspend fun downloadFont(spec: FontSpec, destination: File, onProgress: (Long) -> Unit) {
        val coroutineContext = currentCoroutineContext()
        val request = Request.Builder().url(BaseUrl + spec.fileName).build()
        MeloXHttpClient.shared.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "PingFangSC 下载失败：HTTP ${response.code}" }
            val body = checkNotNull(response.body)
            check(body.contentLength() <= MaxFontBytes) { "PingFangSC 字体文件过大" }
            val digest = MessageDigest.getInstance("SHA-256")
            var copied = 0L
            body.byteStream().use { input ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        copied += read
                        check(copied <= MaxFontBytes) { "PingFangSC 字体文件过大" }
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        onProgress(copied)
                    }
                    output.fd.sync()
                }
            }
            check(copied == spec.expectedBytes) { "PingFangSC 字体下载不完整：${spec.fileName}" }
            check(digest.digest().toHex() == spec.sha256) { "PingFangSC 字体校验失败：${spec.fileName}" }
        }
    }

    private fun isVerified(file: File, spec: FontSpec): Boolean =
        file.isFile && file.length() == spec.expectedBytes && runCatching { sha256(file) == spec.sha256 }.getOrDefault(false)

    private fun writeInstallMarker(directory: File) {
        val marker = File(directory, MarkerName)
        val temporary = File(directory, "$MarkerName.part")
        temporary.writeText(markerContents)
        if (!temporary.renameTo(marker)) {
            temporary.copyTo(marker, overwrite = true)
            temporary.delete()
        }
    }

    fun delete(context: Context) {
        fontDirectory(context).listFiles()?.forEach { it.delete() }
        familyCache = null
        typefaceCache = null
        revision++
    }

    private fun fontDirectory(context: Context): File =
        File(context.applicationContext.filesDir, "fonts/$FontDirectory")

    internal fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
