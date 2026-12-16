# SEC01: внешние сетевые интеграции

Дата: 2026-12-15. База: `7ffcfa87d255c502af8a9e0d319890a0921025a3`.

Это точечная статическая инвентаризация banner-пакета, startup analytics,
диагностических отправок и связанных сетевых зависимостей. Она не заменяет
наблюдение трафика приложения. Запросы к внешним production-сервисам при SEC01
не выполнялись. Host TLS-тесты используют только локальные тестовые серверы.
Произвольные сайты встроенного браузера, ссылки пользователей и все Telegram API
не перечисляются как отдельные интеграции.

## Удалено

| Интеграция и адрес | Данные и условия до SEC01 | Результат |
| --- | --- | --- |
| `banners.nimarkogram.app/api/status/{userId}`, `/get/{eid}` | Telegram ID владельца/просматриваемого профиля; controller мог опрашивать статус каждые 300 секунд после включения `nimarko_banners.enabled`, по умолчанию false. Проверка версии кэша имела интервал 60 секунд. | Удалены `NimarkoBannerHttp`, Controller, Renderer, Config. В базе нет внешних вызовов этих классов: активность на устройстве не подтверждена. Это сервис фонов профиля с модерацией; рекламное назначение кодом не доказано. Неиспользуемая upstream-зависимость удалена полностью. |
| Тот же API: `/auth/register?user_id=…`, `/auth/poll?user_id=…&code=…`, `/submit`, `/settings` | Telegram ID, код регистрации, auth token в `X-Auth-Token`, файл изображения/видео, размер и настройка скрытия аватара. Авторизация использовала Telegram inline bot. | Удалён также эксклюзивный helper `NimarkoInlineAuth`. Загрузки, авторизация и изменение удалённых настроек отсутствуют. |
| `banners.nimarkogram.app/placeholder.png` и URL баннера из ответа `/get` | IP/обычные HTTP-метаданные; внешний сервер выбирал URL загружаемого содержимого. Renderer вызывал resolve/load через controller. | Удалены загрузка placeholder, image/video rendering, polling, cache/index/status persistence. Рекламной замены Velora нет. |
| Firebase Analytics, Google/Firebase SDK endpoint | В `postInitApplication()` явно включался collection; `setUserId` передавал Telegram ID. LOGIN содержал method=telegram и build_version; `sg_app_open` — build_version и has_account. SDK мог добавлять собственные поля; payload и конкретные hostnames не наблюдались. | Удалены вызовы и `firebase-analytics`. Manifest постоянно деактивирует Analytics и сбор advertising ID. |
| Firebase Crashlytics, Google/Firebase SDK endpoint, вариант AppHockeyApp | В release-процессе при DEBUG_VERSION явно задавались Telegram ID либо username, модель/производитель/SoC, device/product/hardware/Build.USER, вариант версии и collection=true. Hook передавал exceptions через recordException. Автоматическое поведение SDK не измерялось. | Удалены SDK, Gradle plugin/classpath, BOM, относящийся только к нему, keep-resource и remote hooks. Ошибки hook остаются в FileLog без повторного вызова отправки. Manifest дополнительно запрещает collection. Старый закомментированный AppCenter-код также удалён. |
| Telegram `help.saveAppLog`, push | После получения токена отправлялись время запроса/ответа и длительность через активный аккаунт. Токен не входил в эти два события. | Удалена только статистика. `setRegId`, сохранение токена и `registerForPush` для всех активных аккаунтов сохранены. |
| Telegram `help.saveAppLog`, dual camera | При collectDeviceStats: manufacturer/model, время и флаги success/vendor. | RPC удалён; результат камеры можно записать только в локальный FileLog. CameraX и операции камеры сохранены. |
| Telegram `phone.saveCallDebug` / `phone.saveCallLog` | После завершения звонка серверный need_debug запускал отправку JSON debugLog с call ID/access hash; ответ false мог вызывать загрузку gzip файла лога. | VoIPDebugToSend сохраняет constructor/push/done signatures без накопления и отправки. Серверный флаг не считается пользовательским согласием. Engine, call state и локальные файлы не изменены. |
| Telegram `help.saveAppLog`, Premium preview | Показ экрана, source, нажатие, отмена покупки и тип просмотренной функции. Запросы имели пустые callbacks, результат не использовался покупками. | Четыре compatibility hooks оставлены без отправки. Сам экран, Telegram banners, billing и purchase API сохранены. |

