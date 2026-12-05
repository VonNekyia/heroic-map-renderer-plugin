package com.nekyia.heroicmap;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Die Läufe des Renderers: einer zur Zeit, darin je Baum ein Kindprozess, nacheinander.
 * Siehe docs/laeufe.md.
 */
final class Laeufe {

    /**
     * {@code VERDICHTEN}: --compact-tree, ein fertiger Baum kompakt nachgepackt. {@code UMPACKEN}: --repack, ein
     * fertiger Baum ohne Welt auf die Stufe aus config.yml gebracht.
     */
    enum Art { VOLL, UPDATE, VERDICHTEN, UMPACKEN }

    /**
     * Wie ein Baum auf die Stufe kommt, die config.yml will: {@code repack} sagt, ob /heroicmap repack es kann,
     * {@code ziel} nennt dann die Stufe für --quality; {@code satz} steht in Status und Ampel.
     */
    record Umstellen(boolean repack, String ziel, String satz) {}

    /** Ein Aufruf des Renderers für einen Baum; ein leiser schreibt nichts ins Log, wenn er nichts zeichnet. */
    record Auftrag(String baum, List<String> befehl, boolean leise) {}

    /** Der letzte Aufruf eines Baums, für den Status. */
    private record Letzter(String name, Instant ende, Duration dauer, String ausgang) {}

    private static final byte[] MAGIE = "HMRSTAND".getBytes(StandardCharsets.US_ASCII);
    /** Was ein abgebrochener Lauf neben stand.bin liegen lässt; liegt eins, ruht ein Baum nicht. */
    static final List<String> OFFEN = List.of("gebiet-offen.bin", "stand-neu.bin", "stand-neu-liegen.bin");
    /** Liegt im Baum, solange ein Umpacken nicht fertig ist; darin sein Ziel. Siehe docs/laeufe.md, „Umpacken“. */
    static final String UMPACKEN_OFFEN = "repack-offen.json";
    /** So viel vor dem Beginn des letzten Laufs zählt eine Datei noch als neu: FAT speichert die Zeit auf 2 s. */
    static final Duration TOLERANZ = Duration.ofSeconds(2);
    private static final String ABGEBROCHEN = "abgebrochen";
    private static final String NICHTS = "nichts zu zeichnen";
    private static final String GEZEICHNET = "Kacheln gezeichnet";
    private static final String VERDICHTET = "verdichtet";
    /** {@code GESCHAETZT}: --estimate, nichts gezeichnet. Siehe docs/einrichten.md, „Schätzen“. */
    private static final String GESCHAETZT = "geschätzt";
    private static final String UMGEPACKT = "umgepackt";
    private static final String BODEN = "Boden geschrieben";
    /** Die Zeile, mit der der Renderer ein Update ohne Änderung meldet. */
    private static final Pattern NICHTS_ZEILE = Pattern.compile("Update:\\s+nichts zu zeichnen");

    private final Konfiguration konf;
    private final Logger log;
    private final Path pidDatei;
    /** Der Cache des Client-Jars im Datenordner, nie unter tiles: Der Server lieferte ihn sonst aus. */
    private final Path cache;
    /** Hinweise aus dem Plan, jeder einmal je Start; der Zeitplan fragt alle paar Minuten. */
    private final Set<String> gemeldet = ConcurrentHashMap.newKeySet();
    /** Die Bäume, vor deren Update seit dem Start schon ein --heights stand; je Start einmal. */
    private final Set<String> bodenGeplant = ConcurrentHashMap.newKeySet();

    // Geschützt durch this.
    private Thread faden;
    private Process prozess;
    private String laeuft;
    private LocalTime seit;
    /** Wann der Takt zuletzt jeden Baum ruhen liess; null, sobald wieder einer lief. */
    private LocalTime leerlauf;
    private boolean abgebrochen;
    private final Map<String, Letzter> letzte = new LinkedHashMap<>();
    private final Map<String, Instant> erfolgreich = new LinkedHashMap<>();
    /** Je Baum der Ausgang seines letzten Updates oder vollen Laufs seit dem Start; nur sie prüfen seinen Stand. */
    private final Map<String, String> gelesen = new LinkedHashMap<>();

    /** Laufen nach jedem Baum, dessen Prozess fertig wurde, auch ohne Änderung, im Faden des Laufs. */
    private final List<Runnable> nachLauf = new CopyOnWriteArrayList<>();

    private volatile String letzteZeile = "";
    /** Die Zeile estimate des laufenden Aufrufs, und wer sie am Ende des Laufs bekommt; beides null ohne Schätzung. */
    private volatile String schaetzung;
    private java.util.function.BiConsumer<String, String> nachSchaetzung;
    private volatile String fortschritt = "";
    /** Die Zeile „Error: …“ des laufenden Prozesses ohne das Wort davor; null ohne. */
    private volatile String fehler;

    /** Der Lader von musl; das Linux-Binär braucht glibc. */
    static final Path MUSL = Path.of("/lib/ld-musl-x86_64.so.1");

    /** Tests setzen einen eigenen. */
    Path musl = MUSL;
    /** Das Pack von Nexo, nur mit renderer.nexo; Tests setzen ein eigenes. */
    Nexo nexo;
    /**
     * Die Datei der Gebiete mit eigener Stufe für --quality-areas, auf dem Stand der Ebenen; null ohne. Das Plugin
     * setzt sie, Tests eine eigene. Siehe docs/qualitaet.md, „Was ein Lauf bekommt“.
     */
    Supplier<Path> gebiete = () -> null;

    /** {@code daten} ist der Datenordner des Plugins, mit der PID-Datei und dem Cache des Client-Jars. */
    Laeufe(Konfiguration konf, Logger log, Path daten) {
        this.konf = konf;
        this.log = log;
        this.pidDatei = daten.resolve("renderer.pid");
        this.cache = daten.resolve("client-jar");
        // Ohne Bäume rendert dieser Server nicht; ein Pack bräuchte niemand. Siehe docs/konfiguration.md, „Nexo“.
        boolean ohneBaeume = konf.baeume().isEmpty();
        if (konf.nexo() && ohneBaeume) {
            log.info("renderer.nexo gilt hier nicht: Ohne Bäume rendert dieser Server nichts");
        }
        this.nexo = konf.nexo() && !ohneBaeume ? new Nexo(Path.of("").toAbsolutePath(), daten.resolve("nexo"), log) : null;
    }

    /** Startet einen Lauf über alle Bäume und sagt, was geschah. */
    synchronized String starte(Art art) {
        return starte(art, null);
    }

