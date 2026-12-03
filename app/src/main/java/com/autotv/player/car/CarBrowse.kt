package com.autotv.player.car

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.autotv.player.R
import com.autotv.player.data.Item
import com.autotv.player.data.Prefs
import com.autotv.player.data.Thumbs
import com.autotv.player.data.YouTube
import com.autotv.player.data.formatDuration
import com.autotv.player.player.PlayerHub
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Abre a lista "Categorias" do YouTube. */
fun Screen.openCategories() {
    screenManager.push(PagedScreen(carContext, "Categorias") {
        YouTube.CATEGORIES.map { cat ->
            Entry(cat.title) { s ->
                s.screenManager.push(videoList(s.carContext, cat.title) {
                    withContext(Dispatchers.IO) { YouTube.loadCategory(cat) }
                })
            }
        }
    })
}

/** Tela de lista de vídeos: cartões grandes desenhados pelo app (modo avançado) ou grade do Android Auto. */
fun videoList(ctx: CarContext, title: String, loader: suspend () -> List<Item>): Screen =
    if (Prefs.carAdvancedUi) VideoBrowseScreen(ctx, title, loader) else VideoGridScreen(ctx, title, loader)

/**
 * Lista de vídeos no estilo do YouTube: miniaturas grandes, título pequeno em até duas linhas.
 * O Android Auto só fornece a superfície; quem desenha é [CarBrowsePresentation].
 */
class VideoBrowseScreen(
    ctx: CarContext,
    private val screenTitle: String,
    private val loader: suspend () -> List<Item>
) : Screen(ctx) {

    private var items: List<Item>? = null
    private var error: String? = null

    private val client = PresentationClient(carContext) { c, display ->
        CarBrowsePresentation(
            c, display, screenTitle,
            onBack = { screenManager.pop() },
            onSearch = { screenManager.push(YouTubeSearchScreen(carContext)) },
            onCategories = { openCategories() },
            onNowPlaying = { screenManager.push(PlayerScreen(carContext)) },
            onPick = { list, index -> playAndOpen(list, index) }
        ).also { push(it) }
    }

    private fun push(ui: CarBrowsePresentation) {
        val e = error
        val list = items
        when {
            e != null -> ui.showMessage("Não foi possível carregar: $e")
            list == null -> ui.showMessage("Carregando…")
            list.isEmpty() -> ui.showMessage("Nenhum vídeo encontrado")
            else -> ui.showItems(list)
        }
    }

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { CarSurface.setClient(client) }
            override fun onStop(owner: LifecycleOwner) { CarSurface.clearClient(client) }
        })
        lifecycleScope.launch {
            try {
                items = loader()
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
            (client.ui as? CarBrowsePresentation)?.let { push(it) }
        }
    }

    override fun onGetTemplate(): Template {
        val search = Action.Builder()
            .setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_search)).setTint(CarColor.DEFAULT).build())
            .setOnClickListener { screenManager.push(YouTubeSearchScreen(carContext)) }
            .build()
        return NavigationTemplate.Builder()
            .setActionStrip(ActionStrip.Builder().addAction(search).build())
            .setBackgroundColor(CarColor.createCustom(Color.BLACK, Color.BLACK))
            .build()
    }
}

/** Itens com este começo no id são pastas (grupos de canais da TV), não vídeos. */
const val GROUP_PREFIX = "grp:"

