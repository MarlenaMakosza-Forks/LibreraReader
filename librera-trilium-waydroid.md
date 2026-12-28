# Claude Code · Librera Reader → TriliumNext → testy w Waydroidzie

Pracujesz na moim komputerze z Manjaro KDE i Waylandem. Zmodyfikuj klasyczną aplikację **Librera Reader** na Androida. Zaimplementuj funkcję, zbuduj APK, zainstaluj je w Waydroidzie, samodzielnie sprawdź cały przepływ i popraw wykryte błędy. Dopiero wtedy zostaw mi uruchomioną aplikację do testów. Odpowiadaj po polsku, krótko. Po rozpoznaniu repo opisz plan w kilku punktach i od razu działaj.

## Efekt, na którym mi zależy

Czytam PDF lub EPUB. Zaznaczam akapit, wybieram **Dodaj do Trilium**, opcjonalnie wpisuję własną myśl i klikam **Zapisz**. Od razu mogę czytać dalej w tym samym miejscu. Nie przechodzę do Trilium, nie kopiuję tekstu, nie wybieram ponownie książki ani folderu przy każdym cytacie. Zapis działa też poza domem bez dostępu do serwera.

Zakres obejmuje wyłącznie integrację z TriliumNext, przycisk przy zaznaczeniu, porządkowanie cytatów, mapowanie kolorów, kolejkę offline i ochronę przed duplikatami. Pomiń Anki, naukę angielskiego, słownik, tłumaczenia, AI, migrację z ReadEry i dwukierunkową synchronizację. Zachowaj istniejące funkcje Librery, zwłaszcza synchronizację książek i postępu przez WebDAV/Nextcloud. Bez nowego serwera pośredniczącego.

## 1. Repozytorium i wersja testowa

- Sprawdź instrukcje projektu, stan Git oraz środowisko. Użyj istniejącego repozytorium LibreraReader. Jeśli go nie ma, sklonuj publiczne źródła z `https://github.com/foobnix/LibreraReader.git` do osobnego katalogu. Nie wybieraj LibreraX. Zachowaj moje zmiany, pracuj lokalnie na osobnej gałęzi, bez publikacji, pushy i PR.
- Znajdź w kodzie ścieżki zaznaczania, zakładek i kolorów dla PDF oraz EPUB, metadane książki, spis treści, ustawienia, warstwę sieciową i mechanizmy pracy w tle. Dostosuj się do projektu. Ogranicz zmiany w istniejącym kodzie do potrzebnych punktów integracji.
- Przygotuj odrębną wersję debug o nazwie **Librera Trilium Dev**, z osobnym applicationId, zgodnymi identyfikatorami providerów, podpisem debug i oddzielnymi danymi. Zachowaj możliwość aktualizacji tego buildu. Nie odinstalowuj mojej Librery, nie kasuj jej danych ani nie zmieniaj mojej biblioteki. Nie używaj kluczy produkcyjnych.

## 2. Konfiguracja w aplikacji

Dodaj w ustawieniach sekcję **TriliumNext**. Zapisuj i przywracaj po restarcie poniższe ustawienia.

- Adres serwera i token ETAPI. Użyj oficjalnego API zgodnego z wersją serwera. Dokumentacja jest pod adresem `https://docs.triliumnotes.org/user-guide/advanced-usage/etapi/api-reference`.
- **Test połączenia** sprawdza uwierzytelnienie i dostępność wybranej notatki bez tworzenia danych.
- **Notatka matka** wskazywana przeze mnie przez wyszukiwanie i wybór lub wklejenie ID. Pokaż nazwę i ścieżkę, przechowuj stabilne ID. Nie zapisuj domyślnie w korzeniu ani w globalnym Inboxie. Jeśli notatka zniknie, zachowaj kolejkę i poproś o naprawę konfiguracji.
- Edytowalna lista kategorii książek oraz osobna konfiguracja znaczenia kolorów. Ustawienia mają być dostępne także z okna dodawania cytatu.
- Token chroń z użyciem Android Keystore lub równoważnego mechanizmu projektu. Wyklucz go z logów, eksportu ustawień, synchronizacji WebDAV i repozytorium. Używam domowego HTTPS z prywatnym CA. Zapewnij weryfikację certyfikatu i nazwy hosta oraz bezpieczną możliwość zaufania własnemu CA dla tej integracji. Nie wyłączaj weryfikacji TLS.

## 3. Drzewo w Trilium

Domyślny układ to **matka → kategoria książki → tytuł — autor → rozdział → cytat**. Przykład docelowego miejsca zapisu:

