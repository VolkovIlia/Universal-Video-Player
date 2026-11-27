# Запуск ADB

SDK Android и `adb` находятся здесь:

```sh
export PATH="$HOME/Android/Sdk/platform-tools:$PATH"
```

Запустить сервер и проверить подключённое устройство:

```sh
adb start-server
adb devices -l
```

Устройство должно быть в состоянии `device`. Если написано `unauthorized`, на смартфоне или TV нужно разрешить отладку по USB для ключа этого компьютера.

Полезные команды:

```sh
# Установить или обновить APK
adb install -r AnantPlay-TV-v2.24.0.apk

# Запустить приложение
adb shell am start -n me.champdev.weblock/.Home

# Смотреть логи
adb logcat -v threadtime

# Очистить логи перед воспроизведением проблемы
adb logcat -c

# Снимок экрана
adb exec-out screencap -p > screen.png
```

Если после переподключения устройство пропало:

```sh
adb kill-server
adb start-server
adb devices -l
```

Для TV по сети: включите отладку по ADB в настройках TV и выполните `adb connect <IP-телевизора>:5555`. На Android 11+ сначала может потребоваться `adb pair <IP>:<порт>` с кодом сопряжения с экрана TV.
