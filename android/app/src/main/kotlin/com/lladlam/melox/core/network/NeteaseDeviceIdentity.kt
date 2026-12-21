package com.lladlam.melox.core.network

import android.content.Context
import android.content.SharedPreferences
import java.security.SecureRandom

/**
 * 全 App 唯一、持久、自洽的网易云「设备档案」。
 *
 * 修复前 7 个网络客户端各自 `randomHex(26)` 生成 deviceId，而且它们都是 `class`
 * （多处是「就地 new 一个、只调一次接口」），于是**同一个账号在同一台手机上、
 * 同一次运行里会对网易云表现为十几台不同的 iPhone**，下次启动再全部换新。
 * 官方客户端是一台设备一个 deviceId、长期复用（52 位大写 hex），这里把身份抽出来
 * 做成进程级单例。
 *
 * 附带把 web 侧的设备 token 也持久化（NMTID / `_ntes_nuid` / `_ntes_nnid` / WNMCID）：
 * 修复前 `NeteaseAuthenticatedWeapi` 每个请求都重新随机一次，等于每请求换一台设备。
 *
 * 存储用普通 SharedPreferences：这些值不是凭证（它们每次都明文发在请求头里），
 * 加密没有意义；且首次读取时才打开，避免冷启动主线程上做 keystore 初始化。
 */
internal object NeteaseDeviceIdentity {
    private const val PREFERENCES_NAME = "melox_netease_device_identity"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_NMTID = "nmtid"
    private const val KEY_NTES_NUID = "ntes_nuid"
    private const val KEY_NTES_NNID = "ntes_nnid"
    private const val KEY_WNMCID = "wnmcid"

    const val OS = "iPhone OS"
    const val OS_VERSION = "16.2"
    const val APP_VERSION = "9.0.90"
    const val VERSION_CODE = "140"

    /** 官方是固定构建号；旧实现用当前时间戳，会让同一设备每次请求的 buildver 都在变。 */
    const val BUILD_VERSION = "5038"
    const val RESOLUTION = "1170x2532"
    const val CHANNEL = "distribution"

    private val lock = Any()
    private val memory = HashMap<String, String>()

    @Volatile private var appContext: Context? = null

    @Volatile private var store: SharedPreferences? = null
    private var storeResolved = false

    /** 由 `MeloXApplication.onCreate()` 调用一次；只记 Context，不碰磁盘。 */
    fun install(context: Context) {
        if (appContext == null) appContext = context.applicationContext
    }

    /** 52 位大写十六进制，与官方客户端抓包格式一致。 */
    val deviceId: String get() = value(KEY_DEVICE_ID) { randomHex(26).uppercase() }

    /** 32 位十六进制；修复前是**每个 weapi 请求**随机一次。 */
    val nmtid: String get() = value(KEY_NMTID) { randomHex(16) }

    val ntesNuid: String get() = value(KEY_NTES_NUID) { randomHex(16) }

    /** `_ntes_nnid` = `nuid,首次生成时间戳`，之后不再变（与真实浏览器一致）。 */
    val ntesNnid: String get() = value(KEY_NTES_NNID) {
        "${ntesNuid},${System.currentTimeMillis()}"
    }

    val wnmcId: String get() = value(KEY_WNMCID) {
        "${randomAlpha(6)}.${System.currentTimeMillis()}.01.0"
    }

    private fun resolveStore(): SharedPreferences? {
        store?.let { return it }
        synchronized(lock) {
            if (storeResolved) return store
            // ⚠ 还没 install 时不锁定：否则一次过早读取会把 storeResolved 永久钉成 true，
            //   之后 install 了也再不会打开持久化 —— 就退回「每次启动换 deviceId」的老毛病。
            val ctx = appContext ?: return null
            storeResolved = true
            store = runCatching {
                ctx.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            }.getOrNull()
            return store
        }
    }

    private fun value(key: String, create: () -> String): String = synchronized(lock) {
        val cached = memory[key]
            ?: resolveStore()?.getString(key, null)?.takeIf { it.isNotBlank() }?.also { memory[key] = it }
        if (cached != null) {
            cached
        } else {
            val created = create()
            memory[key] = created
            runCatching { resolveStore()?.edit()?.putString(key, created)?.apply() }
            created
        }
    }

    private fun randomHex(count: Int): String {
        val bytes = ByteArray(count)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun randomAlpha(count: Int): String {
        val random = SecureRandom()
        val alphabet = "abcdefghijklmnopqrstuvwxyz"
        return buildString(count) { repeat(count) { append(alphabet[random.nextInt(alphabet.length)]) } }
    }
}
