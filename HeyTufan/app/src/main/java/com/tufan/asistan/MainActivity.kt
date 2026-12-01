package com.tufan.asistan

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var durum: TextView

    private val ornekler = """
        Nasıl kullanılır?
        "Hey Tufan" de → "bip" sesini bekle → komutunu söyle.

        Örnek komutlar:
        • Sesi aç / Sesi kıs / Sesi kapat
        • Sesi 10 yap / Sesi yüzde 50 yap / Sesi sonuna kadar aç
        • Şarkıyı değiştir / Sonraki şarkı / Önceki şarkı
        • Müziği durdur / Müziğe devam et
        • Instagram'ı aç / WhatsApp'ı aç / YouTube'u aç
        • Ahmet'i ara / Annemi ara
        • Ahmet'i ara hoparlöre ver
    """.trimIndent()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = (16 * resources.displayMetrics.density).toInt()
        val kok = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p, p, p, p)
        }
        kok.addView(TextView(this).apply { text = "Hey Tufan 🎙"; textSize = 28f })
        durum = TextView(this).apply { textSize = 15f; setPadding(0, p / 2, 0, p / 2) }
        kok.addView(durum)

        buton(kok, "1) İzinleri ver (mikrofon, rehber, arama)") { izinleriIste() }
        buton(kok, "2) Diğer uygulamaların üzerinde göster izni") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        buton(kok, "3) Pil kısıtlamasını kaldır") { pilAyari() }
        buton(kok, "▶ Asistanı başlat") { baslat(null) }
        buton(kok, "🎤 Şimdi komut ver (deneme)") { baslat(TufanService.ACTION_KOMUT) }
        buton(kok, "■ Asistanı durdur") {
            stopService(Intent(this, TufanService::class.java))
            durum.postDelayed({ durumGuncelle() }, 600)
        }
        buton(kok, "↻ Durumu yenile") { durumGuncelle() }

        kok.addView(TextView(this).apply { textSize = 14f; setPadding(0, p, 0, 0); text = ornekler })
        setContentView(ScrollView(this).apply { addView(kok) })
    }

    override fun onResume() {
        super.onResume()
        durumGuncelle()
    }

    private fun buton(kok: LinearLayout, yazi: String, tik: () -> Unit) {
        kok.addView(Button(this).apply {
            text = yazi
            isAllCaps = false
            setOnClickListener { tik() }
        })
    }

    private fun izinleriIste() {
        val liste = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE
        )
        if (Build.VERSION.SDK_INT >= 33) liste.add(Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(liste.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        durumGuncelle()
    }

    private fun pilAyari() {
        val pm = getSystemService(PowerManager::class.java)
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, "Zaten kaldırılmış ✅", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun baslat(eylem: String?) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Önce izinleri ver (1. buton)", Toast.LENGTH_LONG).show()
            return
        }
        val i = Intent(this, TufanService::class.java)
        if (eylem != null) i.action = eylem
        startForegroundService(i)
        durum.postDelayed({ durumGuncelle() }, 600)
    }

    private fun durumGuncelle() {
        fun t(izin: String) = if (checkSelfPermission(izin) == PackageManager.PERMISSION_GRANTED) "✅" else "❌"
        val ust = if (Settings.canDrawOverlays(this)) "✅" else "❌"
        val pil = if (getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) "✅" else "❌"
        val calisma = if (TufanService.calisiyor) "ÇALIŞIYOR 🟢" else "kapalı 🔴"
        durum.text = "Mikrofon ${t(Manifest.permission.RECORD_AUDIO)}   " +
                "Rehber ${t(Manifest.permission.READ_CONTACTS)}   " +
                "Arama ${t(Manifest.permission.CALL_PHONE)}\n" +
                "Üstte gösterme $ust   Pil $pil\n\n" +
                "Asistan: $calisma\n" +
                "Son duyulan: ${TufanService.sonDuyulan}"
    }
}
