# Velora: состояние проекта

## UI-1 — интерфейс музыки 0.1.9 / 100009

Обновлены главная, Волна, поиск, библиотека, профили, мини-плеер, плеер,
очередь, тексты и палитра. Карта компонентов находится в [MUSIC_UI_MAP.md](MUSIC_UI_MAP.md).
История запросов хранится до закрытия фрагмента. Избранное привязано к аккаунту.

Прошли локальные проверки Home, Wave, Player, Lyrics, Appearance и тесты
настройки CI. Проверены синтаксис Java и новые ресурсы RU/EN.
Сборка Android, подпись и установка поверх предыдущей версии не подтверждены.
На Pixel 8 с Android 17 остаётся проверить жесты, клавиатуру, отступы,
крупный шрифт, TalkBack и переходы при отключённых анимациях.

## QA02 — отдельная диагностика Android Lint

В запуске `50769227581` на `e2ff4e54` анализ завершился без ошибки памяти.
Задача `:TMessagesProj:lintStandalone` остановила сборку по результатам отчёта:
1631 ошибка и 8875 предупреждений.

ARM64 сборка выполняет компиляцию, unit tests, обработку ресурсов, подпись
и проверку APK независимо от диагностического запуска Lint. Lint для обоих
модулей сохраняет правила и уровни важности. Его профиль не завершает Gradle
с ошибкой из-за обычных находок. Ненулевой код Gradle, ошибка движка Lint
или недоступный XML дают отдельный статус сбоя исполнения. Диагностика
ограничена 45 минутами и не блокирует публикацию артефакта APK.

Отдельный JSON содержит статус, идентификаторы правил, уровни и позиции
в отслеживаемых файлах. Тексты находок, фрагменты кода, абсолютные пути
и сырые логи не загружаются. APK и SHA-256 receipt остаются в прежнем артефакте.
Сохранены 6 ГиБ heap, 1 ГиБ metaspace, один Gradle worker и все проверки подписи,
версии, Firebase и ARM64. Пройдены шесть вариантов обработки отчёта,
проверки очистки полей, синтаксиса workflow и аргументов сборки.

## QA02 — память Android Lint на ARM64 runner

В запуске `50763328014` на `2b04dac4` задача
`:TMessagesProj:lintAnalyzeStandalone` получила `OutOfMemoryError: Java heap space`
при разборе внешних аннотаций. Gradle использовал heap 3 ГиБ и metaspace 768 МиБ.
На старте GitHub runner показал 15 ГиБ RAM, из них 14 ГиБ доступно.

ARM64 CI использует heap 6 ГиБ и metaspace 1 ГиБ. Перед запуском Gradle требуется
9 ГиБ доступной RAM. Сохранены один Gradle worker, последовательное выполнение
проектов и лимит двух нативных jobs. Android Lint и остальные проверки QA02
остаются обязательными.

Прошли `bash -n`, шесть проверок аргументов и порога памяти на локальных данных,
а также `git diff --check`. Достаточность памяти подтвердит облачная сборка.

## QA02 — исправление компиляции музыкальных экранов

Сборка `50761573114` на `487fa3eef` выявила два нарушения Java-контрактов.
AuroraLyricsSheet реализует публичный `release()` и сохраняет штатное отсоединение
BottomSheet. Очистка запросов, callback и receiver выполняется однократно.
Общий MiniPlayerView стал статическим вложенным классом и получает аккаунт
от фактического фрагмента-владельца. Кнопки и жесты проверяют аккаунт трека.
Проверены все пять вызовов конструктора.

Целевые host-проверки прошли. Lyrics — 87, Aurora Wave — 20, Player — 969.
Исправленный APK должен пройти штатную сборку и проверку QA02 для arm64-v8a.

## QA01 — квалификация Velora 0.1.8

**GO для QA02**. На базе `71e7ad246` прошли 23 host-раннера и статические проверки.
В режиме arm64 проверка артефакта теперь требует только нативные библиотеки
`arm64-v8a`. Добавлен отдельный офлайн-запуск policy-тестов updater. Проверены
версия `0.1.8 / 100008`, неизменные applicationId и pin, ручное разделение сборки
и публикации по локальным исходникам.

QA02 должен подтвердить реальный подписанный APK и поведение на Pixel 8.
Полный тест с Gradle и SDK, сборка APK и удалённые операции исключены из QA01.
Все команды, результаты и ограничения приведены в [отчёте QA01](QA01.ru.md).

## D09: targeted music performance and stability — 2026-12-21

Выполнено поверх `4961f33eb`, версия `0.1.8 / 100008` сохранена.
Убрано подтверждённое ожидание сетевого re-seeding перед первым Wave-кандидатом
при непустом пуле. Исправлены привязка continuation к seed, подсчёт завершённых
radio requests и обработка позднего первого ответа. Повторные фоновые дозагрузки
объединены в одну задачу на session manager.

Aurora FFT/RMS вынесен из audio callback в один disposable worker низкого приоритета.
Callback использует bounded reusable PCM copy и tryLock; занятой анализатор пропускает
декоративный кадр. Flush инвалидирует старые результаты без ожидания FFT.
Сохранены 34ms interval, static fallback, D07 lifecycle, account isolation и PCM privacy.
Player release/error закрывает worker. Отменённые source-resolution deadlines
немедленно удаляются из timer queue.

Host-сравнение с `4961f33eb`: первый Wave-кандидат 529,43 → 29,83ms, медиана трёх
запусков с искусственной задержкой необязательного provider 500ms.
При занятом на 200ms анализаторе PCM callback: 202,26ms direct feed → 0,61ms offer.
Это контролируемые host-сценарии, не измерения Pixel 8 или мобильной сети.
Добавлены opt-in local timings WAVE_CANDIDATES_MS/WAVE_FIRST_READY_MS без metadata.