/** A interface da lista de vídeos, desenhada numa tela virtual. */
class CarBrowsePresentation(
    ctx: Context,
    display: Display,
    private val title: String,
    private val onBack: () -> Unit,
    private val onSearch: () -> Unit,
    private val onCategories: () -> Unit,
    private val onNowPlaying: () -> Unit,
    private val onPick: (List<Item>, Int) -> Unit,
    /** Modo "tela inicial": no lugar da barra de título, mostra as abas e os filtros ([setChips]). */
    private val hub: Boolean = false,
    private val onTab: (String) -> Unit = {},
    private val onFilter: (String) -> Unit = {},
    private val initialScroll: Int = 0,
    private val onScrollSaved: (Int) -> Unit = {}
) : Presentation(ctx, display), SurfaceUi {

    /** Um botão de aba ou de filtro. */
    class Chip(val id: String, val label: String, val selected: Boolean = false)

    private var tabs: List<Chip> = emptyList()
    private var filters: List<Chip> = emptyList()
    private var chipBox: LinearLayout? = null
    private var titleBar: LinearLayout? = null
    /** Largura reservada no alto à direita para o botão do Android Auto (a lupa). */
    private var stripReserve = 0
    private var filterBox: LinearLayout? = null
    private var restoreScroll = initialScroll

    fun setChips(tabs: List<Chip>, filters: List<Chip>) {
        this.tabs = tabs
        this.filters = filters
        renderChips()
    }

    private fun chipView(c: Chip, onClick: (String) -> Unit) = TextView(context).apply {
        text = c.label
        setTextColor(if (c.selected) Color.BLACK else Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        // Uma linha só: com letra pequena, o texto às vezes quebrava e a última letra sumia ("Ao vivc").
        isSingleLine = true
        gravity = Gravity.CENTER
        setPadding(dp(11), dp(6), dp(11), dp(6))
        background = rounded(if (c.selected) Color.WHITE else 0x33FFFFFF, dp(16))
        setOnClickListener { onClick(c.id) }
    }

    /** Distribui os botões em linhas, quebrando quando não cabem na largura. */
    private fun renderChips() {
        val tabBox = chipBox ?: return
        val filterBox = filterBox ?: return
        tabBox.removeAllViews()
        filterBox.removeAllViews()
        val full = root.width - content.paddingLeft - content.paddingRight
        if (full <= 0) return
        val gap = dp(6)
        fun flow(box: LinearLayout, width: Int, chips: List<Chip>, onClick: (String) -> Unit) {
            var row: LinearLayout? = null
            var used = 0
            for (c in chips) {
                val v = chipView(c, onClick)
                v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
                // Folga de 2 dp: o arredondamento da medida não pode cortar a última letra.
                val w = v.measuredWidth + dp(2)
                val current = row
                if (current == null || used + gap + w > width) {
                    val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    box.addView(r, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
                    r.addView(v, LinearLayout.LayoutParams(w, -2))
                    row = r
                    used = w
                } else {
                    current.addView(v, LinearLayout.LayoutParams(w, -2).apply { leftMargin = gap })
                    used += gap + w
                }
            }
        }
        flow(tabBox, full - stripReserve, tabs, onTab)
        flow(filterBox, full - filterBox.paddingRight, filters, onFilter)
    }

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val gate = Semaphore(6)
    /** Imagens sendo baixadas para a lista atual: canceladas quando a lista é trocada (antes, ao passar rápido
     *  pelas abas, as imagens das listas antigas continuavam baixando e atrasavam as da lista nova). */
    // Filho do escopo da tela: ao fechar a tela, os downloads de imagens também param.
    private var images = kotlinx.coroutines.SupervisorJob(scope.coroutineContext[kotlinx.coroutines.Job])

    private fun clearGrid() {
        images.cancel()
        images = kotlinx.coroutines.SupervisorJob(scope.coroutineContext[kotlinx.coroutines.Job])
        grid.removeAllViews()
    }
    private val density get() = context.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).roundToInt()

    private lateinit var root: FrameLayout
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var grid: LinearLayout
    private lateinit var message: TextView
    private lateinit var nowPlayingPill: TextView

    private var pendingItems: List<Item>? = null
    private var compact = false
    private var pendingMessage: String? = "Carregando…"
    private var builtFor = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.setBackgroundDrawable(ColorDrawable(BG))
        buildViews()
        setContentView(root)
        root.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) rebuild()
        }
        render()
    }

    override fun onStart() {
        super.onStart()
        scope.launch {
            PlayerHub.nowPlaying.collect {
                nowPlayingPill.visibility = if (it == null) View.GONE else View.VISIBLE
            }
        }
    }

    override fun open() = show()

    override fun release() {
        if (::scroll.isInitialized) onScrollSaved(scroll.scrollY)
        scope.cancel()
        handler.removeCallbacksAndMessages(null)
        smooth.cancel()
        try { dismiss() } catch (_: Exception) { }
    }

    private var lastInsets: List<Int>? = null

    override fun setInsets(left: Int, top: Int, right: Int, bottom: Int) {
        if (!::content.isInitialized) return
        // Mesmas margens de antes: nada a refazer (refazer a lista a fazia voltar ao topo).
        val now = listOf(left, top, right, bottom)
        if (now == lastInsets) return
        lastInsets = now
        // O Android Auto reserva a faixa de cima inteira por causa do botão dele (a lupa), que fica só no
        // canto direito. As abas sobem para essa faixa e só deixam livre o espaço do botão.
        // Na tela inicial são dois botões do Android Auto (microfone e lupa); nas outras listas, um.
        stripReserve = if (top > 0) (if (hub) top * 2 + dp(10) else top + dp(4)) else 0
        content.setPadding(left + dp(10), dp(8), right + dp(10), bottom)
        chipBox?.setPadding(0, 0, stripReserve, 0)
        titleBar?.setPadding(0, 0, stripReserve, 0)
        // As abas sempre se refazem (a largura livre mudou). A lista só se refaz se a largura dela mudar,
        // e continua na posição em que estava.
        renderChips()
        if (::scroll.isInitialized && restoreScroll == 0) restoreScroll = scroll.scrollY
        render()
    }

    override fun dispatchTap(x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        dispatchTouchEvent(down)
        down.recycle()
        handler.postDelayed({
            val up = MotionEvent.obtain(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0)
                .apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            dispatchTouchEvent(up)
            up.recycle()
        }, 50)
    }

    private val smooth = SmoothScroll(
        target = { if (::scroll.isInitialized) scroll else null },
        fling = { v, speed -> (v as ScrollView).fling(speed) },
        stop = { v -> (v as ScrollView).fling(0) }
    )

    override fun onScroll(distanceX: Float, distanceY: Float) = smooth.drag(distanceY)

    override fun onFling(velocityX: Float, velocityY: Float) = smooth.release(velocityY)

    fun showMessage(text: String) {
        pendingItems = null
        pendingMessage = text
        render()
    }

    /**
     * Mostra a lista. [compact] = uma coluna só, com ícone pequeno e o nome ao lado (como no celular):
     * usado nas rádios, que têm logotipo em vez de miniatura de vídeo.
     */
    fun showItems(items: List<Item>, compact: Boolean = false) {
        val list = items.take(if (compact) MAX_COMPACT_ITEMS else MAX_ITEMS)
        // A mesma lista de novo (por exemplo, quando muda o que está tocando): fica como está, na mesma
        // posição, sem baixar as imagens outra vez.
        if (list == pendingItems && compact == this.compact && pendingMessage == null && builtFor > 0) return
        this.compact = compact
        pendingItems = list
        pendingMessage = null
        builtFor = -1
        render()
    }

    // ------------------------------------------------------------------ construção

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius.toFloat()
    }

    private fun pill(text: String, onClick: () -> Unit) = TextView(context).apply {
        this.text = text
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(9), dp(16), dp(9))
        background = rounded(0x33FFFFFF, dp(22))
        setOnClickListener { onClick() }
    }

    private fun buildViews() {
        root = FrameLayout(context).apply { setBackgroundColor(BG) }
        content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        root.addView(content, FrameLayout.LayoutParams(-1, -1))

        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            if (hub) visibility = View.GONE
        }
        if (hub) {
            chipBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            content.addView(chipBox, LinearLayout.LayoutParams(-1, -2))
        }
        bar.addView(pill("‹  Voltar") { onBack() })
        bar.addView(TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(14), 0, dp(10), 0) })
        nowPlayingPill = pill("▶  Tocando") { onNowPlaying() }.apply { visibility = View.GONE }
        val gap = LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) }
        bar.addView(nowPlayingPill, gap)
        bar.addView(pill("Categorias") { onCategories() }, LinearLayout.LayoutParams(gap))
        bar.addView(pill("Buscar") { onSearch() }, LinearLayout.LayoutParams(gap))
        content.addView(bar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        titleBar = bar

        val body = FrameLayout(context)
        scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        grid = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, dp(64), dp(16))
        }
        // Os filtros ficam no topo da área que rola, para não tirar espaço fixo da tela.
        val scrollContent = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        filterBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, dp(64), dp(4))
        }
        scrollContent.addView(filterBox, LinearLayout.LayoutParams(-1, -2))
        scrollContent.addView(grid, LinearLayout.LayoutParams(-1, -2))
        scroll.addView(scrollContent, FrameLayout.LayoutParams(-1, -2))
        body.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        message = TextView(context).apply {
            setTextColor(0xCCFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        body.addView(message, FrameLayout.LayoutParams(-1, -1))

        // Setas para rolar a lista (além de arrastar o dedo).
        val arrows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        fun arrow(text: String, dir: Int) = TextView(context).apply {
            this.text = text
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x99202024.toInt()) }
            setOnClickListener { scroll.smoothScrollBy(0, (scroll.height * 0.8f).roundToInt() * dir) }
        }
        arrows.addView(arrow("▲", -1), LinearLayout.LayoutParams(dp(52), dp(52)).apply { bottomMargin = dp(14) })
        arrows.addView(arrow("▼", +1), LinearLayout.LayoutParams(dp(52), dp(52)))
        body.addView(arrows, FrameLayout.LayoutParams(dp(56), -2, Gravity.END or Gravity.CENTER_VERTICAL))

        content.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun rebuild() {
        builtFor = -1
        renderChips()
        render()
    }

    private fun render() {
        if (!::grid.isInitialized) return
        val msg = pendingMessage
        val items = pendingItems
        if (msg != null || items == null) {
            message.text = msg.orEmpty()
            message.visibility = View.VISIBLE
            if (hub) {
                // Na tela inicial os filtros (e o "Atualizar") continuam visíveis mesmo sem lista.
                clearGrid()
                builtFor = -1
                scroll.visibility = View.VISIBLE
            } else scroll.visibility = View.GONE
            return
        }
        message.visibility = View.GONE
        scroll.visibility = View.VISIBLE

        val gridWidth = root.width - content.paddingLeft - content.paddingRight - grid.paddingRight
        if (gridWidth <= 0) { root.post { render() }; return }
        if (builtFor == gridWidth) return
        builtFor = gridWidth

        if (compact) {
            clearGrid()
            for (i in items.indices) {
                grid.addView(compactRow(items, i, items[i]), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
            }
            val y = restoreScroll
            restoreScroll = 0
            scroll.post { scroll.scrollTo(0, y) }
            return
        }

        val cols = (gridWidth / dp(230)).coerceIn(2, 5)
        val gapPx = dp(10)
        val cardW = (gridWidth - gapPx * (cols - 1)) / cols
        val thumbH = cardW * 9 / 16

        clearGrid()
        for (start in items.indices step cols) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in start until minOf(start + cols, items.size)) {
                row.addView(card(items, i, items[i], thumbH), LinearLayout.LayoutParams(cardW, -2).apply {
                    if (i != start) leftMargin = gapPx
                })
            }
            grid.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        }
        // Ao voltar do player, retoma a lista onde estava.
        val y = restoreScroll
        restoreScroll = 0
        scroll.post { scroll.scrollTo(0, y) }
    }

    /** Linha da lista de uma coluna: ícone pequeno, nome e a linha de detalhe. */
    private fun compactRow(all: List<Item>, index: Int, item: Item): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(0xFF1C1C20.toInt(), dp(12))
            setPadding(dp(10), dp(8), dp(14), dp(8))
            setOnClickListener { onPick(all, index) }
        }
        val icon = FrameLayout(context).apply {
            background = rounded(0xFF2E2E34.toInt(), dp(10))
            clipToOutline = true
        }
        // Enquanto o logotipo não chega (ou se a rádio não tem um), fica a nota musical.
        icon.addView(TextView(context).apply {
            text = when {
                item.id.startsWith(GROUP_PREFIX) -> "☰"
                item.group?.startsWith("Rádio") == true -> "♪"
                else -> "▶"
            }
            setTextColor(0xFF9A9AA2.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(-1, -1))
        val image = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        icon.addView(image, FrameLayout.LayoutParams(-1, -1))
        row.addView(icon, LinearLayout.LayoutParams(dp(52), dp(52)))

        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(context).apply {
            text = item.title
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        item.group?.takeIf { it.isNotBlank() }?.let { detail ->
            texts.addView(TextView(context).apply {
                text = detail
                setTextColor(0xFFAAAAAA.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        }
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(14) })

        val url = item.thumb?.takeIf { it.isNotBlank() }
        if (url != null) {
            fun show(bmp: android.graphics.Bitmap) {
                image.setBackgroundColor(0xFF2E2E34.toInt()) // cobre a nota musical
                image.setImageBitmap(bmp)
            }
            val ready = Thumbs.cached(url)
            if (ready != null) show(ready)
            else scope.launch(images) {
                val bmp = gate.withPermit { withContext(Dispatchers.IO) { Thumbs.load(url, 160) } }
                if (bmp != null) show(bmp)
            }
        }
        return row
    }

    private fun card(all: List<Item>, index: Int, item: Item, thumbH: Int): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setOnClickListener { onPick(all, index) }
        }
        val frame = FrameLayout(context).apply {
            background = rounded(0xFF26262A.toInt(), dp(10))
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(10).toFloat())
                }
            }
        }
        val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        frame.addView(image, FrameLayout.LayoutParams(-1, -1))

        val badge = when {
            item.isLive -> "AO VIVO"
            item.durationSec > 0 -> formatDuration(item.durationSec)
            else -> null
        }
        if (badge != null) {
            frame.addView(TextView(context).apply {
                text = badge
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(6), dp(2), dp(6), dp(2))
                background = rounded(if (item.isLive) 0xFFCC0000.toInt() else 0xCC000000.toInt(), dp(5))
            }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(6), dp(6)) })
        }
        card.addView(frame, LinearLayout.LayoutParams(-1, thumbH))

        card.addView(TextView(context).apply {
            text = item.title
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        item.group?.takeIf { it.isNotBlank() }?.let { channel ->
            card.addView(TextView(context).apply {
                text = channel
                setTextColor(0xFFAAAAAA.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        }

        val url = item.thumb
        if (url != null) {
            val ready = Thumbs.cached(url)
            if (ready != null) image.setImageBitmap(ready)
            else scope.launch(images) {
                val bmp = gate.withPermit { withContext(Dispatchers.IO) { Thumbs.load(url, 480) } }
                if (bmp != null) image.setImageBitmap(bmp)
            }
        }
        return card
    }

    private companion object {
        const val BG = 0xFF0F0F0F.toInt()
        const val MAX_ITEMS = 60
        /** As linhas da lista de uma coluna são leves: cabe a lista inteira de rádios. */
        const val MAX_COMPACT_ITEMS = 400
    }
}