    /** Wie oben; mit {@code nur} nur für den Baum in diesem Ordner. Siehe docs/laeufe.md, „Befehle“. */
    synchronized String starte(Art art, String nur) {
        if (faden != null) {
            return "Es läuft schon: " + laeuft;
        }
        if (nur != null && !ordner().contains(nur)) {
            return "Keinen Baum " + nur + " in config.yml, nur " + String.join(", ", ordner());
        }
        markiere();
        if (art == Art.UMPACKEN) {
            var gruende = new ArrayList<String>();
            List<Auftrag> umpacken = planeUmpacken(nur, gruende);
            if (!umpacken.isEmpty()) {
                starte("Umpacken", umpacken);
            }
            return antwortUmpacken(umpacken, konf.baeume(), gruende);
        }
        List<Auftrag> auftraege = plane(art, nur);
        if (auftraege.isEmpty()) {
            return "Kein Baum zu rendern, Gründe im Log.";
        }
        return starte(switch (art) {
            case VOLL -> "Voller Lauf";
            case UPDATE -> "Update";
            case VERDICHTEN -> "Nachverdichten";
            case UMPACKEN -> "Umpacken";
        }, auftraege);
    }

    /**
     * Ticks bis zum ersten Takt: frühestens nach {@code minuten}, dann auf dem nächsten Tick ≡ 600 mod 1200, also eine
     * halbe Minute neben den Saves der Chunks, die mit dem Server luden. Siehe docs/laeufe.md, „Zeitplan“.
     */
    static long ersterTakt(int jetzt, int minuten) {
        long ziel = jetzt + minuten * 1200L;
        return ziel - jetzt + Math.floorMod(600 - ziel, 1200);
    }

    /** Das Update des Zeitplans: ohne die Bäume, die ruhen. Siehe docs/laeufe.md, „Zeitplan“. */
    synchronized String starteImTakt() {
        if (faden != null) {
            return "Es läuft schon: " + laeuft;
        }
        markiere();
        List<Auftrag> auftraege = plane(Art.UPDATE, null, true);
        if (auftraege.isEmpty()) {
            // Fehlt nur ein voller Lauf, steht das schon im Log; übersprungen heisst: einer ruhte.
            if (konf.baeume().stream().anyMatch(b -> ruht(b, konf.kacheln().resolve(b.ordner())))) {
                leerlauf = LocalTime.now().truncatedTo(ChronoUnit.SECONDS);
            }
            return "Kein Baum zu rendern.";
        }
        return starte("Update", auftraege);
    }

    /**
     * Schätzt einen vollen Lauf des Baums mit --estimate, eingereiht wie ein Lauf und darum nie neben einem. Gibt
     * null, wenn die Schätzung läuft, sonst den Grund. {@code fertig} bekommt am Ende die Zeile estimate und den
     * Ausgang; die Zeile ist null, wenn es keine gab. Siehe docs/einrichten.md, „Schätzen“.
     */
    String schaetze(Konfiguration.Baum baum, java.util.function.BiConsumer<String, String> fertig) {
        return schaetze(baum.ordner(), schaetzung(baum), fertig);
    }

    /** Der Aufruf der Schätzung. Ohne --quality-areas: Der Renderer schätzt ohne Gebiete. */
    List<String> schaetzung(Konfiguration.Baum baum) {
        var b = new ArrayList<>(befehl(baum, Art.VOLL, false));
        b.add("--estimate");
        return b;
    }

    /** Wie oben mit dem fertigen Aufruf. */
    synchronized String schaetze(String ordner, List<String> befehl, java.util.function.BiConsumer<String, String> fertig) {
        if (faden != null) {
            return "Es läuft schon: " + laeuft;
        }
        nachSchaetzung = fertig;
        starte(SCHAETZUNG, List.of(new Auftrag(ordner, befehl, false)));
        return null;
    }

    /** Arbeitet die Aufträge nacheinander in einem eigenen Faden ab. */
    synchronized String starte(String name, List<Auftrag> auftraege) {
        if (faden != null) {
            return "Es läuft schon: " + laeuft;
        }
        abgebrochen = false;
        leerlauf = null;
        laeuft = name;
        seit = LocalTime.now().truncatedTo(ChronoUnit.SECONDS);
        faden = Thread.ofPlatform().name("HeroicMap-Lauf").daemon().start(() -> arbeite(name, auftraege));
        return name + " gestartet, die Ausgabe steht im Log.";
    }

    /** Die Ordner der Bäume aus config.yml, wie render sie nimmt. */
    List<String> ordner() {
        return konf.baeume().stream().map(Konfiguration.Baum::ordner).toList();
    }

    /** Je Baum ein Aufruf; was nicht geht, steht im Log. Siehe docs/laeufe.md, „Fortsetzen“. */
    List<Auftrag> plane(Art art) {
        return plane(art, null);
    }

    /** Wie oben; mit {@code nur} nur für den Baum in diesem Ordner. */
    List<Auftrag> plane(Art art, String nur) {
        return plane(art, nur, false);
    }

    /** Wie oben; mit {@code imTakt} ohne die Bäume, die ruhen. */
    List<Auftrag> plane(Art art, String nur, boolean imTakt) {
        if (art == Art.UMPACKEN) {
            var gruende = new ArrayList<String>();
            List<Auftrag> umpacken = planeUmpacken(nur, gruende);
            gruende.forEach(this::hinweis);
            return umpacken;
        }
        List<Auftrag> auftraege = new ArrayList<>();
        Path datei = art == Art.VERDICHTEN ? null : gebiete.get();
        for (Konfiguration.Baum baum : konf.baeume()) {
            if (nur != null && !baum.ordner().equals(nur)) {
                continue;
            }
            Path ordner = konf.kacheln().resolve(baum.ordner());
            if (art == Art.VERDICHTEN) {
                // Ohne map.json null; eine Liste aus List.of nimmt kein null.
                String stufe = stufe(ordner);
                int rang = stufe == null ? -1 : Konfiguration.STUFEN.indexOf(stufe);
                if (rang >= 0 && rang < Konfiguration.STUFEN.indexOf("maximal_compact")) {
                    // --compact-tree lehnt einen Baum unter maximal_compact ab: Er packt schon kompakt.
                    hinweis(baum.ordner() + ": packt mit " + stufe + " schon kompakt, /heroicmap compact lässt ihn aus");
                } else if (Files.exists(ordner.resolve("map.json"))) {
                    auftraege.add(new Auftrag(baum.ordner(), verdichten(baum, ordner), false));
                } else {
                    hinweis(baum.ordner() + ": noch kein Baum zum Nachverdichten, erst /heroicmap render");
                }
                continue;
            }
            Art angefangen = angefangen(ordner);
            boolean resume;
            if (art == Art.VOLL) {
                resume = angefangen == Art.VOLL;
            } else if (angefangen == Art.VOLL) {
                hinweis(baum.ordner() + ": ein voller Lauf ist abgebrochen, /heroicmap render setzt ihn fort");
                continue;
            } else if (angefangen == Art.UPDATE) {
                resume = true;
            } else if (Files.exists(ordner.resolve("stand.bin"))) {
                resume = false;
            } else {
                hinweis(baum.ordner() + ": noch kein voller Lauf, erst /heroicmap render");
                continue;
            }
            if (imTakt && ruht(baum, ordner)) {
                continue;
            }
            // Ein Update lässt map.json ohne ground, wie sie ist. Siehe docs/laeufe.md, „Boden ohne Laub“.
            if (art == Art.UPDATE && ohneBoden(ordner) && bodenGeplant.add(baum.ordner())) {
                auftraege.add(new Auftrag(baum.ordner(), boden(ordner), false));
            }
            List<String> b = befehl(baum, art, resume);
            // Nicht an einem fortgesetzten vollen Lauf: Nennt die Datei inzwischen andere Gebiete, setzte der Renderer
            // nicht fort und zeichnete von vorn. Siehe docs/qualitaet.md, „Was ein Lauf bekommt“.
            if (datei != null && !(art == Art.VOLL && resume)) {
                b.addAll(List.of("--quality-areas", datei.toString()));
            }
            auftraege.add(new Auftrag(baum.ordner(), b, art == Art.UPDATE));
        }
        return auftraege;
    }

