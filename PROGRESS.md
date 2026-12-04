# Estado do projeto (para retomar após limite de uso)
Última atualização: 2026-12-03 (v1.2.0).

- Repositório: github.com/snakemoral/AutoTV, branch main. Cada push compila sozinho (GitHub Actions) e
  publica o APK numa Release por versão (AutoTV-X.Y.Z.apk), marcada como a mais recente. Trabalhar no clone em /home/claude/autotv-repo.
- v0.2.0 compilou e foi testada pelo usuário no celular e no carro (YouTube, player e controles funcionam).
- v0.3.0 (pedidos do usuário após o teste):
  1. Carro: barra do Android Auto no player reduzida a um botão (o mínimo exigido).
  2. Carro: listas de vídeo desenhadas pelo app (car/CarBrowse.kt), cartões grandes e título pequeno.
     A superfície do carro agora tem dono único (car/CarSurface.kt); as telas se registram como clientes.
  3. Vídeos gravados com qualidade "Automático": manifesto DASH montado em YouTube.buildDash e tocado
     por PlayerHub (modo "trilhas", igual às lives). O modo antigo fica como reserva.
  4. Carro: brilho por camada preta com cor (não alpha), passos de 15%, e arrastar o dedo para cima/baixo.
  5. Inscrições: feed por RSS (todos os canais), importação aceita CSV em qualquer idioma e o .zip do
     Takeout, e login Google por código de TV (data/Account.kt), com a chave cifrada no Android Keystore.
- v0.3.1: rodinha de carregamento no botão central (PlayerHub.loading), recarga ao trocar de rede
  (PlayerHub.watchNetwork), foco de áudio (pausa o Spotify), pausa ao desconectar do carro, celular abre
  em Seguindo, idiomas de áudio sem repetição.
- v0.4.0: aba Baixados (data/LocalVideos.kt, vídeos da galeria; os do YouTube Premium são cifrados e não
  dá para ler), navegador no celular (ui/MoreTabs.kt) e no carro (car/CarBrowser.kt, WebView na tela
  virtual; digitação pelo teclado do Android Auto), carro abre em Seguindo, menu do carro com TV (IPTV)
  no topo, busca forçada em pt-BR. Celular voltou a abrir em Início.
- v0.4.1: manifesto DASH com todos os codecs/qualidades (4K, 60 fps; AV1 só se for o único no topo; HDR só
  sem alternativa) e UMA versão de áudio por idioma (as repetições vinham do menu embutido do PlayerView,
  que lista cada representação). Navegador: botões "pausar/tocar" e "tela cheia" próprios (JS em
  data/Browser.kt) e suporte à tela cheia pedida pelo site, no celular e no carro.
- v0.4.2: "Em alta" do celular usa YouTube.homeFeed() (o quiosque "Trending" antigo não existe mais);
  lista de qualidade mostra também as que o aparelho diz não decodificar (marcadas) e inclui AV1;
  navegador ganhou avançar e favoritos (Prefs.bookmarks) e perdeu os botões próprios de pausar/tela cheia.
  O navegador usa o WebView do sistema (Chromium): codecs, WebGL, Wasm etc. vêm dele, não do app.
- v0.5.0: carro abre em car/CarHub.kt (HubScreen): abas no topo, "Em alta" primeiro, filtros e "Atualizar"
  no topo da lista. Ao vivo: barra de progresso permite voltar no trecho disponível e o rótulo "AO VIVO"
  é o botão de retorno (carro e celular; PlayerHub.liveSeekable/behindLive/seekToLive). Celular: atualizar
  e categorias em "Em alta", filtros em "Seguindo" (só quando a lista traz duração/ao vivo).
  O menu em lista antigo (HomeScreen) ficou só para o modo simples.
- v0.5.1: continuar de onde parou. Store guarda a posição de cada vídeo (positions.json; chave = código
  do vídeo no YouTube, Store.positionKey) e a última fila (session.json). PlayerHub.savePosition grava a
  cada 5 s, ao pausar, ao avançar/voltar e ao trocar de vídeo; start() começa de PlayerHub.resumePosition.
  Lives e canais de TV não guardam posição. Desconexão do carro: PlayerHub.onCarDisconnected marca
  Prefs.resumeInCar se estava tocando; ao reconectar, TvCarAppService chama PlayerHub.resumeInCar() e abre
  direto no PlayerScreen. README sem as seções "Compilar" e "Se o YouTube parar" (pedido do usuário;
  a dica continua valendo: se o YouTube parar, atualizar NewPipeExtractor em app/build.gradle.kts).
