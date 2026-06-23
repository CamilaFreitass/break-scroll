package com.camidev.breakscroll.accessibility

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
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
    private val debounceRunnable = Runnable {
        checkScheduled = false
        evaluateContentChange()
    }
    private val exitRunnable = Runnable { confirmInstagramLeft() }

    private var lastFingerprint: String? = null
    private var pendingFingerprint: String? = null
    private var pendingHits = 0
    private var wasInReels = false
    private var checkScheduled = false

    private fun resetFingerprintState() {
        lastFingerprint = null
        pendingFingerprint = null
        pendingHits = 0
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val eventPackage = event.packageName?.toString()

        if (eventPackage != Constants.INSTAGRAM_PACKAGE) {
            // Só uma troca real de janela em foco (TYPE_WINDOW_STATE_CHANGED) indica
            // que o usuário saiu do Instagram. Outros tipos de evento de pacotes
            // diferentes (ex: com.android.systemui atualizando relógio/ícones da
            // barra de status) acontecem o tempo todo em segundo plano, sem o
            // Instagram ter saído do primeiro plano — tratá-los como "saída" zerava
            // a sessão à toa a cada poucos segundos. Além disso, fechar a bandeja de
            // notificações ou o painel de configurações rápidas passa brevemente pelo
            // launcher antes do Instagram recuperar o foco — por isso a saída só é
            // confirmada depois de um pequeno delay, cancelado se o Instagram voltar.
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                ScrollSessionState.instagramForeground &&
                eventPackage != Constants.SYSTEM_UI_PACKAGE
            ) {
                handler.removeCallbacks(exitRunnable)
                handler.postDelayed(exitRunnable, Constants.EXIT_DEBOUNCE_MS)
            }
            return
        }

        handler.removeCallbacks(exitRunnable)

        if (!ScrollSessionState.instagramForeground) {
            ScrollSessionState.instagramForeground = true
            ScrollSessionState.sessionCount = 0
            resetFingerprintState()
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
        handler.removeCallbacks(exitRunnable)
        super.onDestroy()
    }

    private fun confirmInstagramLeft() {
        ScrollSessionState.instagramForeground = false
        ScrollSessionState.sessionCount = 0
        resetFingerprintState()
        wasInReels = false
        handler.removeCallbacks(debounceRunnable)
        checkScheduled = false
        cancelNotification()
        broadcastUpdate()
    }

    /**
     * Em vez de "debounce" puro (que só dispara depois de um silêncio), usa
     * "throttle": agenda no máximo uma verificação por janela de tempo. O
     * Instagram emite TYPE_WINDOW_CONTENT_CHANGED quase continuamente durante
     * o autoplay (a cada ~250-290ms, provavelmente a barra de progresso do
     * vídeo), o que nunca dava um silêncio de 300ms para o debounce disparar.
     */
    private fun scheduleDebouncedCheck() {
        if (checkScheduled) return
        checkScheduled = true
        handler.postDelayed(debounceRunnable, Constants.DEBOUNCE_MS)
    }

    private fun evaluateContentChange() {
        if (!ScrollSessionState.instagramForeground) return
        val root = rootInActiveWindow ?: return
        try {
            if (root.packageName?.toString() != Constants.INSTAGRAM_PACKAGE) return

            val snapshot = buildContentSnapshot(root)
            Log.d(Constants.LOG_TAG, "avaliação: isReelsSection=${snapshot.isReelsSection} wasInReels=$wasInReels fp=${snapshot.fingerprint}")

            if (!snapshot.isReelsSection) {
                if (wasInReels) {
                    Log.d(Constants.LOG_TAG, "saiu de Reels")
                    wasInReels = false
                    resetFingerprintState()
                }
                return
            }

            if (!wasInReels) {
                Log.d(Constants.LOG_TAG, "entrou em Reels")
                wasInReels = true
                // Baseline ao entrar em Reels: não conta o reel já visível na entrada.
                lastFingerprint = snapshot.fingerprint
                pendingFingerprint = null
                pendingHits = 0
                return
            }

            val confirmed = lastFingerprint
            if (confirmed == null) {
                lastFingerprint = snapshot.fingerprint
                return
            }

            if (snapshot.fingerprint == confirmed) {
                // Voltou ao conteúdo confirmado: descarta qualquer candidato transitório
                // (ex: sobreposição de reel antigo/novo durante a animação de swipe).
                pendingFingerprint = null
                pendingHits = 0
                return
            }

            if (snapshot.fingerprint == pendingFingerprint) {
                pendingHits++
            } else {
                pendingFingerprint = snapshot.fingerprint
                pendingHits = 0
            }

            // Só conta como troca real quando o mesmo conteúdo novo aparece em duas
            // leituras consecutivas (~300-450ms) — uma única ocorrência costuma ser
            // um estado transitório da animação de transição entre reels.
            if (pendingHits >= 1) {
                lastFingerprint = snapshot.fingerprint
                pendingFingerprint = null
                pendingHits = 0
                ScrollSessionState.sessionCount++
                val today = store.recordPostChange()
                showNotification(today, ScrollSessionState.sessionCount)
                broadcastUpdate(today)
                Log.d(Constants.LOG_TAG, "reel change #${ScrollSessionState.sessionCount}: ${snapshot.fingerprint}")

                val limit = store.getMaxLimit()
                if (limit > 0 && ScrollSessionState.sessionCount >= limit) {
                    Log.d(Constants.LOG_TAG, "limite de $limit reels atingido, fechando Instagram")
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }
            }
        } finally {
            root.recycle()
        }
    }

    private data class ContentSnapshot(val fingerprint: String, val isReelsSection: Boolean)

    /**
     * Percorre a árvore de acessibilidade uma única vez para: (1) montar um
     * fingerprint do conteúdo visível e (2) detectar se a tela atual é a
     * seção de Reels (resource-ids contendo "clips" ou "reel").
     *
     * O fingerprint é baseado no texto/contentDescription dos nós-folha
     * (legenda, nome de usuário, música, contagem de curtidas etc.), não no
     * tamanho/posição deles. Isso é necessário porque o player de vídeo do
     * Reels usa sempre a mesma classe, resource-id e bounds independente de
     * qual vídeo está tocando — a troca de conteúdo só aparece nos textos
     * (legenda, @usuário, áudio), não na estrutura da árvore.
     */
    private fun buildContentSnapshot(root: AccessibilityNodeInfo): ContentSnapshot {
        val textSignals = mutableListOf<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        var isReelsSection = false

        while (queue.isNotEmpty() && visited < Constants.MAX_NODES_VISITED) {
            val node = queue.removeFirst()
            visited++

            val resId = node.viewIdResourceName
            if (!isReelsSection && resId != null &&
                Constants.REELS_RESOURCE_ID_HINTS.any { resId.contains(it, ignoreCase = true) }
            ) {
                isReelsSection = true
            }

            if (node.childCount == 0 && node.isVisibleToUser) {
                val signal = node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
                    ?: node.text?.toString()?.takeIf { it.isNotBlank() }
                if (signal != null && !isVolatileSignal(signal)) {
                    textSignals.add(signal)
                }
            }

            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }

            if (node !== root) node.recycle()
        }

        while (queue.isNotEmpty()) {
            queue.removeFirst().recycle()
        }

        val fingerprint = textSignals.joinToString(separator = "|")

        return ContentSnapshot(fingerprint, isReelsSection)
    }

    /**
     * Sinais como contagem de curtidas/comentários/reposts e "X curtiu esse reel"
     * mudam em tempo real em vídeos populares, mesmo sem trocar de reel. Incluí-los
     * no fingerprint faz o conteúdo nunca ficar estável, impedindo a confirmação de
     * troca real (que exige a mesma leitura em duas verificações consecutivas).
     */
    private fun isVolatileSignal(signal: String): Boolean {
        val lower = signal.lowercase()
        return Constants.VOLATILE_SIGNAL_KEYWORDS.any { lower.contains(it) }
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
