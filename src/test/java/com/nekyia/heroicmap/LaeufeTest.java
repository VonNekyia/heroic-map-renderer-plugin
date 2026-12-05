package com.nekyia.heroicmap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nekyia.heroicmap.Laeufe.Art;
import com.nekyia.heroicmap.Laeufe.Auftrag;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LaeufeTest {

    private static final Path JAVA = Path.of(ProcessHandle.current().info().command().orElseThrow());
    static final Konfiguration.Download DOWNLOAD = new Konfiguration.Download(10, 5, 20, java.time.LocalTime.MIDNIGHT, 10, "");
    private static final Konfiguration.Baum KARTE = new Konfiguration.Baum("2:1", "se", null, false, false, true);

    @TempDir
    Path tmp;

    private final List<String> log = new CopyOnWriteArrayList<>();
    private Logger logger;

    @BeforeEach
    void logger() {
        logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord r) {
                log.add(r.getMessage());
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        });
    }

    private Konfiguration konf(Path renderer, boolean gpu, List<Konfiguration.Baum> baeume) {
        return konf(renderer, gpu, baeume, Konfiguration.ClientJar.OHNE);
    }

    private Konfiguration konf(Path renderer, boolean gpu, List<Konfiguration.Baum> baeume, Konfiguration.ClientJar clientJar) {
        return new Konfiguration(renderer, tmp.resolve("world"), tmp.resolve("tiles"),
                List.of(tmp.resolve("a1"), tmp.resolve("a2")), List.of(tmp.resolve("d")), gpu, 1, 1, 30, baeume, DOWNLOAD,
                new Konfiguration.Webserver(false, "", "", null, null, "", "", "", 0), clientJar, false);
    }

    private Laeufe laeufe(Konfiguration.Baum... baeume) {
        return new Laeufe(konf(JAVA, false, List.of(baeume)), logger, tmp);
    }

    /** Der falsche Renderer als Kindprozess, direkt über java, ohne Hülle. */
    private static List<String> falscher(String... args) throws Exception {
        var klassen = Path.of(FalscherRenderer.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var b = new ArrayList<>(List.of(JAVA.toString(), "-cp", klassen.toString(), FalscherRenderer.class.getName()));
        b.addAll(List.of(args));
        return b;
    }

    @Test
    void eine_schaetzung_laeuft_wie_ein_lauf_zaehlt_aber_nicht_als_einer() throws Exception {
        var l = laeufe(KARTE);
        var hook = new java.util.concurrent.atomic.AtomicBoolean();
        l.nachLauf(() -> hook.set(true));
        var fertig = new java.util.concurrent.CompletableFuture<String[]>();
        assertEquals(null, l.schaetze("2x1-se", falscher("schaetzung"), (zeile, ausgang) -> fertig.complete(new String[] {zeile, ausgang})));
        // Der Faden des Laufs nennt bald auch den Baum; beides heisst: eingereiht wie ein Lauf, nie neben einem.
        String zweiter = l.schaetze("x", falscher("schaetzung"), (zeile, ausgang) -> hook.set(true));
        assertTrue(String.valueOf(zweiter).startsWith("Es läuft schon: Schätzung"), zweiter);
        var e = fertig.get(30, java.util.concurrent.TimeUnit.SECONDS);
        assertTrue(e[0].startsWith("{\"phase\":\"estimate\",\"chunks\":2398"), e[0]);
        assertEquals("geschätzt", e[1]);
        assertTrue(l.warte(30_000));
        assertTrue(l.status().contains("2x1-se, zuletzt Schätzung"), l::status);
        assertTrue(l.status().contains("geschätzt"), l::status);
        assertFalse(hook.get(), "kein Hook nach dem Lauf, und der zweite Aufruf lief nie");
        assertFalse(l.ruht(KARTE, tmp.resolve("tiles").resolve("2x1-se")), "eine Schätzung ist kein fertiger Lauf");
        // Scheitert sie, gibt es keine Zeile, nur den Ausgang.
        var gescheitert = new java.util.concurrent.CompletableFuture<String[]>();
        assertEquals(null, l.schaetze("2x1-se", falscher("zustimmung"), (zeile, ausgang) -> gescheitert.complete(new String[] {zeile, ausgang})));
        var g = gescheitert.get(30, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(null, g[0]);
        assertTrue(g[1].startsWith("Fehler, Code 1: ohne --assets braucht der Lauf das Client-Jar von Mojang"), g[1]);
        assertEquals("Schätzung fertig", Laeufe.beschreibe("{\"phase\":\"estimate\",\"chunks\":0}"));
    }

    private void warteAufZeile(String text) throws InterruptedException {
        for (int i = 0; i < 3000 && log.stream().noneMatch(z -> z.contains(text)); i++) {
            Thread.sleep(10);
        }
        assertTrue(log.stream().anyMatch(z -> z.contains(text)), () -> "keine Zeile mit " + text + " in " + log);
    }

    private long pid() throws Exception {
        return Long.parseLong(Files.readString(tmp.resolve("renderer.pid")));
    }

    private static boolean lebt(long pid) {
        return ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
    }

    // Prozesse

    @Test
    void ausgabe_landet_im_log_ohne_umgebung_fuer_threads() throws Exception {
        var l = laeufe();
        l.starte("Test", List.of(new Auftrag("a", falscher("exit", "0"), false)));
        assertTrue(l.warte(30_000));
        assertTrue(log.contains("RAYON_NUM_THREADS=" + System.getenv("RAYON_NUM_THREADS")), log::toString);
        assertTrue(log.contains("Höhen:      bereit"), log::toString);
        assertTrue(log.contains("auf stderr"), log::toString);
        assertTrue(log.stream().noneMatch(z -> z.startsWith("{")), log::toString);
        assertTrue(l.status().contains("\na, zuletzt Test vor "), l::status);
        assertTrue(l.status().endsWith(", Kacheln gezeichnet"), l::status);
        assertFalse(Files.exists(tmp.resolve("renderer.pid")));
    }

    @Test
    void fehlercode_steht_im_status_und_der_naechste_baum_laeuft() throws Exception {
        var l = laeufe();
        l.starte("Test", List.of(new Auftrag("a", falscher("exit", "3"), false), new Auftrag("b", falscher("exit", "0"), false)));
        assertTrue(l.warte(30_000));
        assertTrue(l.status().contains(", Fehler, Code 3\nb, zuletzt Test vor "), l::status);
        assertTrue(l.status().endsWith(", Kacheln gezeichnet"), l::status);
    }

    @Test
    void abbruch_beendet_den_prozess_und_die_folgenden_baeume() throws Exception {
        var l = laeufe();
        l.starte("Test", List.of(new Auftrag("a", falscher("sleep"), false), new Auftrag("b", falscher("exit", "0"), false)));
        warteAufZeile("bereit");
        long pid = pid();
        assertTrue(l.brichAb());
        assertTrue(l.warte(10_000));
        assertFalse(lebt(pid));
        assertTrue(l.status().endsWith(", abgebrochen"), l::status);
        assertFalse(l.status().contains("\nb,"), l::status);
        assertFalse(l.brichAb());
    }

    @Test
    void abbruch_vor_dem_ersten_prozess() throws Exception {
        // Meist kommt der Abbruch, bevor der Faden den Prozess startet; dann startet er keinen.
        var l = laeufe();
        l.starte("Test", List.of(new Auftrag("a", falscher("sleep"), false)));
        assertTrue(l.brichAb());
        assertTrue(l.warte(10_000));
        assertTrue(l.status().endsWith(", abgebrochen"), l::status);
        assertFalse(l.status().contains("\nb,"), l::status);
    }

    @Test
    void stoppen_hinterlaesst_keinen_prozess() throws Exception {
        var l = laeufe();
        l.starte("Test", List.of(new Auftrag("a", falscher("sleep"), false)));
        warteAufZeile("bereit");
        long pid = pid();
        l.stoppe();
        assertFalse(lebt(pid));
        assertTrue(l.warte(0));
    }

    @Test
    void nur_ein_lauf_zur_zeit() throws Exception {
        var l = laeufe();
        l.starte("Erster", List.of(new Auftrag("a", falscher("sleep"), false)));
        // Je nachdem, wie weit der Faden schon ist, steht der Baum dabei.
        var antwort = l.starte("Zweiter", List.of(new Auftrag("b", falscher("exit", "0"), false)));
        assertTrue(antwort.startsWith("Es läuft schon: Erster"), antwort);
        for (int i = 0; i < 3000 && !l.status().endsWith("Basis: 200/400 Kacheln, 12,5 je s, noch 16,0 s"); i++) {
            Thread.sleep(10);
        }
        assertTrue(l.status().startsWith("Läuft seit "), l::status);
        assertTrue(l.status().contains(": Erster, Baum a, PID "), l::status);
        assertTrue(l.status().endsWith(", PID " + pid() + ". Basis: 200/400 Kacheln, 12,5 je s, noch 16,0 s"), l::status);
        l.stoppe();
    }

    @Test
    void renderer_der_nicht_startet() throws Exception {
        var l = laeufe();
        l.starte("Test", List.of(new Auftrag("a", List.of(tmp.resolve("fehlt").toString()), false)));
        assertTrue(l.warte(10_000));
        assertTrue(l.status().contains(", Fehler, nicht gestartet: "), l::status);
    }

    @Test
    void lesefehler_beendet_den_prozess() throws Exception {
        // Ein Fehler beim Lesen der Ausgabe, hier aus dem Log, ohne Abbruch.
        long[] pid = {0};
        var kaputt = Logger.getAnonymousLogger();
        kaputt.setUseParentHandlers(false);
        kaputt.addHandler(new Handler() {
            @Override
            public void publish(LogRecord r) {
                if (r.getMessage().contains("bereit")) {
                    try {
                        // Nur der erste Baum: b endet ohnehin selbst.
                        pid[0] = pid[0] == 0 ? pid() : pid[0];
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                    throw new IllegalStateException("Log voll");
                }
                log.add(r.getMessage());
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        });
        var l = new Laeufe(konf(JAVA, false, List.of()), kaputt, tmp);
        l.starte("Test", List.of(new Auftrag("a", falscher("sleep"), false), new Auftrag("b", falscher("exit", "0"), false)));
        assertTrue(l.warte(30_000));
        assertTrue(pid[0] > 0);
        assertFalse(lebt(pid[0]));
        assertTrue(l.status().contains(", Fehler, Ausgabe nicht gelesen, beendet: java.lang.IllegalStateException: Log voll\nb, "),
                l::status);
        assertFalse(Files.exists(tmp.resolve("renderer.pid")));
    }

    @Test
    void leises_update_ohne_aenderung_schreibt_nichts_ins_log() throws Exception {
        var l = laeufe();
        l.starte("Update", List.of(new Auftrag("a", falscher("nichts"), true)));
        assertTrue(l.warte(30_000));
        assertEquals(List.of(), log);
        assertTrue(l.status().endsWith(", nichts zu zeichnen"), l::status);
    }

    @Test
    void leises_update_mit_aenderung_oder_fehler_schreibt_alles() throws Exception {
        var l = laeufe();
        l.starte("Update", List.of(new Auftrag("a", falscher("exit", "0"), true), new Auftrag("b", falscher("exit", "3"), true)));
        assertTrue(l.warte(30_000));
        assertEquals(2, log.stream().filter(z -> z.equals("Höhen:      bereit")).count(), log::toString);
        assertTrue(log.stream().anyMatch(z -> z.startsWith("Update, Baum a: ")), log::toString);
        assertTrue(log.stream().anyMatch(z -> z.endsWith(": a Kacheln gezeichnet, b Fehler, Code 3")), log::toString);
    }

    @Test
    void status_nennt_je_baum_dauer_und_ausgang_aber_das_log_nicht() throws Exception {
        var l = laeufe();
        assertEquals("Kein Lauf seit dem Start.", l.status());
        l.starte("Update", List.of(new Auftrag("a", falscher("nichts"), true), new Auftrag("b", falscher("exit", "3"), true)));
        assertTrue(l.warte(30_000));
        var zeilen = l.status().split("\n");
        assertEquals("Kein Lauf.", zeilen[0]);
        assertTrue(zeilen[1].matches("a, zuletzt Update vor \\d+,\\d s: \\d+,\\d s, nichts zu zeichnen"), zeilen[1]);
        assertTrue(zeilen[2].matches("b, zuletzt Update vor \\d+,\\d s: \\d+,\\d s, Fehler, Code 3"), zeilen[2]);
        assertEquals(3, zeilen.length);
        assertTrue(log.stream().noneMatch(z -> z.contains("zuletzt") || z.matches(".*\\d+,\\d s.*")), log::toString);
    }

    @Test
    void dauer_im_status_ist_die_laufzeit_des_prozesses() throws Exception {
        var l = laeufe();
        l.starte("Test", List.of(new Auftrag("a", falscher("kurz"), false)));
        assertTrue(l.warte(30_000));
        var m = java.util.regex.Pattern.compile(": (\\d+),(\\d) s, Kacheln gezeichnet$").matcher(l.status());
        assertTrue(m.find(), l::status);
        double sekunden = Double.parseDouble(m.group(1) + "." + m.group(2));
        assertTrue(sekunden >= 1.5 && sekunden < 30, l::status);
    }

    @Test
    void erfolgreich_seit_nur_nach_einem_lauf_ohne_resume_der_fertig_wurde() throws Exception {
        var l = laeufe();
        int[] nachLauf = {0};
        l.nachLauf(() -> nachLauf[0]++);
        assertTrue(l.erfolgreichSeit("a").isEmpty());
        var vorher = java.time.Instant.now();
        l.starte("Update", List.of(new Auftrag("a", falscher("nichts"), true), new Auftrag("b", falscher("exit", "3"), true)));
        assertTrue(l.warte(30_000));
        var a = l.erfolgreichSeit("a").orElseThrow();
        assertFalse(a.isBefore(vorher), a::toString);
        assertTrue(l.erfolgreichSeit("b").isEmpty(), "Fehler zählt nicht");
        assertEquals(1, nachLauf[0], "nach a, das ein fehlendes Manifest schreiben kann, nicht nach dem Fehler von b");

        var resume = new ArrayList<>(falscher("exit", "0"));
        resume.add("--resume");
        l.starte("Test", List.of(new Auftrag("a", resume, false), new Auftrag("c", falscher("exit", "0"), false)));
        assertTrue(l.warte(30_000));
        assertEquals(a, l.erfolgreichSeit("a").orElseThrow(), "--resume zählt nicht");
        assertTrue(l.erfolgreichSeit("c").isPresent());
        assertEquals(3, nachLauf[0], "je Baum, der fertig wurde");
    }

    @Test
    void nach_lauf_gleich_nach_dem_baum_nicht_erst_am_ende() throws Exception {
        var l = laeufe();
        var gemeldet = new java.util.concurrent.atomic.AtomicInteger();
        l.nachLauf(gemeldet::incrementAndGet);
        l.starte("Voller Lauf", List.of(new Auftrag("a", falscher("exit", "0"), false), new Auftrag("b", falscher("sleep"), false)));
        for (int i = 0; i < 3000 && !l.status().contains("Baum b, PID"); i++) {
            Thread.sleep(10);
        }
        assertTrue(l.status().contains("Baum b, PID"), l::status);
        assertEquals(1, gemeldet.get(), "a ist fertig, b läuft noch");
        l.stoppe();
        assertEquals(1, gemeldet.get());
    }

    @Test
    void fortschritt_als_json_fuer_den_status() {
        assertEquals("Vorlauf: 1/9 Regionen, noch 0,0 s",
                Laeufe.beschreibe("{\"phase\":\"prepass\",\"regions\":1,\"of\":9,\"rate\":403.2,\"eta_s\":0}"));
        assertEquals("Vorlauf: 0/383 Regionen",
                Laeufe.beschreibe("{\"phase\":\"prepass\",\"regions\":0,\"of\":383,\"rate\":0.0,\"eta_s\":null}"));
        assertEquals("Vorlauf fertig: 2398 Chunks, 324 Kacheln zu zeichnen",
                Laeufe.beschreibe("{\"phase\":\"prepass\",\"chunks\":2398,\"tiles\":324,\"s\":0.2}"));
        assertEquals("Basis: 200/324 Kacheln, 311,3 je s, noch 2 min 5 s",
                Laeufe.beschreibe("{\"phase\":\"base\",\"tiles\":200,\"of\":324,\"rate\":311.3,\"eta_s\":125}"));
        assertEquals("Stufe 8: 81/81 Kacheln, 96,5 je s, noch 0,0 s",
                Laeufe.beschreibe("{\"phase\":\"level\",\"level\":8,\"tiles\":81,\"of\":81,\"rate\":96.5,\"eta_s\":0}"));
        assertEquals("Pyramide: Stufe 7, 25 Kacheln", Laeufe.beschreibe("{\"phase\":\"pyramid\",\"level\":7,\"tiles\":25}"));
        assertEquals("fertig nach 2,6 s", Laeufe.beschreibe("{\"phase\":\"done\",\"tiles\":324,\"s\":2.6}"));
        assertEquals("Basis: 1/2 Kacheln, 1,0 je s, noch 1,0 s",
                Laeufe.beschreibe("{\"phase\":\"base\",\"tiles\":1,\"of\":2,\"rate\":1.0,\"eta_s\":1,\"neu\":true}"),
                "unbekannte Felder übergeht er");
        String fremd = "{\"phase\":\"cinematic\",\"tiles\":1}";
        assertEquals(fremd, Laeufe.beschreibe(fremd), "unbekannte Phase roh");
        String unvollstaendig = "{\"phase\":\"base\",\"tiles\":1}";
        assertEquals(unvollstaendig, Laeufe.beschreibe(unvollstaendig), "fehlendes Feld roh");
        assertNull(Laeufe.beschreibe("{kein json"));
        assertNull(Laeufe.beschreibe("{\"tiles\":1}"));
        assertNull(Laeufe.beschreibe("[1, 2]"));
    }

    @Test
    void unter_musl_nennt_der_start_den_grund() throws Exception {
        Path renderer = Files.createFile(tmp.resolve("renderer"));
        var l = new Laeufe(konf(renderer, false, List.of()), logger, tmp);
        l.musl = Files.createFile(tmp.resolve("ld-musl-x86_64.so.1"));
        // Der Befehl nennt ein fehlendes Binär: Fehler 2 wie unter musl, auf jedem System in seiner Form.
        l.starte("Test", List.of(new Auftrag("a", List.of(tmp.resolve("fehlt").toString()), false)));
        assertTrue(l.warte(10_000));
        assertTrue(l.status().endsWith(", Fehler, nicht gestartet: das Linux-Binär braucht glibc, dieses System hat musl ("
                + l.musl + "), nötig ist ein Image ohne Alpine"), l::status);
        assertTrue(log.stream().anyMatch(z -> z.startsWith("Renderer nicht gestartet: das Linux-Binär braucht glibc")),
                log::toString);
    }

    @Test
    void musl_nur_bei_fehler_2_mit_binaer_und_lader() throws IOException {
        var e = new IOException("Cannot run program \"renderer\": Exec failed, error: 2 (No such file or directory) ");
        Path renderer = Files.createFile(tmp.resolve("renderer"));
        Path musl = tmp.resolve("ld-musl-x86_64.so.1");
        assertEquals(e.getMessage(), Laeufe.nichtGestartet(e, renderer, musl), "ohne musl die Meldung der JVM");
        Files.createFile(musl);
        assertTrue(Laeufe.nichtGestartet(e, renderer, musl).endsWith("nötig ist ein Image ohne Alpine"));
        assertEquals(e.getMessage(), Laeufe.nichtGestartet(e, tmp.resolve("fehlt"), musl), "fehlt das Binär, sagt das die JVM");
        var ohneRecht = new IOException("Cannot run program \"renderer\": Exec failed, error: 13 (Permission denied) ");
        assertEquals(ohneRecht.getMessage(), Laeufe.nichtGestartet(ohneRecht, renderer, musl), "ein anderer Fehler bleibt");
        var keinOrdner = new IOException("Cannot run program \"renderer\": Exec failed, error: 20 (Not a directory) ");
        assertEquals(keinOrdner.getMessage(), Laeufe.nichtGestartet(keinOrdner, renderer, musl), "20 ist nicht 2");
        var alt = new IOException("Cannot run program \"renderer\": error=2, No such file or directory");
        assertTrue(Laeufe.nichtGestartet(alt, renderer, musl).endsWith("nötig ist ein Image ohne Alpine"), "die Form vor Java 25");
        var alt20 = new IOException("Cannot run program \"renderer\": error=20, Not a directory");
        assertEquals(alt20.getMessage(), Laeufe.nichtGestartet(alt20, renderer, musl), "error=20 ist nicht error=2");
        assertNull(Laeufe.nichtGestartet(new IOException(), renderer, musl), "ohne Meldung keine Ausnahme");
        assertEquals("/lib/ld-musl-x86_64.so.1", laeufe().musl.toString().replace('\\', '/'));
    }

    @Test
    void dauer_fuer_den_status() {
        assertEquals("0,7 s", Laeufe.dauer(java.time.Duration.ofMillis(700)));
        assertEquals("59,9 s", Laeufe.dauer(java.time.Duration.ofMillis(59_940)));
        assertEquals("2 min 5 s", Laeufe.dauer(java.time.Duration.ofSeconds(125)));
        assertEquals("2 h 10 min", Laeufe.dauer(java.time.Duration.ofSeconds(7_830)));
    }

    @Test
    void renderer_eines_frueheren_starts_wird_beendet() throws Exception {
        Process alt = new ProcessBuilder(falscher("sleep")).start();
        Files.writeString(tmp.resolve("renderer.pid"), Long.toString(alt.pid()));
        laeufe().raeumeAuf();
        assertTrue(alt.waitFor(10, TimeUnit.SECONDS));
        assertFalse(Files.exists(tmp.resolve("renderer.pid")));
    }

    @Test
    void fremder_prozess_unter_der_pid_bleibt() throws Exception {
        Process fremd = new ProcessBuilder(falscher("sleep")).start();
        try {
            Files.writeString(tmp.resolve("renderer.pid"), Long.toString(fremd.pid()));
            Path anderer = Files.createFile(tmp.resolve("heroic-map-renderer"));
            new Laeufe(konf(anderer, false, List.of()), logger, tmp).raeumeAuf();
            assertTrue(fremd.isAlive());
            assertFalse(Files.exists(tmp.resolve("renderer.pid")));
        } finally {
            fremd.destroyForcibly().waitFor();
        }
    }

    // Planen

    // Kompakt

    private static final Konfiguration.Baum OBEN = new Konfiguration.Baum("top-north", "s", 4, false, true, true);

    /** Wie {@link #konf}, mit renderer.compact und 2 Threads für Updates, 6 für volle Läufe. */
    private Laeufe kompakt(boolean kompakt, Konfiguration.Baum... baeume) {
        var k = konf(JAVA, false, List.of(baeume));
        return new Laeufe(new Konfiguration(k.renderer(), k.welt(), k.kacheln(), k.assets(), k.daten(), false, 2, 6, 30,
                k.baeume(), k.download(), k.webserver(), k.clientJar(), kompakt), logger, tmp);
    }

    @Test
    void volle_laeufe_mit_und_ohne_renderer_compact() throws Exception {
        assertEquals(List.of("--threads", "6", "--low-priority", "--progress", "json", "--compact"),
                ende(kompakt(true, KARTE).plane(Art.VOLL), 6));
        assertFalse(kompakt(false, KARTE).plane(Art.VOLL).getFirst().befehl().contains("--compact"));
        standNeu(1, 0);
        assertEquals(List.of("--compact", "--resume"), ende(kompakt(true, KARTE).plane(Art.VOLL), 2),
                "auch fortgesetzt");
        Files.delete(baum().resolve("stand-neu.bin"));
        Files.createFile(baum().resolve("stand.bin"));
        assertFalse(kompakt(true, KARTE).plane(Art.UPDATE).getFirst().befehl().contains("--compact"),
                "Updates packen wie der Baum");
        assertEquals(List.of("json", "--manifest", "--compact"), ende(kompakt(true, OBEN).plane(Art.VOLL), 3));
    }

    /** Der Baum mit dieser Stufe aus config.yml. */
    private static Konfiguration.Baum mitStufe(Konfiguration.Baum b, String stufe) {
        return new Konfiguration.Baum(b.kamera(), b.richtung(), b.scale(), b.cinematic(), b.download(), b.web(), b.flat(), b.relief(), stufe);
    }

    @Test
    void nur_volle_laeufe_nennen_die_stufe() throws Exception {
        var small = mitStufe(KARTE, "small");
        assertEquals(List.of("--threads", "6", "--low-priority", "--progress", "json", "--quality", "small"),
                ende(kompakt(false, small).plane(Art.VOLL), 7));
        // Nie beide Schalter: Der Renderer lehnt --compact neben --quality ab, die Stufe gewinnt.
        var mitBeiden = kompakt(true, small).plane(Art.VOLL).getFirst().befehl();
        assertTrue(mitBeiden.contains("--quality") && !mitBeiden.contains("--compact"), mitBeiden::toString);
        // Ein Baum mit Stufe neben einem ohne: der eine --quality, der andere wie bisher --compact.
        var plan = kompakt(true, small, OBEN).plane(Art.VOLL);
        assertEquals(List.of("--quality", "small"), ende(plan, 2));
        assertEquals(List.of("--manifest", "--compact"), plan.get(1).befehl().subList(plan.get(1).befehl().size() - 2, plan.get(1).befehl().size()));
        standNeu(1, 0);
        assertEquals(List.of("--quality", "small", "--resume"), ende(kompakt(false, small).plane(Art.VOLL), 3), "auch fortgesetzt");
        Files.delete(baum().resolve("stand-neu.bin"));
        Files.createFile(baum().resolve("stand.bin"));
        var update = kompakt(true, small).plane(Art.UPDATE).getFirst().befehl();
        assertTrue(update.contains("--update") && !update.contains("--quality") && !update.contains("--compact"),
                "ein Update packt wie der Baum und bricht so nie an der Stufe ab: " + update);
    }

    @Test
    void die_stufe_eines_baums_aus_map_json() throws Exception {
        assertNull(Laeufe.stufe(baum()), "ohne map.json ein neuer Baum");
        for (var fall : java.util.Map.of("{\"quality\":\"good\",\"compact\":true}", "good", "{\"quality\":\"maximal\"}", "maximal",
                "{\"compact\":true}", "maximal_compact", "{\"compact\":false}", "maximal", "{\"minZoom\":0}", "maximal").entrySet()) {
            Files.writeString(baum().resolve("map.json"), fall.getKey());
            assertEquals(fall.getValue(), Laeufe.stufe(baum()), fall.getKey());
        }
        Files.writeString(baum().resolve("map.json"), "kaputt");
        assertNull(Laeufe.stufe(baum()));
    }

    private static final String NEU_LADEN = "; danach lädt jeder Spieler mit dem Mod die Karte einmal ganz neu";

    @Test
    void der_weg_auf_die_stufe_aus_der_config() {
        var good = mitStufe(KARTE, "good");
        assertNull(Laeufe.umstellen(KARTE, "maximal", null, false), "ohne Stufe in der Config weicht nichts ab");
        assertNull(Laeufe.umstellen(good, "good", null, false));
        assertNull(Laeufe.umstellen(good, null, null, false), "ein neuer Baum");
        assertNull(Laeufe.umstellen(good, null, "good", false), "ohne lesbare map.json auch mit der Datei nichts");
        // Von maximal und maximal_compact aus packt repack um, ohne die Welt.
        for (String verlustfrei : List.of("maximal", "maximal_compact")) {
            assertEquals(new Laeufe.Umstellen(true, "good", "config will good: /heroicmap repack 2x1-se stellt um, ohne die Welt neu zu zeichnen"),
                    Laeufe.umstellen(good, verlustfrei, null, false), verlustfrei);
        }
        assertEquals(new Laeufe.Umstellen(true, "maximal", "config will maximal: /heroicmap repack top-north-s stellt um, ohne die Welt neu zu "
                + "zeichnen" + NEU_LADEN), Laeufe.umstellen(mitStufe(OBEN, "maximal"), "maximal_compact", null, false),
                "beim Baum zum Download in derselben Zeile der Hinweis auf den Mod");
        // Von good, small und minimal aus führt nur ein voller Lauf weiter, auch zurück; ebenso von einer unbekannten Stufe.
        for (String stufe : List.of("minimal", "small", "neu")) {
            var u = Laeufe.umstellen(good, stufe, null, false);
            assertFalse(u.repack(), stufe);
            assertEquals("config will good: /heroicmap render 2x1-se stellt um und zeichnet jede Kachel neu", u.satz(), stufe);
        }
        assertEquals("config will small: /heroicmap render top-north-s stellt um und zeichnet jede Kachel neu" + NEU_LADEN,
                Laeufe.umstellen(mitStufe(OBEN, "small"), "good", null, false).satz());
        // Braucht der Baum ohnehin einen vollen Lauf, stellt der gleich mit um.
        var voll = Laeufe.umstellen(good, "maximal", null, true);
        assertFalse(voll.repack());
        assertEquals("config will good: /heroicmap render 2x1-se stellt um und zeichnet jede Kachel neu", voll.satz());
    }

    @Test
    void ein_umpacken_das_nicht_fertig_ist() throws Exception {
        assertNull(Laeufe.umpackenOffen(baum()), "ohne die Datei");
        Path datei = baum().resolve("repack-offen.json");
        Files.writeString(datei, "{\"quelle\":\"maximal\",\"ziel\":\"good\",\"beginn\":1}");
        assertEquals("good", Laeufe.umpackenOffen(baum()));
        for (String kaputt : List.of("kaputt", "{}", "{\"ziel\":4}", "[]")) {
            Files.writeString(datei, kaputt);
            assertEquals("", Laeufe.umpackenOffen(baum()), kaputt);
        }
        var good = mitStufe(KARTE, "good");
        String fort = "Umpacken nicht fertig: /heroicmap repack 2x1-se setzt fort";
        // map.json nennt das Ziel schon vor der ersten Kachel: Ohne die Datei sähe der Baum fertig aus.
        assertEquals(new Laeufe.Umstellen(true, "good", fort), Laeufe.umstellen(good, "good", "good", false));
        assertEquals(new Laeufe.Umstellen(true, "small", fort), Laeufe.umstellen(KARTE, "small", "small", false),
                "ohne Stufe in der Config kommt das Ziel aus der Datei");
        assertEquals(new Laeufe.Umstellen(true, "small", fort), Laeufe.umstellen(KARTE, "maximal", "small", false),
                "auch wenn map.json noch die Quelle nennt");
        assertEquals(new Laeufe.Umstellen(true, "good", "Umpacken nicht fertig, config will good: /heroicmap repack 2x1-se setzt fort"),
                Laeufe.umstellen(good, "maximal", "good", false), "endete zwischen den beiden Dateien");
        assertEquals("Umpacken nicht fertig: /heroicmap repack top-north-s setzt fort" + NEU_LADEN,
                Laeufe.umstellen(mitStufe(OBEN, "good"), "good", "good", false).satz(), "beim Baum zum Download mit dem Hinweis");
        // Nicht lesbar: weiter mit repack, das Ziel aus der Config, sonst aus map.json.
        assertEquals(new Laeufe.Umstellen(true, "good", fort), Laeufe.umstellen(KARTE, "good", "", false));
        assertEquals(new Laeufe.Umstellen(true, "small", "Umpacken nicht fertig, config will small: /heroicmap repack 2x1-se setzt fort"),
                Laeufe.umstellen(mitStufe(KARTE, "small"), "good", "", false));
        // Ein anderes Ziel als die Config lehnt der Renderer ab: nur ein voller Lauf.
        var anders = Laeufe.umstellen(mitStufe(KARTE, "small"), "good", "good", false);
        assertFalse(anders.repack());
        assertEquals("Umpacken nach good nicht fertig, config will small: /heroicmap render 2x1-se stellt um und zeichnet jede Kachel neu",
                anders.satz());
        assertEquals("Umpacken nach small nicht fertig: /heroicmap render 2x1-se zeichnet jede Kachel neu",
                Laeufe.umstellen(good, "good", "small", false).satz(), "ein voller Lauf schrieb seine Stufe und räumte die Datei nicht weg");
        var voll = Laeufe.umstellen(good, "good", "good", true);
        assertFalse(voll.repack(), "braucht der Baum ohnehin einen vollen Lauf, setzt repack nicht fort");
        assertEquals("Umpacken nicht fertig: /heroicmap render 2x1-se zeichnet jede Kachel neu", voll.satz());
    }

    @Test
    void umpacken_je_baum_auf_die_stufe_der_config() throws Exception {
        var l = kompakt(false, mitStufe(KARTE, "good"), mitStufe(OBEN, "small"));
        assertEquals(List.of(), l.plane(Art.UMPACKEN));
        assertEquals(List.of("2x1-se: noch kein Baum zum Umpacken, erst /heroicmap render",
                "top-north-s: noch kein Baum zum Umpacken, erst /heroicmap render"), log);
        Files.writeString(baum().resolve("map.json"), "{}");
        Path oben = Files.createDirectories(tmp.resolve("tiles/top-north-s"));
        Files.writeString(oben.resolve("map.json"), "{\"compact\":true}");
        // Nach dem Start weiss das Plugin nicht, ob ein Baum ohnehin einen vollen Lauf braucht: Das sagt erst ein Update.
        var gruende = new ArrayList<String>();
        assertEquals(List.of(), l.planeUmpacken(null, gruende));
        assertEquals(List.of("2x1-se: seit dem Start wurde noch kein Lauf fertig, erst /heroicmap update", "top-north-s: seit dem Start wurde noch kein Lauf fertig, erst /heroicmap update"), gruende);
        // Nachverdichten liest den Stand nicht, und ein Update mit einem Fehler wurde nicht fertig.
        var verdichten = new ArrayList<>(falscher("exit", "0"));
        verdichten.add("--compact-tree");
        for (var befehl : List.of(verdichten, falscher("exit", "1"))) {
            l.starte("Lauf", List.of(new Auftrag("2x1-se", befehl, false)));
            assertTrue(l.warte(30_000));
            assertEquals(List.of(), l.planeUmpacken("2x1-se", new ArrayList<>()), befehl.toString());
        }
        // Fertig heisst: ohne Änderung oder mit gezeichneten Kacheln.
        fertig(l, KARTE);
        l.starte("Update", List.of(new Auftrag("top-north-s", falscher("exit", "0"), false)));
        assertTrue(l.warte(30_000));
        assertTrue(l.status().endsWith(", Kacheln gezeichnet"), l::status);
        var plan = l.plane(Art.UMPACKEN);
        assertEquals(2, plan.size());
        assertEquals(List.of(JAVA.toString(), "--repack", baum().toString(), "--quality", "good", "--threads", "6", "--low-priority"),
                plan.get(0).befehl(), "Threads wie ein voller Lauf, ohne Welt, Assets, --progress und --quality-areas");
        assertFalse(plan.get(0).leise());
        assertEquals(List.of(JAVA.toString(), "--repack", oben.toString(), "--quality", "small", "--threads", "6", "--low-priority",
                "--manifest"), plan.get(1).befehl(), "sonst entfernte der Renderer das Manifest");
        assertEquals(List.of("top-north-s"), l.plane(Art.UMPACKEN, "top-north-s").stream().map(Auftrag::baum).toList(), "nur der genannte");

        // Was ausbleibt, je mit einem Satz: nichts zu tun, und unter maximal_compact nur ein voller Lauf.
        Files.writeString(baum().resolve("map.json"), "{\"quality\":\"good\"}");
        Files.writeString(oben.resolve("map.json"), "{\"quality\":\"good\"}");
        gruende.clear();
        assertEquals(List.of(), l.planeUmpacken(null, gruende));
        assertEquals(List.of("2x1-se: packt good, config.yml will nichts anderes", "top-north-s: packt good, config will small: /heroicmap render "
                + "top-north-s stellt um und zeichnet jede Kachel neu" + NEU_LADEN), gruende);

        // Ein offenes Umpacken setzt repack fort, mit dem Ziel der Config oder ohne sie mit dem der Datei; auch gleich
        // nach einem Neustart, ohne ein Update davor.
        Files.writeString(baum().resolve("repack-offen.json"), "{\"quelle\":\"maximal\",\"ziel\":\"good\",\"beginn\":1}");
        assertEquals(List.of("--quality", "good"), l.planeUmpacken("2x1-se", new ArrayList<>()).getFirst().befehl().subList(3, 5));
        assertEquals(List.of("--quality", "good"), kompakt(false, KARTE).planeUmpacken(null, new ArrayList<>()).getFirst().befehl().subList(3, 5),
                "ohne Stufe in der Config");
        Files.writeString(baum().resolve("repack-offen.json"), "{\"quelle\":\"maximal\",\"ziel\":\"small\",\"beginn\":1}");
        gruende.clear();
        assertEquals(List.of(), l.planeUmpacken("2x1-se", gruende), "ein anderes Ziel lehnte der Renderer ab");
        assertEquals(List.of("2x1-se: packt good, Umpacken nach small nicht fertig: /heroicmap render 2x1-se zeichnet jede Kachel neu"), gruende);
        Files.delete(baum().resolve("repack-offen.json"));

        // Ein abgebrochener Lauf im Baum: erst der, bei jedem Ziel.
        Files.writeString(baum().resolve("map.json"), "{}");
        for (String offen : List.of("gebiet-offen.bin", "stand-neu-liegen.bin", "gebiete-neu.json")) {
            Path f = Files.writeString(baum().resolve(offen), "");
            gruende.clear();
            assertEquals(List.of(), l.planeUmpacken("2x1-se", gruende), offen);
            assertEquals(List.of("2x1-se: ein Lauf ist nicht fertig, erst /heroicmap update"), gruende, offen);
            Files.delete(f);
        }
        standNeu(1, 0);
        gruende.clear();
        assertEquals(List.of(), l.planeUmpacken("2x1-se", gruende));
        assertEquals(List.of("2x1-se: ein Lauf ist nicht fertig, erst /heroicmap render 2x1-se"), gruende, "ein voller Lauf");
        Files.delete(baum().resolve("stand-neu.bin"));
        assertEquals(1, l.planeUmpacken("2x1-se", gruende).size(), "ohne offenen Lauf wieder");
    }

    @Test
    void ein_baum_der_einen_vollen_lauf_braucht_bekommt_render_statt_repack() throws Exception {
        Files.writeString(baum().resolve("map.json"), "{}");
        var l = kompakt(false, mitStufe(KARTE, "good"));
        fertig(l, KARTE);
        assertEquals(1, l.plane(Art.UMPACKEN).size());
        l.starte("Update", List.of(new Auftrag("2x1-se", falscher("anderer-build"), false)));
        assertTrue(l.warte(30_000));
        assertTrue(l.status().endsWith(", Fehler, Code 1: neuer Renderer: erst /heroicmap render 2x1-se"), l::status);
        // Der volle Lauf stellt die Stufe gleich mit um; repack davor packte jede Kachel um, die er danach neu zeichnet.
        String satz = "config will good: /heroicmap render 2x1-se stellt um und zeichnet jede Kachel neu";
        assertTrue(l.status().contains("\nPackung: 2x1-se maximal, " + satz + "\n"), l::status);
        var gruende = new ArrayList<String>();
        assertEquals(List.of(), l.planeUmpacken(null, gruende));
        assertEquals(List.of("2x1-se: packt maximal, " + satz), gruende);
        assertEquals("Kein Baum umzupacken.\nAusgelassen: 2x1-se: packt maximal, " + satz, l.starte(Art.UMPACKEN));
        // Ein Nachverdichten danach verdeckt es nicht: Es liest den Stand nicht.
        var verdichten = new ArrayList<>(falscher("exit", "0"));
        verdichten.add("--compact-tree");
        l.starte("Nachverdichten", List.of(new Auftrag("2x1-se", verdichten, false)));
        assertTrue(l.warte(30_000));
        assertTrue(l.status().endsWith(", verdichtet"), l::status);
        assertTrue(l.status().contains("\nPackung: 2x1-se maximal, " + satz + "\n"), l::status);
        // Eine Schätzung danach auch nicht.
        assertEquals(null, l.schaetze("2x1-se", falscher("schaetzung"), (zeile, ausgang) -> { }));
        assertTrue(l.warte(30_000));
        assertTrue(l.status().endsWith(", geschätzt"), l::status);
        assertTrue(l.status().contains("\nPackung: 2x1-se maximal, " + satz + "\n"), l::status);
        // Nach einem Neustart weiss das Plugin es nicht mehr. Dann packt repack erst nach einem Update um, das es wieder sagt.
        var neu = kompakt(false, mitStufe(KARTE, "good"));
        assertEquals("Kein Baum umzupacken.\nAusgelassen: 2x1-se: seit dem Start wurde noch kein Lauf fertig, erst /heroicmap update", neu.starte(Art.UMPACKEN));
        assertEquals("Kein Lauf seit dem Start.\nPackung: 2x1-se maximal, config will good: /heroicmap repack 2x1-se stellt um, "
                + "ohne die Welt neu zu zeichnen", neu.status(), "die Zeile nennt vor dem ersten Lauf weiter repack");
    }

    @Test
    void die_antwort_auf_repack_nennt_baeume_ziele_und_den_mod() throws Exception {
        var karte = mitStufe(KARTE, "good");
        var oben = mitStufe(OBEN, "small");
        var a = new Auftrag("2x1-se", List.of("r", "--repack", "x", "--quality", "good"), false);
        var b = new Auftrag("top-north-s", List.of("r", "--repack", "y", "--quality", "small", "--manifest"), false);
        assertEquals("Umpacken gestartet, die Ausgabe steht im Log: 2x1-se nach good.",
                Laeufe.antwortUmpacken(List.of(a), List.of(karte, oben), List.of()), "ohne Baum zum Download kein Hinweis");
        assertEquals("Umpacken gestartet, die Ausgabe steht im Log: 2x1-se nach good, top-north-s nach small. Danach lädt jeder Spieler mit "
                + "dem Mod top-north-s einmal ganz neu.", Laeufe.antwortUmpacken(List.of(a, b), List.of(karte, oben), List.of()));
        assertEquals("Umpacken gestartet, die Ausgabe steht im Log: top-north-s nach small. Danach lädt jeder Spieler mit dem Mod "
                + "top-north-s einmal ganz neu.\nAusgelassen: 2x1-se: packt good, config.yml will nichts anderes",
                Laeufe.antwortUmpacken(List.of(b), List.of(karte, oben), List.of("2x1-se: packt good, config.yml will nichts anderes")));
        assertEquals("Kein Baum umzupacken.\nAusgelassen: x\nAusgelassen: y", Laeufe.antwortUmpacken(List.of(), List.of(karte), List.of("x", "y")));

        // Der Befehl: ein Lauf wie jeder andere, nie neben einem zweiten.
        var l = kompakt(false, karte, oben);
        assertEquals("Keinen Baum fehlt in config.yml, nur 2x1-se, top-north-s", l.starte(Art.UMPACKEN, "fehlt"));
        Files.writeString(baum().resolve("map.json"), "{}");
        l.starte("Voller Lauf", List.of(new Auftrag("2x1-se", falscher("sleep"), false)));
        assertTrue(l.starte(Art.UMPACKEN).startsWith("Es läuft schon: Voller Lauf"));
        l.stoppe();
        fertig(l, KARTE);
        // Das Binär der Tests ist java und kennt --repack nicht: Der Lauf startet und endet mit einem Fehler.
        assertEquals("Umpacken gestartet, die Ausgabe steht im Log: 2x1-se nach good.\nAusgelassen: top-north-s: noch kein Baum zum "
                + "Umpacken, erst /heroicmap render", l.starte(Art.UMPACKEN));
        assertTrue(l.warte(30_000));
        assertTrue(l.status().contains("\n2x1-se, zuletzt Umpacken vor "), l::status);
    }

    @Test
    void umpacken_liest_das_manifest_neu_zaehlt_aber_nicht_als_stand() throws Exception {
        var l = laeufe();
        int[] nachLauf = {0};
        l.nachLauf(() -> nachLauf[0]++);
        var befehl = new ArrayList<>(falscher("exit", "0"));
        befehl.add("--repack");
        l.starte("Umpacken", List.of(new Auftrag("a", befehl, false)));
        assertTrue(l.warte(30_000));
        assertTrue(l.status().endsWith(", umgepackt"), l::status);
        assertTrue(l.erfolgreichSeit("a").isEmpty(), "die Kacheln decken nicht mehr ab als vorher");
        assertEquals(1, nachLauf[0], "mit --manifest ist das Manifest neu");
    }

    @Test
    void nachverdichten_je_baum_mit_map_json() throws Exception {
        var l = kompakt(false, KARTE, OBEN);
        assertEquals(List.of(), l.plane(Art.VERDICHTEN));
        assertEquals(List.of("2x1-se: noch kein Baum zum Nachverdichten, erst /heroicmap render",
                "top-north-s: noch kein Baum zum Nachverdichten, erst /heroicmap render"), log);
        Files.writeString(baum().resolve("map.json"), "{}");
        Files.createDirectories(tmp.resolve("tiles/top-north-s"));
        Files.writeString(tmp.resolve("tiles/top-north-s/map.json"), "{}");
        var plan = l.plane(Art.VERDICHTEN);
        assertEquals(2, plan.size(), "ohne Feld und mit maximal oder maximal_compact packt compact nach");
        assertEquals(List.of(JAVA.toString(), "--compact-tree", baum().toString(), "--threads", "6", "--low-priority"),
                plan.get(0).befehl(), "Threads wie ein voller Lauf, ohne Welt, Assets und --progress");
        assertFalse(plan.get(0).leise());
        assertEquals(List.of(JAVA.toString(), "--compact-tree", tmp.resolve("tiles/top-north-s").toString(), "--threads", "6",
                "--low-priority", "--manifest"), plan.get(1).befehl(), "sonst entfernte der Renderer das Manifest");
        // Unter maximal_compact packt ein Baum schon kompakt; --compact-tree lehnte ihn ab.
        log.clear();
        Files.writeString(baum().resolve("map.json"), "{\"quality\":\"good\"}");
        Files.writeString(tmp.resolve("tiles/top-north-s/map.json"), "{\"quality\":\"maximal\"}");
        assertEquals(List.of("top-north-s"), l.plane(Art.VERDICHTEN).stream().map(Auftrag::baum).toList());
        assertEquals(List.of("2x1-se: packt mit good schon kompakt, /heroicmap compact lässt ihn aus"), log);
        for (String stufe : List.of("minimal", "small")) {
            Files.writeString(tmp.resolve("tiles/top-north-s/map.json"), "{\"quality\":\"" + stufe + "\"}");
            assertEquals(List.of(), l.plane(Art.VERDICHTEN), stufe);
        }
        Files.writeString(baum().resolve("map.json"), "{\"quality\":\"maximal_compact\",\"compact\":true}");
        assertEquals(List.of("2x1-se"), l.plane(Art.VERDICHTEN).stream().map(Auftrag::baum).toList(), "setzt ein abgebrochenes fort");
    }

    @Test
    void nachverdichten_nie_neben_einem_lauf_und_cancel() throws Exception {
        Files.writeString(baum().resolve("map.json"), "{}");
        var l = kompakt(false, KARTE);
        l.starte("Voller Lauf", List.of(new Auftrag("2x1-se", falscher("sleep"), false)));
        assertTrue(l.starte(Art.VERDICHTEN).startsWith("Es läuft schon: Voller Lauf"));
        l.stoppe();

        var befehl = new ArrayList<>(falscher("sleep"));
        befehl.addAll(l.plane(Art.VERDICHTEN).getFirst().befehl().subList(1, 6));
        assertEquals("Nachverdichten gestartet, die Ausgabe steht im Log.",
                l.starte("Nachverdichten", List.of(new Auftrag("2x1-se", befehl, false))));
        assertTrue(l.starte(Art.UPDATE).startsWith("Es läuft schon: Nachverdichten"));
        assertTrue(l.starte(Art.VERDICHTEN).startsWith("Es läuft schon: Nachverdichten"));
        warteAufZeile("bereit");
        assertTrue(l.brichAb());
        assertTrue(l.warte(10_000));
        assertTrue(l.status().endsWith(", abgebrochen"), l::status);
        assertEquals(1, l.plane(Art.VERDICHTEN).size(), "ein neuer Aufruf setzt fort");
    }

    @Test
    void nachverdichten_liest_das_manifest_neu_zaehlt_aber_nicht_als_stand() throws Exception {
        var l = laeufe();
        int[] nachLauf = {0};
        l.nachLauf(() -> nachLauf[0]++);
        var befehl = new ArrayList<>(falscher("exit", "0"));
        befehl.add("--compact-tree");
        l.starte("Nachverdichten", List.of(new Auftrag("a", befehl, false)));
        assertTrue(l.warte(30_000));
        assertTrue(l.status().endsWith(", verdichtet"), l::status);
        assertTrue(l.erfolgreichSeit("a").isEmpty(), "die Kacheln decken nicht mehr ab als vorher");
        assertEquals(1, nachLauf[0], "mit --manifest ist das Manifest neu");
    }

    @Test
    void boden_einmal_je_start_vor_dem_update_eines_baums_ohne_ground() throws Exception {
        var l = kompakt(false, KARTE, OBEN);
        Files.createFile(baum().resolve("stand.bin"));
        assertEquals(1, l.plane(Art.UPDATE).size(), "ohne map.json nicht; OBEN ohne vollen Lauf");
        Files.writeString(baum().resolve("map.json"), "{\"heights\":\"../heights/{x}.{z}.bin\"}");
        var plan = l.plane(Art.UPDATE);
        assertEquals(List.of("2x1-se", "2x1-se"), plan.stream().map(Auftrag::baum).toList());
        assertEquals(List.of(JAVA.toString(), "--world", tmp.resolve("world").toString(), "--heights", baum().toString(),
                "--threads", "6", "--low-priority"), plan.getFirst().befehl(), "Threads wie ein voller Lauf");
        assertFalse(plan.getFirst().leise(), "einmal, also ins Log");
        assertTrue(plan.get(1).befehl().contains("--update"));
        assertEquals(1, l.plane(Art.UPDATE).size(), "je Start einmal, auch wenn ground noch fehlt");
        assertEquals(2, kompakt(false, KARTE).plane(Art.UPDATE).size(), "nach einem Neustart wieder");
        assertTrue(kompakt(false, KARTE).plane(Art.VOLL).stream().noneMatch(a -> a.befehl().contains("--heights")),
                "ein voller Lauf setzt ground selbst");
        Files.writeString(baum().resolve("map.json"), "{\"ground\":\"../ground/{x}.{z}.bin\"}");
        assertEquals(1, kompakt(false, KARTE).plane(Art.UPDATE).size(), "mit ground nicht");
        Files.writeString(baum().resolve("map.json"), "kaputt");
        assertEquals(1, kompakt(false, KARTE).plane(Art.UPDATE).size(), "unlesbar nicht");
    }

    @Test
    void boden_zaehlt_nicht_als_stand_und_ruft_keine_hooks() throws Exception {
        var l = laeufe();
        int[] nachLauf = {0};
        l.nachLauf(() -> nachLauf[0]++);
        var befehl = new ArrayList<>(falscher("exit", "0"));
        befehl.add("--heights");
        l.starte("Update", List.of(new Auftrag("a", befehl, false)));
        assertTrue(l.warte(30_000));
        assertTrue(l.status().endsWith(", Boden geschrieben"), l::status);
        assertTrue(l.erfolgreichSeit("a").isEmpty(), "keine Kachel ist neu");
        assertEquals(0, nachLauf[0], "weder Banner noch Kanal");
    }

    @Test
    void status_nennt_die_packung() throws Exception {
        assertEquals("Kein Lauf seit dem Start.", kompakt(false, KARTE, OBEN).status(), "ohne map.json nichts");
        Files.writeString(baum().resolve("map.json"), "{\"minZoom\":0}");
        Files.createDirectories(tmp.resolve("tiles/top-north-s"));
        Files.writeString(tmp.resolve("tiles/top-north-s/map.json"), "{\"minZoom\":0,\"compact\":true}");
        assertEquals("Kein Lauf seit dem Start.\nPackung: 2x1-se maximal; top-north-s maximal_compact",
                kompakt(false, KARTE, OBEN).status());
        assertEquals("Kein Lauf seit dem Start.\nPackung: 2x1-se maximal, renderer.compact gilt nur für einen neuen Baum, "
                + "/heroicmap compact packt ihn nach; top-north-s maximal_compact", kompakt(true, KARTE, OBEN).status());
        // Mit einer Stufe in config.yml: Stimmt sie, steht nur sie da; weicht sie ab, der Befehl, und beim Baum zum
        // Download in derselben Zeile der Hinweis auf den Mod.
        Files.writeString(baum().resolve("map.json"), "{\"quality\":\"good\"}");
        assertEquals("Kein Lauf seit dem Start.\nPackung: 2x1-se good; top-north-s maximal_compact, config will good: /heroicmap repack "
                + "top-north-s stellt um, ohne die Welt neu zu zeichnen; danach lädt jeder Spieler mit dem Mod die Karte einmal ganz neu",
                kompakt(true, mitStufe(KARTE, "good"), mitStufe(OBEN, "good")).status());
        // Ein Umpacken, das nicht fertig ist: map.json nennt das Ziel schon, die Datei im Baum sagt es.
        Path offen = Files.writeString(baum().resolve("repack-offen.json"), "{\"quelle\":\"maximal\",\"ziel\":\"good\",\"beginn\":1}");
        assertEquals("Kein Lauf seit dem Start.\nPackung: 2x1-se good, Umpacken nicht fertig: /heroicmap repack 2x1-se setzt fort",
                kompakt(false, mitStufe(KARTE, "good")).status());
        assertEquals("Kein Lauf seit dem Start.\nPackung: 2x1-se good, Umpacken nach good nicht fertig, config will small: /heroicmap render "
                + "2x1-se stellt um und zeichnet jede Kachel neu", kompakt(false, mitStufe(KARTE, "small")).status());
        Files.delete(offen);
        // Mit einer eigenen Stufe zählt renderer.compact für den Baum nicht, auch der Hinweis darauf entfällt.
        Files.writeString(baum().resolve("map.json"), "{\"minZoom\":0}");
        assertEquals("Kein Lauf seit dem Start.\nPackung: 2x1-se maximal", kompakt(true, mitStufe(KARTE, "maximal")).status());
        Files.writeString(baum().resolve("map.json"), "kaputt");
        assertEquals("Kein Lauf seit dem Start.\nPackung: top-north-s maximal_compact", kompakt(false, KARTE, OBEN).status());
    }

    private Path baum() throws Exception {
        return Files.createDirectories(tmp.resolve("tiles").resolve("2x1-se"));
    }

    private void standNeu(int fassung, int art) throws Exception {
        var kopf = ByteBuffer.allocate(33).order(ByteOrder.LITTLE_ENDIAN)
                .put("HMRSTAND".getBytes(StandardCharsets.US_ASCII)).putInt(fassung).put((byte) art);
        Files.write(baum().resolve("stand-neu.bin"), kopf.array());
    }

    private static List<String> ende(List<Auftrag> plan, int n) {
        var b = plan.getFirst().befehl();
        return b.subList(b.size() - n, b.size());
    }

    @Test
    void baum_zum_download_mit_manifest() throws Exception {
        var oben = new Konfiguration.Baum("top-north", "s", 4, false, true, true);
        assertEquals(List.of("json", "--manifest"), ende(laeufe(oben).plane(Art.VOLL), 2));
        Files.createDirectories(tmp.resolve("tiles/top-north-s"));
        Files.createFile(tmp.resolve("tiles/top-north-s/stand.bin"));
        assertEquals(List.of("--manifest", "--update"), ende(laeufe(oben).plane(Art.UPDATE), 2));
        assertFalse(laeufe(KARTE).plane(Art.VOLL).getFirst().befehl().contains("--manifest"));
    }

    @Test
    void marke_nur_download_folgt_der_konfiguration() throws Exception {
        var nurDownload = new Konfiguration.Baum("top-north", "s", 4, false, true, false);
        Path marke = tmp.resolve("tiles/top-north-s/nur-download");
        laeufe(nurDownload).markiere();
        assertTrue(Files.isRegularFile(marke), "vor dem ersten Lauf, samt Ordner");
        assertEquals(0, Files.size(marke));
        laeufe(nurDownload).markiere();
        assertTrue(Files.exists(marke), "eine vorhandene bleibt");

        laeufe(new Konfiguration.Baum("top-north", "s", 4, false, true, true)).markiere();
        assertFalse(Files.exists(marke), "web: true entfernt sie");

        assertEquals("Kein Baum zu rendern, Gründe im Log.", laeufe(nurDownload).starte(Art.UPDATE));
        assertTrue(Files.exists(marke), "auch ein Lauf setzt sie, bevor er plant");
    }

    @Test
    void client_jar_nur_mit_zustimmung_und_cache_im_datenordner() {
        var mit = new Laeufe(konf(JAVA, false, List.of(KARTE), new Konfiguration.ClientJar(true, "26.2")), logger, tmp);
        var befehl = mit.plane(Art.VOLL).getFirst().befehl();
        int i = befehl.indexOf("--cache-dir");
        assertEquals(List.of("--cache-dir", tmp.resolve("client-jar").toString(), "--download-client-jar", "--client-version", "26.2"),
                befehl.subList(i, i + 5));
        var ohneVersion = new Laeufe(konf(JAVA, false, List.of(KARTE), new Konfiguration.ClientJar(true, "")), logger, tmp);
        assertFalse(ohneVersion.plane(Art.VOLL).getFirst().befehl().contains("--client-version"));
        // Ohne Zustimmung kein Jar, aber der Cache für die Datapacks der Welt.
        var ohne = laeufe(KARTE).plane(Art.VOLL).getFirst().befehl();
        assertFalse(ohne.contains("--download-client-jar"), "ohne Zustimmung");
        int j = ohne.indexOf("--cache-dir");
        assertTrue(j >= 0, "ohne Zustimmung ohne Cache");
        assertEquals(tmp.resolve("client-jar").toString(), ohne.get(j + 1));
    }

    @Test
    void fehler_des_renderers_steht_im_status() throws Exception {
        var l = laeufe();
        l.starte("Test", List.of(new Auftrag("a", falscher("zustimmung"), false), new Auftrag("b", falscher("zustimmung"), false),
                new Auftrag("c", falscher("exit", "3"), false)));
        assertTrue(l.warte(30_000));
        assertTrue(l.status().contains(", Fehler, Code 1: ohne --assets braucht der Lauf das Client-Jar von Mojang. "
                + "Der Renderer lädt das Client-Jar von Minecraft 26.2 (41,0 MB) von Mojangs Servern"), l::status);
        assertTrue(l.status().contains("Minecraft-EULA an: https://www.minecraft.net/eula\nc, zuletzt"), l::status);
        assertTrue(l.status().endsWith(", Fehler, Code 3"), "ohne Error-Zeile nichts vom Prozess davor: " + l.status());
        assertEquals(1, log.stream().filter(z -> z.startsWith("Zustimmen zum Client-Jar in config.yml")).count(), "einmal je Start");
        assertTrue(log.stream().anyMatch(z -> z.startsWith("Zustimmen mit --download-client-jar")), "die Ausgabe steht im Log");
    }

    @Test
    void update_auf_dem_stand_eines_anderen_builds_nennt_den_vollen_lauf() throws Exception {
        var l = laeufe();
        l.starte("Update", List.of(new Auftrag("a", falscher("anderer-build"), false)));
        assertTrue(l.warte(30_000));
        assertTrue(l.status().endsWith(", Fehler, Code 1: neuer Renderer: erst /heroicmap render a"), l::status);
        assertTrue(log.stream().anyMatch(z -> z.contains("stammt von einem anderen Build des Renderers")),
                "der Text des Renderers steht weiter im Log");
    }

    @Test
    void update_mit_anderen_assets_nennt_den_vollen_lauf() throws Exception {
        var l = laeufe();
        l.starte("Update", List.of(new Auftrag("a", falscher("andere-assets"), false)));
        assertTrue(l.warte(30_000));
        assertTrue(l.status().endsWith(", Fehler, Code 1: neue Assets: erst /heroicmap render a"), l::status);
        assertTrue(log.stream().anyMatch(z -> z.contains("stammt von anderen Assets oder Daten")), "der Text des Renderers steht weiter im Log");
    }

    @Test
    void das_pack_von_nexo_kommt_im_faden_des_laufs_als_letztes_assets_dazu() throws Exception {
        var a = new Auftrag("a", List.of("r", "--assets", "a1", "--assets", "a2", "--data", "d"), true);
        assertEquals(List.of("r", "--assets", "a1", "--assets", "a2", "--data", "d", "--assets", "nexo"),
                Laeufe.mitPack(a, Path.of("nexo")).befehl());
        assertEquals(a, Laeufe.mitPack(a, null), "ohne Pack bleibt der Auftrag");
        // Ein Lauf mit Nexo: der Befehl im Log endet mit dem ausgepackten Pack.
        Files.createDirectories(tmp.resolve("plugins/Nexo"));
        Files.writeString(tmp.resolve("plugins/Nexo/settings.yml"), "Pack:\n  generation:\n    generate_pack: true\n    output_path: pack.zip\n");
        try (var z = new java.util.zip.ZipOutputStream(Files.newOutputStream(tmp.resolve("pack.zip")))) {
            z.putNextEntry(new java.util.zip.ZipEntry("assets/minecraft/blockstates/note_block.json"));
            z.write("{}".getBytes(StandardCharsets.UTF_8));
        }
        var l = laeufe();
        l.nexo = new Nexo(tmp, tmp.resolve("nexo"), logger);
        l.starte("Update", List.of(new Auftrag("a", falscher("exit", "0"), false)));
        assertTrue(l.warte(30_000));
        Path ordner;
        try (var s = Files.list(tmp.resolve("nexo"))) {
            ordner = s.findFirst().orElseThrow();
        }
        assertTrue(log.stream().anyMatch(z -> z.startsWith("Update, Baum a: ") && z.endsWith(" --assets " + ordner)), log::toString);
    }

    @Test
    void ohne_basis_kommt_das_pack_nicht_dazu_und_der_renderer_fragt_weiter_nach_der_zustimmung() throws Exception {
        Files.createDirectories(tmp.resolve("plugins/Nexo"));
        Files.writeString(tmp.resolve("plugins/Nexo/settings.yml"), "Pack:\n  generation:\n    generate_pack: true\n    output_path: pack.zip\n");
        try (var z = new java.util.zip.ZipOutputStream(Files.newOutputStream(tmp.resolve("pack.zip")))) {
            z.putNextEntry(new java.util.zip.ZipEntry("assets/minecraft/blockstates/note_block.json"));
            z.write("{}".getBytes(StandardCharsets.UTF_8));
        }
        var k = konf(JAVA, false, List.of());
        var ohneBasis = new Konfiguration(k.renderer(), k.welt(), k.kacheln(), List.of(), k.daten(), false, 1, 1, 30, List.of(),
                DOWNLOAD, k.webserver(), Konfiguration.ClientJar.OHNE, false, Konfiguration.Karte.OHNE, true);
        var l = new Laeufe(ohneBasis, logger, tmp);
        l.nexo = new Nexo(tmp, tmp.resolve("nexo"), logger);
        l.starte("Update", List.of(new Auftrag("a", falscher("zustimmung"), false)));
        assertTrue(l.warte(30_000));
        assertTrue(l.status().contains("ohne --assets braucht der Lauf das Client-Jar von Mojang"), l::status);
        assertTrue(log.stream().anyMatch(z -> z.startsWith("Update, Baum a: ") && !z.contains("--assets")), log::toString);
        assertTrue(log.stream().anyMatch(z -> z.startsWith("renderer.nexo: ohne renderer.assets und ohne renderer.download-client-jar")), log::toString);
        assertEquals(0, l.nexo.versuche, "ohne Basis packt das Plugin nicht aus");
    }

    @Test
    void ohne_baeume_tut_renderer_nexo_nichts_und_sagt_es_einmal() {
        var k = konf(JAVA, false, List.of());
        var ohneBaeume = new Konfiguration(k.renderer(), k.welt(), k.kacheln(), k.assets(), k.daten(), false, 1, 1, 30, List.of(),
                DOWNLOAD, k.webserver(), k.clientJar(), false, new Konfiguration.Karte("bau", "http://127.0.0.1:8080", ""), true);
        var l = new Laeufe(ohneBaeume, logger, tmp);
        assertNull(l.nexo);
        assertTrue(log.stream().anyMatch(z -> z.equals("renderer.nexo gilt hier nicht: Ohne Bäume rendert dieser Server nichts")), log::toString);
        var mitBaum = new Konfiguration(k.renderer(), k.welt(), k.kacheln(), k.assets(), k.daten(), false, 1, 1, 30, List.of(KARTE),
                DOWNLOAD, k.webserver(), k.clientJar(), false, Konfiguration.Karte.OHNE, true);
        assertTrue(new Laeufe(mitBaum, logger, tmp).nexo != null);
    }

    @Test
    void volle_laeufe_mit_eigenen_threads_updates_mit_wenigen() throws Exception {
        var k = konf(JAVA, false, List.of(KARTE));
        var mitDrei = new Konfiguration(k.renderer(), k.welt(), k.kacheln(), k.assets(), k.daten(), false, 1, 3, 30,
                k.baeume(), k.download(), k.webserver(), k.clientJar(), false);
        assertEquals(List.of("--threads", "3", "--low-priority", "--progress", "json"),
                ende(new Laeufe(mitDrei, logger, tmp).plane(Art.VOLL), 5));
        var alle = new Konfiguration(k.renderer(), k.welt(), k.kacheln(), k.assets(), k.daten(), false, 1, 0, 30,
                k.baeume(), k.download(), k.webserver(), k.clientJar(), false);
        assertEquals(List.of("--threads", Integer.toString(Runtime.getRuntime().availableProcessors()), "--low-priority",
                "--progress", "json"), ende(new Laeufe(alle, logger, tmp).plane(Art.VOLL), 5), "0: alle Kerne");
        Files.createDirectories(tmp.resolve("tiles/2x1-se"));
        Files.createFile(tmp.resolve("tiles/2x1-se/stand.bin"));
        assertEquals(List.of("--threads", "1", "--low-priority", "--progress", "json", "--update"),
                ende(new Laeufe(alle, logger, tmp).plane(Art.UPDATE), 6), "Updates bleiben bei renderer.threads");
    }

    @Test
    void voller_lauf_nennt_alle_schalter() {
        var plan = laeufe(KARTE).plane(Art.VOLL);
        assertEquals(1, plan.size());
        assertEquals("2x1-se", plan.getFirst().baum());
        assertFalse(plan.getFirst().leise());
        assertEquals(List.of(JAVA.toString(),
                "--world", tmp.resolve("world").toString(),
                "--assets", tmp.resolve("a1").toString(),
                "--assets", tmp.resolve("a2").toString(),
                "--data", tmp.resolve("d").toString(),
                "--cache-dir", tmp.resolve("client-jar").toString(),
                "--tiles", tmp.resolve("tiles").toString(),
                "--camera", "2:1", "--direction", "se",
                "--gpu", "off", "--threads", "1", "--low-priority", "--progress", "json"), plan.getFirst().befehl());
    }

    @Test
    void scale_cinematic_und_grafikkarte() {
        var baum = new Konfiguration.Baum("top-north", "s", 4, true, false, true);
        var plan = new Laeufe(konf(JAVA, true, List.of(baum)), logger, tmp).plane(Art.VOLL);
        assertEquals("top-north-s-cinematic", plan.getFirst().baum());
        assertEquals(List.of("--camera", "top-north", "--direction", "s", "--scale", "4", "--cinematic", "--gpu", "auto",
                "--threads", "1", "--low-priority", "--progress", "json"), ende(plan, 14));
    }

    @Test
    void flat_statt_kamera_und_richtung() throws Exception {
        var flat = new Konfiguration.Baum("top-north", "s", null, false, false, true, true);
        var plan = new Laeufe(konf(JAVA, true, List.of(flat)), logger, tmp).plane(Art.VOLL);
        assertEquals("top-north-s-flat", plan.getFirst().baum());
        assertEquals(List.of("--tiles", tmp.resolve("tiles").toString(), "--flat", "--gpu", "auto",
                "--threads", "1", "--low-priority", "--progress", "json"), ende(plan, 10));

        // --compact-tree geht nicht mit --flat, wohl aber mit dem Ordner des Baums.
        Files.createDirectories(tmp.resolve("tiles/top-north-s-flat"));
        Files.writeString(tmp.resolve("tiles/top-north-s-flat/map.json"), "{}");
        assertEquals(List.of(JAVA.toString(), "--compact-tree", tmp.resolve("tiles/top-north-s-flat").toString(),
                "--threads", "6", "--low-priority"), kompakt(false, flat).plane(Art.VERDICHTEN).getFirst().befehl());
    }

    @Test
    void relief_als_schalter_und_ein_wechsel_nennt_den_vollen_lauf() {
        var baum = new Konfiguration.Baum("top-north", "s", 4, false, false, true, false, "shadows");
        var plan = new Laeufe(konf(JAVA, true, List.of(baum)), logger, tmp).plane(Art.VOLL);
        assertEquals("top-north-s", plan.getFirst().baum());
        assertEquals(List.of("--camera", "top-north", "--direction", "s", "--scale", "4", "--relief", "shadows", "--gpu", "auto",
                "--threads", "1", "--low-priority", "--progress", "json"), ende(plan, 15));
        assertEquals("Relief geändert: erst /heroicmap render top-north-s", Laeufe.kurz("Error: kacheln/top-north-s/map.json gehört "
                + "zu einem Baum ohne Relief, dieser Lauf zeichnet mit Relief slope. Das Relief wechselt nur ein voller Lauf ohne "
                + "--update und --size, er zeichnet den Baum ganz neu.", "top-north-s"));
    }

    @Test
    void render_mit_dem_ordner_nur_ueber_diesen_baum() {
        var l = laeufe(KARTE, OBEN);
        assertEquals(List.of("2x1-se", "top-north-s"), l.plane(Art.VOLL).stream().map(Auftrag::baum).toList());
        assertEquals(List.of("top-north-s"), l.plane(Art.VOLL, "top-north-s").stream().map(Auftrag::baum).toList());
        assertEquals("Keinen Baum top-north-s-flat in config.yml, nur 2x1-se, top-north-s", l.starte(Art.VOLL, "top-north-s-flat"));
        assertEquals("Kein Lauf seit dem Start.", l.status(), "nichts gestartet");
    }

    @Test
    void update_braucht_einen_vollen_lauf() throws Exception {
        var l = laeufe(KARTE);
        assertEquals(List.of(), l.plane(Art.UPDATE));
        assertEquals(List.of(), l.plane(Art.UPDATE));
        assertEquals(List.of("2x1-se: noch kein voller Lauf, erst /heroicmap render"), log);
        Files.createFile(baum().resolve("stand.bin"));
        assertEquals(List.of("json", "--update"), ende(laeufe(KARTE).plane(Art.UPDATE), 2));
        assertTrue(laeufe(KARTE).plane(Art.UPDATE).getFirst().leise());
    }

    @Test
    void abgebrochener_voller_lauf_geht_nur_mit_render_weiter() throws Exception {
        Files.createFile(baum().resolve("stand.bin"));
        standNeu(1, 0);
        assertEquals(List.of("json", "--resume"), ende(laeufe(KARTE).plane(Art.VOLL), 2));
        assertEquals(List.of(), laeufe(KARTE).plane(Art.UPDATE));
        assertTrue(log.contains("2x1-se: ein voller Lauf ist abgebrochen, /heroicmap render setzt ihn fort"),
                log::toString);
    }

    @Test
    void abgebrochenes_update_geht_mit_dem_naechsten_update_weiter() throws Exception {
        Files.createFile(baum().resolve("stand.bin"));
        standNeu(1, 1);
        assertEquals(List.of("--update", "--resume"), ende(laeufe(KARTE).plane(Art.UPDATE), 2));
        assertEquals(List.of("--threads", "1", "--low-priority", "--progress", "json"), ende(laeufe(KARTE).plane(Art.VOLL), 5));
    }

    @Test
    void fremder_stand_zaehlt_nicht_als_abgebrochen() throws Exception {
        assertNull(Laeufe.angefangen(baum()));
        standNeu(3, 0);
        assertNull(Laeufe.angefangen(baum()));
        standNeu(1, 7);
        assertNull(Laeufe.angefangen(baum()));
        Files.write(baum().resolve("stand-neu.bin"), "HMRSTAND".getBytes(StandardCharsets.US_ASCII));
        assertNull(Laeufe.angefangen(baum()));
        standNeu(1, 1);
        assertEquals(Art.UPDATE, Laeufe.angefangen(baum()));
        // Fassung 2 ab Renderer 0.18.0, Stand je Region; der Kopf bleibt gleich.
        standNeu(2, 0);
        assertEquals(Art.VOLL, Laeufe.angefangen(baum()));
        standNeu(2, 1);
        assertEquals(Art.UPDATE, Laeufe.angefangen(baum()));
    }

    // Gebiete mit eigener Stufe

    @Test
    void die_gebiete_an_jedem_lauf_ausser_am_fortgesetzten_vollen() throws Exception {
        Path datei = tmp.resolve("qualitaet/gebiete.json");
        List<String> schalter = List.of("--quality-areas", datei.toString());
        var l = laeufe(mitStufe(KARTE, "good"));
        assertFalse(l.plane(Art.VOLL).getFirst().befehl().contains("--quality-areas"), "ohne Datei kein Schalter");
        l.gebiete = () -> datei;
        assertEquals(schalter, ende(l.plane(Art.VOLL), 2));
        // Die Schätzung bekommt ihn nicht: Der Renderer schätzt ohne Gebiete.
        assertEquals(List.of("--quality", "good", "--estimate"), ende(List.of(new Auftrag("2x1-se", l.schaetzung(mitStufe(KARTE, "good")), false)), 3));
        Files.createFile(baum().resolve("stand.bin"));
        assertEquals(List.of("--update", "--quality-areas", datei.toString()), ende(l.plane(Art.UPDATE), 3));
        assertEquals(schalter, ende(l.plane(Art.UPDATE, null, true), 2), "im Takt");
        // Ein abgebrochenes Update setzt mit dem Schalter fort.
        standNeu(2, 1);
        assertEquals(List.of("--update", "--resume", "--quality-areas", datei.toString()), ende(l.plane(Art.UPDATE), 4));
        // Ein abgebrochener voller Lauf ohne ihn: Nennt die Datei inzwischen andere Gebiete, finge er von vorn an.
        standNeu(2, 0);
        assertEquals(List.of("--quality", "good", "--resume"), ende(l.plane(Art.VOLL), 3));
        Files.delete(baum().resolve("stand-neu.bin"));
        // Boden, Nachverdichten und Umpacken nie: Der Renderer lehnte den Schalter dort ab.
        Files.writeString(baum().resolve("map.json"), "{}");
        var mitBoden = l.plane(Art.UPDATE);
        assertEquals(2, mitBoden.size());
        assertTrue(mitBoden.get(0).befehl().contains("--heights"));
        assertFalse(mitBoden.get(0).befehl().contains("--quality-areas"));
        assertTrue(mitBoden.get(1).befehl().contains("--quality-areas"));
        fertig(l, KARTE);
        for (Art art : List.of(Art.VERDICHTEN, Art.UMPACKEN)) {
            var plan = l.plane(art);
            assertEquals(1, plan.size(), art.toString());
            assertFalse(plan.getFirst().befehl().contains("--quality-areas"), art.toString());
        }
    }

    // Leerlauf im Takt

    /** Setzt die Zeit der Dateien auf vor den Beginn weniger die Toleranz: zählt nicht als neu. */
    private static void alt(Instant beginn, Path... dateien) throws IOException {
        for (Path p : dateien) {
            Files.setLastModifiedTime(p, FileTime.from(beginn.minus(Laeufe.TOLERANZ).minusSeconds(1)));
        }
    }

    /** Ein fertiger Lauf ohne Änderung über den Baum, wie ein Update im Takt; sein Beginn. */
    private Instant fertig(Laeufe l, Konfiguration.Baum baum) throws Exception {
        return fertig(l, baum, "nichts");
    }

    private Instant fertig(Laeufe l, Konfiguration.Baum baum, String art) throws Exception {
        Files.createDirectories(tmp.resolve("tiles").resolve(baum.ordner()));
        Files.writeString(tmp.resolve("tiles").resolve(baum.ordner()).resolve("stand.bin"), "");
        l.starte("Update", List.of(new Auftrag(baum.ordner(), falscher(art), true)));
        assertTrue(l.warte(30_000));
        return l.erfolgreichSeit(baum.ordner()).orElseThrow();
    }

    @Test
    void takt_laesst_einen_ruhenden_baum_aus() throws Exception {
        Path region = Files.createDirectories(tmp.resolve("world/region"));
        Path mca = Files.writeString(region.resolve("r.0.0.mca"), "x");
        var l = laeufe(KARTE);
        Files.createDirectories(baum());
        Files.writeString(baum().resolve("stand.bin"), "");
        assertEquals(1, l.plane(Art.UPDATE, null, true).size(), "ohne fertigen Lauf seit dem Start läuft der Takt");

        // Der Lauf dauert über 3 s: Was während des Laufs kam, liegt dann mehr als die Toleranz vor seinem Ende.
        var vorher = Instant.now();
        var beginn = fertig(l, KARTE, "nichts-spaet");
        assertTrue(Duration.between(vorher, Instant.now()).compareTo(Laeufe.TOLERANZ.plusSeconds(1)) > 0);
        alt(beginn, mca, region);
        assertEquals(List.of(), l.plane(Art.UPDATE, null, true));
        assertEquals("Kein Baum zu rendern.", l.starteImTakt());
        assertTrue(l.status().contains("Update übersprungen um "), l::status);
        assertEquals(1, l.plane(Art.UPDATE, null, false).size(), "update von Hand läuft immer");

        // Der Beginn zählt, nicht das Ende, und 1 s davor liegt noch in der Toleranz.
        Files.setLastModifiedTime(mca, FileTime.from(beginn.minusSeconds(1)));
        assertEquals(1, l.plane(Art.UPDATE, null, true).size(), "geschrieben kurz vor dem Beginn");
        alt(beginn, mca);
        // Nach der eigenen Uhr, nicht nach dem gemerkten Beginn: 0,5 s nach dem Start liegt mitten im Lauf von 3 s.
        Files.setLastModifiedTime(mca, FileTime.from(vorher.plusMillis(500)));
        assertEquals(1, l.plane(Art.UPDATE, null, true).size(), "geschrieben während des Laufs");
        alt(beginn, mca);

        for (String n : List.of("gebiet-offen.bin", "stand-neu.bin", "stand-neu-liegen.bin")) {
            Path f = Files.writeString(baum().resolve(n), "");
            assertEquals(1, l.plane(Art.UPDATE, null, true).size(), n);
            Files.delete(f);
        }
        assertEquals(List.of(), l.plane(Art.UPDATE, null, true));
        // Ein offenes Umpacken weckt den Takt nicht: Updates beenden es nicht, das tut nur /heroicmap repack.
        Path umpacken = Files.writeString(baum().resolve("repack-offen.json"), "{\"ziel\":\"good\"}");
        assertEquals(List.of(), l.plane(Art.UPDATE, null, true));
        Files.delete(umpacken);

        Path pack = Files.createDirectories(tmp.resolve("world/datapacks/neu"));
        assertEquals(1, l.plane(Art.UPDATE, null, true).size(), "ein neues Datapack");
        alt(beginn, pack, pack.getParent());
        assertEquals(List.of(), l.plane(Art.UPDATE, null, true));

        assertEquals(1, laeufe(KARTE).plane(Art.UPDATE, null, true).size(), "nach einem Neustart läuft der erste Takt");
    }

    @Test
    void neuere_gebiete_wecken_den_ruhenden_baum() throws Exception {
        Path region = Files.createDirectories(tmp.resolve("world/region"));
        Path mca = Files.writeString(region.resolve("r.0.0.mca"), "x");
        Path datei = Files.writeString(tmp.resolve("gebiete.json"), "{\"v\":1,\"areas\":[]}");
        List<String> schalter = List.of("--quality-areas", datei.toString());
        var l = laeufe(KARTE);
        l.gebiete = () -> datei;
        var beginn = fertig(l, KARTE);
        alt(beginn, mca, region, datei);
        assertEquals(List.of(), l.plane(Art.UPDATE, null, true), "die Datei ist älter als der Beginn des letzten Laufs");

        // Niemand baut, aber die Gebiete sind andere: Das nächste Update setzt sie um.
        Files.setLastModifiedTime(datei, FileTime.from(beginn.plusSeconds(1)));
        assertEquals(schalter, ende(l.plane(Art.UPDATE, null, true), 2));
        // 1 s vor dem Beginn liegt noch in der Toleranz.
        Files.setLastModifiedTime(datei, FileTime.from(beginn.minusSeconds(1)));
        assertEquals(1, l.plane(Art.UPDATE, null, true).size(), "geschrieben kurz vor dem Beginn");
        alt(beginn, datei);
        assertEquals(List.of(), l.plane(Art.UPDATE, null, true));

        // Es zählt die Datei, die der Lauf bekommt: mit renderer.quality-areas: false die mit der leeren Liste.
        Path keine = Files.writeString(tmp.resolve("keine-gebiete.json"), "{\"v\":1,\"areas\":[]}");
        l.gebiete = () -> keine;
        assertEquals(List.of("--quality-areas", keine.toString()), ende(l.plane(Art.UPDATE, null, true), 2));
        alt(beginn, keine);
        assertEquals(List.of(), l.plane(Art.UPDATE, null, true));

        // Eine Datei, deren Zeit sich nicht lesen lässt, zählt als neu; ohne Datei ruht der Baum wie bisher.
        l.gebiete = () -> tmp.resolve("fehlt.json");
        assertEquals(1, l.plane(Art.UPDATE, null, true).size());
        l.gebiete = () -> null;
        assertEquals(List.of(), l.plane(Art.UPDATE, null, true));
    }

    @Test
    void takt_mit_download_braucht_ein_fertiges_manifest() throws Exception {
        var oben = new Konfiguration.Baum("top-north", "s", 4, false, true, true);
        Path region = Files.createDirectories(tmp.resolve("world/region"));
        var l = laeufe(KARTE, oben);
        var beginn = fertig(l, KARTE);
        fertig(l, oben);
        alt(beginn, region);
        Path ordner = tmp.resolve("tiles").resolve(oben.ordner());
        assertEquals(List.of(oben.ordner()), baeume(l.plane(Art.UPDATE, null, true)), "ohne Manifest läuft nur der Baum zum Download");
        Files.writeString(ordner.resolve("manifest"), "");
        assertEquals(List.of(), baeume(l.plane(Art.UPDATE, null, true)));
        Files.writeString(ordner.resolve("manifest-offen-123-456"), "");
        assertEquals(List.of(oben.ordner()), baeume(l.plane(Art.UPDATE, null, true)), "mit einer offenen Marke");
    }

    /** Mit Relief zählen auch die Manifeste von Schicht und Rest und ihre Marken. */
    @Test
    void takt_mit_relief_braucht_auch_die_manifeste_der_schicht() throws Exception {
        var oben = new Konfiguration.Baum("top-north", "s", 4, false, true, true, false, "slope");
        Path region = Files.createDirectories(tmp.resolve("world/region"));
        var l = laeufe(KARTE, oben);
        var beginn = fertig(l, KARTE);
        fertig(l, oben);
        alt(beginn, region);
        Path ordner = tmp.resolve("tiles").resolve(oben.ordner());
        Files.writeString(ordner.resolve("manifest"), "");
        assertEquals(List.of(oben.ordner()), baeume(l.plane(Art.UPDATE, null, true)), "ohne Manifest der Schicht");
        Files.createDirectories(ordner.resolve("relief/rest"));
        Files.writeString(ordner.resolve("relief/manifest"), "");
        assertEquals(List.of(oben.ordner()), baeume(l.plane(Art.UPDATE, null, true)), "ohne Manifest des Rests");
        Files.writeString(ordner.resolve("relief/rest/manifest"), "");
        assertEquals(List.of(), baeume(l.plane(Art.UPDATE, null, true)));
        for (String teil : List.of("relief", "relief/rest")) {
            Path marke = Files.writeString(ordner.resolve(teil).resolve("manifest-offen-123-456"), "");
            assertEquals(List.of(oben.ordner()), baeume(l.plane(Art.UPDATE, null, true)), "mit einer offenen Marke in " + teil);
            Files.delete(marke);
        }
        assertEquals(List.of(), baeume(l.plane(Art.UPDATE, null, true)));
    }

    private static List<String> baeume(List<Auftrag> plan) {
        return plan.stream().map(Auftrag::baum).distinct().toList();
    }

    /**
     * Der erste Takt kommt frühestens nach update-minutes und dann auf Tick ≡ 600 mod 1200, eine halbe Minute neben den
     * Saves der Chunks vom Start. Siehe docs/laeufe.md, „Zeitplan“.
     */
    @Test
    void erster_takt_liegt_zwischen_den_saves() {
        assertEquals(3000, Laeufe.ersterTakt(0, 2));
        assertEquals(2900, Laeufe.ersterTakt(100, 2));
        assertEquals(1800, Laeufe.ersterTakt(0, 1));
        assertEquals(6001, Laeufe.ersterTakt(1799, 5));
        for (int jetzt : new int[] {0, 1, 599, 600, 601, 1199, 1200, 123_457}) {
            for (int minuten = 1; minuten <= 10; minuten++) {
                long ticks = Laeufe.ersterTakt(jetzt, minuten);
                assertEquals(600, (jetzt + ticks) % 1200, jetzt + ", " + minuten);
                assertTrue(ticks >= minuten * 1200L && ticks < minuten * 1200L + 1200, jetzt + ", " + minuten);
            }
        }
    }

    /**
     * Eine Region, die offen bleibt und ohne force beschrieben wird, wie bei Paper: Unter Windows zeigt die Liste des
     * Ordners dann noch die Zeit von vor dem Öffnen. Der Takt sieht die neue trotzdem. Siehe docs/laeufe.md, „Zeitplan“.
     */
    @Test
    void takt_sieht_eine_offen_gehaltene_region() throws Exception {
        Path region = Files.createDirectories(tmp.resolve("offen/region"));
        Path mca = Files.write(region.resolve("r.0.0.mca"), new byte[8192]);
        var vorher = FileTime.from(Instant.now().minus(Duration.ofHours(1)));
        Files.setLastModifiedTime(mca, vorher);
        Files.setLastModifiedTime(region, vorher);
        var grenze = FileTime.from(Instant.now().minusSeconds(2));
        assertFalse(Laeufe.neuIn(region, grenze), "vorher ist nichts neu");
        try (var c = FileChannel.open(mca, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            c.write(ByteBuffer.wrap(new byte[] {1, 2, 3}), 100);
            assertTrue(Laeufe.neuIn(region, grenze), "geschrieben, die Datei noch offen");
        }
    }

    @Test
    void takt_sieht_nur_die_regionen_der_eigenen_dimension() throws Exception {
        var k = konf(JAVA, false, List.of(KARTE));
        Path nether = tmp.resolve("world/dimensions/minecraft/the_nether");
        var l = new Laeufe(new Konfiguration(k.renderer(), nether, k.kacheln(), k.assets(), k.daten(), false, 1, 1, 30, List.of(KARTE),
                DOWNLOAD, k.webserver(), k.clientJar(), false, Konfiguration.Karte.OHNE, false), logger, tmp);
        Path region = Files.createDirectories(nether.resolve("region"));
        var beginn = fertig(l, KARTE);
        alt(beginn, region);
        Files.createDirectories(tmp.resolve("world/dimensions/minecraft/overworld/region"));
        Files.writeString(tmp.resolve("world/dimensions/minecraft/overworld/region/r.0.0.mca"), "x");
        assertEquals(List.of(), l.plane(Art.UPDATE, null, true), "eine Region der Oberwelt zählt im Nether nicht");
        Files.writeString(region.resolve("r.0.0.mca"), "x");
        assertEquals(1, l.plane(Art.UPDATE, null, true).size());
        // Die Datapacks liegen an der Wurzel der Welt, über dimensions/.
        alt(beginn, region.resolve("r.0.0.mca"), region);
        Files.createDirectories(tmp.resolve("world/datapacks/neu"));
        assertEquals(1, l.plane(Art.UPDATE, null, true).size(), "ein neues Datapack an der Wurzel");
    }

    @Test
    void takt_sieht_die_oberwelt_ab_26_1_unter_dimensions() throws Exception {
        // Ab 26.1 liegt auch die Oberwelt unter dimensions/, ein region/ an der Wurzel gibt es nicht.
        Path region = Files.createDirectories(tmp.resolve("world/dimensions/minecraft/overworld/region"));
        var l = laeufe(KARTE);
        var beginn = fertig(l, KARTE);
        alt(beginn, region);
        assertEquals(List.of(), l.plane(Art.UPDATE, null, true));
        Files.writeString(region.resolve("r.0.0.mca"), "x");
        assertEquals(1, l.plane(Art.UPDATE, null, true).size(), "eine neue Region der Oberwelt ab 26.1");
    }

    @Test
    void takt_ohne_ordner_mit_regionen_ruht_nie() throws Exception {
        var l = laeufe(KARTE);
        fertig(l, KARTE);
        assertEquals(1, l.plane(Art.UPDATE, null, true).size(), "sonst sähe der Takt nie eine Änderung");
    }
}
