package com.autotv.player.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import com.autotv.player.data.YouTube
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.autotv.player.data.Item
import com.autotv.player.data.Playlist
import com.autotv.player.data.Prefs
import com.autotv.player.player.PlayerHub

@Composable
fun AutoTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(), content = content)
}

@Composable
fun AppRoot(vm: MainViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // O navegador é criado na primeira vez que a aba Web abre e fica vivo ao trocar de aba.
    val browser = remember { mutableStateOf<BrowserState?>(null) }
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    val now by PlayerHub.nowPlaying.collectAsState()
    val busy by vm.busy.collectAsState()
    val message by vm.message.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); vm.clearMessage() }
    }
    LaunchedEffect(now) { if (now == null) fullscreen = false }
    val carActive by PlayerHub.carActive.collectAsState()
    // Virar o celular para deitado entra na tela cheia; voltar para em pé sai.
    RotationFullscreen(active = now != null && !carActive, fullscreen = fullscreen) { fullscreen = it }
    val web = browser.value
    val webFullscreen = tab == 4 && web != null && web.siteFullscreen != null
    FullscreenEffect((fullscreen && now != null) || webFullscreen)
    if (webFullscreen && web != null) {
        BrowserFullscreen(web)
        return
    }

    val current = now
    if (fullscreen && current != null) {
        BackHandler { fullscreen = false }
        PlayerSurface(current, true, { fullscreen = false }, Modifier.fillMaxSize())
        return
    }

    // Voltar em outra aba leva para Início; só na tela inicial o voltar sai do app.
    // (Os voltar de dentro de cada aba, como fechar uma busca ou voltar página no navegador, vêm antes.)
    BackHandler(enabled = tab != 0) { tab = 0 }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0 },
                    icon = { Icon(Icons.Default.Home, null) }, label = { NavLabel("Início") })
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1 },
                    icon = { Icon(Icons.Default.Person, null) }, label = { NavLabel("Seguindo") })
                NavigationBarItem(selected = tab == 2, onClick = { tab = 2 },
                    icon = { Icon(Icons.Default.Menu, null) }, label = { NavLabel("TV/Rádio") })
                NavigationBarItem(selected = tab == 3, onClick = { tab = 3 },
                    icon = { Icon(Icons.Default.PlayArrow, null) }, label = { NavLabel("Baixados") })
                NavigationBarItem(selected = tab == 4, onClick = { tab = 4 },
                    icon = { Icon(Icons.Default.Search, null) }, label = { NavLabel("Web") })
                NavigationBarItem(selected = tab == 5, onClick = { tab = 5 },
                    icon = { Icon(Icons.Default.Favorite, null) }, label = { NavLabel("Favoritos") })
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (current != null) PlayerPanel(vm, current, onFullscreen = { fullscreen = true }, onOpenChannel = { tab = 0 })
            if (busy) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(8.dp))
            when (tab) {
                0 -> HomeTab(vm)
                1 -> FollowingTab(vm)
                2 -> TvRadioTab(vm)
                3 -> LocalTab(vm)
                4 -> BrowserTab(browser)
                else -> LibraryTab(vm)
            }
        }
    }
}

/**
 * Rótulo da barra inferior. São seis abas, então cada uma tem pouca largura: a letra é um pouco menor
 * que o padrão e o texto nunca quebra nem é cortado ("Seguindo", "TV/Rádio" e "Favoritos" cabem inteiros).
 */
@Composable
private fun NavLabel(text: String) {
    Text(
        text, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible,
        fontSize = 10.sp, letterSpacing = 0.sp
    )
}

/**
 * Acompanha a posição física do celular (pelo sensor, mesmo com a rotação automática do Android travada):
 * ao deitar o aparelho com um vídeo aberto, entra na tela cheia; ao colocá-lo em pé, sai.
 * Só reage quando a posição muda, para não brigar com os botões de entrar e sair da tela cheia.
 */
@Composable
private fun RotationFullscreen(active: Boolean, fullscreen: Boolean, setFullscreen: (Boolean) -> Unit) {
    val context = LocalContext.current
    val isFull by rememberUpdatedState(fullscreen)
    val set by rememberUpdatedState(setFullscreen)
    DisposableEffect(active) {
        if (!active) return@DisposableEffect onDispose { }
        var last = 0 // 0 = ainda não sabe, 1 = em pé, 2 = deitado
        var pending = 0
        var pendingSince = 0L
        val listener = object : android.view.OrientationEventListener(context) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees == ORIENTATION_UNKNOWN) return
                val state = when {
                    degrees <= 25 || degrees >= 335 || degrees in 155..205 -> 1
                    degrees in 65..115 || degrees in 245..295 -> 2
                    else -> return // inclinado no meio do caminho: espera definir
                }
                // A posição precisa ficar firme por meio segundo (evita trocas ao balançar o celular).
                val now = android.os.SystemClock.uptimeMillis()
                if (state != pending) { pending = state; pendingSince = now; return }
                if (now - pendingSince < 500 || state == last) return
                val first = last == 0
                last = state
                when {
                    state == 2 && !isFull -> set(true)
                    state == 1 && isFull && !first -> set(false)
                }
            }
        }
        if (listener.canDetectOrientation()) listener.enable()
        onDispose { listener.disable() }
    }
}

