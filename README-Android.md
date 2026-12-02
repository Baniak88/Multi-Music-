# Multi-Music

Multi-Music to aplikacja Android do wyszukiwania i odtwarzania publicznej muzyki z wielu źródeł. Odtwarzacz korzysta z okładek dostawców. Playlisty, ulubione, kolejka, pozycja i preferencje dostawców są zapisywane lokalnie.

## Uruchomienie

Projekt wymaga JDK 21, platformy Android SDK 37.0 i zaakceptowanych licencji SDK. Do kompilacji ustaw `ANDROID_HOME` lub `sdk.dir` w lokalnym `local.properties`. Zależności pobierają się z Google Maven, Maven Central i JitPack.

```sh
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Aplikacja obsługuje Android 8.0 lub nowszy (API 26). Plik z zadania `assembleDebug` jest podpisany kluczem debugowania używanym przez lokalny Android SDK.

## Wersja 1.3

Opcja **Wyszukaj w Deezerze** przekazuje zapytanie lub nazwę i wykonawcę utworu do oficjalnego Deezera. Android otwiera link w przypisanej aplikacji albo przeglądarce. Odtwarzanie i logowanie odbywają się po stronie Deezera. Zgłoszenia o nowy dostęp do API były zamknięte według komunikatu Deezer. [Status dostępu do API](https://en.deezercommunity.com/other-devices-49/deezer-api-current-track-82480)

## Wersja 1.2

Wyszukiwanie, biblioteka, kolejki i ustawienia źródeł korzystają ze wspólnej ciemnej kolorystyki, teł z bieżącej okładki i zaokrąglonych kart. Pasek odtwarzania na pozostałych ekranach pokazuje okładkę oraz umożliwia odtwarzanie lub wstrzymanie muzyki. Wyszukiwarka ma przewijane filtry, a biblioteka pokazuje okładki i liczby utworów na playlistach.

Sekcja **Źródła** wskazuje, że Deezer jest niedostępny w Multi-Music. Panel zawiera przełączniki tylko dla faktycznie zaimplementowanych dostawców.

## Wersja 1.1

Ekran odtwarzacza ma tło z okładki, nakładające się okładki kolejki, serce na aktywnej okładce, segmentowy pasek przewijania i listę z wyróżnieniem bieżącego utworu. Przycisk w nagłówku przewija ekran do kolejki. Nawigacja wstecz wraca do ekranu, z którego otwarto odtwarzacz.

Oficjalna platforma deweloperska TIDAL umożliwia dostęp do metadanych i krótkich próbek. Pełne odtwarzanie w TIDAL Embeds wymaga subskrypcji, dlatego TIDAL nie jest źródłem pełnych nagrań w Multi-Music. [Warunki dla deweloperów TIDAL](https://developer.tidal.com/documentation/guidelines/guidelines-developer-terms-3_0) · [Wytyczne TIDAL dotyczące odtwarzania](https://developer.tidal.com/documentation/guidelines/guidelines-design-guidelines)

## Korzystanie

- W ekranie **Szukaj** wybierz **Wszystko** lub konkretną kategorię. Dotknięcie utworu uruchamia kolejkę ze znalezionych nagrań. Dotknięcie albumu, wykonawcy albo playlisty otwiera dostępną listę utworów.
- W menu utworu można dodać go do własnej playlisty lub otworzyć stronę dostawcy. Sercem na ekranie odtwarzacza zarządzasz listą **Ulubione**.
- W ekranie **Źródła** możesz zmieniać priorytety, wyłączyć dostawcę i wybrać oszczędzanie danych. Preferencja jakości wpływa na następne rozwiązanie strumienia i ma zastosowanie tam, gdzie dostawca zwraca różne przepływności.
- Android Auto udostępnia lokalne playlisty przez sesję biblioteki Media3. Niezależnie od tej przeglądarki Media3 zapewnia sesję dla systemowych poleceń multimedialnych i powiadomienia.

## Testy

Testy jednostkowe uruchamiają się bez internetu. Testy rzeczywistych dostawców wymagają połączenia i są opcjonalne, ponieważ usługi zmieniają wyniki, limity i dostępność zależnie od sieci.

```sh
MULTIMUSIC_LIVE=audius ./gradlew testDebugUnitTest --tests 'pl.multimusic.LiveProviderTest' --rerun-tasks
MULTIMUSIC_LIVE=all ./gradlew testDebugUnitTest --tests 'pl.multimusic.LiveProviderTest' --rerun-tasks
```

## Licencje

Źródła aplikacji są udostępniane na warunkach GPL-3.0-or-later. Tekst licencji jest w pliku [COPYING](COPYING). NewPipe Extractor (GPL-3.0-or-later) odpowiada za obsługę YouTube i SoundCloud. InnerTubeX (GPL-3.0) jest alternatywnym klientem YouTube Music. Media3, OkHttp i Ktor używają licencji Apache-2.0. Audius jest używany przez publiczne API REST. [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor/tree/v0.27.1) · [InnerTubeX](https://github.com/MetrolistGroup/innertubex/tree/v0.13.2) · [Audius](https://docs.audius.co/api/)