- Dúvida em aberto: o usuário não viu qualidades acima de 1080p60 na v0.4.1. Causa não confirmada (ou o
  aparelho não declara suporte, ou o extrator não devolve esses streams). Pedir o nome de um vídeo de teste.
- Confirmado pelo usuário: tela dividida do Android Auto funciona (AutoTV no painel grande + cartão de música).
- NÃO testado em aparelho: v0.5.0 em diante (o usuário confirmou 0.7.1 funcionando no aparelho dele). O login e a leitura das inscrições da conta dependem de
  respostas do YouTube que não foi possível conferir daqui.
- v0.6.0: histórico sincronizado com a conta do YouTube (data/HistorySync.kt), só com login.
  Leitura: Account.watchHistory() (browse FEhistory como TVHTML5; a porcentagem vista vem de
  thumbnailOverlayResumePlaybackRenderer) e Store.mergeRemoteHistory junta com o histórico e as posições.
  Escrita: Account.reportStart/reportProgress chamam os endereços playbackTracking da resposta de
  /player (videostatsPlaybackUrl e videostatsWatchtimeUrl, mesmo método do yt-dlp --mark-watched);
  PlayerHub.reportToAccount avisa ao abrir, a cada 30 s, ao pausar e ao terminar. Interruptor em
  Início > Histórico (Prefs.syncHistory, ligado por padrão). "Limpar histórico" guarda os vídeos em
  hidden.json para não voltarem na sincronização. NADA disso pôde ser conferido contra o YouTube daqui
  (sem conta): se o histórico não vier ou não for gravado, conferir o formato das respostas.
- v0.7.0: canal, inscrição, gostei/não gostei e descrição junto do player. YouTube.resolve devolve
  YtMedia.details (VideoDetails: canal, foto, descrição, contagens) e YouTube.channelVideos lista os vídeos
  do canal. PlayerHub: details, rating, subscribed, notice, rate(), toggleSubscribe(), currentChannel().
  Account: videoState (endpoint next: likeStatus e subscribeButtonRenderer.subscribed), rate (like/like,
  like/dislike, like/removelike) e setSubscribed (subscription/subscribe e unsubscribe), tudo como TVHTML5.
  Celular: PlayerPanel (PlayerUi.kt); a lista do canal abre em Início (vm.openChannel, resultsTitle).
  Carro (só interface avançada): foto do canal e botões em CarPlayerPresentation; a lista do canal é
  empilhada por PlayerScreen. NÃO conferido contra o YouTube daqui (sem conta).
- v0.7.1: (1) correção do 👍 que aparecia marcado sem ter sido dado: Account.videoState pegava a
  primeira palavra "likeStatus" de qualquer lugar da resposta. Agora Account.ratingIn lê só
  videoMetadataRenderer.likeStatus (ou likeButton.likeButtonRenderer) e, na falta, os botões de
  transportControlsRenderer (mesma ordem do SmartTube/MediaServiceCore). (2) Aba Shorts (celular e carro):
  YouTube.shorts() usa reel/reel_item_watch + reel/reel_watch_sequence como cliente WEB, títulos pelo
  oEmbed, e cai para busca "#shorts" se o feed falhar. Não conferido contra o YouTube daqui.
- v0.8.0: rádios online (data/Radio.kt) pelo catálogo aberto Radio Browser
  (/json/stations/search, servidores de1/de2/nl1/at1/all.api.radio-browser.info, com troca automática).
  Cada rádio vira um Item do tipo STREAM (toca pelo mesmo caminho da IPTV; Favoritos funcionam).
  Celular: aba "TV/Rádio" (TvRadioTab) com gêneros e busca por nome. Carro: aba "Rádio" no HubScreen
  com gêneros (sem busca) e entrada "Rádios online" no modo simples. Não conferido contra o catálogo daqui.
- v0.8.3: velocidade. (1) Rádios: Radio.stations responde com a lista guardada em cacheDir/radio e
  renova em segundo plano depois de 6 h; Radio.warmUp() na abertura do app; servidor que respondeu vira
  o preferido; cliente Http.quick (desiste em 5 s). (2) Player: DefaultLoadControl começa a tocar com 1 s
  carregado (era 2,5 s) e volta de rebuffer com 2,5 s (era 5 s). (3) YouTube: YouTube.resolveCached guarda
  o resultado por 30 min (limpo ao trocar de rede; recarga por erro usa fresh = true), YouTube.prefetch
  prepara o próximo da fila 8 s depois de o atual começar e, na abertura do app, o último do histórico
  (isso também baixa o player JS do YouTube, que era o custo da "primeira vez").
