---
title: "0021: Die Gebiete an jedem Lauf"
description: Warum volle Läufe und Updates die Datei der Gebiete mit --quality-areas bekommen, ein fortgesetzter voller Lauf aber nicht, warum renderer.quality-areas false eine leere Liste gibt, statt den Schalter wegzulassen, und warum eine neuere Datei einen ruhenden Baum weckt.
status: gilt
date: 2026-12-05
issues: []
code:
  - src/main/java/com/nekyia/heroicmap/Laeufe.java
  - src/main/java/com/nekyia/heroicmap/Gebiete.java
  - src/main/java/com/nekyia/heroicmap/Konfiguration.java
  - src/main/java/com/nekyia/heroicmap/HeroicMapPlugin.java
---

# 0021: Die Gebiete an jedem Lauf

## Anlass

Seit 0.23.0 schreibt das Plugin die Gebiete mit eigener Stufe in eine Datei
([0017](0017-qualitaet-an-der-region.md)), gab sie dem Renderer aber nicht.
Der Renderer packt mit `--quality-areas <datei>` die Kacheln in den Gebieten
mindestens mit deren Stufe, und der Baum merkt sich die Gebiete.

Der Plan steht als Kommentar an heroic-map-renderer#421, vom Reviewer am
05.12. freigegeben.

## Entscheid

- **Volle Läufe und Updates bekommen die Datei,** von Hand wie im Takt,
  sobald es sie gibt. Ohne Datei bekommt kein Lauf den Schalter; der
  Renderer rechnet dann nichts dafür.
- **Vor jedem Lauf** bringt das Plugin die Datei auf den Stand der Ebenen.
- **Ein fortgesetzter voller Lauf bekommt sie nicht.** Es gelten die Gebiete
  des abgebrochenen Laufs; das nächste Update setzt die neue Datei um. Ein
  fortgesetztes Update bekommt sie.
- **Eine neuere Datei weckt den ruhenden Baum.** Er ruht nicht, solange die
  Datei, die sein nächster Lauf bekäme, jünger ist als der Beginn seines
  letzten fertigen Laufs.
- **`renderer.quality-areas`,** Vorgabe `true`, ist der Riegel des
  Betreibers. Mit `false` bekommt jeder Lauf eine zweite Datei mit leerer
  Liste, `keine-gebiete.json`; für den Leerlauf zählt dann deren Zeit.
- **Nie an `compact`, `repack`, Boden, Banner und Webserver:** Der Renderer
  lehnt den Schalter dort ab; `compact` und `repack` packen nach den
  Gebieten, die der Baum sich gemerkt hat.

## Folgen

- Das erste Update nach dem Wechsel auf diese Fassung zeichnet die Kacheln
  neu, deren Gebiet genauer packt als der Baum, und Spieler mit dem Mod
  laden diese Kacheln neu. Ebenso das erste Update nach `false`. Ein
  Gebiet unter oder auf der Stufe des Baums ändert keine Kachel, siehe
  [Qualität je Gebiet](../qualitaet.md), „Was ein Lauf bekommt“.
- `renderer.quality-areas` gilt nach einem Neustart. Dann ruht ohnehin kein
  Baum, bis er einen fertigen Lauf hatte.
- Mit Gebieten rechnet jeder Lauf deren Tabelle. Was das kostet, steht in
  der Doku des Renderers,
  [Gebiete mit eigener Stufe](https://github.com/VonNekyia/heroic-map-renderer/blob/master/docs/benutzung/gebiete.md),
  „Was es kostet“. Ein ruhender Baum startet keinen Renderer.
- Wer die Datei bei laufendem Server löscht, bekommt Läufe ohne den
  Schalter. Es gelten die gemerkten Gebiete, bis das Plugin die Datei mit
  einem geänderten Gebiet neu schreibt.

## Verworfen

- **Den Schalter auch an den fortgesetzten vollen Lauf:** Nennt die Datei
  inzwischen andere Gebiete, setzt der Renderer nicht fort und zeichnet von
  vorn. Auf einer grossen Welt mit täglichem Neustart und wachsenden Städten
  würde ein voller Lauf so womöglich nie fertig.
- **Mit `false` den Schalter weglassen:** Dann gälten die Gebiete weiter,
  die der Baum sich gemerkt hat, und der Riegel wirkte nicht.
- **Den Takt nicht wecken:** Eine neue Zelle einer Stadt käme erst auf die
  Karte, wenn dort jemand baut.
- **Die Datei vor jedem Lauf neu schreiben:** Ihre Zeit änderte sich dann
  ohne andere Gebiete, und kein Baum ruhte mehr.