Удалены неиспользуемые пункты banner search index, ID настроек и 758 строк в 67
XML-файлах всех существующих локализаций. Отдельных bundled banner-изображений
или scripts в assets с установленной зависимостью не найдено. Telegram системные
уведомления, notices, Premium UI и accessibility announcements не удалялись.
Offline translation catalogs не выполняют запросов; `apply_all_translations.py`
отфильтровывает retired banner keys, чтобы не восстанавливать удалённые ресурсы.

## Сохранённые зависимости

Все сетевые соединения дополнительно раскрывают получателю IP и транспортные
метаданные в пределах выбранного пользователем маршрута. Это свойство транспорта,
а не доказательство трекинга.

| Адрес / служба | Назначение, данные и активация |
| --- | --- |
| Telegram DC/API/CDN и `kws{dc}[-1].web.telegram.org` | Сообщения, авторизация, медиа, push registration и WS transport. Протокольные данные аккаунта необходимы Telegram. Существующая remote app configuration Telegram сохранена. |
| Firebase Messaging / Installations; Huawei push в соответствующем варианте | Push token и необходимые регистрационные данные SDK. Инициализация при работе приложения; токен регистрируется в Telegram. Messaging, google-services plugin, datatransport и push services сохранены. BigQuery delivery metrics export запрещён manifest. Конкретные SDK hostnames/пакеты требуют runtime-наблюдения. |
| `api.github.com/repos/AlekseyVinokurov/Velora/releases/latest`, `github.com` и разрешённые release asset redirects | GitHub updater: запрос метаданных, проверка версии и загрузка выбранного APK. AutoOTA по умолчанию включён; действуют существующие интервалы и ручная проверка. Заголовки Accept, API version, Velora User-Agent; при продолжении загрузки Range. Telegram ID не добавляется. Проверки подписи и SHA-256 сохранены. |
| `api.deezer.com`, `ru.hitmoz.org`, `rus.hitmos.fm`, `hitmos.me`, media/artwork URLs из ответов | Music Home, поиск, метаданные, обложки и аудио. Запросы поиска/каталога, artist/album/track IDs и URL. Активируются музыкальными экранами, поиском, выбором трека и разрешённым prefetch. Кэширование, M04 очередь и quality policy сохранены. |
| `music.youtube.com`, media URLs YouTube, `api.piped.private.coffee`, `pipedapi.ducks.party` | InnerTube/YouTube music, radio и playback: query, video/browse/playlist IDs, client version/context, locale и User-Agent; включая заданный SDK/client контекст. Существующие fallback-политики сохранены. `checkAndUpdateWaveSeeds()` уже является no-op и не загружает remote seeds. |
| `api.audius.co` | Музыкальный поиск: query, limit, offset и app_name=Velora. User-Agent=Velora. Существующие timeout, отсутствие обхода 401/403/429 и маршрутизация сохранены. |
| `open.spotify.com`, `music.yandex.ru`, `api.music.yandex.net`, `vk.com`/`vk.ru`, YouTube/Piped/Invidious | Явный импорт выбранной пользователем музыкальной ссылки. Передаются URL/playlist IDs и запросы метаданных. В MusicImporter остаются fallback instances: `piped.video`, `pipedapi.kavin.rocks`, `inv.nadeko.net`, `inv.tux.pizza`, `invidious.jing.rocks`, `invidious.nerdvpn.de`, `yewtu.be`. |
| `r.jina.ai`, `api.allorigins.win`, `api.allorigins.hexatester.repl.co`, `api.codetabs.com`, `corsproxy.org` | Существующие вспомогательные fetch/fallback при музыкальном импорте. Посредник получает запрошенный URL. Сохранены как функциональная зависимость; надёжность и политика хранения посредников не подтверждены. |
| `raw.githubusercontent.com/Flowseal/tg-ws-proxy/main/.github/cfproxy-domains.txt` | Список CF relay domains при работе WS/CF proxy; refresh eligibility — 6 часов. Не рекламный remote config. GET с User-Agent; пользовательский relay и действующие routing ограничения сохранены. |
| CF relay domains `virkgj.com`, `vmmzovy.com`, `mkuosckvso.com`, `zaewayzmplad.com`, `twdmbzcm.com`, обновлённый список либо пользовательский host | Функциональный прокси-транспорт, получает соединение и транспортные данные. Не удалён как upstream branding/telemetry. Владение и серверная обработка не устанавливались. |
| `cloudflare-dns.com`, `dns.google`, `dns.quad9.net`, `dns.adguard-dns.com`, `doh.opendns.com`, `doh.sb` | DoH разрешение имён в WS engine: queried domain и type=A. Сохранены существующие условия fallback и TLS verification. |
| Google Maps/Auth/Cast, Firebase AppIndexing | Полезные Telegram функции. CastContext предварительно инициализируется при startup; AppIndexing завершает Assistant action при наличии action token в intent. Точные SDK отправки не установлены; функциональные зависимости не удалялись по названию библиотеки. |
| `yandex.com`, `www.google.com`, `www.bing.com`, `tineye.com`; Google Lens | Helper обратного поиска по изображению: URL изображения после выбора провайдера. Внешние вызовы самого popup/helper в текущем коде не найдены. Сохранён, не классифицирован как реклама. |
| `api.imgur.com/3/image` | Helper загрузки выбранного файла и удаления по delete hash; app Client-ID, filename/MIME/bytes. Вызовов uploadImage/delete helper вне класса не найдено. Автоматическая отправка не подтверждена; код сохранён как неоднозначная функциональная зависимость. |
| `anorbank.uz`, `my.click.uz`, `apps.humans.uz`, `uzumbank.uz` | Явные contextual banking links в NimarkoChatsHelper. Открываются по действию пользователя; это не автоматические объявления или рекламные баннеры. |
| GitHub source/license/Credits links и icon-pack author links | Только по нажатию пользователя. Attribution, GPL, copyright и source acknowledgments сохранены. |

