package com.autotv.player.data

import android.content.Context
import android.content.SharedPreferences

/** Preferências simples compartilhadas pelo celular e pelo carro. */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        sp = context.applicationContext.getSharedPreferences("autotv", Context.MODE_PRIVATE)
    }

    /** Interface avançada do carro (botões, barra de progresso, brilho, legendas). false = modo simples. */
    var carAdvancedUi: Boolean
        get() = sp.getBoolean("car_adv", true)
        set(v) { sp.edit().putBoolean("car_adv", v).apply() }

    /** Brilho do vídeo no carro: 0.15 (escuro) a 1.0 (sem escurecer). */
    var brightness: Float
        get() = sp.getFloat("bright", 1f)
        set(v) { sp.edit().putFloat("bright", v.coerceIn(0.15f, 1f)).apply() }

    /** Altura de vídeo preferida (0 = automático, o melhor até 1080p). */
    var preferredHeight: Int
        get() = sp.getInt("pref_h", 0)
        set(v) { sp.edit().putInt("pref_h", v).apply() }

    /** Última página aberta no navegador. */
    var browserUrl: String
        get() = sp.getString("browser_url", null) ?: Browser.HOME
        set(v) { sp.edit().putString("browser_url", v).apply() }

    /** Favoritos do navegador: pares (título, endereço). */
    var bookmarks: List<Pair<String, String>>
        get() = runCatching {
            val arr = org.json.JSONArray(sp.getString("bookmarks", "[]"))
            (0 until arr.length()).map { arr.getJSONObject(it).let { o -> o.getString("t") to o.getString("u") } }
        }.getOrDefault(emptyList())
        set(v) {
            val arr = org.json.JSONArray()
            v.forEach { (t, u) -> arr.put(org.json.JSONObject().put("t", t).put("u", u)) }
            sp.edit().putString("bookmarks", arr.toString()).apply()
        }

    fun isBookmarked(url: String) = bookmarks.any { it.second == url }

    /** Adiciona ou remove a página dos favoritos; devolve true se ficou salva. */
    fun toggleBookmark(title: String, url: String): Boolean {
        val list = bookmarks
        return if (list.any { it.second == url }) { bookmarks = list.filter { it.second != url }; false }
        else { bookmarks = list + (title.ifBlank { url } to url); true }
    }

    /** true quando o vídeo foi interrompido pela desconexão do carro e deve voltar a tocar ao reconectar. */
    var resumeInCar: Boolean
        get() = sp.getBoolean("resume_car", false)
        set(v) { sp.edit().putBoolean("resume_car", v).apply() }

    /** Faixa etária da aba Kids (código do YouTube Kids: PRESCHOOL, YOUNGER ou TWEEN). */
    var kidsAge: String
        get() = sp.getString("kids_age", null) ?: YouTubeKids.DEFAULT_AGE
        set(v) { sp.edit().putString("kids_age", v).apply() }

    /** Sincronizar o histórico com a conta do YouTube (só tem efeito com a conta Google conectada). */
    var syncHistory: Boolean
        get() = sp.getBoolean("sync_history", true)
        set(v) { sp.edit().putBoolean("sync_history", v).apply() }

    /** Idioma de legenda preferido ("" = desligada). */
    var subtitleLang: String
        get() = sp.getString("sub_lang", "") ?: ""
        set(v) { sp.edit().putString("sub_lang", v).apply() }
}
