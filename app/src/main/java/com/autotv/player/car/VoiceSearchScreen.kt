package com.autotv.player.car

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.media.CarAudioRecord
import androidx.car.app.model.Action
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.car.app.versioning.CarAppApiLevels
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.autotv.player.R
import com.autotv.player.data.Prefs
import com.autotv.player.data.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Busca por voz no carro. Com o carro andando o Android Auto trava o teclado, e o microfone dele (o do
 * Assistente) não entrega o que foi dito para o app. Aqui o próprio app escuta: pelo microfone do carro
 * quando a multimídia permite (Android Auto recente e Android 13+), senão pelo microfone do celular, e
 * transforma a fala em texto com o reconhecimento de voz do Android. Depois mostra os resultados da busca.
 */
class VoiceSearchScreen(ctx: CarContext) : Screen(ctx) {
    private var state = "Toque em Falar se não começar sozinho"
    private var heard = ""
    private var listening = false
    private var recognizer: SpeechRecognizer? = null
    private var carRecord: CarAudioRecord? = null
    @Volatile private var feeding = false
    private var usedCarMic = false
    private var gotSpeech = false
    private var focus: AudioFocusRequest? = null
    private val main = Handler(Looper.getMainLooper())
    private var lastRefresh = 0L
    private val audio get() = carContext.getSystemService(AudioManager::class.java)

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { main.post { start() } }
            override fun onStop(owner: LifecycleOwner) { stop() }
        })
    }

    private fun refresh(force: Boolean = false) {
        // Poucas atualizações de tela: o Android Auto limita quantas vezes um app pode redesenhar.
        val now = android.os.SystemClock.uptimeMillis()
        if (!force && now - lastRefresh < 700) return
        lastRefresh = now
        invalidate()
    }

    private fun start() {
        if (listening) return
        if (ContextCompat.checkSelfPermission(carContext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            state = "Permita o uso do microfone no celular"
            refresh(true)
            carContext.requestPermissions(listOf(Manifest.permission.RECORD_AUDIO)) { granted, _ ->
                if (Manifest.permission.RECORD_AUDIO in granted) main.post { start() }
                else { state = "Sem permissão do microfone. Ative no celular: AutoTV > Permissões > Microfone."; refresh(true) }
            }
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(carContext)) {
            state = "Este celular não tem reconhecimento de voz disponível (app Google desativado?)"
            refresh(true)
            return
        }
        // O vídeo pausa enquanto escuta e volta sozinho ao terminar (foco de áudio passageiro).
        requestFocus()
        val canUseCarMic = carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_5 && Build.VERSION.SDK_INT >= 33
        listen(useCarMic = canUseCarMic)
    }

    private fun listen(useCarMic: Boolean) {
        stopRecognizer()
        listening = true
        gotSpeech = false
        usedCarMic = useCarMic
        heard = ""
        state = "Fale o que quer buscar…"
        refresh(true)

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        if (useCarMic && Build.VERSION.SDK_INT >= 33) {
            val source = openCarMic()
            if (source == null) { listen(useCarMic = false); return }
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, source)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, CarAudioRecord.AUDIO_CONTENT_SAMPLING_RATE)
        }
        val r = SpeechRecognizer.createSpeechRecognizer(carContext)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() { gotSpeech = true }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { stopCarMic() }
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onPartialResults(partial: Bundle?) {
                val t = partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (t.isNotBlank()) { heard = t; gotSpeech = true; refresh() }
            }
            override fun onResults(results: Bundle?) {
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                finish(t.ifBlank { heard.trim() })
            }
            override fun onError(error: Int) {
                // O microfone do carro não funcionou neste aparelho: tenta pelo do celular.
                if (usedCarMic && !gotSpeech && error in setOf(
                        SpeechRecognizer.ERROR_AUDIO, SpeechRecognizer.ERROR_CLIENT,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT, SpeechRecognizer.ERROR_NO_MATCH, 13 /* não suportado */)
                ) { main.post { listen(useCarMic = false) }; return }
                if (heard.isNotBlank()) { finish(heard.trim()); return }
                listening = false
                stopCarMic()
                abandonFocus()
                state = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Não entendi. Toque em Falar e tente de novo."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Sem internet para reconhecer a voz."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Sem permissão do microfone. Ative no celular."
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "O reconhecimento de voz está ocupado. Tente de novo."
                    else -> "Não foi possível ouvir (erro $error). Tente de novo."
                }
                refresh(true)
            }
        })
        r.startListening(intent)
    }

    /** Liga o microfone do carro e manda o som, por um "cano", para o reconhecimento de voz. */
    private fun openCarMic(): ParcelFileDescriptor? = runCatching {
        val record = CarAudioRecord.create(carContext)
        val pipe = ParcelFileDescriptor.createPipe()
        record.startRecording()
        carRecord = record
        feeding = true
        Thread {
            val buf = ByteArray(CarAudioRecord.AUDIO_CONTENT_BUFFER_SIZE)
            ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { out ->
                runCatching {
                    while (feeding) {
                        val n = record.read(buf, 0, buf.size)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
        }.apply { isDaemon = true; name = "car-mic" }.start()
        pipe[0]
    }.getOrNull()

    private fun stopCarMic() {
        feeding = false
        carRecord?.let { runCatching { it.stopRecording() } }
        carRecord = null
    }

    private fun stopRecognizer() {
        recognizer?.let { runCatching { it.cancel(); it.destroy() } }
        recognizer = null
    }

    private fun finish(text: String) {
        listening = false
        stopCarMic()
        abandonFocus()
        if (text.isBlank()) { state = "Não entendi. Toque em Falar e tente de novo."; refresh(true); return }
        main.post {
            stopRecognizer()
            val sm = screenManager
            sm.pop()
            if (Prefs.carAdvancedUi) sm.push(videoList(carContext, "Busca: $text") { withContext(Dispatchers.IO) { YouTube.search(text) } })
            else sm.push(YouTubeSearchScreen(carContext, initialQuery = text))
        }
    }

    private fun stop() {
        listening = false
        stopCarMic()
        stopRecognizer()
        abandonFocus()
    }

    private fun requestFocus() {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .build()
        focus = req
        runCatching { audio.requestAudioFocus(req) }
    }

    private fun abandonFocus() {
        focus?.let { runCatching { audio.abandonAudioFocusRequest(it) } }
        focus = null
    }

    override fun onGetTemplate(): Template {
        val talk = Action.Builder()
            .setTitle(if (listening) "Ouvindo…" else "Falar")
            .setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_mic)).build())
            .setOnClickListener { if (!listening) start() }
            .build()
        val cancel = Action.Builder().setTitle("Cancelar").setOnClickListener { stop(); screenManager.pop() }.build()
        val msg = if (heard.isNotBlank()) "\"$heard\"" else state
        return MessageTemplate.Builder(msg)
            .setTitle("Buscar por voz")
            .setHeaderAction(Action.BACK)
            .setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_mic))
                .setTint(if (listening) CarColor.RED else CarColor.DEFAULT).build())
            .addAction(talk)
            .addAction(cancel)
            .build()
    }

    companion object {
        /** Botão de microfone para as barras de ação do carro. */
        fun action(ctx: CarContext, open: () -> Unit): Action = Action.Builder()
            .setIcon(CarIcon.Builder(IconCompat.createWithResource(ctx, R.drawable.ic_mic)).setTint(CarColor.DEFAULT).build())
            .setOnClickListener { open() }
            .build()

        fun toastNoMic(ctx: CarContext) =
            CarToast.makeText(ctx, "Microfone indisponível", CarToast.LENGTH_SHORT).show()
    }
}
