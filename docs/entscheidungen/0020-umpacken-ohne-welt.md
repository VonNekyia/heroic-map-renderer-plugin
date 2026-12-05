---
title: "0020: Umstellen ohne Welt mit /heroicmap repack"
description: Warum das Plugin einen Baum mit maximal oder maximal_compact über /heroicmap repack auf die Stufe aus config.yml bringt statt über einen vollen Lauf, warum das Ziel die Config nennt und nicht der Befehl, warum der Takt nie von selbst umpackt oder fortsetzt, warum das Plugin repack-offen.json liest und warum ein Baum, der ohnehin einen vollen Lauf braucht, render bekommt.
status: gilt
date: 2026-12-05
issues: []
code:
  - src/main/java/com/nekyia/heroicmap/Laeufe.java
  - src/main/java/com/nekyia/heroicmap/Ampeln.java
  - src/main/java/com/nekyia/heroicmap/HeroicMapPlugin.java
---

# 0020: Umstellen ohne Welt mit /heroicmap repack

Löst [0019](0019-stufe-nur-an-vollen-laeufen.md) in einem Teil ab: Eine
andere Stufe nimmt nicht mehr nur ein voller Lauf. Dass Updates die Stufe
nie nennen, gilt weiter.

## Anlass

Nach 0019 stellte nur `/heroicmap render <ordner>` einen Baum auf eine
andere Stufe um. Der volle Lauf liest die ganze Welt und zeichnet jede
Kachel neu. Seit Renderer 0.23.0 packt `--repack <baum> --quality <stufe>`
einen fertigen Baum von `maximal` oder `maximal_compact` aus um, ohne Welt
und Assets; danach gleicht er einem vollen Lauf mit dieser Stufe. Das
Zeichnen fällt weg.

Der Plan steht als Kommentar an heroic-map-renderer#421, vom Reviewer am
05.12. freigegeben.

## Entscheid

- **Ein eigener Befehl, `/heroicmap repack [ordner]`.** Ohne Ordner nimmt
  er jeden Baum, der abweicht und sich umpacken lässt, einen nach dem
  anderen. Die Antwort nennt die Bäume mit ihrem Ziel und je ausgelassenem
  Baum den Grund.
- **Das Ziel nennt `config.yml`,** nie der Befehl. Die Ausnahme: Liegt ein
  offenes Umpacken im Baum und die Config nennt keine Stufe, kommt das Ziel
  aus `repack-offen.json`.
- **Status und Ampel nennen den Weg,** der geht (`Laeufe.umstellen`): von
  `maximal` und `maximal_compact` aus `repack`, von `good`, `small` und
  `minimal` aus `render`. Bei einem Baum zum Download steht der Hinweis auf
  das neue Laden weiter in derselben Zeile wie der Befehl.
- **Ein Baum, der ohnehin einen vollen Lauf braucht, bekommt `render`.**
  Endete sein letztes Update mit „erst /heroicmap render <ordner>“, stellt
  der volle Lauf die Stufe gleich mit um; `repack` lässt ihn aus.
- **Nach einem Neustart erst ein Update.** `repack` packt einen Baum erst
  um, wenn seit dem Start ein Update oder voller Lauf an ihm fertig wurde.
  Ein offenes Umpacken setzt es ohne fort.
- **Ein Lauf wie jeder andere:** nie neben einem Update oder vollen Lauf,
  `cancel` bricht ab, der nächste `repack` setzt fort.
- **Nie von selbst.** Der Takt packt nicht um und setzt kein Umpacken fort.
  Ein abgebrochener voller Lauf wartet auch auf den Befehl, und nach
  `cancel` muss es still bleiben.
- **Halb umgepackt zeigt das Plugin selbst.** Der Renderer trägt das Ziel
  in `map.json` ein, bevor sich eine Kachel ändert. Das Plugin liest darum,
  ob `repack-offen.json` liegt, und daraus `ziel`; so lange ist die Ampel
  der Karte gelb.
- **Ein abgebrochener Lauf im Baum geht vor.** `repack` lässt den Baum
  aus, bei jedem Ziel: Der Renderer lehnte ihn mit zusammengelegten Farben
  ab.
- **`/heroicmap compact` bleibt,** wie es ist. Es braucht keine Stufe in
  der Config.

## Folgen

- `repack-offen.json` und ihr Feld `ziel` gehören zur Schnittstelle zwischen
  Renderer und Plugin. Name und Feld ändern sich nicht still.
- Ob ein Baum ohnehin einen vollen Lauf braucht, weiss das Plugin nur aus
  seinem letzten Update oder vollen Lauf seit dem Start des Servers. Die
  Zeile `Packung` nennt nach einem Neustart `repack`, bis ein Update an dem
  Baum endet; der Befehl verlangt so lange erst das Update.
- Wie lange das Umpacken eines grossen Baums dauert, ist nicht gemessen.
  Doku und CHANGELOG nennen keine Zahl.
- Wer von einem älteren Plugin zurückkommt, stellt die Stufe mit `repack`
  wieder her, siehe [Konfiguration](../konfiguration.md), „Kein Zurück auf
  ein älteres Plugin“.

## Verworfen

- **Beim vollen Lauf als einzigem Weg bleiben:** Stunden an CPU und jede
  Kachel neu gezeichnet, wo das Umpacken reicht.
- **Das Ziel am Befehl,** etwa `repack <ordner> <stufe>`: Danach wichen
  Baum und Config ab, und der Status riete zum Zurückstellen.
- **Den Zeichenstand selbst vergleichen,** um ohne einen Lauf zu wissen,
  ob ein Baum voll neu muss: Ob ein Stand zu ihm passt, weiss nur der
  Renderer, je Look und mit jedem Release anders.
- **Im Takt fortsetzen:** Nach `cancel` liefe das Umpacken mit dem
  nächsten Takt wieder an.
- **Die Datei nicht lesen** und nur dem Fehler des Renderers folgen: Ein
  halb umgepackter Baum hätte eine grüne Ampel.
- **`compact` in `repack` aufgehen lassen:** `compact` packt ohne Stufe in
  der Config nach; mit `repack` müsste der Betreiber sie erst eintragen.
