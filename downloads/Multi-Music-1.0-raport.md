# Raport Multi-Music 1.0

## Zmiany

- Natywna aplikacja Android z polskim interfejsem, biblioteką, ulubionymi, edycją własnych playlist i zapisem pozycji odtwarzania. Widok odtwarzacza korzysta z rzeczywistych okładek, pokazuje sąsiadujące pozycje kolejki i umożliwia przewijanie, losowanie oraz powtarzanie.
- Wspólny interfejs `MusicProvider` i równoległe wyszukiwanie utworów, albumów, wykonawców i playlist. Silnik porównuje znormalizowane tytuły, wykonawców, długość i dostępny ISRC. Rozpoznawane warianty obejmują m.in. remiksy, nagrania na żywo, wersje akustyczne, rozszerzone i remastery.
- Wybór strumienia według dostępności, priorytetu i przepływności. Silnik ma limity czasu, ponawianie błędów przejściowych, czasową blokadę po serii błędów oraz odświeżanie adresów strumieni. Po błędzie odtwarzania próbuje odświeżyć bieżące źródło, a potem wybiera kolejne dopasowanie i zachowuje pozycję.
- Media3 ExoPlayer i MediaLibraryService zapewniają buforowanie, sesję odtwarzania w tle, powiadomienie, obsługę systemowych przycisków multimedialnych i udostępnianie playlist przeglądarce Android Auto.
- Panel **Źródła** pokazuje wersję dostawcy, wynik i czas ostatniego zapytania, stan odtwarzania i ostatni błąd. Pozwala włączać dostawców i zmieniać kolejność niezależnie od preferencji jakości.

## Dostawcy

| Dostawca | Zakres i wynik |
|---|---|
| Audius REST v1 | Rzeczywiste wyszukiwanie utworów, wykonawców i playlist. Test integracyjny pobrał publiczny strumień MP3. FFmpeg zdekodował 8 sekund osadzonego w odpowiedzi audio, 48 kHz stereo. Część wyników ma ograniczenia dostępności lub zwraca 404 albo 429. [Audius API](https://docs.audius.co/api/) |
| SoundCloud przez NewPipe v0.27.1 | Test integracyjny zwrócił wyniki i pobrał dane z rzeczywistego publicznego adresu strumienia. Adapter wyszukuje utwory, wykonawców i playlisty. [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor/tree/v0.27.1) |
| YouTube przez NewPipe v0.27.1 | Adapter jest źródłem głównym. Proxy środowiska testowego odrzuca połączenia z domenami YouTube, zwracając 403 na zestawianiu tunelu. Wynik odtwarzania pozostaje niezweryfikowany. [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor/tree/v0.27.1) |
| YouTube Music przez InnerTubeX v0.13.2 | Alternatywny adapter wykorzystuje publiczne wyszukiwanie bez konta oraz bezpośrednie audio zwrócone przy statusie odtwarzania OK. Dostęp do domen YouTube jest blokowany przez proxy środowiska testowego. Odtwarzanie pozostaje niezweryfikowane. [InnerTubeX](https://github.com/MetrolistGroup/innertubex/tree/v0.13.2) |
| Deezer | Pominięty po sprawdzeniu OpenDeezer. Jest to nieoficjalna reimplementacja na licencji AGPL-3.0; deklaracja działania z Deezer Free w tym projekcie nie potwierdza oficjalnie dozwolonego dostępu SDK do pełnych nagrań dla tej aplikacji. [OpenDeezer](https://github.com/Cycl0o0/OpenDeezer) · [Deezer Developers](https://developers.deezer.com/) |

## Weryfikacja

- Gradle zbudował podpisany APK debug Android 8.0+. Podpis APK został zweryfikowany przez `apksigner`. Android Lint zakończył się z 0 błędów i 12 ostrzeżeniami.
- Siedem testów jednostkowych przeszło. Obejmują równoległe wyszukiwanie, dopasowanie ISRC i wariantów, zmianę dostawcy po przekroczeniu limitu czasu, ponawianie, odświeżenie wygasłego adresu strumienia i próbę po wygaśnięciu blokady.
- W testach sieciowych przeszły Audius i SoundCloud. Obie próby YouTube zatrzymał HTTP 403 zwracany przez proxy na etapie zestawiania połączenia. Testy dostawców uruchamia się zmienną `MULTIMUSIC_LIVE` (instrukcja w README).
- Próba uruchomienia na emulatorze Androida 11 bez KVM napotkała niedostępne usługi systemowe podczas startu. Przebieg odtwarzania na Androidzie, chwilowe odłączenie sieci, wygaszony ekran, fizyczny zestaw Bluetooth i Android Auto pozostają do potwierdzenia w teście urządzenia.

## Zakres

Obsługiwane są publiczne źródła audio udostępnione przez dostawców. Funkcja odzyskania po utracie internetu jest przeznaczona do ponowienia strumienia po powrocie sieci. Pamięć urządzenia przechowuje playlisty i metadane kolejki, a do odtwarzania utworów potrzebne jest połączenie. Zakres katalogu zależy od dostawcy. Szczegóły kolekcji pokazują pierwszą stronę dostępnych utworów.