- v0.8.5: (1) celular: tela não apaga enquanto toca (MainActivity.keepScreenOnWhilePlaying, FLAG_KEEP_SCREEN_ON).
  (2) carro: a faixa de cima que o Android Auto reserva (stable area) só tem o botão dele no canto direito;
  as abas da tela inicial (CarBrowse.setInsets) e a barra do título do player (CarPlayerPresentation.setInsets)
  agora sobem para ela e reservam à direita só "top + 8dp". Abas da tela inicial em letra 13sp.
- v0.8.6: navegador do carro também sobe a barra (CarBrowser.setInsets); aba "Buscar" removida da tela
  inicial do carro (a lupa do Android Auto faz isso); botões de aba em uma linha e com 2 dp de folga (a última
  letra sumia: "Ao vivc", "Wet"); "Ajustes" do player do carro virou só "⚙". Celular: RotationFullscreen
  (Screens.kt) entra/sai da tela cheia pelo sensor de orientação. Controles que não sumiam: celular reaplica
  o prazo de 3 s ao começar a tocar (PlayerUi.kt); carro conta o prazo a partir do início da reprodução e
  força o sumiço se a animação for interrompida.
- v0.8.7: player do carro com botões redondos de ícone (ic_back = seta de voltar, ic_settings = engrenagem
  Material) no lugar de "‹ Lista" e "⚙"; PlayerHub.audioOnly (sem faixa de vídeo, ou rádio ao abrir) mostra
  o logotipo grande e o nome no centro, no celular (PlayerUi.kt) e no carro (CarPlayerPresentation.buildArtwork);
  celular não mantém a tela acesa quando o vídeo está no carro (carActive).
- v0.8.8: aba TV do carro agora é uma aba do HubScreen (pushTv: grupos como itens com id "grp:" e canais em
  uma coluna; filtros "‹ Grupos" e uma ficha por lista), no lugar das telas nativas do Android Auto.
  Player do carro: qualidade/áudio/legendas num espaço próprio com texto encurtado (não empurram gostei e
  inscrição para fora). PlayerHub.start chama player.stop() antes de procurar o novo vídeo (o som do anterior
  continuava); "Carregando…" e "Reconectando…" não aparecem mais em texto, só o círculo (status = erros).
- v0.9.0: chat ao vivo só leitura (data/LiveChat.kt): next (WEB) -> liveChatRenderer.continuations e
  depois live_chat/get_live_chat em ciclo, respeitando timeoutMs. Celular: botão 💬 e LiveChatPanel (PlayerUi.kt);
  carro: botão ic_chat e painel à direita (CarPlayerPresentation.buildChat/updateChat). Não conferido contra o
  YouTube daqui. Enviar mensagens não foi feito (precisa de conta e, no carro, distrai).
- v0.9.1: chat do carro de cima a baixo (largura 270dp), mensagens com fundo próprio meio transparente;
  celular em tela cheia mostra FullscreenChat (PlayerUi.kt) no mesmo estilo; LiveChatPrefs.open virou StateFlow.
  Espectadores da live: PlayerHub.viewers (começa com details.views, que numa live é "assistindo agora", e é
  atualizado a cada 30 s por LiveChat.viewers, endpoint updated_metadata). Não conferido contra o YouTube.
- v0.9.2: celular: espectadores em linha própria no painel (não cabia ao lado dos inscritos) e buscados na hora
  se não vierem com o vídeo; na tela cheia, título abre a descrição e há botão 💬; controles do PlayerView recriado
  (entrar/sair da tela cheia) recebem showController() para sumirem sozinhos. Carro: chat com 215dp.
- v0.9.3: espectadores junto do título na tela cheia do celular; chat encosta à direita quando os controles
  somem e se afasta da barra de brilho quando aparecem (celular: animateDpAsState; carro: moveChat/translationX).
- v0.9.5 (revisão para a 1.0): arquivo publicado agora é AutoTV-X.Y.Z.apk, uma Release por versão marcada como
  "latest" do GitHub (README aponta para /releases/latest); a Release fixa "latest" (AutoTV-debug.apk) foi
  aposentada. Correções: Thumbs tenta de novo imagens que falharam depois de 2 min e limita o cache de ícones;
  Store grava todos os arquivos em segundo plano (writeLater); MainViewModel.task não mostra cancelamento
  como erro e conta tarefas simultâneas; lista do carro cancela downloads de imagens da lista anterior.
