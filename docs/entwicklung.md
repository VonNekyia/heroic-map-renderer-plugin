---
title: Entwicklung
description: Bauen und Testen mit Gradle 9.7.1 und Java 25, die API von Simple Voice Chat nur zum Übersetzen, was im Jar steckt, der Renderer im Jar mit Version und SHA-256, die Tests mit einem falschen Renderer, die Proben mit dem echten, auch zum Nachverdichten, die CI und das Release.
code:
  - build.gradle.kts
  - gradle.properties
  - .github/workflows/ci.yml
  - .github/workflows/release.yml
  - .github/workflows/basis.yml
  - .github/pruefe-jar.sh
  - .github/Auspacken.java
  - .github/notizen.sh
  - CHANGELOG.md
  - src/test/java/com/nekyia/heroicmap/LaeufeTest.java
  - src/test/java/com/nekyia/heroicmap/KonfigurationTest.java
  - src/test/java/com/nekyia/heroicmap/FalscherRenderer.java
  - src/test/java/com/nekyia/heroicmap/BannerTest.java
  - src/test/resources/banner-assets/minecraft/blockstates/white_banner.json
  - src/test/java/com/nekyia/heroicmap/WebserverTest.java
  - src/test/java/com/nekyia/heroicmap/BinaerTest.java
  - src/test/java/com/nekyia/heroicmap/EbenenPruefungTest.java
  - src/test/java/com/nekyia/heroicmap/EbenenTest.java
  - src/test/java/com/nekyia/heroicmap/EbenenSchreiberTest.java
  - src/test/java/com/nekyia/heroicmap/EbenenFuerModTest.java
  - src/test/java/com/nekyia/heroicmap/EbenenApiTest.java
  - src/test/java/com/nekyia/heroicmap/KnoepfeTest.java
  - src/test/java/com/nekyia/heroicmap/SpielerOrdnerTest.java
  - api/build.gradle.kts
  - jitpack.yml
  - src/test/java/com/nekyia/heroicmap/MitspielerTest.java
  - src/test/java/com/nekyia/heroicmap/VorlageTest.java
  - src/test/java/com/nekyia/heroicmap/ProxynameTest.java
  - src/test/java/com/nekyia/heroicmap/KarteVonTest.java
  - src/test/java/com/nekyia/heroicmap/KoepfeTest.java
---

# Entwicklung

`./gradlew build` baut das Jar nach `build/libs/` und führt die Tests aus. Dazu baut es das Modul `api/`, die API für
andere Plugins, nach `api/build/libs/`, mit Quellen und Javadoc; JitPack
baut nur dieses Modul, siehe [API](api.md), „Einbinden“.
Gradle 9.7.1 kommt über den Wrapper, Java 25 über die Toolchain, für das
Plugin wie für `api/`; Paper 26.2 verlangt Java 25, und es muss auf dem
Rechner liegen. Gebaut wird gegen die Paper-API `26.2.build.129-stable`
aus `gradle.properties`, nur zum Übersetzen, ohne paperweight-userdev, siehe
[0001](entscheidungen/0001-nur-die-paper-api.md). Ebenso nur zum Übersetzen
die API von Simple Voice Chat 2.6.24, aus seinem Maven-Repository, siehe
[0005](entscheidungen/0005-simple-voice-chat-api.md). Das Jar baut Shadow
in `tasks.shadowJar`, damit bStats und XZ for Java darin unter eigenem
Paket stehen; `jar` ist aus, siehe [0007](entscheidungen/0007-bstats.md)
und [0011](entscheidungen/0011-ein-jar-mit-xz.md).

## Im Jar

- der eigene Code, `plugin.yml` und `config.yml`;
- `LICENSE` und `NOTICE` unter `META-INF/`;
- bStats unter `com/nekyia/heroicmap/bstats/`, seine Lizenz unter
  `META-INF/LICENSE-bstats.txt`, siehe [Statistik](statistik.md), „Im Jar“;
- XZ for Java 1.12 unter `com/nekyia/heroicmap/xz/`, ohne
  `META-INF/versions/`, zum Auspacken der Binärs, siehe
  [0011](entscheidungen/0011-ein-jar-mit-xz.md);
- mit `-Pweb=<ordner>` die gebaute Karte unter `web/`, siehe
  [Webserver](webserver.md), „Die Karte im Jar“;
- mit Netz die Binärs des Renderers für Windows und Linux, mit xz gepackt,
  unter `renderer/`, siehe „Der Renderer im Jar“.

Die Karte ist `web/dist` des Renderers, gebaut so:

```bash
cd heroic-map-renderer/web && npm ci && npm run build
./gradlew build -Pweb=<pfad>/heroic-map-renderer/web/dist
```

Ihre fremden Lizenzen, etwa von Leaflet, stehen in `web/lizenzen.txt`
neben ihr, mit `NOTICE` und `LICENSE` des Renderers. Ohne `-Pweb` enthält
das Jar keine Karte, und der Webserver liefert nur `/tiles/`. Keine Datei
von Mojang und keine Klasse von Simple Voice Chat.

## Der Renderer im Jar

Die Aufgabe `holeRenderer` in [`build.gradle.kts`](../build.gradle.kts)
lädt die Archive eines Releases des Renderers, entschieden in
[0004](entscheidungen/0004-renderer-im-jar.md). Beide Binärs kommen mit
xz gepackt in ein Jar, entschieden in
[0011](entscheidungen/0011-ein-jar-mit-xz.md). Zur Laufzeit packt das
Plugin das seiner Plattform aus, siehe [Konfiguration](konfiguration.md),
„Das Binär“.

