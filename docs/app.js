(() => {
  'use strict';

  const VERSION_MANIFEST_URL = './version.json';
  const LANG_STORAGE_KEY = 'pyrtransit_lang';
  const SUPPORTED_LANGS = ['pl', 'en', 'ru', 'uk'];

  const SHOTS = [
    { src: 'screenshots/home.jpg', captionKey: 'shot.0' },
    { src: 'screenshots/results.jpg', captionKey: 'shot.1' },
    { src: 'screenshots/details.jpg', captionKey: 'shot.2' },
    { src: 'screenshots/route-map.jpg', captionKey: 'shot.3' },
    { src: 'screenshots/live-map.jpg', captionKey: 'shot.4' },
    { src: 'screenshots/timetables.jpg', captionKey: 'shot.5' }
  ];

  const FALLBACK_RELEASE = {
    version: 'v1.0.6.111226',
    releaseDate: '11.12.2026',
    apkSizeMb: 25.1,
    sha256: '520b847c6b6bb3f23e2215efa123177017da62d311d44fdc28f2a08ef54f5a60',
    apkUrl: 'https://github.com/gomania6/pyrtransit/releases/latest/download/PyrTransit.apk',
    releasesUrl: 'https://github.com/gomania6/pyrtransit/releases/latest',
    changelog: [
      'Połączenie słupków przystankowych o tej samej nazwie w jeden czytelny znacznik na mapie na żywo',
      'Uproszczona, bardziej czytelna tablica wirtualna przystanku z kompaktowym znacznikiem strefy (A–D)',
      'Nowa opcja automatycznych aktualizacji rozkładu i mapy przez Wi-Fi lub dane komórkowe',
      'Dokładniejszy dobór najbliższego przystanku pieszego i szersze okno wyszukiwania połączeń'
    ],
    changelogI18n: {
      pl: [
        'Połączenie słupków przystankowych o tej samej nazwie w jeden czytelny znacznik na mapie na żywo',
        'Uproszczona, bardziej czytelna tablica wirtualna przystanku z kompaktowym znacznikiem strefy (A–D)',
        'Nowa opcja automatycznych aktualizacji rozkładu i mapy przez Wi-Fi lub dane komórkowe',
        'Dokładniejszy dobór najbliższego przystanku pieszego i szersze okno wyszukiwania połączeń'
      ],
      en: [
        'Merged same-name stop platforms into one marker on the live map',
        'Simplified stop departure board with a compact zone badge (A–D)',
        'Added Wi-Fi-only / mobile data toggle for automatic schedule and map updates',
        'Improved nearest-stop pedestrian selection and wider departure search window'
      ],
      ru: [
        'Платформы одноимённых остановок объединены в один маркер на живой карте',
        'Упрощено табло остановки, зона (A–D) выведена компактным кружком',
        'Добавлен выбор сети для автообновлений расписания и карты (Wi-Fi или мобильные данные)',
        'Уточнён выбор ближайшей остановки пешком и расширено окно поиска рейсов'
      ],
      uk: [
        'Платформи однойменних зупинок об’єднано в один маркер на живій карті',
        'Спрощено табло зупинки, зона (A–D) виведена компактним кружком',
        'Додано вибір мережі для автооновлень розкладу та карти (Wi-Fi або мобільні дані)',
        'Уточнено вибір найближчої зупинки пішки та розширено вікно пошуку рейсів'
      ]
    }
  };

  const TRANSLATIONS = {
    pl: {
      pageTitle: 'PyrTransit — nawigator komunikacji w Poznaniu (ZTM i PKM)',
      metaDesc: 'PyrTransit — nawigator komunikacji w Poznaniu (ZTM i PKM). Szuka tras w ułamku sekundy bez internetu, liczy bilety PEKA tPortmonetka i pilnuje przesiadek. Zero reklam.',
      'units.mb': 'MB',
      'nav.screens': 'Ekrany',
      'nav.how': 'Jak to działa',
      'hero.title': 'PyrTransit — nawigator komunikacji w Poznaniu (ZTM i PKM)',
      'hero.subtitle': 'Szuka tras w ułamku sekundy bez internetu, liczy bilety PEKA tPortmonetka i pilnuje przesiadek. Zero reklam.',
      'hero.downloadBtn': 'Pobierz APK (Android)',
      'hero.installHint': 'Po pobraniu otwórz plik i zezwól przeglądarce na instalację. Przy pierwszym starcie aplikacja pobierze mapę i rozkład offline (~80 MB).',
      'hero.shaToggle': 'SHA-256 i zmiany w wersji',
      'hero.copy': 'Kopiuj',
      'hero.copied': 'Skopiowano',
      's1.title': 'Wyszukiwanie w 14 ms i bilety PEKA (Bejmy)',
      's1.lead': 'Górczyn PKM → Uniwersytet Przyrodniczy: 10 wariantów od ręki, z odliczaniem na żywo i kosztem przejazdu.',
      's1.f1': 'Pokazuje najbliższe odjazdy z licznikiem na żywo (Za ((•)) 1 min) oraz alternatywne linie na tym samym odcinku (np. 5 i 14).',
      's1.f2': 'Ostrzega o krótkiej przesiadce (np. 2 min na Dworcu Zachodnim) i zatorach na trasie autobusu, zanim kurs ucieknie.',
      's1.f3': 'W sekcji Bejmy porównuje PEKA tPortmonetkę (4,50 zł) z biletami czasowymi (15/45/90 min) z buforem na opóźnienia.',
      's2.title': 'Mapa offline (PMTiles) i tryb „Jadę”',
      's2.lead': 'Cały przebieg trasy na wektorowej mapie Poznania, osi czasu i w aktywnym prowadzeniu.',
      's2.f1': 'Działa w tunelu PST i bez pakietu danych — mapa ulic, torowisk i rozkład są zapisane w telefonie.',
      's2.f2': 'Czytelnie rozdziela kolory odcinków (17 na zielono, przesiadka 2 min, 11 na żółto) i zaznacza żywą pozycję tramwaju.',
      's2.f3': 'Po kliknięciu „Jadę” podpowiada tempo kroku na przystanek, usypia GPS w pojeździe i wibruje przed wysiadką (także na smartwatchu).',
      's3.title': 'Pojazdy na żywo, przystanki i rozkłady',
      's3.lead': 'Podgląd wszystkich tramwajów i autobusów w mieście oraz pełne rozkłady w jednym miejscu.',
      's3.f1': 'Na mapie Live ZTM widać wszystkie kursy w ruchu (ponad 400 pojazdów w szczycie) z filtrem na bimby, autobusy i konkretne linie.',
      's3.f2': 'Dotknięcie przystanku otwiera zbiorczą tablicę odjazdów ze wszystkich słupków razem, ze znacznikiem strefy A–D.',
      's3.f3': 'W rozkładach są osobne zakładki na bimby, autobusy i pociągi (KW/Polregio), szybka lista ostatnich linii oraz bieżące Komunikaty ZTM.',
      'how.title': 'Jak to działa',
      'how.h1': 'Szybkie wyszukiwanie bez sieci',
      'how.d1': 'Rozkład ZTM Poznań, linii nocnych i pociągów KW/Polregio (3 556 przystanków, ponad 52 tys. kursów) jest skompilowany do binarnego grafu o wadze ~2 MB. Aplikacja otwiera go bezpośrednio z pamięci (mmap) bez SQLite, więc wyznaczenie trasy trwa kilka milisekund.',
      'how.h2': 'Mapa offline i chodniki',
      'how.d2': 'Mapa Poznania i okolic mieści się w pojedynczym pliku wektorowym PMTiles z OpenStreetMap, razem z lokalnym grafem przejść pieszych i wyszukiwarką adresów.',
      'how.h3': 'Aktualność danych i prywatność',
      'how.d3': 'Baza rozkładów buduje się automatycznie 3 razy dziennie z otwartych danych ZTM Poznań oraz Kolei Wielkopolskich / Polregio (mkuran.pl). Gdy masz internet, pozycje i opóźnienia (GTFS-RT) pobierają się prosto z ZTM. Aplikacja nie ma reklam, analityki ani własnego serwera — Twoja lokalizacja GPS nie opuszcza telefonu.',
      'footer.note': 'Niezależny projekt niekomercyjny (PolyForm Noncommercial 1.0.0). Nie jest powiązany z ZTM Poznań.',
      'footer.issue': 'Zgłoś błąd lub pomysł',
      'footer.releases': 'Wydania',
      'shot.0': 'Ekran główny w motywie Bimba & Bus: szybkie skróty Chata / Fyrtel i historia podróży.',
      'shot.1': 'Wyniki Górczyn PKM → Uniwersytet Przyrodniczy (14 ms) z licznikami na żywo i ceną PEKA tPortmonetka.',
      'shot.2': 'Szczegóły przesiadki na Dworcu Zachodnim, alternatywy (5, 14) i rekomendacja biletu Bejmy.',
      'shot.3': 'Mapa wektorowa offline (PMTiles) z trasą 17 → 11, osią czasu i przyciskiem trybu Jadę.',
      'shot.4': 'Mapa pojazdów na żywo Live ZTM (415 pojazdów) z filtrami Bimby / Autobusy i tablicami przystanków.',
      'shot.5': 'Rozkłady statyczne dla bimb, autobusów i pociągów oraz bieżące Komunikaty ZTM.'
    },

    en: {
      pageTitle: 'PyrTransit — public transit navigator for Poznań (ZTM & PKM)',
      metaDesc: 'PyrTransit — public transit navigator for Poznań (ZTM & PKM). Finds routes in a fraction of a second without internet, calculates PEKA tPortmonetka fares, and watches your transfers. Zero ads.',
      'units.mb': 'MB',
      'nav.screens': 'Screens',
      'nav.how': 'How it works',
      'hero.title': 'PyrTransit — public transit navigator for Poznań (ZTM & PKM)',
      'hero.subtitle': 'Finds routes in a fraction of a second without internet, calculates PEKA tPortmonetka fares, and watches your transfers. Zero ads.',
      'hero.downloadBtn': 'Download APK (Android)',
      'hero.installHint': 'Open the downloaded APK and allow browser installation. On first launch, the app downloads the offline map and schedule (~80 MB).',
      'hero.shaToggle': 'SHA-256 and changelog',
      'hero.copy': 'Copy',
      'hero.copied': 'Copied',
      's1.title': '14 ms routing and PEKA tickets (Bejmy)',
      's1.lead': 'Górczyn PKM → Uniwersytet Przyrodniczy: 10 options right away, with live countdowns and fares.',
      's1.f1': 'Shows live countdowns (Za ((•)) 1 min) alongside alternative lines serving the same segment (e.g. 5 and 14).',
      's1.f2': 'Flags tight transfers (like 2 min at Dworzec Zachodni) and bus congestion before a connection slips away.',
      's1.f3': 'Compares PEKA tPortmonetka (4.50 zł) against 15/45/90-minute tickets with a delay buffer.',
      's2.title': 'Offline map (PMTiles) and “Jadę” mode',
      's2.lead': 'Full route geometry on a Poznań vector map, clear timeline, and live trip guidance.',
      's2.f1': 'Works inside the PST tunnel and without mobile data — streets, tracks, and schedules live on your phone.',
      's2.f2': 'Color-codes each leg (line 17 in green, 2 min wait, line 11 in yellow) and plots the live tram position.',
      's2.f3': 'Tapping “Jadę” guides your walking pace, puts GPS to sleep on board, and vibrates before your exit (smartwatches supported).',
      's3.title': 'Live vehicles, stop boards, and timetables',
      's3.lead': 'Every active tram and bus across Poznań plus full offline timetables in one place.',
      's3.f1': 'Live ZTM map tracks 400+ vehicles at peak hours with quick filters for trams, buses, and specific lines.',
      's3.f2': 'Tapping any stop opens a unified departure board across all platforms with its A–D zone badge.',
      's3.f3': 'Separate tabs for trams, buses, and trains (KW/Polregio), recent lines, and live ZTM service alerts.',
      'how.title': 'How it works',
      'how.h1': 'Fast routing without internet',
      'how.d1': 'ZTM Poznań, night lines, and KW/Polregio schedules (3,556 stops, 52k+ trips) compile into a ~2 MB binary graph. The app maps it straight into memory (mmap) without SQLite, computing routes in a few milliseconds.',
      'how.h2': 'Offline map and walkways',
      'how.d2': 'Poznań and surrounding municipalities live inside a single OpenStreetMap PMTiles vector file, paired with a local pedestrian graph and offline address search.',
      'how.h3': 'Data freshness and privacy',
      'how.d3': 'The schedule bundle rebuilds automatically 3 times a day from ZTM Poznań Open Data and Koleje Wielkopolskie / Polregio (mkuran.pl). When online, live GTFS-RT delays come directly from ZTM. No ads, no analytics, no backend server — your GPS stays on your device.',
      'footer.note': 'Independent non-commercial project (PolyForm Noncommercial 1.0.0). Not affiliated with ZTM Poznań.',
      'footer.issue': 'Report bug or idea',
      'footer.releases': 'Releases',
      'shot.0': 'Home screen in the Bimba & Bus theme with quick shortcuts and trip history.',
      'shot.1': 'Górczyn PKM → Uniwersytet Przyrodniczy results (14 ms) with live countdowns and PEKA fares.',
      'shot.2': 'Transfer details at Dworzec Zachodni, alternative lines (5, 14), and Bejmy ticket recommendation.',
      'shot.3': 'Offline PMTiles vector map showing lines 17 → 11, vertical timeline, and the Jadę button.',
      'shot.4': 'Live ZTM vehicle map (415 vehicles) with tram/bus filters and interactive stop boards.',
      'shot.5': 'Static timetables for trams, buses, and trains alongside ZTM service notices.'
    },

    ru: {
      pageTitle: 'PyrTransit — навигатор транспорта Познани (ZTM и PKM)',
      metaDesc: 'PyrTransit — навигатор транспорта Познани (ZTM и PKM). Ищет маршруты за доли секунды без интернета, считает билеты PEKA tPortmonetka и следит за пересадками. Без рекламы.',
      'units.mb': 'МБ',
      'nav.screens': 'Экраны',
      'nav.how': 'Как устроено',
      'hero.title': 'PyrTransit — навигатор транспорта Познани (ZTM и PKM)',
      'hero.subtitle': 'Ищет маршруты за доли секунды без интернета, считает билеты PEKA tPortmonetka и следит за пересадками. Без рекламы.',
      'hero.downloadBtn': 'Скачать APK (Android)',
      'hero.installHint': 'После скачивания откройте файл и разрешите браузеру установку. При первом запуске приложение скачает карту и расписание (~80 МБ).',
      'hero.shaToggle': 'SHA-256 и список изменений',
      'hero.copy': 'Копировать',
      'hero.copied': 'Скопировано',
      's1.title': 'Поиск за 14 мс и билеты PEKA (Bejmy)',
      's1.lead': 'Górczyn PKM → Uniwersytet Przyrodniczy: 10 вариантов сразу, с живыми таймерами и ценой поездки.',
      's1.f1': 'Показывает ближайшие отправления с живым отсчётом (Za ((•)) 1 min) и альтернативные линии на том же участке (например, 5 и 14).',
      's1.f2': 'Предупреждает о короткой пересадке (2 мин на Dworzec Zachodni) и заторах на маршруте, пока рейс не ушёл.',
      's1.f3': 'В блоке Bejmy сравнивает PEKA tPortmonetka (4,50 zł) с временными билетами (15/45/90 мин) с буфером на задержки.',
      's2.title': 'Офлайн-карта (PMTiles) и режим «Jadę»',
      's2.lead': 'Весь маршрут на векторной карте Познани, шкала времени и активное сопровождение.',
      's2.f1': 'Работает в тоннеле PST и без мобильного интернета — карта улиц, путей и расписание хранятся в телефоне.',
      's2.f2': 'Наглядно разделяет этапы по цвету (17 зелёным, пересадка 2 мин, 11 жёлтым) и показывает живой трамвай на карте.',
      's2.f3': 'По кнопке «Jadę» подсказывает темп шага до остановки, усыпляет GPS в салоне и вибрирует перед выходом (включая смарт-часы).',
      's3.title': 'Живой транспорт, остановки и расписания',
      's3.lead': 'Все трамваи и автобусы города на одной карте плюс полные расписания под рукой.',
      's3.f1': 'На карте Live ZTM видно все рейсы в движении (больше 400 машин в час пик) с фильтром на трамваи, автобусы и отдельные линии.',
      's3.f2': 'Нажатие на остановку открывает общее табло отправлений со всех платформ сразу, со значком зоны A–D.',
      's3.f3': 'В расписаниях отдельные вкладки на трамваи, автобусы и поезда (KW/Polregio), недавние линии и актуальные Komunikaty ZTM.',
      'how.title': 'Как это работает',
      'how.h1': 'Быстрый поиск без интернета',
      'how.d1': 'Расписания ZTM Poznań, ночных линий и поездов KW/Polregio (3 556 остановок, более 52 тыс. рейсов) скомпилированы в бинарный граф ~2 МБ. Приложение открывает его напрямую через mmap без SQLite, поэтому расчёт маршрута занимает несколько миллисекунд.',
      'how.h2': 'Офлайн-карта и пешеходные дорожки',
      'how.d2': 'Карта Познани и агломерации помещается в один векторный файл PMTiles из OpenStreetMap вместе с локальным графом тротуаров и поиском адресов.',
      'how.h3': 'Актуальность данных и приватность',
      'how.d3': 'База расписаний пересобирается автоматически 3 раза в день из открытых данных ZTM Poznań и Koleje Wielkopolskie / Polregio (mkuran.pl). При наличии сети задержки (GTFS-RT) загружаются напрямую с ZTM. Без рекламы, аналитики и собственного сервера — геолокация GPS остаётся только на телефоне.',
      'footer.note': 'Независимый некоммерческий проект (PolyForm Noncommercial 1.0.0). Не связан с ZTM Poznań.',
      'footer.issue': 'Сообщить об ошибке или идее',
      'footer.releases': 'Релизы',
      'shot.0': 'Главный экран в теме Bimba & Bus: быстрые кнопки Chata / Fyrtel и история поездок.',
      'shot.1': 'Результаты Górczyn PKM → Uniwersytet Przyrodniczy (14 мс) с живыми таймерами и ценой PEKA.',
      'shot.2': 'Детали пересадки на Dworzec Zachodni, альтернативы (5, 14) и расчёт билета Bejmy.',
      'shot.3': 'Векторная офлайн-карта (PMTiles) с маршрутом 17 → 11, таймлайном и кнопкой Jadę.',
      'shot.4': 'Живая карта транспорта Live ZTM (415 машин) с фильтрами трамваев/автобусов и табло остановок.',
      'shot.5': 'Статические расписания трамваев, автобусов и поездов плюс актуальные Komunikaty ZTM.'
    },

    uk: {
      pageTitle: 'PyrTransit — навігатор транспорту Познані (ZTM і PKM)',
      metaDesc: 'PyrTransit — навігатор транспорту Познані (ZTM і PKM). Шукає маршрути за частки секунди без інтернету, рахує квитки PEKA tPortmonetka та стежить за пересадками. Без реклами.',
      'units.mb': 'МБ',
      'nav.screens': 'Екрани',
      'nav.how': 'Як це працює',
      'hero.title': 'PyrTransit — навігатор транспорту Познані (ZTM і PKM)',
      'hero.subtitle': 'Шукає маршрути за частки секунди без інтернету, рахує квитки PEKA tPortmonetka та стежить за пересадками. Без реклами.',
      'hero.downloadBtn': 'Завантажити APK (Android)',
      'hero.installHint': 'Після завантаження відкрийте файл і дозвольте браузеру встановлення. Під час першого запуску застосунок завантажить карту і розклад (~80 МБ).',
      'hero.shaToggle': 'SHA-256 і список змін',
      'hero.copy': 'Копіювати',
      'hero.copied': 'Скопійовано',
      's1.title': 'Пошук за 14 мс і квитки PEKA (Bejmy)',
      's1.lead': 'Górczyn PKM → Uniwersytet Przyrodniczy: 10 варіантів одразу, з живими таймерами та ціною поїздки.',
      's1.f1': 'Показує найближчі відправлення з живим відліком (Za ((•)) 1 min) та альтернативні лінії на тій самій ділянці (наприклад, 5 і 14).',
      's1.f2': 'Попереджає про коротку пересадку (2 хв на Dworzec Zachodni) та затори на маршруті, поки рейс не пішов.',
      's1.f3': 'У блоці Bejmy порівнює PEKA tPortmonetka (4,50 zł) з часовими квитками (15/45/90 хв) із буфером на затримки.',
      's2.title': 'Офлайн-карта (PMTiles) і режим «Jadę»',
      's2.lead': 'Увесь маршрут на векторній карті Познані, шкала часу та активний супровід.',
      's2.f1': 'Працює в тунелі PST і без мобільного інтернету — карта вулиць, колій і розклад зберігаються в телефоні.',
      's2.f2': 'Наочно розділяє етапи за кольором (17 зеленим, пересадка 2 хв, 11 жовтим) і показує живий трамвай на карті.',
      's2.f3': 'За кнопкою «Jadę» підказує темп кроку до зупинки, присипляє GPS у салоні та вібрує перед виходом (включно зі смарт-годинником).',
      's3.title': 'Живий транспорт, зупинки й розклади',
      's3.lead': 'Усі трамваї й автобуси міста на одній карті плюс повні розклади під рукою.',
      's3.f1': 'На карті Live ZTM видно всі рейси в русі (понад 400 машин у годину пік) із фільтром на трамваї, автобуси та окремі лінії.',
      's3.f2': 'Натискання на зупинку відкриває спільне табло відправлень з усіх платформ одразу, зі значком зони A–D.',
      's3.f3': 'У розкладах окремі вкладки на трамваї, автобуси й потяги (KW/Polregio), недавні лінії та актуальні Komunikaty ZTM.',
      'how.title': 'Як це працює',
      'how.h1': 'Швидкий пошук без інтернету',
      'how.d1': 'Розклади ZTM Poznań, нічних ліній і потягів KW/Polregio (3 556 зупинок, понад 52 тис. рейсів) скомпільовані в бінарний граф ~2 МБ. Застосунок відкриває його напряму через mmap без SQLite, тому розрахунок маршруту триває кілька мілісекунд.',
      'how.h2': 'Офлайн-карта й пішохідні доріжки',
      'how.d2': 'Карта Познані та агломерації міститься в одному векторному файлі PMTiles з OpenStreetMap разом із локальним графом тротуарів і пошуком адрес.',
      'how.h3': 'Актуальність даних і приватність',
      'how.d3': 'База розкладів перезбирається автоматично 3 рази на добу з відкритих даних ZTM Poznań і Koleje Wielkopolskie / Polregio (mkuran.pl). За наявності мережі затримки (GTFS-RT) завантажуються напряму із ZTM. Без реклами, аналітики й власного сервера — геолокація GPS залишається лише на телефоні.',
      'footer.note': 'Незалежний некомерційний проєкт (PolyForm Noncommercial 1.0.0). Не пов’язаний із ZTM Poznań.',
      'footer.issue': 'Повідомити про помилку або ідею',
      'footer.releases': 'Релізи',
      'shot.0': 'Головний екран у темі Bimba & Bus: швидкі кнопки Chata / Fyrtel та історія поїздок.',
      'shot.1': 'Результати Górczyn PKM → Uniwersytet Przyrodniczy (14 мс) із живими таймерами та ціною PEKA.',
      'shot.2': 'Деталі пересадки на Dworzec Zachodni, альтернативи (5, 14) і розрахунок квитка Bejmy.',
      'shot.3': 'Векторна офлайн-карта (PMTiles) із маршрутом 17 → 11, таймлайном і кнопкою Jadę.',
      'shot.4': 'Жива карта транспорту Live ZTM (415 машин) із фільтрами трамваїв/автобусів і табло зупинок.',
      'shot.5': 'Статичні розклади трамваїв, автобусів і потягів плюс актуальні Komunikaty ZTM.'
    }
  };

  const state = {
    lang: 'pl',
    shotIndex: 0,
    release: FALLBACK_RELEASE,
    lastFocusEl: null
  };

  function detectInitialLanguage() {
    try {
      const saved = localStorage.getItem(LANG_STORAGE_KEY);
      if (saved && SUPPORTED_LANGS.includes(saved)) return saved;
    } catch (_) {
      // ignore storage errors
    }
    return 'pl';
  }

  function formatDecimal(str, lang) {
    return lang === 'en' ? str : str.replace('.', ',');
  }

  function renderRelease() {
    const rel = state.release || FALLBACK_RELEASE;
    const unit = TRANSLATIONS[state.lang]['units.mb'] || 'MB';
    const sizeNum = Number(rel.apkSizeMb);
    const sizeStr = formatDecimal(Number.isFinite(sizeNum) && sizeNum > 0 ? sizeNum.toFixed(1) : '25.1', state.lang);

    const downloadBtn = document.getElementById('download-apk-btn');
    const ghLink = document.getElementById('release-github-link');
    const metaEl = document.getElementById('release-meta');
    const shaEl = document.getElementById('release-sha');
    const changelogEl = document.getElementById('release-changelog');

    if (downloadBtn) downloadBtn.href = rel.apkUrl || FALLBACK_RELEASE.apkUrl;
    if (ghLink) ghLink.href = rel.releasesUrl || FALLBACK_RELEASE.releasesUrl;
    if (metaEl) {
      metaEl.textContent = `${rel.version || FALLBACK_RELEASE.version} • ${rel.releaseDate || FALLBACK_RELEASE.releaseDate} • ~${sizeStr} ${unit} • Android 8.0+`;
    }
    if (shaEl && rel.sha256) shaEl.textContent = rel.sha256;

    if (changelogEl) {
      const items =
        (rel.changelogI18n && Array.isArray(rel.changelogI18n[state.lang]) && rel.changelogI18n[state.lang]) ||
        (Array.isArray(rel.changelog) && rel.changelog) ||
        FALLBACK_RELEASE.changelog;
      changelogEl.textContent = '';
      items.forEach((line) => {
        const li = document.createElement('li');
        li.textContent = line;
        changelogEl.appendChild(li);
      });
    }
  }

  async function loadVersionManifest() {
    try {
      const res = await fetch(VERSION_MANIFEST_URL, { cache: 'no-cache' });
      if (!res.ok) return;
      const data = await res.json();
      if (data && typeof data === 'object' && data.version) {
        state.release = Object.assign({}, FALLBACK_RELEASE, data);
        renderRelease();
      }
    } catch (_) {
      // Static HTML fallback already rendered
    }
  }

  function renderLightbox() {
    const safeIdx = ((state.shotIndex % SHOTS.length) + SHOTS.length) % SHOTS.length;
    state.shotIndex = safeIdx;
    const shot = SHOTS[safeIdx];
    const dict = TRANSLATIONS[state.lang];

    const imgEl = document.getElementById('lightbox-img');
    const captionEl = document.getElementById('lightbox-caption');
    const counterEl = document.getElementById('lightbox-counter');

    if (imgEl) {
      imgEl.src = shot.src;
      imgEl.alt = dict[shot.captionKey] || '';
    }
    if (captionEl) captionEl.textContent = dict[shot.captionKey] || '';
    if (counterEl) counterEl.textContent = `${safeIdx + 1} / ${SHOTS.length}`;
  }

  function openLightbox(index) {
    const modal = document.getElementById('lightbox');
    const closeBtn = document.getElementById('lightbox-close');
    if (!modal) return;
    state.lastFocusEl = document.activeElement;
    state.shotIndex = index;
    renderLightbox();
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

  function applyLanguage(lang) {
    if (!SUPPORTED_LANGS.includes(lang)) return;
    state.lang = lang;

    try {
      localStorage.setItem(LANG_STORAGE_KEY, lang);
    } catch (_) {
      // ignore storage errors
    }

    const dict = TRANSLATIONS[lang];
    document.documentElement.lang = lang;
    document.title = dict.pageTitle;

    const metaDesc = document.querySelector('meta[name="description"]');
    if (metaDesc) metaDesc.setAttribute('content', dict.metaDesc);

    document.querySelectorAll('[data-i18n]').forEach((el) => {
      const key = el.getAttribute('data-i18n');
      if (key && dict[key] !== undefined) el.textContent = dict[key];
    });

    document.querySelectorAll('.lang-btn').forEach((btn) => {
      const active = btn.getAttribute('data-lang') === lang;
      btn.classList.toggle('active', active);
      btn.setAttribute('aria-pressed', String(active));
    });

    renderRelease();
    const modal = document.getElementById('lightbox');
    if (modal && !modal.hidden) renderLightbox();
  }

  function init() {
    document.querySelectorAll('.lang-btn').forEach((btn) => {
      btn.addEventListener('click', () => {
        const lang = btn.getAttribute('data-lang');
        if (lang) applyLanguage(lang);
      });
    });

    document.querySelectorAll('[data-shot-index]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const idx = Number(btn.getAttribute('data-shot-index'));
        if (!Number.isNaN(idx)) openLightbox(idx);
      });
    });

    const prevBtn = document.getElementById('lightbox-prev');
    const nextBtn = document.getElementById('lightbox-next');
    const closeBtn = document.getElementById('lightbox-close');
    const backdrop = document.getElementById('lightbox-backdrop');

    if (prevBtn) prevBtn.addEventListener('click', () => { state.shotIndex -= 1; renderLightbox(); });
    if (nextBtn) nextBtn.addEventListener('click', () => { state.shotIndex += 1; renderLightbox(); });
    if (closeBtn) closeBtn.addEventListener('click', closeLightbox);
    if (backdrop) backdrop.addEventListener('click', closeLightbox);

    document.addEventListener('keydown', (e) => {
      const modal = document.getElementById('lightbox');
      if (!modal || modal.hidden) return;
      if (e.key === 'Escape') closeLightbox();
      if (e.key === 'ArrowLeft') { state.shotIndex -= 1; renderLightbox(); }
      if (e.key === 'ArrowRight') { state.shotIndex += 1; renderLightbox(); }
    });

    const copyBtn = document.getElementById('copy-sha-btn');
    if (copyBtn) {
      copyBtn.addEventListener('click', async () => {
        const shaEl = document.getElementById('release-sha');
        const val = shaEl ? shaEl.textContent.trim() : '';
        if (!val) return;
        try {
          if (navigator.clipboard && navigator.clipboard.writeText) {
            await navigator.clipboard.writeText(val);
          }
          copyBtn.textContent = TRANSLATIONS[state.lang]['hero.copied'];
          setTimeout(() => {
            copyBtn.textContent = TRANSLATIONS[state.lang]['hero.copy'];
          }, 1600);
        } catch (_) {
          // ignore clipboard errors
        }
      });
    }

    applyLanguage(detectInitialLanguage());
    loadVersionManifest();
  }

  document.addEventListener('DOMContentLoaded', init);
})();
