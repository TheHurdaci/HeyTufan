# Hey Tufan – Android Sesli Asistan

"Hey Tufan" deyince uyanır, "bip" sesinden sonra söylediğin komutu yapar.
Uyandırma kelimesi telefonda **internetsiz** algılanır (Vosk). Komutun kendisi Google ses tanıma ile anlaşılır.

## Komutlar
| Söyle | Ne yapar |
|---|---|
| Sesi aç / Sesi kıs / Sesi kapat | Medya sesini ayarlar |
| Sesi 10 yap / Sesi yüzde 50 yap / Sesi sonuna kadar aç | Sesi belirli seviyeye getirir |
| Şarkıyı değiştir / Sonraki şarkı / Önceki şarkı | Spotify, YouTube Music vb. kontrol eder |
| Müziği durdur / Müziğe devam et | Durdur / oynat |
| Instagram'ı aç / WhatsApp'ı aç | Telefondaki herhangi bir uygulamayı açar |
| Ahmet'i ara / Annemi ara | Rehberdeki kişiyi arar |
| Ahmet'i ara hoparlöre ver | Arar ve hoparlörü açar |

---

## APK'yı oluşturma

### Yol A – Bilgisayarla (Android Studio)
1. **Android Studio**'yu kur: https://developer.android.com/studio
2. **Ses modelini indir:** https://alphacephei.com/vosk/models → `vosk-model-small-tr-0.3.zip`
   Zip'i aç, `vosk-model-small-tr-0.3` klasörünün **içindekileri** şuraya kopyala:
   `HeyTufan/app/src/main/assets/model-tr/`
   (içinde `am`, `conf`, `graph`, `ivector` klasörleri olmalı)
3. Android Studio → **Open** → `HeyTufan` klasörünü seç. Alttaki "Gradle sync" bitene kadar bekle (ilk seferde 5-10 dk).
   Güncelleme önerirse kabul edebilirsin.
4. Menüden **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.
5. APK burada çıkar: `app/build/outputs/apk/debug/app-debug.apk`
6. Telefona at ve kur ("bilinmeyen kaynaklardan yükleme" iznini ver).

### Yol B – Bilgisayarsız (GitHub, telefondan bile olur)
1. github.com'da ücretsiz hesap aç, yeni bir **repository** oluştur.
2. Bu klasördeki tüm dosyaları (gizli `.github` klasörü dahil) repoya yükle.
3. Repo'da **Actions** sekmesine gir. "APK Olustur" işi kendiliğinden çalışır (model otomatik iner).
4. İş yeşil ✅ olunca içine gir, en altta **Artifacts → HeyTufan-apk**'yı indir, zip'i aç, APK'yı kur.

---

## Telefonda ilk kurulum
Uygulamayı aç ve sırayla:
1. **İzinleri ver** → mikrofon, rehber, arama, bildirim: hepsine "İzin ver".
2. **Diğer uygulamaların üzerinde göster** → Hey Tufan'ı aç (uygulama açabilmek için şart).
3. **Pil kısıtlamasını kaldır** → "İzin ver" (yoksa telefon asistanı kapatır).
4. **▶ Asistanı başlat**. Bildirim çubuğunda "Hey Tufan bekliyor" yazısını görmelisin.
   İlk açılışta model hazırlanırken 10-30 saniye beklenir.

Test: "🎤 Şimdi komut ver" butonuna bas, bip sesinden sonra "sesi aç" de.

### Xiaomi / Redmi / Poco kullanıyorsan ek olarak
Ayarlar → Uygulamalar → Hey Tufan →
- **Otomatik başlatma**: Açık
- **Diğer izinler → Arka planda çalışırken açılır pencereleri göster**: İzin ver
- **Pil tasarrufu**: Kısıtlama yok

Samsung'da: Ayarlar → Pil → Arka plan kullanım sınırları → "Hiç uyumayan uygulamalar"a Hey Tufan'ı ekle.

---

## Bilmen gerekenler
- "Hey Tufan" de, **bip sesini bekle**, sonra komutu söyle.
- Komut anlama için telefonda **Google uygulaması** yüklü olmalı ve internet gerekir.
- Telefon yeniden başlarsa uygulamayı açıp "Başlat"a bir kez basman gerekir (Android kuralı).
- Hoparlör özelliği çoğu telefonda çalışır; bazı markalarda arama ekranından elle açman gerekebilir.
- Rehberde aynı isimden iki kişi varsa ilk bulunanı arar; tam adı söylersen ("Ahmet Yılmaz'ı ara") daha doğru olur.
- Uyandırma kelimesini değiştirmek için `TufanService.kt` içindeki `GRAMER` ve `TETIK_KELIME` satırlarını düzenle.
