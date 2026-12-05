---
title: Qualität je Gebiet
description: Wie das Plugin aus Regionen der API mit einer Stufe der Qualität die Datei der Gebiete für den Renderer baut, was darin steht, warum sie zugleich das Gedächtnis über einen Neustart ist, wann ein Gebiet wegfällt, welcher Lauf sie mit --quality-areas bekommt, was renderer.quality-areas abschaltet und was der Status zeigt.
code:
  - src/main/java/com/nekyia/heroicmap/Gebiete.java
  - src/main/java/com/nekyia/heroicmap/EbenenApi.java
  - src/main/java/com/nekyia/heroicmap/HeroicMapPlugin.java
  - src/main/java/com/nekyia/heroicmap/Laeufe.java
  - api/src/main/java/com/nekyia/heroicmap/api/Quality.java
  - api/src/main/java/com/nekyia/heroicmap/api/MapObject.java
  - src/test/java/com/nekyia/heroicmap/GebieteTest.java
---

# Qualität je Gebiet

Ein anderes Plugin gibt einer Region über die API eine Stufe der Qualität,
etwa für eine Stadt. Das Plugin schreibt daraus eine Datei mit Gebieten, die
der Renderer besser packen soll als den Rest des Baums. Schutzzonen liest es
nicht selbst aus. Entschieden in
[0017](entscheidungen/0017-qualitaet-an-der-region.md); der Auftrag steht im
Renderer in
[#421](https://github.com/VonNekyia/heroic-map-renderer/issues/421).

**Stand:** Seit 0.23.0 entsteht die Datei, und der Status nennt sie. Seit
0.24.0 bekommt sie der Renderer an jedem vollen Lauf und jedem Update,
siehe „Was ein Lauf bekommt“. Wie er danach packt, steht in seiner Doku,
[Gebiete mit eigener Stufe](https://github.com/VonNekyia/heroic-map-renderer/blob/master/docs/benutzung/gebiete.md).

## Stufen

`Quality` der API: `MINIMAL`, `SMALL`, `GOOD`, `MAXIMAL_COMPACT`,
`MAXIMAL`, von den kleinsten Dateien zum besten Bild; in der Datei klein
geschrieben, also `maximal_compact`. Die Stufen und ihre Namen hat der
Maintainer am 16.11. entschieden, siehe im Renderer #421: erst vier, am
selben Tag `MAXIMAL_COMPACT` dazu, ab 0.24.0. `MAXIMAL_COMPACT` und
`MAXIMAL` behalten jeden Pixel; kompakt heisst kleinere Dateien und
längeres Packen. Was hinter jeder Stufe packt, legt der Renderer fest. Wie
ein Plugin eine Stufe setzt, steht in
[API für andere Plugins](api.md), „Qualität je Region“.

## Was zählt

- **Nur `Region`** trägt eine Stufe, kein Kreis. Wer eine runde Fläche
  will, gibt ein Vieleck.
- **Nur der Umriss:** In die Datei gehen die Kennung, die Stufe und die
  Vielecke. Name, Farbe, Rand und Tafel ändern sie nicht.
- **Unabhängig von der Sicht:** `visible`, `web`, `permission`,
  `webserver.ebenen-an` und die Zoomgrenze der Ebene spielen keine Rolle.
- **Nur die Dimension der Wurzel:** Eine Region in einer anderen Dimension
  steht nicht in der Datei.
- **Nicht je Spieler:** Eigene Objekte eines Spielers tragen keine Stufe;
  `put` wirft.
- **Nicht aus Dateien:** Eine Ebene aus `ebenen/` kann keine Stufe nennen.

## Datei

`plugins/HeroicMap/qualitaet/gebiete.json`, eine Zeile:

```json
{"v":1,"areas":[{"id":"meinplugin:regionen/stadt-1","quality":"good","polygons":[{"outer":[[100.0,-360.0],[160.0,-360.0],[160.0,-300.0]],"holes":[]}]}]}
```

| Feld | Inhalt |
|---|---|
| `v` | 1 |
| `id` | `<modname>:<ebene>/<id der Region>`, nur für Meldungen |
| `quality` | die Stufe, klein geschrieben |
| `polygons` | die Vielecke der Region in Blöcken, `outer` und `holes` wie im Format der Ebene; `holes` steht immer da, auch leer |

- **Sortiert** nach `id`.
- **Geschrieben** nur bei anderem Inhalt, erst daneben als
  `.gebiete.json.neu`, dann getauscht.
- **Keine Datei,** solange nie eine Region eine Stufe trug. Fällt das
  letzte Gebiet weg, bleibt sie mit leerer Liste.
- **Grenze:** Der Renderer liest bis 64 MiB. Würde die Datei grösser,
  bleibt die alte; Log und Status sagen es.
- **Nicht zu lesen:** Eine Datei, die kein solches JSON ist, ersetzt die
  nächste Prüfung, mit einer Zeile im Log.

## Gedächtnis

Ebenen der API leben nur im Speicher. Nach einem Neustart legt jedes Plugin
seine Ebene neu an und füllt sie, oft über einige Sekunden. Ein Update, das
in dieser Zeit läuft, sähe sonst weniger Gebiete als vorher. Es zeichnete
sie schlechter und im nächsten Update wieder besser: doppelte Arbeit, und
Browser und Mod laden beides neu. Darum ist die Datei das Gedächtnis, und
ein Gebiet fällt nur verzögert weg. Geprüft wird einmal je Sekunde im Takt
der Ebenen, `Gebiete.pruefe`.

| Fall | Was in der Datei steht |
|---|---|
| Region mit Stufe, neu oder mit anderer Stufe oder anderem Umriss | sofort |
| das Gebiet fehlt, seine Ebene gab es in dieser Sitzung | es bleibt; fehlt es bei einer Prüfung mindestens 10 min später noch, fällt es weg |
| seine Ebene gab es in dieser Sitzung noch nicht, ihr Plugin ist installiert | es bleibt, der Status sagt „wartet auf die Ebene“ |
| ihr Plugin ist nicht mehr installiert | es fällt weg, mit einer Zeile im Log |

- **10 min,** weil zu spät wegfallen nichts kostet, zu früh aber ein
  doppeltes Neuzeichnen und das Neuladen bei jedem Betrachter. Ein Plugin,
  das seine Ebene anlegt und sie danach langsam füllt, etwa aus einer
  Datenbank, hat so Zeit.
- **Die Frist beginnt neu,** wenn das Gebiet wieder da war.
- **Installiert** heisst: Das Plugin steht in der Liste des Servers, auch
  wenn es nicht startete. Die Liste liest das Plugin, wenn der Server
  geladen hat (`ServerLoadEvent`); vorher fällt deshalb nichts weg. Wird
  HeroicMap erst nach dem Start geladen, kommt das Ereignis nicht: Dann
  bleiben die Gebiete eines entfernten Plugins bis zum nächsten Neustart.
- **Beim Stoppen** prüft das Plugin nicht. Paper schaltet die anderen
  Plugins vorher ab, und ein langes Stoppen liesse sonst die Frist ablaufen.
- **Von Hand:** Wer die Gebiete eines Plugins loswerden will, das seine
  Ebene nicht mehr anlegt, ersetzt bei gestopptem Server den Inhalt der
  Datei durch `{"v":1,"areas":[]}`. Löschen reicht nicht immer: Trägt
  danach keine Region mehr eine Stufe, entsteht keine Datei, kein Lauf
  bekommt den Schalter, und der Baum behält die gemerkten Gebiete.

## Was ein Lauf bekommt

Das Plugin gibt die Datei mit `--quality-areas <datei>` an den Renderer
(`Laeufe.plane`, `Gebiete.fuerLauf`). Entschieden in
[0021](entscheidungen/0021-gebiete-an-jedem-lauf.md).

| Lauf | Schalter |
|---|---|
| voller Lauf, Update von Hand und im Takt, die Datei ist da | `--quality-areas` mit `qualitaet/gebiete.json` |
| dieselben, es gibt keine Datei | keiner; der Renderer rechnet dann nichts dafür |
| dieselben mit `renderer.quality-areas: false` | `--quality-areas` mit `qualitaet/keine-gebiete.json`, einer leeren Liste |
| ein fortgesetzter voller Lauf, also `render` nach einem Abbruch | keiner; es gelten die Gebiete des abgebrochenen Laufs |
| ein fortgesetztes Update | wie ein Update |
| die Schätzung aus `/heroicmap setup` | keiner; der Renderer schätzt ohne Gebiete, siehe [Einrichten](einrichten.md), „Schätzen“ |
| `/heroicmap compact`, `/heroicmap repack`, Boden, Banner, Webserver | nie; der Renderer lehnt den Schalter dort ab |

- **Vor jedem Lauf** bringt das Plugin die Datei auf den Stand der Ebenen,
  auch vor `/heroicmap render` und `update`, nicht nur jede Sekunde.
- **Ändern sich die Gebiete,** reicht ein Update: Es zeichnet die Kacheln,
  deren Stufe sich ändert. So auch das erste Update nach dem Wechsel auf
  0.24.0: Es zeichnet die Kacheln neu, deren Gebiet genauer packt als der
  Baum, und Spieler mit dem Mod laden diese Kacheln neu.
- **Ein Gebiet unter oder auf der Stufe des Baums ändert keine Kachel:**
  Je Kachel gilt die höchste Stufe aus Baum und Gebieten. An einem Baum in
  `maximal` zeichnet darum kein Gebiet etwas neu. Der Baum merkt sich die
  Gebiete aber: Stellt `/heroicmap repack` ihn später auf eine tiefere
  Stufe um, packen ihre Kacheln mit der Stufe des Gebiets.
- **Auch wenn niemand baut:** Ein Baum ruht im Takt nicht, solange die
  Datei, die sein nächster Lauf bekäme, jünger ist als der Beginn seines
  letzten fertigen Laufs, siehe [Läufe](laeufe.md), „Zeitplan“. Das Plugin
  schreibt die Datei nur bei anderem Inhalt; ihre Zeit ändert sich also
  nur mit den Gebieten.
- **Ein fortgesetzter voller Lauf bekommt den Schalter nicht.** Nennt die
  Datei inzwischen andere Gebiete als beim Abbruch, setzte der Renderer
  nicht fort und zeichnete von vorn. Ohne den Schalter gelten die Gebiete
  des abgebrochenen Laufs; das nächste Update setzt die neue Datei um. Ein
  fortgesetztes Update bekommt den Schalter.
- **`renderer.quality-areas: false`** schaltet die Gebiete ab. Das Plugin
  schreibt dann neben die Datei `keine-gebiete.json` mit leerer Liste und
  gibt diese; ohne den Schalter gälten die Gebiete weiter, die der Baum
  sich gemerkt hat. Das erste Update danach zeichnet die Kacheln neu,
  deren Gebiet genauer packte als der Baum, und Spieler mit dem Mod laden
  sie neu. Die Datei der Gebiete schreibt das Plugin weiter; sie bleibt
  das Gedächtnis.
  Der Schlüssel gilt nach einem Neustart.
- **Ist die Datei kaputt,** bricht der Renderer ab, bevor er etwas
  schreibt; der Fehler steht im Status. Fehlt sie, weil jemand sie bei
  laufendem Server löschte, bekommt der Lauf keinen Schalter, und es
  gelten die gemerkten Gebiete.

## Status

`/heroicmap status` nennt unter der Zeile der Ebenen die Gebiete, je Ebene
ihre Zahl und ihre Stufen:

```
Gebiete: 212 aus meinplugin:regionen (good)
Gebiete: 212 aus meinplugin:regionen (good), wartet auf die Ebene
Gebiete: 3 aus anderes:zonen (good, maximal); 212 aus meinplugin:regionen (good)
```

Ohne Gebiete fehlt die Zeile. Ist die Datei zu gross, hängt daran
`; neue gelten nicht, die Datei wäre grösser als 64 MiB`. Mit
`renderer.quality-areas: false` steht dort immer:

```
Gebiete: aus, renderer.quality-areas ist false
```
