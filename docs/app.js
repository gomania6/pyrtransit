(() => {
  'use strict';

  const REPO_API_URL = 'https://api.github.com/repos/gomania6/pyrtransit/releases/latest';
  const RELEASES_FALLBACK_URL = 'https://github.com/gomania6/pyrtransit/releases/latest';
  const LANG_STORAGE_KEY = 'pyrtransit_lang';
  const SUPPORTED_LANGS = ['pl', 'ru', 'en', 'uk'];

  const TRANSLATIONS = {
    ru: {
      pageTitle: 'PyrTransit — Офлайн-навигатор транспорта Познани',
      metaDesc: 'PyrTransit — офлайн-навигатор общественного транспорта Познани и агломерации (ZTM Poznań, Swarzędz SKA, KW / POLREGIO). Маршрутизация RAPTOR от 5 мс, живой транспорт GTFS-RT, расчёт PEKA tPortmonetka.',
      'units.ms': 'мс',
      'units.mb': 'МБ',
      'units.min': 'мин',
      'hero.title': 'Навигатор общественного транспорта Познани, который работает без интернета',
      'hero.subtitle': 'Маршрутизация от <strong>5 мс</strong> (алгоритм RAPTOR), офлайн-карта всей агломерации (<code>A / B / C / D</code>), живой транспорт на карте (<code>GTFS-RT</code>), точный расчёт <code>PEKA tPortmonetka</code> и <code>Bilety czasowe</code>, 0 рекламы.',
      'hero.downloadBtn': 'Скачать APK для Android',
      'hero.openWebBtn': 'Открыть Web-версию (iOS / PC)',
      'hero.openWebMeta': 'PWA • ~1.5 МБ • iOS Safari & Desktop',
      'hero.releaseLoading': 'Загрузка последнего релиза…',
      'hero.releaseFallback': 'GitHub Releases • ~25 МБ • Android',
      'hero.installLink': 'Как установить',
      'hero.statRaptorVal': 'от 5 <small>мс</small>',
      'hero.statRaptor': 'движок RAPTOR',
      'hero.statZones': 'все зоны офлайн',
      'hero.statAds': 'рекламы и трекеров',
      'mockup.header': 'Показано 14 вар. • RAPTOR 3 мс',
      'mockup.scheduled': 'По расписанию',
      'mockup.showLater': '↓ Показать позже',
      'mockup.showEarlier': '↑ Показать раньше',
      'features.kicker': 'Возможности',
      'features.title': 'Создан для реальных поездок по Познани',
      'features.desc': 'Всё, что нужно каждый день в ZTM Poznań и пригороде — быстро, точно и без зависимости от мобильной сети.',
      'features.f1Title': '100% Офлайн-работа',
      'features.f1Text': 'Расписание ZTM Poznań, Swarzędz SKA, поездов KW/POLREGIO, поиск адресов и векторная карта Познани работают даже в туннелях и без роуминга.',
      'features.f2Title': 'Молниеносный движок RAPTOR (от 5 мс)',
      'features.f2Text': 'Поиск оптимальных пересадок по Парето (время в пути, минимум пересадок и пеших участков) с учётом реальных переходов на хабах Rondo Kaponiera, Górczyn PKM и Poznań Główny.',
      'features.f3Title': 'Живой транспорт и прогноз пробок',
      'features.f3Text': 'Отслеживание автобусов и трамваев в реальном времени (GTFS-RT), предупреждения о заторах в часы пик и актуальные сообщения Komunikaty ZTM.',
      'features.f4Title': 'Умный калькулятор билетов ZTM',
      'features.f4Text': 'Автоматическое сравнение поостановочной оплаты PEKA tPortmonetka (с учётом правила 20-минутной пересадки) и временных билетов (15 / 45 / 90 мин, Normalny и Ulgowy 50%), плюс подсказки по поездам KW / POLREGIO.',
      'features.f5Title': 'Уведомления в пути и для смарт-часов',
      'features.f5Text': 'Фоновое сопровождение поездки с вибрацией на телефоне и часах перед нужной остановкой и пересадкой — не нужно постоянно смотреть в экран.',
      'features.f6Title': 'Без рекламы, трекеров и подписки',
      'features.f6Text': 'Полностью открытый исходный код на GitHub, никаких рекламных баннеров и сбора геолокации. Автообновление базы расписаний 3 раза в сутки.',
      'install.kicker': 'Быстрый старт',
      'install.title': 'Как установить APK на Android',
      'install.desc': 'Установка занимает меньше минуты и не требует Google Play.',
      'install.s1Title': 'Скачайте файл PyrTransit.apk',
      'install.s1Text': 'Нажмите кнопку скачивания выше — загрузится последняя стабильная сборка напрямую из GitHub Releases.',
      'install.s2Title': 'Разрешите установку из браузера',
      'install.s2Text': 'Откройте скачанный APK и при запросе Android включите разрешение «Установка неизвестных приложений» для вашего браузера.',
      'install.s3Title': 'Запустите и скачайте офлайн-данные',
      'install.s3Text': 'При первом запуске приложение само скачает офлайн-карту Познани и расписание (~80 МБ). После этого интернет больше не обязателен.',
      'footer.data': 'Открытые данные ZTM Poznań • OpenStreetMap • 2026'
    },

    pl: {
      pageTitle: 'PyrTransit — Nawigator komunikacji miejskiej Poznania offline',
      metaDesc: 'PyrTransit — nawigator komunikacji miejskiej Poznania i aglomeracji offline (ZTM Poznań, Swarzędz SKA, KW / POLREGIO). Wyznaczanie tras RAPTOR od 5 ms, pojazdy na żywo GTFS-RT, kalkulator PEKA tPortmonetka.',
      'units.ms': 'ms',
      'units.mb': 'MB',
      'units.min': 'min',
      'hero.title': 'Nawigator komunikacji miejskiej Poznania, który działa bez internetu',
      'hero.subtitle': 'Wyszukiwanie tras od <strong>5 ms</strong> (algorytm RAPTOR), mapa offline całej aglomeracji (<code>A / B / C / D</code>), pojazdy na żywo (<code>GTFS-RT</code>), dokładny kalkulator <code>PEKA tPortmonetka</code> i <code>Biletów czasowych</code>, 0 reklam.',
      'hero.downloadBtn': 'Pobierz APK na Androida',
      'hero.openWebBtn': 'Otwórz wersję Web (iOS / PC)',
      'hero.openWebMeta': 'PWA • ~1.5 MB • iOS Safari & Desktop',
      'hero.releaseLoading': 'Sprawdzanie najnowszej wersji…',
      'hero.releaseFallback': 'GitHub Releases • ~25 MB • Android',
      'hero.installLink': 'Jak zainstalować',
      'hero.statRaptorVal': 'od 5 <small>ms</small>',
      'hero.statRaptor': 'silnik RAPTOR',
      'hero.statZones': 'strefy offline',
      'hero.statAds': 'reklam i trackerów',
      'mockup.header': 'Pokazano 14 war. • RAPTOR 3 ms',
      'mockup.scheduled': 'Rozkładowo',
      'mockup.showLater': '↓ Pokaż później',
      'mockup.showEarlier': '↑ Pokaż wcześniej',
      'features.kicker': 'Funkcje',
      'features.title': 'Stworzony do codziennych podróży po Poznaniu',
      'features.desc': 'Wszystko, czego potrzebujesz w ZTM Poznań i okolicach — błyskawicznie, precyzyjnie i bez zasięgu sieci.',
      'features.f1Title': '100% Działania Offline',
      'features.f1Text': 'Rozkłady ZTM Poznań, Swarzędz SKA, pociągów KW/POLREGIO, wyszukiwarka adresów i mapa wektorowa Poznania działają w tunelach i bez roamingu.',
      'features.f2Title': 'Błyskawiczny silnik RAPTOR (od 5 ms)',
      'features.f2Text': 'Optymalne przesiadki Pareto (czas przejazdu, minimum przesiadek i dojść) z uwzględnieniem realnych przejść na węzłach Rondo Kaponiera, Górczyn PKM i Poznań Główny.',
      'features.f3Title': 'Pojazdy na żywo i prognoza korków',
      'features.f3Text': 'Śledzenie autobusów i tramwajów w czasie rzeczywistym (GTFS-RT), ostrzeżenia o korkach w godzinach szczytu oraz aktualne Komunikaty ZTM.',
      'features.f4Title': 'Inteligentny kalkulator biletów ZTM',
      'features.f4Text': 'Automatyczne porównanie opłaty przystankowej PEKA tPortmonetka (z zasadą przesiadki do 20 minut) oraz biletów czasowych (15 / 45 / 90 min, Normalny i Ulgowy 50%) oraz wskazówki dla pociągów KW / POLREGIO.',
      'features.f5Title': 'Powiadomienia w trasie i na smartwatch',
      'features.f5Text': 'Prowadzenie podróży w tle z wibracją na telefonie i zegarku przed właściwym przystankiem oraz przesiadką.',
      'features.f6Title': 'Bez reklam, trackerów i abonamentu',
      'features.f6Text': 'Otwarty kod źródłowy na GitHub, zero reklam i śledzenia lokalizacji. Automatyczna aktualizacja rozkładów 3 razy na dobę.',
      'install.kicker': 'Szybki start',
      'install.title': 'Jak zainstalować APK na Androidzie',
      'install.desc': 'Instalacja zajmuje mniej niż minutę i nie wymaga Google Play.',
      'install.s1Title': 'Pobierz plik PyrTransit.apk',
      'install.s1Text': 'Kliknij przycisk pobierania powyżej — pobierze się najnowsze stabilne wydanie bezpośrednio z GitHub Releases.',
      'install.s2Title': 'Zezwól na instalację z przeglądarki',
      'install.s2Text': 'Otwórz pobrany plik APK i włącz w ustawieniach Androida opcję „Instalowanie nieznanych aplikacji” dla swojej przeglądarki.',
      'install.s3Title': 'Uruchom i pobierz dane offline',
      'install.s3Text': 'Przy pierwszym uruchomieniu aplikacja sama pobierze mapę offline Poznania i rozkłady (~80 MB). Potem internet nie jest wymagany.',
      'footer.data': 'Otwarte dane ZTM Poznań • OpenStreetMap • 2026'
    },

    en: {
      pageTitle: 'PyrTransit — Offline Public Transit Navigator for Poznań',
      metaDesc: 'PyrTransit — offline public transit navigator for Poznań and its metropolitan area (ZTM Poznań, Swarzędz SKA, KW / POLREGIO). RAPTOR routing from 5 ms, live GTFS-RT vehicles, PEKA tPortmonetka calculator.',
      'units.ms': 'ms',
      'units.mb': 'MB',
      'units.min': 'min',
      'hero.title': 'Poznań public transit navigator that works without internet',
      'hero.subtitle': 'Routing from <strong>5 ms</strong> (RAPTOR algorithm), full metropolitan offline map (<code>A / B / C / D</code>), live vehicles on map (<code>GTFS-RT</code>), accurate <code>PEKA tPortmonetka</code> &amp; <code>Time Tickets</code> fares, 0 ads.',
      'hero.downloadBtn': 'Download APK for Android',
      'hero.openWebBtn': 'Open Web App (iOS / PC)',
      'hero.openWebMeta': 'PWA • ~1.5 MB • iOS Safari & Desktop',
      'hero.releaseLoading': 'Fetching latest release…',
      'hero.releaseFallback': 'GitHub Releases • ~25 MB • Android',
      'hero.installLink': 'How to install',
      'hero.statRaptorVal': 'from 5 <small>ms</small>',
      'hero.statRaptor': 'RAPTOR engine',
      'hero.statZones': 'offline zones',
      'hero.statAds': 'ads or trackers',
      'mockup.header': 'Shown 14 opt. • RAPTOR 3 ms',
      'mockup.scheduled': 'Scheduled',
      'mockup.showLater': '↓ Show later',
      'mockup.showEarlier': '↑ Show earlier',
      'features.kicker': 'Features',
      'features.title': 'Built for real commutes across Poznań',
      'features.desc': 'Everything you need daily in ZTM Poznań and the suburbs — fast, accurate, and independent of mobile signal.',
      'features.f1Title': '100% Offline-First',
      'features.f1Text': 'Schedules for ZTM Poznań, Swarzędz SKA, KW/POLREGIO trains, address search, and a vector map of Poznań work even in tunnels or without roaming.',
      'features.f2Title': 'Blazing-Fast RAPTOR Engine (from 5 ms)',
      'features.f2Text': 'Pareto-optimal transfers (travel time, fewest transfers and walking) factoring in real hub walkways at Rondo Kaponiera, Górczyn PKM, and Poznań Główny.',
      'features.f3Title': 'Live Vehicles & Traffic Forecasts',
      'features.f3Text': 'Real-time bus and tram tracking (GTFS-RT), rush-hour congestion warnings, and live Komunikaty ZTM service alerts.',
      'features.f4Title': 'Smart ZTM Fare Calculator',
      'features.f4Text': 'Automatic comparison between stop-based PEKA tPortmonetka (including the 20-minute transfer rule) and time tickets (15 / 45 / 90 min, Normalny & Ulgowy 50%), plus KW / POLREGIO train hints.',
      'features.f5Title': 'Live Trip & Smartwatch Alerts',
      'features.f5Text': 'Background trip companion that vibrates on your phone and smartwatch right before your stop or transfer.',
      'features.f6Title': 'Zero Ads, Trackers, or Subscriptions',
      'features.f6Text': '100% open source on GitHub with no ad banners or location tracking. Automatic schedule database updates 3 times a day.',
      'install.kicker': 'Quick Start',
      'install.title': 'How to install the APK on Android',
      'install.desc': 'Takes under a minute — no Google Play required.',
      'install.s1Title': 'Download PyrTransit.apk',
      'install.s1Text': 'Tap the download button above to get the latest stable build directly from GitHub Releases.',
      'install.s2Title': 'Allow installs from your browser',
      'install.s2Text': 'Open the downloaded APK and grant Android’s “Install unknown apps” permission for your browser when prompted.',
      'install.s3Title': 'Launch & download offline pack',
      'install.s3Text': 'On first launch, the app automatically downloads the Poznań offline map and timetable (~80 MB). After that, no internet is needed.',
      'footer.data': 'Open data by ZTM Poznań • OpenStreetMap • 2026'
    },

    uk: {
      pageTitle: 'PyrTransit — Офлайн-навігатор транспорту Познані',
      metaDesc: 'PyrTransit — офлайн-навігатор громадського транспорту Познані та агломерації (ZTM Poznań, Swarzędz SKA, KW / POLREGIO). Маршрутизація RAPTOR від 5 мс, живий транспорт GTFS-RT, розрахунок PEKA tPortmonetka.',
      'units.ms': 'мс',
      'units.mb': 'МБ',
      'units.min': 'хв',
      'hero.title': 'Навігатор громадського транспорту Познані, який працює без інтернету',
      'hero.subtitle': 'Маршрутизація від <strong>5 мс</strong> (алгоритм RAPTOR), офлайн-карта всієї агломерації (<code>A / B / C / D</code>), живий транспорт на карті (<code>GTFS-RT</code>), точний розрахунок <code>PEKA tPortmonetka</code> та <code>Bilety czasowe</code>, 0 реклами.',
      'hero.downloadBtn': 'Завантажити APK для Android',
      'hero.openWebBtn': 'Відкрити Web-версію (iOS / PC)',
      'hero.openWebMeta': 'PWA • ~1.5 МБ • iOS Safari & Desktop',
      'hero.releaseLoading': 'Завантаження останнього релізу…',
      'hero.releaseFallback': 'GitHub Releases • ~25 МБ • Android',
      'hero.installLink': 'Як встановити',
      'hero.statRaptorVal': 'від 5 <small>мс</small>',
      'hero.statRaptor': 'рушій RAPTOR',
      'hero.statZones': 'усі зони офлайн',
      'hero.statAds': 'реклами і трекерів',
      'mockup.header': 'Показано 14 вар. • RAPTOR 3 мс',
      'mockup.scheduled': 'За розкладом',
      'mockup.showLater': '↓ Показати пізніше',
      'mockup.showEarlier': '↑ Показати раніше',
      'features.kicker': 'Можливості',
      'features.title': 'Створений для реальних поїздок Познанню',
      'features.desc': 'Усе необхідне щодня у ZTM Poznań та передмісті — швидко, точно й без залежності від мобільної мережі.',
      'features.f1Title': '100% Офлайн-робота',
      'features.f1Text': 'Розклад ZTM Poznań, Swarzędz SKA, потягів KW/POLREGIO, пошук адрес і векторна карта Познані працюють навіть у тунелях і без роумінгу.',
      'features.f2Title': 'Блискавичний рушій RAPTOR (від 5 мс)',
      'features.f2Text': 'Пошук оптимальних пересадок за Парето (час у дорозі, мінімум пересадок і піших ділянок) з урахуванням реальних переходів на вузлах Rondo Kaponiera, Górczyn PKM та Poznań Główny.',
      'features.f3Title': 'Живий транспорт і прогноз заторів',
      'features.f3Text': 'Відстеження автобусів і трамваїв у реальному часі (GTFS-RT), попередження про затори у години пік та актуальні повідомлення Komunikaty ZTM.',
      'features.f4Title': 'Розумний калькулятор квитків ZTM',
      'features.f4Text': 'Автоматичне порівняння позупинкової оплати PEKA tPortmonetka (з урахуванням правила 20-хвилинної пересадки) та часових квитків (15 / 45 / 90 хв, Normalny і Ulgowy 50%), плюс підказки щодо потягів KW / POLREGIO.',
      'features.f5Title': 'Сповіщення в дорозі та для смарт-годинників',
      'features.f5Text': 'Фоновий супровід поїздки з вібрацією на телефоні та годиннику перед потрібною зупинкою й пересадкою.',
      'features.f6Title': 'Без реклами, трекерів і підписки',
      'features.f6Text': 'Повністю відкритий вихідний код на GitHub, жодної реклами чи збору геолокації. Автооновлення бази розкладів 3 рази на добу.',
      'install.kicker': 'Швидкий старт',
      'install.title': 'Як встановити APK на Android',
      'install.desc': 'Встановлення займає менше хвилини і не потребує Google Play.',
      'install.s1Title': 'Завантажте файл PyrTransit.apk',
      'install.s1Text': 'Натисніть кнопку завантаження вище — завантажиться остання стабільна збірка напряму з GitHub Releases.',
      'install.s2Title': 'Дозвольте встановлення з браузера',
      'install.s2Text': 'Відкрийте завантажений APK і за запитом Android увімкніть дозвіл «Встановлення невідомих додатків» для вашого браузера.',
      'install.s3Title': 'Запустіть і завантажте офлайн-дані',
      'install.s3Text': 'Під час першого запуску застосунок сам завантажить офлайн-карту Познані та розклад (~80 МБ). Після цього інтернет більше не потрібен.',
      'footer.data': 'Відкриті дані ZTM Poznań • OpenStreetMap • 2026'
    }
  };

  const MOCKUP_PAGES = [
    [
      { dep: '03:16', arr: '03:36', dur: 20, price: '4.10 zł', lines: [{ code: '223', type: 'night' }] },
      { dep: '03:46', arr: '04:06', dur: 20, price: '4.10 zł', lines: [{ code: '213', type: 'night' }] },
      { dep: '04:20', arr: '05:04', dur: 44, price: '5.36 zł', lines: [{ code: '183', type: 'day' }, { code: '11', type: 'day' }] },
      { dep: '04:45', arr: '05:10', dur: 25, price: '4.20 zł', lines: [{ code: '227', type: 'night' }, { code: '14', type: 'day' }] },
      { dep: '04:56', arr: '05:14', dur: 18, price: '4.40 zł', lines: [{ code: '7', type: 'day' }] }
    ],
    [
      { dep: '05:11', arr: '05:29', dur: 18, price: '4.40 zł', lines: [{ code: '7', type: 'day' }] },
      { dep: '05:25', arr: '05:44', dur: 19, price: '4.40 zł', lines: [{ code: '7', type: 'day' }] },
      { dep: '05:38', arr: '05:56', dur: 18, price: '4.40 zł', lines: [{ code: '7', type: 'day' }] },
      { dep: '05:47', arr: '06:08', dur: 21, price: '4.20 zł', lines: [{ code: '6', type: 'day' }, { code: '14', type: 'day' }] },
      { dep: '05:55', arr: '06:13', dur: 18, price: '4.40 zł', lines: [{ code: '7', type: 'day' }] }
    ]
  ];

  const state = {
    lang: 'ru',
    swapped: false,
    laterPage: false,
    release: null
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

    const browserLang = (navigator.language || 'ru').slice(0, 2).toLowerCase();
    return SUPPORTED_LANGS.includes(browserLang) ? browserLang : 'ru';
  }

  function formatSizeMb(bytes, lang) {
    const mb = (bytes / (1024 * 1024)).toFixed(1);
    const unit = TRANSLATIONS[lang]['units.mb'] || 'MB';
    return lang === 'en' ? `${mb} ${unit}` : `${mb.replace('.', ',')} ${unit}`;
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
    metaEl.textContent = parts.join(' • ');
  }

  function renderMockup() {
    const dict = TRANSLATIONS[state.lang];
    const headerTitleEl = document.getElementById('mockup-header-title');
    const fromEl = document.getElementById('mockup-from');
    const toEl = document.getElementById('mockup-to');
    const resultsEl = document.getElementById('mockup-results');
    const laterBtn = document.getElementById('mockup-later-btn');

    if (!resultsEl) return;

    if (headerTitleEl) headerTitleEl.textContent = dict['mockup.header'];
    if (fromEl) fromEl.textContent = state.swapped ? 'Głogowska/Hetmańska' : 'Rondo Śródka';
    if (toEl) toEl.textContent = state.swapped ? 'Rondo Śródka' : 'Głogowska/Hetmańska';
    if (laterBtn) {
      laterBtn.textContent = state.laterPage ? dict['mockup.showEarlier'] : dict['mockup.showLater'];
    }

    const items = MOCKUP_PAGES[state.laterPage ? 1 : 0];
    const minUnit = dict['units.min'];
    const schedLabel = dict['mockup.scheduled'];

    resultsEl.innerHTML = items
      .map((item) => {
        const linePills = item.lines
          .map((l) => `<span class="app-line-pill ${l.type}">${l.code}</span>`)
          .join('');

        return `
          <div class="app-route-card">
            <div class="app-col-left">
              <span class="app-sched-label">${schedLabel}</span>
              <span class="app-dep-time">${item.dep}</span>
            </div>
            <div class="app-col-mid">
              <div class="app-lines-row">${linePills}</div>
              <div class="app-times-row">
                <span class="app-time-chip start">${item.dep}</span>
                <span>• ${item.dur} ${minUnit} •</span>
                <span class="app-time-chip end">${item.arr}</span>
              </div>
            </div>
            <div class="app-col-right">
              <span class="app-dur">${item.dur} ${minUnit}</span>
              <span class="app-price">${item.price}</span>
            </div>
          </div>
        `;
      })
      .join('');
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

    document.querySelectorAll('[data-i18n-html]').forEach((el) => {
      const key = el.getAttribute('data-i18n-html');
      if (key && dict[key] !== undefined) {
        el.innerHTML = dict[key];
      }
    });

    document.querySelectorAll('.lang-btn').forEach((btn) => {
      const isActive = btn.getAttribute('data-lang') === lang;
      btn.classList.toggle('active', isActive);
      btn.setAttribute('aria-pressed', String(isActive));
    });

    renderReleaseMeta();
    renderMockup();
  }

  async function fetchLatestRelease() {
    const downloadBtn = document.getElementById('download-apk-btn');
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
        state.release = {
          version: data.tag_name || '',
          sizeBytes: Number(apkAsset.size) || 0
        };
      } else {
        downloadBtn.href = data.html_url || RELEASES_FALLBACK_URL;
        state.release = {
          version: data.tag_name || '',
          sizeBytes: 0
        };
      }
    } catch (_) {
      downloadBtn.href = RELEASES_FALLBACK_URL;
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

    const observer = new IntersectionObserver(
      (entries, obs) => {
        entries.forEach((entry) => {
          if (entry.isIntersecting) {
            entry.target.classList.add('is-visible');
            obs.unobserve(entry.target);
          }
        });
      },
      { threshold: 0.12, rootMargin: '0px 0px -30px 0px' }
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

    const swapBtn = document.getElementById('mockup-swap');
    if (swapBtn) {
      swapBtn.addEventListener('click', () => {
        state.swapped = !state.swapped;
        renderMockup();
      });
    }

    const laterBtn = document.getElementById('mockup-later-btn');
    if (laterBtn) {
      laterBtn.addEventListener('click', () => {
        state.laterPage = !state.laterPage;
        renderMockup();
      });
    }
  }

  document.addEventListener('DOMContentLoaded', () => {
    initInteractions();
    applyLanguage(detectInitialLanguage());
    initRevealAnimations();
    fetchLatestRelease();
  });
})();
