# StreamBox — gerçek iPhone ve araç testi

Tarih: 11 Kasım 2026 (21 Ekim listesinin güncellemesi). Son kod: `main` üzerinde P3.2 (Car setup) ve P3.4 (debug test kodlarının kaldırılması) dahil; `git log -1` ile build commit'ini not et.
Bütün işlemler araç güvenli biçimde park halindeyken yapılır. Bu liste hareket halinde ekran kullanımı testi içermez.
Her maddede GEÇTİ / KALDI / DENENEMEDİ yaz; ilk sorunda hangi adım olduğunu kaydet.

## Gitmeden önce

1. **Güncel uygulama:** Son oturumda güncel sürüm simülatörlere kuruldu; fiziksel iPhone'a bu son sürümün yüklendiği doğrulanmadı. Mac'te Xcode26.5 ile iosApp/iosApp.xcodeproj aç, iosApp scheme ve fiziksel iPhone hedefini seçip Run ile yükle. Telefonda Settings'in en üstünde “Car setup” satırı, Add Source → M3U altında “Paste playlist link”, Settings → Data altında “Refresh playlists on app open” görünmeli. Ekranın sağ üstünde artık “Mirror lab” düğmesi olmamalı. Görünmüyorsa eski sürümle yeni özellik testi yapma.
2. **Hazırlık:** Çalıştığını bildiğin bir canlı kanal, İngilizce veya Türkçe konuşmalı yerel MP4/MOV, istersen aynı videoya uygun SRT/VTT ve DRM'siz test videosu hazırla. Yerel videoyu My videos'a aktar. iPhone modeli/iOS, araç/model yılı, bağlantı tipi ve uygulama build'ini not et. URL, kullanıcı adı, şifre veya token içeren ekranları rapora koyma.

## Sıfırıncı tur — arabaya binmeden, telefonda (yeni: P3.2)

A. **Car setup ekranı:** Yeni sürümü yükledikten sonra uygulamayı aç. Oynatma yokken Home'a gelince “Car setup” ekranı **bir kez** kendiliğinden açılmalı (dört bölüm: Watch on the car screen, Cast, Mirror, My videos; altta Location ve Local network satırları). Oynatma sürüyorsa ekran beklemeli, oynatma bitip Home'a dönünce açılmalı.

B. **İzin satırları:** Location satırı: izin daha önce verildiyse “✓ Allowed”; verilmediyse “Allow” → iOS konum penceresi → “Allow While Using App” → satır “✓ Allowed” olmalı. Reddedilmişse satırda “Open Settings” görünmeli ve iOS Ayarlar'a götürmeli; oradan izin verip uygulamaya dönünce satır güncellenmeli. Local network satırı: Cast alıcısı bu telefonda daha önce çalıştığı için büyük olasılıkla doğrudan “Asked” görünür (beklenen). “Allow” görünürse bas: iOS yerel ağ penceresi gelmeli, satır “Asked” olmalı.

C. **Bir kez gösterim:** Done'a **bir kez** bas: ekran kapanmalı ve tekrar açılmamalı (önceki sürümdeki “ikinci kez açılma” hatası düzeltildi; yeniden açılırsa KALDI yaz). Uygulamayı tamamen kapatıp aç: Car setup kendiliğinden gelmemeli. Settings → Car setup ile her zaman açılabilmeli. Geri ok/geri hareketiyle kapatmak da Done gibi sayılmalı.

D. **Araçta izin penceresi çıkmamalı:** Bu turun amacı, arabadayken telefonda iOS izin penceresi görmemen. Aşağıdaki turlarda telefonda konum veya yerel ağ izin penceresi çıkarsa adımı ve ekranı not et (KALDI).

## İlk tur — temel oynatma ve kumanda

3. **Bağlan:** Park halindeyken CarPlay'i bağla, StreamBox'ı aç. Liste/kanallar erişilebilir ve uygulama kapanmıyor olmalı. Araç bağlanınca telefonda konum/yerel ağ izin penceresi çıkmamalı (izinler Sıfırıncı turda telefonda verildi). Debug sürüm artık doğrudan Cast sekmesinde açılmaz; ilk sekme açılmalı. Görünen hata mesajını not et. Picanto'daki önceki kurulum yalnız ses verdi; video desteklenmeyen araçta siyah/gizli resim tek başına hata değildir. Video kabulünü video destekli araçta ayrıca yap.
4. **Canlı kanal:** Bildiğin kanalı aç,60s bekle. Ses araçtan tek kez gelmeli. Video destekleniyorsa resim ilerlemeli; desteklenmiyorsa ses ve kontroller çalışmalı. Donma, çift ses, sürekli yükleme veya uygulama kapanması başarısızdır.
5. **Kumanda:** Telefondaki oynatıcıyı aç. Araçta oynatıldığını belirten kumanda görünümünü kontrol et. Pause10s → Play, mute → unmute, Next → Previous yap. Her komut bir kez uygulanmalı; çift oynatma başlamamalı. Kanal değişimindeki bekleme süresini yaklaşık not et.
6. **Telefon/araç geçişi:** Watch on phone'a bas; desteklenen native videoda telefonda resim görünmeli. Araç kumandasına dön. Eski ses üst üste binmemeli. Uyumluluk/VLC motoru araç bağlıyken telefonun kumanda olarak kalması tasarlanmış davranıştır.
7. **Mini oynatıcı:** Home'a dön. Video/ses sürmeli. Mini oynatıcının başlığına dokun; aynı oturum açılmalı. Stop'a bas; ses tamamen kesilmeli. İki kez tekrarla.
8. **Favori/arama:** Kanalı favorile, Favorites'tan aç. Bir kanal adını Search'te ara ve sonuçtan oynat. Recent'ta son kanal görünmeli. Araç ekranındaki aramayı varsa ayrıca dene; sistem şablon araması bu iOS sürümünde bulunmayabilir.