/** Tela cheia: paisagem + esconde as barras do sistema. */
@Composable
private fun FullscreenEffect(enabled: Boolean) {
    val view = LocalView.current
    val activity = LocalContext.current as? Activity
    LaunchedEffect(enabled) {
        activity ?: return@LaunchedEffect
        activity.requestedOrientation =
            if (enabled) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val controller = WindowCompat.getInsetsController(activity.window, view)
        if (enabled) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

// ---------------------------------------------------------------- Início (YouTube)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeTab(vm: MainViewModel) {
    var query by rememberSaveable { mutableStateOf("") }
    val results by vm.ytResults.collectAsState()
    val resultsFor by vm.resultsFor.collectAsState()
    val resultsTitle by vm.resultsTitle.collectAsState()
    val section by vm.homeSection.collectAsState()
    val feed by vm.feed.collectAsState()
    val history by vm.history.collectAsState()
    val signedIn by vm.signedIn.collectAsState()

    LaunchedEffect(Unit) { vm.selectHome(section) }
    // Voltar fecha a busca (ou a lista de um canal); depois, de outra seção volta para "Em alta".
    BackHandler(enabled = resultsFor != null) { vm.clearResults() }
    BackHandler(enabled = resultsFor == null && section != HomeSection.TRENDING) { vm.selectHome(HomeSection.TRENDING) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("Buscar no YouTube ou colar link") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.submitYoutube(query) }),
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { vm.submitYoutube(query) }) { Icon(Icons.Default.Search, "Buscar") }
        }

        if (resultsFor != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(resultsTitle ?: "Resultados para \"$resultsFor\"", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = { vm.clearResults() }) { Text("Limpar") }
            }
            MediaList(vm, results)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HomeSection.values().forEach { s ->
                    FilterChip(
                        selected = section == s,
                        onClick = { vm.selectHome(s, force = section == s) },
                        label = { Text(s.label) }
                    )
                }
            }
            if (section != HomeSection.HISTORY) {
                val category by vm.trendingCategory.collectAsState()
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { vm.selectHome(section, refresh = true) }) { Icon(Icons.Default.Refresh, "Atualizar") }
                    if (section == HomeSection.KIDS) {
                        // Faixa etária do YouTube Kids: os vídeos já vêm filtrados para a idade escolhida.
                        val age by vm.kidsAge.collectAsState()
                        com.autotv.player.data.YouTubeKids.AGES.forEach { (id, label) ->
                            FilterChip(selected = age == id, onClick = { vm.selectKidsAge(id) }, label = { Text(label) })
                        }
                    }
                    if (section == HomeSection.TRENDING) {
                        FilterChip(selected = category == null, onClick = { vm.selectTrendingCategory(null) }, label = { Text("Tudo") })
                        YouTube.CATEGORIES.filter { it.id != "live" }.forEach { c ->
                            FilterChip(selected = category == c.id, onClick = { vm.selectTrendingCategory(c.id) }, label = { Text(c.title) })
                        }
                    }
                }
            }
            val items: List<Item> = when (section) {
                HomeSection.HISTORY -> history
                else -> feed?.takeIf { it.first == section }?.second.orEmpty()
            }
            if (section == HomeSection.HISTORY && (history.isNotEmpty() || signedIn)) {
                val syncWanted by vm.historySyncWanted.collectAsState()
                val syncing by vm.historySyncing.collectAsState()
                // Ao abrir a aba, traz o que foi visto no YouTube do celular e da TV.
                LaunchedEffect(signedIn, syncWanted) { vm.syncHistory() }
                MediaList(vm, items, header = {
                    Column {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (signedIn) {
                                FilterChip(
                                    selected = syncWanted,
                                    onClick = { vm.setHistorySync(!syncWanted) },
                                    label = { Text("Sincronizar com o YouTube") }
                                )
                                if (syncWanted) {
                                    IconButton(onClick = { vm.syncHistory(force = true) }, enabled = !syncing) {
                                        Icon(Icons.Default.Refresh, "Atualizar")
                                    }
                                }
                            }
                            if (history.isNotEmpty()) {
                                TextButton(onClick = { vm.clearHistory() }) { Text("Limpar histórico") }
                            }
                        }
                        if (history.isEmpty()) {
                            Text(
                                if (syncing) "Buscando o histórico da conta…" else "Nada assistido ainda.",
                                Modifier.padding(16.dp), color = MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                })
            } else {
                if (items.isEmpty()) {
                    Text(
                        if (section == HomeSection.HISTORY) "Nada assistido ainda." else "Carregando… toque na aba de novo para atualizar.",
                        Modifier.padding(16.dp), color = MaterialTheme.colorScheme.outline
                    )
                }
                MediaList(vm, items)
            }
        }
    }
}