> Biblioteka / Inżynieria oprogramowania / A Philosophy of Software Design — John Ousterhout / 02. The Nature of Complexity / Złożoność a krótkie funkcje

- Matkę wybieram raz. Przy pierwszym cytacie z książki wybieram lub tworzę kategorię. Pozwól pominąć kategorię i utworzyć książkę bezpośrednio pod matką. Zapamiętaj również taki wybór. W kolejnych zapisach pokazuj zwarty podgląd miejsca docelowego z opcją zmiany.
- Automatycznie twórz tylko brakujące elementy pod wybraną matką. Korzystaj z istniejących elementów, jeśli pasują jednoznacznie. Przy niejednoznaczności zapytaj raz. Nie łącz książek po samym tytule. Po zmianie kategorii w aplikacji zachowaj istniejącą notatkę książki i jej dzieci. Przed przeniesieniem pokaż, co się zmieni. Nie usuwaj cudzych gałęzi ani klonów.
- Pobierz tytuł i autora z metadanych. Przy brakach zaproponuj nazwę pliku i pozwól jednorazowo poprawić dane. Do identyfikacji użyj stabilnego identyfikatora książki lub wydania, odpornego na zmianę ścieżki. Zapisuj powiązania z ID w Trilium. Zmiana nazwy notatki w Trilium nie może skutkować tworzeniem kopii.
- Rozdział ustalaj według początku zaznaczenia i spisu treści. Rozróżniaj rozdziały o identycznych tytułach. Jeśli brak wiarygodnego rozdziału, zapisuj cytat bezpośrednio pod książką. Nie zgaduj.
- Jeden cytat to jedna podnotatka tekstowa z krótkim tytułem z początku komentarza lub cytatu. W treści umieść cytat jako blok cytatu, oddzielnie mój komentarz, źródło, lokalizację i datę zaznaczenia. W PDF zapisz numer strony pliku liczony od 1, w EPUB zachowaj stabilną lokalizację dostępną w czytniku. Koduj tekst bezpiecznie jako HTML. Nie nadpisuj moich późniejszych edycji przy ponawianiu wysyłki.

## 4. Obsługa zaznaczenia i kolory

- Dodaj akcję **Dodaj do Trilium** w menu zaznaczonego tekstu dla PDF i EPUB. Umożliwiaj też wysłanie istniejącego podświetlenia wraz z jego kolorem oraz komentarzem, jeśli jest dostępny. Nie wysyłaj automatycznie pozostałych podświetleń.
- W lekkim oknie nad czytnikiem pokaż fragment cytatu, opcjonalne wielowierszowe pole komentarza, kategorię cytatu i skróconą ścieżkę. Zachowaj miejsce czytania. Anulowanie nie tworzy wpisu.
- **Kategoria książki** określa miejsce w drzewie. **Kategoria cytatu** wynika z koloru i trafia do etykiety Trilium na cytacie. Nie twórz folderów według kolorów. Użyj faktycznej palety Librery. Domyślne mapowanie, które mogę zmieniać:

| Kolor | Znaczenie |
|---|---|
| Żółty | Ważna wiedza |
| Zielony | Do zastosowania |
| Czerwony | Nie zgadzam się |
| Niebieski | Do zweryfikowania |
| Fioletowy | Eksperyment lub Digital Garden |

Dla tekstu bez koloru i kolorów bez przypisania pozwól zapisać bez etykiety. Pozwól zmienić znaczenie pojedynczego cytatu bez zmieniania globalnych ustawień.

## 5. Zapis offline i brak duplikatów

- Po kliknięciu Zapisz najpierw trwale zapisz komplet danych lokalnie, wraz z docelową konfiguracją, kategoriami i identyfikatorem operacji. Po udanym zapisie lokalnym zamknij okno. Sieć obsługuj w tle. Pokazuj dyskretnie różnicę między „W kolejce” i „Zapisano w Trilium”.
- Kolejka przetrwa zamknięcie aplikacji i ponowne uruchomienie. Ponów wysyłkę po odzyskaniu dostępu do serwera z rosnącymi odstępami. Sam dostęp do internetu nie oznacza dostępności domowego Trilium. Pokaż liczbę oczekujących, powód blokady i przycisk „Ponów”. Przy błędzie tokenu lub TLS wstrzymaj bezcelowe próby. Nie kieruj starych wpisów na inny serwer po zmianie ustawień.
- Zapewnij idempotentne tworzenie kategorii, książek, rozdziałów, cytatów i etykiet. Sam lokalny znacznik „wysłano” nie wystarcza. Obsłuż przypadek, w którym Trilium utworzyło notatkę, ale odpowiedź HTTP zaginęła. Zweryfikuj użycie stabilnych, zgodnych z ETAPI identyfikatorów przy tworzeniu i odczycie. Przy kolizji sprawdź tożsamość obiektu i jego położenie. Nie nadpisuj obcej notatki.
- Ten sam fragment z tej samej lokalizacji w tym samym wydaniu, wysłany dwukrotnie, ma dać jeden wpis. Ten sam tekst w dwóch lokalizacjach ma dać dwa wpisy. Wykorzystaj zakres zaznaczenia lub ustabilizowane pozycje, nie sam tekst, kolor, nazwę pliku ani godzinę. Przy innym komentarzu do zapisanego cytatu uprzedź o istniejącym wpisie i nie zgub nowego komentarza.
- Zweryfikuj współbieżny zapis kilku cytatów z nowej książki. Jeżeli ten sam plik jest czytany na dwóch urządzeniach, wykorzystaj stabilne klucze także po stronie Trilium. Opisz realne ograniczenia deduplikacji między urządzeniami.