## İkinci tur — kesintiler

9. **Arka plan/kilit:** Normal kanal çalarken Home'a çık,10s bekle; ardından telefonu kilitle20s bekle ve aç. Sesin devam edip etmediğini, durduysa Play ile dönüp dönmediğini ayrı yaz. Araç sesi beklenmedik şekilde çiftleşmemeli, kontroller takılmamalı. Normal oynatma ile yansıtmanın kilit davranışını aynı kabul etme.
10. **Bağlantıyı kes/kur:** Kanal açıkken CarPlay'i ayır,10s bekle, tekrar bağla. Telefonun devralması/sesin kesilmesi gibi gerçek sonucu kaydet. Kapanma, iki ses veya geri dönmeyen kumanda hata sayılır. Tekrar bağlanınca kanalı bir kez daha açıp Stop'un çalıştığını doğrula.
11. **İnternet kaybı:** CarPlay bağlantısını koruyabildiğin düzende yalnız yayın internetini30s kes, sonra geri getir. Airplane Mode ile kablosuz CarPlay'i de kesersen bunu ayrı “bağlantı kesme” testi say. Hata/yükleme görünmeli; internet döndüğünde Retry ile oynatma geri gelmeli. Kesintisiz otomatik iyileşme gözlenmediyse geçti yazma.
12. **Telefon kesintisi (isteğe bağlı):** Başka bir telefondan gelen aramayı yanıtla, bitir. Araç sesinin kesilmesi ve geri dönüşünü not et. Arama bitince sessiz kaldıysa Play/Retry'nin toparlayıp toparlamadığını dene.

## Üçüncü tur — video özellikleri

13. **Yerel video/altyazı:** My videos'tan konuşmalı videoyu aç. İleri sar, duraklat/devam et. Mevcut altyazı dosyası veya gömülü track varsa seç; Off yap ve tekrar seç. Video destekli araçta altyazı resmin üstünde okunmalı. Video desteklenmeyen araçta bu görsel kontrolü DENENEMEDİ yaz.
14. **Cihaz içi canlı altyazı:** Telefondaki subtitle menüsü → Live captions. Cihazın desteklediği English/Turkish'i seç, Start'a bas; Speech izni sorulursa sonucu not et. Yerel konuşma duyulurken kelimeler gelmeli ve en yeni kelimeler görünür kalmalı; çeviri bekleme. Pause, seek veya Stop sonrası yazı temizlenmeli ve otomatik geri başlamamalı; tekrar Start gerekir. Model/izin yoksa açıklamalı kullanılamıyor sonucu beklenir. HLS ve VLC'de canlı altyazı desteklenmiyor.
15. **Tarayıcı:** Önce oynatmayı durdur. Telefondan Browser'ı aç; kullanabildiğin DRM'siz doğrudan videolu sayfaya git, Find video → Play on phone dene. Araçta video desteği varsa Play on car'ı ayrıca dene. Native oynatıcı açılmalı, tarayıcı sesi üstüne binmemeli. Favori kaydet; Browser'ı kapat/aç: sayfa geçmişi temiz, favori duruyor olmalı. Blob/DRM/oturum-cookie gerektiren videoların aktarılmaması beklenen sınırdır.
16. **Ekran yansıtma:** Önce normal oynatmayı Stop ile bitir. Cast → Screen mirroring bölümünden iOS yayın seçicisini aç, StreamBox yayınını başlat. Başka bir uygulamada kendi DRM'siz videonu aç. Video destekli araçta ekran güncellenmeli; sesi iki kez duymamalısın. Portre/yatay geçişini dene. Stop yap: iOS yayın göstergesi bitmeli ve eski kare/önizleme takılı kalmamalı. Sonra normal canlı kanalın tekrar açıldığını doğrula.
17. **Yansıtma kapanışı:** Yeniden başlat; telefonu kilitle. Yayın/önizleme temiz kapanmalı; sonra yeniden başlatılabilmeli. Ayrı denemede CarPlay bağlantısını ayır; eski araç görüntüsü/yayın takılmamalı. Sonuçları normal oynatmadan ayrı kaydet.
18. **Video kapısı — yalnız video destekli araçta:** Park halindeyken StreamBox'ın konum iznini iOS Ayarlar'dan kapatıp uygulamaya dön. Araç resmi, yansıtma ve altyazı kapanmalı/engellenmeli; sesin kalması tek başına hata değildir. Araç ekranında “Open StreamBox on your iPhone → Car setup to allow Location” yazmalı ve telefonda **izin penceresi çıkmamalı** (yeni davranış). Telefonda Settings → Car setup → Location satırı “Open Settings” göstermeli. İzni geri ver; CarPlay'i ayırıp bağlamadan, araç sabitken 20–30s içinde video yeniden mümkün olmalı (yeni: bağlıyken izin verilince konum okumaları kendiliğinden başlar). Gerekiyorsa videoyu/Live captions'ı açıkça yeniden başlat. Konum izni testi hareket algısının doğrulanması anlamına gelmez.

