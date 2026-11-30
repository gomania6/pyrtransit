<div align="center">
  <img src="icon/pyricon.png" alt="PyrTransit Logo" width="110" height="110" />

  <h1>PyrTransit</h1>

  <p><strong>Szybka nawigacja komunikacji miejskiej ZTM Poznań w trybie offline-first — z silnikiem Range-RAPTOR, mapami wektorowymi i śledzeniem GTFS-RT.</strong></p>

  <p>
    <img src="https://img.shields.io/badge/API-26%2B-15803D?style=flat-square&logo=android&logoColor=white" alt="Min SDK 26+" />
    <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.0.21" />
    <a href="https://github.com/gomania6/pyrtransit/releases/latest">
      <img src="https://img.shields.io/github/v/release/gomania6/pyrtransit?style=flat-square&color=0284C7&label=Release" alt="Latest Release" />
    </a>
    <a href="LICENSE">
      <img src="https://img.shields.io/badge/License-MIT-D97706?style=flat-square" alt="License MIT" />
    </a>
  </p>

  <p>
    <a href="https://github.com/gomania6/pyrtransit/releases/latest">
      <img src="https://img.shields.io/badge/Pobierz%20APK-GitHub%20Releases-15803D?style=for-the-badge&logo=android&logoColor=white" alt="Pobierz APK z GitHub Releases" />
    </a>
  </p>
</div>

---

## Zrzuty ekranu

<p align="center">
  <img src="docs/screenshots/screen1.jpg" alt="Wyniki wyszukiwania połączeń offline (RAPTOR)" width="23%" />
  <img src="docs/screenshots/screen2.jpg" alt="Mapa wektorowa offline MapLibre i PMTiles z trasą" width="23%" />
  <img src="docs/screenshots/screen3.jpg" alt="Szczegóły trasy z pociągiem PKM i ostrzeżeniem o krótkiej przesiadce" width="23%" />
  <img src="docs/screenshots/screen4.jpg" alt="Szczegóły przesiadki i kalkulator taryfy PEKA tPortmonetka" width="23%" />
</p>

---

## Kluczowe funkcje

* **Błyskawiczne wyznaczanie tras offline (Range-RAPTOR):** własny silnik oparty na płaskich tablicach `IntArray` w pamięci RAM (~1–20 ms na zapytanie) z prekompilowanym grafem binarnym (`raptor_graphs.bundle.gz`) i 3-kryterialną optymalizacją Pareto (*czas dotarcia + liczba przesiadek + łączny czas dojścia*).
* **Pełna siatka połączeń aglomeracji:** obsługa tramwajów, autobusów dziennych, nocnych i podmiejskich **ZTM Poznań** oraz pociągów **Kolei Wielkopolskich / Polregio** w strefach taryfowych **A, B, C i D**.
* **Śledzenie na żywo (GTFS-RT):** odświeżanie `trip_updates.pb` oraz `vehicle_positions.pb` przez Square Wire Protobuf z obsługą `ETag`/`304 Not Modified`, kompresją GZIP, ochroną baterii (`repeatOnLifecycle(STARTED)`) oraz blokadą przestrzenną GPS zapobiegającą przedwczesnemu statusowi *„Odjechał”*.
* **Asystent podróży i alerty wysiadania:** stałe powiadomienie z postępem trasy, jednorazowy alert *Heads-Up* z podwójną wibracją (1–2 przystanki lub `< 400 m` przed przesiadką/celem), adaptacyjne próbkowanie GPS oraz pełne wsparcie dla smartwatchy (**Wear OS, Garmin, Mi Band, Zepp**).
* **Mapy wektorowe offline (MapLibre + PMTiles):** mapa Poznania i okolic (`poznan.pmtiles`, Protomaps v4) z motywem jasnym oraz **AMOLED Dark**, dynamicznym limitem 60/30 FPS, podglądem pojazdów na żywo i interaktywnymi tabliczkami przystankowymi.
* **Kalkulator taryfy ZTM Poznań:** automatyczne porównanie kosztów **PEKA tPortmonetka** (z uwzględnieniem zasad przesiadek `≤ 20 min`) oraz biletów czasowych (15 / 45 / 90 min, 24h) dla taryfy **Normalnej** i **Ulgowej**.
* **Interfejs w 5 językach:** natywne wsparcie dla języka polskiego (**PL**), angielskiego (**EN**), ukraińskiego (**UK**), rosyjskiego (**RU**) i niemieckiego (**DE**).

