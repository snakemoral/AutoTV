package com.autotv.player.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/**
 * Vídeos do YouTube Kids, filtrados pela faixa etária escolhida, do mesmo catálogo do app YouTube Kids
 * (a seleção e o filtro por idade são feitos pelo próprio YouTube Kids). Os vídeos tocam no player normal.
 * As funções são BLOQUEANTES (rede): chame em Dispatchers.IO.
 */
object YouTubeKids {
    /** Faixas etárias do YouTube Kids: (código, nome mostrado). */
    val AGES = listOf(
        "PRESCHOOL" to "Até 4 anos",
        "YOUNGER" to "5 a 8 anos",
        "TWEEN" to "9 a 12 anos"
    )
    const val DEFAULT_AGE = "YOUNGER"

    private const val CLIENT_VERSION = "2.20250310.01.00"
    private const val CACHE_MS = 30 * 60 * 1000L
    /** Quantas seções do YouTube Kids (Programas, Música, Aprender…) são abertas para juntar vídeos. */
    private const val MAX_SECTIONS = 6

    private val cache = HashMap<String, Pair<Long, List<Item>>>()

    private fun call(endpoint: String, age: String, body: JSONObject): JSONObject {
        val client = JSONObject()
            .put("clientName", "WEB_KIDS").put("clientVersion", CLIENT_VERSION)
            .put("hl", "pt").put("gl", "BR")
            .put("kidsAppInfo", JSONObject().put("contentSettings", JSONObject()
                .put("corpusPreference", "KIDS_CORPUS_PREFERENCE_$age")
                .put("kidsNoSearchMode", "YT_KIDS_NO_SEARCH_MODE_OFF")))
        val (code, text) = Http.postJson(
            "https://www.youtubekids.com/youtubei/v1/$endpoint?prettyPrint=false",
            body.put("context", JSONObject().put("client", client)).toString(),
            mapOf(
                "User-Agent" to Http.UA_WEB,
                "Origin" to "https://www.youtubekids.com",
                "X-YouTube-Client-Name" to "76",
                "X-YouTube-Client-Version" to CLIENT_VERSION
            )
        )
        if (code != 200) error("O YouTube Kids recusou a consulta (HTTP $code)")
        return JSONObject(text)
    }

    private fun textOf(o: JSONObject?): String? {
        if (o == null) return null
        o.optString("simpleText").takeIf { it.isNotBlank() }?.let { return it }
        val runs = o.optJSONArray("runs") ?: return null
        return (0 until runs.length()).joinToString("") { runs.optJSONObject(it)?.optString("text").orEmpty() }
            .takeIf { it.isNotBlank() }
    }

    private fun seconds(text: String?): Long {
        if (text.isNullOrBlank()) return 0
        return text.split(":").mapNotNull { it.trim().toLongOrNull() }.fold(0L) { acc, n -> acc * 60 + n }
    }

    /** Junta os vídeos (objetos com "videoId" e título) e os endereços das seções da resposta. */
    private fun walk(node: Any?, videos: LinkedHashMap<String, Item>, sections: LinkedHashSet<Pair<String, String>>) {
        when (node) {
            is JSONObject -> {
                val id = node.optString("videoId")
                val title = textOf(node.optJSONObject("title"))
                if (id.length == 11 && title != null && !videos.containsKey(id)) {
                    val channel = textOf(node.optJSONObject("longBylineText"))
                        ?: textOf(node.optJSONObject("shortBylineText")) ?: textOf(node.optJSONObject("ownerText"))
                    val thumbs = node.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                    val thumb = thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url")?.takeIf { it.isNotBlank() }
                        ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
                    videos[id] = youtubeItem(
                        title, "https://www.youtube.com/watch?v=$id", channel,
                        if (thumb.startsWith("//")) "https:$thumb" else thumb,
                        false, seconds(textOf(node.optJSONObject("lengthText")))
                    )
                }
                node.optJSONObject("browseEndpoint")?.let { b ->
                    val bid = b.optString("browseId")
                    if (bid.startsWith("FEkids") && bid != "FEkids_home") sections += bid to b.optString("params")
                }
                val names = node.keys()
                while (names.hasNext()) walk(node.opt(names.next()), videos, sections)
            }
            is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i), videos, sections)
        }
    }

    /** Vídeos da tela inicial do YouTube Kids para a faixa etária [age] (uma das [AGES]). */
    fun home(age: String = DEFAULT_AGE, force: Boolean = false): List<Item> {
        if (!force) synchronized(cache) {
            cache[age]?.let { (at, items) -> if (System.currentTimeMillis() - at < CACHE_MS) return items }
        }
        val videos = LinkedHashMap<String, Item>()
        val sections = LinkedHashSet<Pair<String, String>>()
        walk(call("browse", age, JSONObject().put("browseId", "FEkids_home")), videos, sections)
        // As seções (Programas, Música, Aprender, Explorar…) trazem mais vídeos: abre algumas ao mesmo tempo.
        val more = runBlocking(Dispatchers.IO) {
            sections.take(MAX_SECTIONS).map { (bid, params) ->
                async {
                    runCatching {
                        val body = JSONObject().put("browseId", bid)
                        if (params.isNotBlank()) body.put("params", params)
                        call("browse", age, body)
                    }.getOrNull()
                }
            }.awaitAll()
        }
        more.filterNotNull().forEach { walk(it, videos, LinkedHashSet()) }
        val items = videos.values.toList()
        if (items.isEmpty()) error("O YouTube Kids não devolveu vídeos agora. Tente de novo.")
        synchronized(cache) { cache[age] = System.currentTimeMillis() to items }
        return items
    }
}
