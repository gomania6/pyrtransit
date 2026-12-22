# Współtworzenie projektu / Contributing to PyrTransit

*[Wersja polska](#wersja-polska) | [English version](#english-version)*

---

## Wersja polska

Dziękujemy za zainteresowanie rozwojem aplikacji **PyrTransit**! Zanim zgłosisz Pull Request (PR), poprawkę lub nową funkcję, zapoznaj się z poniższymi zasadami.

### Umowa licencyjna współtwórcy (CLA)

Przesyłając dowolny wkład (kod źródłowy, poprawki, dokumentację, zasoby lub inne materiały — dalej: **„Wkład”**) do repozytorium **PyrTransit** (poprzez Pull Request, zgłoszenie Issue lub w inny sposób), oświadczasz i zgadzasz się na następujące warunki:

1. **Udzielenie szerokiej licencji autorowi projektu:** Udzielasz właścicielowi projektu (`Gomania`, https://github.com/gomania6/PyrTransit) bezterminowej, nieodwołalnej, ogólnoświatowej, nieodpłatnej i niewyłącznej licencji na używanie, powielanie, modyfikowanie, publiczne udostępnianie, dystrybucję oraz sublicencjonowanie Twojego Wkładu **w dowolnym celu (w tym komercyjnym)** oraz na warunkach dowolnej licencji wybranej przez właściciela projektu w przyszłości.
2. **Zachowanie praw autorskich:** Zachowujesz pełne prawa autorskie do swojego Wkładu i nadal możesz z niego swobodnie korzystać we własnych projektach.
3. **Prawo do zgłoszenia:** Oświadczasz, że jesteś wyłącznym autorem Wkładu lub posiadasz pełne prawa do udzielenia powyższej licencji, a Wkład nie narusza praw autorskich ani patentowych osób trzecich.
4. **Licencja publiczna repozytorium:** W publicznym repozytorium **PyrTransit** Twój Wkład będzie udostępniany na warunkach licencji [PolyForm Noncommercial 1.0.0](LICENSE).

> **Uwaga dotycząca marki:** Wkład w projekt nie daje prawa do używania nazwy **PyrTransit** ani oficjalnych ikon i elementów graficznych w projektach zewnętrznych.

### Standardy kodu i architektury

- **Formatowanie:** przestrzegaj `.editorconfig` (UTF-8, `LF`, 4 spacje, `kotlin.code.style=official`). Komentarze i KDoc w kodzie prowadzone są w jednolitym języku rosyjskim z polskimi terminami domenowymi (`Strefa A`, `pętla`, `Komunikaty`).
- **Wspólne narzędzia:** zamiast duplikować kod, korzystaj z `core/` (`TransitTime`, `GeoMath`, `PolylineGeometry`, `SuspendCatching`, `AppLog`), `data/common/` (`AppJson`, `AtomicFiles`, `Sha256Utils`, `NetworkUtils`, `HttpUtils`, `ReadOnlySqliteHelper`) oraz `scripts/common.py`.
- **Korutyny:** w funkcjach `suspend` używaj wyłącznie `suspendRunCatching` (nigdy surowego `runCatching`, aby nie tłumić `CancellationException`).
- **Nazewnictwo:** w nowym kodzie nie używaj starszych nazw `OffDojade*` ani `Jakdojade*`, jednak **nie zmieniaj** identyfikatorów trwałych (`offdojade_prefs`, `offdojade_bg_sync`, `ODRC`/`ODRB`).

---

## English version

Thank you for your interest in contributing to **PyrTransit**! Before submitting a Pull Request (PR), bug fix, or new feature, please review the terms below.

### Contributor License Agreement (CLA)

By submitting any contribution (source code, patches, documentation, assets, or other materials — hereinafter referred to as **“Contribution”**) to the **PyrTransit** repository (via Pull Request, Issue, or any other channel), you represent and agree to the following terms:

1. **Grant of Broad License to the Project Maintainer:** You grant the project owner (`Gomania`, https://github.com/gomania6/PyrTransit) a perpetual, irrevocable, worldwide, royalty-free, non-exclusive license to use, reproduce, modify, publicly display, distribute, and sublicense your Contribution **for any purpose (including commercial purposes)** and under any license terms chosen by the project owner in the future.
2. **Retention of Copyright:** You retain full copyright ownership of your Contribution and remain free to use it in your own projects.
3. **Authority to Contribute:** You represent that you are the original author of the Contribution or have sufficient rights to grant the license above, and that the Contribution does not infringe any third-party intellectual property rights.
4. **Repository License:** Within the public **PyrTransit** repository, your Contribution will be distributed under the [PolyForm Noncommercial 1.0.0](LICENSE) license.

> **Trademark Notice:** Contributing to the project does not grant permission to use the **PyrTransit** name, official icons, or branding assets in external or derivative projects.

### Coding & Architecture Standards

- **Formatting:** Follow `.editorconfig` (UTF-8, `LF`, 4 spaces, `kotlin.code.style=official`). Code comments and KDoc are written in unified Russian with Polish transit domain terms (`Strefa A`, `pętla`, `Komunikaty`).
- **Shared utilities:** Reuse `core/` (`TransitTime`, `GeoMath`, `PolylineGeometry`, `SuspendCatching`, `AppLog`), `data/common/` (`AppJson`, `AtomicFiles`, `Sha256Utils`, `NetworkUtils`, `HttpUtils`, `ReadOnlySqliteHelper`), and `scripts/common.py` instead of duplicating helpers.
- **Coroutines:** Inside `suspend` functions, always use `suspendRunCatching` (never bare `runCatching`, which swallows `CancellationException`).
- **Naming:** Do not introduce legacy `OffDojade*` or `Jakdojade*` identifiers in new code, and **do not rename** persisted compatibility identifiers (`offdojade_prefs`, `offdojade_bg_sync`, `ODRC`/`ODRB`).
