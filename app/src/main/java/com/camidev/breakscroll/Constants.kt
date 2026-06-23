package com.camidev.breakscroll

object Constants {
    const val INSTAGRAM_PACKAGE = "com.instagram.android"

    // Bandeja de notificações e painel de configurações rápidas usam esse pacote.
    // Abrir esses painéis para checar a notificação não deve contar como "saiu do
    // Instagram" e zerar a sessão.
    const val SYSTEM_UI_PACKAGE = "com.android.systemui"

    const val NOTIFICATION_CHANNEL_ID = "scroll_tracking"
    const val NOTIFICATION_ID = 1001

    const val ACTION_SCROLL_UPDATE = "com.camidev.breakscroll.ACTION_SCROLL_UPDATE"
    const val EXTRA_TODAY_COUNT = "extra_today_count"
    const val EXTRA_SESSION_COUNT = "extra_session_count"
    const val EXTRA_INSTAGRAM_FOREGROUND = "extra_instagram_foreground"

    // Tuning: ajustar depois de testar contra o app real do Instagram.
    const val DEBOUNCE_MS = 300L

    // Tolerância antes de confirmar que o usuário saiu do Instagram de fato.
    // Fechar a bandeja de notificações/configurações rápidas passa brevemente
    // pelo launcher antes do Instagram recuperar o foco; sem esse atraso, esse
    // "pulo" transitório zerava a sessão à toa.
    const val EXIT_DEBOUNCE_MS = 2000L
    const val MAX_NODES_VISITED = 500
    const val MAX_TREE_DEPTH = 40

    // Resource-ids internos do Instagram para Reels contêm "clips" (nome interno
    // da Meta) ou "reel". Usado para só contar troca de conteúdo dentro de Reels.
    val REELS_RESOURCE_ID_HINTS = listOf("clips", "reel")

    // Sinais que mudam em tempo real mesmo sem trocar de reel (contadores de
    // curtidas/comentários/reposts sobem sozinhos em vídeos populares).
    // Excluídos do fingerprint para não impedir a confirmação de troca real.
    val VOLATILE_SIGNAL_KEYWORDS = listOf(
        "curtidas",
        "comentários",
        "salvamentos",
        "recompartilhamentos",
        "repostado",
        "curtiu esse reel",
        "curtido por",
        "seguido"
    )

    const val LOG_TAG = "ScrollDetector"

    const val HISTORY_DAYS = 14
}