## Dördüncü tur — isteğe bağlı ve uzun testler

19. **Gerçek DLNA gönderici:** Daha önce çalışan ağ/hotspot düzenini kullan. CarPlay'de Cast sekmesini **elle seç** (Debug sürüm artık kendiliğinden açmıyor; sekmede alıcı adresi satırı da artık yok). Sekmede “Open StreamBox on your iPhone → Car setup to allow Local Network” yazarsa, telefonda Car setup → Local network → Allow yap, sonra Cast sekmesinden çıkıp tekrar gir (mesaj sekme yeniden seçilene kadar kalabilir; bu bilinen küçük bir sınır). Bu telefonda alıcı daha önce çalıştığı için bu mesajın çıkmaması beklenir. elindeki DLNA destekli gönderici uygulamadan DRM'siz test videosunu StreamBox'a gönder. Receiving/başlık ve araç sesi; destekleniyorsa resim gelmeli. Göndericiden Pause/Play/Stop'u dene. StreamBox Cast sekmesinden çıkınca alıcının kapanmasını kontrol et. Kablosuz CarPlay'in Wi-Fi bağlantısı tek başına DLNA erişiminin kanıtı değildir.
20. **Uyumluluk motoru:** Bildiğin uyumlu bir kanalda oynatıcı sunuyorsa Compatibility/VLC'ye geç. Ses/resim, Pause/Play, Stop ve native motora dönüşü dene. VLC'de PiP veya AirPlay video bekleme. Aynı anda iki ses olmamalı.
21. **P2.8:** Telefonda Add Source → M3U'da kendi M3U bağlantını kopyalayıp Paste playlist link'e bas. Alan dolmalı; Import'a basmadan kaynak eklenmemeli. Settings'te Refresh playlists on app open'ın ilk durumda kapalı olduğunu kontrol et. Test kaynaklarınla aç, uygulamayı tamamen kapat/aç: Home'da yenileme sonucu/bekleme/hata görünmeli; tab değiştirince tekrar başlamamalı. Favoriler kalmalı. İnternet yokken hata olsa da kayıtlı liste durmalı. Bu denemeyi gerçek sağlayıcıya gereksiz tekrar istek göndermeden bir kez yap; sonunda ayarı istediğin konuma getir.
22. **30dk dayanıklılık:** Normal oynatma veya yansıtmayı ayrı turlarda30dk çalıştır. Her5dk'da donma, ses kayması, ısınma, pil ve kendiliğinden kapanmayı not et. Yansıtma uzantısı belleği bu gözlemle ölçülmüş sayılmaz; Instruments/Xcode ayrıca gerekir. Ses/görüntü <150ms hedefini gözle “iyi” demekle onaylama; ikinci bir cihazla flaş/bip testini yüksek kare hızında kaydetmek gerekir.

## Sonuçları gönder

Araç / yıl:
iPhone / iOS:
Uygulama build'i:
Bağlantı: kablolu / kablosuz / hotspot düzeni
Araç video destekliyor mu: evet / hayır / bilinmiyor

3: GEÇTİ / KALDI / DENENEMEDİ — kısa not
4: ...
...
22: ...

A–D (Sıfırıncı tur): GEÇTİ / KALDI / DENENEMEDİ — kısa not

Sorun kaydı: adım numarası, yaptığın son işlem, beklenen/gerçek davranış, yaklaşık bekleme süresi, tekrar oluyor mu? Mümkünse kısa ekran kaydı ekle; kimlik bilgilerini ve özel URL'leri kapat. KALDI ile DENENEMEDİ'yi ayır.
