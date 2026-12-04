package com.autotv.player.ui

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autotv.player.data.Account
import com.autotv.player.data.Channel
import com.autotv.player.data.Http
import com.autotv.player.data.Item
import com.autotv.player.data.M3uParser
import com.autotv.player.data.Playlist
import com.autotv.player.data.Store
import com.autotv.player.data.YouTube
import com.autotv.player.data.streamItem
import com.autotv.player.player.PlayerHub
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.UUID

enum class HomeSection(val label: String) {
    TRENDING("Em alta"), SHORTS("Shorts"), KIDS("Kids"), LIVE("Ao vivo"), HISTORY("Histórico")
}

class MainViewModel : ViewModel() {
    val playlists = Store.playlists
    val favorites = Store.favorites
    val history = Store.history
    val following = Store.following

    // ---- YouTube: busca e início ----
    val ytResults = MutableStateFlow<List<Item>>(emptyList())
    /** Termo da busca atual; nulo = mostrando a página inicial. */
    val resultsFor = MutableStateFlow<String?>(null)
    /** Título da lista de resultados quando ela não é uma busca (ex.: vídeos de um canal). */
    val resultsTitle = MutableStateFlow<String?>(null)
    val homeSection = MutableStateFlow(HomeSection.TRENDING)
    val feed = MutableStateFlow<Pair<HomeSection, List<Item>>?>(null)
    val followingFeed = MutableStateFlow<List<Item>>(emptyList())

