# İlaç Takip

Yaşlılar için ilaç hatırlatma uygulaması (Android 8 ve üzeri). İlacın fotoğrafı, adı ve saatleri girilir;
saati gelince telefon sesli uyarır. "Aldım" denmezse uyarı 30 dakikada bir tekrarlanır; en fazla 3 saat ya da aynı ilacın sonraki saatine kadar.
Bilgiler yalnızca telefonda saklanır, internet izni yoktur.

- `Engine.kt`: hangi dozun ne zaman çalacağı (Android'den bağımsız, birim testli)
- `Alarms.kt`: alarmın kurulması ve çalması
- `MainActivity.kt`, `AlarmActivity.kt`: ekranlar

Her gönderimde GitHub Actions uygulamayı derler ve emülatörde dener. Üretilen APK imzasızdır;
imza anahtarı bilerek bu repoda tutulmaz.
