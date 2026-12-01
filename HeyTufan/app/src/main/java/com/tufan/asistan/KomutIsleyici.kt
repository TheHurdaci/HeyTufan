package com.tufan.asistan

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.KeyEvent
import java.util.Locale

/** Türkçe metni sadeleştirir: küçük harf, ş->s, ı->i ... noktalama temizliği. */
object Metin {
    private val TR: Locale = Locale.forLanguageTag("tr-TR")

    fun sade(s: String): String {
        val sb = StringBuilder()
        for (c in s.lowercase(TR)) {
            sb.append(
                when (c) {
                    'ç' -> 'c'
                    'ğ' -> 'g'
                    'ı' -> 'i'
                    'ö' -> 'o'
                    'ş' -> 's'
                    'ü' -> 'u'
                    'â' -> 'a'
                    'î' -> 'i'
                    'û' -> 'u'
                    '\'', '’', '‘', '`' -> '\''
                    else -> if (c.isLetterOrDigit()) c else ' '
                }
            )
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }
}

/** Duyulan cümleyi anlayıp ilgili işi yapan sınıf. */
class KomutIsleyici(
    private val ctx: Context,
    private val konus: (String) -> Unit
) {
    private val ana = Handler(Looper.getMainLooper())
    private val audio: AudioManager = ctx.getSystemService(AudioManager::class.java)

    private val araKelimeleri = setOf("ara", "arar", "arayin", "arasana", "cagir")
    private val acKelimeleri = setOf("ac", "acar", "acin", "acsana", "calistir")

    // İsim / uygulama adı ayıklanırken atılacak dolgu kelimeleri
    private val dolgu = setOf(
        "hey", "tufan", "lutfen", "bir", "de", "da", "simdi", "hemen", "ve",
        "kisisini", "kisiyi", "kisi", "numarasini", "numarayi", "telefonla",
        "uygulamasini", "uygulamayi", "uygulama", "bana", "benim", "icin"
    )

    // Google'ın yanlış yazabileceği uygulama adları
    private val takmaAd = mapOf(
        "vatsap" to "whatsapp", "vatsapp" to "whatsapp", "watsap" to "whatsapp",
        "wp" to "whatsapp", "yutup" to "youtube", "yutub" to "youtube",
        "insta" to "instagram", "instegram" to "instagram", "feyzbuk" to "facebook",
        "spotifay" to "spotify", "telegram" to "telegram"
    )

    /** Google'dan gelen olası cümleleri sırayla dener. */
    fun isle(sonuclar: List<String>) {
        var bulunamayanKisi: String? = null
        var bulunamayanUygulama: String? = null

        for (ham in sonuclar) {
            val kelimeler = Metin.sade(ham).split(" ")
                .filter { it.isNotEmpty() && it.replace("'", "") !in setOf("hey", "tufan") }
            if (kelimeler.isEmpty()) continue
            val duz = kelimeler.map { it.replace("'", "") }

            // 1) ARAMA:  "Ahmet'i ara", "annemi ara hoparlöre ver"
            val araIdx = duz.indexOfFirst { it in araKelimeleri }
            if (araIdx >= 0) {
                val hoparlor = duz.any { it.startsWith("hoparlor") }
                val adKelimeleri = kelimeler.subList(0, araIdx).filter { k ->
                    val d = k.replace("'", "")
                    d !in dolgu && !d.startsWith("hoparlor")
                }
                if (adKelimeleri.isEmpty()) {
                    konus("Kimi arayayım?"); return
                }
                val adIfade = adKelimeleri.joinToString(" ")
                val kisi = eslestir(adaylar(adIfade), kisileriGetir()) { it.first }
                if (kisi == null) {
                    if (bulunamayanKisi == null) bulunamayanKisi = adIfade.replace("'", "")
                    continue
                }
                aramaYap(kisi.second, kisi.first, hoparlor)
                return
            }

            // 2) SES:  "sesi aç", "sesi kıs", "sesi kapat", "sesi 10 yap", "sesi sonuna kadar aç"
            if (duz.any { it.startsWith("ses") }) {
                sesAyarla(duz); return
            }

            // 3) MÜZİK:  "şarkıyı değiştir", "sonraki şarkı", "önceki şarkı", "müziği durdur"
            if (muzikKomutu(duz)) return

            // 4) UYGULAMA AÇ:  "Instagram'ı aç", "WhatsApp'ı aç"
            val acIdx = duz.indexOfFirst { it in acKelimeleri }
            if (acIdx >= 0) {
                val adKelimeleri = kelimeler.subList(0, acIdx).filter { it.replace("'", "") !in dolgu }
                if (adKelimeleri.isEmpty()) {
                    konus("Hangi uygulamayı açayım?"); return
                }
                val adIfade = adKelimeleri.joinToString(" ")
                if (uygulamaAc(adIfade)) return
                if (bulunamayanUygulama == null) bulunamayanUygulama = adIfade.replace("'", "")
                continue
            }
        }

        when {
            bulunamayanKisi != null -> konus("$bulunamayanKisi rehberde bulunamadı")
            bulunamayanUygulama != null -> konus("$bulunamayanUygulama uygulaması bulunamadı")
            else -> konus("Bunu henüz yapamıyorum")
        }
    }

    // ---------------------------------------------------------------- isim eşleştirme

    /** "ahmet'i" -> ["ahmeti", "ahmet"] ; "annemi" -> ["annemi", "annem"] */
    private fun adaylar(ifade: String): List<String> {
        val sonuc = LinkedHashSet<String>()
        val duz = ifade.replace("'", "")
        sonuc.add(duz)
        if (ifade.contains('\'')) sonuc.add(ifade.substringBeforeLast('\'').replace("'", ""))
        for (ek in listOf("yi", "yu", "ni", "nu", "i", "u")) {
            if (duz.length > ek.length + 2 && duz.endsWith(ek)) sonuc.add(duz.dropLast(ek.length))
        }
        return sonuc.toList()
    }

    private fun <T> eslestir(adaylar: List<String>, ogeler: List<T>, adAl: (T) -> String): T? {
        var enIyi: T? = null
        var enIyiPuan = 0
        for (oge in ogeler) {
            val n = Metin.sade(adAl(oge)).replace("'", "")
            if (n.isEmpty()) continue
            val parcalar = n.split(" ")
            for ((i, a) in adaylar.withIndex()) {
                if (a.isEmpty()) continue
                val puan = when {
                    n == a -> 100
                    parcalar.first() == a -> 85
                    parcalar.contains(a) -> 75
                    a.length >= 3 && n.startsWith(a) -> 60
                    a.length >= 4 && n.contains(a) -> 50
                    else -> 0
                } - i
                if (puan > enIyiPuan) {
                    enIyiPuan = puan
                    enIyi = oge
                }
            }
        }
        return if (enIyiPuan >= 45) enIyi else null
    }

    // ---------------------------------------------------------------- arama

    private fun kisileriGetir(): List<Pair<String, String>> {
        val liste = mutableListOf<Pair<String, String>>()
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            konus("Rehber izni verilmemiş")
            return liste
        }
        ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ),
            null, null, null
        )?.use { c ->
            val ai = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val ni = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (c.moveToNext()) {
                val ad = c.getString(ai) ?: continue
                val no = c.getString(ni) ?: continue
                liste.add(ad to no)
            }
        }
        return liste
    }

    @SuppressLint("MissingPermission")
    private fun aramaYap(numara: String, ad: String, hoparlor: Boolean) {
        if (ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            konus("Arama izni verilmemiş"); return
        }
        konus(if (hoparlor) "$ad hoparlörden aranıyor" else "$ad aranıyor")
        val tm = ctx.getSystemService(TelecomManager::class.java)
        val ekstra = Bundle()
        if (hoparlor) ekstra.putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, true)

        // Konuşma bitsin diye biraz bekle, sonra ara
        ana.postDelayed({
            try {
                tm.placeCall(Uri.fromParts("tel", numara, null), ekstra)
            } catch (e: Exception) {
                konus("Arama yapılamadı")
                return@postDelayed
            }
            if (hoparlor) {
                // Bazı telefonlar ekstrayı görmezden gelir, yedek olarak hoparlörü tekrar açmayı dene
                for (gecikme in listOf(2500L, 5000L)) {
                    ana.postDelayed({
                        try {
                            @Suppress("DEPRECATION")
                            audio.isSpeakerphoneOn = true
                        } catch (_: Exception) {
                        }
                    }, gecikme)
                }
            }
        }, 1500)
    }

    // ---------------------------------------------------------------- ses

    private fun sesAyarla(k: List<String>) {
        val st = AudioManager.STREAM_MUSIC
        val max = audio.getStreamMaxVolume(st)
        val sayi = k.firstNotNullOfOrNull { it.toIntOrNull() }
        when {
            sayi != null -> {
                val hedef = if (k.contains("yuzde") || sayi > max) sayi.coerceIn(0, 100) * max / 100 else sayi
                audio.setStreamVolume(st, hedef.coerceIn(0, max), AudioManager.FLAG_SHOW_UI)
            }
            k.any { it in setOf("sonuna", "tam", "maksimum", "full", "fulle") } ||
                    (k.contains("en") && k.any { it.startsWith("yuksek") }) -> {
                audio.setStreamVolume(st, max, AudioManager.FLAG_SHOW_UI)
            }
            k.any { it.startsWith("sessiz") || it == "kapat" } -> {
                audio.adjustStreamVolume(st, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            }
            k.any { it.startsWith("kis") || it.startsWith("azalt") || it.startsWith("dusur") || it.startsWith("alcalt") } -> {
                repeat(2) { i -> audio.adjustStreamVolume(st, AudioManager.ADJUST_LOWER, if (i == 1) AudioManager.FLAG_SHOW_UI else 0) }
            }
            else -> { // aç / artır / yükselt
                audio.adjustStreamVolume(st, AudioManager.ADJUST_UNMUTE, 0)
                repeat(2) { i -> audio.adjustStreamVolume(st, AudioManager.ADJUST_RAISE, if (i == 1) AudioManager.FLAG_SHOW_UI else 0) }
            }
        }
    }

    // ---------------------------------------------------------------- müzik

    private fun muzikKomutu(k: List<String>): Boolean {
        val muzikVar = k.any { it.startsWith("sark") || it.startsWith("muzi") || it.startsWith("parca") }
        val sonraki = k.any { it in setOf("sonraki", "sonrakine", "siradaki", "siradakine", "gec", "atla", "degistir", "ileri") }
        val onceki = k.any { it in setOf("onceki", "oncekine", "geri") }
        val dur = k.any { it in setOf("durdur", "duraklat", "dur", "kapat", "sustur") }
        val tekBasina = k.size <= 2 && (sonraki || onceki || "durdur" in k || "duraklat" in k || "devam" in k || "oynat" in k)
        if (!muzikVar && !tekBasina) return false

        val kod = when {
            sonraki -> KeyEvent.KEYCODE_MEDIA_NEXT
            onceki -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            dur -> KeyEvent.KEYCODE_MEDIA_PAUSE
            else -> KeyEvent.KEYCODE_MEDIA_PLAY
        }
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, kod))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, kod))
        return true
    }

    // ---------------------------------------------------------------- uygulama aç

    private fun uygulamaAc(ifade: String): Boolean {
        val pm = ctx.packageManager
        val niyet = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val uygulamalar = pm.queryIntentActivities(niyet, 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }

        val liste = adaylar(ifade).toMutableList()
        liste.toList().forEach { a -> takmaAd[a]?.let { liste.add(it) } }

        val bulunan = eslestir(liste, uygulamalar) { it.first } ?: return false
        val ac = pm.getLaunchIntentForPackage(bulunan.second) ?: return false
        ac.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        if (Settings.canDrawOverlays(ctx)) {
            konus("${bulunan.first} açılıyor")
        } else {
            konus("${bulunan.first} açılamayabilir. Diğer uygulamaların üzerinde gösterme iznini ver")
        }
        try {
            ctx.startActivity(ac)
        } catch (_: Exception) {
        }
        return true
    }
}
