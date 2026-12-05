---
title: Läufe
description: Wie das Plugin den Renderer als Kindprozess startet, mit Befehlen, dem Zeitplan der Updates und dem Leerlauf, in dem der Takt ruhende Bäume auslässt, einem Lauf zur Zeit und einem Thread. Dazu die Ausgabe im Log, Abbruch und Stoppen des Servers, das Fortsetzen nach einem Abbruch, kompakt packen und Nachverdichten mit /heroicmap compact, das Umpacken auf eine andere Stufe mit /heroicmap repack, der Boden ohne Laub mit einem --heights je Baum, die Sprites der Banner mit --banners und verwaiste Prozesse.
code:
  - src/main/java/com/nekyia/heroicmap/Laeufe.java
  - src/main/java/com/nekyia/heroicmap/Banner.java
  - src/test/java/com/nekyia/heroicmap/BannerTest.java
  - src/main/java/com/nekyia/heroicmap/HeroicMapPlugin.java
  - src/main/resources/plugin.yml
---

# Läufe

Ein Lauf startet den Renderer je Baum einmal als Kindprozess, die Bäume
nacheinander, über `ProcessBuilder`. Es läuft höchstens ein Lauf zur Zeit.
Den Anstoss gibt ein Befehl oder der Zeitplan der Updates. Die Ausgabe des
Renderers steht im Log des Servers, sein Fortschritt nur im Status. Der Code steht in `Laeufe` in
[`Laeufe.java`](../src/main/java/com/nekyia/heroicmap/Laeufe.java), die
Befehle und der Zeitplan in `HeroicMapPlugin`. Der Renderer als Kindprozess
ist die Entscheidung des Maintainers in heroic-map-renderer#153.

## Befehle

`/heroicmap`, mit dem Recht `heroicmap.admin`, das Operatoren haben:

| Befehl | Wirkung |
|---|---|
| `render [ordner]` | voller Lauf über alle Bäume, mit dem Ordner eines Baums nur über ihn, etwa `render top-north-s-flat`; Tab ergänzt die Ordner aus `config.yml`; setzt einen abgebrochenen fort |
| `update` | Update über alle Bäume, `--update` |
| `compact` | Nachverdichten über alle Bäume mit `maximal` nach `maximal_compact`, `--compact-tree`, siehe „Kompakt“ |
| `repack [ordner]` | bringt jeden Baum, der anders packt, als `config.yml` will, ohne die Welt auf deren Stufe, `--repack`; mit dem Ordner nur diesen Baum; Tab ergänzt die Ordner; setzt ein abgebrochenes Umpacken fort, siehe „Umpacken“ |
| `status` | was läuft, seit wann, mit PID und letzter Zeile; dazu je Baum Dauer und Ausgang des letzten Aufrufs, siehe „Status“ |
| `setup` | die geführte Einrichtung als Dialog im Spiel, nur für Spieler, siehe [Einrichten](einrichten.md) |
| `check` | die Ampeln: je Punkt, an dem die Karte hängen kann, eine Zeile mit Farbe und Grund, auch ohne Renderer, siehe [Ampeln](ampeln.md) |
| `set …` | schreibt Webkarte, Port oder die Karte für den Mod in `config.yml`, gilt nach dem Neustart, siehe [Einstellen](einstellen.md) |
| `cancel` | bricht den Lauf ab |
| `layers` | lädt die Ebenen neu, auch ohne Renderer, siehe [Ebenen](ebenen.md) |

Vor einem vollen Lauf warnt das Plugin noch nicht. Die Schätzung und die
Bestätigung kommen mit heroic-map-renderer#149.

## Zeitplan

Alle `update-minutes` startet ein Update, Vorgabe alle 2 min. Läuft schon
ein Lauf, fällt der Takt aus. Mit dem Autosave von Paper auf 60 s zeigt
die Webkarte eine Änderung an Chunks, die mit dem Server laden, im Median
nach 71,9 s, gemessen höchstens nach 131,7 s, gerechnet höchstens nach rund
152 s. Allgemein steht eine bleibende Änderung nach höchstens Autosave plus
Takt auf der Karte, rund 3 min.
Entschieden in
[0003](entscheidungen/0003-live-render-ueber-autosave-und-zeitplan.md),
gemessen in [Takt neben dem Autosave](messungen/2026-11-05-takt-neben-dem-autosave.md).

- **In Ticks:** Der Takt läuft asynchron über den Scheduler von Bukkit,
  alle `update-minutes` · 1200 Ticks. Der erste kommt frühestens nach
  `update-minutes`, dann auf einem Tick ≡ 600 mod 1200
  (`Laeufe.ersterTakt`).
- **Warum versetzt:**
  - Paper 26.2 speichert jeden Chunk ein Intervall nach dem Tick, in dem
    er voll geladen war, und danach je Intervall wieder
    (`ChunkHolderManager.autoSave`).
  - Chunks, die mit dem Server laden, etwa der Spawn oder per `forceload`,
    speichern so bei Tick k · Intervall.
  - Ist das Intervall eine ganze Zahl Minuten, etwa 1200 oder 6000, liegt
    jedes Update eine halbe Minute neben diesen Saves.
  - Bis 0.21.1 startete der Takt bei einem Vielfachen des Autosaves genau
    dann, wenn Paper diese Chunks speicherte. Was Paper während eines
    Laufs schreibt, zeichnet erst das nächste Update; kurze Zustände
    fehlten so auf der Karte, siehe
    [Takt gegen Autosave](messungen/2026-10-26-takt-gegen-autosave.md).
  - Auch mit dem Versatz sieht ein Update nur, was beim letzten Save davor
    auf der Platte stand. Ein Zustand, der kürzer als das grössere von Takt
    und Autosave hält, kann darum weiter fehlen, gerechnet, nicht gemessen.
- **Warum Bukkit:** Ohne Spieler pausiert der Server nach
  `pause-when-empty-seconds`. Das Autosave und der Scheduler von Bukkit
  zählen dann weiter, der `GlobalRegionScheduler` nicht. Der Takt läuft so
  auch in der Pause und bleibt neben den Saves. Unter Lag werden beide
  gleich langsamer.
