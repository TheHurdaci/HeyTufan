package com.tufan.asistan

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.SpeechService
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Arka planda sürekli çalışan servis:
 *  1) Vosk ile (internetsiz) "Hey Tufan" kelimesini bekler
 *  2) Duyunca "bip" çalar ve Google ses tanıma ile komutu dinler
 *  3) Komutu KomutIsleyici'ye verir, sonra tekrar beklemeye döner
 */
class TufanService : Service() {

    companion object {
        const val ACTION_KOMUT = "com.tufan.asistan.KOMUT"
        const val ACTION_DURDUR = "com.tufan.asistan.DURDUR"
        private const val KANAL = "tufan_kanal"
        private const val BILDIRIM_ID = 7

        // Uyandırma kelimesi. Değiştirmek istersen buradaki "tufan" kelimelerini değiştir.
        private const val GRAMER = "[\"hey tufan\", \"tufan\", \"[unk]\"]"
        private const val TETIK_KELIME = "tufan"

        @Volatile
        var calisiyor = false

        @Volatile
        var sonDuyulan = "-"
    }

    private val ana = Handler(Looper.getMainLooper())
    private var model: Model? = null
    private var tanici: Recognizer? = null
    private var voskServis: SpeechService? = null
    private var googleTanici: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsHazir = false
    private var modelHazir = false
    private var komutModu = false
    private var onPlanda = false
    private var odakIstegi: AudioFocusRequest? = null

