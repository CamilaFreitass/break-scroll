package com.camidev.breakscroll.accessibility

/**
 * Estado da sessão atual, compartilhado em memória entre o
 * AccessibilityService e a Activity (mesmo processo). Existe porque a
 * Activity pode ser recriada enquanto o serviço continua rodando, e nesse
 * caso ela precisa conseguir ler o valor atual diretamente, sem esperar
 * o próximo broadcast.
 */
object ScrollSessionState {
    @Volatile
    var sessionCount: Int = 0

    @Volatile
    var instagramForeground: Boolean = false
}
