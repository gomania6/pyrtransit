(() => {
  'use strict';

  const LANG_STORAGE_KEY = 'pyrtransit_lang';
  const SUPPORTED_LANGS = ['pl', 'en', 'ru', 'uk', 'de'];

  const DICT = {
    pl: {
      pageTitle: 'Polityka prywatności — PyrTransit',
      metaDesc: 'Polityka prywatności aplikacji PyrTransit (com.gomania.pyrtransit) — offline-first nawigator komunikacji miejskiej dla Poznania. Zero reklam, zero śledzenia, bez własnego serwera.',
      'a11y.skip': 'Przejdź do treści',
      'nav.home': 'Strona główna',
      'nav.summary': 'W skrócie',
      'nav.controller': 'Administrator',
      'nav.permissions': 'Uprawnienia',
      'nav.network': 'Połączenia',
      'nav.localData': 'Dane lokalne',
      'nav.children': 'Dzieci',
      'nav.rights': 'RODO / Prawa',
      'nav.contact': 'Kontakt',

      'hero.backHome': 'Powrót do strony głównej',
      'hero.eyebrow': 'GDPR / RODO • Google Play • Architektura Zero-Backend',
      'hero.title': 'Polityka prywatności',
      'hero.lead': 'PyrTransit to nawigator komunikacji miejskiej offline-first dla Poznania i aglomeracji. Aplikacja została zaprojektowana tak, aby wszystkie Twoje trasy, ulubione przystanki i pozycja GPS pozostawały wyłącznie na Twoim urządzeniu.',

      'meta.appLabel': 'Aplikacja',
      'meta.devLabel': 'Twórca / Administrator',
      'meta.updatedLabel': 'Data wejścia w życie',
      'meta.updatedValue': '17 grudnia 2026',
      'meta.contactLabel': 'Kontakt',

      'summary.kicker': 'Podsumowanie',
      'summary.title': 'Twoja prywatność w skrócie',
      'summary.c1.title': 'Brak własnego serwera',
      'summary.c1.desc': 'Nie prowadzimy żadnego serwera zbierającego dane użytkowników. Wyznaczanie tras, wyszukiwanie adresów i obliczanie biletów działają lokalnie na telefonie.',
      'summary.c2.title': 'Brak kont, reklam i analityki',
      'summary.c2.desc': 'Aplikacja nie wymaga rejestracji, nie zawiera bibliotek reklamowych (AdMob), analitycznych ani telemetrii (np. Firebase Analytics / Crashlytics).',
      'summary.c3.title': 'Lokalizacja tylko na urządzeniu',
      'summary.c3.desc': 'Dostęp do GPS jest opcjonalny i służy wyłącznie lokalnie do znajdowania przystanków, wyznaczania trasy oraz prowadzenia w podróży. Współrzędne nie są wysyłane do twórcy.',
      'summary.c4.title': 'Pełna kontrola nad danymi',
      'summary.c4.desc': 'Historia wyszukiwań, ulubione miejsca i ustawienia zapisywane są wyłącznie w pamięci telefonu. Możesz je w każdej chwili usunąć, czyszcząc dane aplikacji lub ją odinstalowując.',

      'toc.title': 'Spis treści',
      'toc.s1': '1. Informacje ogólne i administrator',
      'toc.s2': '2. Brak zbierania danych osobowych',
      'toc.s3': '3. Uprawnienia aplikacji Android',
      'toc.s4': '4. Połączenia sieciowe i podmioty trzecie',
      'toc.s5': '5. Dane lokalne i ich usuwanie',
      'toc.s6': '6. Prywatność dzieci',
      'toc.s7': '7. Prawa użytkownika (RODO / GDPR)',
      'toc.s8': '8. Strona internetowa projektu',
      'toc.s9': '9. Zmiany polityki i kontakt',

      's1.title': '1. Informacje ogólne i administrator danych',
      's1.p1': 'Niniejsza Polityka prywatności określa zasady przetwarzania informacji w aplikacji mobilnej PyrTransit na system Android (identyfikator pakietu: com.gomania.pyrtransit) oraz na stronie internetowej projektu dostępnej pod adresem https://gomania6.github.io/pyrtransit/.',
      's1.p2': 'Twórcą aplikacji i podmiotem odpowiedzialnym za niniejszą Politykę prywatności jest Anton Kivshar, działający pod pseudonimem Gomania (dalej: „Twórca”). W sprawach związanych z prywatnością możesz skontaktować się bezpośrednio drogą elektroniczną pod adresem pyrtransit@gmail.com.',
      's1.p3': 'PyrTransit jest niezależnym, niekomercyjnym projektem z publicznie dostępnym kodem źródłowym (https://github.com/gomania6/pyrtransit). Projekt nie jest powiązany z Zarządem Transportu Miejskiego w Poznaniu (ZTM Poznań), Miastem Poznań ani żadnym przewoźnikiem.',

      's2.title': '2. Zasada przewodnia: brak zbierania danych osobowych',
      's2.p1': 'Aplikacja PyrTransit została zaprojektowana w architekturze offline-first i zero-backend. Oznacza to, że Twórca nie utrzymuje żadnego własnego serwera aplikacji i nie zbiera, nie przechowuje, nie sprzedaje ani nie udostępnia żadnych danych osobowych użytkowników.',
      's2.l1': 'Brak rejestracji i kont użytkowników — nie wymagamy podawania imienia, adresu e-mail, numeru telefonu ani żadnych danych logowania.',
      's2.l2': 'Brak reklam i identyfikatorów reklamowych — aplikacja nie korzysta z sieci reklamowych i nie odczytuje Google Advertising ID.',
      's2.l3': 'Brak analityki i telemetrii — aplikacja nie zawiera zewnętrznych SDK śledzących zachowanie użytkownika ani automatycznego raportowania awarii (np. Firebase Analytics, Crashlytics).',
      's2.l4': 'Brak płatności w aplikacji — PyrTransit jest w pełni darmowy i nie przetwarza danych kart płatniczych ani transakcji.',

      's3.title': '3. Uprawnienia aplikacji Android i cel ich użycia',
      's3.p1': 'Aplikacja prosi wyłącznie o uprawnienia niezbędne do działania konkretnych funkcji nawigacyjnych. Każde uprawnienie opcjonalne możesz odrzucić lub cofnąć w dowolnym momencie w ustawieniach systemu Android.',
      's3.thPerm': 'Uprawnienie Android',
      's3.thPurpose': 'Cel użycia w PyrTransit',
      's3.thSharing': 'Czy dane trafiają do Twórcy?',
      's3.r1.purpose': 'Wyświetlanie Twojej pozycji na mapie offline, wyszukiwanie najbliższych przystanków oraz wyznaczanie tras od bieżącej lokalizacji. Uprawnienie jest opcjonalne — możesz korzystać z aplikacji, wpisując adres lub wybierając punkt na mapie ręcznie.',
      's3.r1.sharing': 'Nie — przetwarzane wyłącznie lokalnie na urządzeniu.',
      's3.r2.purpose': 'Aktywne prowadzenie w trakcie podróży (usługa TripTrackingService), uruchamiane wyłącznie na wyraźne żądanie użytkownika przyciskiem „Jadę”. Gdy dostęp do GPS jest włączony, usługa korzysta z typu location; bez uprawnienia GPS działa w trybie dataSync (aktualizacja opóźnień GTFS-RT i powiadomienia według rozkładu). W trakcie działania wyświetlany jest stały komunikat na pasku powiadomień; usługę możesz zatrzymać jednym kliknięciem. Aplikacja nie śledzi lokalizacji w tle bez Twojej wiedzy.',
      's3.r2.sharing': 'Nie — przetwarzane wyłącznie lokalnie na urządzeniu.',
      's3.r3.purpose': 'Pobieranie publicznych rozkładów jazdy, mapy offline Poznania, aktualnych opóźnień GTFS-RT i komunikatów ZTM oraz respektowanie ustawienia „Aktualizuj tylko przez Wi-Fi”.',
      's3.r3.sharing': 'Nie — połączenia idą bezpośrednio do publicznych źródeł danych (zob. sekcja 4).',
      's3.r4.purpose': 'Wyświetlanie powiadomień o zbliżającej się przesiadce lub przystanku końcowym podczas aktywnego prowadzenia (w tym odbijanie powiadomień na smartwatche z systemem Android / Wear OS).',
      's3.r4.sharing': 'Nie — generowane lokalnie na urządzeniu.',

      's4.title': '4. Połączenia sieciowe i usługi podmiotów trzecich',
      's4.p1': 'PyrTransit działa w trybie offline po pobraniu danych początkowych. Gdy masz dostęp do internetu i aplikacja pobiera publiczne rozkłady, mapy lub dane na żywo, połączenie odbywa się bezpośrednio z Twojego urządzenia przez szyfrowany protokół HTTPS (usesCleartextTraffic="false"). W ramach standardowego protokołu HTTP serwery docelowe otrzymują techniczne metadane połączenia (takie jak Twój adres IP oraz ogólny nagłówek User-Agent aplikacji: PyrTransit/wersja).',
      's4.l1': 'pobieranie publicznych plików GTFS-RT (pozycje pojazdów, opóźnienia, komunikaty), wykazu punktów sprzedaży biletów oraz słownika wyposażenia taboru. Aplikacja nie wysyła Twojej lokalizacji GPS do serwerów ZTM.',
      's4.l2': 'pobieranie skompilowanych paczek rozkładu jazdy, mapy wektorowej PMTiles, grafu pieszego oraz bazy adresowej offline. Przetwarzanie danych technicznych podlega polityce prywatności GitHub:',
      's4.l3': 'jednorazowe pobieranie glifów czcionek (.pbf) do wyświetlania nazw ulic i przystanków na mapie wektorowej (pliki są następnie zapisywane w pamięci podręcznej urządzenia).',
      's4.l4': 'aplikacja korzysta z systemowego API lokalizacji (FusedLocationProviderClient) w celu energooszczędnego odczytu pozycji na urządzeniu oraz opcjonalnie z systemowego geokodera Android jako rezerwy, jeśli adresu nie ma w lokalnej bazie offline. Jeśli w ustawieniach telefonu włączona jest funkcja kopii zapasowej Android (Android Auto Backup), system może automatycznie archiwizować Twoje lokalne ustawienia aplikacji na Twoim prywatnym Dysku Google zgodnie z polityką prywatności Google:',

      's5.title': '5. Dane przechowywane lokalnie i sposób ich usuwania',
      's5.p1': 'Następujące dane są zapisywane wyłącznie lokalnie w prywatnej pamięci aplikacji na Twoim urządzeniu (DataStore, SQLite oraz pamięć wewnętrzna):',
      's5.l1': 'Historia wyszukiwań i ostatnio używane trasy / linie.',
      's5.l2': 'Zapisane szybkie miejsca i ulubione przystanki.',
      's5.l3': 'Preferencje aplikacji (wybrany język, motyw, tempo chodu, preferencje biletowe ZTM/PEKA, tryb aktualizacji przez Wi-Fi).',
      's5.l4': 'Pobrane pliki offline (rozkłady jazdy, mapa wektorowa Poznania, baza adresów, pamięć podręczna komunikatów i punktów sprzedaży).',
      's5.deleteTitle': 'Jak usunąć swoje dane?',
      's5.deleteDesc': 'Ponieważ Twórca nie przechowuje żadnych Twoich danych na serwerach zewnętrznych, masz nad nimi pełną kontrolę. Możesz usunąć historię bezpośrednio w aplikacji albo skasować wszystkie dane lokalne w dowolnym momencie w systemie Android: Ustawienia → Aplikacje → PyrTransit → Pamięć i pamięć podręczna → Wyczyść dane, bądź odinstalowując aplikację.',

      's6.title': '6. Prywatność dzieci',
      's6.p1': 'PyrTransit jest ogólnodostępnym narzędziem do wyszukiwania połączeń komunikacji miejskiej i nie jest kierowany specjalnie do dzieci poniżej 13. lub 16. roku życia. Aplikacja nie wymaga zakładania konta i nie zbiera żadnych danych osobowych od żadnego użytkownika, w tym od dzieci.',
      's6.p2': 'Jeśli jesteś rodzicem lub opiekunem prawnym i masz pytania dotyczące działania aplikacji, skontaktuj się z nami pod adresem pyrtransit@gmail.com.',

      's7.title': '7. Prawa użytkownika zgodnie z RODO (GDPR)',
      's7.p1': 'Zgodnie z Rozporządzeniem Parlamentu Europejskiego i Rady (UE) 2016/679 (RODO / GDPR) przysługują Ci prawa związane z ochroną danych osobowych, w tym prawo dostępu do danych, ich sprostowania, usunięcia, ograniczenia przetwarzania, sprzeciwu oraz wniesienia skargi do organu nadzorczego (w Polsce: Prezes Urzędu Ochrony Danych Osobowych — UODO, ul. Stawki 2, 00-193 Warszawa, uodo.gov.pl).',
      's7.p2': 'Ponieważ aplikacja PyrTransit nie gromadzi ani nie przechowuje danych osobowych na serwerach Twórcy, Twórca nie posiada Twojego profilu użytkownika. Jeżeli jednak napiszesz do nas wiadomość e-mail na adres pyrtransit@gmail.com, Twój adres e-mail i treść korespondencji będą przetwarzane wyłącznie w celu udzielenia odpowiedzi (art. 6 ust. 1 lit. f RODO) i zostaną usunięte po zakończeniu korespondencji lub wcześniej — na Twoje żądanie.',

      's8.title': '8. Strona internetowa projektu',
      's8.p1': 'Strona internetowa projektu (https://gomania6.github.io/pyrtransit/) jest hostowana w usłudze GitHub Pages. Strona nie wykorzystuje plików cookies, narzędzi analitycznych ani skryptów śledzących. Jedyną informacją zapisywaną lokalnie w przeglądarce (localStorage pod kluczem pyrtransit_lang) jest wybrany przez Ciebie język interfejsu.',

      's9.title': '9. Zmiany w Polityce prywatności i kontakt',
      's9.p1': 'Niniejsza Polityka prywatności może być aktualizowana wraz z rozwojem aplikacji (np. przy zmianie zakresu uprawnień lub źródeł danych). Aktualna wersja jest zawsze dostępna pod adresem https://gomania6.github.io/pyrtransit/privacy.html z widoczną datą wejścia w życie.',
      's9.devLabel': 'Twórca / Administrator:',
      's9.emailLabel': 'E-mail kontaktowy:',
      's9.repoLabel': 'Kod źródłowy i zgłoszenia:',

      'footer.desc': 'Niezależny, niekomercyjny nawigator komunikacji publicznej dla Poznania i aglomeracji. Brak reklam, brak śledzenia, brak własnego serwera.',
      'footer.colProject': 'Projekt',
      'footer.repo': 'Repozytorium GitHub',
      'footer.releases': 'GitHub Releases',
      'footer.issues': 'Zgłoś błąd',
      'footer.colSources': 'Źródła danych',
      'footer.colLegal': 'Licencje i prywatność',
      'footer.privacy': 'Polityka prywatności',
      'footer.attribution': 'Atrybucja i licencje (ATTRIBUTION.md)',
      'footer.ztmNotice': 'Dane komunikacyjne pochodzą z zasobów ZTM Poznań / Miasta Poznania i zostały przetworzone na potrzeby aplikacji. Projekt nie jest powiązany z ZTM Poznań.',
      'footer.copyright': '© 2026 Anton Kivshar (Gomania). Kod źródłowy udostępniony na licencji PolyForm Noncommercial 1.0.0.'
    },

    en: {
      pageTitle: 'Privacy Policy — PyrTransit',
      metaDesc: 'Privacy Policy for PyrTransit (com.gomania.pyrtransit) — offline-first public transit navigator for Poznań. No ads, no tracking, no backend server.',
      'a11y.skip': 'Skip to content',
      'nav.home': 'Home',
      'nav.summary': 'Summary',
      'nav.controller': 'Controller',
      'nav.permissions': 'Permissions',
      'nav.network': 'Network',
      'nav.localData': 'Local Data',
      'nav.children': 'Children',
      'nav.rights': 'GDPR Rights',
      'nav.contact': 'Contact',

      'hero.backHome': 'Back to Home',
      'hero.eyebrow': 'GDPR • Google Play • Zero-Backend Architecture',
      'hero.title': 'Privacy Policy',
      'hero.lead': 'PyrTransit is an offline-first public transit navigator for Poznań and its metropolitan area. The app is designed so that all your routes, favorite stops, and GPS location stay strictly on your device.',

      'meta.appLabel': 'Application',
      'meta.devLabel': 'Developer / Data Controller',
      'meta.updatedLabel': 'Effective Date',
      'meta.updatedValue': 'December 17, 2026',
      'meta.contactLabel': 'Contact',

      'summary.kicker': 'At a Glance',
      'summary.title': 'Your Privacy in Summary',
      'summary.c1.title': 'No Own Backend Server',
      'summary.c1.desc': 'We do not operate any server that collects user data. Route planning, address search, and ticket calculations run locally on your phone.',
      'summary.c2.title': 'No Accounts, Ads, or Analytics',
      'summary.c2.desc': 'No sign-up is required. The app contains no ad networks (AdMob), no analytics SDKs, and no telemetry or crash-reporting libraries (such as Firebase).',
      'summary.c3.title': 'On-Device Location Only',
      'summary.c3.desc': 'GPS access is optional and used exclusively on your device to find nearby stops, route from your position, and guide active trips. Coordinates are never sent to the developer.',
      'summary.c4.title': 'Full Control Over Your Data',
      'summary.c4.desc': 'Search history, saved places, and preferences live only in local device storage. You can delete them at any time by clearing app data or uninstalling the app.',

      'toc.title': 'Table of Contents',
      'toc.s1': '1. General Information & Data Controller',
      'toc.s2': '2. No Personal Data Collection',
      'toc.s3': '3. Android Permissions & Purpose',
      'toc.s4': '4. Network Requests & Third-Party Services',
      'toc.s5': '5. Locally Stored Data & Deletion',
      'toc.s6': '6. Children’s Privacy',
      'toc.s7': '7. Your Rights Under GDPR',
      'toc.s8': '8. Project Website',
      'toc.s9': '9. Changes & Contact',

      's1.title': '1. General Information & Data Controller',
      's1.p1': 'This Privacy Policy explains how information is handled in the PyrTransit Android mobile application (package ID: com.gomania.pyrtransit) and on the project website at https://gomania6.github.io/pyrtransit/.',
      's1.p2': 'The developer and Data Controller responsible for this Privacy Policy is Anton Kivshar, operating under the handle Gomania (hereinafter “the Developer”). For any privacy-related questions, you can contact the Developer directly at pyrtransit@gmail.com.',
      's1.p3': 'PyrTransit is an independent, non-commercial project with publicly available source code (https://github.com/gomania6/pyrtransit). It is not affiliated with ZTM Poznań, the City of Poznań, or any transit operator.',

      's2.title': '2. Core Principle: No Personal Data Collection',
      's2.p1': 'PyrTransit is built with an offline-first, zero-backend architecture. The Developer does not operate any backend servers and does not collect, store, sell, or share any personal user data.',
      's2.l1': 'No user accounts or registration — we never ask for your name, email address, phone number, or login credentials.',
      's2.l2': 'No advertising or ad IDs — the app does not include ad SDKs and does not access the Google Advertising ID.',
      's2.l3': 'No analytics or telemetry — the app does not include third-party tracking SDKs or automated crash reporting (e.g., Firebase Analytics, Crashlytics).',
      's2.l4': 'No in-app payments — PyrTransit is completely free and does not process payment cards or financial transactions.',

      's3.title': '3. Android Permissions & Purpose',
      's3.p1': 'The app requests only permissions strictly required for specific navigation features. You can deny or revoke any optional permission at any time in Android system settings.',
      's3.thPerm': 'Android Permission',
      's3.thPurpose': 'Purpose in PyrTransit',
      's3.thSharing': 'Sent to Developer?',
      's3.r1.purpose': 'Displays your position on the offline map, finds nearby stops, and calculates routes from your current location. This permission is optional — you can use the app by typing an address or picking a point on the map manually.',
      's3.r1.sharing': 'No — processed exclusively locally on your device.',
      's3.r2.purpose': 'Active turn-by-turn trip guidance (TripTrackingService), started only when you explicitly tap the trip-tracking button. When GPS permission is granted it runs with type location; without GPS permission it falls back to dataSync (live GTFS-RT delay updates and schedule-based alerts). A persistent notification is displayed while active and you can stop it with a single tap. The app never tracks your location in the background without your action.',
      's3.r2.sharing': 'No — processed exclusively locally on your device.',
      's3.r3.purpose': 'Downloads public transit schedules, the offline Poznań vector map, live GTFS-RT delays and ZTM service alerts, and enforces your “Auto-update on Wi-Fi only” preference.',
      's3.r3.sharing': 'No — requests go directly to public data sources (see Section 4).',
      's3.r4.purpose': 'Delivers transfer and alighting alerts during active trip guidance, including standard Android notification mirroring to smartwatches (e.g., Wear OS).',
      's3.r4.sharing': 'No — generated locally on your device.',

      's4.title': '4. Network Requests & Third-Party Services',
      's4.p1': 'Once initial data is downloaded, PyrTransit works offline. When your device is online and fetches public schedules, maps, or live transit feeds, connections are made directly from your device over encrypted HTTPS (usesCleartextTraffic="false"). As part of standard HTTP/HTTPS communication, destination servers necessarily receive technical connection metadata (such as your IP address and the generic User-Agent header: PyrTransit/version).',
      's4.l1': 'fetches public GTFS-RT feeds (vehicle positions, trip delays, service alerts), ticket sales points, and the vehicle equipment dictionary. Your GPS coordinates are never sent to ZTM servers.',
      's4.l2': 'downloads prebuilt offline schedule graphs, the PMTiles vector map, the pedestrian graph, and the offline address database. Technical request handling is governed by the GitHub Privacy Statement:',
      's4.l3': 'downloads map font glyphs (.pbf) for rendering street and stop labels on the vector map (cached locally on your device afterward).',
      's4.l4': 'uses Android’s location API (FusedLocationProviderClient) for power-efficient on-device location fixes, and optionally the Android system Geocoder as a fallback when an address is not found in the local offline database. If Android Auto Backup is enabled in your device settings, Android may automatically back up local app preferences to your personal Google Drive under Google’s Privacy Policy:',

      's5.title': '5. Locally Stored Data & Deletion',
      's5.p1': 'The following data is stored exclusively locally in private app storage on your device (DataStore, SQLite, and internal storage):',
      's5.l1': 'Search history and recently viewed routes or lines.',
      's5.l2': 'Saved quick places and favorite stops.',
      's5.l3': 'App preferences (language, theme, walking pace, ZTM/PEKA ticket preferences, Wi-Fi-only update toggle).',
      's5.l4': 'Downloaded offline files (schedules, Poznań vector map, address database, cached alerts, and ticket sales points).',
      's5.deleteTitle': 'How to delete your data',
      's5.deleteDesc': 'Because the Developer stores no user data on external servers, you remain in complete control. You can clear history inside the app, erase all local data at any time via Android Settings → Apps → PyrTransit → Storage & cache → Clear storage, or uninstall the app.',

      's6.title': '6. Children’s Privacy',
      's6.p1': 'PyrTransit is a general-audience public transit search utility and is not specifically directed at children under 13 (or 16 in the EU). Because the app requires no account and collects no personal data from any user, it does not knowingly collect personal information from children.',
      's6.p2': 'If you are a parent or legal guardian and have any questions about the app, please contact us at pyrtransit@gmail.com.',

      's7.title': '7. Your Rights Under GDPR',
      's7.p1': 'Under the EU General Data Protection Regulation (EU) 2016/679 (GDPR), you have rights regarding your personal data, including access, rectification, erasure, restriction, objection, and the right to lodge a complaint with a supervisory authority (in Poland: President of the Personal Data Protection Office — UODO, uodo.gov.pl).',
      's7.p2': 'Because PyrTransit does not collect or store personal data on any Developer server, the Developer holds no user profile about you. If you email us at pyrtransit@gmail.com, your email address and message content are processed solely to respond to your inquiry (Art. 6(1)(f) GDPR) and are deleted once resolved or earlier upon your request.',

      's8.title': '8. Project Website',
      's8.p1': 'The project website (https://gomania6.github.io/pyrtransit/) is hosted on GitHub Pages. It uses no cookies, no analytics tools, and no tracking scripts. The only value stored locally in your browser (localStorage key pyrtransit_lang) is your selected interface language.',

      's9.title': '9. Changes to This Policy & Contact',
      's9.p1': 'This Privacy Policy may be updated as the app evolves (for example, if permissions or data sources change). The current version is always available at https://gomania6.github.io/pyrtransit/privacy.html with an updated effective date.',
      's9.devLabel': 'Developer / Data Controller:',
      's9.emailLabel': 'Contact Email:',
      's9.repoLabel': 'Source Code & Issue Tracker:',

      'footer.desc': 'Independent, non-commercial public transit navigator for Poznań and its metropolitan area. No ads, no tracking, no backend server.',
      'footer.colProject': 'Project',
      'footer.repo': 'GitHub Repository',
      'footer.releases': 'GitHub Releases',
      'footer.issues': 'Report an Issue',
      'footer.colSources': 'Data Sources',
      'footer.colLegal': 'Licenses & Privacy',
      'footer.privacy': 'Privacy Policy',
      'footer.attribution': 'Attribution & Licenses (ATTRIBUTION.md)',
      'footer.ztmNotice': 'Transit data originates from ZTM Poznań / City of Poznań and has been processed for use in the app. This project is not affiliated with ZTM Poznań.',
      'footer.copyright': '© 2026 Anton Kivshar (Gomania). Source code licensed under PolyForm Noncommercial 1.0.0.'
    },

    ru: {
      pageTitle: 'Политика конфиденциальности — PyrTransit',
      metaDesc: 'Политика конфиденциальности приложения PyrTransit (com.gomania.pyrtransit) — офлайн-навигатора общественного транспорта Познани. Без рекламы, трекеров и собственного сервера.',
      'a11y.skip': 'Перейти к содержимому',
      'nav.home': 'Главная',
      'nav.summary': 'Кратко',
      'nav.controller': 'Разработчик',
      'nav.permissions': 'Разрешения',
      'nav.network': 'Сеть',
      'nav.localData': 'Локальные данные',
      'nav.children': 'Дети',
      'nav.rights': 'Права (GDPR)',
      'nav.contact': 'Контакты',

      'hero.backHome': 'На главную страницу',
      'hero.eyebrow': 'GDPR / RODO • Google Play • Архитектура Zero-Backend',
      'hero.title': 'Политика конфиденциальности',
      'hero.lead': 'PyrTransit — офлайн-навигатор общественного транспорта для Познани и агломерации. Приложение спроектировано так, чтобы все ваши маршруты, избранные остановки и GPS-координаты оставались исключительно на вашем устройстве.',

      'meta.appLabel': 'Приложение',
      'meta.devLabel': 'Разработчик / Оператор',
      'meta.updatedLabel': 'Дата вступления в силу',
      'meta.updatedValue': '17 декабря 2026',
      'meta.contactLabel': 'Контакт',

      'summary.kicker': 'Краткое резюме',
      'summary.title': 'Ваша приватность в четырёх пунктах',
      'summary.c1.title': 'Без собственного сервера',
      'summary.c1.desc': 'У нас нет бэкенд-сервера, собирающего данные пользователей. Построение маршрутов, поиск адресов и расчёт билетов выполняются локально на телефоне.',
      'summary.c2.title': 'Без аккаунтов, рекламы и аналитики',
      'summary.c2.desc': 'Регистрация не требуется. В приложении нет рекламных сетей (AdMob), аналитических SDK и телеметрии (например, Firebase Analytics / Crashlytics).',
      'summary.c3.title': 'Геолокация только на устройстве',
      'summary.c3.desc': 'Доступ к GPS необязателен и используется исключительно локально для поиска остановок, построения маршрута и сопровождения поездки. Координаты не отправляются разработчику.',
      'summary.c4.title': 'Полный контроль над данными',
      'summary.c4.desc': 'История поиска, сохранённые места и настройки хранятся только в памяти устройства. Вы можете удалить их в любой момент, очистив данные приложения или удалив его.',

      'toc.title': 'Содержание',
      'toc.s1': '1. Общие сведения и разработчик',
      'toc.s2': '2. Отказ от сбора персональных данных',
      'toc.s3': '3. Разрешения Android и цели их использования',
      'toc.s4': '4. Сетевые запросы и сторонние сервисы',
      'toc.s5': '5. Локальные данные и их удаление',
      'toc.s6': '6. Конфиденциальность детей',
      'toc.s7': '7. Права пользователя по GDPR / RODO',
      'toc.s8': '8. Веб-сайт проекта',
      'toc.s9': '9. Изменения политики и контакты',

      's1.title': '1. Общие сведения и разработчик',
      's1.p1': 'Настоящая Политика конфиденциальности описывает порядок обработки информации в мобильном приложении PyrTransit для Android (идентификатор пакета: com.gomania.pyrtransit) и на сайте проекта https://gomania6.github.io/pyrtransit/.',
      's1.p2': 'Разработчиком приложения и лицом, ответственным за настоящую Политику конфиденциальности (контроллером данных), является Anton Kivshar, выступающий под псевдонимом Gomania (далее — «Разработчик»). По всем вопросам конфиденциальности можно связаться напрямую по адресу pyrtransit@gmail.com.',
      's1.p3': 'PyrTransit — независимый некоммерческий проект с открытым исходным кодом (https://github.com/gomania6/pyrtransit). Проект не аффилирован с ZTM Poznań, городом Познань или какими-либо перевозчиками.',

      's2.title': '2. Главный принцип: мы не собираем персональные данные',
      's2.p1': 'Приложение PyrTransit построено по архитектуре offline-first и zero-backend. Разработчик не поддерживает собственных серверов и не собирает, не хранит, не продаёт и не передаёт третьим лицам никакие персональные данные пользователей.',
      's2.l1': 'Нет регистрации и учётных записей — приложение не запрашивает имя, e-mail, номер телефона или пароли.',
      's2.l2': 'Нет рекламы и рекламных идентификаторов — отсутствуют рекламные SDK, приложение не считывает Google Advertising ID.',
      's2.l3': 'Нет аналитики и телеметрии — в сборку не включены трекеры поведения пользователей и автоматическая отправка отчётов о сбоях (например, Firebase Analytics, Crashlytics).',
      's2.l4': 'Нет встроенных покупок — PyrTransit полностью бесплатен и не обрабатывает платёжные данные.',

      's3.title': '3. Разрешения Android и цели их использования',
      's3.p1': 'Приложение запрашивает только разрешения, необходимые для конкретных навигационных функций. Любое необязательное разрешение можно отклонить или отозвать в любой момент в настройках Android.',
      's3.thPerm': 'Разрешение Android',
      's3.thPurpose': 'Зачем используется в PyrTransit',
      's3.thSharing': 'Передаётся разработчику?',
      's3.r1.purpose': 'Отображение вашего местоположения на офлайн-карте, поиск ближайших остановок и построение маршрута от текущей точки. Разрешение необязательно — вы можете вводить адреса вручную или выбирать точку на карте.',
      's3.r1.sharing': 'Нет — обрабатывается исключительно локально на устройстве.',
      's3.r2.purpose': 'Активное сопровождение во время поездки (сервис TripTrackingService), запускаемое только по вашему явному нажатию кнопки «Поехали». При выданном разрешении GPS сервис использует тип location; без доступа к GPS работает в режиме dataSync (обновление задержек GTFS-RT и уведомления по расписанию). Во время работы отображается постоянное уведомление; сопровождение можно остановить одним нажатием. Приложение не отслеживает геолокацию в фоне без вашего ведома.',
      's3.r2.sharing': 'Нет — обрабатывается исключительно локально на устройстве.',
      's3.r3.purpose': 'Загрузка публичных расписаний, офлайн-карты Познани, живых задержек GTFS-RT и объявлений ZTM, а также соблюдение настройки «Автообновление только по Wi-Fi».',
      's3.r3.sharing': 'Нет — запросы идут напрямую к открытым источникам данных (см. раздел 4).',
      's3.r4.purpose': 'Отправка уведомлений о приближающейся пересадке или нужной остановке во время сопровождения поездки (включая дублирование на смарт-часы Android / Wear OS).',
      's3.r4.sharing': 'Нет — формируется локально на устройстве.',

      's4.title': '4. Сетевые запросы и сторонние сервисы',
      's4.p1': 'После первичной загрузки данных PyrTransit работает полностью офлайн. При наличии интернета и загрузке открытых расписаний, карт или живых данных приложение подключается напрямую к внешним источникам по зашифрованному протоколу HTTPS (usesCleartextTraffic="false"). В рамках стандартного протокола HTTP/HTTPS целевые серверы получают технические метаданные соединения (такие как ваш IP-адрес и общий заголовок User-Agent: PyrTransit/версия).',
      's4.l1': 'загрузка открытых фидов GTFS-RT (позиции транспорта, задержки, объявления), списка пунктов продажи билетов и словаря оснащения бортов. Ваши GPS-координаты никогда не отправляются на серверы ZTM.',
      's4.l2': 'загрузка скомпилированных пакетов расписания, векторной карты PMTiles, пешеходного графа и офлайн-базы адресов. Обработка технических запросов регулируется политикой конфиденциальности GitHub:',
      's4.l3': 'загрузка шрифтовых глифов карты (.pbf) для отображения подписей улиц и остановок (впоследствии файлы кэшируются локально на устройстве).',
      's4.l4': 'приложение использует системный API геолокации (FusedLocationProviderClient) для энергоэффективного определения координат на устройстве и, опционально, системный геокодер Android как резерв, если адреса нет в локальной офлайн-базе. Если на телефоне включено резервное копирование Android (Android Auto Backup), система может сохранять локальные настройки приложения на вашем личном Google Диске в соответствии с политикой конфиденциальности Google:',

      's5.title': '5. Локально хранимые данные и их удаление',
      's5.p1': 'Следующие данные хранятся исключительно локально в защищённой памяти приложения на вашем устройстве (DataStore, SQLite и внутренняя память):',
      's5.l1': 'История поиска и недавние маршруты / линии.',
      's5.l2': 'Сохранённые быстрые места и избранные остановки.',
      's5.l3': 'Настройки приложения (язык, тема, темп ходьбы, параметры билетов ZTM/PEKA, обновление только по Wi-Fi).',
      's5.l4': 'Загруженные офлайн-файлы (расписание, векторная карта Познани, база адресов, кэш объявлений и билетоматов).',
      's5.deleteTitle': 'Как удалить свои данные?',
      's5.deleteDesc': 'Поскольку Разработчик не хранит ваши данные на внешних серверах, вы полностью ими управляете. Вы можете очистить историю внутри приложения, удалить все локальные данные через Настройки Android → Приложения → PyrTransit → Хранилище и кэш → Очистить хранилище, либо просто удалить приложение.',

      's6.title': '6. Конфиденциальность детей',
      's6.p1': 'PyrTransit — общедоступный поисковик маршрутов общественного транспорта, не предназначенный специально для детей младше 13 или 16 лет. Приложение не требует аккаунта и не собирает никаких персональных данных ни от одного пользователя, включая детей.',
      's6.p2': 'Если вы являетесь родителем или законным представителем и у вас есть вопросы о работе приложения, напишите нам на pyrtransit@gmail.com.',

      's7.title': '7. Права пользователя по GDPR / RODO',
      's7.p1': 'В соответствии с Регламентом (ЕС) 2016/679 (GDPR / RODO) вы обладаете правами в отношении своих персональных данных, включая право на доступ, исправление, удаление, ограничение обработки, возражение и подачу жалобы в надзорный орган (в Польше: Председатель Управления по защите персональных данных — UODO, uodo.gov.pl).',
      's7.p2': 'Поскольку PyrTransit не собирает и не хранит персональные данные на серверах Разработчика, у нас нет вашего пользовательского профиля. Если вы напишете нам на pyrtransit@gmail.com, ваш адрес электронной почты и текст письма будут использованы исключительно для ответа на обращение (ст. 6(1)(f) GDPR) и удалены после завершения переписки либо ранее по вашему запросу.',

      's8.title': '8. Веб-сайт проекта',
      's8.p1': 'Сайт проекта (https://gomania6.github.io/pyrtransit/) размещён на GitHub Pages. Сайт не использует файлы cookie, системы аналитики и скрипты отслеживания. Единственное значение, сохраняемое локально в браузере (ключ localStorage pyrtransit_lang), — выбранный вами язык интерфейса.',

      's9.title': '9. Изменения политики и контакты',
      's9.p1': 'Настоящая Политика конфиденциальности может обновляться по мере развития приложения (например, при изменении списка разрешений или источников данных). Актуальная версия всегда доступна по адресу https://gomania6.github.io/pyrtransit/privacy.html с указанием даты вступления в силу.',
      's9.devLabel': 'Разработчик / Оператор:',
      's9.emailLabel': 'Контактный e-mail:',
      's9.repoLabel': 'Исходный код и обращения:',

      'footer.desc': 'Независимый некоммерческий навигатор общественного транспорта для Познани и агломерации. Без рекламы, слежки и собственного сервера.',
      'footer.colProject': 'Проект',
      'footer.repo': 'Репозиторий GitHub',
      'footer.releases': 'GitHub Releases',
      'footer.issues': 'Сообщить об ошибке',
      'footer.colSources': 'Источники данных',
      'footer.colLegal': 'Лицензии и приватность',
      'footer.privacy': 'Политика конфиденциальности',
      'footer.attribution': 'Атрибуция и лицензии (ATTRIBUTION.md)',
      'footer.ztmNotice': 'Транспортные данные получены из открытых источников ZTM Poznań / города Познань и обработаны для работы приложения. Проект не связан с ZTM Poznań.',
      'footer.copyright': '© 2026 Anton Kivshar (Gomania). Исходный код распространяется по лицензии PolyForm Noncommercial 1.0.0.'
    },

    uk: {
      pageTitle: 'Політика конфіденційності — PyrTransit',
      metaDesc: 'Політика конфіденційності застосунку PyrTransit (com.gomania.pyrtransit) — офлайн-навігатора громадського транспорту Познані. Без реклами, трекерів і власного сервера.',
      'a11y.skip': 'Перейти до вмісту',
      'nav.home': 'Головна',
      'nav.summary': 'Коротко',
      'nav.controller': 'Розробник',
      'nav.permissions': 'Дозволи',
      'nav.network': 'Мережа',
      'nav.localData': 'Локальні дані',
      'nav.children': 'Діти',
      'nav.rights': 'Права (GDPR)',
      'nav.contact': 'Контакти',

      'hero.backHome': 'На головну сторінку',
      'hero.eyebrow': 'GDPR / RODO • Google Play • Архітектура Zero-Backend',
      'hero.title': 'Політика конфіденційності',
      'hero.lead': 'PyrTransit — офлайн-навігатор громадського транспорту для Познані та агломерації. Застосунок спроєктовано так, щоб усі ваші маршрути, улюблені зупинки та GPS-координати залишалися виключно на вашому пристрої.',

      'meta.appLabel': 'Застосунок',
      'meta.devLabel': 'Розробник / Оператор',
      'meta.updatedLabel': 'Дата набуття чинності',
      'meta.updatedValue': '17 грудня 2026',
      'meta.contactLabel': 'Контакт',

      'summary.kicker': 'Короткий підсумок',
      'summary.title': 'Ваша приватність у чотирьох пунктах',
      'summary.c1.title': 'Без власного сервера',
      'summary.c1.desc': 'Ми не підтримуємо сервер, що збирає дані користувачів. Побудова маршрутів, пошук адрес і розрахунок квитків працюють локально на телефоні.',
      'summary.c2.title': 'Без акаунтів, реклами та аналітики',
      'summary.c2.desc': 'Реєстрація не потрібна. У застосунку немає рекламних мереж (AdMob), аналітичних SDK і телеметрії (наприклад, Firebase Analytics / Crashlytics).',
      'summary.c3.title': 'Геолокація лише на пристрої',
      'summary.c3.desc': 'Доступ до GPS необов’язковий і використовується виключно локально для пошуку зупинок, побудови маршруту та супроводу поїздки. Координати не надсилаються розробнику.',
      'summary.c4.title': 'Повний контроль над даними',
      'summary.c4.desc': 'Історія пошуку, збережені місця та налаштування зберігаються лише в пам’яті пристрою. Ви можете видалити їх будь-коли, очистивши дані застосунку або видаливши його.',

      'toc.title': 'Зміст',
      'toc.s1': '1. Загальна інформація та розробник',
      'toc.s2': '2. Відмова від збору персональних даних',
      'toc.s3': '3. Дозволи Android і мета їх використання',
      'toc.s4': '4. Мережеві запити та сторонні сервіси',
      'toc.s5': '5. Локальні дані та їх видалення',
      'toc.s6': '6. Конфіденційність дітей',
      'toc.s7': '7. Права користувача за GDPR / RODO',
      'toc.s8': '8. Вебсайт проєкту',
      'toc.s9': '9. Зміни політики та контакти',

      's1.title': '1. Загальна інформація та розробник',
      's1.p1': 'Ця Політика конфіденційності описує порядок обробки інформації в мобільному застосунку PyrTransit для Android (ідентифікатор пакета: com.gomania.pyrtransit) та на вебсайті проєкту https://gomania6.github.io/pyrtransit/.',
      's1.p2': 'Розробником застосунку та особою, відповідальною за цю Політику конфіденційності (контролером даних), є Anton Kivshar, який діє під псевдонімом Gomania (далі — «Розробник»). З усіх питань приватності можна звернутися напряму на pyrtransit@gmail.com.',
      's1.p3': 'PyrTransit є незалежним некомерційним проєктом із відкритим вихідним кодом (https://github.com/gomania6/pyrtransit). Проєкт не пов’язаний із ZTM Poznań, містом Познань чи будь-яким перевізником.',

      's2.title': '2. Головний принцип: ми не збираємо персональні дані',
      's2.p1': 'Застосунок PyrTransit побудовано за архітектурою offline-first і zero-backend. Розробник не утримує власних серверів і не збирає, не зберігає, не продає та не передає третім сторонам жодні персональні дані користувачів.',
      's2.l1': 'Без реєстрації та облікових записів — застосунок не вимагає імені, e-mail, номера телефону чи паролів.',
      's2.l2': 'Без реклами та рекламних ідентифікаторів — відсутні рекламні SDK, застосунок не зчитує Google Advertising ID.',
      's2.l3': 'Без аналітики та телеметрії — у застосунок не вбудовано трекери поведінки чи автоматичне надсилання звітів про збої (наприклад, Firebase Analytics, Crashlytics).',
      's2.l4': 'Без вбудованих платежів — PyrTransit повністю безкоштовний і не обробляє платіжні дані.',

      's3.title': '3. Дозволи Android і мета їх використання',
      's3.p1': 'Застосунок запитує лише ті дозволи, які необхідні для конкретних навігаційних функцій. Будь-який необов’язковий дозвіл можна відхилити або відкликати в будь-який момент у налаштуваннях Android.',
      's3.thPerm': 'Дозвіл Android',
      's3.thPurpose': 'Мета використання у PyrTransit',
      's3.thSharing': 'Чи передається розробнику?',
      's3.r1.purpose': 'Відображення вашого положення на офлайн-мапі, пошук найближчих зупинок і побудова маршрутів від поточної позиції. Дозвіл необов’язковий — ви можете вводити адреси вручну або обирати точку на мапі.',
      's3.r1.sharing': 'Ні — обробляється виключно локально на пристрої.',
      's3.r2.purpose': 'Активний супровід під час поїздки (сервіс TripTrackingService), який запускається лише за вашим явним натисканням кнопки «Поїхали». За наявності дозволу GPS сервіс використовує тип location; без доступу до GPS працює в режимі dataSync (оновлення затримок GTFS-RT та сповіщення за розкладом). Під час роботи показується постійне сповіщення; супровід можна зупинити одним дотиком. Застосунок не відстежує локацію у фоні без вашого відома.',
      's3.r2.sharing': 'Ні — обробляється виключно локально на пристрої.',
      's3.r3.purpose': 'Завантаження публічних розкладів, офлайн-мапи Познані, живих затримок GTFS-RT і повідомлень ZTM, а також дотримання налаштування «Автооновлення лише через Wi-Fi».',
      's3.r3.sharing': 'Ні — запити йдуть напряму до відкритих джерел даних (див. розділ 4).',
      's3.r4.purpose': 'Надсилання сповіщень про наближення пересадки або потрібної зупинки під час супроводу поїздки (включно з дублюванням на смартгодинники Android / Wear OS).',
      's3.r4.sharing': 'Ні — генерується локально на пристрої.',

      's4.title': '4. Мережеві запити та сторонні сервіси',
      's4.p1': 'Після початкового завантаження даних PyrTransit працює офлайн. За наявності інтернету під час завантаження публічних розкладів, мап або живих даних з’єднання встановлюється напряму з вашого пристрою через зашифрований протокол HTTPS (usesCleartextTraffic="false"). У межах стандартного протоколу HTTP/HTTPS цільові сервери отримують технічні метадані з’єднання (такі як ваша IP-адреса та загальний заголовок User-Agent: PyrTransit/версія).',
      's4.l1': 'завантаження відкритих фідів GTFS-RT (позиції транспорту, затримки, повідомлення), списку пунктів продажу квитків і словника оснащення транспорту. Ваші GPS-координати ніколи не надсилаються на сервери ZTM.',
      's4.l2': 'завантаження скомпільованих пакетів розкладу, векторної мапи PMTiles, пішохідного графа та офлайн-бази адрес. Обробка технічних запитів регулюється політикою конфіденційності GitHub:',
      's4.l3': 'завантаження шрифтових гліфів мапи (.pbf) для відображення підписів вулиць і зупинок (надалі файли кешуються локально на пристрої).',
      's4.l4': 'застосунок використовує системний API геолокації (FusedLocationProviderClient) для енергоефективного визначення позиції на пристрої та, опціонально, системний геокодер Android як резерв, якщо адреси немає в локальній офлайн-базі. Якщо на телефоні увімкнено резервне копіювання Android (Android Auto Backup), система може зберігати локальні налаштування застосунку на вашому особистому Google Диску відповідно до політики конфіденційності Google:',

      's5.title': '5. Локально збережені дані та їх видалення',
      's5.p1': 'Наступні дані зберігаються виключно локально в захищеній пам’яті застосунку на вашому пристрої (DataStore, SQLite та внутрішня пам’ять):',
      's5.l1': 'Історія пошуку та нещодавні маршрути / лінії.',
      's5.l2': 'Збережені швидкі місця та улюблені зупинки.',
      's5.l3': 'Налаштування застосунку (мова, тема, темп ходьби, параметри квитків ZTM/PEKA, оновлення лише через Wi-Fi).',
      's5.l4': 'Завантажені офлайн-файли (розклад, векторна мапа Познані, база адрес, кеш повідомлень і квиткоматів).',
      's5.deleteTitle': 'Як видалити свої дані?',
      's5.deleteDesc': 'Оскільки Розробник не зберігає ваші дані на зовнішніх серверах, ви маєте над ними повний контроль. Ви можете очистити історію в застосунку, видалити всі локальні дані через Налаштування Android → Застосунки → PyrTransit → Сховище та кеш → Очистити сховище, або просто видалити застосунок.',

      's6.title': '6. Конфіденційність дітей',
      's6.p1': 'PyrTransit — загальнодоступний інструмент пошуку маршрутів громадського транспорту, не спрямований спеціально на дітей віком до 13 або 16 років. Застосунок не вимагає акаунта і не збирає жодних персональних даних від жодного користувача, зокрема від дітей.',
      's6.p2': 'Якщо ви є батьком/матір’ю або законним опікуном і маєте запитання щодо роботи застосунку, напишіть нам на pyrtransit@gmail.com.',

      's7.title': '7. Права користувача за GDPR / RODO',
      's7.p1': 'Відповідно до Регламенту (ЄС) 2016/679 (GDPR / RODO) ви маєте права щодо своїх персональних даних, включно з правом на доступ, виправлення, видалення, обмеження обробки, заперечення та подання скарги до наглядового органу (у Польщі: Голова Управління із захисту персональних даних — UODO, uodo.gov.pl).',
      's7.p2': 'Оскільки PyrTransit не збирає та не зберігає персональні дані на серверах Розробника, ми не маємо вашого профілю користувача. Якщо ви напишете нам на pyrtransit@gmail.com, ваша електронна адреса та зміст листа використовуватимуться виключно для відповіді на звернення (ст. 6(1)(f) GDPR) і будуть видалені після завершення листування або раніше на ваш запит.',

      's8.title': '8. Вебсайт проєкту',
      's8.p1': 'Вебсайт проєкту (https://gomania6.github.io/pyrtransit/) розміщений на GitHub Pages. Сайт не використовує файли cookie, інструменти аналітики чи скрипти відстеження. Єдиним значенням, що зберігається локально в браузері (ключ localStorage pyrtransit_lang), є обрана вами мова інтерфейсу.',

      's9.title': '9. Зміни політики та контакти',
      's9.p1': 'Ця Політика конфіденційності може оновлюватися в міру розвитку застосунку (наприклад, у разі зміни дозволів або джерел даних). Актуальна версія завжди доступна за адресою https://gomania6.github.io/pyrtransit/privacy.html із зазначенням дати набуття чинності.',
      's9.devLabel': 'Розробник / Оператор:',
      's9.emailLabel': 'Контактний e-mail:',
      's9.repoLabel': 'Вихідний код і звернення:',

      'footer.desc': 'Незалежний некомерційний навігатор громадського транспорту для Познані та агломерації. Без реклами, стеження та власного сервера.',
      'footer.colProject': 'Проєкт',
      'footer.repo': 'Репозиторій GitHub',
      'footer.releases': 'GitHub Releases',
      'footer.issues': 'Повідомити про помилку',
      'footer.colSources': 'Джерела даних',
      'footer.colLegal': 'Ліцензії та приватність',
      'footer.privacy': 'Політика конфіденційності',
      'footer.attribution': 'Атрибуція та ліцензії (ATTRIBUTION.md)',
      'footer.ztmNotice': 'Транспортні дані походять із відкритих ресурсів ZTM Poznań / міста Познань та були оброблені для роботи застосунку. Проєкт не пов’язаний із ZTM Poznań.',
      'footer.copyright': '© 2026 Anton Kivshar (Gomania). Вихідний код ліцензовано за PolyForm Noncommercial 1.0.0.'
    },

    de: {
      pageTitle: 'Datenschutzerklärung — PyrTransit',
      metaDesc: 'Datenschutzerklärung für die Android-App PyrTransit (com.gomania.pyrtransit) — Offline-First-ÖPNV-Navigator für Posen. Keine Werbung, kein Tracking, kein eigener Server.',
      'a11y.skip': 'Zum Inhalt springen',
      'nav.home': 'Startseite',
      'nav.summary': 'Überblick',
      'nav.controller': 'Verantwortlicher',
      'nav.permissions': 'Berechtigungen',
      'nav.network': 'Verbindungen',
      'nav.localData': 'Lokale Daten',
      'nav.children': 'Kinder',
      'nav.rights': 'DSGVO-Rechte',
      'nav.contact': 'Kontakt',

      'hero.backHome': 'Zurück zur Startseite',
      'hero.eyebrow': 'DSGVO / GDPR • Google Play • Zero-Backend-Architektur',
      'hero.title': 'Datenschutzerklärung',
      'hero.lead': 'PyrTransit ist ein Offline-First-Navigator für den öffentlichen Nahverkehr in Posen und der Metropolregion. Die App ist so konzipiert, dass alle Ihre Routen, Lieblingshaltestellen und GPS-Daten ausschließlich auf Ihrem Gerät verbleiben.',

      'meta.appLabel': 'App',
      'meta.devLabel': 'Entwickler / Verantwortlicher',
      'meta.updatedLabel': 'Stand / Gültig ab',
      'meta.updatedValue': '17. Dezember 2026',
      'meta.contactLabel': 'Kontakt',

      'summary.kicker': 'Auf einen Blick',
      'summary.title': 'Ihr Datenschutz zusammengefasst',
      'summary.c1.title': 'Kein eigener Server',
      'summary.c1.desc': 'Wir betreiben keinen eigenen Server, der Nutzerdaten sammelt. Routenberechnung, Adresssuche und Ticketberechnung laufen vollständig lokal auf Ihrem Smartphone.',
      'summary.c2.title': 'Keine Konten, Werbung oder Analyse',
      'summary.c2.desc': 'Keine Registrierung erforderlich. Die App enthält keine Werbenetzwerke (AdMob), keine Analyse-SDKs und keine Telemetrie oder Absturzberichte (z. B. Firebase).',
      'summary.c3.title': 'Standort nur auf dem Gerät',
      'summary.c3.desc': 'Der GPS-Zugriff ist optional und wird ausschließlich lokal für nahe Haltestellen, Routenplanung und aktive Fahrtbegleitung genutzt. Koordinaten werden niemals an den Entwickler gesendet.',
      'summary.c4.title': 'Volle Datenkontrolle',
      'summary.c4.desc': 'Suchverlauf, gespeicherte Orte und Einstellungen bleiben nur im Gerätespeicher. Sie können sie jederzeit über die App-Datenlöschung oder durch Deinstallation entfernen.',

      'toc.title': 'Inhaltsverzeichnis',
      'toc.s1': '1. Allgemeine Angaben & Verantwortlicher',
      'toc.s2': '2. Grundsatz: Keine Erhebung personenbezogener Daten',
      'toc.s3': '3. Android-Berechtigungen & Zweck',
      'toc.s4': '4. Netzwerkverbindungen & Drittanbieter',
      'toc.s5': '5. Lokal gespeicherte Daten & Löschung',
      'toc.s6': '6. Datenschutz von Kindern',
      'toc.s7': '7. Ihre Rechte nach der DSGVO',
      'toc.s8': '8. Projekt-Website',
      'toc.s9': '9. Änderungen & Kontakt',

      's1.title': '1. Allgemeine Angaben & Verantwortlicher',
      's1.p1': 'Diese Datenschutzerklärung informiert über den Umgang mit Daten in der Android-App PyrTransit (Paketname: com.gomania.pyrtransit) sowie auf der Projekt-Website https://gomania6.github.io/pyrtransit/.',
      's1.p2': 'Entwickler und Verantwortlicher im Sinne der Datenschutz-Grundverordnung (DSGVO) ist Anton Kivshar, auftretend unter dem Pseudonym Gomania (nachfolgend „Entwickler“). Bei Fragen zum Datenschutz erreichen Sie uns direkt per E-Mail unter pyrtransit@gmail.com.',
      's1.p3': 'PyrTransit ist ein unabhängiges, nicht-kommerzielles Projekt mit öffentlich einsehbarem Quellcode (https://github.com/gomania6/pyrtransit). Es besteht keine Verbindung zu ZTM Poznań, der Stadt Posen oder Verkehrsunternehmen.',

      's2.title': '2. Grundsatz: Keine Erhebung personenbezogener Daten',
      's2.p1': 'PyrTransit basiert auf einer Offline-First- und Zero-Backend-Architektur. Der Entwickler betreibt keine eigenen Server und erhebt, speichert, verkauft oder teilt keinerlei personenbezogene Nutzerdaten.',
      's2.l1': 'Keine Registrierung und keine Nutzerkonten — wir fragen niemals nach Name, E-Mail-Adresse, Telefonnummer oder Zugangsdaten.',
      's2.l2': 'Keine Werbung und keine Werbe-IDs — die App enthält keine Werbe-SDKs und liest keine Google Advertising ID aus.',
      's2.l3': 'Keine Analyse oder Telemetrie — die App verwendet keine Tracking-Bibliotheken und keine automatischen Absturzberichte (z. B. Firebase Analytics, Crashlytics).',
      's2.l4': 'Keine In-App-Käufe — PyrTransit ist vollständig kostenlos und verarbeitet keine Zahlungsdaten.',

      's3.title': '3. Android-Berechtigungen & Zweck',
      's3.p1': 'Die App fordert nur Berechtigungen an, die für konkrete Navigationsfunktionen erforderlich sind. Optionale Berechtigungen können jederzeit in den Android-Systemeinstellungen verweigert oder widerrufen werden.',
      's3.thPerm': 'Android-Berechtigung',
      's3.thPurpose': 'Zweck in PyrTransit',
      's3.thSharing': 'Übermittlung an den Entwickler?',
      's3.r1.purpose': 'Anzeige Ihrer Position auf der Offline-Karte, Suche nach nahegelegenen Haltestellen und Routenplanung ab dem aktuellen Standort. Diese Berechtigung ist optional — Sie können Adressen auch manuell eingeben oder einen Punkt auf der Karte wählen.',
      's3.r1.sharing': 'Nein — Verarbeitung erfolgt ausschließlich lokal auf dem Gerät.',
      's3.r2.purpose': 'Aktive Fahrtbegleitung (TripTrackingService), die nur durch Ihre ausdrückliche Aktion gestartet wird. Bei erteilter GPS-Berechtigung nutzt der Dienst den Typ location; ohne GPS-Zugriff arbeitet er im Modus dataSync (GTFS-RT-Verspätungsupdates und fahrplanbasierte Hinweise). Währenddessen erscheint eine dauerhafte Benachrichtigung; der Dienst lässt sich mit einem Tippen beenden. Es findet kein unbemerktes Hintergrund-Tracking statt.',
      's3.r2.sharing': 'Nein — Verarbeitung erfolgt ausschließlich lokal auf dem Gerät.',
      's3.r3.purpose': 'Herunterladen öffentlicher Fahrpläne, der Offline-Vektorkarte von Posen, aktueller GTFS-RT-Verspätungen und ZTM-Meldungen sowie Beachtung der Option „Nur über WLAN aktualisieren“.',
      's3.r3.sharing': 'Nein — Anfragen gehen direkt an öffentliche Datenquellen (siehe Abschnitt 4).',
      's3.r4.purpose': 'Ausgabe von Umstiegs- und Ausstiegshinweisen während der aktiven Fahrtbegleitung, einschließlich der Standard-Spiegelung auf Smartwatches (z. B. Wear OS).',
      's3.r4.sharing': 'Nein — lokal auf dem Gerät erzeugt.',

      's4.title': '4. Netzwerkverbindungen & Dienste Dritter',
      's4.p1': 'Nach dem ersten Daten-Download funktioniert PyrTransit offline. Wenn eine Internetverbindung besteht und öffentliche Fahrpläne, Karten oder Echtzeitdaten geladen werden, erfolgt die Verbindung direkt von Ihrem Gerät über verschlüsseltes HTTPS (usesCleartextTraffic="false"). Technisch bedingt erhalten die Zielserver dabei Verbindungsmetadaten (z. B. Ihre IP-Adresse und den allgemeinen User-Agent-Header: PyrTransit/Version).',
      's4.l1': 'Abruf öffentlicher GTFS-RT-Daten (Fahrzeugpositionen, Verspätungen, Meldungen), Verkaufsstellen und Fahrzeugausstattungslisten. Ihre GPS-Koordinaten werden niemals an ZTM-Server übermittelt.',
      's4.l2': 'Herunterladen vorkompilierter Fahrplanpakete, der PMTiles-Vektorkarte, des Fußgängernetzes und der Offline-Adressdatenbank. Die technische Verarbeitung unterliegt der GitHub-Datenschutzerklärung:',
      's4.l3': 'Abruf von Kartenschrift-Glyphen (.pbf) zur Darstellung von Straßen- und Haltestellennamen auf der Vektorkarte (anschließend lokal zwischengespeichert).',
      's4.l4': 'Die App nutzt die Android-Standort-API (FusedLocationProviderClient) für eine energieeffiziente lokale Standortbestimmung sowie optional den Android-System-Geocoder als Reserve, falls eine Adresse nicht in der lokalen Offline-Datenbank enthalten ist. Ist in Ihren Geräteeinstellungen Android Auto Backup aktiviert, kann das System lokale App-Einstellungen gemäß der Google-Datenschutzerklärung in Ihrem persönlichen Google Drive sichern:',

      's5.title': '5. Lokal gespeicherte Daten & Löschung',
      's5.p1': 'Folgende Daten werden ausschließlich lokal im privaten App-Speicher Ihres Geräts abgelegt (DataStore, SQLite und interner Speicher):',
      's5.l1': 'Suchverlauf sowie zuletzt genutzte Routen und Linien.',
      's5.l2': 'Gespeicherte Schnellziele und Lieblingshaltestellen.',
      's5.l3': 'App-Einstellungen (Sprache, Design, Gehtempo, ZTM/PEKA-Ticketpräferenzen, WLAN-Update-Option).',
      's5.l4': 'Heruntergeladene Offline-Dateien (Fahrpläne, Vektorkarte Posen, Adressdatenbank, Zwischenspeicher für Meldungen und Verkaufsstellen).',
      's5.deleteTitle': 'Wie können Sie Ihre Daten löschen?',
      's5.deleteDesc': 'Da der Entwickler keine Daten auf externen Servern speichert, behalten Sie die volle Kontrolle. Sie können den Verlauf direkt in der App löschen oder alle lokalen Daten jederzeit unter Android-Einstellungen → Apps → PyrTransit → Speicher & Cache → Speicherinhalt löschen bzw. durch Deinstallation der App entfernen.',

      's6.title': '6. Datenschutz von Kindern',
      's6.p1': 'PyrTransit ist ein allgemeines Auskunftswerkzeug für den öffentlichen Nahverkehr und richtet sich nicht speziell an Kinder unter 13 bzw. 16 Jahren. Da die App kein Konto erfordert und keinerlei personenbezogene Daten erhebt, werden wissentlich keine Daten von Kindern gesammelt.',
      's6.p2': 'Wenn Sie Elternteil oder Erziehungsberechtigter sind und Fragen zur App haben, kontaktieren Sie uns bitte unter pyrtransit@gmail.com.',

      's7.title': '7. Ihre Rechte nach der DSGVO',
      's7.p1': 'Nach der Datenschutz-Grundverordnung (EU) 2016/679 (DSGVO) stehen Ihnen Rechte in Bezug auf personenbezogene Daten zu, darunter Auskunft, Berichtigung, Löschung, Einschränkung der Verarbeitung, Widerspruch sowie ein Beschwerderecht bei einer Aufsichtsbehörde (in Polen: Präsident des Amtes für den Schutz personenbezogener Daten — UODO, uodo.gov.pl).',
      's7.p2': 'Da PyrTransit keine personenbezogenen Daten auf Servern des Entwicklers speichert, liegt kein Nutzerprofil vor. Wenn Sie uns per E-Mail an pyrtransit@gmail.com schreiben, werden Ihre E-Mail-Adresse und der Inhalt Ihrer Nachricht ausschließlich zur Beantwortung Ihrer Anfrage verarbeitet (Art. 6 Abs. 1 lit. f DSGVO) und nach Abschluss oder auf Ihren Wunsch hin gelöscht.',

      's8.title': '8. Projekt-Website',
      's8.p1': 'Die Projekt-Website (https://gomania6.github.io/pyrtransit/) wird über GitHub Pages gehostet. Sie verwendet keine Cookies, keine Analysetools und keine Tracking-Skripte. Lediglich die gewählte Oberflächensprache wird lokal im Browser gespeichert (localStorage-Schlüssel pyrtransit_lang).',

      's9.title': '9. Änderungen dieser Erklärung & Kontakt',
      's9.p1': 'Diese Datenschutzerklärung kann bei Weiterentwicklungen der App angepasst werden (z. B. bei geänderten Berechtigungen oder Datenquellen). Die jeweils aktuelle Fassung ist stets unter https://gomania6.github.io/pyrtransit/privacy.html mit aktualisiertem Stand abrufbar.',
      's9.devLabel': 'Entwickler / Verantwortlicher:',
      's9.emailLabel': 'Kontakt-E-Mail:',
      's9.repoLabel': 'Quellcode & Fehlermeldungen:',

      'footer.desc': 'Unabhängiger, nicht-kommerzieller ÖPNV-Navigator für Posen und Umgebung. Keine Werbung, kein Tracking, kein eigener Server.',
      'footer.colProject': 'Projekt',
      'footer.repo': 'GitHub-Repository',
      'footer.releases': 'GitHub Releases',
      'footer.issues': 'Fehler melden',
      'footer.colSources': 'Datenquellen',
      'footer.colLegal': 'Lizenzen & Datenschutz',
      'footer.privacy': 'Datenschutzerklärung',
      'footer.attribution': 'Quellenangaben & Lizenzen (ATTRIBUTION.md)',
      'footer.ztmNotice': 'Verkehrsdaten stammen aus offenen Daten von ZTM Poznań / Stadt Posen und wurden für die App aufbereitet. Dieses Projekt steht in keiner Verbindung zu ZTM Poznań.',
      'footer.copyright': '© 2026 Anton Kivshar (Gomania). Quellcode lizenziert unter PolyForm Noncommercial 1.0.0.'
    }
  };

  let currentLang = 'pl';

  function detectInitialLang() {
    try {
      const params = new URLSearchParams(window.location.search);
      const queryLang = (params.get('lang') || '').toLowerCase().slice(0, 2);
      if (SUPPORTED_LANGS.includes(queryLang)) return queryLang;
    } catch (_) {
      // ignore URLSearchParams errors
    }

    try {
      const saved = localStorage.getItem(LANG_STORAGE_KEY);
      if (saved && SUPPORTED_LANGS.includes(saved)) return saved;
    } catch (_) {
      // ignore storage errors
    }

    const navLangs = Array.isArray(navigator.languages) && navigator.languages.length
      ? navigator.languages
      : [navigator.language || 'pl'];

    for (const raw of navLangs) {
      const code = String(raw || '').toLowerCase().slice(0, 2);
      if (SUPPORTED_LANGS.includes(code)) return code;
    }
    return 'pl';
  }

  function t(key) {
    const pack = DICT[currentLang] || DICT.pl;
    if (Object.prototype.hasOwnProperty.call(pack, key)) return pack[key];
    if (Object.prototype.hasOwnProperty.call(DICT.pl, key)) return DICT.pl[key];
    return key;
  }

  function setLang(lang) {
    if (!SUPPORTED_LANGS.includes(lang)) return;
    currentLang = lang;

    try {
      localStorage.setItem(LANG_STORAGE_KEY, lang);
    } catch (_) {
      // ignore storage errors
    }

    document.documentElement.lang = lang;
    document.title = t('pageTitle');

    const metaDesc = document.querySelector('meta[name="description"]');
    if (metaDesc) metaDesc.setAttribute('content', t('metaDesc'));

    document.querySelectorAll('[data-i18n]').forEach((el) => {
      const key = el.getAttribute('data-i18n');
      if (key) el.textContent = t(key);
    });

    document.querySelectorAll('.lang-btn').forEach((btn) => {
      const active = btn.getAttribute('data-lang') === lang;
      btn.classList.toggle('active', active);
      btn.setAttribute('aria-pressed', String(active));
    });
  }

  function initMobileNav() {
    const toggle = document.getElementById('nav-toggle');
    const drawer = document.getElementById('mobile-nav');
    if (!toggle || !drawer) return;

    const closeDrawer = () => {
      drawer.hidden = true;
      toggle.setAttribute('aria-expanded', 'false');
    };

    toggle.addEventListener('click', () => {
      const expanded = toggle.getAttribute('aria-expanded') === 'true';
      drawer.hidden = expanded;
      toggle.setAttribute('aria-expanded', String(!expanded));
    });

    drawer.querySelectorAll('a').forEach((link) => {
      link.addEventListener('click', closeDrawer);
    });

    document.addEventListener('keydown', (e) => {
      if (e.key === 'Escape' && !drawer.hidden) {
        closeDrawer();
      }
    });
  }

  function init() {
    document.querySelectorAll('.lang-btn').forEach((btn) => {
      btn.addEventListener('click', () => {
        const lang = btn.getAttribute('data-lang');
        if (lang) setLang(lang);
      });
    });

    initMobileNav();
    setLang(detectInitialLang());
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', init);
  } else {
    init();
  }
})();