---

## Architektura i stos technologiczny

Projekt wykorzystuje architekturę **Clean Architecture (`data` / `domain` / `ui`)** połączoną z wzorcem **MVVM** i reaktywnym przepływem danych:

* **UI i motyw:** Jetpack Compose (BOM `2024.10.01`), Material 3, Navigation Compose, adaptacyjna paleta o wysokim kontraście (Light / AMOLED Dark).
* **Asynchroniczność i DI:** Kotlin Coroutines & Flow, Koin `4.0` (`koin-android`, `koin-androidx-compose`, `koin-androidx-workmanager`).
* **Dane lokalne i praca w tle:** Room `2.6` (KSP), DataStore Preferences, WorkManager `2.10`.
* **Sieć i dane czasu rzeczywistego:** OkHttp 4, Square Wire `5.1` (GTFS-RT Protobuf), `kotlinx.serialization`, Google Play Services Location.
* **Mapy:** MapLibre Native Android SDK `11.13` + offline PMTiles (Protomaps v4).
* **Automatyzacja (CI/CD):** GitHub Actions codziennie pobiera rozkłady ZTM Poznań, wykrywa zmiany przez SHA-256 i publikuje gotowe paczki SQLite + grafy RAPTOR (`schedule-latest`) oraz ekstrakt mapy (`map-v1`) w sekcji GitHub Releases.

---

## Budowanie projektu lokalnie

Projekt **nie wymaga żadnych kluczy API ani plików Firebase** — kompiluje się od razu po sklonowaniu.

### Wymagania
* **JDK 21** (kompilacja JVM target 17)
* **Android SDK** (`compileSdk 35`, `minSdk 26`)
* **Android Studio** Ladybug lub nowsze (opcjonalnie)

### Krok po kroku

1. **Sklonuj repozytorium:**
   ```bash
   git clone https://github.com/gomania6/pyrtransit.git
   cd pyrtransit
   ```

2. **(Opcjonalnie) Skonfiguruj podpis wersji Release:**
   Jeśli chcesz podpisać paczkę własnym kluczem, utwórz plik `keystore.properties` w katalogu głównym projektu (w przeciwnym razie Gradle użyje klucza debug):
   ```properties
   storeFile=pyrtransit-release.jks
   storePassword=TWOJE_HASLO_KEYSTORE
   keyAlias=TWOJ_ALIAS
   keyPassword=TWOJE_HASLO_KLUCZA
   ```

3. **Uruchom testy jednostkowe:**
   ```bash
   ./gradlew testDebugUnitTest
   ```

4. **Zbuduj zoptymalizowany plik APK (R8 + shrinkResources):**
   ```bash
   ./gradlew assembleRelease
   ```
   Gotowy plik APK znajdziesz w ścieżce: `app/build/outputs/apk/release/app-release.apk`.

---

## Źródła danych i licencja

* **Rozkłady jazdy i dane na żywo:** ZTM Poznań (Otwarte Dane), Koleje Wielkopolskie oraz Polregio (za pośrednictwem agregatora `mkuran.pl`).
* **Mapy i geodane:** © OpenStreetMap contributors (ODbL), Protomaps (PMTiles), MapLibre Native.
* **Geometria piesza i geokodowanie:** OSRM, Photon, Nominatim.
* **Licencja aplikacji:** udostępniana na licencji [PolyForm Noncommercial 1.0.0](LICENSE).

> **Zastrzeżenie:** PyrTransit jest niezależnym, niekomercyjnym projektem open-source i nie jest powiązany z ZTM Poznań ani żadnym innym przewoźnikiem.