- **Grenzen:**
  - Eine Welt, die erst nach dem Start lädt, etwa über ein Plugin für
    Welten, zählt ab ihrem Laden. Ihre Chunks vom Start können wieder mit
    dem Takt zusammenfallen.
  - `/tick freeze` hält den Zähler des Autosaves an, den Takt nicht.
    Danach liegen beide beliebig zueinander.
  - Chunks, die Spieler laden, speichern zu verteilten Zeiten. Davon trifft
    ein Update rund Laufzeit ÷ Intervall, gerechnet, nicht gemessen.
  - Ein Lauf über 30 s reicht bis an die nächsten Saves.

- **Autosave von Paper auf 60 s:** Der Renderer liest nur, was auf der
  Platte steht. Empfohlen in `config/paper-world-defaults.yml`:

  ```yaml
  chunks:
    auto-save-interval: 1200
  ```

  - Vorgabe sind 6000 Ticks, also 5 min, aus `ticks-per.autosave` in
    `bukkit.yml`.
  - Je Tick speichert der Autosave höchstens
    `max-auto-save-chunks-per-tick` Chunks, Vorgabe 24. Sind mehr Chunks
    geladen, als in einem Intervall durchgehen, hängt er hinterher.
- **Autosave aus:** Ist er für die Welt aus, warnt das Plugin beim Start.
  Dann kommen Änderungen erst beim Entladen oder Stoppen auf die Platte.