// ---------------------------------------------------------------- Seguindo (substitui o login)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FollowingTab(vm: MainViewModel) {
    val channels by vm.following.collectAsState()
    val feed by vm.followingFeed.collectAsState()
    val signedIn by vm.signedIn.collectAsState()
    val loginCode by vm.loginCode.collectAsState()
    val loading by vm.followingLoading.collectAsState()
    val feedError by vm.followingError.collectAsState()
    var manage by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = manage) { manage = false }
    val ctx = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) vm.importSubscriptions(ctx.contentResolver, uri)
    }

    LaunchedEffect(channels, signedIn) { vm.loadFollowingFeed() }

    loginCode?.let { code -> LoginDialog(code.userCode, code.url, onCancel = { vm.cancelLogin() }) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (signedIn) TextButton(onClick = { vm.signOut() }) { Text("Sair da conta") }
            else TextButton(onClick = { vm.startLogin() }) { Text("Entrar com Google") }
            TextButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Importar arquivo") }
            if (signedIn || channels.isNotEmpty()) {
                IconButton(onClick = { vm.loadFollowingFeed(force = true) }) { Icon(Icons.Default.Refresh, "Atualizar") }
            }
            if (channels.isNotEmpty()) {
                TextButton(onClick = { manage = !manage }) { Text(if (manage) "Concluir" else "Canais (${channels.size})") }
            }
        }
        if (!signedIn && channels.isEmpty()) {
            Text(
                "Para ver os vídeos dos canais em que você é inscrito:\n\n" +
                    "• Toque em \"Entrar com Google\". O app mostra um código; você digita em google.com/device " +
                    "no navegador, onde faz a senha e a verificação em duas etapas. O app não vê sua senha.\n\n" +
                    "• Ou toque em \"Importar arquivo\" e escolha o subscriptions.csv (ou o .zip inteiro) do Google Takeout.\n\n" +
                    "Você também pode abrir um vídeo e tocar em Seguir.",
                Modifier.padding(16.dp), color = MaterialTheme.colorScheme.outline
            )
        } else if (manage && channels.isNotEmpty()) {
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(channels, key = { _, c -> c.url }) { _, c ->
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(c.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton(onClick = { vm.unfollow(c.url) }) { Icon(Icons.Default.Delete, "Deixar de seguir") }
                    }
                }
            }
        } else {
            if (loading && feed.isEmpty()) {
                Text("Carregando novidades…", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.outline)
            }
            feedError?.let { Text("Não deu para carregar: $it", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            var filter by rememberSaveable { mutableStateOf("all") }
            if (YouTube.canFilterFollowing(feed)) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    YouTube.FOLLOWING_FILTERS.forEach { (id, label) ->
                        FilterChip(selected = filter == id, onClick = { filter = id }, label = { Text(label) })
                    }
                }
            }
            MediaList(vm, YouTube.filterFollowing(feed, filter))
        }
    }
}

@Composable
private fun LoginDialog(userCode: String, url: String, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Entrar com Google") },
        text = {
            Column {
                Text("1. Abra $url no navegador (neste celular ou em outro aparelho).")
                Spacer(Modifier.width(8.dp))
                Text("2. Digite este código:")
                Text(userCode, Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.headlineMedium)
                Text("3. Escolha sua conta e confirme. Esta tela fecha sozinha quando o Google autorizar.")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val clip = ctx.getSystemService(android.content.ClipboardManager::class.java)
                clip?.setPrimaryClip(android.content.ClipData.newPlainText("Código", userCode))
                runCatching {
                    ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url)))
                }
            }) { Text("Copiar código e abrir") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancelar") } }
    )
}

// ---------------------------------------------------------------- TV (listas M3U)