    val busy = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)

    private var followingFeedKey: String? = null

    /** Executa [block] em IO mostrando "ocupado" e reportando erros. */
    private var running = 0

    private fun <T> task(block: suspend () -> T, onDone: (T) -> Unit = {}): Job =
        viewModelScope.launch {
            running++
            busy.value = true
            try {
                val result = withContext(Dispatchers.IO) { block() }
                onDone(result)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e // tela fechada ou tarefa trocada: não é erro para mostrar
            } catch (e: Exception) {
                message.value = e.message ?: e.javaClass.simpleName
            } finally {
                // Só para de mostrar "carregando" quando todas as tarefas terminaram.
                running--
                busy.value = running > 0
            }
        }

    fun clearMessage() { message.value = null }

    init {
        // Avisos do player (ex.: falha ao curtir) aparecem como as outras mensagens do app.
        viewModelScope.launch { PlayerHub.notice.collect { message.value = it } }
    }

    fun play(items: List<Item>, index: Int) = PlayerHub.play(items, index)
    fun toggleFavorite(item: Item) = Store.toggleFavorite(item)
    fun clearHistory() = Store.clearHistory()

    // ---- Histórico sincronizado com a conta do YouTube ----
    val historySyncWanted = com.autotv.player.data.HistorySync.wanted
    val historySyncing = com.autotv.player.data.HistorySync.syncing
    fun setHistorySync(on: Boolean) = com.autotv.player.data.HistorySync.setWanted(on)

    fun syncHistory(force: Boolean = false) {
        viewModelScope.launch {
            com.autotv.player.data.HistorySync.sync(force)?.let { message.value = "Histórico da conta: $it" }
        }
    }

    // ---- Rádios online ----
    val radioStations = MutableStateFlow<List<Item>>(emptyList())
    /** Gênero escolhido ("" = mais ouvidas). */
    val radioGenre = MutableStateFlow("")
    /** Busca em andamento na aba Rádio; nulo = mostrando o gênero. */
    val radioQuery = MutableStateFlow<String?>(null)
    val radioLoading = MutableStateFlow(false)
    private var radioJob: Job? = null

    private fun loadRadio(block: () -> List<Item>) {
        radioJob?.cancel()
        radioLoading.value = true
        radioJob = viewModelScope.launch {
            try {
                radioStations.value = withContext(Dispatchers.IO) { block() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                radioStations.value = emptyList()
                message.value = e.message ?: e.javaClass.simpleName
            } finally {
                radioLoading.value = false
            }
        }
    }

    fun selectRadioGenre(tag: String, force: Boolean = false) {
        if (!force && radioQuery.value == null && radioGenre.value == tag && radioStations.value.isNotEmpty()) return
        radioGenre.value = tag
        radioQuery.value = null
        loadRadio { com.autotv.player.data.Radio.stations(tag, force) }
    }

    fun searchRadio(text: String) {
        val query = text.trim()
        if (query.isEmpty()) { selectRadioGenre(radioGenre.value, force = radioQuery.value != null); return }
        radioQuery.value = query
        loadRadio { com.autotv.player.data.Radio.search(query) }
    }

    // ---- Listas de TV ----
    private fun buildPlaylist(id: String, name: String, source: String, text: String): Playlist {
        val items = M3uParser.parse(text).map { streamItem(it.name, it.url, it.group, it.logo) }
        require(items.isNotEmpty()) { "Nenhum canal encontrado nessa lista" }
        return Playlist(id, name, source, items)
    }

    fun addPlaylistFromUrl(name: String, url: String) {
        val cleanUrl = url.trim()
        val cleanName = name.trim()
        if (YouTube.looksLikeLink(cleanUrl)) {
            task({ YouTube.loadPlaylist(cleanUrl) }) { (title, items) ->
                Store.putPlaylist(Playlist(UUID.randomUUID().toString(), cleanName.ifBlank { title }, cleanUrl, items))
            }
        } else {
            task({
                val text = Http.getText(cleanUrl)
                buildPlaylist(UUID.randomUUID().toString(), cleanName.ifBlank { cleanUrl.substringAfter("://").substringBefore('/') }, cleanUrl, text)
            }) { Store.putPlaylist(it) }
        }
    }

    fun addPlaylistFromFile(resolver: ContentResolver, uri: Uri, name: String) {
        task({
            val text = resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: error("Não foi possível abrir o arquivo")
            buildPlaylist(UUID.randomUUID().toString(), name.trim().ifBlank { "Minha lista" }, "", text)
        }) { Store.putPlaylist(it) }
    }

    fun refresh(p: Playlist) {
        if (p.source.isBlank()) { message.value = "Listas de arquivo não podem ser atualizadas"; return }
        task({
            if (YouTube.looksLikeLink(p.source)) {
                p.copy(items = YouTube.loadPlaylist(p.source).second)
            } else {
                buildPlaylist(p.id, p.name, p.source, Http.getText(p.source))
            }
        }) { Store.putPlaylist(it) }
    }

    fun remove(p: Playlist) = Store.removePlaylist(p.id)

    // ---- YouTube ----
    fun submitYoutube(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        when {
            YouTube.looksLikeLink(text) && YouTube.isPlaylistLink(text) ->
                task({ YouTube.loadPlaylist(text) }) { (title, items) ->
                    Store.putPlaylist(Playlist(UUID.randomUUID().toString(), title, text, items))
                    message.value = "Playlist \"$title\" salva em TV"
                }
            YouTube.looksLikeLink(text) ->
                task({ YouTube.itemFromLink(text) }) { PlayerHub.play(listOf(it), 0) }
            else ->
                task({ YouTube.search(text) }) { ytResults.value = it; resultsFor.value = text; resultsTitle.value = null }
        }
    }

    fun clearResults() { resultsFor.value = null; resultsTitle.value = null; ytResults.value = emptyList() }

    /** Mostra os vídeos de um canal na aba Início. */
    fun openChannel(channel: Channel) {
        task({ YouTube.channelVideos(channel) }) {
            ytResults.value = it
            resultsFor.value = channel.name
            resultsTitle.value = "Canal: ${channel.name}"
        }
    }

    /** Faixa etária escolhida na seção Kids (lembrada entre aberturas do app). */
    val kidsAge = MutableStateFlow(com.autotv.player.data.Prefs.kidsAge)

    fun selectKidsAge(age: String) {
        kidsAge.value = age
        com.autotv.player.data.Prefs.kidsAge = age
        selectHome(HomeSection.KIDS, force = true)
    }

    /** Categoria escolhida em "Em alta" (nulo = tudo). */
    val trendingCategory = MutableStateFlow<String?>(null)

    fun selectTrendingCategory(id: String?) {
        trendingCategory.value = id
        selectHome(HomeSection.TRENDING, force = true)
    }

    /** [force] recarrega a aba; [refresh] ignora também o que estava guardado e busca de novo no YouTube. */
    private var feedJob: Job? = null

    fun selectHome(section: HomeSection, force: Boolean = false, refresh: Boolean = false) {
        homeSection.value = section
        if (section == HomeSection.HISTORY) return
        if (!force && !refresh && feed.value?.first == section) return
        // Só a aba escolhida por último carrega: trocando rápido (Em alta -> Shorts), a lista que chegasse
        // atrasada substituía a da aba aberta e a tela ficava vazia.
        feedJob?.cancel()
        feedJob = loadFeed(section, refresh)
    }

    private fun loadFeed(section: HomeSection, refresh: Boolean): Job {
        // O YouTube acabou com a página "Em alta" antiga: aqui ela é a mistura das categorias em alta
        // (música, jogos, filmes, ao vivo), a mesma lista que o carro mostra em "YouTube".
        return if (section == HomeSection.LIVE) task({ YouTube.kiosk("live") }) { feed.value = section to it }
        else if (section == HomeSection.SHORTS) task({ YouTube.shorts() }) { feed.value = section to it }
        else if (section == HomeSection.KIDS) {
            val age = kidsAge.value
            task({ com.autotv.player.data.YouTubeKids.home(age, refresh) }) { feed.value = section to it }
        }
        else {
            val cat = YouTube.CATEGORIES.firstOrNull { it.id == trendingCategory.value }
            task({
                (if (cat == null) YouTube.homeFeed(refresh) else YouTube.loadCategory(cat, refresh))
                    .ifEmpty { error("O YouTube não devolveu vídeos em alta agora. Tente de novo.") }
            }) { feed.value = section to it }
        }
    }

    /** Link compartilhado a partir do app do YouTube. */
    fun handleShared(text: String) {
        val link = Regex("""https?://\S+""").find(text)?.value ?: return
        if (YouTube.looksLikeLink(link)) submitYoutube(link)
    }

    // ---- Canais seguidos (no lugar do login) ----
    /** [list] só faz a tela se atualizar quando a lista muda; a comparação reconhece o mesmo canal com
     *  endereços diferentes (como no player). */
    @Suppress("UNUSED_PARAMETER")
    fun isFollowing(url: String?, list: List<Channel>) = Store.isFollowing(url)

    fun toggleFollow(item: Item) {
        val url = item.channelUrl ?: return
        Store.setFollowing(Channel(url, item.group ?: "Canal"), !Store.isFollowing(url))
    }

    fun unfollow(url: String) = Store.unfollow(url)

    /** Importa as inscrições do Google Takeout: aceita o subscriptions.csv ou o .zip inteiro do Takeout. */
    fun importSubscriptions(resolver: ContentResolver, uri: Uri) {
        task({
            // Lido aos poucos: o .zip do Takeout pode ter centenas de MB (com vídeos) e não cabe na memória.
            val input = resolver.openInputStream(uri)?.buffered() ?: error("Não foi possível abrir o arquivo")
            val text = input.use { stream ->
                stream.mark(4)
                val isZip = stream.read() == 'P'.code && stream.read() == 'K'.code
                stream.reset()
                if (isZip) {
                    // É o .zip do Takeout: procura o CSV de inscrições lá dentro.
                    var found: String? = null
                    val zip = java.util.zip.ZipInputStream(stream)
                    while (found == null) {
                        val e = zip.nextEntry ?: break
                        if (!e.isDirectory && e.name.endsWith(".csv", true)) {
                            val t = zip.readBytes().toString(Charsets.UTF_8)
                            if (CHANNEL_ID.containsMatchIn(t)) found = t
                        }
                    }
                    found ?: error("Não achei o arquivo de inscrições dentro do .zip")
                } else stream.readBytes().toString(Charsets.UTF_8)
            }

            val channels = text.lineSequence().mapNotNull { line ->
                val id = CHANNEL_ID.find(line)?.value ?: return@mapNotNull null
                // Formato do Takeout: id, endereço, nome. O nome é o que vem depois da segunda vírgula.
                val name = line.split(',', limit = 3).getOrNull(2)?.trim()?.trim('"')?.ifBlank { null } ?: "Canal"
                Channel("https://www.youtube.com/channel/$id", name)
            }.distinctBy { it.url }.toList()
            require(channels.isNotEmpty()) {
                "Nenhuma inscrição encontrada nesse arquivo. Escolha o subscriptions.csv (ou inscrições.csv) do Google Takeout."
            }
            channels
        }) {
            Store.followAll(it)
            message.value = "${it.size} canais importados"
            loadFollowingFeed(force = true)
        }
    }

    // ---- Vídeos guardados no celular ----
    val localVideos = MutableStateFlow<List<Item>>(emptyList())

    fun loadLocalVideos(context: android.content.Context) {
        val app = context.applicationContext
        task({ com.autotv.player.data.LocalVideos.list(app) }) { localVideos.value = it }
    }

    // ---- Conta Google (login por código, como nas TVs) ----
    /** Código a mostrar enquanto o usuário autoriza no navegador; nulo = sem login em andamento. */
    val loginCode = MutableStateFlow<Account.DeviceCode?>(null)
    val signedIn = Account.signedIn
    private var loginJob: Job? = null

    fun startLogin() {
        loginJob?.cancel()
        loginJob = viewModelScope.launch {
            try {
                val code = withContext(Dispatchers.IO) { Account.requestCode() }
                loginCode.value = code
                val ok = withContext(Dispatchers.IO) { Account.awaitAuthorization(code) }
                loginCode.value = null
                if (!ok) { message.value = "O código venceu. Toque em Entrar para gerar outro."; return@launch }
                message.value = "Conta conectada"
                com.autotv.player.data.HistorySync.syncInBackground(force = true)
                // Tenta também copiar a lista de canais para o app (se a API permitir).
                val channels = withContext(Dispatchers.IO) { runCatching { Account.subscribedChannels() }.getOrDefault(emptyList()) }
                if (channels.isNotEmpty()) {
                    Store.followAll(channels)
                    message.value = "Conta conectada: ${channels.size} canais"
                }
                loadFollowingFeed(force = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loginCode.value = null
                message.value = e.message ?: e.javaClass.simpleName
            }
        }
    }

    fun cancelLogin() { loginJob?.cancel(); loginCode.value = null }

    fun signOut() { Account.signOut(); followingFeedKey = null; followingFeed.value = emptyList(); loadFollowingFeed() }

    /** Novidades de "Seguindo": pela conta Google, se conectada; senão pelos canais salvos. */
    fun loadFollowingFeed(force: Boolean = false) {
        val key = "${Account.signedIn.value}|" + following.value.joinToString("|") { it.url }
        if (!force && key == followingFeedKey) return
        followingFeedKey = key
        if (!Account.signedIn.value && following.value.isEmpty()) { followingFeed.value = emptyList(); return }
        followingLoading.value = true
        // Uma carga por vez: a mais nova cancela a anterior (senão a antiga podia chegar depois e ganhar).
        followingJob?.cancel()
        followingJob = viewModelScope.launch {
            val me = coroutineContext[Job]
            try {
                followingFeed.value = withContext(Dispatchers.IO) { Account.followingItems(force) }
                followingError.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                followingFeed.value = emptyList()
                followingError.value = e.message ?: e.javaClass.simpleName
            } finally {
                // Cancelada por uma carga mais nova: quem desliga o "carregando" é a nova.
                if (followingJob === me) followingLoading.value = false
            }
        }
    }

    private var followingJob: Job? = null
    val followingLoading = MutableStateFlow(false)
    val followingError = MutableStateFlow<String?>(null)

    private companion object {
        val CHANNEL_ID = Regex("UC[\\w-]{22}")
    }
}
