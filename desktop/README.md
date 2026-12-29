# Librera Desktop Dev (Linux)

Czytnik PDF i EPUB dla Linuksa z cytatami do TriliumNext, zrobiony na bazie gałęzi `feature/trilium-quotes`.

- Silnik: ten sam MuPDF 1.28.6 z łatkami Librery co w APK (`Builder/mupdf-1.28.6`), zbudowany z oficjalnymi bindingami Java.
- Trilium: wspólny kod z `app/src/main/java/com/foobnix/trilium`, czyli klient ETAPI, kolejka, synchronizacja z deduplikacją, klucz książki i TLS. Pliki są kompilowane wprost, bez kopii. Do tego teksty z `app/src/main/res/values{,-pl}/trilium_strings.xml`.
- UI: Swing + FlatLaf. Działa przez **XWayland** (OpenJDK nie ma natywnego toolkitu Wayland).
- Osobny build Gradle (`desktop/settings.gradle.kts`): nie konfiguruje aplikacji Android i nie potrzebuje Android SDK.

## Budowanie, testy, uruchomienie

```sh
desktop/scripts/build-mupdf.sh            # raz: MuPDF dla x86_64 (kopia drzewa z Builder/, reflink)
./gradlew -p desktop test                 # testy silnika i logiki cytatu (+ testy Trilium, gdy jest serwer, niżej)
./gradlew -p desktop run --args="książka.pdf"   # z repo
desktop/scripts/install-dev.sh            # instalacja dla użytkownika (osobny runtime z jlink)
```

Testy integracyjne Trilium (istniejące `TriliumIntegrationTest`) na testowym serwerze:

```sh
T=~/librera-desktop-test
TRILIUM_TEST_URL=https://127.0.0.1:8444 TRILIUM_TEST_TOKEN_FILE=$T/token.txt TRILIUM_TEST_CA=$T/ca/ca.crt \
  ./gradlew -p desktop test
```

Wymagania do budowy: JDK 21+ (testowane na 27), gcc, freetype2, openssl, python-reportlab (książki testowe). Do uruchamiania nic poza zainstalowanym katalogiem.

## Testowe TriliumNext

```sh
desktop/scripts/trilium-test.sh start     # kontener librera-desktop-trilium-test na https://127.0.0.1:8444
desktop/scripts/trilium-test.sh stop
desktop/scripts/trilium-test.sh status
```

Dane są w `~/librera-desktop-test/trilium-data`, przy pierwszym starcie kopiowane ze środowiska Waydroid (`~/librera-trilium-test`), które zostaje nietknięte. CA jest w `~/librera-desktop-test/ca/ca.crt`, token w `~/librera-desktop-test/token.txt`. Testowa matka to „Biblioteka testowa (desktop)” (`LbDeskParent01`). Podgląd: https://127.0.0.1:8444 w przeglądarce (najpierw zaufaj temu CA albo zaakceptuj wyjątek; hasło w `~/librera-trilium-test/password.txt`).

## Gdzie co leży

| Co | Gdzie |
|---|---|
| program | `~/.local/lib/librera-desktop-dev` (+ `~/.local/bin/librera-desktop-dev`) |
| menu, ikona, „Otwórz w…” w Dolphinie | `~/.local/share/applications/`, `icons/`, `kio/servicemenus/` |
| ustawienia (bez tokenu) | `~/.config/librera-desktop-dev/` |
| biblioteka, pozycje, podświetlenia, kolejka Trilium | `~/.local/share/librera-desktop-dev/` |
| token ETAPI | KWallet (Secret Service), wpis „Librera Desktop Dev: TriliumNext ETAPI”; bez KWallet tylko na sesję |

Instalacja nie zmienia domyślnych skojarzeń plików.

## Usuwanie wersji Dev

```sh
desktop/scripts/uninstall-dev.sh               # program, menu, ikona; dane i token zostają
desktop/scripts/uninstall-dev.sh --purge-data  # także dane, ustawienia i token (niewysłana kolejka przepada)
```

## Synchronizacja z telefonem (WebDAV / Nextcloud)

Ten sam mechanizm co na telefonie: `WebDavSync` i `WebDavClient` z `app/` (wspólny kod) synchronizują lokalną kopię folderu
`Librera` (`~/.local/share/librera-desktop-dev/Librera`) z folderem `Librera` na serwerze. Komputer zapisuje swoje pliki
w formacie telefonu, w `profile.<profil>/device.<nazwa komputera>/`:

- `app-Progress.json`: pozycja (`p` = strona/strony, `pt` = tekst strony jak w `getBookmarkText`). Przy otwarciu wygrywa
  najnowsza pozycja ze wszystkich urządzeń, a strona jest doprecyzowywana po `pt` (±10 stron) jak na telefonie.
- `app-Bookmarks.json`, `app-Annotations.json`: zakładki i podświetlenia, suma ze wszystkich urządzeń; usunięcie usuwa
  wszędzie. Podświetlenia EPUB z PC mają `pt` i tekst, bez CFI, bo telefon z silnikiem MuPDF CFI nie rysuje.
- `Librera/Books`: książki z telefonu pojawiają się w „Wszystkie książki”.

Telefon nie potrzebuje nowej wersji. Konfiguracja: menu Synchronizacja › Konto WebDAV / Nextcloud: ten sam serwer,
użytkownik, hasło aplikacji (KWallet) i profil Librery co na telefonie. Synchronizacja rusza przy starcie,
~20 s po zmianie, co 10 min, przy F5 i przy zamykaniu okna. Log: `~/.local/share/librera-desktop-dev/webdav.log`.

## Czego brakuje względem Androida

TTS, słowniki, tryb dwustronicowy, formaty poza obsługiwanymi przez MuPDF (np. DjVu), kolekcje i tagi, logowanie do
Nextclouda przez przeglądarkę (na PC: hasło aplikacji), synchronizacja przez Google Drive.