## 6. Obowiązkowe testy i instalacja w Waydroidzie

1. Sprawdź JDK, SDK, NDK, Gradle, narzędzia projektu, stan Waydroida i ABI Androida. Dobierz działający wariant debug z bibliotekami natywnymi pasującymi do urządzenia. Najpierw potwierdź, że wybrany wariant się buduje. Nie resetuj istniejącego Waydroida.
2. Przygotuj izolowaną lokalną instancję testową prawdziwego TriliumNext z pustą bazą i testowym tokenem. Użyj osobnego wolumenu i portu, osiągalnego z Waydroida bez publicznego wystawiania usługi. Nie testuj na mojej prywatnej bazie. Nie żądaj ode mnie tokenu produkcyjnego. Utwórz testową matkę „Biblioteka testowa”. Nie utrwalaj sekretów w APK.
3. Przygotuj własny mały PDF i EPUB z polskimi znakami, dwoma rozdziałami oraz powtarzającym się zdaniem w różnych miejscach. Dodaj przypadek bez autora lub spisu treści. Udostępnij pliki testowej aplikacji.
4. Uruchom testy jednostkowe i integracyjne. Zainstaluj APK w Waydroidzie, np. przez `waydroid app install`, uruchom właściwy pakiet i samodzielnie przetestuj interfejs przez dostępne narzędzia Androida, np. ADB i UI Automator. W razie problemów sprawdź logi, popraw kod, przebuduj i ponów test. Sam zielony build nie kończy zadania.
5. Użyj rzeczywistego UI do zaznaczenia tekstu w obu formatach, wpisania komentarza i zapisania go. Odczytaj przez ETAPI wynik po stronie serwera. Porównaj drzewo, treść, etykiety i liczbę wpisów z oczekiwaniami.
6. Sprawdź też zapis bez komentarza, anulowanie, ponowne użycie kategorii, brak rozdziału, różne kolory, dwa identyczne cytaty w różnych miejscach, podwójne kliknięcie, ponowienie po restarcie, błędny token i niedostępność serwera. Zasymuluj utratę odpowiedzi po skutecznym zapisie np. w teście integracyjnym. Nie odcinaj sieci całemu hostowi. Potwierdź, że po powrocie serwera kolejka opróżnia się bez duplikatów.
7. Zweryfikuj, że normalne czytanie, zaznaczanie, powrót do ostatniej pozycji i istniejące zakładki nadal działają. Nie podłączaj mojego produkcyjnego Nextclouda.

## 7. Przekazanie mi do testów

Po udanych testach pozostaw **ostatni sprawdzony APK zainstalowany i uruchomiony w Waydroidzie**, podłączony do działającej testowej instancji Trilium. Zostaw otwartą przykładową książkę przy fragmencie, którego jeszcze nie eksportowano. Przygotuj mi dostęp do podglądu testowej bazy bez ujawniania sekretów w czacie. Podaj sposób zatrzymania i ponownego uruchomienia środowiska testowego.

Na końcu podaj krótko:

- co działa, co faktycznie przetestowałeś i które testy pozostały niewykonane,
- nazwę pakietu, pełną ścieżkę APK i miejsce podglądu testowych notatek,
- maksymalnie pięć kroków do mojego testu oraz gdzie później skonfigurować własny serwer i matkę.

Jeśli coś blokuje test na urządzeniu, wykonaj wszystkie pozostałe możliwe prace i opisz konkretną przeszkodę. Nie nazywaj aplikacji gotową do testów w Waydroidzie bez potwierdzenia, że się tam uruchamia i podstawowa ścieżka zapisu działa. Nie wysyłaj żadnych danych poza lokalne środowisko testowe.