    /**
     * Je Baum, den /heroicmap repack umpackt, ein Aufruf; für jeden anderen ein Satz in {@code gruende}. Ein Baum, der
     * ohnehin einen vollen Lauf braucht, einer mit einem abgebrochenen Lauf und einer, dessen Stand seit dem Start
     * kein Lauf prüfte, bleiben aus.
     * Siehe docs/laeufe.md, „Umpacken“.
     */
    List<Auftrag> planeUmpacken(String nur, List<String> gruende) {
        List<Auftrag> auftraege = new ArrayList<>();
        for (Konfiguration.Baum baum : konf.baeume()) {
            String o = baum.ordner();
            if (nur != null && !o.equals(nur)) {
                continue;
            }
            Path ordner = konf.kacheln().resolve(o);
            String stufe = stufe(ordner);
            String offen = umpackenOffen(ordner);
            Umstellen u = umstellen(baum, stufe, offen, vollNoetig(o));
            if (stufe == null) {
                gruende.add(o + ": noch kein Baum zum Umpacken, erst /heroicmap render");
            } else if (u == null) {
                gruende.add(o + ": packt " + stufe + ", config.yml will nichts anderes");
            } else if (!u.repack()) {
                gruende.add(o + ": packt " + stufe + ", " + u.satz());
            } else if (Stream.concat(OFFEN.stream(), Stream.of("gebiete-neu.json")).anyMatch(n -> Files.exists(ordner.resolve(n)))) {
                // Der Renderer lehnte ihn ab: Ein abgebrochener Lauf kann andere Gebiete und einen halben Stand haben.
                gruende.add(o + ": ein Lauf ist nicht fertig, erst "
                        + (angefangen(ordner) == Art.VOLL ? "/heroicmap render " + o : "/heroicmap update"));
            } else if (offen == null && !geprueft(o)) {
                // Nach einem Neustart sagt erst ein Update, ob der Baum ohnehin einen vollen Lauf braucht. Ein offenes
                // Umpacken war schon geprüft.
                gruende.add(o + ": seit dem Start wurde noch kein Lauf fertig, erst /heroicmap update");
            } else {
                auftraege.add(new Auftrag(o, umpacken(baum, ordner, u.ziel()), false));
            }
        }
        return auftraege;
    }

    /**
     * Die Antwort auf /heroicmap repack: die Bäume mit ihrem Ziel, bei Bäumen zum Download in derselben Zeile der
     * Hinweis auf den Mod, darunter je ausgelassenem Baum sein Satz.
     */
    static String antwortUmpacken(List<Auftrag> auftraege, List<Konfiguration.Baum> baeume, List<String> gruende) {
        var zeilen = new ArrayList<String>();
        if (auftraege.isEmpty()) {
            zeilen.add("Kein Baum umzupacken.");
        } else {
            var geplant = auftraege.stream().map(Auftrag::baum).toList();
            var download = baeume.stream().filter(Konfiguration.Baum::download).map(Konfiguration.Baum::ordner)
                    .filter(geplant::contains).toList();
            var ziele = auftraege.stream().map(a -> a.baum() + " nach " + a.befehl().get(a.befehl().indexOf("--quality") + 1)).toList();
            zeilen.add("Umpacken gestartet, die Ausgabe steht im Log: " + String.join(", ", ziele) + "." + (download.isEmpty() ? ""
                    : " Danach lädt jeder Spieler mit dem Mod " + String.join(", ", download) + " einmal ganz neu."));
        }
        gruende.forEach(g -> zeilen.add("Ausgelassen: " + g));
        return String.join("\n", zeilen);
    }

    /**
     * Legt die leere Datei nur-download in den Ordner jedes Baums mit {@code web: false} und entfernt
     * sie bei den übrigen; so folgt die Platte der Konfiguration. Siehe docs/webserver.md, „Nur zum Download“.
     */
    void markiere() {
        for (Konfiguration.Baum baum : konf.baeume()) {
            Path marke = konf.kacheln().resolve(baum.ordner()).resolve("nur-download");
            try {
                if (baum.web()) {
                    Files.deleteIfExists(marke);
                } else if (!Files.exists(marke)) {
                    Files.createDirectories(marke.getParent());
                    Files.createFile(marke);
                }
            } catch (IOException e) {
                log.log(Level.WARNING, "Marke " + marke + " nicht gesetzt oder entfernt", e);
            }
        }
    }

    private void hinweis(String text) {
        if (gemeldet.add(text)) {
            log.info(text);
        }
    }