- **Warum ein Zeitplan:** Ein Ereignis „Chunk gespeichert“ gibt es in Paper
  nicht, und `WorldSaveEvent` kommt, bevor die Chunks auf der Platte liegen
  (heroic-map-renderer#153). `--update` findet die Änderungen selbst, siehe
  [Updates](https://github.com/VonNekyia/heroic-map-renderer/blob/master/docs/benutzung/updates.md).
- **Leise:** Ein Update, das nichts zu zeichnen hat, schreibt nichts ins
  Log, nur in den Status. Das Plugin erkennt es an der Zeile
  `Update:     nichts zu zeichnen` des Renderers.
  - Zeichnet es etwas oder scheitert es, steht seine ganze Ausgabe im Log,
    am Ende des Updates.
  - Volle Läufe schreiben ihre Ausgabe wie bisher sofort.
- **Leerlauf:** Der Takt lässt einen Baum aus, der ruht
  (`Laeufe.starteImTakt`, `Laeufe.ruht`). Ruhen alle, startet er keinen
  Renderer, und der Status sagt „Update übersprungen um hh:mm:ss: keine
  Region neu“. Ein Baum ruht, wenn alles zugleich gilt:
  - Seit dem Start des Plugins hatte er einen fertigen Lauf ohne
    `--resume`. Gemerkt wird dessen **Beginn**, nur im Speicher. Der
    Renderer liest die Stempel der Regionen am Anfang des Laufs; was der
    Server danach schreibt, kennt sein Stand nicht.
  - Keine Datei in den Regionen der Welt aus `world` und keine unter
    `datapacks/` an der Wurzel der Welt hat eine Zeit ab diesem Beginn
    weniger 2 s. 2 s, weil FAT die Zeit nur so genau speichert.
    `level.dat` zählt nicht, Paper schreibt sie bei jedem Autosave.
  - **Die Zeit je Datei** fragt das Plugin bei der Datei selbst ab, nicht
    aus der Liste des Ordners. Unter Windows bleibt dort die Zeit einer
    offenen Datei stehen, bis sie geschlossen wird, und Paper hält
    Regionen offen. Bis 0.21.0 setzten Updates deshalb unter Windows aus,
    solange eine Region offen blieb. Unter Linux war es nie so. Gefunden
    am 26.10. bei der Messung zu #171, `LaeufeTest`,
    `takt_sieht_eine_offen_gehaltene_region`.
  - **Die Regionen:** Ist `world` die Wurzel, zählt die Oberwelt in beiden
    Ablagen, `region/` vor 26.1 und `dimensions/minecraft/overworld/region/`
    ab 26.1. Ist `world` eine Dimension, `dimensions/<ns>/<name>`, zählt ihr
    `region/`. Gibt es keinen dieser Ordner, ruht der Baum nie.
  - Die Datei der Gebiete, die sein nächster Lauf bekäme, hat keine Zeit
    ab diesem Beginn weniger 2 s. So setzt ein Update andere Gebiete um,
    auch wenn niemand baut, siehe [Qualität je Gebiet](qualitaet.md), „Was
    ein Lauf bekommt“. Ohne Datei zählt das nicht.
  - Neben `stand.bin` liegt nichts, was ein abgebrochener Lauf liegen
    lässt: `gebiet-offen.bin`, `stand-neu.bin`, `stand-neu-liegen.bin`. Mit
    `download: true` gibt es dazu ein `manifest` und keine Marke
    `manifest-offen-…`. Mit `relief` gilt das auch in `relief/` und
    `relief/rest/`: Ein Update ohne Änderung schreibt ein fehlendes Manifest
    der Schicht ohne Marke des Baums, siehe [Download](download.md),
    „Relief“.

  Nach einem Neustart läuft der erste Takt also immer, und damit auch, was
  der Renderer einmal ohne Änderung der Welt tut, etwa den Stand in einer
  neuen Fassung schreiben. `/heroicmap update` und `/heroicmap render`
  laufen immer.
- **Was der Takt nicht bemerkt:**
  - Ein Werkzeug, das Regionsdateien schreibt und ihre alte Zeit
    zurücksetzt, etwa beim Zurücklegen einer Sicherung mit `cp -p` oder
    `rsync -t`. Das zeichnet erst der erste Takt nach einem Neustart oder
    `/heroicmap update`. Was der Renderer selbst nicht bemerkt, steht in
    [Updates, „Was ein Update nicht bemerkt“](https://github.com/VonNekyia/heroic-map-renderer/blob/master/docs/benutzung/updates.md#was-ein-update-nicht-bemerkt).
  - Andere Assets oder ein neues Pack von Nexo ohne Änderung an der Welt:
    „neue Assets: erst /heroicmap render“ kommt erst mit dem nächsten
    Update, das läuft.
  - Eine Welt auf einem Netzlaufwerk, dessen Uhr mehr als 2 s von der des
    Servers abweicht.
- **Ohne vollen Lauf:** Ein Update braucht `stand.bin` aus einem vollen
  Lauf. Fehlt er, lässt das Plugin den Baum aus und schreibt einmal je Start
  ins Log: „noch kein voller Lauf, erst /heroicmap render“.

## Der Kindprozess

- **Aufruf:** die Schalter aus der [Konfiguration](konfiguration.md). Vor
  jedem Baum steht der ganze Aufruf im Log.
- **Manifest:** Ein Baum mit `download: true` bekommt bei jedem Lauf
  `--manifest`, voll wie Update. Ein Lauf ohne den Schalter entfernte das
  Manifest, siehe [Download](download.md), „Manifest“.
- **Gebiete:** Volle Läufe und Updates bekommen `--quality-areas` mit der
  Datei der Gebiete, wenn es sie gibt, ein fortgesetzter voller Lauf
  nicht. Siehe [Qualität je Gebiet](qualitaet.md), „Was ein Lauf bekommt“.
- **Hinter dem Server:** immer `--low-priority` (heroic-map-renderer#148);
  `--threads` bei Updates mit `renderer.threads`, Vorgabe 1, bei vollen
  Läufen und beim Nachverdichten mit `renderer.full-run-threads`, Vorgabe
  0, also alle Kerne, die die JVM sieht (`Runtime.availableProcessors`).
  Ein voller Lauf und das Nachverdichten kommen selten, sperren die Updates
  und sollen schnell fertig sein; die Updates alle 2 min laufen dauernd
  neben dem Spiel (`Laeufe.threads`). Was der Renderer mit der Priorität setzt, steht
  in seiner Zeile `Priorität:` im Log.
  - **Threads:** Alle Phasen des Renderers laufen über einen Pool mit so
    vielen Threads, auch Vorlauf und Pyramide.
  - **Priorität:** unter Windows die Klasse IDLE, unter Linux SCHED_IDLE,
    sonst nice 19, und die I/O-Klasse idle. Gesetzt wird sie vor dem ersten
    Thread. Einzelheiten und warum der Hintergrundmodus unter Windows
    wegfiel, stehen in der Doku des Renderers.
  - **Gemessen:** Auf einem Kern mit zwei Hyperthreads kostet der Renderer
    mit einem Thread den Server rund 1,4 ms je Tick; die Priorität ändert
    daran nichts Messbares, siehe die Messung „Tickzeit neben dem
    Renderer“ des Renderers vom 06.10.
  - **Affinität:** Der Renderer erbt die Bindung an Kerne vom Server, wenn
    der Betreiber den Server bindet.
- **Ausgabe:** stdout und stderr zusammen, Zeile für Zeile als UTF-8 ins
  Log, bis auf den Fortschritt und leise Updates, siehe „Zeitplan“.
- **Fortschritt:** Das Plugin gibt `--progress json`. Jede Zeile, die mit
  `{` beginnt und ein JSON-Objekt mit `phase` ist, geht nur in den Status,
  siehe „Status“. Den Vertrag hält der Renderer in
  [`docs/plugin.md`, „Fortschritt als JSON“](https://github.com/VonNekyia/heroic-map-renderer/blob/master/docs/plugin.md#fortschritt-als-json).
  - Im Vorlauf je Prozent der Regionen, sonst alle 200 Kacheln. Bei der
    grossen Welt wären das als Text rund 12 500 Zeilen je vollem Lauf.
  - Was nicht so aussieht, steht als Text im Log.
- **Start scheitert:** Startet der Prozess nicht, steht „Fehler, nicht
  gestartet:“ mit dem Grund im Log und im Status.
  - **musl:** Das Linux-Binär braucht glibc (heroic-map-renderer#150),
    auch das aus dem Jar. Unter musl, etwa in einem Image mit Alpine, fehlt
    ihm der Lader, und Java 25 meldet nur
    `Exec failed, error: 2 (No such file or directory)`.
    Meldet sie Fehler 2 für ein vorhandenes Binär und gibt es
    `/lib/ld-musl-x86_64.so.1`, nennt das Plugin den Grund: Nötig ist ein
    Image ohne Alpine. Jeder andere Fehler, etwa 13 ohne Ausführrecht,
    bleibt, wie die JVM ihn meldet.
  - **Form der Meldung:** unter Linux `error: 2 (` seit Java 25, bis
    Java 24 und unter Windows `error=2,`. Das Plugin erkennt beide. Belegt
    in `ProcessImpl_md.c` des OpenJDK, `IOE_FORMAT`, an den Tags `jdk-24+36`
    und `jdk-25+36`.
  - Geprüft wird erst, wenn der Start scheitert. Ein System kann musl
    neben glibc haben, dann läuft der Renderer.
- **Fehler beim Lesen:** Bricht das Lesen der Ausgabe ohne Abbruch ab,
  beendet das Plugin den Prozess wie bei `cancel` und wartet auf ihn. Ein
  Prozess, dessen Ausgabe niemand liest, bliebe sonst stehen, sobald die
  Leitung voll ist. Im Status steht „Fehler, Ausgabe nicht gelesen,
  beendet“.
- **Ende:** Code 0 heisst „Kacheln gezeichnet“ oder bei einem leisen Update
  „nichts zu zeichnen“. Jeder andere Code steht als „Fehler, Code N“ im Log
  und im Status, im Status mit der Zeile `Error: …` des Renderers dahinter,
  etwa dem Text der Zustimmung zum Client-Jar, siehe
  [Konfiguration](konfiguration.md), „Client-Jar“. Der nächste Baum läuft
  trotzdem.
- **Neuer Renderer:** Ein Update auf einem Stand, den ein Renderer schrieb,
  der anders zeichnet, bricht ab. Seit Renderer 0.6.0 geschieht das nur
  noch nach einem Release, das anders zeichnet, nicht nach jedem neuen
  Build; ein Stand von 0.4.0 oder 0.5.0 gilt weiter, siehe
  [0098](https://github.com/VonNekyia/heroic-map-renderer/blob/master/docs/entscheidungen/0098-der-zeichenstand-statt-des-builds.md)
  des Renderers. Dann steht im Status beim Baum statt des Texts „neuer
  Renderer: erst /heroicmap render <ordner>“, bei mehreren Bäumen bei
  jedem seiner. Der volle Lauf über diesen Baum zeichnet ihn neu, danach
  gehen Updates wieder; die übrigen Bäume bleiben, wie sie sind. Ändert ein
  Release nur das Relief, etwa 0.20.0, trifft das nur Bäume mit `relief`. Erkannt am Wortlaut „stammt von einem anderen Build des
  Renderers“ aus `stand_fuer_update` in `cli.rs` des Renderers, seit 0.6.0
  mit „, der anders zeichnet“ dahinter; der ganze Text steht weiter im Log.
- **Neue Assets:** Ebenso bricht ein Update ab, wenn sich `renderer.assets`,
  `renderer.data` oder das Pack von Nexo geändert hat. Dann steht im Status
  „neue Assets: erst /heroicmap render <ordner>“. Erkannt am Wortlaut
  „stammt von anderen Assets oder Daten“ aus demselben `stand_fuer_update`;
  siehe [Konfiguration](konfiguration.md), „Nexo“.
- **Relief geändert:** Hat ein Baum ein anderes `relief` als bei seinem
  letzten vollen Lauf, auch zurück auf `none`, bricht ein Update ebenso ab.
  Dann steht im Status „Relief geändert: erst /heroicmap render <ordner>“.
  Der volle Lauf zeichnet den Baum mit dem neuen Wert ganz neu, auch
  fortgesetzt mit `--resume`. Erkannt am Wortlaut „Das Relief wechselt nur
  ein voller Lauf“, siehe im Renderer
  [Updates, „Relief wechseln“](https://github.com/VonNekyia/heroic-map-renderer/blob/master/docs/benutzung/updates.md#relief-wechseln).
- **Faden:** ein eigener Faden `HeroicMap-Lauf`, nicht einer aus dem Pool
  des Schedulers, denn ein voller Lauf dauert Stunden.
- **Hangar:** Der Scanner stuft `Runtime.exec` als `HIGHEST` ein,
  `ProcessBuilder` prüft er nicht (heroic-map-renderer#153).

## Status

`/heroicmap status` nennt in der ersten Zeile, was läuft. Darunter steht je
Baum eine Zeile zu seinem letzten Aufruf seit dem Start des Servers, Update
wie voller Lauf:

```
Kein Lauf.
Packung: 2x1-se good; top-north-s maximal_compact
2x1-se, zuletzt Update vor 42,0 s: 0,7 s, nichts zu zeichnen
```

Die Zeile `Packung` nennt je Baum mit lesbarer `map.json` seine Stufe,
siehe „Stufe“. Weicht sie von `config.yml` ab oder ist ein Umpacken nicht
fertig, steht dahinter der Befehl, siehe „Umpacken“.

Während eines Laufs steht in der ersten Zeile die letzte Meldung des
Fortschritts, etwa:

```
Läuft seit 01:12:03: Voller Lauf, Baum 2x1-se, PID 4711. Basis: 200/17820 Kacheln, 19,4 je s, noch 15 min 7 s
```

| `phase` | im Status |
|---|---|
| `prepass` mit `regions` | `Vorlauf: 42/383 Regionen, noch …` |
| `prepass` ohne `regions` | `Vorlauf fertig: … Chunks, … Kacheln zu zeichnen` |
| `base` | `Basis: tiles/of Kacheln, rate je s, noch …` |
| `level` | `Stufe level: tiles/of Kacheln, rate je s, noch …` |
| `pyramid` | `Pyramide: Stufe level, tiles Kacheln` |
| `done` | `fertig nach s` |
| `estimate` | `Schätzung fertig`; nur bei „Schätzen“ im Dialog, siehe [Einrichten](einrichten.md), „Schätzen“ |

- **Restzeit:** `noch …` fehlt, solange `eta_s` `null` ist. Im Vorlauf ist
  sie grob, denn Regionen am Rand halten weniger Chunks.
- **Unbekannt:** Eine unbekannte Phase oder eine Meldung, der ein Feld
  fehlt, zeigt der Status roh. Unbekannte Felder übergeht er.
- **Noch keine Meldung:** Dann zeigt der Status die letzte Zeile Text
  des laufenden Prozesses, etwa beim Nachverdichten, siehe „Kompakt“.
- **Zweimal Vorlauf:** Ein Update mit `cinematic`, das im Rechteck um alle
  Strahlen zeichnen muss, liest die Welt noch einmal. Der Status zeigt dann
  nach `Vorlauf fertig` wieder `Vorlauf: …`. Wann das geschieht, steht im
  Renderer unter
  [Updates, „Der Weg des Schattens“](https://github.com/VonNekyia/heroic-map-renderer/blob/master/docs/benutzung/updates.md#der-weg-des-schattens).

- **Wann:** wie lange der Aufruf her ist.
- **Dauer:** vom Start des Prozesses bis zu seinem Ende, unter einer Minute
  mit einer Nachkommastelle, sonst in min oder h.
- **Ausgang:** „nichts zu zeichnen“, „Kacheln gezeichnet“, „verdichtet“, „geschätzt“,
  „abgebrochen“ oder „Fehler, …“ mit dem Grund.
- **Nur im Status:** Die Dauer kommt nicht ins Log. Leise Updates bleiben
  leise, siehe „Zeitplan“.
- **Wozu:** Die Dauer eines Updates ohne Änderung kommt so vom echten
  Server. An der Testwelt waren es 0,6 bis 0,8 s, siehe
  [Live-Render, Weg A](messungen/2026-10-05-live-render-weg-a.md). Liegt sie
  auf einem echten Server über rund 10 s, kommen die Wege B und D aus
  [0003](entscheidungen/0003-live-render-ueber-autosave-und-zeitplan.md)
  wieder auf den Tisch.

## Abbruch und Stoppen

`cancel` beendet den laufenden Prozess mit `Process.destroy`: unter Linux
mit SIGTERM, unter Windows sofort über `TerminateProcess`. Der Renderer
fängt kein Signal ab und endet. Die übrigen Bäume des Laufs starten nicht.
Kommt der Abbruch, bevor der Prozess eines Baums startet, startet er nicht.

Beim Stoppen des Servers bricht `onDisable` den Lauf ab, wartet 10 s und
beendet den Prozess dann hart mit `destroyForcibly`.

Kacheln bleiben dabei ganz: Der Renderer schreibt jede Datei neben das Ziel
und tauscht sie dann, siehe
[0018](https://github.com/VonNekyia/heroic-map-renderer/blob/master/docs/entscheidungen/0018-dateien-tauschen-statt-ueberschreiben.md).
Was fehlt, holt `--resume` nach, siehe „Fortsetzen“.

## Fortsetzen

Ein Lauf legt vor seiner ersten Kachel `stand-neu.bin` in den Ordner des
Baums; am Ende fällt die Datei weg, siehe
[Updates, „Der Stand“](https://github.com/VonNekyia/heroic-map-renderer/blob/master/docs/benutzung/updates.md#der-stand).
Liegt sie, ist ein Lauf abgebrochen. Ihr Kopf sagt, welche Art: 8 Byte
`HMRSTAND`, die Fassung als u32 in Little Endian, dann ein Byte, 0 für
einen vollen Lauf, 1 für ein Update. Das Plugin nimmt die Fassungen 1 und
2; 2 schreibt der Renderer ab 0.18.0, mit dem Stand je Region in `stand/`
und `stand-neu/` neben dem Kopf. Eine andere Fassung oder ein kaputter Kopf
zählt als nicht abgebrochen.

| Im Ordner des Baums | `render` | Update |
|---|---|---|
| kein Stand | voller Lauf | lässt den Baum aus |
| `stand.bin` | voller Lauf | `--update` |
| `stand-neu.bin` eines vollen Laufs | voller Lauf mit `--resume` | lässt den Baum aus |
| `stand-neu.bin` eines Updates | voller Lauf ohne `--resume` | `--update --resume` |

- **Ein abgebrochener voller Lauf** geht nur mit `render` weiter. Wer
  `cancel` gab, wollte ihn anhalten, und ein Update daneben schriebe seinen
  eigenen `stand-neu.bin` über den des vollen Laufs. Das Log sagt bei jedem
  Update: „ein voller Lauf ist abgebrochen, /heroicmap render setzt ihn
  fort“.
- **Ein abgebrochenes Update** setzt das nächste Update fort. Ein voller Lauf
  setzt es nicht fort, er zeichnet ohnehin alles.

## Stufe

Ein Baum packt mit einer von fünf Stufen und merkt sie sich in `map.json`.
Was der Betreiber einstellt, steht in [Konfiguration](konfiguration.md),
„Stufe“; warum Updates sie nie nennen, in
[0019](entscheidungen/0019-stufe-nur-an-vollen-laeufen.md), das Umstellen
ohne Welt in [0020](entscheidungen/0020-umpacken-ohne-welt.md).

| Lauf | Schalter |
|---|---|
| voller Lauf, Stufe in `config.yml` | `--quality <stufe>`, auch fortgesetzt und bei der Schätzung |
| voller Lauf, keine Stufe, `renderer.compact: true` | `--compact`, wie vor den Stufen |
| voller Lauf, keine Stufe | keiner |
| Update, Takt, `/heroicmap compact` | nie `--quality` |
| `/heroicmap repack` | `--repack <ordner> --quality <stufe>`, siehe „Umpacken“ |

- **Nie beide Schalter:** Der Renderer lehnt `--compact` neben `--quality`
  ab. Steht für einen Baum eine Stufe da, gewinnt sie.
- **Die Stufe eines Baums** liest das Plugin aus `map.json`
  (`Laeufe.stufe`), wie der Renderer: `quality`, sonst mit
  `"compact": true` `maximal_compact`, sonst `maximal`. Ohne lesbare
  `map.json` ist es ein neuer Baum.
- **Baum und Config weichen ab** (`Laeufe.umstellen`): Updates laufen
  weiter und packen wie der Baum; sie tragen den Schalter nie und brechen
  darum nie an der Stufe ab. Der Status sagt in der Zeile `Packung`, was zu
  tun ist, von `maximal` und `maximal_compact` aus mit `repack`, sonst mit
  `render`:

  ```
  Packung: 2x1-se maximal, config will good: /heroicmap repack 2x1-se stellt um, ohne die Welt neu zu zeichnen
  Packung: 2x1-se good, config will small: /heroicmap render 2x1-se stellt um und zeichnet jede Kachel neu
  ```

  Bei einem Baum zum Download steht in derselben Zeile dahinter: „; danach
  lädt jeder Spieler mit dem Mod die Karte einmal ganz neu“. Die Ampel der
  Karte ist so lange gelb, siehe [Ampeln](ampeln.md), „Die Ampeln“. Welcher
  Weg wann gilt, steht unter „Umpacken“.
- **Ein voller Lauf beendet es immer.** Der Renderer zeichnet jede Kachel neu,
  auch statt fortzusetzen, und schreibt die Stufe vor der ersten Kachel
  nach `map.json`; bricht dieser Lauf ab, setzt der nächste darum normal
  fort. Das Plugin startet ihn nicht von selbst.
- **Den Abbruch des Renderers** mit „dieser Lauf will“ wertet das Plugin
  nicht aus: Keiner seiner Aufrufe kann daran abbrechen.

## Kompakt

`maximal_compact` hiess vor den Stufen „kompakt“: jeder Pixel, rund die
Hälfte der Bytes von `maximal` für ein Mehrfaches der Zeit beim Kodieren,
siehe im Renderer
[map.json, „Die Stufe“](https://github.com/VonNekyia/heroic-map-renderer/blob/master/docs/benutzung/map-json.md#die-stufe).
Für Plugin und CLI gelten dieselben Optionen, entschieden vom Maintainer am
08.10. (#31).

- **`renderer.compact: true`,** veraltet, gibt jedem vollen Lauf eines
  Baums ohne Stufe `--compact`, auch einem fortgesetzten. Ein neuer Baum
  packt dann `maximal_compact` und merkt es sich; Updates, `--resume` und
  `--pyramid` packen danach von selbst wie er. Updates bekommen den
  Schalter nicht.
- **Ein bestehender Baum** behält mit `--compact` seine Stufe. Der Status
  nennt einen Baum mit `maximal` dann mit dem Hinweis auf
  `/heroicmap compact`.

### Nachverdichten

`/heroicmap compact` packt jeden Baum mit `map.json` kompakt nach, mit
`--compact-tree <ordner>`, ohne Welt und Assets. Seit Renderer 0.23.0 ist
das `--repack` mit dem Ziel `maximal_compact`, siehe „Umpacken“; der Befehl
braucht dafür keine Stufe in `config.yml`. Wie der Renderer das tut,
steht in seiner Doku,
[Kacheln exportieren, „Nachverdichten“](https://github.com/VonNekyia/heroic-map-renderer/blob/master/docs/benutzung/kacheln.md#nachverdichten),
und in seiner Entscheidung 0093.

- **Eingereiht wie die Läufe:** Es ist ein Lauf wie `render` und `update`,
  und es läuft höchstens einer zur Zeit. So läuft das Nachverdichten nie
  neben einem anderen Lauf auf demselben Baum; das verlangt 0093 des
  Renderers. Läuft schon einer, antwortet der Befehl „Es läuft schon“.
- **Schalter:** `--threads` mit `renderer.full-run-threads` wie ein voller
  Lauf, dazu `--low-priority`; mit `download: true` dazu `--manifest`,
  sonst entfernte der Renderer das Manifest. Ein Baum ohne `map.json` fällt aus, das Log sagt
  einmal: „noch kein Baum zum Nachverdichten, erst /heroicmap render“.
  Auch einen Baum mit `flat: true` packt `--compact-tree` über seinen
  Ordner nach; `--flat` braucht es dafür nicht, und mit ihm ginge der
  Schalter nicht.
- **Dauer:** Der Renderer mass rund 13,5 ms je Kachel auf einem Thread,
  für die grosse Welt hochgerechnet rund 12 CPU-Stunden, geteilt durch die
  Threads. So lange fallen die Updates aus, siehe „Zeitplan“. Mit
  `full-run-threads: 0` sind es alle Kerne, bei niedrigster Priorität; mit
  einem Thread stünde die Karte einen halben Tag. In einem Baum mit
  `relief` packt der Aufruf seit Renderer 0.21.0 danach auch `relief/` und
  `relief/rest/` und dauert um deren Kacheln länger.
- **Abbrechen und fortsetzen:** `cancel` bricht ab wie jeden Lauf. Ein neuer
  `compact` setzt fort: Der Renderer erkennt an seinen Hashes, was schon
  kompakt ist, und kodiert nur den Rest; ein Aufruf auf einem fertigen Baum
  kostet rund 1 ms je Kachel. `map.json` trägt `"compact": true` schon vor
  der ersten Kachel, also packt jedes Update danach kompakt.
- **Nach einem abgebrochenen Lauf:** Liegt im Baum `stand-neu.bin` oder
  `gebiet-offen.bin`, packt der Aufruf wie sonst und endet als
  „verdichtet“, legt aber keine Hashes ab. Das Log nennt es vorher mit
  einer Zeile `Hashes:     keine neuen, solange … liegt`. Ein zweiter
  `compact` kodierte dann dieselben Kacheln noch einmal; erst das nächste
  Update baut die Eltern und legt die Hashes ab.
- **Fortschritt:** `--compact-tree` meldet keinen Fortschritt als JSON. Nach
  jeder Stufe schreibt er eine Zeile wie `Zoom 10:     2304 neu, 0 schon
  so, 0 übergangen, 0 nicht lesbar`; die letzte steht im Status. Die
  Basis kommt zuerst und ist die grösste Stufe. Mit `relief` steht vor den
  Stufen von `relief/` und `relief/rest/` je eine Zeile `Schicht:` mit dem
  Pfad; die Zeile `Verdichtet:` am Ende zählt alle drei Ordner zusammen.
- **Ausgang:** „verdichtet“. Danach liest das Plugin das Manifest neu, wie
  nach jedem Lauf. Für `abdeckt_bis` zählt das Nachverdichten nicht, denn es
  liest die Welt nicht, siehe [Download](download.md), „Was die Kacheln
  abdecken“.
- **Für den Download:** Jede Kachel bekommt neue Bytes und ein neues ETag.
  Der Mod sieht danach den ganzen Baum als geändert, siehe
  [Download](download.md), „Manifest“.

## Umpacken

`/heroicmap repack [ordner]` bringt einen Baum ohne die Welt auf die Stufe
aus `config.yml`, mit `--repack <ordner> --quality <stufe>`. Danach gleicht
der Baum einem vollen Lauf mit dieser Stufe. Wie der Renderer das tut, steht
in seiner Doku,
[Umpacken](https://github.com/VonNekyia/heroic-map-renderer/blob/master/docs/benutzung/umpacken.md);
entschieden in [0020](entscheidungen/0020-umpacken-ohne-welt.md).

### Welcher Weg

`Laeufe.umstellen` entscheidet je Baum, für die Zeile `Packung`, die Ampel
und den Befehl gleich. Die erste Regel, die passt, gilt:

1. **Der Baum braucht ohnehin einen vollen Lauf:** `render`. Endete sein
   letzter Aufruf seit dem Start des Servers mit „erst /heroicmap render
   <ordner>“, etwa „neuer Renderer“ bei einem Baum mit Relief nach einem
   neuen Plugin, stellt der volle Lauf die Stufe gleich mit um. `repack`
   davor packte jede Kachel um, die er danach neu zeichnet.
2. **`repack-offen.json` liegt im Baum:** Ein Umpacken ist nicht fertig.
   `repack` setzt es fort, wenn `config.yml` das Ziel der Datei nennt oder
   keine Stufe. Will sie eine andere, bleibt nur `render`: Der Renderer
   setzt nur mit demselben Ziel fort. Ist die Datei nicht lesbar, nennt die
   Zeile `repack`, und was dann gilt, sagt der Renderer.
3. **Der Baum packt `maximal` oder `maximal_compact`** und `config.yml`
   will eine andere Stufe: `repack`.
4. **Der Baum packt `good`, `small` oder `minimal`** und `config.yml` will
   eine andere Stufe: `render`. Die Pixel vor dem Zusammenlegen hat der
   Baum nicht mehr.

Passt keine, ist nichts zu tun.

- **Nach einem Neustart** weiss das Plugin von Regel 1 nichts mehr; die
  Zeile `Packung` nennt so lange `repack`. Der Befehl packt einen Baum
  darum erst um, wenn seit dem Start ein Update oder voller Lauf an ihm
  fertig wurde, und sagt sonst, was fehlt, siehe „Was `repack` auslässt“.
  Ein Update ohne Änderung kostet wenig und sagt, ob der Baum einen vollen
  Lauf braucht. Sonst packte `repack` gleich nach dem Einspielen eines
  neuen Plugins einen Baum um, den der volle Lauf danach neu zeichnet, und
  Spieler mit dem Mod lüden ihn zweimal.
  - **Es zählt der letzte Lauf, der den Stand liest:** ein Update oder
    voller Lauf, der fertig wurde. Nachverdichten, Umpacken, Boden und
    die Schätzung aus `/heroicmap setup` lesen den Stand nicht
    (`Laeufe.geprueft`).
  - **Ein offenes Umpacken** setzt `repack` ohne das Update fort: Der Baum
    war schon geprüft, und sonst müsste nach jedem Neustart erst ein
    Update laufen.

### Der Aufruf

- **Schalter:** `--repack <ordner> --quality <stufe>`, `--threads` mit
  `renderer.full-run-threads` wie ein voller Lauf, `--low-priority`; mit
  `download: true` dazu `--manifest`, sonst entfernte der Renderer das
  Manifest. Kein `--quality-areas`: Der Renderer packt nach den Gebieten,
  die der Baum sich gemerkt hat.
- **Das Ziel nennt `config.yml`,** nie der Befehl. Die Ausnahme: Liegt
  `repack-offen.json` und `config.yml` nennt keine Stufe, kommt das Ziel
  aus der Datei, und ist sie nicht lesbar, aus `map.json`.
- **Eingereiht wie die Läufe:** Es läuft nie neben einem anderen Lauf, der
  Takt fällt so lange aus. `cancel` bricht ab, der nächste `repack` setzt
  fort.
- **Nie von selbst:** Der Takt packt nicht um und setzt kein Umpacken fort,
  und `repack-offen.json` weckt keinen ruhenden Baum. Umpacken ändert jede
  Kachel; das stösst der Betreiber an.
- **Die Antwort** nennt die Bäume mit ihrem Ziel, bei Bäumen zum Download in
  derselben Zeile den Hinweis auf den Mod, und je ausgelassenem Baum eine
  Zeile mit dem Grund:

  ```
  Umpacken gestartet, die Ausgabe steht im Log: top-north-s nach good. Danach lädt jeder Spieler mit dem Mod top-north-s einmal ganz neu.
  Ausgelassen: 2x1-se: packt good, config.yml will nichts anderes
  ```

- **Dauer:** für einen grossen Baum noch nicht gemessen. Der Renderer
  dekodiert und packt jede Kachel und baut die Pyramide neu; das Zeichnen
  fällt weg.
- **Fortschritt:** `--repack` meldet keinen als JSON; die letzte Zeile der
  Ausgabe steht im Status, wie beim Nachverdichten.
- **Ausgang:** „umgepackt“. Danach liest das Plugin das Manifest neu, wie
  nach jedem Lauf. Für `abdeckt_bis` zählt das Umpacken nicht, denn es liest
  die Welt nicht, siehe [Download](download.md), „Was die Kacheln
  abdecken“.
- **Für den Download:** Jede Kachel bekommt neue Bytes und ein neues ETag.
  Der Mod sieht danach den ganzen Baum als geändert, siehe
  [Download](download.md), „Manifest“.

### Halb umgepackt

Der Renderer legt zuerst `repack-offen.json` in den Baum und trägt dann
das Ziel in `map.json` ein, bevor sich eine Kachel ändert. Nach einem
Abbruch nennt `map.json` also schon das Ziel, obwohl ein Teil der Kacheln
noch verlustfrei ist. Ohne die Datei sähe der Baum fertig aus. Das Plugin
liest darum, ob sie liegt, und daraus `ziel` (`Laeufe.umpackenOffen`). Die
Ampel der Karte ist so lange gelb, und der Status sagt:

```
Packung: 2x1-se good, Umpacken nicht fertig: /heroicmap repack 2x1-se setzt fort
```

- **Updates laufen in der Zeit weiter** und packen mit dem Ziel.
- **Ein voller Lauf** räumt die Datei weg; danach trägt jede Kachel seine
  Stufe.
- **Schnittstelle:** Der Name `repack-offen.json` und ihr Feld `ziel`
  gehören zu dem, was das Plugin vom Renderer liest.

### Was `repack` auslässt

| Baum | Satz in der Antwort |
|---|---|
| ohne lesbare `map.json` | `noch kein Baum zum Umpacken, erst /heroicmap render` |
| weicht nicht ab, kein offenes Umpacken | `packt <stufe>, config.yml will nichts anderes` |
| nur ein voller Lauf stellt um, Regeln 1, 2 und 4 | `packt <stufe>, ` und der Satz der Zeile `Packung` mit `/heroicmap render <ordner>` |
| mit einem abgebrochenen Lauf: eine Datei aus `Laeufe.OFFEN` oder `gebiete-neu.json` | `ein Lauf ist nicht fertig, erst /heroicmap render <ordner>` nach einem vollen Lauf, sonst `… erst /heroicmap update` |
| seit dem Start wurde an ihm kein Update und kein voller Lauf fertig, und kein Umpacken ist offen | `seit dem Start wurde noch kein Lauf fertig, erst /heroicmap update` |

Was der Renderer sonst ablehnt, etwa gemerkte Gebiete ohne `stand.bin`,
zeigt der Status als Fehler des Laufs mit der Zeile des Renderers.

## Boden ohne Laub

Ab Renderer 0.9.0 schreibt jeder Lauf neben den Höhen den Boden ohne Laub.
Auf ihn legt die Webkarte Regionen, Kreise und Linien, siehe im Renderer
[map.json, „Höhen“](https://github.com/VonNekyia/heroic-map-renderer/blob/master/docs/benutzung/map-json.md#höhen)
und seine Entscheidung 0103. `map.json` nennt ihn als `ground` erst nach
einem Lauf über die ganze Welt oder nach `--heights`; ein Update lässt das
Feld, wie es ist. Ein Baum von vorher bekäme ihn also erst mit dem nächsten
`/heroicmap render`.

- **Einmal je Start:** Vor dem Update eines Baums, dessen `map.json` lesbar
  ist und kein `ground` nennt, ruft das Plugin `--heights <ordner>` auf. Der
  Aufruf liest die ganze Welt und schreibt Höhen, Boden und Felder, keine
  Kachel. Je Start und Baum geschieht das einmal, auch wenn er scheitert
  oder ein älterer Renderer das Feld nicht setzt; so wird daraus keine
  Schleife.
- **Je Baum:** Unter einer Wurzel teilen die Bäume die Dateien, aber jede
  `map.json` braucht das Feld.
- **Schalter:** `--world`, `--threads` mit `renderer.full-run-threads` wie
  ein voller Lauf, dazu `--low-priority`. Assets und Client-Jar braucht
  `--heights` nicht.
- **Dauer:** auf der grossen Welt rund 50 s je Baum mit allen Kernen, so
  lange wie `--heights` in der Messung des Renderers vom 28.09.,
  [Höhen je Region](https://github.com/VonNekyia/heroic-map-renderer/blob/master/docs/messungen/2026-09-28-hoehen.md).
  Gemessen ist das ohne den Boden, der geschätzt kaum mehr kostet; mit
  weniger Threads dauert es länger. So lange wartet das Update des Baums.
- **Voller Lauf und `--resume`** brauchen das nicht, sie setzen das Feld
  selbst.
- **Ausgang:** „Boden geschrieben“. Er zählt nicht für `abdeckt_bis` und
  stösst weder die Banner noch den Kanal an, denn keine Kachel ist neu. Das
  Log zeigt die Ausgabe; das Update danach bleibt leise, wenn es nichts
  zeichnet.

## Banner

Die Sprites der Banner zu den Entwürfen der Ebenen zeichnet der Renderer mit
`--banners`, siehe im Renderer
[Plugin](https://github.com/VonNekyia/heroic-map-renderer/blob/master/docs/plugin.md),
„Banner zeichnen: `--banners`“. Der Code steht in `Banner` in
[`Banner.java`](../src/main/java/com/nekyia/heroicmap/Banner.java).

- **Wann:**
  - beim Start, aber erst nach dem ersten Laden der Dateien und dem
    Schreiben danach (`Ebenen.nachEntwuerfen`): Ein Aufruf ohne sie räumte
    jedes Sprite weg. Ein Takt davor, etwa nach einer Ebene der API, ruft
    nicht. Ist der Ordner der Ebenen nicht zu lesen, ruft es gar nicht, so
    wie das Schreiben dann `layers/` nicht anrührt;
  - nach jedem Schreiben der Ebenen, bei dem sich die Entwürfe, die Ebenen
    mit Entwürfen oder ihr `permission` änderten (`Ebenen.entwuerfe`);
  - nach einem Lauf, wenn `trees.json` eine andere ist als beim letzten
    Aufruf, denn jeder Satz gehört zu einem Baum.

  Neue Sprites allein rufen ihn nicht.
- **Zwei Aufrufe nacheinander:**

  | Ziel | Ebenen | `--out` | `--tiles` |
  |---|---|---|---|
  | öffentlich | ohne `permission`, auch nur für den Mod | `layers/` unter `tiles` | `tiles` |
  | geheim | mit `permission` | `plugins/HeroicMap/banner/geheim/` | ohne, also nur der Satz `oben` |

  Je Ziel ein Aufruf mit allen seinen Ebenen: Unter `--out` räumt der
  Renderer weg, was zu keiner übergebenen Ebene gehört.
- **Eingabe:** je Ebene mit `designs` eine Datei nur mit `id` und
  `designs`, unter
  `plugins/HeroicMap/banner/eingabe/<oeffentlich|geheim>/<modname>/<ebene>.json`,
  für Dateien und API gleich und vor jedem Aufruf neu. Eine Ebene ohne
  Entwürfe fehlt dort, und ihre Sprites gehen.
- **Neben den Läufen:** auf einem eigenen Faden, nicht im einen Platz der
  Läufe. So bekommt ein neuer Entwurf sein Sprite auch während eines vollen
  Laufs. Mit `--threads 1`, `--low-priority` und denselben Schaltern für
  Assets, Daten und Client-Jar wie ein Lauf (`Laeufe.quellen`). Kommt ein
  Auftrag, während einer läuft, folgt genau einer danach.
- **Meldung:** die letzte Zeile, `{"changed": […], "failed": […]}`.
  `failed` und ein Code ungleich 0 kommen als Warnung ins Log, mit der
  übrigen Ausgabe des Aufrufs; sonst steht sie nur auf `fine`.
- **`version`:** Nach jedem Aufruf liest das Plugin je Ebene den Stand
  ihrer Sprites, einen Hash über `.stempel` und `satz.json` ihrer Sätze
  (`Banner.stand`). Er geht in ihre `version` ein, siehe
  [Ebenen](ebenen.md), „Webkarte“. Zeichnet der Renderer neu, laden
  Webkarte und Mod die Ebene neu. Gleiche Sprites geben denselben Stand,
  auch nach einem Neustart.
- **Stoppen:** `onDisable` beendet einen laufenden Aufruf. Eine PID-Datei
  gibt es nicht; ein Aufruf dauert Sekunden.
- **Geheime Sprites** liegen nur im Datenordner. Der Mod fragt sie über den
  Kanal an, siehe [Ebenen](ebenen.md), „Banner im Mod“.

## Keine verwaisten Prozesse

Solange der Renderer läuft, steht seine PID in
`plugins/HeroicMap/renderer.pid`. Stirbt die JVM, ohne `onDisable` zu rufen,
liegt die Datei beim nächsten Start noch. Dann beendet das Plugin den
Prozess mit dieser PID, aber nur, wenn seine ausführbare Datei das Binär
ist, das das Plugin nutzt: `renderer.binary` oder das aus dem Jar, siehe
[Konfiguration](konfiguration.md), „Das Binär“. Eine wiederverwendete PID
trifft so keinen fremden Prozess. Wechselt das Binär zwischen zwei Starts,
etwa mit einer neuen Version des Plugins, erkennt es den Prozess des alten
nicht; er läuft dann zu Ende.

## Was noch fehlt

- Warnung mit Schätzung und Bestätigung: heroic-map-renderer#149.
