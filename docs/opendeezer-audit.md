# OpenDeezer w Multi Music

## Zakres i decyzja

Sprawdzono OpenDeezer 3.1.4 z gałęzi main, commit `430293932be8a89ddbb8485890511da86ed35ba2`. Android upstream buduje interfejs Compose i wiąże pakiet `mobile` z Go przez gomobile. Historia obejmuje rozdzielanie ABI i odtwarzalne pakiety F-Droid (#62, #65). [Kod i historia wersji](https://github.com/Cycl0o0/OpenDeezer/commits/430293932be8a89ddbb8485890511da86ed35ba2/)

| Obszar | Ustalenie |
|---|---|
| Android | `LoginScreen.kt` pobiera sesję z WebView. `Prefs.kt` korzysta z Android Keystore, a `Engine.kt` przekazuje operacje do wiązania Go. [Android upstream](https://github.com/Cycl0o0/OpenDeezer/tree/430293932be8a89ddbb8485890511da86ed35ba2/gui/android) |
| SDK i mobilny interfejs | `sdk/deezer` udostępnia klienta katalogowego. `sdk/player` oraz `mobile/odmobile.go` wiążą własną ścieżkę pobrania i dekodowania audio. [SDK](https://github.com/Cycl0o0/OpenDeezer/tree/430293932be8a89ddbb8485890511da86ed35ba2/sdk) · [Mobile](https://github.com/Cycl0o0/OpenDeezer/tree/430293932be8a89ddbb8485890511da86ed35ba2/mobile) |
| Rdzeń | `corelib` i `internal/deezer` zawierają połączenie klienta, kolejki i odtwarzania oraz własne odszyfrowywanie strumieni. Brak potwierdzonego trybu pełnego odtwarzania z gwarancją zachowania oficjalnego mechanizmu reklam Deezer Free. [Corelib](https://github.com/Cycl0o0/OpenDeezer/tree/430293932be8a89ddbb8485890511da86ed35ba2/corelib) · [Internal](https://github.com/Cycl0o0/OpenDeezer/tree/430293932be8a89ddbb8485890511da86ed35ba2/internal/deezer) |
| Toolchain | Go 1.25.12, gomobile i Android NDK. Gradle upstream deklaruje minSdk 24, compileSdk 34 oraz podział arm64-v8a, armeabi-v7a, x86 i x86_64. To deklaracje kompilacji upstream, bez testu kompatybilności JNI z Multi Music. [Dokumentacja upstream](https://github.com/Cycl0o0/OpenDeezer/tree/430293932be8a89ddbb8485890511da86ed35ba2/docs) |

Pełny moduł nie został wdrożony. Brakuje potwierdzonego kanału odtwarzania i autoryzacji zgodnego z wymaganiami zadania. Samo rozpoznanie planu konta nie potwierdza zgodności odtwarzania ani obsługi reklam. Dotyczy to także Premium. Żadna próbka nie jest przedstawiana jako pełny utwór.

## Multi Music i wdrożony zakres

- `MusicProvider` i `SourceManager` stanowią granicę katalogu i rozwiązywania adresów audio. Wspólny model przechowuje identyfikator dostawcy i oryginalne ID. `Library` zapisuje playlisty, kolejkę i ustawienia jako dane lokalne w SharedPreferences, bez osobnej bazy SQL.
- `PlaybackService` wykorzystuje Media3 ExoPlayer i MediaLibrarySession. Zarządza kolejką, przełączaniem źródeł, Audio Focus oraz pozycją odtwarzania. Wiązanie natywnego silnika wymagałoby osobnej implementacji cyklu życia i ekskluzywnego Audio Focus, a nie podstawienia adresu URL do istniejącego resolvera.
- `MainActivity.java` dodaje filtr działających adapterów katalogu i oznaczenie źródła przy utworze. Deezer pozostaje jawnie dostępny przez zewnętrzne wyszukiwanie. Można sprawdzić odpowiedź publicznego katalogu z ekranu Źródła.
- `DeezerLinks.java` obsługuje oficjalne linki i ograniczony czasowo test publicznego katalogu z istniejącym klientem HTTP. Test rozróżnia błąd transportu, HTTP, błąd API oraz nieoczekiwany format. Nie potrzebuje danych konta.
- `DeezerLinksTest.java` sprawdza linki i interpretację odpowiedzi. `app/build.gradle` podnosi numer wydania do 1.4; pakiet `pl.multimusic` i minSdk 26 pozostają aktualne.

## Licencje

Multi Music jest GPL-3.0-or-later, a OpenDeezer AGPL-3.0. Sekcja 13 obu licencji dopuszcza połączenie utworów, z odrębnymi obowiązkami dotyczącymi źródeł i interakcji sieciowej dla połączonego utworu. Licencja kodu nie daje dostępu do katalogu, autoryzacji ani praw do odtwarzania treści. Nie dołączono kodu ani bibliotek OpenDeezer do APK. [GPL §13](https://www.gnu.org/licenses/gpl-3.0.html#section13) · [AGPL §13](https://www.gnu.org/licenses/agpl-3.0.html#section13)

## Ręczna weryfikacja na telefonie

1. Zainstaluj podpisany APK na Androidzie 8.0 lub nowszym. Jeśli instalujesz przez ADB, użyj `adb install -r Multi-Music-1.4-debug.apk`.
2. Otwórz **Źródła → Sprawdź dostęp do katalogu Deezer**. Porównaj zachowanie online i w trybie samolotowym. Wynik dotyczy dostępności katalogu.
3. **Free**. Użyj **Otwórz Deezer** i zaloguj się na własne konto w Deezerze. Potwierdź typ planu, region i możliwość uruchomienia wybranego utworu w oficjalnym kliencie. Sprawdź też przekazanie wyszukania z Multi Music. Sam odsłuch nie potwierdza wartości 128 kbps.
4. **Premium**. Wykonaj te same kroki na osobnym koncie. Jakość i uprawnienia sprawdź w oficjalnym odtwarzaczu. W obu przypadkach wylogowanie i sesja należą do Deezera.
5. W Multi Music sprawdź playlistę, filtrowanie źródeł, zmianę pozycji kolejki i sterowanie w tle na dotychczasowych dostawcach. Ręczny test wymaga urządzenia oraz dostępnej sieci.

Scenariusze Free i Premium nie są potwierdzonymi wynikami testów. Środowisko nie ma konta testowego. Raport wykonania kompilacji i testów znajduje się poniżej.

## Wyniki z 2 grudnia 2026

| Test | Wynik |
|---|---|
| Multi Music | `assembleDebug testDebugUnitTest lintDebug` zakończone powodzeniem. 11 testów lokalnych przeszło, w tym diagnostyka odpowiedzi Deezer. Lint zgłosił 0 błędów i 14 ostrzeżeń. |
| Podpis APK | `apksigner` potwierdził ten sam certyfikat SHA-256 co w APK 1.3. |
| OpenDeezer | 7 testów lokalnych SDK i parserów przeszło. Wyszukiwanie użyło serwera testowego i sprawdziło sukces, częściową niedostępność i pełną niedostępność. |
| Audius i SoundCloud przez NewPipe | Testy sieciowe przeszły. Wyszukiwanie zwróciło nagrania, a publiczne strumienie dało się odczytać. |
| YouTube przez NewPipe, InnerTubeX, publiczny katalog Deezer | Proxy środowiska odmówiło zestawienia tunelu HTTPS z kodem CONNECT 403. Testy obu adapterów YouTube zakończyły się błędem. Proxy nie pozwoliło ocenić dostępności publicznego katalogu Deezer na urządzeniu użytkownika. |
| Testy Androida na urządzeniu | Logowanie, odtwarzanie w tle, Bluetooth i zachowanie UI nie zostały zweryfikowane w tym przebiegu. |

Multi Music skompilowano z AGP 9.5.0, Gradle 9.8.2, Kotlin 2.4.21 i Android SDK 37.0. Odtwarzacz korzysta z Media3 1.11.1. Gałąź diagnostyczna nie dodaje zależności NDK ani Go Mobile. Workflow służy do publikacji zweryfikowanego lokalnego APK i nie wymaga przekazywania klucza podpisywania do GitHuba.

## Wersja 1.5 — Deezer we wspólnej wyszukiwarce

`DeezerCatalog` przenosi mapowanie publicznych tras wyszukiwarki z OpenDeezer na istniejący interfejs `MusicProvider`. Wybierz **Wszystkie źródła** lub **Deezer** i wyszukaj utwory, albumy, wykonawców lub playlisty. Wyniki i zawartość kolekcji otwierają się wewnątrz Multi Music. [Kod katalogu OpenDeezer](https://github.com/Cycl0o0/OpenDeezer/blob/430293932be8a89ddbb8485890511da86ed35ba2/internal/deezer/client.go#L606)

Multi Music odtwarza w Media3 wyłącznie adresy z pola `preview` zwróconego przez publiczne API, do 30 sekund. Próbki trafiają do wspólnej kolejki i biblioteki jako osobne pozycje, bez zastępowania pełnych utworów. Nawigacja Deezer nie otwiera zewnętrznych aplikacji. Dostęp do konta, uprawnienia Free i Premium oraz pełne strumienie pozostają poza zakresem tej wersji.

Testy jednostkowe korzystają z lokalnych odpowiedzi JSON i sprawdzają mapowanie wyników, trasy kolekcji, rozdzielenie próbek od pełnych utworów oraz akceptowanie wyłącznie podglądu z domeny CDN Deezer. Próba połączenia z publicznym API w Cloud zakończyła się odmową tunelu przez proxy (`CONNECT 403`). Odpowiedź serwera Deezer i odtwarzanie próbek na telefonie pozostają niepotwierdzone.

Kompilacja 1.5, lint i 11 testów jednostkowych zakończyły się powodzeniem. APK zachowuje certyfikat podpisujący 1.4.