    /** Die Schalter des Renderers für einen Baum. */
    List<String> befehl(Konfiguration.Baum baum, Art art, boolean resume) {
        List<String> b = new ArrayList<>(List.of(konf.renderer().toString(), "--world", konf.welt().toString()));
        b.addAll(quellen());
        b.addAll(List.of("--tiles", konf.kacheln().toString()));
        // --flat geht nicht mit --camera und --direction. Siehe docs/konfiguration.md, „Bäume“.
        b.addAll(baum.flat() ? List.of("--flat") : List.of("--camera", baum.kamera(), "--direction", baum.richtung()));
        if (baum.scale() != null) {
            b.addAll(List.of("--scale", baum.scale().toString()));
        }
        if (baum.cinematic()) {
            b.add("--cinematic");
        }
        if (baum.relief() != null) {
            b.addAll(List.of("--relief", baum.relief()));
        }
        b.addAll(List.of("--gpu", konf.grafikkarte() ? "auto" : "off"));
        // Hinter dem Server: niedrigste Priorität. Siehe docs/laeufe.md, „Der Kindprozess“.
        b.addAll(List.of("--threads", Integer.toString(threads(art)), "--low-priority", "--progress", "json"));
        // Bei jedem Lauf, sonst entfernt der Renderer das Manifest. Siehe docs/laeufe.md, „Der Kindprozess“.
        if (baum.download()) {
            b.add("--manifest");
        }
        // Nur volle Läufe nennen die Stufe: Der Baum merkt sie sich, Updates packen wie er und brechen so nie an ihr
        // ab. Nie beide Schalter, der Renderer lehnt sie zusammen ab. Siehe docs/laeufe.md, „Stufe“.
        if (art == Art.VOLL && baum.stufe() != null) {
            b.addAll(List.of("--quality", baum.stufe()));
        } else if (art == Art.VOLL && konf.kompakt()) {
            b.add("--compact");
        }
        if (art == Art.UPDATE) {
            b.add("--update");
        }
        if (resume) {
            b.add("--resume");
        }
        return b;
    }

    /** Assets, Daten, Cache und das Client-Jar, für jeden Lauf und für --banners gleich. */
    List<String> quellen() {
        var b = new ArrayList<String>();
        konf.assets().forEach(p -> b.addAll(List.of("--assets", p.toString())));
        konf.daten().forEach(p -> b.addAll(List.of("--data", p.toString())));
        // Immer: Darin legt der Renderer auch die Datapacks der Welt ab. Siehe docs/konfiguration.md, „Client-Jar“.
        b.addAll(List.of("--cache-dir", cache.toString()));
        // Nur mit Zustimmung des Betreibers. Siehe docs/konfiguration.md, „Client-Jar“.
        if (konf.clientJar().zugestimmt()) {
            b.add("--download-client-jar");
            if (!konf.clientJar().version().isEmpty()) {
                b.addAll(List.of("--client-version", konf.clientJar().version()));
            }
        }
        return b;
    }

    /**
     * Threads je Art: Updates wenige, volle Läufe und Nachverdichten eigene, 0 = alle Kerne. Siehe docs/laeufe.md,
     * „Der Kindprozess“.
     */
    int threads(Art art) {
        if (art == Art.UPDATE) {
            return konf.threads();
        }
        return konf.vollThreads() == 0 ? Runtime.getRuntime().availableProcessors() : konf.vollThreads();
    }

    /**
     * Nachverdichten mit --compact-tree, mit Threads wie ein voller Lauf und niedrigster Priorität; ohne
     * --manifest entfernte der Renderer das Manifest. Siehe docs/laeufe.md, „Kompakt“.
     */
    List<String> verdichten(Konfiguration.Baum baum, Path ordner) {
        List<String> b = new ArrayList<>(List.of(konf.renderer().toString(), "--compact-tree", ordner.toString(),
                "--threads", Integer.toString(threads(Art.VERDICHTEN)), "--low-priority"));
        if (baum.download()) {
            b.add("--manifest");
        }
        return b;
    }

    /**
     * Umpacken mit --repack auf die Stufe {@code ziel}, ohne Welt und Assets, sonst wie {@link #verdichten}.
     * Siehe docs/laeufe.md, „Umpacken“.
     */
    List<String> umpacken(Konfiguration.Baum baum, Path ordner, String ziel) {
        List<String> b = new ArrayList<>(List.of(konf.renderer().toString(), "--repack", ordner.toString(), "--quality", ziel,
                "--threads", Integer.toString(threads(Art.UMPACKEN)), "--low-priority"));
        if (baum.download()) {
            b.add("--manifest");
        }
        return b;
    }

    /**
     * Höhen, Boden ohne Laub und Felder mit --heights, ohne Kacheln; liest die ganze Welt, daher mit Threads wie
     * ein voller Lauf. Siehe docs/laeufe.md, „Boden ohne Laub“.
     */
    List<String> boden(Path ordner) {
        return List.of(konf.renderer().toString(), "--world", konf.welt().toString(), "--heights", ordner.toString(),
                "--threads", Integer.toString(threads(Art.VOLL)), "--low-priority");
    }

