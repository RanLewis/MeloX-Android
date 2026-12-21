package com.lladlam.melox.core.network

import android.content.Context
import com.lladlam.melox.MeloXAppVisibility
import com.lladlam.melox.core.account.NeteaseSessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 待补写队列的重试驱动器：进程启动后 + 每次回前台，把失败过的收藏再写一次。
 *
 * 失败过的收藏（网络抖动 / 短暂未登录）以前就丢了，第二天网易云按服务端真值刷新时
 * 这首歌就「消失」。队列 + 这个驱动器让写库从「尽力而为」变成「最终一定落地」，
 * 代价严格受控：每次唤醒最多 [MAX_TRIES_PER_WAKE] 次，两条请求之间至少 [MIN_GAP_MS]。
 */
internal object NeteaseFavoriteOutboxDriver {
    private const val MIN_GAP_MS = 400L
    private const val MAX_TRIES_PER_WAKE = 6
    private const val RETRY_DELAY_MS = 1_500L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false
    private val drain = kotlinx.coroutines.sync.Mutex()

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        // 启动后立刻试一次：网络/账号往往还没准备好，失败会退避，不会打满。
        scope.launch { runQueue(app) }
        // 每次回前台再试一次。
        scope.launch {
            MeloXAppVisibility.foregroundStateFlow.collect { foreground ->
                if (foreground) runQueue(app)
            }
        }
    }

    private suspend fun runQueue(app: Context) {
        if (!drain.tryLock()) return
        try {
            replayPending(app)
        } finally {
            drain.unlock()
        }
    }

    private suspend fun replayPending(app: Context) {
        var tries = 0
        while (tries < MAX_TRIES_PER_WAKE) {
            val session = NeteaseFavoriteSync.sessionKey(NeteaseSessionStore.readCookie(app)) ?: return
            val intent = NeteaseFavoriteOutbox.peek(session) ?: return
            tries++
            val ok = NeteaseFavoriteSync.replay(app, intent).isSuccess
            if (ok) {
                delay(MIN_GAP_MS)
            } else {
                delay(RETRY_DELAY_MS)
            }
        }
    }
}
