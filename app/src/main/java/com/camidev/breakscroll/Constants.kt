package com.camidev.breakscroll

object Constants {
    const val INSTAGRAM_PACKAGE = "com.instagram.android"

    const val NOTIFICATION_CHANNEL_ID = "scroll_tracking"
    const val NOTIFICATION_ID = 1001

    const val ACTION_SCROLL_UPDATE = "com.camidev.breakscroll.ACTION_SCROLL_UPDATE"
    const val EXTRA_TODAY_COUNT = "extra_today_count"
    const val EXTRA_SESSION_COUNT = "extra_session_count"
    const val EXTRA_INSTAGRAM_FOREGROUND = "extra_instagram_foreground"

    // Tuning: ajustar depois de testar contra o app real do Instagram.
    const val DEBOUNCE_MS = 300L
    const val TOP_K_NODES = 3
    const val MAX_NODES_VISITED = 500
    const val MAX_TREE_DEPTH = 40

    // Resource-ids internos do Instagram para Reels contêm "clips" (nome interno
    // da Meta) ou "reel". Usado para só contar troca de conteúdo dentro de Reels.
    val REELS_RESOURCE_ID_HINTS = listOf("clips", "reel")

    const val LOG_TAG = "ScrollDetector"

    const val HISTORY_DAYS = 14
}
