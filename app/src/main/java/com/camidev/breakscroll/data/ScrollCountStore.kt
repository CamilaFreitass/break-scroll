package com.camidev.breakscroll.data

import android.content.Context
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Persiste a contagem diária de trocas de post em SharedPreferences, como um
 * mapa JSON simples de "yyyy-MM-dd" -> contagem. Não há rollover explícito a
 * fazer: cada dia é uma chave nova, e o "hoje" é sempre lido pela data atual.
 */
class ScrollCountStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private fun todayKey(): String = dateFormat.format(Date())

    /** Incrementa a contagem do dia atual e retorna o novo total de hoje. */
    fun recordPostChange(): Int {
        val history = readHistory()
        val key = todayKey()
        val newCount = (history.optInt(key, 0)) + 1
        history.put(key, newCount)
        prefs.edit().putString(KEY_HISTORY, history.toString()).apply()
        return newCount
    }

    fun getTodayCount(): Int = readHistory().optInt(todayKey(), 0)

    /** Retorna os últimos [days] dias (mais recente primeiro) como pares data/contagem. */
    fun getHistory(days: Int): List<Pair<String, Int>> {
        val history = readHistory()
        val calendar = java.util.Calendar.getInstance()
        val result = mutableListOf<Pair<String, Int>>()
        repeat(days) {
            val key = dateFormat.format(calendar.time)
            result.add(key to history.optInt(key, 0))
            calendar.add(java.util.Calendar.DAY_OF_MONTH, -1)
        }
        return result
    }

    private fun readHistory(): JSONObject {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return JSONObject()
        return try {
            JSONObject(raw)
        } catch (e: Exception) {
            JSONObject()
        }
    }

    /** Limite máximo de reels por sessão. 0 significa "sem limite". */
    fun getMaxLimit(): Int = prefs.getInt(KEY_MAX_LIMIT, 0)

    fun setMaxLimit(limit: Int) {
        prefs.edit().putInt(KEY_MAX_LIMIT, limit).apply()
    }

    companion object {
        private const val PREFS_NAME = "scroll_count_store"
        private const val KEY_HISTORY = "daily_history"
        private const val KEY_MAX_LIMIT = "max_limit_per_session"
    }
}
