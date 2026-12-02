# Подъём — будильник
Сборка без Android Studio:
1. JDK 17 + Android command-line tools; `sdkmanager "platforms;android-34" "build-tools;34.0.0"`; задать ANDROID_HOME.
2. Один раз: `gradle wrapper --gradle-version 8.7` (нужен установленный Gradle), дальше `./gradlew assembleDebug`.
3. APK: app/build/outputs/apk/debug/app-debug.apk
Цитаты: app/src/main/assets/quotes.txt (строка = `текст|автор`). Мелодия: `python3 tools/gen_music.py`.