## Локальная диагностика и миграция

`InheritedPrivacyCleanup.run()` выполняется на существующей global queue при
инициализации. Он очищает `nimarko_banners` с токенами/ID-настройками, удаляет только
`files/nimarkobanner` и `cache/ettacent_shared/zaglus.mp4` вместе с `.bak`/`.new`.
Удаляются app-owned copies, а не исходные файлы пользователя. Символические ссылки
не обходятся. Общая папка кэша, музыкальный кэш, push preferences и D02 selection
сохраняются. Ошибка записывается локально; повторная попытка возможна при следующем
старте. Каталоги плагинов неизвестного происхождения не очищаются по совпадению имени.

FileLog, NimarkoCrashHandler, MusicDiagnostics, WS и push diagnostics сохраняют
локальные данные. Экспорт логов через существующие пользовательские действия
сохранён. Ни SDK remote crash reporting, ни рассмотренные автоматические
`help.saveAppLog` события и VoIP server-requested debug uploads больше не отправляют эти данные. Схемы Telegram API
не удалялись. Уже переданные до обновления данные нельзя отозвать этой миграцией.

## Границы подтверждения

Новых upstream рекламных/announcement endpoints в проверенных цепочках не найдено.
Отдельного Firebase Remote Config или advertising SDK entry point в них не найдено.
Это не утверждение об отсутствии всех возможных сетевых запросов приложения.
Firebase datatransport, AppIndexing, Cast, Huawei SDK и прокси-инфраструктура могут
выполнять функциональный SDK-трафик. Server-side retention и любые добавляемые SDK
поля неизвестны. Старые локальные Analytics/Crashlytics SDK stores не очищаются
по предположительным именам: соответствующие SDK удалены, их отправки прекращены.