    @Volatile
    private var kapandi = false
    private lateinit var audio: AudioManager
    private lateinit var isleyici: KomutIsleyici

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        calisiyor = true
        audio = getSystemService(AudioManager::class.java)
        isleyici = KomutIsleyici(this) { konus(it) }
        kanalOlustur()
        tts = TextToSpeech(this) { durum ->
            if (durum == TextToSpeech.SUCCESS) {
                tts?.language = Locale.forLanguageTag("tr-TR")
                ttsHazir = true
            }
        }
        modeliYukle()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DURDUR) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!onPlanaGec()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_KOMUT) uyandi()
        return START_STICKY
    }

    // ---------------------------------------------------------------- bildirim

    private fun onPlanaGec(): Boolean {
        if (onPlanda) return true
        return try {
            val b = bildirim("Hazırlanıyor...")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(BILDIRIM_ID, b, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(BILDIRIM_ID, b)
            }
            onPlanda = true
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun kanalOlustur() {
        val k = NotificationChannel(KANAL, "Hey Tufan", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(k)
    }

    private fun bildirim(metin: String): Notification {
        val acPi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val komutPi = PendingIntent.getService(
            this, 1, Intent(this, TufanService::class.java).setAction(ACTION_KOMUT), PendingIntent.FLAG_IMMUTABLE
        )
        val durPi = PendingIntent.getService(
            this, 2, Intent(this, TufanService::class.java).setAction(ACTION_DURDUR), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, KANAL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Hey Tufan")
            .setContentText(metin)
            .setOngoing(true)
            .setContentIntent(acPi)
            .addAction(Notification.Action.Builder(null as Icon?, "Komut ver", komutPi).build())
            .addAction(Notification.Action.Builder(null as Icon?, "Durdur", durPi).build())
            .build()
    }

    private fun durumYaz(metin: String) {
        if (!onPlanda || kapandi) return
        getSystemService(NotificationManager::class.java).notify(BILDIRIM_ID, bildirim(metin))
    }

    // ---------------------------------------------------------------- Vosk modeli

    private fun modeliYukle() {
        Thread {
            try {
                if (assets.list("model-tr")?.contains("am") != true &&
                    assets.list("model-tr")?.any { it.startsWith("vosk") } != true
                ) {
                    ana.post { durumYaz("Ses modeli yok! app/src/main/assets/model-tr klasörünü kontrol et.") }
                    return@Thread
                }
                val hedef = File(filesDir, "model-tr")
                val isaret = File(filesDir, "model-tr.hazir")
                if (!isaret.exists()) {
                    ana.post { durumYaz("Ses modeli hazırlanıyor (ilk açılışta 10-30 sn)...") }
                    hedef.deleteRecursively()
                    assetKopyala("model-tr", hedef)
                    isaret.createNewFile()
                }
                val klasor = modelKlasoruBul(hedef)
                if (klasor == null) {
                    isaret.delete()
                    ana.post { durumYaz("Ses modeli bozuk. model-tr klasörünü kontrol et.") }
                    return@Thread
                }
                val m = Model(klasor.absolutePath)
                val r = Recognizer(m, 16000f, GRAMER)
                ana.post {
                    if (kapandi) {
                        r.close(); m.close()
                    } else {
                        model = m
                        tanici = r
                        modelHazir = true
                        uyandirmaDinle()
                    }
                }
            } catch (e: Exception) {
                ana.post { durumYaz("Model yüklenemedi: ${e.message}") }
            }
        }.start()
    }

    private fun assetKopyala(yol: String, hedef: File) {
        val liste = assets.list(yol) ?: emptyArray()
        if (liste.isEmpty()) {
            hedef.parentFile?.mkdirs()
            assets.open(yol).use { giris -> FileOutputStream(hedef).use { giris.copyTo(it) } }
        } else {
            hedef.mkdirs()
            for (ad in liste) assetKopyala("$yol/$ad", File(hedef, ad))
        }
    }

    /** Model doğrudan model-tr içinde de olabilir, model-tr/vosk-model-.../ içinde de. */
    private fun modelKlasoruBul(kok: File): File? {
        if (File(kok, "am").isDirectory) return kok
        kok.listFiles()?.filter { it.isDirectory }?.forEach { alt ->
            if (File(alt, "am").isDirectory) return alt
        }
        return null
    }

    // ---------------------------------------------------------------- 1) "Hey Tufan" bekleme

    private val voskDinleyici = object : org.vosk.android.RecognitionListener {
        override fun onPartialResult(hypothesis: String?) {
            if (jsonMetin(hypothesis, "partial").contains("hey $TETIK_KELIME")) uyandi()
        }

        override fun onResult(hypothesis: String?) {
            if (jsonMetin(hypothesis, "text").contains(TETIK_KELIME)) uyandi()
        }

        override fun onFinalResult(hypothesis: String?) {}

        override fun onError(exception: Exception?) {
            voskDurdur()
            ana.postDelayed({ uyandirmaDinle() }, 2000)
        }

        override fun onTimeout() {}
    }

    private fun jsonMetin(json: String?, anahtar: String): String =
        try {
            JSONObject(json ?: "{}").optString(anahtar, "")
        } catch (_: Exception) {
            ""
        }

    private fun uyandirmaDinle() {
        if (!modelHazir || komutModu || kapandi) return
        try {
            voskDurdur()
            tanici?.reset()
            voskServis = SpeechService(tanici, 16000f).also { it.startListening(voskDinleyici) }
            durumYaz("\"Hey Tufan\" demeni bekliyorum")
        } catch (e: Exception) {
            durumYaz("Mikrofon açılamadı, tekrar deneniyor...")
            ana.postDelayed({ uyandirmaDinle() }, 3000)
        }
    }

    private fun voskDurdur() {
        try {
            voskServis?.stop()
        } catch (_: Exception) {
        }
        try {
            voskServis?.shutdown()
        } catch (_: Exception) {
        }
        voskServis = null
    }

    // ---------------------------------------------------------------- 2) Komutu dinleme

    private fun uyandi() {
        if (komutModu || kapandi) return
        komutModu = true
        voskDurdur()
        bip()
        durumYaz("Dinliyorum...")
        ana.postDelayed({ googleDinle() }, 300)
    }

    private fun bip() {
        try {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 90)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
            ana.postDelayed({ tg.release() }, 500)
        } catch (_: Exception) {
        }
    }

    private fun googleDinle() {
        if (kapandi) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            konus("Bu telefonda Google ses tanıma bulunamadı")
            komutBitti()
            return
        }
        odakAl() // çalan müziği kısa süre durdurur, sesimiz net duyulsun
        var bitti = false
        val sr = SpeechRecognizer.createSpeechRecognizer(this)
        googleTanici = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                if (bitti) return
                bitti = true
                val liste = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: arrayListOf<String>()
                googleKapat()
                odakBirak()
                if (liste.isEmpty()) {
                    konus("Anlayamadım")
                } else {
                    sonDuyulan = liste[0]
                    durumYaz("Duydum: ${liste[0]}")
                    // müzik geri gelsin diye biraz bekleyip komutu uygula
                    ana.postDelayed({
                        try {
                            isleyici.isle(liste)
                        } catch (e: Exception) {
                            konus("Bir hata oldu")
                        }
                    }, 400)
                }
                komutBitti()
            }

            override fun onError(error: Int) {
                if (bitti) return
                bitti = true
                googleKapat()
                odakBirak()
                if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    konus("Anlayamadım")
                } else {
                    konus("Ses tanıma hatası $error")
                }
                komutBitti()
            }

            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val niyet = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
        try {
            sr.startListening(niyet)
        } catch (e: Exception) {
            bitti = true
            googleKapat()
            odakBirak()
            konus("Ses tanıma başlatılamadı")
            komutBitti()
        }
    }

    private fun googleKapat() {
        val sr = googleTanici ?: return
        googleTanici = null
        ana.post {
            try {
                sr.destroy()
            } catch (_: Exception) {
            }
        }
    }

    private fun komutBitti() {
        komutModu = false
        ana.postDelayed({ uyandirmaDinle() }, 1500)
    }

    // ---------------------------------------------------------------- ses odağı ve konuşma

    private fun odakAl() {
        val istek = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .build()
        odakIstegi = istek
        try {
            audio.requestAudioFocus(istek)
        } catch (_: Exception) {
        }
    }

    private fun odakBirak() {
        odakIstegi?.let {
            try {
                audio.abandonAudioFocusRequest(it)
            } catch (_: Exception) {
            }
        }
        odakIstegi = null
    }

    private fun konus(s: String) {
        durumYaz(s)
        if (ttsHazir) tts?.speak(s, TextToSpeech.QUEUE_FLUSH, null, "tufan")
    }

    override fun onDestroy() {
        kapandi = true
        calisiyor = false
        ana.removeCallbacksAndMessages(null)
        voskDurdur()
        try {
            googleTanici?.destroy()
        } catch (_: Exception) {
        }
        googleTanici = null
        odakBirak()
        tts?.shutdown()
        try {
            tanici?.close()
            model?.close()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}
