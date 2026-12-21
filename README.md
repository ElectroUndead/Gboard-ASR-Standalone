# Gboard GigaAM-Dev & Cloud Voice (Morphe Patches)

Чистый, лёгкий независимый Morphe-источник для Gboard (`arm64-v8a`), рассчитанный на установку поверх официального [vortexnode/GboardSamsung](https://github.com/vortexnode/GboardSamsung) (проверено на `v4.26.0` + `Gboard 18.8.3.1022711984-release-arm64-v8a`).

## Подключение источника в Morphe Manager

Этот источник рассчитан на работу **поверх официального патча [vortexnode/GboardSamsung](https://github.com/vortexnode/GboardSamsung)** (Samsung Patch): он не заменяет его, а добавляет голосовой движок, внешний офлайн-словарь и совместимость эффектов.

Добавьте URL манифеста источника патчей в Morphe Manager (*Настройки → Источники патчей → Добавить*):

```text
https://raw.githubusercontent.com/ElectroUndead/gboard-voice-patches/main/patches-bundle.json
```

Или скачайте готовый `.mpp` / собранный APK в разделе [Releases](https://github.com/ElectroUndead/gboard-voice-patches/releases).

## Что внутри
- **Офлайн-распознавание `GigaAM-Dev`** (`alesha-pro/GigaAM-Dev-GGUF`) на базе нативного `transcribe.cpp` (`arm64-v8a`, ~6 МБ stripped `.so`, сам `.mpp` — ~3.2 МБ).
- **Скачивание модели из настроек** с HuggingFace: `GigaAM-Dev-Q8_0.gguf` (255 МБ) или `GigaAM-Dev-10K-Q8_0.gguf` (255 МБ).
- **Общая папка моделей `/sdcard/GigaAM/`** (с фолбэком в приватную папку приложения).
- **Облачные провайдеры диктовки по API-ключу**:
  - **ElevenLabs** (`scribe_v2`)
  - **Deepgram** (`nova-3`)
  - **Groq** (`whisper-large-v3-turbo`)
- **Голос по правой части пробела:** удерживайте правый край пробела, пока говорите; отпустили — текст вставился + опция скрытия микрофона в шапке клавиатуры.
- **Динамическая модалка диктовки GigaAM:** таймер и живая шкала уровня микрофона, пауза/продолжение с вставкой частей единым текстом, кнопки «Готово» и «Отмена», защита от дублей.
- **Экспериментальная потоковая диктовка** (опция в настройках, по умолчанию выключена): живой текст в поле ввода по мере речи, до 5 минут записи; модалка остаётся режимом по умолчанию.
- **История диктовок и автокопирование в буфер:** последние 100 фраз в настройках (можно скопировать повторно) и опция автоматического копирования каждой распознанной фразы.
- **Внешний офлайн-словарь (YDIC):** подсказки и предсказание следующего слова (биграммы/триграммы) поверх панели кандидатов Gboard с тумблером и выбором `.ydic`-файла в настройках.
- **Совместимость «Жидкого стекла» и эффектов Keys Cafe:** оба эффекта работают одновременно без взаимного отключения и без поломки шейдера.
- **Резервная копия настроек и ключей в JSON** (экспорт/импорт).

## Сборка

```powershell
# 1. Собрать только .mpp
.\gradlew.bat :patches:buildAndroid

# 2. Собрать готовый APK поверх vortexnode/GboardSamsung
.\scripts\build-apk.ps1
```

## Автор и благодарности
- **ElectroUndead** — голосовой движок `GigaAM-Dev`, облачные провайдеры (ElevenLabs / Deepgram / Groq), внешний офлайн-словарь (YDIC), совместимость Liquid Glass + Keys Cafe, управление с пробела и сборка независимого источника — [Boosty](https://boosty.to/electroundead)
- **vortexnode** — апстрим-патчи интерфейса и функций Samsung для Gboard: [vortexnode/GboardSamsung](https://github.com/vortexnode/GboardSamsung)
