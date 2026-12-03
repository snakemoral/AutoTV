package com.autotv.player.car

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat

/**
 * Sabe se o carro está andando pelo GPS do celular (como o Google Maps faz).
 *
 * Algumas multimídias (visto num BYD Dolphin Mini) não avisam o Android Auto que o carro está em movimento;
 * aí a busca da lupa abre o teclado mesmo andando, e o microfone desse teclado não funciona. Com isto, a
 * lupa abre a busca por voz do próprio app quando o celular percebe que o carro está andando.
 */
object Motion {
    /** Acima disso (≈ 9 km/h) conta como andando. */
    private const val MOVING_SPEED = 2.5f
    /** Uma leitura de velocidade vale por este tempo. */
    private const val VALID_MS = 15_000L

    @Volatile private var speed = 0f
    @Volatile private var speedAt = 0L
    private var lm: LocationManager? = null
    private var users = 0

    private val listener = LocationListener { loc: Location ->
        if (loc.hasSpeed()) {
            speed = loc.speed
            speedAt = SystemClock.elapsedRealtime()
        }
    }

    fun hasPermission(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** true se o celular viu o carro andando há pouco tempo. */
    val moving: Boolean
        get() = speed >= MOVING_SPEED && SystemClock.elapsedRealtime() - speedAt < VALID_MS

    /** Começa a acompanhar (enquanto a tela inicial do carro está aberta). */
    @SuppressLint("MissingPermission")
    fun start(ctx: Context) {
        users++
        if (lm != null || !hasPermission(ctx)) return
        val m = ctx.applicationContext.getSystemService(LocationManager::class.java) ?: return
        runCatching {
            m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2_000L, 0f, listener, Looper.getMainLooper())
            lm = m
        }
    }

    fun stop() {
        users = (users - 1).coerceAtLeast(0)
        if (users > 0) return
        lm?.let { runCatching { it.removeUpdates(listener) } }
        lm = null
    }
}
