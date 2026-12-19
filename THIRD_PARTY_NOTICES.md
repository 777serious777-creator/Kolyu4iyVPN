# Third-party notices

Kolyu4iyVPN использует и/или включает следующий открытый код и ресурсы.

## AmneziaWG for Android (модуль `tunnel` и `libwg-go.so`)

- Источник: https://github.com/amnezia-vpn/amneziawg-android (модуль `tunnel`, ядро `libwg-go`).
- Лицензия: Apache License 2.0.
- `tunnel/src/main/jniLibs/*/libwg-go.so` — предательно скомпилированные библиотеки из официального
  релиза AmneziaWG v3.1.20260814 (SHA-256 совпадает с файлами внутри официального APK).
- В `GoBackend.java` добавлены небольшие изменения для foreground-уведомления, `protectSocket` и
  закрытия туннеля без остановки сервиса (см. комментарии «Dostup»).

## ByeByeRKN (alexus282)

- Источник: https://github.com/alexus282/ByeByeRKN
- Лицензия: Apache License 2.0.
- Адаптированные фрагменты (перепакованы в `com.kolyu4iy.vpn.core`):
  - `warp/WarpApi.kt` — регистрация устройства WARP и применение лицензии WARP+;
  - `warp/SplitHelloSocketFactory.kt` — фрагментация TLS ClientHello;
  - `probe/WgHandshake.kt`, `probe/HandshakeProbe.kt` — построение и проверка рукопожатия WireGuard;
  - `probe/EndpointScanner.kt` — каталог эндпоинтов WARP и параллельный сканер (вдохновлено `EndpointScanner.kt`/`WarpEndpoints`);
  - `core/VpnController.kt` — модель проверки трафика через VPN-сеть, лестницы MTU, перебора масок и
    эндпоинтов, повторных попыток поднятия интерфейса и автоматического failover при зависании;
  - `core/ExitInfo.kt`, `core/StallDetector.kt`, `core/WarpRouting.kt` — разбор `cdn-cgi/trace`,
    детектор зависаний и порядок кандидатов;
  - `awg/Obfuscation.kt`, `awg/QuicMask.kt`, `awg/Masks.kt`, `awg/WarpConfig.kt` — режимы маскировки,
    генератор QUIC Initial (RFC 9000/9001), DNS/STUN/SIP-маски, рендер wg-quick-конфига;
  - `crypto/Blake2s.kt`, `crypto/ChaChaPoly.kt` — примитивы для проверки рукопожатия.

## Steer (`splify2/steer`) — только идейная основа, код не включён

- Источник: https://github.com/splify2/steer (C-ядро маршрутизации для OpenWrt/Linux, лицензия GPL-3.0;
  WARP-функциональность вынесена в отдельный плагин `warpbox`).
- В Kolyu4iyVPN **нет** исходников, бинарников или фрагментов кода Steer/`warpbox`. Нативный
  C-модуль нельзя встроить в текущую сборку без NDK/CMake и портирования, а готового мобильного
  `warpbox` нет.
- `core/engine/WarpEngine.kt`, `core/engine/SteerRuntime.kt`, `core/RoutePool.kt`,
  `core/probe/EndpointScanner.kt`, `core/VpnController.kt` — самостоятельная Kotlin-реализация
  «с нуля» поверх официального ядра `libwg-go` (AmneziaWG for Android), вдохновлённая публично
  описанным поведением Steer/warpbox: расширенный пул эндпоинтов Cloudflare и портов, приоритет
  портов 2408/500/1701/4500, выбор по RTT/классу порта/семейству, лечение пула, реальная проверка
  здоровья туннеля (несколько trace `warp=on` + HTTPS 204 + оценка потерь/задержки) и повторная
  проверка стабильности. Исходный код Steer не заимствован и не распространяется в составе
  приложения; упоминание сделано для честной атрибуции идеи.

## Справочные материалы (формат AmneziaWG 2.0)

- AmneziaWG / `amneziawg-go` (MIT, WireGuard LLC и участники AmneziaWG) — документация и исходники
  `device/obf.go`, `device/obf_*.go`, `device/send.go`, `device/uapi.go`: формат CPS-цепочек
  (`<b>`, `<r>`, `<rc>`, `<rd>`, `<t>`), порядок отправки `I1–I5` → junk → initiation и семантика
  `S1–S4`. По ним написана собственная Kotlin-реализация `awg/Cps.kt` и `awg/Awg2Warp.kt`
  (код `amneziawg-go` в этих файлах не копировался).
- Идея «WARP 2.0» с динамическим QUIC `I1` (статические байты пакета + `<r 32>` на месте поля
  ClientHello random) и диапазоны `Jc 4–8`, `Jmin 10–40`, `Jmax = Jmin + 20…60` сверены с
  открытыми генераторами WARP-конфигов (в частности, warpforge и warp-awg-gen); их код не копировался.

## Шрифты

- Manrope (Михаил Шарипов и др.) — SIL Open Font License 1.1.
- Unbounded (Кириллица / Google Fonts) — SIL Open Font License 1.1.
- JetBrains Mono (JetBrains) — SIL Open Font License 1.1.

Файлы шрифтов загружены с Google Fonts и включены в `app/src/main/res/font`.

## Библиотеки

- AndroidX / Jetpack Compose / Material 3, Lifecycle, Activity — Apache License 2.0.
- Kotlin, kotlinx.coroutines — Apache License 2.0.
- OkHttp (Square) — Apache License 2.0.
- JUnit 4 — Eclipse Public License 1.0 (только тесты).
- org.json (только JVM-тесты) — Public Domain / JSON License.

## Товарные знаки

Cloudflare и WARP — товарные знаки Cloudflare, Inc. Приложение не связано с Cloudflare, Inc. и
использует публичный клиентский API WARP так же, как официальный клиент.
