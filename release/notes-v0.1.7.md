# Velora 0.1.7 — acceptance candidate / кандидат для приёмки

## Что нового

- Новая музыкальная главная: недавние записи, рекомендации, популярное, релизы, исполнители, альбомы и плейлисты. Рекомендации Волны учитывают локальную историю и разнообразие исполнителей.
- Каталожные записи запускаются в общей очереди. Добавлены ограниченное восстановление playback после ошибок и смены сети, сохранение позиции и режимы качества Auto, Maximum и Data Saver.
- Добавлены кэш метаданных главной и каталога, настройка буфера и подготовка метаданных следующего YouTube-трека. Опциональная диагностика музыки измеряет этапы запуска и экспортируется в TXT из настроек.
- Выбор жанра Волны больше не прерывает запись: Apply/Cancel отделяют черновик от подтверждённого жанра. Новая очередь готовится в фоне и включается на границе треков или по Next, когда готова. При остановленном playback автозапуска нет.

## Важно

Это кандидат для проверки на устройстве. Успех host-проверок не подтверждает Android-сборку или физическую приёмку. Фактическое ускорение запуска, расход памяти, трафик и работа в фоне ещё требуют измерений на Wi-Fi/mobile, с VPN и существующими proxy-режимами. Исправление выбора жанра после найденной в 0.1.6 ошибки требует повторной физической проверки.

Доступность аудио и форматов зависит от провайдера и сети. Deezer остаётся каталогом, его preview не используется как полный трек. Audius/Hitmos не предоставляют новую лестницу качества. Нового дискового аудиокэша, offline downloads, gapless и гарантированного HQ/Lossless нет. Подготовка следующего YouTube-трека загружает metadata, а не аудио, и ограничена сетевыми и системными условиями.

Диагностика выключена по умолчанию, ограничена 64 КиБ и имеет ручную очистку. Она исключает URL, credentials и личные данные. Просмотр и Apply/Cancel жанра не учитываются как skip. Если новая очередь не готова или недоступна, прежняя очередь сохраняется; другая текущая очередь не переключается на Волну автоматически.

Установите подписанный universal APK поверх существующей Velora без удаления приложения. Проверьте сохранение авторизации и данных, Telegram, proxy, updater, EQ, качество, recovery, кэш, TXT-экспорт и фоновый Next. GitHub Artifacts не видны встроенному updater. Публичный GitHub Release этой сборки пока не опубликован.

## What's new

- A new music home brings recent tracks, recommendations, popular tracks, releases, artists, albums and playlists together. Wave recommendations use local listening history and artist diversity.
- Catalog tracks play through a shared queue. Bounded recovery handles source errors and network transitions while retaining playback position. Quality settings offer Auto, Maximum and Data Saver.
- Home and catalog metadata caching, bounded buffering and next-track YouTube metadata preparation are included. Optional music diagnostics measure startup stages and export a TXT report from settings.
- Browsing Wave genres no longer interrupts the track. Apply/Cancel separate draft selection from the confirmed genre. A replacement queue prepares in the background and activates at a track boundary or on Next when ready. Applying a genre while stopped does not start playback.

## Known limitations and acceptance

This is a device-acceptance candidate. Passing host checks does not establish Android build success or device acceptance. Startup improvements have not been measured on a phone. Memory, traffic, background playback and Wi-Fi/mobile performance with VPN and existing proxy configurations still require testing. The genre-selection fix for the issue found in 0.1.6 requires a device regression check.

Audio availability and formats depend on the provider and network. Deezer remains a metadata catalog; its previews are not used as full tracks. Audius/Hitmos have no new quality ladder. There is no new persistent audio cache, offline download feature, gapless guarantee or guaranteed HQ/Lossless output. Next-track YouTube preparation fetches metadata rather than audio and respects network and system restrictions.

Diagnostics are off by default, limited to 64 KiB and manually clearable. URLs, credentials and personal data are excluded. Genre browsing and Apply/Cancel do not count as skips. An unready or unavailable replacement preserves the old queue; changing Wave settings does not automatically take over another playing queue.

Install the signed universal APK over the existing Velora without uninstalling it. Check retained login and data, Telegram, proxy, updater, EQ, quality, recovery, cache, TXT export and background Next. GitHub Artifacts are not discoverable by the in-app updater. No public GitHub Release has been published for this candidate.