| Version | Archiv | SHA-256 |
|---|---|---|
| `0.23.0` | `heroic-map-renderer-windows-x64.zip` | `85ed396491b27b419d4eee25d2da3e34d0de9e5a6d0806a561269e707bf03c1c` |
| `0.23.0` | `heroic-map-renderer-linux-x64.tar.gz` | `266aa780f323a0415e17787658e01511b2f9cb0b416635e3f2638fa350dfdeeb` |

- **Laden:** von
  `https://github.com/VonNekyia/heroic-map-renderer/releases/download/v<version>/`
  nach `build/renderer/archive/<version>/`, mit Java an Bord, ohne Plugin
  für Gradle. Liegt ein Archiv dort schon mit passender SHA-256, lädt der
  Build es nicht neu.
- **Prüfen:** Hat ein geladenes Archiv eine andere SHA-256 als in
  `build.gradle.kts`, oder antwortet GitHub nicht mit 200, scheitert der
  Build. `SHA256SUMS` aus dem Release liest er nicht.
- **Ohne Netz,** auch mit `--offline`, warnt er „Renderer 0.23.0 nicht
  geladen, das Jar bleibt ohne Binärs“ und baut weiter. Der nächste Build
  versucht es wieder.
- **Mit xz:** `holeRenderer` packt jedes Binär mit xz, mit den Parametern
  aus [0011](entscheidungen/0011-ein-jar-mit-xz.md), und legt unter
  `build/renderer/jar/` ab, was ins Jar kommt. `shadowJar` nimmt den
  Ordner auf, in `heroic-map-renderer-plugin-<version>.jar`. Packen muss
  der Build nur nach einer neuen Version des Renderers oder nach `clean`.
