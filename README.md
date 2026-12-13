# KitsuTube

Мод YouTube для Android 12+: стили интерфейса и скачивание видео с выбором
качества и FPS. Основан на патчах [Morphe](https://github.com/MorpheApp/morphe-patches)
(без них переподписанный YouTube не запускается).

## Что умеет

- Пункт **KitsuTube** в настройках YouTube.
- Стили: Material 3, Liquid Glass, Neumorphism, Acrylic, Terminal, Dots.
- Тема (системная, светлая, тёмная, AMOLED), готовые темы, акцент и свой цвет,
  фон для светлой и тёмной темы, шрифт.
- Кнопка «Скачать» под видео открывает список вариантов: разрешение, FPS, формат,
  размер, отдельно только звук. Файлы попадают в `Загрузки/KitsuTube`.
- Всё, что дают патчи Morphe: без рекламы, фоновое воспроизведение, SponsorBlock
  и остальное.

Стили меняют нижнюю панель и экраны самого мода. Ленту YouTube они не
перерисовывают.

## Установка

1. Поставьте [MicroG-RE](https://github.com/MorpheApp/MicroG-RE/releases) — без
   него мод не запустится и в аккаунт не войти.
2. Получите APK мода из патча (ниже) или соберите сами и установите.

Пакет мода — `app.morphe.android.youtube`, он ставится рядом с обычным YouTube.

## .kpatch

APK мода — это копия программы Google, поэтому раздаётся не он, а рецепт: как из
оригинального YouTube **21.35.448** (universal, nodpi), скачанного самостоятельно,
получить ровно тот же APK. Формат описан в [docs/kpatch.md](docs/kpatch.md).

```
python tooling/kpatch.py apply youtube-21.35.448.apk KitsuTube.kpatch KitsuTube.apk
```

## Сборка

Нужны Python 3 с `bsdiff4`, JDK 17+ и Android SDK (build-tools и platform).
Остальное `build.py` скачивает в `tools/` и проверяет по SHA-256.

```
python build.py путь/к/youtube-21.35.448.apk
```

В `dist/` появятся `.apk`, `.kpatch` и `KitsuTube.json`. Подпись — ключом из
`--keystore` (по умолчанию отладочный ключ Android). Обновление поверх ставится
только с тем же ключом.

## Ограничения

- Только YouTube 21.35.448: патчи Morphe 2.5.0 на более новые версии не ложатся.
- Liquid Glass требует Android 13+; на 12 рисуется полупрозрачная панель.
- Скачивание использует NewPipeExtractor и может перестать работать, когда
  YouTube что-то меняет на сервере.
- Скачивание видео нарушает условия использования YouTube.

## Лицензия

GPL-3.0-or-later, см. [LICENSE](LICENSE) и [NOTICE.md](NOTICE.md).