D09 startup/late reply/continuation/refill checks: 7 baseline и 23 fixed — PASS.
PCM/signal/lifecycle: 22175 проверок и 4 restore — PASS.
M02/M04/quality/cache/diagnostics, Home/Wave/M05.5, D04 persistence, D02 appearance,
D05/D06/D08, routing/TLS и SEC01 host regressions — PASS. `git diff --check` — PASS.
Детали и воспроизводимые команды: [MUSIC_SOURCES.ru.md](MUSIC_SOURCES.ru.md#d09-targeted-performance-and-stability--2026-12-21).

Физическая приёмка остаётся: холодный mobile startup и реальные phase timings,
network transitions/recovery, MAX/EQ/Bluetooth, совместные Home/Wave/lyrics/PCM,
account switching, фон/screen-off/reduced motion, память и длинные сессии.
Android builds, push/merge, CI/release действия не выполнялись. QA01 не начинался.

## D08: synchronized Aurora lyrics — 2026-12-16

Завершено поверх `d629098e4`, версия `0.1.8 / 100008` сохранена.
Существующая кнопка текста открывает полноэкранный native BottomSheet с RU/EN,
MusicPalette/tokens/artwork tint, доступными строками, insets и reduced motion.
Проверены lyrics providers Metrolist и текущие публичные API/условия.
Используются lrc.red search.json + TTML, затем LRCLIB search/Lyricsfile/LRC/plain.
NetEase/Musixmatch/Genius, credentials, scraping и новые зависимости не добавлены.

Реализованы strict artist/title/duration matching с album priority, реальные
word/line timestamps, plain/instrumental fallback, варианты источников,
автопрокрутка, tap-to-seek и сохраняемый account/recording offset ±10s.
Позиция берётся из MediaController; нет fabricated timestamps или playback start.
При неизвестной позиции/Cast синхронизация и seek не имитируются.

Поиск выключен по умолчанию и раскрывает внешний metadata request перед включением.
Запросы идут только на открытом lyrics-экране; Telegram IDs/history/credentials
не передаются. UID изолирует local consent, offset, source selection и RAM cache.
Убраны старые lyrics trust-all TLS/hostname bypass, принудительный direct routing,
широкие retry и общий безлимитный кэш. Сохранены штатные routing/TLS и старые файлы.
Cancellation, stale guards, bounded worker/time/body, provider cooldown и HTTP-driven
RAM cache ограничивают обработку. Лицензии серверного кода не лицензируют тексты;
дополнительные API terms/права распространения полностью не подтверждены.

Host checks: D08 — 83 проверки и 2 process-restoration проверки в отдельной JVM.
Production parser/repository/HTTP/native sheet, matching, sync/seek/offset,
provider fallback/cooldown, cancellation/cache/privacy, account isolation,
localization и Java syntax — PASS.
D01–D07, Home/Wave/D04, M02/M04/quality/cache/diagnostics, routing/TLS и SEC01
проверены соответствующими lightweight host runners.
Документация: [MUSIC_SOURCES.ru.md](MUSIC_SOURCES.ru.md#d08-синхронизированный-текст-aurora--2026-12-16),
[EXTERNAL_NETWORKS.ru.md](EXTERNAL_NETWORKS.ru.md#d08-on-demand-lyrics--2026-12-16).

Host API probes lrc.red дали HTTP 200 и подтвердили TTML word timings.
Android playback/traffic не наблюдались. Нужна физическая приёмка Pixel 8:
реальные записи и совпадения, все sync/fallback states, offset/seek/source choice,
proxy/recovery, фон/lock screen, TalkBack, большие шрифты, insets и palettes.
Android builds, push, merge, CI и публикации не выполнялись. D09 не начинался.
Пользовательские docs/design исключены.

## D07: реальная audio-reactive visualization — 2026-12-16

Завершено поверх `8717fc550`, версия `0.1.8 / 100008` сохранена.
AudioPlayerAlert получил Aurora reactive wave, Spectrum (16 полос), Pulse (RMS)
и Off, выбранный по умолчанию. Настройки EN/RU/ru-RU и reduced-motion selection
сохраняются в существующих D02 appearance preferences и применяются сразу.
Palette/artwork colors имеют contrast guards; controls доступны через Telegram dialog.

Источник — существующий decoded PCM Tee в VideoPlayer. PCM16/float анализируются
через 512-sample Hann FFT и среднюю мощность каналов, включая противофазное стерео.
Audio buffer не изменяется; engine/session, качество, маршрутизация и EQ сохранены.
D07 не использует legacy random/idle data, microphone или platform Visualizer.
Audio samples не сохраняются и не передаются; временные buffers очищаются.

Интервал 34ms ограничивает анализ и data frames значением ниже 30 FPS.
Pause/buffering/hide/focus loss/detach/dismiss/screen-off/reduced motion освобождают
capture subscription и callbacks. Account/player guards отклоняют устаревшие данные.
Без PCM или после 300ms отсутствия обновлений показывается статичный fallback.
Cast/offload/неподдержанный формат могут не давать PCM; качество ради графики не меняется.

Host checks: D07 signal/tap/view lifecycle, persistence в двух JVM, render limits,
localization и production syntax — PASS. D06 player, D02 appearance, D05 UI,
Wave/D04 persistence, Home, M02/M04/cache/quality/diagnostics, routing/TLS,
SEC01 privacy и D01 resource/reference checks — PASS.
Подробности: [MUSIC_SOURCES.ru.md](MUSIC_SOURCES.ru.md#d07-реальная-aurora-audio-visualization--2026-12-16).

Результаты относятся к host/static проверкам. На Pixel 8 остаются PCM реакция,
нагрузка/плавность, Bluetooth/routes, transitions/seek, EQ/quality/recovery,
background/lock screen, fallback без разрешений, account/process restoration,
TalkBack, большие шрифты, insets и palettes light/dark. Android builds,
push, merge, CI и публикации не выполнялись. D08/D09 не начинались.
Пользовательские docs/design исключены.

## D06: Aurora player и mini-player — 2026-12-16

Завершено поверх `76f42aacd`, версия `0.1.8 / 100008` сохранена.
AudioPlayerAlert получил прокручиваемую Aurora-компоновку с крупной квадратной
обложкой, SP metadata, доступным seek, elapsed/remaining и отдельным рядом
queue/repeat-shuffle/EQ. Переиспользуются прежние MediaController, service, playlist,
artwork cache, библиотечные действия и audio effects. Favorites не имитируется.
Убраны скрытый seek за декоративной волной, повторное создание queueButton
и позиционирование поверхности относительно скрытого списка.

Mini-player получил progress, 48dp controls и безопасные previous/next swipes.
CANCEL, vertical-first scroll, multi-touch и жесты на кнопках не переключают трек.
Свайп больше не вызывает cleanupPlayer. Tap раскрывает прежний AudioPlayerAlert;
непрозрачная поверхность и font-scaled scroll clearance сохранены.

Artwork background использует restrained tint с contrast checks и D02 tokens.
Конечные crossfade/color transitions останавливаются при скрытии, потере фокуса,
detach/dismiss и screen-off; reduced motion/TalkBack дают static fallback.
Quality label использует фактический Format/stream из M05.2; неизвестные данные
скрыты, lossless не обещается. YouTube source показывается только при подтверждении
current URI и resolved stream. Playback/seek/retry остаются в M04.
M05.1 routing/TLS, caching, diagnostics, D04/D05 и M05.5 не заменялись.
Новые lyrics/visualization, D07 и D08 не начинались.

Host checks: player — 968; Wave — 62 + 22 + 14 + 32; persistence — 78 в пяти JVM;
D05 UI — 20; Home — 295; appearance — 625 + 4 restore;
history — 39 + 6 restore + 2 fresh; ranking — 106 + 3 restore.
M02/M04/cache/quality/diagnostics, routing — 146 (12 combinations), SEC01,
D01 resources/branding, syntax и localization — PASS.
Детали и ограничения: [MUSIC_SOURCES.ru.md](MUSIC_SOURCES.ru.md#d06-aurora-full-screen-player-и-mini-player--2026-12-16).

Физическая приёмка Pixel 8 остаётся: визуальное оформление/переходы, реальные
playback/buffering/retry и quality, seek/swipe/scroll, queue/shuffle/repeat/EQ,
M05.5 boundary transitions, background/lock screen, TalkBack, большие шрифты,
landscape/insets/mini-player clearance и palettes light/dark.
Host API doubles не заменяют Android compile/runtime. Android builds,
push, merge, CI и публикации не выполнялись. Пользовательские docs/design исключены.

## D05: Aurora My Wave — 2026-12-16

Завершено поверх `7dfcce6d0`. Версия `0.1.8 / 100008` сохранена. D06 не начинался.
Home открывает отдельный Wave экран: Aurora graphics, крупный playback control,
режимы, 19 визуальных genre cards, selected indicators и Apply/Cancel.
Сохранены energy control, D02 runtime palettes, RU/EN/ru-RU, TalkBack и большие шрифты.
Используются прежние Telegram UI и mini-player; scroll учитывает его высоту и insets.

My Wave сохраняет прежнее ранжирование. Familiar усиливает положительную affinity
и доступен при достаточной истории. Discovery усиливает novelty, Variety — diversity
и подавление повторов. Это профили одного WavePreferences, без новых engines/providers.
Favorites скрыт: явного источника избранного нет; слушательские факты не подменяются Likes.
Сводка коэффициентов и ограничения: [MUSIC_SOURCES.ru.md](MUSIC_SOURCES.ru.md#d05-aurora-my-wave--2026-12-16).

Genre + mode подтверждаются одной D04 записью в account/UID-scoped MainSettings.
Session сохраняет snapshot режима. Mode-only Apply использует подготовку и boundary
handoff M05.5, не прерывая текущий трек. Browsing/restore не запускают playback и
не создают preference signals. Cancel возвращает подтверждённый выбор.
Сохранены stale-response guards, account isolation, D04 migration и user data.
Home/Wave используют общий прежний M04 adapter через WavePlayback.
Ошибки подготовки остаются видимыми при повторном открытии экрана.

Декоративная Aurora motion работает только на видимом активном экране.
Pause/destroy/detach, потеря фокуса, TalkBack и отключение анимации дают static fallback.
Доступный Switch сохраняет выбор в существующих appearance preferences.
Графика не выдаётся за audio-reactive visualization. Home/genre cards статичны.

Host checks: новый Wave UI/motion — 20; persistence — 78 в пяти JVM;
Wave — 62 + 22 + 14 + 32; ranking — 106 + 3 restore;
history — 39 + 6 restore + 2 fresh; appearance — 625 + 4 restore;
Home — 295. M02/M04, cache, quality, diagnostics, SEC01 privacy,
D01 icons/branding, localization и reference contracts — PASS.
На Pixel 8 остаются visual/touch/TalkBack, крупные шрифты, palettes/light/dark,
window insets, motion lifecycle/плавность, offline/recovery, mode/genre boundary
transitions, force-stop/restart и account switching. Host doubles не заменяют Android.
Android builds, push, CI, публикации и последующие стадии не запускались.

## D04: надёжное восстановление музыкальных настроек — 2026-12-16

Завершено поверх `76cdf3e20`, версия `0.1.8 / 100008` сохранена. D05 не начинался.
Подтверждён host-сценарий потери жанра: общий `currentConfig` после загрузки B
попадал в `saveSettings(A)` и перезаписывал A. Повторный `onResume` не восстанавливал
настройки существующего экрана. Старый Apply уже предшествовал подготовке очереди,
но использовал `SharedPreferences.apply()` без подтверждения записи на диск.

Теперь Apply подтверждает жанр через `commit()` до подготовки и сброса начальной
сессии. Ошибка записи оставляет черновик и показывает EN/RU/ru-RU feedback;
queue failure не откатывает сохранённый выбор. Mood save не сохраняет жанр.
Прежний MainSettings получил UID-scoped ключи и миграцию без удаления legacy keys.
Новый UID в мигрированном слоте не наследует чужой выбор. `onResume` восстанавливает
контролы без playback. Черновик, подтверждённый выбор и играющая сессия разделены;
устаревшие ответы не перезаписывают настройки. M05.5 не прерывает активный трек.

FX getters читают прежние сохранённые значения до создания audio session.
Reset сохраняет flat preset и обнуляет bands также до первого воспроизведения.
Quality, recommendation preferences и D02 appearance проверены без смены хранилищ.
D01–D03, SEC01, Telegram, proxy и audio processing сохранены.

Host checks: D04 — 70 assertions в пяти JVM; Wave — 54 + 22 + 14 + 29;
history — 39 + 6 restore + 2 fresh; recommendation preferences — 90 + 3 restore;
appearance — 625 + 3 restore; Home — 295. M04/source/M2/reliability/cache/diagnostics
и quality — PASS, включая 37 + 2 quality restore. SEC01 privacy, D01 icons/branding,
Java syntax, resource/localization contracts и `git diff --check` — PASS.
Описание ключей и проверок: [MUSIC_SOURCES.ru.md](MUSIC_SOURCES.ru.md#d04-сохранение-музыкальных-настроек--2026-12-16).

Ограничения: старые ключи не содержали UID; их миграция относится к первому
активному пользователю слота. Уже потерянный старым кодом выбор не восстановить.
Точный физический сценарий исходного дефекта не трассировался.
На Pixel 8 нужны force-stop/restart сразу после Apply, account/slot switching,
legacy update, офлайн/ошибка записи, M05.5 при активном треке, FX/reset до первого
playback и проверка задержки синхронной записи. Host doubles не заменяют Android
lifecycle и hardware DSP. Android builds, push, CI и публикации не выполнялись.

## D03: Aurora Music Home — 2026-12-15

Локальная реализация поверх `82b1bd0a13a4ceb81e829662d1d1efa988f5cc2d`.
Версия повышена до `0.1.8 / 100008`. D04 и последующие стадии не начинались.

Home получил graphite Aurora hero «Моя волна», локальную статичную Canvas-графику,
видимые поиск/музыкальные настройки и compact раскрываемые recommendation controls.
Quick play показывает до шести реальных уникальных треков Recent/recommendations.
Недостающие данные не заменяются фиктивными. Добавлены compact track rows,
квадратные artwork cards и круглые artist cards. Recent, recommendations, artists,
releases, discovery, albums и playlists используют прежний MusicHomeRepository.
Успешно загруженные пустые секции скрыты; loading/error/retry сохранены.

Все card actions идут в прежние M04 queues и artist/album/playlist navigation
с currentAccount. Сохранены cache-first rendering, independent asynchronous loading,
artwork caching, cancellation/account guards, network recovery, quality selection.
Stable visible anchor сохраняется при появлении quick grid/секций выше него.
Ошибки/resolving показывает M04; невалидный selection получает feedback.
Recommendation engine не перестраивался, источники и ranking не менялись.

Механика M05.5 select/apply/cancel сохранена. Энергия следующей волны доступна через
native SeekBar с touch/keyboard/TalkBack; значения используют существующий engine.
FM-декорация с вымышленной частотой удалена. Unsupported controls не добавлены.
Text labels RU/EN/ru-RU, SP typography, accessibility headings и описания действий,
native pressed surfaces, font-scaled card heights и single-column quick grid
для крупных шрифтов/узких экранов добавлены. Сохранены opaque mini-player,
нижний scroll clearance, Telegram navigation и оригинальные icons. Side insets
учитывают system bars/cutouts. D02 presets/custom/dynamic обновляются без restart.

Новые layout/surface helpers находятся в SoundGramDesignTokens; AuroraWaveView
не использует network, audio sampling, animation timers или внешние изображения.
Описание UI/data/queue contracts добавлено в `docs/MUSIC_SOURCES.ru.md`.
SEC01, D01, эффекты, прокси, updater и постоянная подпись сохранены.

Host: Home — 295 проверок, включая шесть grid actions, queue selection, section
visibility, scroll anchor, account isolation, artwork и localization. Appearance —
625 + 3 restore, включая geometry и palette update статичной графики. Wave —
54 + 22 history + 14 failure + 29 queue; M05.5/UI/RU/EN — PASS. Music source — 73,
YouTube — 107, reliability — 74, caching — 38, performance/diagnostics — 52,
quality — 37 + 2 restore; routing — 146 проверок (12 комбинаций), TLS/callbacks.
SEC01 migration/push/VoIP/reference checks и D01
resource/branding checks — PASS. Java syntax и `git diff --check` — PASS.

Остаётся физическая приёмка Pixel 8: реальные taps/ripples/navigation, холодный
cache/offline/recovery, first playback/failure feedback, очередь, scroll restoration,
M05.5 без interruption, D02 palettes/light/dark, TalkBack/keyboard, крупный шрифт,
portrait/landscape/cutouts и mini-player clearance. Host doubles не подтверждают
Android rendering или performance. Android build, push/merge, CI dispatch/polling,
публикации и releases не выполнялись. Пользовательские docs/design не включены.

## SEC01: targeted privacy cleanup — 2026-12-15

Локальная реализация поверх `7ffcfa87d255c502af8a9e0d319890a0921025a3`.
Версия остаётся `0.1.7 / 100007`. D03 не начинался.

Статически подтверждены автоматические Firebase Analytics startup/login events
с Telegram ID, build_version и has_account. Удалены отправки и Analytics SDK.
В AppHockeyApp удалены Crashlytics SDK/plugin, отправка exceptions и привязка
Telegram ID/username к device/build fields. Manifest отключает analytics,
advertising ID collection, crash collection и BigQuery delivery metrics.
Firebase Messaging/Installations, push token registration и google-services
сохранены. Firebase datatransport/AppIndexing не классифицировались как tracking
только по названию и не удалялись.

Удалён весь неиспользуемый NimarkoBanner package: HTTP к
`banners.nimarkogram.app`, controller, renderer, polling, upload/auth/settings,
cache/index/status pipeline и эксклюзивный NimarkoInlineAuth. В базе нет вызовов
banner-классов из других пакетов. Код реализовывал фоны профиля с модерацией;
рекламное назначение и активный runtime-трафик не подтверждены. Удалены оставшиеся
settings/search IDs, 758 banner-строк из 67 XML и Crashlytics keep-resource.
Translation apply tool не восстанавливает retired banner keys из offline catalogs.
Промо/announcement-замены Velora нет. Telegram banners, notices и уведомления
сохранены. Других upstream рекламных endpoints в проверенных цепочках не найдено.

`InheritedPrivacyCleanup` очищает прежние banner preferences с токенами и
app-owned banner files на global queue. Он удаляет только известный placeholder
в общей cache-папке, не обходит symlinks и не затрагивает пользовательские оригиналы,
музыкальный кэш, push или D02 preferences. Ошибки локальны; следующая инициализация
повторяет попытку. Неизвестные plugin-файлы не удаляются по совпадению имени.

Удалены отдельные необязательные `help.saveAppLog` события Telegram: push token
timings, dual-camera device diagnostics и Premium preview usage. Registration,
CameraX, billing/purchase/preview flows и совместимые method signatures сохранены.
VoIPDebugToSend больше не отправляет JSON/gzip logs по серверному need_debug;
constructor/push/done APIs, call engine/state и локальные файлы сохранены.
FileLog, crash/music/WS/push diagnostics остаются локальными; пользовательские
экспорт и копирование сохранены. Protocol schemas не удалялись.

Инвентаризация адресов, назначения, категорий данных, условий запуска, удалённых
интеграций и неопределённостей: [EXTERNAL_NETWORKS.ru.md](EXTERNAL_NETWORKS.ru.md).
Сохранены providers/import fallbacks, GitHub updater и постоянная подпись,
Telegram/icons/assets/Credits/GPL, WS/CF/DoH infrastructure, TLS verification и
пользовательские routing restrictions. D01–D02, M04, M05.5 и R017-FIX2 сохранены.

Host checks: SEC01 migration — 14 проверок, включая idempotency, token cleanup,
symlinks и retries; VoIP privacy — 2 assertions и compilation без network API;
production push method — 14 проверок; SDK/banner/reference
contracts — 2625 Java/Kotlin sources и 231 XML. Проверены translation filter RU/EN,
локальные diagnostics и push dependency/entry point. Security — 16 TLS/WS policy
assertions и manifest; WS diagnostics — 5 тестов; music routing — 146 проверок
(12 комбинаций). D01 resource/branding — PASS. D02 — 619 + 3 restore checks.
Home — 261; Wave — 54 + 22 history + 14 failure + 29 queue, M05.5 RU/EN/apply/cancel.
Local signing/setup — 6 тестов. Java syntax parse изменённых production files
и `git diff --check` — PASS.

Расширенный `tests/release/run.py` остановился на предварительном отсутствии
Android aapt2. Android compilation/packaging и Gradle не запускались; SDK не
устанавливался. Проверка GitHub discovery выполнена отдельно на JVM с offline
fixtures и локальными pinned JAR, без обращения к GitHub или загрузки APK.

Runtime-трафик приложения не наблюдался. Требуется device acceptance: upgrade
cleanup, cold-start/login без banner/analytics/crash sends, background push,
музыка/очередь/обложки/D02/M05.5, WS routing, звонки без debug uploads, updater
и explicit diagnostic export.
Остались неизвестны server-side retention функциональных SDK/relay/import services
и их фактические runtime hosts/payloads. Ранее переданные данные не отзываются.
Merged manifest/dependency graph требуют будущей разрешённой Android-проверки.
Push/merge/CI dispatch/polling/publication/release не выполнялись.

## D02: runtime design tokens Aurora для музыки — 2026-12-15

Локальная реализация поверх `38a9551cc24df96a8773be34be3ac338fd7fe6f7`.
Версия остаётся `0.1.7 / 100007`. D03 и последующие стадии не начинались.

Расширен существующий `SoundGramDesignTokens`, без переименования legacy API.
Чистый immutable `MusicPalette` задаёт dark graphite `#101116` / `#1C1E24`,
primary `#F5F5FA` / secondary `#9699AC`, семь точных accent presets, custom accent,
selection, границы, control colors, raw/on-accent/readable roles и subtle gradient.
Светлые поверхности наследуют Telegram theme с neutral fallback. Readable roles
проверяются на 4.5:1, control outlines — на 3:1; raw preset/custom не изменяется.
Определены spacing, radii, SP typography/font assets и animation duration tokens.
Полный краткий API-reference добавлен в `docs/MUSIC_SOURCES.ru.md`.

`MusicAppearanceView` встроен в существующий экран настроек музыки. Добавлены
RU/EN/ru-RU названия, preview swatches, persistent selection, штатный Telegram
ColorPicker с Apply/Cancel, appearance-only reset и opt-in artwork accent.
Три visual keys используют существующие `soundgram_style` preferences.
Dynamic accent использует только уже доставленную обложку мини-плеера/плеера,
событийный bounded average через существующий `calcBitmapColor`; без обложки
используется сохранённый preset/custom. Сэмплирование не происходит в draw loop,
дополнительных сетевых запросов и continuous background processing нет.

Цвета обновляют существующие View через Telegram `NotificationCenter`,
`ThemeDescription` с `save=false` и небольшие view-owned bindings. Подписки
удаляются при detach и восстанавливаются при attach; повторный bind не добавляет
наблюдателя. Палитра кэшируется до изменения конфигурации/темы. Глобальная Telegram
theme не записывается, screens/adapters/navigation не пересоздаются ради цвета.
Применены tokens к Home, общим controls, library/artist/album/playlist surfaces,
мини-плееру, существующему `AudioPlayerAlert`, EQ и экрану музыкальных настроек.
Canvas controls обновляют paint без изменения gesture/genre callbacks.

Artwork и image cache сохранены. Placeholder меняет собственную заливку без
повторного запроса изображения. Мини-плеер остаётся непрозрачным, включая legacy
`applyGlass` путь. При font scale 1 размеры Home/панели и отступы сохраняются;
для крупного шрифта добавлен запас высоты, SP размеры мини-плеера и соответствующие
scroll insets. Заголовок Home и shortcuts допускают рост текста. Структура Home,
очереди, recommendation algorithms, M05.5 Apply/Cancel/Next, audio quality,
proxy, updater и permanent signing не менялись. Telegram icons, Velora artwork,
D01 migration и пользовательские `docs/design` не затронуты.

Выполненные lightweight host checks без Android toolchain/build:

- `python3 tests/music/appearance_run.py`: PASS, 619 проверок palette/contrast,
  persistence, unknown preset fallback, custom/dynamic/reset, palette cache,
  runtime attach/detach/rebind, theme isolation, font sizing и 3 restore checks
  в отдельном JVM с file-backed preferences double. Компилируются пять production
  appearance/UI classes, проверяются native resource keys, picker API и RU/EN.
- `python3 tests/music/home_run.py`: PASS, 261 проверка wiring/artwork/queue,
  lifecycle/cache/SQLite и syntax. Обновлён только UI double для новых styling API;
  проверка непрозрачной панели подкреплена production palette test.
- `python3 tests/music/wave_run.py`: PASS, Wave 54, history integration 22,
  queue failure 14, preferences queue 29, M05.5 draft/apply/cancel и RU/EN.
- `python3 tests/music/run.py`: PASS, sources 73, YouTube 107, reliability 74,
  caching 38, diagnostics/performance 52, quality 37 + restore 2.
- `python3 tests/icons/check_resources.py`: PASS, 33 XML, 17 aliases, notification
  wiring и 10 Velora PNG. `check_branding.py`: PASS, 4279 source/XML файлов;
  сохранены hash fixtures 171 Telegram / 18 Velora / 88 ambiguous/shared resources.
- Полный Java syntax parse 15 изменённых/новых production файлов: PASS.
- `git diff --check`: PASS.

Остаётся Pixel 8 acceptance: все presets в light/dark, custom Apply/Cancel/reset,
сохранение после завершения процесса/reboot, dynamic on/off с cached/remote/missing
artwork, смена Telegram theme, отсутствие stale colors после возврата по stack,
scroll position и выбранные фильтры. Во время смены оформления проверить
воспроизведение/очередь/позицию, мини-плеер и полный player, TalkBack, font scale
100–200%, clipping и insets. Повторить R017-FIX2 taps/artwork/loading/error и
M05.5 просмотр/Cancel/Apply/естественная граница/Next/Pause/Stop.
Host doubles не подтверждают Android rendering, platform resource linking,
ColorPicker/PackageManager или измеренную производительность устройства.
Новые зависимости, Android builds, push/merge, CI dispatch/polling и публикации
не выполнялись.

## D01: удаление подтверждённого визуального брендинга SoundGram/NekoGram — 2026-12-15

Локальная работа поверх `e3ab484e4ad576fd098381dee5279be5403eaed1`.
Версия остаётся `0.1.7 / 100007`. Изучены drawable/mipmap, векторы, density/API
варианты, adaptive icons, assets/raw, launcher aliases, notification wiring,
settings badge и day/night splash themes. Для классификации использованы
изображения, vector paths и ссылки ресурсов, а не только имена файлов.

Подтверждённый знак SoundGram — скрипичный ключ с самолётиком — удалён из
243 файлов ресурсов:

- 198 файлов девяти семейств: Cosmos, Matrix, Neon, Sunset, Emerald, Midnight,
  Gold, Crimson и неиспользуемый Lavender, включая все пять плотностей,
  foreground/background, обычные/круглые и adaptive launcher resources;
- 28 файлов прежней Classic: branded `ic_launcher`, round, foreground,
  background и monochrome, включая отдельный drawable foreground vector;
- 15 density-файлов `neko_notification`, `nagram_notification`,
  `nagramx_notification`: несмотря на разные имена, они содержали тот же
  скрипичный ключ SoundGram;
- неиспользуемый `soundgram_logo.png` и `ic_soundgram_badge.png`.

Badge существующего экрана proxy заменён на утверждённый `velora_notification`
с tint темы для читаемости на светлом и тёмном фоне.
Сетевые, subscription, proxy и routing операции экрана не менялись. RU/ru-RU
заголовок `NekoSettings` исправлен с «Настройки SG» на «Настройки Velora».
Для пяти сохранённых вариантов Telegram добавлены отсутствовавшие локальные
RU/ru-RU подписи. Остальные переводы, Credits и source acknowledgments сохранены.

Удалённые варианты скрыты из выбора. Enum identifiers и старые component names
сохранены для совместимости. Их launcher aliases сразу используют V Fusion и
валидную Velora splash theme, в том числе до обработки MY_PACKAGE_REPLACED.
Сохранённые enum names/alias keys, DEFAULT/BlueIcon/DefaultIcon,
Lavender/LavenderIcon и Solar/SolarIcon переходят на Velora. При отсутствии
preference учитывается явно включённый сохранённый вариант; retired aliases
не выбираются. Прежние PackageManager API 24–32 enable-first и API 33+ atomic
switch, rollback, startup/receiver reconciliation и shortcut rebinding сохранены.
Добавлен доступный `TelegramIcon` с оригинальным `icon_6` самолётом Telegram.
Ни один исходный Telegram launcher asset не заменён этим изменением.

Оригинальные `icon_2`–`icon_6` (Nox/Premium/Aqua/Turbo/Vintage), `_sa` layers,
`ic_launcher_dr`, самолёты/звезда Telegram, `notification`, `player`, Telegram
logo vectors, функциональные interface/navigation symbols сохранены.
SHA-256 regression fixtures из исходного `e3ab484e4` защищают 171 ресурс Telegram,
18 существующих ресурсов Velora и 88 спорных/общих ресурсов. Файлы standalone,
Credits, GPL LICENSE, attribution strings, third-party licenses, applicationId,
постоянная подпись, updater и музыкальная реализация не изменены.
Поиск точных SHA-256 копий удалённой графики в res/assets модулей не нашёл остаточных
копий. Удаление ресурсов не трактуется как удаление источников или авторства.

Неоднозначные/не относящиеся к подтверждённому SoundGram/NekoGram ресурсы
сохранены: Anime/Suno, `avatar_nimarkogram`, розовый `tg_splash_320` и
`icon_foreground`, standalone anime/plane artwork, `camera_icon_nimarkogram` (X),
Nagram/NagramX N-vectors и animation, общие unbranded backgrounds, `logo_avatar`
и Telegram `logo_middle`. Nagram не приравнивается к NekoGram. Отдельного
подтверждённого изображения NekoGram помимо старого `neko_notification` не найдено.
Storage paths, package/class names и legacy resource identifiers не переименованы.
Пользовательские `docs/design` и существующие Velora design assets не затронуты.

Лёгкие host-проверки:

- `python3 tests/icons/check_resources.py`: PASS, 33 XML, все 17 enum/alias
  identifiers, 10 Velora fallback PNG, resource/splash/notification wiring.
- `python3 tests/icons/check_branding.py`: PASS, 4275 Java/XML файлов на dangling
  branded references, отсутствие удалённых семейств, сохранность protected
  artwork, совместимые aliases и RU/EN resources.
- `python3 tests/icons/run.py`: PASS, 19520 проверок production controller на JVM,
  включая миграции всех девяти retired enums по имени/ключу/PM-only, старые
  Lavender/Solar preferences, API 24/32/33/37, повторный запуск, один launcher,
  ошибки переключения/миграции, безопасный retry, shortcut contents и notification mode.
- `python3 tests/music/home_run.py`: PASS, 261 проверка Home и Java syntax.
- `python3 tests/music/wave_run.py`: PASS, Wave 54, media history integration 22,
  queue failures 14, preferences queue 29, M05.5 draft/apply/cancel и RU/EN.
- Полный syntax parse `NekoWsProxyActivity.java` и `LauncherIconController.java`
  через `WaveSyntaxCheck.java`: PASS.
- Проверка сохранности attribution и `git diff --check`: PASS.

Ограничения: Android builds и физическая приёмка не выполнялись. Проверить Pixel 8:
обновление с каждой retired иконкой и без preference, MY_PACKAGE_REPLACED,
холодный старт/reboot, одну иконку в launcher, pinned/dynamic shortcuts,
переключение Velora/Telegram/Anime и standalone вариантов, светлую/тёмную splash,
themed icons, уведомления и proxy settings. Кэш launcher и immutable pinned
shortcuts требуют отдельной проверки устройства. Host fixtures не доказывают
Android manifest merge, resource linking или поведение PackageManager на телефоне.
Push, merge, CI dispatch/polling и публикации не выполнялись.

## R017-FIX2: исправления Music Home после Pixel 8 — 2026-12-15

Локальные исправления поверх `main` `930ae48624dfbadb5c18511f54c9206c94950ea0`.
Версия остаётся `0.1.7 / 100007`. Новая физическая приёмка ещё не выполнена.

Подтверждены следующие дефекты кода:

- `RecyclerListView.onChildAttachedToWindow()` отключает строки обычного
  `RecyclerView.Adapter`. Оба адаптера Home были такими; карточки теряли обработку
  нажатий. Лента и полки теперь используют существующий `SelectionAdapter`.
  Сохранены account/lifecycle guards, обработчики карточек и существующие экраны
  альбома, исполнителя и плейлиста. Треки используют прежний адаптер секции в
  очередь M04, включая выбор записи и переиспользование локального трека.
- Recently Played всегда получал пустую обложку. Теперь история передаёт metadata
  в существующий `athumb` resolver и image cache через общий метод `MessageObject`.
  Результат M04 с `coverUrl` раньше терялся: теперь обложка переносится в тот же
  stream message перед запуском. Готовая provider-обложка сохраняется, metadata
  lookup можно заменить найденной обложкой. Изменение только в памяти; формат
  хранения и audio/proxy policies не меняются. Home и плеер используют одинаковый
  цвет placeholder, если изображение отсутствует или провайдер недоступен.
- Переводы `sg_home_*` существовали только в `values-ru-rRU`; locale `ru` получал
  английский fallback. Добавлены те же переводы в `values-ru`, проверяется равенство
  RU/ru-RU и полнота ключей EN/RU.
- Фон мини-плеера использовал glass/blur и пропускал содержимое ленты. Общий
  мини-плеер теперь имеет непрозрачный фон темы с прежним радиусом и геометрией.
  Заголовок секции допускал две строки при фиксированных 32 dp; высота теперь
  определяется текстом с прежним минимумом 32 dp, что устраняет это ограничение.

M04 уже показывает поиск потока, timeout/unavailable/network error. Эти пути
сохранены и проверены; дополнительно отказ `setPlaylist()` показывает ошибку.
Проверены существующие начальный нижний padding и обновление inset после system
bars: они учитывают фиксированную навигацию и мини-плеер. Формулы не изменены.
Жанровые шкала, быстрые кнопки и Apply/Cancel не изменены. Алгоритмы рекомендаций,
история прослушиваний, качество, сетевые маршруты и M05.5 переходы не изменены.

Host-проверки без Android builds:

- `python3 tests/music/home_run.py`: 261 проверки Home, включая 8 секций × 4 типа
  карточек после attach, навигацию, изоляцию аккаунта, artwork/placeholder,
  построение очереди, SQLite/cache/lifecycle и RU/EN; разбор 4 production Java файлов.
- `python3 tests/music/run.py`: sources 73, YouTube 107, reliability 74,
  caching 38, performance/diagnostics 52, quality 37 + restore 2; PASS.
  Добавлены проверки доставки artwork из M04 и видимых resolving/error сообщений.
- `python3 tests/music/wave_run.py`: Wave 54, history integration 22,
  queue failure 14, preferences queue 29, UI draft/apply/cancel и RU/EN; PASS.
- `python3 tests/music/history_run.py`: history 39 + restore 6 + fresh 2,
  preferences 90 + restore 3, SQLite migrations/persistence; PASS.
- `git diff --check`: PASS. Первоначальная ошибка общего music suite была
  отсутствующим новым методом в host double; double использует production-метод,
  повторный suite завершился успешно.

На Pixel 8 остаётся проверить реальные тапы и переходы всех полок, запуск/Next
очереди выбранной секции, artwork истории и мини-плеера при холодном/тёплом cache
и отказе сети, сообщения ожидания/ошибки, RU/EN с locale `ru` и `ru-RU`.
Проверить читаемость панели в обеих темах, последние карточки над навигацией,
scroll/insets, крупный шрифт и жанровые controls. Повторить M05.5:
просмотр/Cancel без прерывания, Apply с подготовкой, переход на естественной
границе/Next, Pause и Stop. Host doubles не подтверждают Android touch dispatch,
рендеринг, доступность внешних изображений или воспроизведение на устройстве.

Локальный коммит содержит только R017-FIX2; пользовательские файлы `docs/design`
не включены. Android builds, push, CI dispatch, публикации и M06/M07 не выполнялись.

## R017: Velora 0.1.7 / 100007 для приёмки — 2026-12-05

Подготовлен universal acceptance-кандидат с накопленными M03–M05.5
из `feature/music-home`, исходный HEAD `659dbe39dd8d3621cac70282a862ec33bd7d1e88`.
Версия в `gradle.properties`: `0.1.7`, code `100007`.
RU/EN release notes: `release/notes-v0.1.7.md`.

Включены музыкальная главная с изоляцией аккаунтов, общая каталожная очередь,
персонализация и разнообразие Волны, bounded recovery при ошибках/смене маршрута,
режимы качества, кэш metadata, буферизация, подготовка YouTube descriptors,
opt-in TXT diagnostics и Apply/Cancel жанра без немедленного прерывания записи.
Доступность аудио и форматов ограничена providers; Deezer остаётся каталогом.
Нового persistent audio cache, offline downloads, gapless или гарантии HQ/Lossless нет.
Измеренного ускорения startup на устройстве не заявлено.

`origin/main` после fetch — `b0b9dee88`; он является предком музыкального HEAD.
Все восемь накопленных музыкальных коммитов и upstream-изменения сохраняются.
Локальный `main` содержал старый Wave-1 `8e5137e25`: все десять его code/test blobs
совпадают с перенесённым `3992d57b2`, уже входящим в историю кандидата;
старый текст статуса также сохранён. Merge `411f6318e` сохраняет эту дополнительную
родительскую историю с деревом, идентичным проверенному `659dbe39d`.
История не переписана. Интеграция не меняет реализацию музыки;
завершённые music host suites повторно не запускались.

Проверен существующий `.github/workflows/android-release.yml`:
ручной `workflow_dispatch` из `main`, `abi=universal`, GitHub-hosted runner,
checkout точного `github.sha`, protected environment `velora-release`, прежний
постоянный ключ, certificate pin и applicationId. Workflow загружает APK и
`stable-build.json` в GitHub Artifacts на 7 дней и не создаёт GitHub Release.
Публикация остаётся отдельным ручным `publish-existing-release.yml`.
Signing infrastructure, Telegram, proxy и updater не изменены.

Состояние в этом подготовительном коммите: кандидат готов к интеграции в `main`,
push и ручному dispatch точного отправленного коммита; факт dispatch сообщается
отдельно после ответа GitHub. Успех Android CI, наличие APK и физическая приёмка
пока не подтверждены. После dispatch workflow не ожидается и не опрашивается.
Локальные Android builds не запускались. Публичный Release не публиковался.

Для приёмки установить APK поверх 0.1.6 без удаления приложения и проверить
сохранение данных/авторизации, Telegram, proxy, updater, EQ, очередь, жанры,
Pause/Next/Stop, recovery и фон. Матрицы Wi-Fi/mobile/VPN/proxy, измерения
startup/memory/traffic и M05.5 regression приведены в `docs/MUSIC_SOURCES.ru.md`.
Диагностику включать явно в настройках музыки и экспортировать TXT после сценария.
M06/M07 не начинались. Пользовательские файлы `docs/design` исключены.

## M05.5: выбор жанра без прерывания Волны — 2026-12-05

Локальная реализация продолжает `feature/music-home` от `cc330e8cd`.
Исправлена причина дефекта версии 0.1.6: шкала жанров больше не вызывает
сохранение жанра, Pause и немедленную замену Wave-сессии при просмотре.
Шкала/быстрые кнопки меняют черновик; существующие диалоги сохраняют локальный выбор.
Apply/Cancel и статусы подготовки/готовности локализованы RU/EN.
Сохраняются только подтверждённые настройки в прежних account-scoped preferences.

После Apply отдельная ожидающая сессия использует прежние seeds/ranking/resolver
и подготавливает первую запись без изменения текущего трека, позиции и очереди.
Готовность не вызывает автозапуска. Активная Wave-очередь меняется на естественной
границе или по Next, когда подготовка завершена. До готовности работает старая очередь.
При Pause трек остаётся на своей позиции. При Stop жанр подтверждается без запуска;
готовая очередь используется при явном Play Волны. Telegram/другие очереди не перехватываются.
Crossfade Волны откладывается на границе ожидающего перехода; настройка и EQ сохранены.

Один pending seed worker/одна queued задача, один ожидающий manager, deadline 60 секунд.
Повторный Apply того же жанра переиспользует подготовку; новый Apply отменяет старую.
Ошибка/пустой ответ сохраняют активную сессию. Stop, смена очереди/аккаунта и user ID
защищают от поздних ответов. Skip/completion адресуются прежнему session ID;
просмотр, выбор, Apply и Cancel не дают отрицательных preference-сигналов.

Host: Wave lifecycle 54; history adapter 22; manager failure/activation 14;
recommendation preferences 29; Home 81; sources 73; YouTube 107; reliability 69;
cache 38; performance/diagnostics 52; quality 37 + restore 2; routing 146/12 сочетаний.
SQLite history/preferences, production syntax, UI wiring, RU/EN и diff также проверены.
Физическая регрессия 0.1.6 известна со слов владельца; исправление требует device acceptance.
Сценарии и ограничения описаны в `docs/MUSIC_SOURCES.ru.md`, M05.5.
Android builds, CI, push, merge и release не выполнялись. M06/M07 не начинались.

## M05.4: производительность и диагностика музыки — 2026-12-05

Локальная реализация продолжает `feature/music-home` от `a53c394ee`.
Строгий YouTube fallback отбрасывает неподходящие search metadata до player-запросов.
Неизвестная длительность всё равно проверяется по descriptor; quality/matching сохраняются.
HTTP 429/503 сразу включают прежний provider cooldown; route epoch сбрасывает его.
Next-track preparation пропускает готовые descriptors и охлаждённый provider.
Число сетевых workers не увеличено; новых проб доступности и audio-body downloads нет.
Общий metadata HTTP helper ограничивает response body 2 МиБ.
Timeouts не сокращены без подтверждения на устройстве.

В настройках музыки добавлены opt-in diagnostics, TXT через системный выбор файла
и ручная очистка. По умолчанию выключены. Журнал приватный, до 64 КиБ,
один асинхронный writer и очередь 128 задач; overflow виден в `dropped`.
Записываются только фиксированные события, категории маршрута и числовые значения.
URL, credentials, account ID, названия треков и содержимое сообщений исключены.
Измеряются catalog/source resolution, HTTP open, первые bytes, buffering,
первый audio playout; формат/bitrate/quality, failures/cooldown, cache и preparation.
DNS/TCP/TLS внутри open отдельно не измеряются. Device-visible startup не подтверждён.

Host: sources 73; YouTube 107; reliability 69; cache 38; quality 37 + restore 2;
Home 81; routing 146 проверок/12 сочетаний; Wave и SQLite history/preferences.
52 performance/diagnostics проверки подтверждают timings, ограничения, redaction,
отмену, cooldown/route invalidation и количество player-запросов.
Синтаксис production Java, callbacks, TXT/cleanup, RU/EN и diff проверяются локально.
Инструкция диагностики и матрица физических измерений — `docs/MUSIC_SOURCES.ru.md`, M05.4.
Все device-ячейки помечены «не измерено». Измеренного ускорения не заявлено.
Android builds, CI, push, merge и release не выполнялись.
M05.5, M06, lyrics и offline downloads не начинались.

## M05.3: кэш музыки и буферизация — 2026-12-05

Локальная реализация продолжает `feature/music-home` от `0284e2e6a`.
Home показывает account-scoped снимки до фонового обновления; TTL 6 часов,
общий private disk cache 2 МиБ/32 записи, length/version/CRC и atomic replace.
Deezer search/metadata имеют RAM TTL 5/30 минут, лимит 2 МиБ/128 ответов
и request deduplication. YouTube RAM descriptors объединяют одинаковые запросы,
сохраняют expiry/network guards и не записывают signed playback URL на диск.
RU/EN-кнопка очищает только музыкальные metadata/descriptors вне UI thread.
Generation защищает от повторной записи после очистки; storage pressure отключает disk writes.

SG_STREAM HTTP использует прежний Media3 LoadControl с bounded RAM target
1–4 МиБ и 15–30 секундами по quality mode и измеренному budget M05.2.
Параметры выбираются между треками; recovery M04/M05.1/M05.2 сохраняет seek position.
Бесполезный HTTP Range-префетч заменён подготовкой metadata следующего YouTube ID
за последние 20 секунд. Metered, Data Saver, power-save/idle и нехватка места запрещают её.
Queue/order, Pause/Stop и сеть отменяют подготовку; поздние ответы не попадают в cache.
Artwork и Telegram FileLoader переиспользуются; EQ, история и offline-файлы сохраняются.

Новый disk audio cache/audio-body prebuffer для HTTP providers не включён:
существующие adapters не устанавливают право долговременного хранения аудио.
Audius/Hitmos остаются на прежних актуальных responses и playback RAM buffers.
Deezer остаётся metadata catalog. Это не offline downloads и не gapless playback.
Подробности и device acceptance: `docs/MUSIC_SOURCES.ru.md`, раздел M05.3.

Локальные host-проверки: cache/buffer/prefetch 38; YouTube 107; sources 73;
reliability 69; quality 37 + restore 2; home 81. Сохранённые Wave/history/preferences
и routing checks всех 12 сочетаний M05.1 также прошли локально.
Android build, CI и live/device проверки не запускались. Реальные startup/memory,
батарея, Media3 buffering и ограничения провайдеров требуют device acceptance.
M05.4, M05.5 и M06 не начинались. Push, merge и release не выполнялись.

## M05.2: качество звука и адаптивный выбор — 2026-12-04

Изменения локально продолжают `feature/music-home` от `54cf7e398`.
В существующие настройки музыки добавлены Auto (по умолчанию), Maximum
и Data Saver с RU/EN-локализацией. Режим хранится в прежнем SoundGramConfig;
перезапуск восстанавливает выбор, сброс возвращает Auto.

YouTube adapter выбирает оригинальные пригодные AAC-LC MP4/Opus WebM
по реальным metadata player response. Учитываются audioQuality и эффективность
codec; bitrate не является единственным критерием. Cache хранит доступные форматы,
а открытый DataSource закрепляет представление и защищает байтовые смещения.
Auto использует реальные Media3 bytes/time, запас bandwidth, повторную
буферизацию/ошибки и hysteresis 90 секунд перед повышением качества.
Maximum не ограничивается бюджетом Auto; Data Saver выбирает меньший известный bitrate.

При длительной буферизации/повторных ошибках Auto может открыть меньший
доступный формат через прежний recovery M04/M05.1. Очередь, запись и позиция
сохраняются; новый decoder выполняет seek. Лимит трёх recovery и защита
от старых сети/user ID/сессии Волны/записи сохраняются. Здоровый трек не меняет
представление при обновлении настроек или скорости; повышение происходит между треками.

Текущие Audius и Hitmos adapters дают по одному пригодному потоку без лестницы
качества. Deezer остаётся каталогом; его preview не используется как полное аудио.
Для этих путей режим не создаёт отсутствующие форматы и не обещает адаптивность.
Плеер показывает известные codec/bitrate/sample rate из decoder и реально выбранного
YouTube-представления. Неизвестные поля скрыты, HQ/Lossless не заявляются.
Нового transcoding, resampling, DSP, providers, движков и зависимостей нет.
Telegram, proxy, updater и прежние playback paths не перестраивались.

Host PASS:
- `tests/music/run.py`: 73 M1 + 99 M2 + 69 reliability + 37 quality + 2 quality restore;
  реальные selection/cache, metadata, byte-offset guards, adaptive recovery,
  позиция, hysteresis, unknown/single formats, persistence между JVM и отмена;
  Java syntax, RU/EN XML и measured bandwidth wiring PASS.
- `tests/music/home_run.py`: 69, production JVM/SQLite/lifecycle/syntax/XML PASS.
- `tests/music/wave_run.py`: 30 + 18 + 9 + 29, wiring/syntax/XML PASS.
- `tests/music/history_run.py`: 47 истории + 93 предпочтений, SQLite/migration/restart PASS.
- `tests/music/network_run.py`: 146, все 12 сочетаний и routing/TLS wiring PASS.
- `git diff --check`: PASS.

`run.py`/`home_run.py` использовали локальный `VELORA_TEST_JSON_JAR` с прежним
проверенным SHA-256 org.json 20240303. Зависимости приложения не менялись.
Реальные capabilities текущих adapters, правила и приёмка описаны в
[MUSIC_SOURCES.ru.md](MUSIC_SOURCES.ru.md#m052-качество-аудио-и-выбор-представления).

Ограничения: проверялись управляемые HTTP/player responses и host-модели.
Живые представления, реальный Android bandwidth callback/decoder, слышимое качество,
UI, фон и системный audio output требуют проверки на устройстве. Codec efficiency
используется как эвристика выбора, без обещания определённого слышимого качества.
Прогрессивные файлы не поддерживают бесшовный ABR: необходимый переход использует
restart/seek. При единственном потоке режим не может изменить его bitrate.
M05.3/M06 не начинались. Android-сборки, CI, push, merge и публикации не запускались.
Пользовательские изображения `docs/design` сохранены вне коммита.

## M05.1: устойчивость музыкальной сети — 2026-12-04

Изменения локально продолжают `feature/music-home` от `1edefec26` перед 0.1.7.
Тип транспорта, VPN и proxy рассматриваются независимо. MusicNetworkHelper
применяет выбранный внешний SOCKS ко всем музыкальным HTTP-хостам и сохраняет
системный ProxySelector, если generic SOCKS не выбран. MTProto и встроенный WS
не используются как универсальные HTTP proxy. Отказ SOCKS не вызывает прямой
fallback; некорректная явно включённая SOCKS-конфигурация завершается ошибкой.
Android сохраняет контроль VPN, lockdown, per-app routing и системного HTTP proxy.
Глобальное отключение TLS-проверок в HTTP-фабрике VideoPlayer удалено.
Proxy credentials ограничены запросами к настроенному proxy endpoint.

Переиспользуются connectivity receiver/default NetworkCallback ApplicationLoader.
Смена default network, capabilities, link properties, blocked status и proxy
обновляет музыкальное поколение маршрута после debounce 500 мс.
Ответы прежнего поколения не запускают playback и не меняют provider cooldown.
YouTube cache обновляет URL после смены маршрута даже до истечения URL.

M04 recovery расширен на HTTP-треки активной Волны. Очередь, объект записи,
жанр и временная позиция сохраняются. Потеря сети переводит playback в отменяемое
ожидание до 45 секунд через прежний MusicPlayerService. Здоровый поток не
перезапускается; зависший поток после смены сети проверяется через 1,5 секунды.
Поздний отказ старого сокета также учитывает исходное поколение маршрута.
Сначала допускается повтор той же записи, затем применяется существующий
ограниченный fallback со строгим сопоставлением. Лимит трёх автоматических
восстановлений не обнуляется сетевыми переходами; resolver ограничен 45 секундами.
Pause/Stop, другая запись, аккаунт и сессия Волны защищены от позднего запуска.
Локальные/Telegram-файлы и Cast сохраняют прежние пути.

После двух временных отказов существующий провайдер получает cooldown 30 секунд.
Учитываются транспортные IOException и HTTP 408/429/5xx. Отмена, TLS-отказ и
HTTP 401/403/404 не считаются временными сетевыми отказами. Другие провайдеры
продолжают работу; смена маршрута сбрасывает прежний cooldown.
Общий HTML-клиент больше не повторяет тот же запрос под разными именами маршрута.
Радио/relay ограничивают время чтения, размер ответа и учитывают отмену.
Telegram proxy, updater и декодирующий движок не перестраивались.
Новых провайдеров, зависимостей и сервисов нет. M05.2/M06 не начинались.

Host PASS:
- `python3 tests/music/network_run.py`: 146 проверок, все 12 комбинаций,
  системный proxy, blocked/lost/restored, credentials, запрет direct bypass;
  настоящий MusicNetworkHelper с Android doubles, callback/TLS wiring PASS.
- `tests/music/run.py`: 73 M1 + 99 M2 + 69 reliability; проверены cooldown,
  независимость источников, сетевые переходы, позиция, Wave recovery, отмена,
  лимиты, поздние ответы и cache; Java syntax всех затронутых callers PASS.
- `tests/music/home_run.py`: 69, production JVM/SQLite/lifecycle/syntax/XML PASS.
- `tests/music/wave_run.py`: 30 + 18 + 9 + 29, wiring/syntax/XML PASS.
- `tests/music/history_run.py`: 47 истории + 93 предпочтений, SQLite/migration/restart PASS.
- `git diff --check`: PASS.

При первом повторном запуске host-тестов Maven TLS-загрузка JAR завершилась
таймаутом. Финальные `run.py`/`home_run.py` выполнены с `VELORA_TEST_JSON_JAR`:
локальная копия прежнего org.json 20240303 проверена прежним SHA-256.
Это поддерживаемый необязательный путь host-harness, без зависимости приложения.

Матрица и протокол физической приёмки всех 12 сочетаний приведены в
[MUSIC_SOURCES.ru.md](MUSIC_SOURCES.ru.md#m051-устойчивость-сети-перед-017).
Физические проверки пока не выполнены. Host-модели не подтверждают Android
VPN/ConnectivityService, SOCKS handshake/PAC, DNS, реальные каталоги/CDN,
decoder, foreground lifecycle и фоновое воспроизведение. Блокирующий HTTP может
дожить до timeout после отмены; его поздний результат отбрасывается.
После исчерпания recovery/ожидания требуется ручной запуск. Пустая выдача
некоторых адаптеров по-прежнему не различает все внутренние причины отказа.
Android-сборки, CI, push, merge и публикации не запускались. Изображения
пользователя в `docs/design` сохранены вне коммита.

## M05 / Wave-2C: персональные рекомендации — 2026-12-04

Изменения локально продолжают `feature/music-home` от `80a6b7893`.
WavePreferences и WaveQueueManager обеспечивают разнообразие исполнителей
при холодном старте, исследовательский выбор неизвестных артистов и мягкий
приоритет новых треков относительно двухчасовой подтверждённой истории.
Между сессиями хранится ограниченная временная память подготовленных рекомендаций
по стабильному Telegram user ID. Недавние треки остаются пригодными для малого пула.
Начальная жанровая/плейлистовая выдача перемешивается; жанровый фильтр,
явный выбор жанра, соотношение пулов и защита поколений сохраняются.

MusicHomeRepository использует существующее ранжирование Wave для radio-кандидатов,
меняет подтверждённые seed и состав полки при обновлении. Без истории или radio
используется прежний Deezer chart с сохранением catalog ID. При сбое сохраняется
последняя пригодная полка аккаунта. Добавлена полка похожих исполнителей
по Deezer related. Релизы предпочитаемых артистов требуют совпадения имени
и реальной даты за последние 90 дней; сохранён editorial fallback.
Локальное обновление истории не вызывает сетевой загрузки похожих исполнителей.

Схема истории, веса событий и порог трёх сигналов персонального ранжирования
сохранены. Подготовка и показ рекомендаций не записывают прослушивание.
Механизмы playback resolution M04, Telegram, proxy, updater и фонового
воспроизведения не изменены. Новых providers, сервисов и зависимостей нет.
Подробные правила и ограничения: [MUSIC_HISTORY.ru.md](MUSIC_HISTORY.ru.md#m05--wave-2c-разнообразие-и-персональное-открытие-музыки).

Host PASS:
- `python3 tests/music/home_run.py`: 69 проверок, включая холодный старт,
  обновление состава, provider ID, похожих артистов, релизы и поздний refresh;
  production JVM compilation, SQLite, lifecycle, syntax и RU/EN XML PASS.
- `python3 tests/music/wave_run.py`: 30 + 18 + 9 + 29 проверок;
  последовательные сессии, аккаунты, малые пулы, жанр, отмена; wiring/syntax/XML PASS.
- `python3 tests/music/history_run.py`: 47 проверок истории + 93 предпочтений;
  настоящая SQLite, migration/restart, затухание и истечение подавления повторов PASS.
- `python3 tests/music/run.py`: 73 M1 + 99 M2 + 39 M04, syntax PASS.
- `git diff --check`: PASS.

Ограничения: HTTP-провайдеры проверены управляемыми ответами. Качество выдачи,
живые каталоги, реальные потоки, Android lifecycle и фон требуют проверки
на устройстве. Разнообразие зависит от пула и результатов resolver; одноимённые
артисты могут совпасть при проверке имени. Даты релизов и первые 24 альбома
ограничивают полноту персональной полки. Временная память рекомендаций не является
новой постоянной историей. Android-сборки, CI, push, merge и публикации не запускались.
Пользовательские изображения `docs/design` сохранены вне коммита.

## M04: поиск и надёжность воспроизведения — 2026-12-04

Изменения локально продолжают `feature/music-home` от `8d2d550b3`.
Единый поиск сохраняет треки Deezer как каталожные записи без preview-аудио,
наряду с прежними Hitmos/Audius/YouTube, исполнителями и альбомами.
Идентичность трека определяется стабильным video ID, точным URL источника
или Deezer catalog ID. Одинаковые названия не служат основанием удалить трек;
версии/исполнители и query-параметры URL сохраняются.
Запросы имеют отменяемые handles, ограниченную очередь исполнения и защиту
по поколению, запросу и стабильному Telegram user ID. Начальные/добавочные
ответы проходят одинаковую проверку. Показаны поиск, каталожная доступность,
пустой результат/недоступный каталог, отсутствие сети и таймаут.

Очереди поиска и главной теперь используют полный снимок выбранного списка
или полки, включая записи без аудио-URL. Сохраняются выбранный элемент,
порядок и известные provider IDs. Очереди альбомов/артистов и плейлистов
используют тот же механизм запуска; отдельные потоки разрешения после клика
в профилях убраны. Каталожные записи получают стабильный document ID
и не обращаются к прежнему кэшу файла `0.mp3`.
Позднее обогащение подготовленных строк проверяет полные метаданные и длительность,
не заменяя иной уже выбранный источник или активное разрешение плеера.

В `MediaController` добавлен ограниченный адаптер для `SG_STREAM` вне Волны/Cast:
пустая ссылка разрешается перед созданием аудиоплеера; при ошибке HTTP-аудио
проверяются существующие резервные источники. Запрос имеет дедлайн 45 секунд;
на одну выбранную запись допускаются максимум три автоматических восстановления.
Сначала один раз обновляется преждевременно отозванный YouTube-ресурс,
затем исключается отказавший источник. Обычное обновление истёкших YouTube URL
остаётся в прежнем datasource/cache. Точное сопоставление по исполнителю,
названию и длительности не снимается ради fallback.
Смена трека, аккаунта, остановка/пауза и отмена запуска защищают от поздних
результатов. HTTP-вызов старого запроса может дожить до таймаута адаптера,
но не получает права запустить устаревший трек.

Восстановление меняет только временный `attachPath` существующего объекта очереди.
Сохраняются очередь и временная позиция; новый decoder сам выполняет seek,
байтовые смещения между разными аудиоисточниками не переносятся.
Техническое восстановление не записывает ложные skip/completion.
На время разрешения используется существующий `MusicPlayerService`:
BUFFERING, foreground-уведомление и loading-текст мини-плеера.
Движок декодирования, Telegram-файлы, прокси и алгоритмы Волны не заменялись.

Host PASS:
- `tests/music/run.py`: 73 M1 + 99 M2 + 39 новых проверок идентичности,
  источников, общего поиска, отмены/deadline, обновления ресурса и извлечённого
  production-адаптера MediaController; Java syntax PASS.
- `tests/music/home_run.py`: 40 проверок, включая полный снимок очереди,
  выбранный элемент, порядок, provider ID и запрет локальной подстановки
  другого аккаунта; production JVM compilation, SQLite, lifecycle и RU/EN XML PASS.
- `tests/music/wave_run.py`: 30 + 18 + 9 + 21, wiring/syntax/XML PASS.
- `tests/music/history_run.py`: 47 истории + 86 предпочтений, настоящая SQLite,
  migration/restart и wiring PASS. `git diff --check` PASS.

Ограничения: HTTP/каталоги проверялись управляемыми ответами, не живой сетью.
Android-классы интеграции проверены синтаксически и извлечёнными host-адаптерами,
а не Android-компиляцией. Media3/аудиовыход, настоящий foreground lifecycle,
кнопки уведомления, пауза/Next во время загрузки, seek после fallback,
восстановление без сети и переходы между аккаунтами требуют приёмки на устройстве.
История сохраняет прежнюю схему: исходный provider ID/URL в ней отсутствует.
Поэтому при отсутствии локальной записи возможен только строгий повторный поиск
по достаточным метаданным; точное восстановление исходной записи не гарантируется.
Если адаптер вернул пустую выдачу, отсутствие совпадения и его внутренний сетевой
сбой не всегда различимы. Новые каталожные треки при Cast не запускаются;
прежние Cast-пути и Волна остаются вне нового recovery.
Push, merge, CI, опрос Actions, публикация и локальные Android-сборки не выполнялись.

## M03: музыкальная главная — 2026-12-04

Локальная ветка `feature/music-home` основана на актуальной `origin/main`
`b0b9dee88` с интеграцией M02. Первая музыкальная вкладка теперь «Главная»;
библиотека остаётся второй. При просмотре чужой библиотеки сохраняется прежний
вход в библиотеку без загрузки личных подборок. В главной доступны:

- «Моя волна», быстрые жанры и раскрываемые прежние настройки жанра/настроения;
- недавние фактически начатые треки из истории Wave-2A;
- рекомендации InnerTube по подтверждённой истории и оценкам WavePreferences;
- датированные новинки и чарт Deezer при наличии корректного ответа;
- сохранённые альбомы, исполнители из истории, локальные плейлисты и быстрые переходы;
- существующие поиск, профили и мини-плеер. Закрытие поиска возвращает исходную вкладку.

Секции загружаются независимо в ограниченном worker pool. Один вертикальный
RecyclerView и горизонтальные полки переиспользуют ячейки; каждая полка содержит
не более 12 элементов. Сетевые данные обновляются при возврате не чаще раза
в минуту, локальные — не чаще раза в пять секунд; есть ручное обновление.
Ошибки секций имеют отдельный повтор. Пустые необязательные секции скрываются;
история и рекомендации показывают объяснение пустого состояния.
Данные и поздние ответы проверяются по Telegram user ID, поколению запроса
и экземпляру экрана. При уничтожении экрана отменяется его работа, не плеер.

Аудио разрешается только после выбора: существующий локальный/Telegram-трек
либо прежние источники, для известного video ID сначала YouTube.
Поздний результат не запускается после смены аккаунта, вкладки, поиска,
сессии Волны, нового воспроизведения или ухода с экрана.
Открытие главной и загрузка каталогов не заменяют очередь и не пишут историю.
При выборе нового трека главной используется отдельный контекст очереди
из одного выбранного трека; автоматическое воспроизведение всей полки не добавлено.

Host PASS: `tests/music/home_run.py` — 32 проверки production repository/view,
реальная SQLite, изоляция аккаунтов, персональные кандидаты, проверка дат,
пустые/ошибочные ответы, независимая ошибка секции, поздний ответ после смены
аккаунта, уничтожение экрана и освобождение workers. Новые Java-классы
скомпилированы на JVM с минимальными Android API doubles; изменённые Android-точки
проверены синтаксически, RU/EN XML проверены. `tests/music/wave_run.py` —
30 + 18 + 9 + 21 прежних проверок и syntax/wiring/XML PASS.
Android-сборка и проверка на устройстве не выполнялись.
Доступность новых каталожных запросов Deezer в сети Pixel 8 не подтверждена;
отсутствующие даты и недоступные каталоги не заменяются вымышленными данными.
История не хранит исходный URL/video ID: для отсутствующих в библиотеке
недавних треков требуется повторное разрешение по метаданным, без гарантии
исходной записи. Полные потоки, визуальное поведение, жесты, фон и аудиофокус
требуют функциональной приёмки на устройстве.

UX-референс — `HomeScreen.kt` Metrolist (GPL-3.0): секции, быстрые переходы,
продолжение прослушивания и прокручиваемые полки. Код, ресурсы и брендинг
Metrolist не переносились. Подробнее — в музыкальной документации.
Новые провайдеры, зависимости и Wave-2C не добавлены; прокси, updater,
движок воспроизведения, алгоритмы Волны и настройки сборки не изменялись.
Push, merge, публикация, локальные Android-инструменты и Actions не запускались.

**Уточнение состояния M02:** интеграция уже объединена в GitHub `main`
коммитом `b0b9dee88`; подписанная universal-сборка запущена:
[Actions 47348772377](https://github.com/AlekseyVinokurov/Velora/actions/runs/47348772377).
Её последний известный статус из предыдущей задачи — `in_progress`.
В M03 этот workflow не опрашивался; итог и наличие Artifact здесь не подтверждены.
Прежняя запись о блокере ниже относится к состоянию до разрешённого слияния.

## M02: интеграция музыкальных изменений — 2026-12-04

Ветка `feature/music-integration` создана от актуальной GitHub `main`
`db6b83ca2`. Последовательно перенесены Wave-1 (`8e5137e` → `3992d57b2`),
Wave-2A (`65decd1` → `35d7ff9c6`) и Wave-2B (`0517d61` → `1e97d5495`).
Единственный конфликт был в этом журнале; сохранены записи обеих веток.
В `main` интеграция не объединена. Wave-2C не начат.

Код прокси, Telegram-сети, уведомлений и updater сохранён из актуальной `main`.
Изменения `MediaController` ограничены интеграцией истории Wave-2A.
Источники M1/M2, порядок разрешения потоков, служба фонового воспроизведения
и оформление музыкального интерфейса сохранены. Изменения обработчиков UI
и строк состояния соответствуют перенесённому Wave-1; новый интерфейс не добавлен.
Подготовлена версия `0.1.6 (100006)` поверх `0.1.5 (100005)`;
applicationId и постоянный certificate pin не изменены.

Целевые host-проверки выполнены на интеграционной ветке:
`tests/music/run.py` — 73 проверки M1 и 99 M2;
`history_run.py` — 47 проверок истории и 86 предпочтений, включая SQLite/restart;
`wave_run.py` — 30 проверок сессий, 18 адаптера истории, 9 ошибок очереди
и 21 предпочтений очереди. Все PASS; Java syntax, wiring и RU/EN XML — PASS.
Эти проверки не исполняют Android-плеер и не подтверждают работу на устройстве.

**Блокер подписанного тестового APK:** существующий `android-release.yml`
разрешает job только для `refs/heads/main`; `scripts/build-stable.sh`
также требует ручного запуска из `main`. GitHub environment `velora-release`
имеет deployment branch policy только для `main` (проверено через GitHub API).
Сборка интеграционной ветки этим путём недоступна до отдельного решения
о защищённом процессе сборки ветки. Ограничения доступа к ключу не изменялись.
Android CI не запущен; APK/Artifact M02 отсутствуют. Локальные Android-инструменты
не запускались. GitHub Release не публиковался. Для полной приёмки M02
остаются облачная подписанная сборка и получение Artifact;
функциональная приёмка на устройстве выполняется отдельно.

Записи ниже описывают исторические этапы. Подготовка 0.1.5 уже объединена
в GitHub `main` коммитом `db6b83ca2`; прежнее указание «осталось объединить»
не описывает текущую базу интеграции.

## Подготовка Velora 0.1.5 (100005) — 2026-11-25

**Стадия: подготовка в ветке `release/prepare-v0.1.5`, НЕ опубликовано.**
Последний общедоступный stable — `v0.1.4 (100004)`.
В `gradle.properties` предложены `APP_VERSION_NAME=0.1.5` и
`APP_VERSION_CODE=100005`, applicationId и постоянная подпись не меняются.
Составлено краткое пользовательское описание `release/notes-v0.1.5.md`.
Обновлён путь выпуска в `docs/PUBLISHING.ru.md`.
Новая версия должна включать PR #3 (диагностика без ADB) и PR #4
(Cloudflare SNI и явно разрешаемый резервный WS/80).
Приёмка WS/80 на Pixel 8 зафиксирована ниже; другие операторы не проверены.

**Осталось:** согласовать и объединить подготовку в `main`; один облачный
GitHub Actions Android build с новой версией; убедиться, что Artifact
содержит подписанный `Velora-0.1.5-100005.apk` и правильный receipt;
проверить установку поверх 0.1.4 и основные функции; затем
**только по отдельному разрешению** выполнить ручную публикацию
`Publish Velora Release` по ID этой успешной сборки.
Обновление внутри установленной 0.1.4 появится только после публичного
`v0.1.5` с валидным `velora-release.json`. Не считать создание Artifact
релизом и не переиспользовать `100004`.

## Адаптивный Cloudflare для мобильных сетей — приёмка Pixel 8, 2026-11-25

**Фактически проверено на Pixel 8, Android 17** (отчёт
`velora-ws-proxy-diagnostics (1).txt`, предоставленный владельцем):
на мобильном интернете при включённом Cloudflare CDN защищённый маршрут
WSS/443 не подключился: `tls_ok=0`, `tls_fail=6` в последней сессии.
После ручного разрешения «Резервный WS/80 без TLS» отчёт зафиксировал
`cf_ws80_try=2`, `cf_ws80_ok=2`, `cf_ws80_fail=0`,
`telegram_state_connected`, все события с `network=cellular` в
2026-11-25T10:44:23Z. Владелец подтвердил работу Telegram на мобильной сети
без VPN. Этим подтверждён **рабочий резервный путь на одном устройстве/сети**,
но не универсальный обход и не успешность WSS/443. Сообщения, звонки, музыка,
скорость, фон и другие сети отдельно не принимались.

Исправление добавлено PR #4 (merge `58342ae3`): WSS/443 с разделением
Cloudflare TLS SNI и WebSocket Host, проверка сертификата/имени сохраняется;
явно разрешаемый резервный CF WebSocket/80 при сбое защищённого пути;
статистика в обезличенном отчёте. При ошибке сертификата автоматическое
снижение до WS/80 запрещено. Резерв **выключен по умолчанию**:
внешний TLS отсутствует, MTProto продолжает защищать содержимое Telegram,
но метаданные внешнего соединения могут быть доступны наблюдателю.
Не распространять утверждение о работоспособности на других операторов
и не включать WS/80 скрытно. Issue #2 оставлять открытым до проверки
другим пользователем. Публичный GitHub Release не публиковался.
Подробности — [WS_PROXY.md](WS_PROXY.md).

## Диагностика WS Proxy — проверена на устройстве 2026-11-25

PR #3 (merge `106a8647`): опциональный журнал без ADB,
фиксированные события сервиса, числовые счётчики DNS/TCP/TLS/WebSocket,
максимум 32 КиБ, ручной экспорт TXT через Android SAF. Проверен на Pixel 8:
позволил установить, что на мобильной сети есть TCP-доступ, но первоначально
отсутствовал успешный TLS и WS; при переключении на Wi-Fi они появлялись.
Экспорт сохранён владельцем после тестирования мобильной сети.
Диагностика не доказывает доступность Telegram по одному локальному listener.

## Wave-2B: локальные предпочтения — 2026-11-18

В `feature/music-next` добавлен `WavePreferences` и выбор кандидатов по истории
в `WaveQueueManager` до дорогого разрешения потока. Дослушивание даёт +4,
прослушивание +1, подтверждённый повтор дополнительно +2; ранний ручной skip −1,
серия skip усиливает штраф исполнителя. Суммируются ограниченные оценки
исполнителя и композиции, с затуханием за 90 дней; для включения нужны три
подтверждённых сигнала. Профиль читается по Telegram user ID из прежней базы,
после перезапуска восстанавливается без новой схемы/хранилища.

Жанровый фильтр и соотношение пулов сохранены. Ограничивается частота исполнителя,
каждый четвёртый кандидат сохраняет исходный порядок для разнообразия; штраф
не становится запретом. Недостаточная история использует прежний механизм.
Изменения и ограничения описаны в [MUSIC_HISTORY.ru.md](MUSIC_HISTORY.ru.md).
Wave-1/Wave-2A, плеер, UI и сетевые источники не переписывались.

Host PASS: 86 проверок предпочтений/SQLite/restart и 21 проверка production
очереди; сохранены 47 проверок истории, 57 проверок Wave-1/адаптера/ошибок очереди
и 73 + 99 проверок источников. Прошли Java syntax, RU/EN XML и `git diff --check`.
Реальные качество рекомендаций, разнообразие доступных потоков и задержки требуют
проверки на Pixel 8; параллельные ответы источников могут менять порядок готовых
треков. Android-сборки, CI, push, merge и публикация не выполнялись. Изображения
`docs/design` не затронуты; Wave-2C не начат.


## Wave-2A: достоверная история — 2026-11-18

В `feature/music-next` поверх Wave-1 добавлен учёт наблюдаемого воспроизведения.
Подготовка/предзагрузка кандидатов больше не пишет историю прослушивания.
Фиксируются старт, прослушивание (30 секунд либо половина короткого трека),
дослушивание (естественный конец/crossfade и ≥90% уникального покрытия), явный
skip и повторные попытки. Пауза, seek и внутренний restart не дублируют старт;
поздний feedback проверяет исходное поколение волны и аккаунт.

Прежняя SQLite-база расширена до v2 без удаления v1-данных. Новая долговременная
история разделяется по Telegram user ID, содержит checkpoints и переживает
перезапуск. Сессионная дедупликация отделена от фактов прослушивания; мягкое
двухчасовое правило повторов сохранено. Подробности и ограничения:
[MUSIC_HISTORY.ru.md](MUSIC_HISTORY.ru.md).

Host PASS: `history_run.py` — 47 проверок tracker/DAO, миграция, настоящая SQLite,
отдельный JVM после перезапуска и новая база; `wave_run.py` — 18 проверок адаптера
MediaController/feedback и 39 сохранённых проверок Wave-1; `music/run.py` — 73 + 99
проверок источников. Также прошли проверки wiring, Java syntax и RU/EN XML,
`git diff --check`. Android-плеер не исполнялся: остаются проверки на устройстве,
Cast не учитывается по локальному заглушённому плееру, незаписанный интервал при
аварийном завершении может потеряться. Merge/push/Android CI/сборка/подпись/релиз
не выполнялись; изображения `docs/design` не затронуты. Wave-2B не начат.


## Wave-1: управление «Моей волной» — 2026-11-18

Устранены общий сбрасываемый флаг отмены и ожидание нового подбора сидов за
старым сетевым запросом. Каждое поколение получает собственные session ID,
флаг отмены, executor и снимок настроения. Создание менеджера и доставка
callback проверяют текущую сессию; проверка в UI-потоке защищает также от уже
отправленных старых результатов. Stop отменяет deadline и останавливает
executor/менеджер. Незавершившийся сетевой вызов может дожить до таймаута
источника, но не блокирует новую сессию и не меняет её очередь.

Выбор нового жанра шкалой во время активной волны запускает новую сессию через
единый обработчик. Прежняя музыка ставится на паузу, показывается
«Переключаем волну…»; первый новый трек заменяет очередь WAVE_CONTEXT_ID и
автоматически играет. Ошибка поиска или 60 секунд без первого трека завершают
загрузку с сообщением и освобождением ресурсов. Исправлена потеря onError после
внутреннего stop менеджера. Текущая волна сохраняет Play/Pause; режимы артиста,
альбома и плейлиста используют ту же защиту сессий. MediaController не изменён.

Жанр, настроение и положение регулятора сохраняются в существующих
MessagesController.getMainSettings(account). Экран восстанавливает их до
настройки шкалы/текста; программная установка шкалы не вызывает выбор жанра.
Выбор чипа в диалоге остаётся черновиком до «Применить». Уже запущенная сессия
использует снимок настроения, а не изменяемые настройки экрана.

Проверки без Android SDK: `python3 tests/music/wave_run.py` — 30 проверок
production engine/извлечённых UI-обработчиков с управляемыми сетевыми заглушками,
9 проверок production WaveQueueManager (ошибки и освобождение worker pool),
проверки инициализации/черновика UI, RU/EN XML и синтаксиса четырёх полных Java-файлов.
Покрыты первый запуск, A → B → C, поздние callback, блокирующий старый поиск,
stop при загрузке, Play/Pause, восстановление настроек по аккаунтам, исключение
поиска и deadline. `python3 tests/music/run.py` — 73 + 99 существующих проверок
музыкальных источников и syntax PASS. `git diff --check` — PASS.

Android CI не запускался: push по условию задачи отложен из-за посторонних
незакоммиченных изображений в docs/design; эти файлы не изменялись и не вошли в
commit. После отправки изменений нужен один arm64 workflow_dispatch существующего
android-release.yml на GitHub-hosted runner. Локальные Android-сборки и
SDK/NDK/CMake/Gradle не запускались, GitHub Release не создавался.

На Pixel 8 / Android 17 владелец должен проверить реальное воспроизведение:
первый запуск; «Классика → Хип-хоп» и быстрые A → B → C; отсутствие старых
треков после переключения; Play/Pause; stop во время загрузки и повторный старт;
ошибку/повторный старт без сети; закрытие диалога без «Применить»; сохранение
жанра/настроения/регулятора после пересоздания экрана и перезапуска приложения,
включая смену аккаунта. Также проверить фон, очередь и волну артиста/альбома/
плейлиста. Host-проверки используют заглушки Android и источников и не доказывают
работу на устройстве. Проверка на телефоне ещё не выполнена.

## Очистка интерфейса 0.1.3 — 2026-11-10

Подготовлена **0.1.3 (100003)**. Удалены локальное назначение и внешняя загрузка
supporter badges, их отрисовка, резервирование места и обработчики в чатах,
контактах, заголовках, профилях и у имён отправителей сообщений. Код стандартных
Premium/verified/emoji status сохранён. «О Velora → Авторы и лицензии» открывает
сохранённый раздел авторов Velora/SoundGram/Telegram и GPL; класс переименован
в `VeloraCreditsBottomSheet`. Ресурс `ic_soundgram_badge` оставлен: он используется
существующим экраном WS Proxy, который в этой задаче не меняется.

Из updater sheet удалены PixelAnimeGirls, загрузка стикера и форматирование полного
GitHub body. Используются существующие знак/цвета Velora, тематические цвета
текста, переход установленной версии к новой и ограниченный прокручиваемый текст.
Показываются до четырёх пунктов только из явного раздела «Что нового»; технические
строки, скрытая квитанция и код не выводятся. Пустые/старые описания получают
нейтральный текст; длинные пункты ограничиваются без разрыва Unicode code point.
Подготовлены короткие русские notes 0.1.3. Сохранены progress binding, пауза/
возобновление, отмена, обработка ошибок и вызов системного установщика.

Пять плотностных PNG классической notification icon заменены собственным белым
Vector Drawable самолётика 24 dp. Выбор Velora/«Классическая», системное окрашивание
и service-specific иконки сохранены; launcher и основная иконка не менялись.

Локально прошли 27 host-проверок production-фильтра notes, 10 157 проверок
launcher controller, проверка ресурсов/notification vectors и Java syntax parser
для 10 изменённых/новых файлов. Проверены XML RU/EN, ссылки ресурсов изменённого UI,
отсутствие badge API в пользовательских экранах и неизменность ядра updater,
metadata protocol, SHA-256/certificate pin, FCM и доставки уведомлений.
Android SDK/NDK/CMake/Gradle, локальная Android-сборка и скачивание APK не запускались.
Это статические/host-проверки, поведение на Android 17 и старых устройствах ещё
не проверено. После отправки коммита предусмотрен один arm64 workflow_dispatch
на GitHub-hosted runner; результат CI здесь не заявляется. GitHub Release в рамках
этой задачи не публикуется.


## Официальная публикация 0.1.1 — 2026-11-10

По отдельному разрешению владельца опубликован стабильный
[v0.1.1](https://github.com/AlekseyVinokurov/Velora/releases/tag/v0.1.1).
[Прямой APK](https://github.com/AlekseyVinokurov/Velora/releases/download/v0.1.1/Velora-0.1.1-100001.apk)
и `velora-release.json` доступны через Releases API; `/releases/latest` возвращает
v0.1.1. Тег указывает на `1c73e72079023fd7ed14fbdb7f0ee83ac13752a3`.

[Workflow публикации #42778395972](https://github.com/AlekseyVinokurov/Velora/actions/runs/42778395972)
— success (1m3s). Использован прежний APK из artifact `13743927737`, без сборки,
Android SDK/NDK/Gradle, новых ключей или локального скачивания APK. Размер APK —
76 440 965 байт; SHA-256 совпадает с исходной квитанцией:
`58650c102147abc3f9d594c246b121911e9a140fc03b79a40f4428ff09b291f1`.
Проверены неизменный архив, квитанция CI, applicationId, 0.1.1/100001, source,
minSdk и прежний certificate pin. Оба assets проверены в draft по размеру и
SHA-256 до публичной публикации. Metadata v1 проверены production parser.
Production `GitHubReleaseClient.latest` на host JVM получил публичный релиз и
подтвердил предложение 100001 для 100000 (без предложения для уже установленного
100001). Это не проверка установки/поведения на телефоне.

Промежуточный запуск #42777945153 безопасно оставил draft при временных
`untagged-*` URLs; #42778304951 отменён до создания дубликатов. Итоговый запуск
продолжил тот же draft `440073389`, без замены assets или пересоздания релиза.
Повторный запуск после публикации откажется изменять уже существующий релиз.
Ниже сохранены результаты подготовки APK до разрешения на публикацию.

## Восстановление функций — 2026-11-10

Подготовлена Velora **0.1.1 (100001)**. Перед изменениями проверены опубликованный
`v0.1.0` (asset `Velora-0.1.0-100000.apk`) и предыдущая успешная Actions-сборка
с тем же кодом. applicationId, постоянный certificate pin и release-подпись,
updater и установка поверх существующих данных сохранены. Release не публикуется.

- Истории: причиной пустого header была зависимость видимости всей ленты от наличия
  активных историй / особого self-only режима. Основная лента теперь доступна
  авторизованному аккаунту, включая реальный self item без активных историй;
  начальный показ раскрыт, mini-header также сохраняет self при пустом списке.
  Архив, поиск, action mode, preview и community guards сохранены. Hide Stories
  отправляет storiesUpdated/storiesEnabledUpdate всем аккаунтам без требования
  рестарта. DialogStoriesCell открывает существующий viewer/recorder; серверные
  ограничения публикации не обходятся, данные не создаются. `NaConfig.disableStories`
  и `hideStoriesFromHeader` в этой базе не имеют потребителей: они не блокируют UI.
  Нижняя навигация не содержит отдельного запрета историй.
- WS Proxy: ручной process-only запуск вместо общего запрета. Убраны автоматические
  service/worker/alarm/boot/detection/music-start пути; пользовательские параметры
  сохраняются. Временный runtime-маршрут не записывает Telegram proxy settings,
  при остановке применяется актуальная сохранённая конфигурация. Native Go движок
  пересобирается в CI, исправлена проверка внешнего TLS и закрытие соединений при
  отмене, ограничены фоновые повторы. [Архитектура и ресурсные пределы](WS_PROXY.md).
- О Velora: PackageManager показывает установленную версию/код, Telegram-база
  хранится отдельно в `telegram-base.properties` и генерируемом BuildConfig.
  Подтверждена **Telegram Android 13.0.3 (7183)**: официальный DrKLO/Telegram
  `0aae959806c57be8ad457980f2a5c6277ff18635`, его gradle.properties и SoundGram
  merge `8f0d1f97984fdc98eb2691014eab86fbb853281d`. Это версия исходной базы,
  а не утверждение об идентичности официальному Telegram.
- Карточки Velora/SoundGram в настройках чатов — mock-строки предпросмотра обоев,
  без ссылок. Заменены локализованными нейтральными примерами. Существующие Credits
  сгруппированы в «О Velora → Авторы и лицензии», добавлены ссылки Telegram/GPL.
  Лицензии и авторство сохранены. Имена внутренних классов, пути старых загрузок,
  сохранённые имена каналов и пользовательские настройки не мигрируются косметически.

Локально: 16 host TLS/policy assertions (manual start/stop, cold start, boot,
VPN, сохранность параметров и Telegram settings), 10 157 проверок launcher
controller, проверка icon resources/16 aliases, синтаксический разбор 16 Java-файлов
через JDK parser, XML/resource references/YAML/Bash и diff whitespace — PASS.
Android-компиляция и APK download локально не выполнялись. Host-тесты Go TLS,
отмены listener/half-open client и повторного native start/stop включены в итоговый CI.

Изменения не затрагивают авторизацию, сообщения/каналы, профили, вложения, звонки,
deep links, обработку уведомлений, музыкальную библиотеку/очередь/кэш/загрузки,
режим «призрак», статусы и сохранение удалений/изменений сообщений. По коду входы
настроек и существующие обработчики сохранены; это не проверка сценариев на телефоне.
Для Pixel 8 / Android 17 обязательны: обновление поверх 0.1.0 с сохранением сессии
и данных; отправка/получение сообщений/файлов, каналы/профили, notifications/calls/
permissions/deep links/icons; истории при пустом/self-only/контакты/каналы и hide
после возврата/перезапуска; WS start/stop/relaunch/VPN/Wi-Fi↔LTE/ошибки и восстановление
внешнего прокси; поиск/плеер/фон/очередь/кэш; ghost/status/history. Метрики RAM/CPU/
батареи/трафика WS требуют измерений на устройстве.

Промежуточный CI #42771589754 отменён для исправления обновления строки состояния
Telegram в UI Bypass при периодическом ping. Итоговый
[GitHub Actions #42773454999](https://github.com/AlekseyVinokurov/Velora/actions/runs/42773454999)
— **success**, GitHub-hosted Ubuntu, source commit
`1c73e72079023fd7ed14fbdb7f0ee83ac13752a3`. Все host-проверки, три Go-теста
(TLS trusted/wrong-host/untrusted, отмена listener/half-open client, повторный
native start/stop), пересборка Go-библиотек и Android build прошли. Job — 26m57s,
Gradle — 23m32s. Проверены фактические applicationId, **0.1.1 / 100001** и прежний
SHA-256 сертификата `a32f7e8239e47cc061ebabf226a88ab7dc3cf6224625f98ac6166b2966ea1842`.

[Подписанный тестовый APK arm64 и публичная квитанция](https://github.com/AlekseyVinokurov/Velora/actions/runs/42773454999/artifacts/13743927737)
— `Velora-0.1.1-100001.apk`, хранение до 17 ноября 2026. SHA-256 самого APK из
квитанции CI: `58650c102147abc3f9d594c246b121911e9a140fc03b79a40f4428ff09b291f1`.
Артефакт не скачивался на ноутбук. GitHub Release не создавался. Это подтверждение
компиляции/упаковки/подписи, **не тест приложения на Pixel 8**.


## Velora V Fusion — 2026-11-09

Реализованы собственные adaptive launcher layers (включая Android 13+ monochrome),
обычные/круглые PNG fallback в пяти плотностях и белый 24 dp notification vector.
Существующий выбор иконок с миниатюрами расширен V Fusion и доступными старыми
standalone-вариантами; добавлен независимый выбор Velora/«Классическая» для
уведомлений. Исходные ресурсы сохранены. Миграция сохраняет явный выбор, без
выбора применяется Velora; aliases синхронизируются при запуске и обновлении.
Android 13+ переключает aliases атомарно, старые версии включают новый до
отключения прежнего. Ошибки переключения/сохранения обрабатываются с возвратом.

Проверены ссылки ресурсов, XML, 16 вариантов aliases, десять PNG fallback и
production-controller на host JVM (API-ветки 24/26/32/33/36/37, перезапуск,
миграция, перепривязка shortcuts, независимость notification-выбора и ошибки
PackageManager/записи).
Локальные Android SDK/NDK/CMake, Gradle и Android-сборки не запускались.
[GitHub Actions #42647476834](https://github.com/AlekseyVinokurov/Velora/actions/runs/42647476834)
успешно собрал и проверил arm64 APK из `5d274abb4c611e3c1b525fc58dc9d72eb5ea6f6a`
на GitHub-hosted Ubuntu: host-проверки иконок, компиляция Android, проверка
applicationId/версии/подписи и загрузка артефакта — success.
[APK и публичная квитанция](https://github.com/AlekseyVinokurov/Velora/actions/runs/42647476834/artifacts/13690261710)
доступны в Artifacts (хранение семь дней). Постоянный SHA-256 сертификата:
`a32f7e8239e47cc061ebabf226a88ab7dc3cf6224625f98ac6166b2966ea1842`.
Скачанный APK дополнительно прочитан локально как ZIP/AXML/ARSC без Android SDK:
16 launcher-aliases, активен только VeloraIcon, v26 adaptive + v33 monochrome,
пять PNG-плотностей, белый notification vector, сохранённые BlueIcon и tg deep
links. Сертификат APK совпадает с постоянным pin; SHA-256 совпадает с квитанцией CI.
Размер APK — 76 471 343 байта, SHA-256:
`f3d62d041ad3aa5385e8e973dd3f14acf4c81787110910123b623e003840dc24`.
Локальная копия: `.local-build/ci-icons-42647476834/Velora-0.1.0-100000.apk`
(игнорируется Git). Это не тест поведения на устройстве.

Первый промежуточный запуск отменён до сборки, чтобы включить перенос shortcuts;
приёмочным результатом является только указанный успешный запуск. GitHub Release
не публиковался.

Детали, ограничение Telegram API Terms §2.4 и обязательный тест на Pixel 8 /
Android 17: [ICONS.md](ICONS.md). applicationId, постоянный ключ, авторизация,
Credits/лицензии и механизмы обновления сохранены.


## Облачная подготовка — 2026-11-09

Код сборки опубликован в `main`; [workflow](https://github.com/AlekseyVinokurov/Velora/actions/workflows/android-release.yml)
запускается вручную только для доверенного `main` на GitHub-hosted Ubuntu.
[Проверочный запуск](https://github.com/AlekseyVinokurov/Velora/actions/runs/42517863219)
для source commit `414f1c85a03fb2294b6b1402bb9825868af22642` успешно выполнил checkout
всех 19 закреплённых субмодулей, проверку публичного certificate pin, установку
JDK 21 и Android SDK 36 / Build Tools 36.0.0 / NDK 26.3.11579264 / CMake 3.22.1.
После установки оставалось около 82 GiB диска; runner сообщил 15 GiB RAM.
Нехватка ресурсов на этом этапе не обнаружена.

**Блокировка: отсутствуют все шесть Secrets** в окружении `velora-release`:
`VELORA_KEYSTORE_BASE64`, `VELORA_KEYSTORE_PASSWORD`, `VELORA_KEY_ALIAS`,
`VELORA_KEY_PASSWORD`, `TELEGRAM_API_ID`, `TELEGRAM_API_HASH`. Окружение уже
ограничено веткой `main` (теги и другие ветки не разрешены). Владелец выбрал
продолжить подготовку без Secrets. Запуск завершился на проверке Secrets,
**до Gradle**: компиляция Velora, подпись APK и проверка готового APK ещё не
выполнены; Artifacts пусты. Успешная сборка не заявляется.

Существующий постоянный ключ остаётся в `~/.config/velora/signing/velora-release.p12`.
Версионируемый публичный SHA-256 сертификата:
`a32f7e8239e47cc061ebabf226a88ab7dc3cf6224625f98ac6166b2966ea1842`.
Новый ключ не создавался. Для продолжения владелец в своём терминале выполняет
`python3 scripts/configure-github-secrets.py`, затем запускается workflow.
Скрипт передаёт значения напрямую через stdin `gh`, не печатает секреты и не
сохраняет Base64 в файлы. Подробности: [GITHUB_ACTIONS.md](GITHUB_ACTIONS.md).

Локально выполнены только редактирование, Git и лёгкие проверки конфигурации:
YAML/Bash/Python syntax, четыре теста настройки с подменёнными gh/keytool,
проверка исходящих коммитов на распространённые секретные литералы и отсутствие
отслеживаемых ключей/приватных свойств. Локальные Gradle, Android tools, Docker и
скачивание Android-зависимостей не запускались. Новых изменений updater,
музыкальной логики и WS Proxy нет. GitHub Release и release assets не создавались.

## Архив предыдущих проверок

Ниже сохранены исторические результаты до переноса сборки в GitHub Actions.
Сведения о ненастроенном сертификате и команды локальной сборки ниже не описывают
текущий процесс: используйте облачную инструкцию выше.

Актуальная проверка: **2026-11-08**. Рабочий проект — `/home/agat/code/velora`, ветка `main`, исходный HEAD этой подготовки — `70dac226007cee9d3fd3469c209ea95e286cc064`.

## Результат подготовки первого APK

**Подписанный APK пока не получен.** Собственный постоянный release-keystore и Telegram API ID/HASH не найдены в проверенных локальных путях и не предоставлены. Отпечаток сертификата не выдуман: `release/certificate.sha256` пока содержит только комментарии. Debug-ключ не использовался для постоянной версии.

Реальная команда `./gradlew --no-daemon --no-configuration-cache :TMessagesProj_AppStandalone:assembleAfatStandalone` успешно скомпилировала `buildSrc`, затем завершилась отказом в `TMessagesProj/build.gradle:258`: `Configure your own TELEGRAM_API_ID and TELEGRAM_API_HASH ...`. Android Java/native compilation и упаковка приложения ещё не выполнялись. Лог: игнорируемый `.local-build/standalone-build.log`. Это точная текущая блокировка, а не успешная сборка.

**Одно необходимое действие владельца:** в своём интерактивном терминале выполнить:

```bash
cd /home/agat/code/velora
python3 scripts/configure-local-release.py
```

Скрипт принимает существующий внешний keystore либо создаёт единственный постоянный RSA-4096 / SHA256withRSA PKCS#12 с сертификатом на 12 000 дней. По умолчанию ключ хранится в `~/.config/velora/signing/velora-release.p12`. Уже закреплённый сертификат или существующий ключ не заменяется. Пароли/API HASH вводятся без отображения, локальная конфигурация записывается в игнорируемый `private.properties` с правами `0600`. Сделать две зашифрованные резервные копии того же ключа на разных носителях; пароль хранить отдельно. Секреты не присылать в чат.

После сообщения владельца о готовности: проверить и закоммитить два публичных файла сертификата, выполнить `scripts/build-stable.sh --local`, исправить реальные дальнейшие ошибки Android-сборки и проверить фактический APK. Финальный ожидаемый путь — `/home/agat/code/velora/TMessagesProj_AppStandalone/build/outputs/apk/afat/standalone/app.apk`; **сейчас файла нет**, размер и SHA-256 APK/сертификата отсутствуют.

## Что восстановлено из архива

Из `rebrand-worktree/` перенесены 45 исходных/публичных конфигурационных файлов: готовый GitHub Releases updater и его UI, строгие метаданные, криптографическая проверка APK через официальный `apksig` (с лицензией), постоянный certificate pin и Gradle signing guard, отдельная DEV identity, фиксированные версии, release/setup/verification scripts, host-тесты и RU/EN документация. Архивные логи не считаются новыми результатами.

Установленный архивный Android SDK скопирован в игнорируемый `.local-build/android-sdk`, `sdk.dir` указывает на эту рабочую копию. Секретные/локальные файлы, кэши Gradle и APK из архива в Git не переносились. Архив не изменялся; `wallet-engine/` с 745 staged deletions не открывался для изменений. Основные gitlink SHA всех 19 субмодулей сохранены.

## Дополнительные исправления

- WS Proxy закрыт общим release gate, отключены service/boot receiver в manifest, запуск worker/service/автодетектора и автоматическое изменение Telegram proxy settings. Старые `auto_start=true`, `enabled=true`, `manual_enabled=true` сбрасываются только в `tgwsproxy`; VPN и `mainconfig` автоматически не меняются. UI не разрешает повторно включить WS Proxy. Native/JNI-код сохранён.
- В `MusicNetworkHelper.java` и `MusicWebSearcher.java` удалены доверяющие всем сертификатам TrustManager, permissive hostname verifier и повторы с ослабленной проверкой TLS. Все оставшиеся пути используют штатную проверку TLS. Музыкальные источники, поиск, Deezer, MediaController/ExoPlayer, эквалайзер, Моя волна, фон, библиотека и плейлисты не перерабатывались.
- Все автоматические входы updater учитывают настройку автопроверки; отсутствие опубликованного релиза показывается информационным сообщением. Добавлены локальный интерактивный setup, его проверки сохранности существующего ключа и `build-stable.sh --local`.

## Версии и updater

`applicationId` остаётся `io.github.alekseyvinokurov.velora`. Первый запланированный выпуск — `versionName=0.1.0`, `versionCode=100000`; ABI-суффикс к коду больше не добавляется. `100000` больше прежнего standalone-кода `75593` (`7559 * 10 + 3`). Следующий опубликованный код должен быть строго больше; versionCode и имя меняются явно в `gradle.properties`. Параметры ещё не проверены на APK, потому что APK отсутствует.

Updater реализован и прошёл host-проверки политики/подписи, но **не проверен в собранном приложении или на телефоне**. Источник — опубликованные стабильные GitHub Releases `AlekseyVinokurov/Velora`, а не push в `main`. Автопроверка — при foreground resume, не чаще раза в 24 часа, включая неудачные попытки; есть ручной вход, описание версии, прогресс, отмена/повтор, SHA-256, package/version/minSdk и единственный закреплённый сертификат, повторная проверка перед системным установщиком Android. Не допускаются downgrade или неизвестный подписант. Android сохраняет системное подтверждение. Детали формата и публикации: [UPDATES.md](UPDATES.md), [RELEASING.ru.md](RELEASING.ru.md).

Публичный запрос `/releases/latest` в этой сессии вернул HTTP 403. Наличие последнего релиза этим не установлено; 403 не объявляется отсутствием релиза. Поведение HTTP 404, 403, offline, невалидного ответа и server failure проверено локальными HTTP fixtures. Публикация не выполнялась.

## Фактически выполненные проверки

- JDK **21.0.12.1**, wrapper **Gradle 8.13**, AGP **8.13.2** без обновления зависимостей; SDK **36**, Build Tools **36.0.0**, NDK **26.3.11579264**, CMake **3.22.1**. Проверены package/source properties, исполнение CMake/NDK clang, доступность SDK tools и android.jar. Основной вариант — **AfatStandalone** (ARM64 + ARMv7, minSdk 24, targetSdk 36). Целевой Android 17 на устройстве не проверен.
- `python3 tests/release/run.py` — **PASS**: 57 production metadata/signature assertions, 7 отказов в production Gradle signing validator, положительная проверка собственного временного fixture-ключа; локальный APK verifier принимает доверенный fixture и отклоняет чужой ключ, повреждение, отсутствие подписи и несовпадающую версию. Временные ключи/APK удалены. Это не APK Velora.
- `python3 tests/security/run.py` — **PASS**: 10 проверок production connection helper/WS policy на JVM, в том числе правильный TLS, отказ при неверном hostname и недоверенном сертификате для обычного и direct соединения, сброс legacy WS flags, boot без детектора/сервиса и сохранение других настроек. Использованы host stubs Android, не устройство. Manifest проверен на отключённые service/receiver.
- `python3 tests/release/local_setup_test.py` — **PASS**, 6 проверок: существующий ключ сохранён, чужой pin не заменяется, отсутствующий закреплённый ключ не генерируется заново, путь внутри Git отклоняется, невалидные API-параметры сохраняют прежнюю конфигурацию, неинтерактивный ввод отклоняется.
- JavaParser: синтаксически разобраны **17** изменённых/новых production Java-файлов; XML parser — все изменённые XML. Python compilation, Bash syntax и `git diff --check` прошли. Это не замена Android build.
- `adb devices -l` — список пуст. Установка, запуск на Pixel 8 и обновление A→B с сохранением данных не выполнялись. Другие устройства не проверены.
- Приватные свойства, `.local-build`, keystore, APK и Gradle caches исключены из Git; новые исходники проверены на добавленные секретные файлы/литералы. Проверить содержимое будущего APK можно только после его сборки через `scripts/release.py verify`.

Никаких push, переписывания истории, GitHub Release или установки APK не выполнялось. Точные локальные коммиты подготовки: `git log --oneline -3`.

---

## Историческая организационная интеграция (до текущей подготовки)

Следующий текст сохранён как история состояния на исходном HEAD; его фразы об отсутствии реализации относятся к тому моменту.


Дата организационной интеграции: **2026-11-08**.

## Основной проект

- Рабочий каталог: **`/home/agat/code/velora`** (`~/code/velora`). Открывать в VS Code этот каталог и продолжать работу в ветке **`main`**.
- GitHub / `origin`: **https://github.com/AlekseyVinokurov/Velora** (`https://github.com/AlekseyVinokurov/Velora.git`). Репозиторий остаётся Public, основная ветка — `main`.
- Завершённый ребрендинг: `d29f150a2f974465e8ca3fa9e33178c47c964304`. До этой интеграции коммит существовал только локально.
- Итоговый коммит интеграции кода: **`f89de9f0e6ee1c22124598e7401bbc656bb40230`** — обычный merge с двумя родителями, без squash, rebase и переписывания истории. Следующий коммит обновляет только этот статус; точный SHA итогового HEAD: `git rev-parse main` (после публикации совпадает с `git rev-parse origin/main`).
- `upstream` сохранён как ссылка на исходный SoundGram; он не определяет принадлежность к GitHub fork network.

## Что вошло в main

Название Velora, основной applicationId **`io.github.alekseyvinokurov.velora`**, README на русском и английском, Credits с указанием SoundGram, Telegram и унаследованных проектов, инструкции первого этапа и настройки собственного release-ключа из завершённого коммита ребрендинга. GPL LICENSE, авторские права и история сохранены.

В этой организационной задаче дополнительная реализация музыки, Telegram, WS Proxy, updater, архитектуры и подписи APK не выполнялась. Незакоммиченная реализация последующих этапов сохранена отдельно, как описано ниже; её нельзя считать опубликованной или проверенной частью `main`.

## Fork network

GitHub API при проверке возвращает `fork: true`, родитель — `soundgram-project/SoundGram`. **Отделение пока не выполнено**: доступного авторизованного браузера/инструмента для штатной операции нет. Remote, README и merge не снимают статус Fork.

Оставшееся ручное действие владельца: **GitHub → Settings → General → Danger Zone → Leave fork network** для [AlekseyVinokurov/Velora](https://github.com/AlekseyVinokurov/Velora/settings). Следовать подтверждениям GitHub. [Официальная инструкция и последствия операции](https://docs.github.com/en/pull-requests/how-tos/work-with-forks/detaching-a-fork). Удалять или пересоздавать репозиторий не нужно.

## Сохранённые пользовательские изменения

Архив: **`/home/agat/code/_archive/velora-local-20261108-d29f150/`**. Не удалять его автоматически.

- **`rebrand-worktree/`** — целиком сохранён прежний `velora-rebrand`: 25 изменённых отслеживаемых файлов, новые файлы документации, сборки, release/signing/updater, тесты, локальная `.gitignore`, `local.properties`, локальный Android toolchain, кэши и результаты работы над сборкой. Эти изменения не имели коммита и затрагивают подпись/механизм обновлений, поэтому не включены в организационный merge. Файлы не удалялись и не публиковались. Worktree переведён в detached HEAD на `d29f150a2` и заблокирован от случайного удаления/prune; это архив, основной рабочий проект — `~/code/velora`.
- **`wallet-engine/`** — отдельная полноценная локальная Git-копия исходного состояния субмодуля: **745 staged-удалений**, исходный HEAD `5c65e47cb8d68727c20d89382d0bc51292486b9a`, индекс и Git-история. Её состояние и staged/unstaged diff сверены с оригиналом до восстановления файлов в основном проекте. Дополнительно сохранены `wallet-engine-staged.patch`, `wallet-engine-unstaged.patch` и исходный status.
- В корне архива также находятся исходные status/diff, перечни ignored-файлов и SHA-256 изменённых/новых файлов ребрендинга. Архив закрыт правами доступа `0700`. Локальные секреты, конфигурация, keystore и APK не включались в коммиты или push; внешние файлы ключей не перемещались.

Перемещение worktree с субмодулями не поддерживается `git worktree move`: после отказа Git каталог перенесён в архив, связи восстановлены штатной командой `git worktree repair`. Состояние worktree, содержимое изменённых/новых файлов и рекурсивные SHA субмодулей проверены до/после. Старого активного пути `/home/agat/code/velora-rebrand` больше нет. Локальная ветка `feature/velora-rebrand` сохранена как историческая ссылка; активной разработкой на ней заниматься не требуется.

## Проверки и ограничения

- Основной worktree — `main`, субмодули доступны на исходных SHA, `.gitmodules` и gitlink-записи не изменены. `wallet-engine` в основном проекте восстановлен на его зафиксированный HEAD только после проверки независимой архивной копии staged-удалений.
- Проверены название, applicationId, RU/EN README, Credits и неизменность GPL LICENSE. В 235 добавленных/изменённых файлах завершённого коммита не найдены распространённые форматы приватных ключей, GitHub/AWS/Google токенов, литералы паролей подписи и локальные секретные файлы.
- Архивные незакоммиченные изменения и конфигурация не включались в main. APK, Release и автоматическая публикация через Actions не создавались; на момент проверки workflows в репозитории отсутствуют.
- Длительная Android-сборка и общий аудит кода не запускались. Проверки первого этапа от 2026-11-04: синтаксический разбор 28 Java-файлов, 189 XML и 6 Gradle-скриптов; офлайн-сборка тогда остановилась в `buildSrc` из-за отсутствующего плагина в кэше, до Android-компиляции. Это исторические результаты, а не новая проверка сборки.
- Для последующей сборки из main нужны локальные Telegram API-параметры, SDK/NDK/JDK и собственный release-ключ согласно [BUILDING.md](BUILDING.md). Более поздние незакоммиченные инструкции и результаты сборки доступны в архиве и требуют отдельной интеграции.