@Composable
fun PlaylistsTab(vm: MainViewModel) {
    val lists by vm.playlists.collectAsState()
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    val open = lists.firstOrNull { it.id == openId }
    // Voltar com uma lista de canais aberta volta para as listas.
    BackHandler(enabled = open != null) { openId = null }

    Box(Modifier.fillMaxSize()) {
        if (open == null) {
            if (lists.isEmpty()) {
                Text(
                    "Nenhuma lista ainda.\nToque em + para adicionar uma URL M3U, um arquivo, ou o link de uma playlist do YouTube.",
                    Modifier.padding(24.dp)
                )
            }
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(lists, key = { _, p -> p.id }) { _, p ->
                    Column(Modifier.fillMaxWidth().clickable { openId = p.id }.padding(16.dp)) {
                        Text(p.name, style = MaterialTheme.typography.titleMedium)
                        Text("${p.items.size} itens", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            FloatingActionButton(
                onClick = { showAdd = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
            ) { Icon(Icons.Default.Add, "Adicionar lista") }
        } else {
            PlaylistDetail(vm, open, onBack = { openId = null })
        }
    }

    if (showAdd) AddPlaylistDialog(vm, onDismiss = { showAdd = false })
}

@Composable
fun PlaylistDetail(vm: MainViewModel, playlist: Playlist, onBack: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    // Chave pela identidade da lista (não pelo conteúdo): comparar listas de TV com milhares de canais a
    // cada letra digitada deixava a busca lenta.
    val filtered = remember(System.identityHashCode(playlist.items), query) {
        if (query.isBlank()) playlist.items
        else playlist.items.filter {
            it.title.contains(query, ignoreCase = true) || (it.group?.contains(query, ignoreCase = true) == true)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Voltar") }
            Text(playlist.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { vm.refresh(playlist) }) { Icon(Icons.Default.Refresh, "Atualizar") }
            IconButton(onClick = { vm.remove(playlist); onBack() }) { Icon(Icons.Default.Delete, "Remover") }
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            label = { Text("Buscar canal ou categoria") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
        )
        MediaList(vm, filtered)
    }
}

@Composable
fun AddPlaylistDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    val ctx = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) { vm.addPlaylistFromFile(ctx.contentResolver, uri, name); onDismiss() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Adicionar lista") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Nome (opcional)") }, singleLine = true)
                OutlinedTextField(url, { url = it }, label = { Text("URL da lista M3U ou playlist do YouTube") })
                OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Escolher arquivo M3U…")
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = url.isNotBlank(),
                onClick = { vm.addPlaylistFromUrl(name, url); onDismiss() }
            ) { Text("Adicionar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

// ---------------------------------------------------------------- Biblioteca (favoritos)

@Composable
fun LibraryTab(vm: MainViewModel) {
    val favs by vm.favorites.collectAsState()
    var carAdvanced by remember { mutableStateOf(Prefs.carAdvancedUi) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Interface avançada no carro")
                Text(
                    "Botões, barra de progresso, brilho e legendas. Se a tela do carro ficar preta, desligue (vale no próximo vídeo).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline
                )
            }
            Switch(checked = carAdvanced, onCheckedChange = { carAdvanced = it; Prefs.carAdvancedUi = it })
        }
        if (favs.isEmpty()) {
            Text("Nenhum favorito ainda. Toque no coração de um canal ou vídeo.", Modifier.padding(24.dp))
        }
        MediaList(vm, favs)
    }
}

// ---------------------------------------------------------------- TV e Rádio

/** Aba que junta as listas de TV (IPTV) e as rádios online. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TvRadioTab(vm: MainViewModel) {
    var radio by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = radio) { radio = false }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !radio, onClick = { radio = false }, label = { Text("TV") })
            FilterChip(selected = radio, onClick = { radio = true }, label = { Text("Rádio") })
        }
        if (radio) RadioTab(vm) else PlaylistsTab(vm)
    }
}

/** Rádios online: as mais ouvidas do Brasil, filtro por gênero e busca pelo nome. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadioTab(vm: MainViewModel) {
    val stations by vm.radioStations.collectAsState()
    val genre by vm.radioGenre.collectAsState()
    val searching by vm.radioQuery.collectAsState()
    val loading by vm.radioLoading.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(Unit) { if (stations.isEmpty()) vm.selectRadioGenre(genre) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("Buscar rádio pelo nome") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.searchRadio(query) }),
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { vm.searchRadio(query) }) { Icon(Icons.Default.Search, "Buscar") }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            com.autotv.player.data.Radio.GENRES.forEach { (tag, label) ->
                FilterChip(
                    selected = searching == null && genre == tag,
                    onClick = { query = ""; vm.selectRadioGenre(tag, force = genre == tag) },
                    label = { Text(label) }
                )
            }
        }
        searching?.let {
            Text("Resultados para \"$it\"", Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                style = MaterialTheme.typography.titleSmall)
        }
        if (stations.isEmpty()) {
            Text(
                if (loading) "Carregando rádios…" else "Nenhuma rádio para mostrar. Toque em um gênero para tentar de novo.",
                Modifier.padding(16.dp), color = MaterialTheme.colorScheme.outline
            )
        }
        MediaList(vm, stations)
    }
}
