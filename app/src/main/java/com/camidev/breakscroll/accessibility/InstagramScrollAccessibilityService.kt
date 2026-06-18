package com.camidev.breakscroll.accessibility

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.camidev.breakscroll.Constants
import com.camidev.breakscroll.R
import com.camidev.breakscroll.data.ScrollCountStore

/**
 * Detecta troca de reel dentro do Instagram por mudança estrutural do
 * conteúdo visível (fingerprint dos maiores nós na tela), em vez de depender
 * de resource-ids internos do app (que mudam a cada atualização). Conta a
 * troca não importa a causa: scroll, tap, autoplay etc. — mas só dentro da
 * seção de Reels; feed, stories e explorar são ignorados.
 */
class InstagramScrollAccessibilityService : AccessibilityService() {

    private val store by lazy { ScrollCountStore(applicationContext) }
    private val handler = Handler(Looper.getMainLooper())
    private val debounceRunnable = Runnable { evaluateContentChange() }

    private var lastFingerprint: String? = null
    private var wasInReels = false

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val eventPackage = event.packageName?.toString()

        if (eventPackage != Constants.INSTAGRAM_PACKAGE) {
            if (ScrollSessionState.instagramForeground) {
                ScrollSessionState.instagramForeground = false
                ScrollSessionState.sessionCount = 0
                lastFingerprint = null
                wasInReels = false
                handler.removeCallbacks(debounceRunnable)
                cancelNotification()
                broadcastUpdate()
            }
            return
        }

        if (!ScrollSessionState.instagramForeground) {
            ScrollSessionState.instagramForeground = true
            ScrollSessionState.sessionCount = 0
            lastFingerprint = null
            showNotification(store.getTodayCount(), ScrollSessionState.sessionCount)
            broadcastUpdate()
        }

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> scheduleDebouncedCheck()
        }
    }

    override fun onInterrupt() {
        // Nada a fazer: sem estado de UI próprio para limpar.
    }

    override fun onDestroy() {
        handler.removeCallbacks(debounceRunnable)
        super.onDestroy()
    }

    private fun scheduleDebouncedCheck() {
        handler.removeCallbacks(debounceRunnable)
        handler.postDelayed(debounceRunnable, Constants.DEBOUNCE_MS)
    }

    private fun evaluateContentChange() {
        if (!ScrollSessionState.instagramForeground) return
        val root = rootInActiveWindow ?: return
        try {
            if (root.packageName?.toString() != Constants.INSTAGRAM_PACKAGE) return

            val snapshot = buildContentSnapshot(root)

            if (!snapshot.isReelsSection) {
                if (wasInReels) {
                    Log.d(Constants.LOG_TAG, "saiu de Reels")
                    wasInReels = false
                    lastFingerprint = null
                }
                return
            }

            if (!wasInReels) {
                Log.d(Constants.LOG_TAG, "entrou em Reels")
                wasInReels = true
                // Baseline ao entrar em Reels: não conta o reel já visível na entrada.
                lastFingerprint = snapshot.fingerprint
                return
            }

            val previous = lastFingerprint
            if (previous == null) {
                lastFingerprint = snapshot.fingerprint
                return
            }
            if (snapshot.fingerprint != previous) {
                lastFingerprint = snapshot.fingerprint
                ScrollSessionState.sessionCount++
                val today = store.recordPostChange()
                showNotification(today, ScrollSessionState.sessionCount)
                broadcastUpdate(today)
                Log.d(Constants.LOG_TAG, "reel change #${ScrollSessionState.sessionCount}: ${snapshot.fingerprint}")
            }
        } finally {
            root.recycle()
        }
    }

    private data class ContentSnapshot(val fingerprint: String, val isReelsSection: Boolean)

    /**
     * Percorre a árvore de acessibilidade uma única vez para: (1) montar um
     * fingerprint do conteúdo visível a partir dos nós-folha de maior área
     * (tipicamente a mídia do reel — nós com filhos são contêineres
     * estruturais cujos bounds mudam por causa da barra de navegação
     * recolhendo/expandindo, então são ignorados); e (2) detectar se a tela
     * atual é a seção de Reels, procurando por resource-ids que contenham
     * "clips" ou "reel" (nomes internos usados pelo Instagram).
     */
    private fun buildContentSnapshot(root: AccessibilityNodeInfo): ContentSnapshot {
        data class Candidate(val area: Long, val className: String, val bounds: String, val resId: String)

        val candidates = mutableListOf<Candidate>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        var isReelsSection = false
        val rect = Rect()

        while (queue.isNotEmpty() && visited < Constants.MAX_NODES_VISITED) {
            val node = queue.removeFirst()
            visited++

            val resId = node.viewIdResourceName
            if (!isReelsSection && resId != null &&
                Constants.REELS_RESOURCE_ID_HINTS.any { resId.contains(it, ignoreCase = true) }
            ) {
                isReelsSection = true
            }

            val childCount = node.childCount
            if (childCount == 0 && node.isVisibleToUser) {
                node.getBoundsInScreen(rect)
                val area = rect.width().toLong() * rect.height().toLong()
                if (area > 0) {
                    candidates.add(
                        Candidate(
                            area = area,
                            className = node.className?.toString().orEmpty(),
                            bounds = rect.toShortString(),
                            resId = resId.orEmpty()
                        )
                    )
                }
            }

            for (i in 0 until childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }

            if (node !== root) node.recycle()
        }

        while (queue.isNotEmpty()) {
            queue.removeFirst().recycle()
        }

        val fingerprint = candidates
            .sortedByDescending { it.area }
            .take(Constants.TOP_K_NODES)
            .joinToString(separator = "|") { "${it.className}:${it.resId}:${it.bounds}" }

        return ContentSnapshot(fingerprint, isReelsSection)
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(Constants.NOTIFICATION_CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    Constants.NOTIFICATION_CHANNEL_ID,
                    getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                )
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun showNotification(todayCount: Int, sessionCount: Int) {
        ensureNotificationChannel()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val notification = NotificationCompat.Builder(this, Constants.NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text, sessionCount, todayCount))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        NotificationManagerCompat.from(this).notify(Constants.NOTIFICATION_ID, notification)
    }

    private fun cancelNotification() {
        NotificationManagerCompat.from(this).cancel(Constants.NOTIFICATION_ID)
    }

    private fun broadcastUpdate(todayCount: Int = store.getTodayCount()) {
        val intent = Intent(Constants.ACTION_SCROLL_UPDATE).apply {
            setPackage(packageName)
            putExtra(Constants.EXTRA_TODAY_COUNT, todayCount)
            putExtra(Constants.EXTRA_SESSION_COUNT, ScrollSessionState.sessionCount)
            putExtra(Constants.EXTRA_INSTAGRAM_FOREGROUND, ScrollSessionState.instagramForeground)
        }
        sendBroadcast(intent)
    }
}