- v1.0.0: ícone novo (play com estrada, fundo laranja/rosa; ic_launcher_fg/bg/mono, adaptável com versão
  monocromática). Revisão completa: Store.clearHistory não lembrava os vídeos limpos (zerava antes de
  anotar); PlayerHub: nova tentativa de canal de TV em netJob (podia voltar a tocar depois de parar) e lives
  abrem no "ao vivo" (setMediaSource sem posição); MainViewModel: feedJob/followingJob evitam que uma lista
  antiga substitua a nova, importação do Takeout lida aos poucos (zip grande estourava a memória), seguir
  canal usa Store.isFollowing/setFollowing; busca em lista de TV com chave por identidade; carro: downloads
  de imagens presos ao escopo da tela, handler limpo ao fechar telas, Favoritos virou aba do HubScreen.
- v1.0.1: celular: BackHandlers (aba -> Início; busca/canal -> fecha; seção -> Em alta; lista de canais,
  Rádio e "gerenciar canais" -> fecham). Carro: menu da engrenagem refeito (abas e opções como botões em linhas,
  sem páginas, rolagem por arrasto, botão ic_close). Rolagem: car/SmoothScroll.kt distribui o arrasto do
  Android Auto pelos quadros, para arremessos antigos ao arrastar e modera/limita a velocidade do arremesso;
  usado nas listas, navegador, ajustes e descrição.
- v1.0.2: no BYD Dolphin a lista do carro subia e voltava ao arrastar (no Tiggo 5x estava certo).
  SmoothScroll agora força o arremesso na direção do arrasto recente (velocidade com sinal trocado) e ignora
  arrastos ao contrário por 180 ms depois de soltar. Não testado no carro.
- v1.0.3: causa real do "sobe e volta" no BYD Dolphin Mini (vídeo do usuário): a lista voltava ao topo.
  CarBrowse.setInsets chamava rebuild(), que refazia a grade e rolava para restoreScroll (0); a multimídia
  repete onStableAreaChanged durante o toque. Agora CarSurface ignora área repetida, setInsets só refaz as
  abas e mantém a posição, e showItems ignora a mesma lista de novo.
- v1.1.0: busca por voz no carro (car/VoiceSearchScreen.kt): botão de microfone na barra do HubScreen e na
  tela de busca. Usa SpeechRecognizer (pt-BR); áudio do microfone do carro por CarAudioRecord + EXTRA_AUDIO_SOURCE
  quando carAppApiLevel >= 5 e Android 13+, com recuo para o microfone do celular se der erro. Pede foco de áudio
  passageiro (o vídeo pausa e volta). Permissão RECORD_AUDIO pedida por carContext.requestPermissions.
  Não testado no carro.
- v1.1.1: no Dolphin Mini a lupa abria o teclado mesmo andando (no Tiggo o Android Auto trocava para voz).
  car/Motion.kt lê a velocidade pelo GPS do celular enquanto o HubScreen está aberto; HubScreen.openSearch abre
  VoiceSearchScreen se Motion.moving (>= 2,5 m/s nos últimos 15 s). Permissão de localização pedida uma vez
  por conexão, no primeiro toque na lupa.
- v1.2.0: aba Kids (data/YouTubeKids.kt): consulta o catálogo do YouTube Kids (www.youtubekids.com/youtubei/v1/
  browse, cliente WEB_KIDS 76, kidsAppInfo.contentSettings.corpusPreference = KIDS_CORPUS_PREFERENCE_<idade>),
  FEkids_home + até 6 seções FEkids*; vídeos achados por objetos com videoId+title. Idade em Prefs.kidsAge
  (PRESCHOOL/YOUNGER/TWEEN). Celular: seção Kids em Início com fichas de idade; carro: aba "kids" com filtros
  "age:*". NÃO conferido contra o YouTube daqui (rede bloqueada): se não vier nada, conferir versão do cliente.
- Publicação (pedido do usuário em 2026-11-13, vale sempre): toda versão nova deve ser publicada no main
  sem perguntar, e as antigas continuam disponíveis. O workflow cria uma Release numerada por versão
  (tag vX.Y.Z, arquivo AutoTV-X.Y.Z.apk, nunca apagada) e a marca como a mais recente do GitHub. Por isso, subir o
  versionName/versionCode em app/build.gradle.kts a cada versão. Esta sessão não pode criar Releases
  pela API; só o workflow cria.
- Regra para quem continuar: LER o código antes de escrever; nunca sobrescrever arquivos inteiros sem ler.
