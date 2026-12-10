(() => {
  'use strict';

  const REPO_API_URL = 'https://api.github.com/repos/gomania6/pyrtransit/releases/latest';
  const RELEASES_FALLBACK_URL = 'https://github.com/gomania6/pyrtransit/releases/latest';
  const LANG_STORAGE_KEY = 'pyrtransit_lang';
  const SUPPORTED_LANGS = ['pl', 'ru', 'en', 'uk'];

  const SCREENS = [
    { src: 'screenshots/screen1.jpg', titleKey: 'screens.t1', captionKey: 'screens.c1', altKey: 'screens.a1' },
    { src: 'screenshots/screen2.jpg', titleKey: 'screens.t2', captionKey: 'screens.c2', altKey: 'screens.a2' },
    { src: 'screenshots/screen3.jpg', titleKey: 'screens.t3', captionKey: 'screens.c3', altKey: 'screens.a3' },
    { src: 'screenshots/screen4.jpg', titleKey: 'screens.t4', captionKey: 'screens.c4', altKey: 'screens.a4' }
  ];

  const FARE_RATES = {
    normal: { peka: '4.38', time: '6.00', save: '-1.62' },
    reduced: { peka: '2.19', time: '3.00', save: '-0.81' }
  };

  const TRANSLATIONS = {
    ru: {
      pageTitle: 'PyrTransit — Офлайн-навигатор транспорта Познани',
      metaDesc: 'PyrTransit — офлайн-навигатор общественного транспорта Познани и агломерации (ZTM Poznań, KW / Polregio). Маршрутизация Range-RAPTOR, векторные карты MapLibre + PMTiles, живой транспорт GTFS-RT, расчёт PEKA tPortmonetka.',
      'units.mb': 'МБ',
      'nav.screens': 'Экраны',
      'nav.features': 'Возможности',
      'nav.engine': 'Архитектура',
      'nav.install': 'Установка',
      'hero.eyebrow': 'ZTM Poznań · KW / Polregio · Offline-first',
      'hero.title': 'Навигатор транспорта Познани без интернета',
      'hero.subtitle': 'Поиск пересадок за миллисекунды на движке Range-RAPTOR, офлайн-карта всей агломерации, живой транспорт GTFS-RT и точный расчёт билетов PEKA tPortmonetka.',
      'hero.downloadBtn': 'Скачать APK для Android',
      'hero.releaseLoading': 'Загрузка последнего релиза…',
      'hero.releaseFallback': 'GitHub Releases · ~25 МБ · Android',
      'hero.installLink': 'Как установить',
      'hero.statRaptorVal': '1–20 мс',
      'hero.statRaptor': 'движок Range-RAPTOR в RAM',
      'hero.statStops': 'остановок в зонах A–D',
      'hero.statAds': 'рекламы и трекеров',
      'screens.t1': 'Маршруты офлайн',
      'screens.t2': 'Векторная карта',
      'screens.t3': 'Поезда PKM и риски',
      'screens.t4': 'Калькулятор PEKA',
      'screens.c1': 'Rondo Kaponiera → Rondo Rataje: расчёт за 34 мс без мобильной сети, с ценой PEKA на каждой карточке.',
      'screens.c2': 'Векторная карта MapLibre + PMTiles: линии маршрута, пешие пересадки и все остановки полностью офлайн.',
      'screens.c3': 'Стыковка с поездом PKM1: предупреждение о короткой пересадке (1 мин) и подсказка по билетам Koleje Wielkopolskie.',
      'screens.c4': 'Сравнение тарифов на экране поездки: PEKA tPortmonetka за 4,38 zł против временного билета 45 мин за 6,00 zł.',
      'screens.a1': 'Экран результатов поиска маршрута офлайн в PyrTransit',
      'screens.a2': 'Офлайн-карта Познани MapLibre и PMTiles с построенным маршрутом',
      'screens.a3': 'Детали поездки с поездом PKM1 и предупреждением о короткой пересадке',
      'screens.a4': 'Калькулятор стоимости PEKA tPortmonetka и временных билетов ZTM',
      'features.kicker': '01 / ВОЗМОЖНОСТИ',
      'features.title': 'Спроектировано под реальную сетку Познани',
      'features.desc': 'Не шаблонный агрегатор, а инструмент для ежедневных поездок на трамваях ZTM, ночных автобусах и поездах Koleje Wielkopolskie — в туннелях, подземных переходах и без роуминга.',
      'fare.tag': 'ТАРИФЫ ZTM POZNAŃ',
      'fare.title': 'Умный калькулятор PEKA tPortmonetka',
      'fare.text': 'Приложение считает остановки на всём маршруте (включая правило бесплатной 20-минутной пересадки) и сразу сравнивает поостановочную оплату с временными билетами 15, 45 и 90 минут. Если маршрут включает поезд KW или Polregio, экран предупредит о правилах железнодорожных билетов и Bus-Tramwaj-Kolej.',
      'fare.p1': 'Поддержка тарифов Normalny и Ulgowy 50% для зон A, B, C, D',
      'fare.p2': 'Подсветка самого дешёвого варианта на деталях поездки',
      'fare.p3': 'Предупреждение о коротких пересадках при задержке поезда',
      'fare.routeMeta': 'Линии 223 + 221 · 10 остановок · ~24 мин · Зона A',
      'fare.normal': 'Normalny',
      'fare.reduced': 'Ulgowy 50%',
      'fare.cheaper': 'ВЫГОДНЕЕ',
      'fare.stopsSub': '10 ост. · пересадка ≤ 20 мин',
      'fare.timeTicket': 'Временной',
      'fare.time45': 'Czasowy 45 min',
      'fare.estSub': 'Оценка поездки ~24 мин',
      'map.tag': 'ОФЛАЙН-КАРТА И GTFS-RT',
      'map.title': 'Векторная карта Познани и транспорт на живой ленте',
      'map.text': 'Вся геометрия улиц, трамвайных путей, остановочных платформ и переходов встроена в компактный пакет MapLibre + PMTiles. Когда появляется мобильная сеть, Square Wire Protobuf подтягивает реальные задержки и позиции автобусов и трамваев с кэшем ETag/304.',
      'map.p1': 'Светлая тема и чистый AMOLED Dark без перерасхода батареи',
      'map.p2': 'GPS-блокировка защищает от ложного статуса «Уже уехал»',
      'map.p3': 'Предупреждения о пробках в час пик и актуальные Komunikaty ZTM',
      'spec.s1Title': 'Range-RAPTOR в оперативной памяти',
      'spec.s1Text': 'Скомпилированный бинарный граф на плоских массивах IntArray ищет Парето-оптимальные маршруты по трём критериям (время прибытия, число пересадок, пешие переходы) с учётом реальных выходов на Rondo Kaponiera, Górczyn PKM и Poznań Główny.',
      'spec.s2Title': 'Сопровождение поездки и смарт-часы',
      'spec.s2Text': 'Фоновое уведомление с прогрессом маршрута и двойная вибрация Heads-Up за 1–2 остановки (или < 400 м) до выхода и пересадки. Работает на Wear OS, Garmin, Mi Band и Zepp без постоянного взгляда в экран.',
      'spec.s3Title': '5 языков и 4 визуальных стиля',
      'spec.s3Text': 'Нативный интерфейс на польском, русском, английском, украинском и немецком языках. Доступны стили Light, AMOLED Pitch-Black, фирменный ZTM Poznań и Liquid Glass.',
      'spec.s4Title': 'Открытый код и автосборка расписаний',
      'spec.s4Text': 'Исходный код открыт на GitHub (PolyForm Noncommercial 1.0.0), без рекламных SDK и фоновой телеметрии. GitHub Actions трижды в сутки проверяет расписания ZTM по SHA-256 и обновляет бинарный граф.',
      'engine.kicker': '02 / ПОД КАПОТОМ',
      'engine.title': 'Нативный Android без компромиссов',
      'engine.desc': 'Чистая архитектура Clean Architecture + MVVM на Kotlin и Jetpack Compose. Никаких веб-обёрток: расписание индексируется в компактный бинарный граф прямо на устройстве.',
      'engine.m1': 'остановок (ZTM + 198 ж/д)',
      'engine.m2': 'рейсов в базе расписания',
      'engine.m3': 'остановочных времён в индексе',
      'engine.m4': 'проверенных пеших пересадок',
      'install.kicker': '03 / УСТАНОВКА',
      'install.title': 'Три остановки до запуска на Android',
      'install.desc': 'Установка APK занимает меньше минуты и не требует аккаунта Google Play.',
      'install.s1Title': 'Скачайте PyrTransit.apk',
      'install.s1Text': 'Загрузите актуальную стабильную сборку напрямую из GitHub Releases.',
      'install.s1Link': 'Перейти к последнему APK →',
      'install.s2Title': 'Разрешите установку из браузера',
      'install.s2Text': 'Откройте скачанный файл и при запросе Android включите «Установка неизвестных приложений» для вашего браузера.',
      'install.s3Title': 'Загрузите офлайн-пакет (~80 МБ)',
      'install.s3Text': 'При первом запуске приложение само скачает векторную карту Познани и базу расписаний. Дальше сеть не нужна.',
      'install.metaSize': '~25 МБ APK + ~80 МБ офлайн-данных',
      'footer.data': 'Открытые данные ZTM Poznań, Koleje Wielkopolskie & Polregio (mkuran.pl) · © OpenStreetMap contributors, Protomaps, MapLibre',
      'footer.disclaimer': 'Независимый некоммерческий проект (PolyForm Noncommercial 1.0.0). Не связан официально с ZTM Poznań.'
    },

    pl: {
      pageTitle: 'PyrTransit — Nawigator komunikacji miejskiej Poznania offline',
      metaDesc: 'PyrTransit — nawigator komunikacji miejskiej Poznania i aglomeracji offline (ZTM Poznań, KW / Polregio). Wyznaczanie tras Range-RAPTOR, mapy wektorowe MapLibre + PMTiles, pojazdy na żywo GTFS-RT, kalkulator PEKA tPortmonetka.',
      'units.mb': 'MB',
      'nav.screens': 'Ekrany',
      'nav.features': 'Funkcje',
      'nav.engine': 'Architektura',
      'nav.install': 'Instalacja',
      'hero.eyebrow': 'ZTM Poznań · KW / Polregio · Offline-first',
      'hero.title': 'Nawigator komunikacji w Poznaniu, który działa bez internetu',
      'hero.subtitle': 'Wyszukiwanie przesiadek w milisekundy na silniku Range-RAPTOR, mapa wektorowa całej aglomeracji offline, pojazdy na żywo GTFS-RT oraz dokładny kalkulator PEKA tPortmonetka.',
      'hero.downloadBtn': 'Pobierz APK na Androida',
      'hero.releaseLoading': 'Sprawdzanie najnowszej wersji…',
      'hero.releaseFallback': 'GitHub Releases · ~25 MB · Android',
      'hero.installLink': 'Jak zainstalować',
      'hero.statRaptorVal': '1–20 ms',
      'hero.statRaptor': 'silnik Range-RAPTOR w RAM',
      'hero.statStops': 'przystanków w strefach A–D',
      'hero.statAds': 'reklam i trackerów',
      'screens.t1': 'Trasy offline',
      'screens.t2': 'Mapa wektorowa',
      'screens.t3': 'Pociągi PKM i ryzyka',
      'screens.t4': 'Kalkulator PEKA',
      'screens.c1': 'Rondo Kaponiera → Rondo Rataje: wynik w 34 ms bez sieci komórkowej, z wyceną PEKA na każdej karcie.',
      'screens.c2': 'Mapa wektorowa MapLibre + PMTiles: przebieg linii, dojścia piesze i przystanki całkowicie offline.',
      'screens.c3': 'Przesiadka na pociąg PKM1: ostrzeżenie o krótkim czasie (1 min) i informacja o biletach Kolei Wielkopolskich.',
      'screens.c4': 'Porównanie taryf na ekranie podróży: PEKA tPortmonetka za 4,38 zł kontra bilet czasowy 45 min za 6,00 zł.',
      'screens.a1': 'Ekran wyników wyszukiwania połączeń offline w PyrTransit',
      'screens.a2': 'Mapa wektorowa offline MapLibre i PMTiles z wyznaczoną trasą',
      'screens.a3': 'Szczegóły podróży z pociągiem PKM1 i ostrzeżeniem o krótkiej przesiadce',
      'screens.a4': 'Kalkulator opłat PEKA tPortmonetka i biletów czasowych ZTM',
      'features.kicker': '01 / FUNKCJE',
      'features.title': 'Zaprojektowany pod realną siatkę Poznania',
      'features.desc': 'Nie uniwersalny szablon, lecz narzędzie do codziennych dojazdów tramwajami ZTM, autobusami nocnymi i pociągami Kolei Wielkopolskich — w tunelach i bez zasięgu.',
      'fare.tag': 'TARYFA ZTM POZNAŃ',
      'fare.title': 'Inteligentny kalkulator PEKA tPortmonetka',
      'fare.text': 'Aplikacja zlicza przystanki na całej trasie (z zasadą przesiadki do 20 minut) i porównuje opłatę przystankową z biletami czasowymi na 15, 45 i 90 minut. Gdy trasa obejmuje pociąg KW lub Polregio, wyświetla wskazówkę o taryfie kolejowej i Bus-Tramwaj-Kolej.',
      'fare.p1': 'Obsługa taryfy Normalnej oraz Ulgowej 50% w strefach A, B, C, D',
      'fare.p2': 'Wyróżnienie najtańszej opcji na ekranie szczegółów trasy',
      'fare.p3': 'Ostrzeżenia o krótkich przesiadkach przy możliwym opóźnieniu',
      'fare.routeMeta': 'Linie 223 + 221 · 10 przyst. · ~24 min · Strefa A',
      'fare.normal': 'Normalny',
      'fare.reduced': 'Ulgowy 50%',
      'fare.cheaper': 'TANIEJ',
      'fare.stopsSub': '10 przyst. · przesiadka ≤ 20 min',
      'fare.timeTicket': 'Czasowy',
      'fare.time45': 'Czasowy 45 min',
      'fare.estSub': 'Szac. czas przejazdu ~24 min',
      'map.tag': 'MAPA OFFLINE I GTFS-RT',
      'map.title': 'Mapa wektorowa Poznania i pojazdy na żywo',
      'map.text': 'Cała geometria ulic, torowisk, peronów i przejść mieści się w paczce MapLibre + PMTiles. Gdy pojawi się sieć, Square Wire Protobuf pobiera opóźnienia i pozycje pojazdów na żywo z obsługą ETag/304.',
      'map.p1': 'Motyw jasny oraz czysty AMOLED Dark oszczędzający baterię',
      'map.p2': 'Blokada GPS zapobiega przedwczesnemu statusowi „Odjechał”',
      'map.p3': 'Ostrzeżenia o korkach w szczycie i aktualne Komunikaty ZTM',
      'spec.s1Title': 'Range-RAPTOR w pamięci RAM',
      'spec.s1Text': 'Prekompilowany graf binarny na płaskich tablicach IntArray szuka tras Pareto-optymalnych według 3 kryteriów (czas dotarcia, przesiadki, dojście) z uwzględnieniem realnych węzłów Rondo Kaponiera, Górczyn PKM i Poznań Główny.',
      'spec.s2Title': 'Asystent podróży i zegarki',
      'spec.s2Text': 'Stałe powiadomienie o postępie trasy i podwójna wibracja Heads-Up 1–2 przystanki (lub < 400 m) przed wysiadką i przesiadką. Działa na Wear OS, Garmin, Mi Band i Zepp.',
      'spec.s3Title': '5 języków i 4 style wizualne',
      'spec.s3Text': 'Natywny interfejs po polsku, angielsku, ukraińsku, rosyjsku i niemiecku. Dostępne motywy Light, AMOLED Pitch-Black, ZTM Poznań oraz Liquid Glass.',
      'spec.s4Title': 'Otwarty kod i automatyczne paczki',
      'spec.s4Text': 'Kod dostępny na GitHub (PolyForm Noncommercial 1.0.0), zero reklam i śledzenia. GitHub Actions codziennie sprawdza zmiany rozkładów ZTM przez SHA-256 i buduje grafy.',
      'engine.kicker': '02 / POD MASKĄ',
      'engine.title': 'Natywny Android bez kompromisów',
      'engine.desc': 'Clean Architecture + MVVM w języku Kotlin i Jetpack Compose. Bez ciężkich nakładek webowych — rozkład kompilowany jest do binarnego grafu na urządzeniu.',
      'engine.m1': 'przystanków (ZTM + 198 kolejowych)',
      'engine.m2': 'kursów w bazie rozkładów',
      'engine.m3': 'czasów odjazdów w indeksie',
      'engine.m4': 'zweryfikowanych przejść pieszych',
      'install.kicker': '03 / INSTALACJA',
      'install.title': 'Trzy przystanki do startu na Androidzie',
      'install.desc': 'Instalacja pliku APK trwa mniej niż minutę i nie wymaga sklepu Google Play.',
      'install.s1Title': 'Pobierz PyrTransit.apk',
      'install.s1Text': 'Pobierz najnowsze stabilne wydanie bezpośrednio z GitHub Releases.',
      'install.s1Link': 'Pobierz najnowszy APK →',
      'install.s2Title': 'Zezwól na instalację z przeglądarki',
      'install.s2Text': 'Otwórz pobrany plik i włącz w ustawieniach Androida „Instalowanie nieznanych aplikacji” dla przeglądarki.',
      'install.s3Title': 'Pobierz paczkę offline (~80 MB)',
      'install.s3Text': 'Przy pierwszym uruchomieniu aplikacja pobierze mapę wektorową Poznania i rozkład jazdy. Potem sieć nie jest potrzebna.',
      'install.metaSize': '~25 MB APK + ~80 MB danych offline',
      'footer.data': 'Otwarte dane ZTM Poznań, Koleje Wielkopolskie & Polregio (mkuran.pl) · © OpenStreetMap contributors, Protomaps, MapLibre',
      'footer.disclaimer': 'Niezależny projekt niekomercyjny (PolyForm Noncommercial 1.0.0). Nie jest oficjalnie powiązany z ZTM Poznań.'
    },

    en: {
      pageTitle: 'PyrTransit — Offline Public Transit Navigator for Poznań',
      metaDesc: 'PyrTransit — offline public transit navigator for Poznań and its metropolitan area (ZTM Poznań, KW / Polregio). Range-RAPTOR routing, MapLibre + PMTiles vector maps, live GTFS-RT vehicles, PEKA tPortmonetka calculator.',
      'units.mb': 'MB',
      'nav.screens': 'Screens',
      'nav.features': 'Features',
      'nav.engine': 'Architecture',
      'nav.install': 'Install',
      'hero.eyebrow': 'ZTM Poznań · KW / Polregio · Offline-first',
      'hero.title': 'Poznań transit navigation that works without internet',
      'hero.subtitle': 'Millisecond transfer routing powered by Range-RAPTOR, full metropolitan offline vector maps, live GTFS-RT vehicles, and an accurate PEKA tPortmonetka fare calculator.',
      'hero.downloadBtn': 'Download APK for Android',
      'hero.releaseLoading': 'Fetching latest release…',
      'hero.releaseFallback': 'GitHub Releases · ~25 MB · Android',
      'hero.installLink': 'How to install',
      'hero.statRaptorVal': '1–20 ms',
      'hero.statRaptor': 'Range-RAPTOR engine in RAM',
      'hero.statStops': 'stops across zones A–D',
      'hero.statAds': 'ads or trackers',
      'screens.t1': 'Offline routing',
      'screens.t2': 'Vector map',
      'screens.t3': 'PKM trains & risks',
      'screens.t4': 'PEKA calculator',
      'screens.c1': 'Rondo Kaponiera → Rondo Rataje: computed in 34 ms completely offline, with PEKA fares on every card.',
      'screens.c2': 'Offline MapLibre + PMTiles vector map showing route legs, walking transfers, and stops.',
      'screens.c3': 'PKM1 rail connection: tight 1-minute transfer alert and Koleje Wielkopolskie ticket guidance.',
      'screens.c4': 'In-trip fare comparison: PEKA tPortmonetka at 4.38 zł versus a 45-min time ticket at 6.00 zł.',
      'screens.a1': 'PyrTransit offline route search results screen',
      'screens.a2': 'Offline Poznań MapLibre and PMTiles vector map with route geometry',
      'screens.a3': 'Trip details featuring PKM1 train and tight transfer warning',
      'screens.a4': 'PEKA tPortmonetka and ZTM time ticket fare calculator screen',
      'features.kicker': '01 / FEATURES',
      'features.title': 'Built around Poznań’s actual transit network',
      'features.desc': 'Not a generic template wrapper — purpose-built for daily trips on ZTM trams, night buses, and Koleje Wielkopolskie trains, underground or without roaming.',
      'fare.tag': 'ZTM POZNAŃ FARES',
      'fare.title': 'Smart PEKA tPortmonetka calculator',
      'fare.text': 'Counts every stop along your itinerary (including the 20-minute free transfer rule) and compares stop-based PEKA fares against 15, 45, and 90-minute tickets. When a trip uses KW or Polregio rail, it clearly flags railway and Bus-Tramwaj-Kolej ticket rules.',
      'fare.p1': 'Supports both Normalny and Ulgowy 50% across zones A, B, C, and D',
      'fare.p2': 'Highlights the cheapest ticket directly on the trip summary',
      'fare.p3': 'Flags tight rail/bus transfers before a slight delay breaks them',
      'fare.routeMeta': 'Lines 223 + 221 · 10 stops · ~24 min · Zone A',
      'fare.normal': 'Normalny',
      'fare.reduced': 'Ulgowy 50%',
      'fare.cheaper': 'CHEAPER',
      'fare.stopsSub': '10 stops · transfer ≤ 20 min',
      'fare.timeTicket': 'Time ticket',
      'fare.time45': 'Czasowy 45 min',
      'fare.estSub': 'Est. travel time ~24 min',
      'map.tag': 'OFFLINE MAP & GTFS-RT',
      'map.title': 'Poznań vector map & live vehicle feeds',
      'map.text': 'Streets, tram tracks, platforms, and walkways live inside a compact MapLibre + PMTiles bundle. When online, Square Wire Protobuf fetches real-time delays and vehicle locations with ETag/304 caching.',
      'map.p1': 'Crisp Light mode and true AMOLED Dark to save battery',
      'map.p2': 'GPS proximity lock prevents premature “Departed” status',
      'map.p3': 'Peak congestion warnings and live Komunikaty ZTM notices',
      'spec.s1Title': 'In-memory Range-RAPTOR',
      'spec.s1Text': 'Precompiled binary graph on flat IntArray tables computes 3-criteria Pareto-optimal routes (arrival time, transfers, walking) using real hub walkways at Rondo Kaponiera, Górczyn PKM, and Poznań Główny.',
      'spec.s2Title': 'Trip companion & smartwatches',
      'spec.s2Text': 'Persistent progress notification and double-vibration heads-up alert 1–2 stops (or < 400 m) before your exit or transfer. Works seamlessly on Wear OS, Garmin, Mi Band, and Zepp.',
      'spec.s3Title': '5 languages & 4 visual themes',
      'spec.s3Text': 'Native localization in Polish, English, Ukrainian, Russian, and German. Switch between Light, AMOLED Pitch-Black, ZTM Poznań, and Liquid Glass.',
      'spec.s4Title': 'Source-available & automated builds',
      'spec.s4Text': 'Open source on GitHub (PolyForm Noncommercial 1.0.0) with zero ads or telemetry. GitHub Actions checks ZTM feeds daily by SHA-256 and publishes fresh RAPTOR graphs.',
      'engine.kicker': '02 / UNDER THE HOOD',
      'engine.title': 'Native Android without compromises',
      'engine.desc': 'Clean Architecture + MVVM built in Kotlin and Jetpack Compose. No web wrappers — timetables compile into a compact binary graph right on your phone.',
      'engine.m1': 'stops (ZTM + 198 rail)',
      'engine.m2': 'scheduled daily trips',
      'engine.m3': 'stop times indexed',
      'engine.m4': 'verified walking transfers',
      'install.kicker': '03 / INSTALL',
      'install.title': 'Three stops to get running on Android',
      'install.desc': 'Installing the APK takes under a minute and needs no Google Play account.',
      'install.s1Title': 'Download PyrTransit.apk',
      'install.s1Text': 'Grab the latest stable build directly from GitHub Releases.',
      'install.s1Link': 'Get the latest APK →',
      'install.s2Title': 'Allow browser installs',
      'install.s2Text': 'Open the downloaded file and enable Android’s “Install unknown apps” permission for your browser.',
      'install.s3Title': 'Fetch offline pack (~80 MB)',
      'install.s3Text': 'On first launch, the app downloads the Poznań vector map and schedule database. No internet needed afterward.',
      'install.metaSize': '~25 MB APK + ~80 MB offline pack',
      'footer.data': 'Open data by ZTM Poznań, Koleje Wielkopolskie & Polregio (mkuran.pl) · © OpenStreetMap contributors, Protomaps, MapLibre',
      'footer.disclaimer': 'Independent non-commercial project (PolyForm Noncommercial 1.0.0). Not officially affiliated with ZTM Poznań.'
    },

    uk: {
      pageTitle: 'PyrTransit — Офлайн-навігатор транспорту Познані',
      metaDesc: 'PyrTransit — офлайн-навігатор громадського транспорту Познані та агломерації (ZTM Poznań, KW / Polregio). Маршрутизація Range-RAPTOR, векторні карти MapLibre + PMTiles, живий транспорт GTFS-RT, розрахунок PEKA tPortmonetka.',
      'units.mb': 'МБ',
      'nav.screens': 'Екрани',
      'nav.features': 'Можливості',
      'nav.engine': 'Архітектура',
      'nav.install': 'Встановлення',
      'hero.eyebrow': 'ZTM Poznań · KW / Polregio · Offline-first',
      'hero.title': 'Навігатор транспорту Познані без інтернету',
      'hero.subtitle': 'Пошук пересадок за мілісекунди на рушії Range-RAPTOR, офлайн-карта всієї агломерації, живий транспорт GTFS-RT і точний розрахунок квитків PEKA tPortmonetka.',
      'hero.downloadBtn': 'Завантажити APK для Android',
      'hero.releaseLoading': 'Завантаження останнього релізу…',
      'hero.releaseFallback': 'GitHub Releases · ~25 МБ · Android',
      'hero.installLink': 'Як встановити',
      'hero.statRaptorVal': '1–20 мс',
      'hero.statRaptor': 'рушій Range-RAPTOR у RAM',
      'hero.statStops': 'зупинок у зонах A–D',
      'hero.statAds': 'реклами і трекерів',
      'screens.t1': 'Маршрути офлайн',
      'screens.t2': 'Векторна карта',
      'screens.t3': 'Потяги PKM і ризики',
      'screens.t4': 'Калькулятор PEKA',
      'screens.c1': 'Rondo Kaponiera → Rondo Rataje: розрахунок за 34 мс без мобільної мережі, з ціною PEKA на кожній картці.',
      'screens.c2': 'Векторна карта MapLibre + PMTiles: лінії маршруту, піші пересадки та всі зупинки повністю офлайн.',
      'screens.c3': 'Стиковка з потягом PKM1: попередження про коротку пересадку (1 хв) та підказка щодо квитків Koleje Wielkopolskie.',
      'screens.c4': 'Порівняння тарифів на екрані поїздки: PEKA tPortmonetka за 4,38 zł проти часового квитка 45 хв за 6,00 zł.',
      'screens.a1': 'Екран результатів пошуку маршруту офлайн у PyrTransit',
      'screens.a2': 'Офлайн-карта Познані MapLibre і PMTiles із прокладеним маршрутом',
      'screens.a3': 'Деталі поїздки з потягом PKM1 та попередженням про коротку пересадку',
      'screens.a4': 'Калькулятор вартості PEKA tPortmonetka і часових квитків ZTM',
      'features.kicker': '01 / МОЖЛИВОСТІ',
      'features.title': 'Спроєктовано під реальну мережу Познані',
      'features.desc': 'Не шаблонний агрегатор, а інструмент для щоденних поїздок трамваями ZTM, нічними автобусами та потягами Koleje Wielkopolskie — у тунелях, підземних переходах і без роумінгу.',
      'fare.tag': 'ТАРИФИ ZTM POZNAŃ',
      'fare.title': 'Розумний калькулятор PEKA tPortmonetka',
      'fare.text': 'Застосунок рахує зупинки на всьому маршруті (включно з правилом безкоштовної 20-хвилинної пересадки) та одразу порівнює позупинкову оплату з часовими квитками на 15, 45 і 90 хвилин. Якщо маршрут включає потяг KW або Polregio, екран попередить про правила залізничних квитків і Bus-Tramwaj-Kolej.',
      'fare.p1': 'Підтримка тарифів Normalny та Ulgowy 50% для зон A, B, C, D',
      'fare.p2': 'Підсвічування найдешевшого варіанта в деталях поїздки',
      'fare.p3': 'Попередження про короткі пересадки в разі затримки потяга',
      'fare.routeMeta': 'Лінії 223 + 221 · 10 зупинок · ~24 хв · Зона A',
      'fare.normal': 'Normalny',
      'fare.reduced': 'Ulgowy 50%',
      'fare.cheaper': 'ВИГІДНІШЕ',
      'fare.stopsSub': '10 зуп. · пересадка ≤ 20 хв',
      'fare.timeTicket': 'Часовий',
      'fare.time45': 'Czasowy 45 min',
      'fare.estSub': 'Оцінка поїздки ~24 хв',
      'map.tag': 'ОФЛАЙН-КАРТА І GTFS-RT',
      'map.title': 'Векторна карта Познані та транспорт наживо',
      'map.text': 'Уся геометрія вулиць, трамвайних колій, платформ і переходів вбудована в компактний пакет MapLibre + PMTiles. Коли з’являється мобільна мережа, Square Wire Protobuf підтягує реальні затримки та позиції транспорту з кешем ETag/304.',
      'map.p1': 'Світла тема та чистий AMOLED Dark без зайвої витрати батареї',
      'map.p2': 'GPS-блокування захищає від хибного статусу «Вже поїхав»',
      'map.p3': 'Попередження про затори у години пік і актуальні Komunikaty ZTM',
      'spec.s1Title': 'Range-RAPTOR в оперативній пам’яті',
      'spec.s1Text': 'Скомпільований бінарний граф на пласких масивах IntArray шукає Парето-оптимальні маршрути за трьома критеріями (час прибуття, кількість пересадок, піші переходи) з урахуванням реальних вузлів Rondo Kaponiera, Górczyn PKM та Poznań Główny.',
      'spec.s2Title': 'Супровід поїздки та смарт-годинники',
      'spec.s2Text': 'Фонове сповіщення з прогресом маршруту та подвійна вібрація Heads-Up за 1–2 зупинки (або < 400 м) до виходу й пересадки. Працює на Wear OS, Garmin, Mi Band та Zepp.',
      'spec.s3Title': '5 мов і 4 візуальні стилі',
      'spec.s3Text': 'Нативний інтерфейс польською, українською, англійською, російською та німецькою мовами. Доступні стилі Light, AMOLED Pitch-Black, фірмовий ZTM Poznań та Liquid Glass.',
      'spec.s4Title': 'Відкритий код і автозбірка розкладів',
      'spec.s4Text': 'Вихідний код відкритий на GitHub (PolyForm Noncommercial 1.0.0), без рекламних SDK і фонової телеметрії. GitHub Actions тричі на добу перевіряє розклади ZTM за SHA-256 та оновлює граф.',
      'engine.kicker': '02 / ПІД КАПОТОМ',
      'engine.title': 'Нативний Android без компромісів',
      'engine.desc': 'Чиста архітектура Clean Architecture + MVVM на Kotlin і Jetpack Compose. Жодних веб-обгорток: розклад індексується в компактний бінарний граф просто на пристрої.',
      'engine.m1': 'зупинок (ZTM + 198 залізничних)',
      'engine.m2': 'рейсів у базі розкладу',
      'engine.m3': 'зупинкових часів в індексі',
      'engine.m4': 'перевірених піших пересадок',
      'install.kicker': '03 / ВСТАНОВЛЕННЯ',
      'install.title': 'Три зупинки до запуску на Android',
      'install.desc': 'Встановлення APK займає менше хвилини і не потребує облікового запису Google Play.',
      'install.s1Title': 'Завантажте PyrTransit.apk',
      'install.s1Text': 'Завантажте актуальну стабільну збірку напряму з GitHub Releases.',
      'install.s1Link': 'Перейти до останнього APK →',
      'install.s2Title': 'Дозвольте встановлення з браузера',
      'install.s2Text': 'Відкрийте завантажений файл і за запитом Android увімкніть «Встановлення невідомих додатків» для вашого браузера.',
      'install.s3Title': 'Завантажте офлайн-пакет (~80 МБ)',
      'install.s3Text': 'Під час першого запуску застосунок сам завантажить векторну карту Познані й базу розкладів. Далі інтернет не потрібен.',
      'install.metaSize': '~25 МБ APK + ~80 МБ офлайн-даних',
      'footer.data': 'Відкриті дані ZTM Poznań, Koleje Wielkopolskie & Polregio (mkuran.pl) · © OpenStreetMap contributors, Protomaps, MapLibre',
      'footer.disclaimer': 'Незалежний некомерційний проєкт (PolyForm Noncommercial 1.0.0). Офіційно не пов’язаний із ZTM Poznań.'
    }
  };

  const state = {
    lang: 'pl',
    screenIndex: 0,
    tariff: 'normal',
    release: null,
    lastFocusEl: null
  };

  function detectInitialLanguage() {
    try {
      const saved = localStorage.getItem(LANG_STORAGE_KEY);
      if (saved && SUPPORTED_LANGS.includes(saved)) {
        return saved;
      }
    } catch (_) {
      // Ignore storage access restrictions
    }

    const browserLang = (navigator.language || 'pl').slice(0, 2).toLowerCase();
    return SUPPORTED_LANGS.includes(browserLang) ? browserLang : 'pl';
  }

  function formatDecimal(valueStr, lang) {
    return lang === 'en' ? valueStr : valueStr.replace('.', ',');
  }

  function formatSizeMb(bytes, lang) {
    const mb = (bytes / (1024 * 1024)).toFixed(1);
    const unit = TRANSLATIONS[lang]['units.mb'] || 'MB';
    return `${formatDecimal(mb, lang)} ${unit}`;
  }

  function renderReleaseMeta() {
    const metaEl = document.getElementById('release-meta');
    if (!metaEl) return;

    const dict = TRANSLATIONS[state.lang];
    if (!state.release) {
      metaEl.textContent = dict['hero.releaseFallback'];
      return;
    }

    const parts = [];
    if (state.release.version) parts.push(state.release.version);
    if (state.release.sizeBytes > 0) parts.push(formatSizeMb(state.release.sizeBytes, state.lang));
    parts.push('Android');
    metaEl.textContent = parts.join(' · ');
  }

  function renderScreen(index) {
    const safeIndex = ((index % SCREENS.length) + SCREENS.length) % SCREENS.length;
    state.screenIndex = safeIndex;

    const screen = SCREENS[safeIndex];
    const dict = TRANSLATIONS[state.lang];

    const imgEl = document.getElementById('hero-screen-img');
    const counterEl = document.getElementById('screen-counter');
    const captionEl = document.getElementById('screen-caption');

    if (imgEl) {
      imgEl.src = screen.src;
      imgEl.alt = dict[screen.altKey] || '';
    }
    if (counterEl) {
      counterEl.textContent = `0${safeIndex + 1} / 0${SCREENS.length}`;
    }
    if (captionEl) {
      captionEl.setAttribute('data-i18n', screen.captionKey);
      captionEl.textContent = dict[screen.captionKey] || '';
    }

    document.querySelectorAll('.screen-tab').forEach((tab) => {
      const isActive = Number(tab.getAttribute('data-screen')) === safeIndex;
      tab.classList.toggle('is-active', isActive);
      tab.setAttribute('aria-selected', String(isActive));
    });
  }

  function renderFareWidget() {
    const rates = FARE_RATES[state.tariff] || FARE_RATES.normal;
    const pekaEl = document.getElementById('fare-peka-price');
    const timeEl = document.getElementById('fare-time-price');
    const saveEl = document.getElementById('fare-save');

    if (pekaEl) pekaEl.textContent = `${formatDecimal(rates.peka, state.lang)} zł`;
    if (timeEl) timeEl.textContent = `${formatDecimal(rates.time, state.lang)} zł`;
    if (saveEl) saveEl.textContent = `${formatDecimal(rates.save, state.lang)} zł`;

    document.querySelectorAll('.tariff-btn').forEach((btn) => {
      const isActive = btn.getAttribute('data-tariff') === state.tariff;
      btn.classList.toggle('is-active', isActive);
      btn.setAttribute('aria-pressed', String(isActive));
    });
  }

  function applyLanguage(lang) {
    if (!SUPPORTED_LANGS.includes(lang)) return;
    state.lang = lang;

    try {
      localStorage.setItem(LANG_STORAGE_KEY, lang);
    } catch (_) {
      // Ignore storage access restrictions
    }

    const dict = TRANSLATIONS[lang];
    document.documentElement.lang = lang;
    document.title = dict.pageTitle;

    const metaDesc = document.querySelector('meta[name="description"]');
    if (metaDesc) metaDesc.setAttribute('content', dict.metaDesc);

    document.querySelectorAll('[data-i18n]').forEach((el) => {
      const key = el.getAttribute('data-i18n');
      if (key && dict[key] !== undefined) {
        el.textContent = dict[key];
      }
    });

    document.querySelectorAll('.lang-btn').forEach((btn) => {
      const isActive = btn.getAttribute('data-lang') === lang;
      btn.classList.toggle('active', isActive);
      btn.setAttribute('aria-pressed', String(isActive));
    });

    renderReleaseMeta();
    renderScreen(state.screenIndex);
    renderFareWidget();
  }

  function openLightbox(src, caption, alt) {
    const modal = document.getElementById('lightbox');
    const imgEl = document.getElementById('lightbox-img');
    const captionEl = document.getElementById('lightbox-caption');
    const closeBtn = document.getElementById('lightbox-close');
    if (!modal || !imgEl || !captionEl) return;

    state.lastFocusEl = document.activeElement;
    imgEl.src = src;
    imgEl.alt = alt || '';
    captionEl.textContent = caption || '';
    modal.hidden = false;
    document.body.style.overflow = 'hidden';
    if (closeBtn) closeBtn.focus();
  }

  function closeLightbox() {
    const modal = document.getElementById('lightbox');
    if (!modal || modal.hidden) return;

    modal.hidden = true;
    document.body.style.overflow = '';
    if (state.lastFocusEl && typeof state.lastFocusEl.focus === 'function') {
      state.lastFocusEl.focus();
    }
    state.lastFocusEl = null;
  }

  async function fetchLatestRelease() {
    const downloadBtn = document.getElementById('download-apk-btn');
    const inlineLink = document.getElementById('install-download-link');
    if (!downloadBtn) return;

    const controller = typeof AbortController !== 'undefined' ? new AbortController() : null;
    const timeoutId = controller ? setTimeout(() => controller.abort(), 6000) : null;

    try {
      const response = await fetch(REPO_API_URL, {
        headers: { Accept: 'application/vnd.github+json' },
        signal: controller ? controller.signal : undefined
      });

      if (!response.ok) {
        throw new Error(`GitHub API HTTP ${response.status}`);
      }

      const data = await response.json();
      const assets = Array.isArray(data.assets) ? data.assets : [];
      const apkAsset = assets.find(
        (asset) => typeof asset.name === 'string' && asset.name.toLowerCase().endsWith('.apk')
      );

      if (apkAsset && apkAsset.browser_download_url) {
        downloadBtn.href = apkAsset.browser_download_url;
        downloadBtn.setAttribute('download', apkAsset.name);
        if (inlineLink) {
          inlineLink.href = apkAsset.browser_download_url;
          inlineLink.setAttribute('download', apkAsset.name);
        }
        state.release = {
          version: data.tag_name || '',
          sizeBytes: Number(apkAsset.size) || 0
        };
      } else {
        const targetUrl = data.html_url || RELEASES_FALLBACK_URL;
        downloadBtn.href = targetUrl;
        if (inlineLink) inlineLink.href = targetUrl;
        state.release = {
          version: data.tag_name || '',
          sizeBytes: 0
        };
      }
    } catch (_) {
      downloadBtn.href = RELEASES_FALLBACK_URL;
      if (inlineLink) inlineLink.href = RELEASES_FALLBACK_URL;
      state.release = null;
    } finally {
      if (timeoutId) clearTimeout(timeoutId);
      renderReleaseMeta();
    }
  }

  function initRevealAnimations() {
    const elements = document.querySelectorAll('.reveal');
    if (!elements.length) return;

    if (!('IntersectionObserver' in window) || window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
      elements.forEach((el) => el.classList.add('is-visible'));
      return;
    }

    document.documentElement.classList.add('js-reveal');

    const observer = new IntersectionObserver(
      (entries, obs) => {
        entries.forEach((entry) => {
          if (entry.isIntersecting) {
            entry.target.classList.add('is-visible');
            obs.unobserve(entry.target);
          }
        });
      },
      { threshold: 0.1, rootMargin: '0px 0px -24px 0px' }
    );

    elements.forEach((el) => observer.observe(el));
  }

  function initInteractions() {
    document.querySelectorAll('.lang-btn').forEach((btn) => {
      btn.addEventListener('click', () => {
        const lang = btn.getAttribute('data-lang');
        if (lang) applyLanguage(lang);
      });
    });

    const tabs = Array.from(document.querySelectorAll('.screen-tab'));
    tabs.forEach((tab) => {
      tab.addEventListener('click', () => {
        const idx = Number(tab.getAttribute('data-screen'));
        if (!Number.isNaN(idx)) renderScreen(idx);
      });

      tab.addEventListener('keydown', (event) => {
        if (event.key === 'ArrowRight' || event.key === 'ArrowDown') {
          event.preventDefault();
          const next = (state.screenIndex + 1) % SCREENS.length;
          renderScreen(next);
          if (tabs[next]) tabs[next].focus();
        } else if (event.key === 'ArrowLeft' || event.key === 'ArrowUp') {
          event.preventDefault();
          const prev = (state.screenIndex - 1 + SCREENS.length) % SCREENS.length;
          renderScreen(prev);
          if (tabs[prev]) tabs[prev].focus();
        }
      });
    });

    const prevBtn = document.getElementById('screen-prev');
    if (prevBtn) {
      prevBtn.addEventListener('click', () => renderScreen(state.screenIndex - 1));
    }

    const nextBtn = document.getElementById('screen-next');
    if (nextBtn) {
      nextBtn.addEventListener('click', () => renderScreen(state.screenIndex + 1));
    }

    document.querySelectorAll('.tariff-btn').forEach((btn) => {
      btn.addEventListener('click', () => {
        const tariff = btn.getAttribute('data-tariff');
        if (tariff && FARE_RATES[tariff]) {
          state.tariff = tariff;
          renderFareWidget();
        }
      });
    });

    const heroTrigger = document.getElementById('hero-screen-trigger');
    if (heroTrigger) {
      heroTrigger.addEventListener('click', () => {
        const screen = SCREENS[state.screenIndex];
        const dict = TRANSLATIONS[state.lang];
        openLightbox(screen.src, dict[screen.captionKey], dict[screen.altKey]);
      });
    }

    document.querySelectorAll('[data-lightbox-src]').forEach((trigger) => {
      trigger.addEventListener('click', () => {
        const src = trigger.getAttribute('data-lightbox-src');
        const key = trigger.getAttribute('data-lightbox-key');
        const dict = TRANSLATIONS[state.lang];
        const img = trigger.querySelector('img');
        openLightbox(src, key ? dict[key] : '', img ? img.alt : '');
      });
    });

    const closeBtn = document.getElementById('lightbox-close');
    const backdrop = document.getElementById('lightbox-backdrop');
    if (closeBtn) closeBtn.addEventListener('click', closeLightbox);
    if (backdrop) backdrop.addEventListener('click', closeLightbox);

    document.addEventListener('keydown', (event) => {
      if (event.key === 'Escape') closeLightbox();
    });
  }

  document.addEventListener('DOMContentLoaded', () => {
    initInteractions();
    applyLanguage(detectInitialLanguage());
    initRevealAnimations();
    fetchLatestRelease();
  });
})();
