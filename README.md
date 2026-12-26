# İlaç Takip

Yaşlılar için ilaç hatırlatma uygulaması (Android 8 ve üzeri). İlacın fotoğrafı, adı ve saatleri girilir;
saati gelince telefon sesli uyarır. "Aldım" denmezse uyarı 10 dakikada bir, yaklaşık bir saat boyunca tekrarlanır.
Bilgiler yalnızca telefonda saklanır, internet izni yoktur.

- `Engine.kt`: hangi dozun ne zaman çalacağı (Android'den bağımsız, birim testli)
- `Alarms.kt`: alarmın kurulması ve çalması
- `MainActivity.kt`, `AlarmActivity.kt`: ekranlar

Her gönderimde GitHub Actions uygulamayı derler ve emülatörde dener. Üretilen APK imzasızdır;
imza anahtarı bilerek bu repoda tutulmaz.