На устройстве остаётся проверить upgrade с накопленным banner-кэшем, отсутствие
запросов к banner/Analytics/Crashlytics после cold start и входа, получение push
при закрытом приложении, выбор музыки/очередь/обложки, D02 runtime appearance,
M05.5, WS/CF routing, звонки без автоматической загрузки debug logs, updater и локальный экспорт диагностик. Нужна проверка
итогового merged manifest и dependency graph после разрешённой Android-сборки.
SEC01 не запускал Android build и не наблюдал production runtime-трафик.

## D08: on-demand lyrics — 2026-12-16

Дополнение поверх `d629098e4`. Это targeted tracing нового lyrics-пути,
а не повторный аудит остальных интеграций.

| Destination | Назначение и данные | Активация и ограничения |
| --- | --- | --- |
| `https://lrc.red/search.json?q=...`, `https://lrc.red/s/{isrc}.ttml` | Поиск по title + artist, затем текст выбранной записи по публичному ISRC. User-Agent: Velora version, project URL и согласованный публичный служебный email. Сервер видит IP/transport metadata. Cover URLs и pagination из ответа не запрашиваются. | Только включённый поиск на открытом lyrics-экране. Первый provider; до двух TTML на lookup. Обязательная видимая ссылка на lrc.red. |
| `https://lrclib.net/api/search?track_name=...&artist_name=...` | Резервный поиск и варианты LRC/Lyricsfile/plain. User-Agent: Velora version и project URL, без email. API keys не нужны. | Fallback или явный выбор других вариантов. Никаких publish/flag/analytics endpoints. |

Альбом и длительность участвуют в локальном matching. Telegram account UID,
message/dialog IDs, authentication, история, audio samples и тексты сообщений
не отправляются. UID используется только для изоляции памяти и local preferences.
Серверные IP/URL/User-Agent logs контролируются операторами источников;
[LRCLIB privacy policy](https://lrclib.net/privacy) не является гарантией Velora
о сроках хранения на сервере. Поиск по умолчанию выключен; включение раскрывает
назначения и категории данных. Закрытый player и обычные track transitions
без открытого lyrics-экрана запросов не создают.

Убраны inherited lyrics trust-all SSL/hostname verification bypass, NO_PROXY,
прямые/системные fallback retries, старый upstream User-Agent и общий безлимитный
lyrics cache. Новый путь сохраняет MusicNetworkHelper routing, default TLS,
не следует redirects, ограничивает response size/time/queue и соблюдает cooldown.
HTTP cache directives разрешают только bounded RAM reuse; no-store/no-cache
запрещают reuse. Дисковый кэш lyrics не добавлен; существующие Texts-файлы не удалены.

Проверены [lrc.red API conditions](https://lrc.red/api),
[LRCLIB API requirements](https://lrclib.net/docs.txt) и
[LRCLIB content terms](https://lrclib.net/terms).
Лицензия исходного кода не означает права на тексты. Отдельный LRCLIB API terms
route отдал SPA shell, дополнительные права хранения/распространения не подтверждены.
Нет scraping, неподтверждённых credentials, Metrolist backend endpoints,
NetEase/Musixmatch/Genius или внешних translation services.

Фактические наблюдения ограничены host probes: lrc.red search и TTML дали HTTP 200
с реальными word timings и Cache-Control. Метаданные взяты из публичного примера,
не из аккаунта пользователя. Сетевой трафик Android Velora, поведение proxy/Bluetooth
и server-side storage не наблюдались. Остальные результаты — static/host doubles.