    /** Ob die map.json des Baums lesbar ist und den Boden nicht nennt. */
    static boolean ohneBoden(Path ordner) {
        try {
            return !JsonParser.parseString(Files.readString(ordner.resolve("map.json"))).getAsJsonObject().has("ground");
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /**
     * Die Stufe eines Baums aus seiner map.json, gelesen wie der Renderer: {@code quality}, sonst mit
     * {@code "compact": true} maximal_compact, sonst maximal; null ohne lesbare map.json. Siehe docs/laeufe.md, „Stufe“.
     */
    static String stufe(Path ordner) {
        try {
            var j = JsonParser.parseString(Files.readString(ordner.resolve("map.json"))).getAsJsonObject();
            if (j.get("quality") instanceof JsonPrimitive q && q.isString()) {
                return q.getAsString();
            }
            return j.has("compact") && j.get("compact").getAsBoolean() ? "maximal_compact" : "maximal";
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * Das Ziel eines Umpackens, das nicht fertig ist, aus repack-offen.json im Baum: leer, wenn es nicht lesbar ist,
     * null ohne die Datei. Siehe docs/laeufe.md, „Umpacken“.
     */
    static String umpackenOffen(Path ordner) {
        Path datei = ordner.resolve(UMPACKEN_OFFEN);
        if (!Files.exists(datei)) {
            return null;
        }
        try {
            return JsonParser.parseString(Files.readString(datei)).getAsJsonObject().get("ziel") instanceof JsonPrimitive z
                    && z.isString() ? z.getAsString() : "";
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    /**
     * Was zu tun ist, wenn ein Baum mit {@code stufe} packt und config.yml eine andere will oder ein Umpacken nicht
     * fertig ist; sonst null. {@code offen} kommt aus {@link #umpackenOffen}. Von maximal und maximal_compact aus
     * stellt /heroicmap repack um, sonst nur ein voller Lauf; ebenso, wenn der Baum ihn mit {@code vollNoetig}
     * ohnehin braucht oder ein offenes Umpacken ein anderes Ziel hat. Bei einem Baum zum Download steht in derselben
     * Zeile, dass danach jeder Spieler mit dem Mod neu lädt. Siehe docs/laeufe.md, „Umpacken“.
     */
    static Umstellen umstellen(Konfiguration.Baum baum, String stufe, String offen, boolean vollNoetig) {
        String will = baum.stufe();
        boolean anders = will != null && !will.equals(stufe);
        if (stufe == null || offen == null && !anders) {
            return null;
        }
        // Ein offenes Umpacken setzt der Renderer nur mit seinem eigenen Ziel fort.
        boolean fort = offen != null && (will == null || offen.isEmpty() || offen.equals(will));
        boolean repack = !vollNoetig && (offen != null ? fort
                : Konfiguration.STUFEN.indexOf(stufe) >= Konfiguration.STUFEN.indexOf("maximal_compact"));
        // Ohne Stufe in config.yml kommt das Ziel aus der Datei; ist sie nicht lesbar, nennt es map.json schon.
        String ziel = will != null ? will : offen == null || offen.isEmpty() ? stufe : offen;
        var teile = new ArrayList<String>();
        if (offen != null) {
            teile.add("Umpacken" + (fort ? "" : " nach " + offen) + " nicht fertig");
        }
        if (anders) {
            teile.add("config will " + will);
        }
        String o = baum.ordner();
        String weg = !repack ? "/heroicmap render " + o + (anders ? " stellt um und" : "") + " zeichnet jede Kachel neu"
                : offen != null ? "/heroicmap repack " + o + " setzt fort"
                : "/heroicmap repack " + o + " stellt um, ohne die Welt neu zu zeichnen";
        return new Umstellen(repack, ziel, String.join(", ", teile) + ": " + weg
                + (baum.download() ? "; danach lädt jeder Spieler mit dem Mod die Karte einmal ganz neu" : ""));
    }

    /**
     * Endete das letzte Update oder der letzte volle Lauf des Baums seit dem Start damit, dass erst ein voller Lauf
     * nötig ist, siehe {@link #kurz}?
     */
    private synchronized boolean vollNoetig(String ordner) {
        String ausgang = gelesen.get(ordner);
        return ausgang != null && ausgang.contains(": erst /heroicmap render ");
    }

    /** Wurde das letzte Update oder der letzte volle Lauf des Baums seit dem Start fertig? Dann passt sein Stand zum Renderer. */
    private synchronized boolean geprueft(String ordner) {
        String ausgang = gelesen.get(ordner);
        return GEZEICHNET.equals(ausgang) || NICHTS.equals(ausgang);
    }

    /**
     * Ruht der Baum im Takt: Er hatte seit dem Start einen fertigen Lauf, seit dessen Beginn schrieb niemand in
     * region/ oder datapacks/ der Welt oder in die Datei der Gebiete, die sein nächster Lauf bekäme, und im Ordner
     * des Baums liegt nichts Offenes. Der Beginn, nicht das Ende:
     * Der Renderer liest die Stempel der Regionen am Anfang des Laufs, was danach kam, kennt sein Stand nicht.
     * Siehe docs/laeufe.md, „Zeitplan“.
     */
    boolean ruht(Konfiguration.Baum baum, Path ordner) {
        Instant seit;
        synchronized (this) {
            seit = erfolgreich.get(baum.ordner());
        }
        if (seit == null || OFFEN.stream().anyMatch(n -> Files.exists(ordner.resolve(n)))) {
            return false;
        }
        // Mit Relief auch Schicht und Rest: Ein Update ohne Änderung schreibt deren fehlendes Manifest ohne Marke des Baums.
        var manifeste = baum.relief() == null ? List.of(ordner) : List.of(ordner, ordner.resolve("relief"), ordner.resolve("relief/rest"));
        if (baum.download() && manifeste.stream().anyMatch(m -> !Files.exists(m.resolve("manifest")) || mitOffenemManifest(m))) {
            return false;
        }
        var grenze = FileTime.from(seit.minus(TOLERANZ));
        // Andere Gebiete setzt erst ein Update um, auch wenn niemand baut. Nicht lesbar zählt als neu, wie in neuIn.
        Path datei = gebiete.get();
        try {
            if (datei != null && Files.getLastModifiedTime(datei).compareTo(grenze) >= 0) {
                return false;
            }
        } catch (IOException e) {
            return false;
        }
        List<Path> regionen = regionen().stream().filter(Files::isDirectory).toList();
        // Ohne Ordner mit Regionen sähe der Takt nie eine Änderung; dann lieber jedes Mal zeichnen.
        return !regionen.isEmpty() && regionen.stream().noneMatch(r -> neuIn(r, grenze)) && !neuIn(wurzel().resolve("datapacks"), grenze);
    }

    private Path wurzel() {
        return wurzel(konf.welt());
    }

    /** Die Wurzel der Welt: über dimensions/<ns>/<name>, wenn {@code w} eine Dimension ist, sonst {@code w}. */
    static Path wurzel(Path w) {
        int n = w.getNameCount();
        return n >= 3 && w.getName(n - 3).toString().equals("dimensions") ? w.getParent().getParent().getParent() : w;
    }

    /**
     * Die Ordner mit den Regionen der Dimension des Baums. An der Wurzel die Oberwelt in beiden Ablagen: vor 26.1
     * region/, ab 26.1 dimensions/minecraft/overworld/region/. Siehe docs/laeufe.md, „Zeitplan“.
     */
    private List<Path> regionen() {
        return regionen(konf.welt());
    }

    /** Wie {@link #regionen()} für die Welt {@code w}. */
    static List<Path> regionen(Path w) {
        return w.equals(wurzel(w)) ? List.of(w.resolve("region"), w.resolve("dimensions/minecraft/overworld/region")) : List.of(w.resolve("region"));
    }

    /** Je Baum der Ausgang seines letzten Laufs seit dem Start, für die Ampeln. Siehe docs/ampeln.md. */
    synchronized Map<String, String> ausgaenge() {
        var aus = new LinkedHashMap<String, String>();
        letzte.forEach((baum, l) -> aus.put(baum, l.ausgang()));
        return aus;
    }

    /**
     * Hat unter {@code ordner} etwas eine Zeit ab {@code grenze}? Die Zeit kommt je Datei von ihr selbst, nicht aus der
     * Liste des Ordners: Unter Windows bleibt dort die Zeit einer offenen Datei stehen, und Paper hält Regionen offen.
     * Siehe docs/laeufe.md, „Zeitplan“. Geprüft wird auch der Ordner selbst; dessen Zeit ändert sich nur mit einer
     * neuen oder gelöschten Datei, das ist vorsichtiger. Nicht lesbar zählt als ja: lieber einmal zu viel zeichnen.
     */
    static boolean neuIn(Path ordner, FileTime grenze) {
        if (!Files.isDirectory(ordner)) {
            return false;
        }
        try (Stream<Path> alle = Files.walk(ordner)) {
            return alle.anyMatch(p -> zeit(p).compareTo(grenze) >= 0);
        } catch (IOException | UncheckedIOException e) {
            return true;
        }
    }

    private static FileTime zeit(Path p) {
        try {
            return Files.getLastModifiedTime(p);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Liegt eine Marke manifest-offen-… eines Laufs, der das Manifest nicht fertig schrieb? */
    private static boolean mitOffenemManifest(Path ordner) {
        try (Stream<Path> alle = Files.list(ordner)) {
            return alle.anyMatch(p -> p.getFileName().toString().startsWith("manifest-offen-"));
        } catch (IOException e) {
            return true;
        }
    }

    /**
     * Die Art des abgebrochenen Laufs aus dem Kopf von stand-neu.bin, Fassung 1 oder 2, sonst null.
     * Siehe docs/laeufe.md, „Fortsetzen“.
     */
    static Art angefangen(Path ordner) {
        byte[] kopf;
        try (InputStream in = Files.newInputStream(ordner.resolve("stand-neu.bin"))) {
            kopf = in.readNBytes(13);
        } catch (IOException e) {
            return null;
        }
        if (kopf.length < 13
                || !Arrays.equals(kopf, 0, 8, MAGIE, 0, 8)
                || !List.of(1, 2).contains(ByteBuffer.wrap(kopf, 8, 4).order(ByteOrder.LITTLE_ENDIAN).getInt())) {
            return null;
        }
        return switch (kopf[12]) {
            case 0 -> Art.VOLL;
            case 1 -> Art.UPDATE;
            default -> null;
        };
    }

    /**
     * Was läuft, und je Baum Dauer und Ausgang seines letzten Aufrufs.
     * Siehe docs/laeufe.md, „Status“.
     */
    synchronized String status() {
        var text = new StringBuilder();
        if (faden == null) {
            text.append(letzte.isEmpty() ? "Kein Lauf seit dem Start." : "Kein Lauf.");
            if (leerlauf != null) {
                text.append(" Update übersprungen um ").append(leerlauf).append(": keine Region neu.");
            }
        } else {
            String pid = prozess != null ? ", PID " + prozess.pid() : "";
            text.append("Läuft seit ").append(seit).append(": ").append(laeuft).append(pid).append(". ")
                    .append(fortschritt.isEmpty() ? "Letzte Zeile: " + letzteZeile.strip() : fortschritt);
        }
        var packung = new ArrayList<String>();
        for (var baum : konf.baeume()) {
            Path ordner = konf.kacheln().resolve(baum.ordner());
            String p = stufe(ordner);
            if (p != null) {
                Umstellen u = umstellen(baum, p, umpackenOffen(ordner), vollNoetig(baum.ordner()));
                // Der Renderer packt einen bestehenden schnellen Baum mit --compact weiter schnell.
                packung.add(baum.ordner() + " " + p + (u != null ? ", " + u.satz()
                        : p.equals("maximal") && baum.stufe() == null && konf.kompakt()
                                ? ", renderer.compact gilt nur für einen neuen Baum, /heroicmap compact packt ihn nach" : ""));
            }
        }
        if (!packung.isEmpty()) {
            text.append("\nPackung: ").append(String.join("; ", packung));
        }
        var jetzt = Instant.now();
        letzte.forEach((baum, l) -> text.append('\n').append(baum).append(", zuletzt ").append(l.name())
                .append(" vor ").append(dauer(Duration.between(l.ende(), jetzt))).append(": ")
                .append(dauer(l.dauer())).append(", ").append(l.ausgang()));
        return text.toString();
    }

    /** Der Name des Laufs, der nur schätzt. */
    private static final String SCHAETZUNG = "Schätzung";
    /** Was der Status für die Zeile estimate zeigt. */
    static final String SCHAETZUNG_FERTIG = "Schätzung fertig";

    /** Eine Dauer für den Status: unter einer Minute mit einer Nachkommastelle, sonst in min oder h. */
    static String dauer(Duration d) {
        long s = d.toSeconds();
        if (s < 60) {
            return String.format(Locale.GERMAN, "%.1f s", d.toMillis() / 1000.0);
        }
        return s < 3600 ? s / 60 + " min " + s % 60 + " s" : s / 3600 + " h " + s % 3600 / 60 + " min";
    }

    /** Eins mehr, das nach jedem Baum läuft, siehe {@link #nachLauf}. */
    void nachLauf(Runnable r) {
        nachLauf.add(r);
    }

    /**
     * Beginn des letzten Aufrufs eines Baums, der ihn ganz auf den Stand brachte, seit dem Start.
     * Siehe docs/download.md, „Was die Kacheln abdecken“.
     */
    synchronized Optional<Instant> erfolgreichSeit(String baum) {
        return Optional.ofNullable(erfolgreich.get(baum));
    }

    /** Bricht den Lauf ab; false, wenn keiner läuft. */
    synchronized boolean brichAb() {
        if (faden == null) {
            return false;
        }
        abgebrochen = true;
        if (prozess != null) {
            prozess.destroy();
        }
        return true;
    }

    /** Beim Stoppen des Servers: abbrechen und nach 10 s hart beenden. */
    void stoppe() {
        brichAb();
        try {
            if (!warte(10_000)) {
                Process p;
                synchronized (this) {
                    p = prozess;
                }
                if (p != null) {
                    log.warning("Renderer endet nicht, PID " + p.pid() + ", beende ihn hart");
                    p.destroyForcibly();
                }
                warte(5_000);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Wartet höchstens {@code ms} auf das Ende des Laufs; true, wenn keiner mehr läuft. */
    boolean warte(long ms) throws InterruptedException {
        Thread f;
        synchronized (this) {
            f = faden;
        }
        if (f != null) {
            f.join(ms);
        }
        return f == null || !f.isAlive();
    }

    /**
     * Beendet einen Renderer, den ein früherer Start hinterliess, etwa nach einem Absturz.
     * Siehe docs/laeufe.md, „Keine verwaisten Prozesse“.
     */
    void raeumeAuf() {
        raeumeAuf(pidDatei, konf.renderer(), log);
    }

    /** Beendet den Prozess aus {@code pidDatei}, wenn er {@code renderer} ist, und löscht die Datei. */
    static void raeumeAuf(Path pidDatei, Path renderer, Logger log) {
        try {
            if (!Files.exists(pidDatei)) {
                return;
            }
            long pid = Long.parseLong(Files.readString(pidDatei).strip());
            var h = ProcessHandle.of(pid).filter(p -> istRenderer(p, renderer));
            if (h.isPresent()) {
                log.warning("Beende den Renderer eines früheren Starts, PID " + pid);
                h.get().destroyForcibly();
                h.get().onExit().get(10, TimeUnit.SECONDS);
            }
            Files.delete(pidDatei);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.log(Level.WARNING, "PID-Datei " + pidDatei + " nicht ausgewertet", e);
        }
    }

    private static boolean istRenderer(ProcessHandle h, Path renderer) {
        return h.info().command().filter(c -> {
            try {
                return Files.isSameFile(Path.of(c), renderer);
            } catch (IOException e) {
                return false;
            }
        }).isPresent();
    }

    private void arbeite(String name, List<Auftrag> auftraege) {
        List<String> ergebnisse = new ArrayList<>();
        String letzterAusgang = ABGEBROCHEN;
        try {
            // Erst hier, im Faden des Laufs: Auspacken dauert. Ohne Basis aus renderer.assets oder dem Client-Jar
            // zeichnete der Renderer nur das Pack, statt nach der Zustimmung zu fragen. Siehe docs/konfiguration.md, „Nexo“.
            boolean basis = !konf.assets().isEmpty() || konf.clientJar().zugestimmt();
            if (nexo != null && !basis) {
                hinweis("renderer.nexo: ohne renderer.assets und ohne renderer.download-client-jar fehlt die Basis unter dem Pack; "
                        + "die Karte bleibt ohne das Pack von Nexo");
            }
            Path pack = nexo == null || !basis ? null : nexo.bereite();
            for (Auftrag a : auftraege.stream().map(a -> mitPack(a, pack)).toList()) {
                synchronized (this) {
                    laeuft = name + ", Baum " + a.baum();
                }
                List<String> puffer = a.leise() ? new ArrayList<>() : null;
                melde(puffer, name + ", Baum " + a.baum() + ": " + String.join(" ", a.befehl()));
                var start = Instant.now();
                long beginn = System.nanoTime();
                boolean verdichten = a.befehl().contains("--compact-tree");
                String ausgang = fuehreAus(a.befehl(), a.baum(), puffer);
                if (verdichten && ausgang.equals(GEZEICHNET)) {
                    ausgang = VERDICHTET;
                }
                // Wie der Boden: kein Ausgang, der zählt oder die Hooks ruft.
                if (name.equals(SCHAETZUNG) && ausgang.equals(GEZEICHNET)) {
                    ausgang = GESCHAETZT;
                }
                if (a.befehl().contains("--repack") && ausgang.equals(GEZEICHNET)) {
                    ausgang = UMGEPACKT;
                }
                letzterAusgang = ausgang;
                // Kein Ausgang, der zählt oder die Hooks ruft: Keine Kachel ist neu.
                if (a.befehl().contains("--heights") && ausgang.equals(GEZEICHNET)) {
                    ausgang = BODEN;
                }
                var letzter = new Letzter(name, Instant.now(), Duration.ofNanos(System.nanoTime() - beginn), ausgang);
                synchronized (this) {
                    letzte.put(a.baum(), letzter);
                    // Nachverdichten, Umpacken, Boden und Schätzung lesen den Stand nicht.
                    if (!verdichten && !name.equals(SCHAETZUNG) && !a.befehl().contains("--repack")
                            && !a.befehl().contains("--heights")) {
                        gelesen.put(a.baum(), ausgang);
                    }
                    // Ein fortgesetzter Lauf behält Kacheln von vor seinem Beginn, Nachverdichten und Umpacken lesen die
                    // Welt nicht; sie zählen nicht.
                    if ((ausgang.equals(GEZEICHNET) || ausgang.equals(NICHTS)) && !a.befehl().contains("--resume")) {
                        erfolgreich.put(a.baum(), start);
                    }
                }
                // Gleich nach dem Baum, nicht nach allen: sein Manifest kann neu sein, auch nach einem
                // Update ohne Änderung, das ein fehlendes schrieb.
                if (ausgang.equals(GEZEICHNET) || ausgang.equals(NICHTS) || ausgang.equals(VERDICHTET) || ausgang.equals(UMGEPACKT)) {
                    nachLauf.forEach(Runnable::run);
                }
                ergebnisse.add(a.baum() + " " + ausgang);
                if (istAbgebrochen()) {
                    break;
                }
            }
        } finally {
            String ende = name + " bis " + LocalTime.now().truncatedTo(ChronoUnit.SECONDS) + ": " + String.join(", ", ergebnisse);
            java.util.function.BiConsumer<String, String> danach;
            synchronized (this) {
                faden = null;
                prozess = null;
                laeuft = null;
                danach = nachSchaetzung;
                nachSchaetzung = null;
            }
            if (danach != null) {
                danach.accept(schaetzung, letzterAusgang);
            }
            if (!ergebnisse.stream().allMatch(e -> e.endsWith(" " + NICHTS))) {
                log.info(ende);
            }
        }
    }

    /** Ins Log, oder in den Puffer eines leisen Auftrags. */
    private void melde(List<String> puffer, String zeile) {
        if (puffer != null) {
            puffer.add(zeile);
        } else {
            log.info(zeile);
        }
    }

    /**
     * Ein Kindprozess bis zu seinem Ende, und was aus ihm wurde. Er endet auf jedem Weg hier.
     * Mit Puffer kommt seine Ausgabe erst am Ende ins Log, und nur, wenn er etwas zeichnete oder
     * scheiterte. Siehe docs/laeufe.md, „Zeitplan“.
     */
    private String fuehreAus(List<String> befehl, String baum, List<String> puffer) {
        var pb = new ProcessBuilder(befehl).redirectErrorStream(true);
        Process p;
        synchronized (this) {
            if (abgebrochen) {
                return ABGEBROCHEN;
            }
            try {
                p = pb.start();
            } catch (IOException e) {
                String grund = nichtGestartet(e, konf.renderer(), musl);
                log.log(Level.SEVERE, "Renderer nicht gestartet: " + grund, e);
                return "Fehler, nicht gestartet: " + grund;
            }
            prozess = p;
        }
        try {
            Files.createDirectories(pidDatei.getParent());
            Files.writeString(pidDatei, Long.toString(p.pid()));
        } catch (IOException e) {
            log.log(Level.WARNING, "PID-Datei " + pidDatei + " nicht geschrieben", e);
        }
        boolean still = false;
        try {
            lies(p, puffer);
            int code = p.waitFor();
            if (istAbgebrochen()) {
                return ABGEBROCHEN;
            }
            still = code == 0 && puffer != null && puffer.stream().anyMatch(z -> NICHTS_ZEILE.matcher(z).matches());
            // Der Renderer nennt den Schalter in der Zeile nach dem Text der Zustimmung.
            if (code != 0 && letzteZeile.contains("--download-client-jar")) {
                hinweis("Zustimmen zum Client-Jar in config.yml: renderer.download-client-jar: true, siehe docs/konfiguration.md");
            }
            return still ? NICHTS : code == 0 ? GEZEICHNET : "Fehler, Code " + code + (fehler == null ? "" : ": " + kurz(fehler, baum));
        } catch (IOException | RuntimeException e) {
            // Ein abgebrochener Prozess kann die Leitung mitten in einer Zeile schliessen.
            if (istAbgebrochen()) {
                return ABGEBROCHEN;
            }
            log.log(Level.SEVERE, "Ausgabe des Renderers nicht gelesen, er wird beendet", e);
            return "Fehler, Ausgabe nicht gelesen, beendet: " + e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ABGEBROCHEN;
        } finally {
            if (puffer != null && !still) {
                puffer.forEach(log::info);
            }
            beende(p);
            try {
                Files.deleteIfExists(pidDatei);
            } catch (IOException e) {
                log.log(Level.WARNING, "PID-Datei " + pidDatei + " nicht entfernt", e);
            }
        }
    }

    /**
     * Warum der Prozess nicht startete. Unter musl meldet die JVM für ein vorhandenes Binär nur
     * Fehler 2. Siehe docs/laeufe.md, „Der Kindprozess“.
     */
    static String nichtGestartet(IOException e, Path renderer, Path musl) {
        String m = String.valueOf(e.getMessage());
        // Java 25 schreibt ihn unter Linux „error: 2 (“, unter Windows „error=2,“.
        boolean fehler2 = m.contains("error: 2 (") || m.contains("error=2,");
        return fehler2 && Files.exists(renderer) && Files.exists(musl)
                ? "das Linux-Binär braucht glibc, dieses System hat musl (" + musl + "), nötig ist ein Image ohne Alpine"
                : e.getMessage();
    }

    /**
     * Liest die Ausgabe bis zum Ende: den Fortschritt als JSON nur für den Status, alles andere auch
     * ins Log. Siehe docs/laeufe.md, „Der Kindprozess“.
     */
    private void lies(Process p, List<String> puffer) throws IOException {
        fortschritt = "";
        letzteZeile = "";
        fehler = null;
        schaetzung = null;
        try (var r = p.inputReader(StandardCharsets.UTF_8)) {
            for (String z; (z = r.readLine()) != null; ) {
                String f = z.startsWith("{") ? beschreibe(z) : null;
                if (f != null) {
                    if (f.equals(SCHAETZUNG_FERTIG)) {
                        schaetzung = z;
                    }
                    fortschritt = f;
                } else {
                    if (z.startsWith("Error: ")) {
                        fehler = z.substring("Error: ".length()).strip();
                    }
                    letzteZeile = z;
                    melde(puffer, z);
                }
            }
        }
    }

    /** Der Auftrag mit dem Pack von Nexo als letzter Asset-Wurzel; ohne Pack, wie er ist. */
    static Auftrag mitPack(Auftrag a, Path pack) {
        if (pack == null) {
            return a;
        }
        var befehl = new ArrayList<>(a.befehl());
        befehl.addAll(List.of("--assets", pack.toString()));
        return new Auftrag(a.baum(), List.copyOf(befehl), a.leise());
    }

    /**
     * Die Zeile „Error: …“ für den Status; braucht ein Update erst einen vollen Lauf, weil der Stand von einem
     * anderen Build des Renderers oder von anderen Assets oder Daten stammt oder das Relief wechselt, steht dort, was zu tun ist, für genau
     * diesen Baum. Siehe docs/laeufe.md, „Der Kindprozess“.
     */
    static String kurz(String fehler, String baum) {
        if (fehler.contains("stammt von einem anderen Build des Renderers")) {
            return "neuer Renderer: erst /heroicmap render " + baum;
        }
        if (fehler.contains("Das Relief wechselt nur ein voller Lauf")) {
            return "Relief geändert: erst /heroicmap render " + baum;
        }
        return fehler.contains("stammt von anderen Assets oder Daten") ? "neue Assets: erst /heroicmap render " + baum : fehler;
    }

    /**
     * Eine Zeile des Fortschritts als Text für den Status; null, wenn sie kein JSON-Objekt mit
     * {@code phase} ist. Unbekannte Felder und Phasen übergeht sie nicht stumm, sie zeigt sie roh.
     * Siehe docs/laeufe.md, „Status“.
     */
    static String beschreibe(String zeile) {
        JsonObject j;
        try {
            j = JsonParser.parseString(zeile).getAsJsonObject();
            j.get("phase").getAsString();
        } catch (RuntimeException e) {
            return null;
        }
        try {
            String phase = j.get("phase").getAsString();
            return switch (phase) {
                case "prepass" -> j.has("regions")
                        ? "Vorlauf: " + j.get("regions").getAsLong() + "/" + j.get("of").getAsLong() + " Regionen" + rest(j)
                        : "Vorlauf fertig: " + j.get("chunks").getAsLong() + " Chunks, " + j.get("tiles").getAsLong()
                                + " Kacheln zu zeichnen";
                case "base" -> "Basis: " + kacheln(j);
                case "level" -> "Stufe " + j.get("level").getAsInt() + ": " + kacheln(j);
                case "pyramid" -> "Pyramide: Stufe " + j.get("level").getAsInt() + ", " + j.get("tiles").getAsLong() + " Kacheln";
                case "done" -> "fertig nach " + dauer(Duration.ofMillis(Math.round(j.get("s").getAsDouble() * 1000)));
                case "estimate" -> SCHAETZUNG_FERTIG;
                default -> zeile;
            };
        } catch (RuntimeException e) {
            return zeile;
        }
    }

    private static String kacheln(JsonObject j) {
        return j.get("tiles").getAsLong() + "/" + j.get("of").getAsLong() + " Kacheln, "
                + String.format(Locale.GERMAN, "%.1f", j.get("rate").getAsDouble()) + " je s" + rest(j);
    }

    private static String rest(JsonObject j) {
        var eta = j.get("eta_s");
        return eta == null || eta.isJsonNull() ? "" : ", noch " + dauer(Duration.ofSeconds(eta.getAsLong()));
    }

    /** Beendet den Prozess, falls er noch läuft, und wartet auf ihn; nach 10 s hart. */
    private static void beende(Process p) {
        if (!p.isAlive()) {
            return;
        }
        p.destroy();
        try {
            if (!p.waitFor(10, TimeUnit.SECONDS)) {
                p.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }

    private synchronized boolean istAbgebrochen() {
        return abgebrochen;
    }
}