- **Im Jar:**

  | Pfad | Inhalt |
  |---|---|
  | `renderer/windows-x64/heroic-map-renderer.exe.xz` | das Binär für Windows, mit xz |
  | `renderer/linux-x64/heroic-map-renderer.xz` | das Binär für Linux, mit xz |
  | `renderer/renderer.properties` | `version` und die SHA-256 beider Binärs, ausgepackt, je unter dem Namen der Plattform |
  | `renderer/LICENSE`, `renderer/NOTICE`, `renderer/THIRD-PARTY-NOTICES`, `renderer/COPYRIGHT-library.html` | die Hinweise, die jeder Weitergabe des Binärs beiliegen, siehe im Renderer [Drittlizenzen](https://github.com/VonNekyia/heroic-map-renderer/blob/master/docs/entwicklung/drittlizenzen.md) |

- **Die Hinweise aus dem tar.gz:** Beide Archive haben dieselben vier
  Dateien, im Zip mit CRLF. Bei v0.2.0 war in `THIRD-PARTY-NOTICES` des
  Zips ein Name doppelt als UTF-8 kodiert; seit v0.2.1 gleichen sich beide
  bis auf die Zeilenenden (zuletzt am 09.10. mit v0.5.0 verglichen: gegen
  v0.4.0 ist nur in `NOTICE` der Absatz zur Schrift der Kartenschrift
  unter OFL neu). `lizenzen.txt`
  im Archiv gehört zur Karte unter `web/` und kommt mit `-Pweb`.
- **Grösse,** am 11.10. mit v0.10.0, aus der CI, Job „Jar“ des
  Release-Workflows als Probe in #76, Version `0.0.0-probe`, mit der Karte
  aus dem Archiv:

  | Eintrag | ausgepackt | mit xz | im Jar |
  |---|---|---|---|
  | `heroic-map-renderer-plugin-0.0.0-probe.jar` | – | – | 7 947 840, bis zur Grenze 2 052 160 |
  | `renderer/windows-x64/heroic-map-renderer.exe.xz` | 12 366 848 | 3 530 040 | 3 531 120 |
  | `renderer/linux-x64/heroic-map-renderer.xz` | 10 887 376 | 3 544 940 | 3 546 025 |
  | XZ for Java, 62 Klassen unter `com/nekyia/heroicmap/xz/` | 146 583 | – | 71 191 |

  Alles in Byte. Im Jar liegen die `.xz` mit Deflate, das sie in
  ungepackten Blöcken ablegt: je rund 1 040 Byte mehr. Zum Vergleich an
  v0.6.0: Mit Deflate allein, wie bis v0.4.0, waren die Binärs im Jar
  4 709 992 und 4 470 025 Byte gross, zur Probe in #53. Python mit liblzma
  und denselben Parametern, wie das Budget des Renderers misst, packte sie
  in 3 403 556 und 3 414 832 Byte, also 1 680 und 2 024 mehr als XZ for
  Java. Die Grössen mit xz und
  im Jar nennt `pruefe-jar.sh`. Die Grenze prüft die CI, siehe „CI“.
- **Zeit:** Das Packen beider Binärs mit xz kostet `holeRenderer` rund
  30 s, nur nach einer neuen Version oder `clean`. Das Auspacken eines
  Binärs dauerte am 10.10. lokal 288 bis 398 ms, mit Java 25.0.1 und den
  Klassen aus dem Jar, also verlagert und ohne `META-INF/versions/`, je
  dreimal gemessen.
- **Neue Version:** `renderer` und beide SHA-256 in `build.gradle.kts`
  ändern, dann die Tabelle hier. Die SHA-256 selbst rechnen:
  `gh release download v<version> --repo VonNekyia/heroic-map-renderer`,
  dann `sha256sum heroic-map-renderer-*` und mit `SHA256SUMS` vergleichen.

## Tests

- **`KonfigurationTest`:** die mitgelieferte `config.yml`, auch ohne
  `renderer.binary`, Pfade, Bäume und ihre Ordner wie im Renderer, alle
  Fehler auf einmal. `webserver.trusted-proxy` nur mit IP-Literalen,
  `webserver.erkennen-url` nur mit `url`, der Ursprung ohne Pfad und klein.
  `karte.name` klein, ein Name mit `/` ist ein Fehler,
  `karte.von-url` und `karte.von-oeffentlich` ohne `karte.von`,
  `-oeffentlich` nur mit `-url`, ohne Baum nur mit `karte.von-url`;
  `karte.von` gilt nicht mehr, ist kein Fehler und gibt eine Zeile im Log.
  `renderer.quality-areas` mit Vorgabe `true`, auch ohne den Schlüssel.
- **`VorlageTest`:** eine alte `config.yml` mit eigenen Werten und
  Kommentaren, auch in `trees`, und unbekannten Schlüsseln: Jede ihrer
  Zeilen bleibt, jeder Schlüssel der Vorlage ist danach da, mit Vorgabe und
  Kommentar, die Unbekannten stehen je mit dem obersten Schlüssel im
  Ergebnis, und ein zweiter Durchgang ändert nichts. Dazu vier Leerzeichen
  Einrückung mit CRLF, ein Abschnitt, der keiner ist, ein Ergebnis, das
  kein gültiges YAML wäre, und dass die Datei nur geschrieben wird, wenn
  etwas fehlte. Jede von 11 Mutationen an `Vorlage` fiel darin (07.10.).
- **`BinaerTest`:** an einem Jar, das der Test mit xz baut: die Wahl nach
  `os.name` und `os.arch`, das Auspacken mit passender SHA-256, kein neues
  Schreiben, solange sie passt, neues, wenn die Datei sich änderte, eine
  falsche SHA-256 und ein kaputtes `.xz`, die kein Binär liegen lassen,
  `renderer.binary`, das überschreibt, und Plattformen ohne Binär, auch
  ein Jar ganz ohne und eins nur mit dem Binär für Windows.
- **`LaeufeTest`, Planen:** die Schalter je Baum, wann ein Lauf `--resume`
  bekommt, wann ein Update einen Baum auslässt, der Kopf von
  `stand-neu.bin`, die Marke `nur-download`, `--compact` nur bei vollen
  Läufen mit `renderer.compact`, das Nachverdichten je Baum mit `map.json`
  und die Packung im Status. Ohne Prozess.
- **`LaeufeTest`, Nachverdichten:** nie neben einem anderen Lauf, in beide
  Richtungen, `cancel` und ein neuer Aufruf danach, der Ausgang
  „verdichtet“, der das Manifest neu lesen lässt, aber nicht als Stand für
  `abdeckt_bis` zählt.
- **`LaeufeTest`, Umpacken:** der Weg je Stufe von Baum und Config mit dem
  Wortlaut der Zeile; ein offenes Umpacken mit gleichem, anderem und
  unlesbarem Ziel; der Aufruf je Baum; was `repack` auslässt, je mit
  seinem Satz: nichts zu tun, nur ein voller Lauf, ein abgebrochener Lauf,
  seit dem Start kein fertiger Lauf, auch nach einem Nachverdichten und
  einem Update mit Fehler; ein Baum, der ohnehin einen vollen Lauf
  braucht, auch wenn danach ein Nachverdichten oder eine Schätzung lief;
  die Antwort des
  Befehls; der Ausgang „umgepackt“, der das Manifest neu lesen lässt, aber
  nicht als Stand zählt.
- **`NexoTest`:** ein eigenes kleines Pack im Format von Nexo, ein Zustand
  des Notenblocks mit Modell und Textur: nur `assets/` ohne Präfix, jede
  Datei mit der Zeit 1980-01-01, derselbe Ordner für denselben Inhalt in
  anderer Reihenfolge und mit anderer Zeit, ein neuer für neuen Inhalt, der
  alte weg; Einträge mit `..`, `\` oder `//` und zu viele Einträge oder
  Bytes brechen ohne Reste ab; `settings.yml` mit und ohne `output_path`,
  `generate_pack: false`, ohne Nexo und ein unlesbares Zip je mit einer
  Zeile im Log; ausgepackt nur bei neuem Zip; ein halb geschriebenes oder
  fehlendes Zip lässt den letzten Ordner, dasselbe kaputte nur einmal
  versucht.
- **`LaeufeTest`, Gebiete:** `--quality-areas` mit der Datei an vollem
  Lauf, Update von Hand und im Takt und am fortgesetzten Update, nicht am
  fortgesetzten vollen Lauf, nie an Boden, Nachverdichten, Umpacken und
  der Schätzung, ohne Datei an keinem; eine neuere Datei weckt den
  ruhenden Baum, auch
  1 s vor dem Beginn des letzten Laufs, eine ältere nicht; es zählt die
  Datei, die der Lauf bekommt; eine ohne lesbare Zeit zählt als neu.
- **`LaeufeTest`, Nexo:** das Pack als letztes `--assets` im Befehl des
  Laufs, ohne Pack der Auftrag, wie er war; ohne Bäume kein Pack und
  eine Zeile im Log; ohne Basis kein Pack, kein Auspacken, und der Renderer
  fragt weiter nach der Zustimmung; „neue Assets: erst /heroicmap render“
  im Status.
  Am 20.10. dazu 16 Mutationen an `Nexo` und `Laeufe`, jede fiel: ohne die
  feste Zeit, ohne die Prüfung des Pfads, ohne eine der beiden Grenzen, der
  Hash mit der Zeit der Einträge, alte Ordner bleiben, immer neu
  auspacken, ohne den letzten Ordner bei kaputtem Zip, der Fehlschlag
  nicht gemerkt, das Pack auch ohne Basis, ohne `generate_pack`, die
  Meldung jedes Mal, das Pack nicht oder zuerst angehängt, der Status ohne
  „neue Assets“, Nexo auch ohne Bäume.
- **`LaeufeTest`, Prozesse:** mit `FalscherRenderer`, einer Testklasse, die
  der Test direkt über `java` startet, ohne Hülle wie `cmd` oder `sh`
  dazwischen. So trifft ein Abbruch den Prozess selbst. Geprüft:
  Ausgabe samt stderr und Umlauten im Log, der Fortschritt nur im Status,
  je Baum Dauer und Ausgang im Status, aber nicht im Log, keine
  Umgebungsvariable für Threads, Fehlercode, Abbruch vor und während eines
  Prozesses, ein Fehler beim Lesen der Ausgabe, Stoppen, ein Lauf zur Zeit,
  ein Binär, das fehlt, und verwaiste Prozesse.
- **`EbenenPruefungTest`:** das Beispiel der Städte aus dem Format, Fehler
  mit Stelle, jede Grenze des Formats und des Plugins, die Namen wie der
  Server sie ausliefert, Bildköpfe von PNG und WebP `VP8L` samt Endung;
  `head` nur mit 64 hex, auch mit `permission`, höchstens 256.
- **`EbenenTest`:** Laden je Datei und je Mod, nur genannte Bilder nach
  ihrer Grösse, die ersten 64 nach Kennung, der alte Stand bei einem
  unlesbaren Ordner, der Deckel fürs Log, `version` mit Dimension und mit
  dem Stand der Sprites, der Aufruf von `--banners` nach neuen Entwürfen.
- **`EbenenSchreiberTest`:** Liste, Ebenen und Bilder für die Webkarte,
  Aufräumen in der Reihenfolge Ebenen vor Bildern, gleiche Bytes nicht neu,
  nie durch eine Junction (Windows) oder einen Symlink, die Sprites unter
  `layers/<modname>/banner/` bleiben. Eine Aktionsebene nur in der Liste,
  mit `player`, mit `permission` gar nicht.
- **`BannerTest`:** `--banners` mit `FalscherRenderer banners`: der Befehl
  öffentlich mit `--tiles` und geheim ohne, nur Ebenen mit Entwürfen,
  geheim nach `permission`, Dateien nur mit `id` und `designs`, `failed`
  als Warnung, genau ein nachgereichter Aufruf, nach einem Lauf nur mit
  neuer `trees.json`, die Meldung und der Stand der Sprites. Dazu einmal mit
  dem echten Renderer und sechs kleinen, selbst gemalten Dateien aus den
  Tests des Renderers unter `src/test/resources/banner-assets/`: beide
  Sprites, `satz.json` und `.stempel` im Satz `oben`. Das Binär kommt aus
  `holeRenderer` für die Plattform des Tests, mit
  `-PrendererTest=<binär>` ein anderes; fehlen beide, fällt der Test aus.
  Version und Hashes des Pins sind Eingaben des Test-Tasks: Nach einem
  neuen Pin laufen die Tests neu, statt als aktuell zu gelten.
- **`EbenenFuerModTest`:** die grösste erlaubte Region als ein Teil, eine
  Region und eine Linie über 1 MiB als Fehler, 1000 Nadeln in Teilen der
  Reihe nach, ebenso Linien und Kartenschrift, alle sechs Arten ohne Tafel,
  Tafeln auf Anfrage mit den Rechten der Ebene, höchstens 20 Anfragen je
  Spieler und Sekunde, ihre Antworten im Budget, der Hauptthread rechnet
  nicht,
  Rechte samt `heroicmap.layers`, die Adresse und ihr späteres Kommen,
  mit `karte.von-oeffentlich` die der anderen Karte,
  höchstens 1 MiB je Sekunde. Dazu Banner geheimer Ebenen auf Anfrage: mit
  `satz` und `png` nur bei aktueller `version` und bekanntem Entwurf, ohne
  bei alter `version`, fremdem Entwurf oder einem Pfad statt eines Namens,
  keine Antwort für öffentliche, fremde oder unlesbare Anfragen, die Rechte
  beim Senden, `secret` im Eintrag der Liste, höchstens 20 je Sekunde
  getrennt von den Tafeln, ein Sprite über 256 KiB ohne `png` und mit
  Zeile im Log.
- **`EbenenApiTest`:** die Kennung aus dem Namen des Plugins, Prüfen beim
  Aufruf, Nadeln und Banner zusammen an der Grenze von 1000 mit Ersetzen
  und Entfernen, alle Arten und Bausteine als gültiges JSON, Banner mit
  geteiltem Bild, Bilder je Besitzer,
  `permission`, Löschen und ein Plugin, das geht, Vorrang vor der Datei;
  `withHead` nur als Hash, 256 verschiedene mit Ersetzen und Entfernen,
  nie bei einem Spieler, ohne Köpfe kein `head`; `withQuality` ändert weder
  JSON noch `version` der Ebene, der Konstruktor von vor 0.23.0 bleibt, nie
  bei einem Spieler.
- **`GebieteTest`:** die Datei der Gebiete Zeichen für Zeichen, mit
  Löchern und sortiert; keine Datei ohne Stufe; nur der Umriss schreibt
  neu; andere Dimension; dieselben Listen ohne Änderung; Wegfallen nach
  600 s und nicht nach 599 s, auch ohne Stufe, nach `clear` und mit der
  Ebene; die Frist beginnt neu; nach einem Neustart bleibt die Datei, bis
  die Ebene da ist, und fällt, wenn sie leer bleibt; ohne das Plugin
  sofort weg; zu gross bleibt die alte; eine kaputte Datei wird ersetzt;
  die Zeile im Status; die Namen der Stufen in der Datei und ihre Ordnung;
  was ein Lauf bekommt: ohne Datei nichts, mit `renderer.quality-areas:
  false` die leere Liste in einer eigenen Datei, geschrieben nur bei
  anderem Inhalt, und die Zeile „aus“ im Status.
- **`AmpelnTest`:** je Ampel jede Farbe mit dem Wortlaut ihrer Zeile;
  die Welt in beiden Ablagen und als Dimension; der Platz bei 5 GB und
  darunter und an einer Datei statt eines Ordners; ein Port, auf dem
  jemand lauscht, ist belegt, ein Name wird nicht aufgelöst; alle Ampeln
  in fester Reihenfolge; die Probe am Port nur, wenn der eigene Server
  geendet ist, nicht wenn er startet oder läuft; welche Welt von Paper
  zur Welt aus der Config gehört, an Wurzel, Dimension und anderer Welt.
  Dazu die Ampel „Neustart“ als letzte Zeile und der Vorschlag eines
  freien Ports, nie des Ports des Spielservers.
- **`SetzerTest`:** an einer Config voller Kommentare, mit vier Leerzeichen
  eingerücktem Abschnitt und Kommentaren hinter den Werten: Webserver und
  Port ändern genau ihre Zeile, der Port in jeder Schreibweise des Werts,
  1024 und 65535 gehen, 1023 und 65536 nicht; „Mod an“ legt einen Baum an
  oder nimmt einen, der taugt, und schaltet den Webserver ein, „aus“ gibt
  die alte Datei Zeichen für Zeichen zurück; ungewohnte Einrückung der
  Liste; Zeilenenden mit Wagenrücklauf; der Webserver geht nicht aus,
  solange der Mod ihn braucht; Fluss, Anker, Verweise und `<<` lehnt er ab
  und nennt die Zeilen für die Hand; die Datei wird nur geschrieben, wenn
  die Konfiguration gültig bleibt; die Vorlage aus dem Jar bleibt nach
  jedem Wunsch gültig für `Konfiguration.aus`.
  Dazu die Zustimmung zu den Texturen, das Aussehen des ersten Baums mit
  und ohne die Zeile `cinematic`, und mehrere Wünsche, die zusammen gelten
  oder gar nicht.
- **`EinrichtungTest`:** die geführte Einrichtung ohne Dialog: welche
  Schritte anstehen; die Wahl beginnt beim Stand der Datei und nie mit der
  Zustimmung; Titel, Eingaben und Knöpfe jeder Seite; was aus den Antworten
  wird; der Port mit jedem Grund und dem Vorschlag; die Wünsche an den
  Setzer, auch „von oben und Mod an“ als eine Karte mit scale 4; die
  Zusammenfassung an der Vorlage aus dem Jar, ohne Änderung und abgelehnt;
  nie zwei Karten im selben Ordner; „Als Nächstes“; der Satz der Schätzung
  in jeder Form, mit Gebieten samt dem Hinweis, dass sie nicht zählen.
  Den Dialog von Paper selbst prüft kein Test, siehe
  [Einrichten](einrichten.md), „Noch nicht an einem Client geprüft“.
- **`LaeufeTest`, Schätzen:** eine Schätzung läuft eingereiht wie ein Lauf,
  gibt die Zeile `estimate` und den Ausgang „geschätzt“, ruft keine Hooks
  und zählt nicht als fertiger Lauf; scheitert sie, kommt nur der Ausgang.
- **`KnoepfeTest`:** Label und Grenzen der Knöpfe, Anhängen, Zustand je
  Spieler und Objekt, vier je Objekt in der Reihenfolge des Anhängens,
  Anhang und Zustand zusammen, Löschen.
- **`SpielerOrdnerTest`:** UUID nur klein mit Bindestrichen, Anmelden mit
  `ich.json`, Abmelden erhöht `zaehler`, ohne Ordner nichts, kaputte und zu
  grosse Zähler. Die Fassung jeder Aktionsebene je Spieler mit seiner
  `version` und nur der Dimension der Wurzel, `knoepfe.json` sortiert und
  ohne Linie, fehlendes Objekt, Ebene mit `permission` und eigenes Objekt
  eines anderen, ohne Änderung kein Schreiben, Aufräumen. Dateien nur für
  Zuschauer, 60 s nach dem letzten `Web:`. `sicht.json`: alte beim Start
  weg, `jetzt` vorn, `ich.json` ohne Anmeldung, Herzschlag nach 5 s, eine
  Änderung gleich, offline und ohne Zuschauen einmal leer. `ips`: das
  HMAC gegen die Testvektoren `ips` in `token.json` des Renderers,
  IPv4-gemappt wie IPv4, sortiert, ohne geteilte IP und ohne `ip-aus`, das
  über einen Neustart gilt.
- **`ProxynameTest`:** „kein Proxy“ erst nach der Frist und nur ohne
  Antwort, einmal, ohne `karte.name` mit der Folge im Mod; `backend` vom
  Proxy oder aus `karte.name`, an `show` neben `karte`, beide derselbe Name; nur sicher hinter einem Proxy, mit der Weiterleitung
  von Velocity oder im BungeeCord-Modus, sonst keine Frage; die Frage
  `GetServer`, wie der Proxy sie liest; eine
  Antwort nur auf die eigene Frage, über denselben Spieler, mit einem Namen,
  der als Ordner taugt, die erste gilt; die Frist, neu fragen höchstens
  dreimal; welcher Name der Karte gilt.
- **`KarteVonTest`:** gegen einen Webserver aus dem JDK: die öffentlichen
  Ebenen mit Bildern, ohne Aktionsebenen, danach nur `304`; nur Ebenen mit
  neuer `version` neu holen; ungültige Kennung, fehlende Datei und
  fehlendes Bild mit Fehler und ohne ETag, kein Pfad mit `..`; ohne den
  Server dort der alte Stand; eine eigene Datei vor der von main; im
  Anlauf nach dem Start Fehler als INFO, danach und wenn sie bleiben als
  WARN; die Zeile mit der Zahl auch, wenn sich die Zahl ändert.
- **`KoepfeTest`:** das Bild aus einem Skin, Gesicht deckend, Hut mit
  Alpha darüber, alter Skin ohne durchsichtigen Hut-Bereich, falsche Masse;
  nur vom Host der Skins und nur `/texture/<hex>`; gegen einen Webserver
  aus dem JDK einmal je Skin, Name gleich SHA-256, keine halbe Datei,
  mtime beim Join, ohne Skin, 404 und zu gross kein Kopf; Aufräumen nach
  Alter und Zahl, nie ein Kopf online, fremde Dateien bleiben; `kopf` in
  `sicht.json`. Köpfe in Ebenen: jede Textur einmal in der Schlange,
  gemeldet erst mit Datei, derselbe Skin wie ein Spieler ohne Abruf, neu
  geholt, wenn die Datei fehlt; nach `404` erst nach 1 h wieder, nach `429`
  60 s Ruhe; eine Nadel bekommt `head` und eine neue `version`, sobald der
  Kopf liegt; was eine Ebene nennt, bleibt beim Aufräumen.
- **`TokenTest`:** stellt jedes gültige Token aus den Testvektoren des
  Renderers Zeichen für Zeichen gleich aus, ebenso jede Anmeldung
  (Fassung 2), lehnt ab, was kein gültiges ergäbe.
- **`SatzTest`:** ein Manifest von Hand im Format aus #154: Summen je
  Massstab, Prüfsumme, kaputte Zeilen. Dazu der Testvektor des Renderers,
  `src/test/resources/manifest.json`, eine Kopie von
  `renderer/tests/fixtures/manifest.json`: dieselben Summen je Stufe.
- **`WebserverTest`:** die Schalter mit und ohne Karte, HTTPS und
  Geheimnis, `--player-dir` nur mit Geheimnis, die Karte aus einem Jar,
  das der Test baut, die Pause bis zum Deckel; `--trusted-proxy`,
  `--recognize-origin` und `--recognize-url` nur mit Ordner je Spieler.
  Die Zeilen `Aktion:` und `Web:` gehen an ihren Empfänger, nicht ins Log. Mit `FalscherRenderer` als Server:
  er läuft, bis stdin schliesst, und endet dann von selbst; bereit ist er
  nur zwischen Startzeile und Ende, und eine spätere Zeile `Server:` ändert
  die Adresse im Status nicht; ein Server,
  der stirbt, startet mit wachsender Pause neu, nach einem langen Lauf
  wieder mit der ersten; ein Binär, das fehlt, steht im Status, und
  `stoppe` weckt die Pause.
- **`MitspielerTest`:** wer wen hört: dieselbe Gruppe über Welten,
  Sprechweite im Raum mit Grenze, andere Welt, normale, offene und
  isolierte Gruppe, ohne Verbindung, Ton oder Recht. Wer wen sieht: ohne
  `heroicmap.show`, `hidden` auf einer Seite und zurück, ein Spieler ohne
  Mod, Vergessen beim Verlassen; ein Zuschauer sieht alle über Welt und
  Sprechweite hinaus, auch `hidden` und andere Zuschauer, aber nicht mit
  eigener Wahl `hidden` oder ohne Permission; wer kein Zuschauer ist, sieht
  keinen, auch in derselben Gruppe; der Wechsel des Modus von Takt zu Takt. Die Antwort auf `show` Zeichen für Zeichen
  mit und ohne Grund, unlesbare und zu grosse `show`. Der Takt: nur Spieler
  mit offenem Kanal, die Nachricht Zeichen für Zeichen, die leere Liste
  einmal beim Ende der Sicht. Der Start ohne Simple Voice Chat. Die Tests
  laufen ohne die API; so prüft der Test auch, dass `HeroicMapPlugin` ohne
  sie lädt und nur `Sprachchat` sie braucht.
  Für die Webkarte: die Sicht der Betrachter auch ohne Kanal, `sicht.json`
  auf Blöcke abgerundet, nur die Dimension der Wurzel, höchstens 256.
- **`DownloadTest`:** Angebot, unlesbare Anfragen, „Webserver aus“, Token mit
  Stufe, Deckel und Ablauf, Fortsetzen, Wechsel des Massstabs, alle drei
  Grenzen samt `wieder`, der tägliche Abgleich um die Uhrzeit herum, das
  Geheimnis, die Nachricht `web` und ihre Antworten. Ohne Bukkit; den
  Webserver gibt der Test als Adresse vor.
- **Mutationen,** am 05.10.: Jede der 58 Änderungen am Code liess einen
  Test fallen, etwa ohne Begrenzung der Threads, ohne `destroy`, ohne
  `--resume`, ohne den Vergleich der ausführbaren Datei, ohne das Ende des
  Prozesses nach einem Lesefehler, ohne leise Updates, mit einer Dauer von
  null im Status, mit falschem Deckel, ohne eine der drei Grenzen, mit
  vertauschten Feldern im Token oder ohne die Uhrzeit des täglichen
  Abgleichs. Das Skript prüft die Sperrdatei vor jeder Mutation.
  Am 07.10. dazu 15 an `Mitspieler`, jede fiel in `MitspielerTest`: ohne
  den Vorrang der Gruppe, eine normale Gruppe wie eine offene, eine
  isolierte, die draussen hört, ohne Welt, ohne y, `<` statt `<=` an der
  Sprechweite, ohne Sprechen oder Hören, ohne Kanal, die leere Liste immer
  oder nie, ohne Vergessen geschlossener Kanäle, mit sich selbst in der
  Liste, `starte` ohne Prüfung auf Simple Voice Chat oder auf den Schlüssel
  von damals. Später am 07.10. 15 an der Wahl `show`, jede fiel ebenso:
  ohne Permission oder mit `hidden` gezeigt, Empfänger oder Genannte ohne
  Prüfung, `hidden` oder `simplevoicechat` nicht gemerkt, `vergiss` ohne
  Wirkung, `erlaubt` ohne Permission, Grund vertauscht, ein falscher Wert,
  `v` oder Grösse ungeprüft, die Brücke immer da, `starte` ohne Prüfung,
  `istShow` für jede Nachricht.
  Dazu 6 an `Mitspieler.sieht` für Zuschauer, jede fiel ebenso: Zuschauer
  wie alle, für alle sichtbar, nur mit der Wahl der anderen, ohne andere
  Zuschauer, ohne eigene Wahl, mit sich selbst.

## Probe mit dem echten Renderer

Einmal von Hand am 05.10., nicht in der CI. Gefahren wurde `Laeufe` ohne
Server mit dem echten Renderer an der Testwelt: voller Lauf, Abbruch,
`render` mit `--resume`, dann ein Update. Das Ergebnis steht in der PR.

Am 06.10. dieselbe Probe mit dem Binär aus dem Jar: unter Windows, ohne
`renderer.binary`, mit `full-run-threads: 0`, an der Testwelt, Baum
`top-north` mit scale 4.

| Schritt | Ergebnis |
|---|---|
| `Binaer.waehle` | packt v0.2.0 aus dem gebauten Jar nach `bin/0.2.0/` aus, in 130 ms; ein zweiter Aufruf prüft nur, in 19 ms |
| voller Lauf | startet das ausgepackte Binär |
| Abbruch | beim Zeichnen, 21 s nach dem Start; `stand-neu.bin` bleibt, `angefangen` gibt `VOLL`, ein Update plant nichts |
| `render` | setzt mit `--resume` fort: 16 127 Kacheln, fertig nach 109 s; danach `stand.bin` ohne `stand-neu.bin` |
| Update | nichts zu zeichnen, 0,7 s |

`--resume` übersprang keine Kachel. Der Renderer zeichnet die Kacheln der
letzten zwei Minuten neu, und der Abbruch kam wenige Sekunden nach den
ersten, siehe
[Pyramide und Fortsetzen](https://github.com/VonNekyia/heroic-map-renderer/blob/master/docs/benutzung/pyramide-und-resume.md)
in der Doku des Renderers. Unter Linux ist das Auspacken nur in der CI
geprüft.

Am 09.10. das kompakte Packen (#31), ebenso ohne Server, mit dem Binär
v0.3.0 aus dem Jar, an der Testwelt, Baum `top-north` mit scale 4, unter
Windows mit `full-run-threads: 0`, also 24 Threads:

| Schritt | Ergebnis |
|---|---|
| voller Lauf, schnell | 98 s, 22 037 Kacheln, 1 058 125 162 Byte; Status `Packung: top-north-s schnell` |
| `compact` | `--compact-tree <baum> --threads 24 --low-priority`; ein Update daneben antwortet „Es läuft schon: Nachverdichten“ |
| Abbruch | nach der Basis, `Zoom  8:     16127 neu` steht im Status; Ausgang „abgebrochen“, `map.json` schon `kompakt` |
| `compact` noch einmal | 5 766 neu, 16 271 schon kompakt, 28 s; Ausgang „verdichtet“ |
| voller Lauf mit `renderer.compact: true` | in einem zweiten Ordner, 119 s, mit `--compact` |
| Vergleich | 22 037 Kacheln in beiden, jede Byte für Byte gleich; je 753 894 310 Byte, 71 % des schnellen Baums |
| `compact` ein drittes Mal | 0 neu, 22 037 schon kompakt, 3,8 s; keine Kachel ändert sich |

## Rauchtest am Paper-Server

Einmal von Hand am 05.10., nicht in der CI. Aufbau wie in
[Live-Render, Weg A](messungen/2026-10-05-live-render-weg-a.md): Paper 26.2
Build 129, eine Kopie der Testwelt, das Jar des Plugins unter `plugins/`,
`update-minutes: 1`.

- **Laden:** Das Plugin lädt mit `api-version: '26.2'` und seiner
  Konfiguration. `status` meldet „Kein Lauf“.
- **Zeitplan:** 60 s nach dem Laden startet ein Update.
  - Es zeichnet eine Änderung aus `/fill`, die `save-all` auf die Platte
    gebracht hat.
  - `status` zeigt dabei Faden, PID und den Fortschritt, damals noch als
    Text `n/N Kacheln`.
  - Die Ausgabe des Updates steht am Ende im Log.
- **Ein Lauf zur Zeit:** `update` während des Updates antwortet „Es läuft
  schon“.
- **Abbruch:** `render` startet genau einen Renderer, `cancel` beendet ihn.
- **Stoppen:** Mit laufendem Renderer stoppt der Server in 0,7 s.
  `onDisable` bricht den Lauf ab, danach läuft kein Renderer mehr.
- **Nicht geprüft:** die Warnung bei ausgeschaltetem Autosave. Beim Start
  ist er an; ausschalten müsste ihn ein anderes Plugin vor diesem.

## CI

[`.github/workflows/ci.yml`](../.github/workflows/ci.yml):

- **Gradle** unter Ubuntu und Windows, denn `Process.destroy` wirkt dort
  verschieden.
- **Testvektoren:** `src/test/resources/token.json` und
  `src/test/resources/manifest.json` sind Kopien aus
  `renderer/tests/fixtures/` des Renderers. Der Job „Doku“ vergleicht sie
  mit `master` und fällt, wenn eine abweicht.
- **Jar mit Karte:** baut die Karte aus `web/` des Renderers, Stand
  `master`, packt sie mit `-Pweb` ins Jar und prüft, dass `web/index.html`,
  `web/lizenzen.txt` und die Vorlagen `web/seite.html` und
  `web/robots.vorlage.txt` darin stehen, ebenso alles unter `renderer/`.
  Jedes Binär packt sie mit dem Decoder aus dem Jar aus, wie das Plugin,
  mit [`.github/Auspacken.java`](../.github/Auspacken.java), und
  vergleicht seine SHA-256 mit `renderer.properties`, siehe „Der Renderer
  im Jar“. Keine Klasse unter
  `de/maxhenkel/` darf darin liegen, siehe
  [0005](entscheidungen/0005-simple-voice-chat-api.md). bStats muss
  umbenannt und mit Lizenz darin stehen, siehe [Statistik](statistik.md),
  „Im Jar“, XZ for Java umbenannt, und die API für andere Plugins, siehe
  [API](api.md). Das Jar muss unter 10 000 000 Byte bleiben; mehr
  nimmt Hangar je Datei nicht. Alles prüft [`.github/pruefe-jar.sh`](../.github/pruefe-jar.sh),
  auch beim Release.
- **Doku:** Das Prüfskript des Renderers prüft Verweise, Links,
  Frontmatter und `docs/index.md`. Die CI lädt es vom Branch `master`, wie
  in [`AGENTS.md`](../AGENTS.md) beschrieben, und nimmt
  `src/test/resources/*.json` aus: Die Kopien der Testvektoren sind
  wörtlich und zeigen auf `docs/plugin.md` des Renderers.
- **Basis aktuell:** [`basis.yml`](../.github/workflows/basis.yml) lässt
  jede PR fallen, deren Basis nicht `main` ist oder der Commits von `main`
  fehlen. Eine gestapelte PR bleibt darum Entwurf, bis ihr Vorgänger
  gemergt ist; dann kommt sie auf `main` und bekommt `main`. Den Merge
  sperrt der Check erst, wenn er in den Regeln des Branches `main` Pflicht
  ist; das stellt der User ein. Wunsch des Users vom 10.10.

## Release

[`.github/workflows/release.yml`](../.github/workflows/release.yml) baut
auf einem Tag `v<version>` das Jar und legt einen Entwurf
eines Releases auf GitHub an. Den Tag und das Veröffentlichen übernimmt
der Maintainer, Hangar danach ein eigener Workflow.

- **Version** aus dem Tag ohne `v`, an Gradle mit `-Pversion`: im Namen
  `heroic-map-renderer-plugin-<version>.jar` und in `plugin.yml`. Ohne
  `-Pversion` bleibt `0.1.0-SNAPSHOT`. Ein Tag, der keine Version wie
  `v1.2.3` ist, lässt den Lauf fallen.
- **Renderer und Karte aus demselben Release:** `holeRenderer` lädt und
  prüft die Archive wie in „Der Renderer im Jar“. Die Karte ist `web/` aus
  dem Archiv für Linux, nicht `master` wie im Job „Jar mit Karte“. Eine
  neue Version des Renderers in `build.gradle.kts` bringt so beide.
- **Prüfen:** `./gradlew build` mit den Tests, dann
  `.github/pruefe-jar.sh` wie in der CI; `plugin.yml` im Jar muss die
  Version nennen.
- **Notizen:** englisch, aus [`.github/notizen.sh`](../.github/notizen.sh):
  die Stichpunkte aus dem Abschnitt `## <version>` in
  [`CHANGELOG.md`](../CHANGELOG.md), die Plattformen des Jars, die
  [Konfiguration](konfiguration.md) am Tag, alle Releases und aus `NOTICE`
  Herausgeber, Kontakt und den Hinweis zu Mojang. Hangar bekommt dieselben
  Notizen. Vor dem
  Tag kommt der Abschnitt in `CHANGELOG.md`; fehlt er, fällt der Lauf vor
  dem Bauen.
- **API für JitPack:** `:api:publishApiPublicationToReleaseRepository`
  legt Jar, `.pom`, `.module`, Quellen und Javadoc der API mit der Version
  aus dem Tag nach `api/build/release/`. Sie kommen mit ins Release; JitPack
  lädt sie dort, siehe [API](api.md), „Einbinden“.
- **Entwurf:** das Jar, die fünf Dateien der API, `SHA256SUMS` über alle
  und die Notizen. Mit mehr oder weniger als einem Jar des Plugins oder
  fünf Dateien der API fällt der Lauf. Nur dieser Job darf schreiben.
- **Hangar:** Wird der Entwurf veröffentlicht, lädt
  [`hangar.yml`](../.github/workflows/hangar.yml) das Jar als Version
  `<version>` auf Hangar, siehe [Hangar](hangar.md).
- **In einer PR,** die den Workflow, eins der beiden Skripte,
  `CHANGELOG.md` oder `build.gradle.kts` ändert, läuft alles ausser dem
  Entwurf, mit der Version `0.0.0-probe` und den Notizen zum neuesten
  Abschnitt in `CHANGELOG.md`.
