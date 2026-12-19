package me.offensichtlicher.wikiui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.text.format.TextDecoration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WikiLayoutTest {

    private final FontMetrics fm = new FontMetrics(getClass().getResourceAsStream("/vanilla-widths.txt"),
            Path.of("src/main/craftengine/wiki-ui/resourcepack/assets"));

    WikiLayoutTest() throws IOException {
    }

    @Test
    void everyLineIsExactlyAsWideAsTheLayoutAndNeverWraps() throws IOException {
        List<Markdown.Page> pages = new ArrayList<>();
        try (Stream<Path> files = Files.list(Path.of("src/main/resources/pages"))) {
            for (Path f : files.sorted().toList()) {
                pages.add(Markdown.parse(Markdown.pageId(f.getFileName().toString()), Files.readString(f)));
            }
        }
        for (Markdown.Page page : pages) {
            assertTrue(assertLinesExact(pages, page) > 10, "zu wenig Zeilen für " + page.id());
        }
    }

    @Test
    void longTitleIsCutInsteadOfWideningTheHeader() {
        Markdown.Page p = Markdown.parse("lang", "---\ntab-title: " + "Ein sehr sehr langer Titel ".repeat(4) + "\n---\nText");
        assertLinesExact(List.of(p), p);
    }

    @Test
    void placeholderValuesChangeWrapAndHeightButNeverTheLineWidth() {
        Markdown.Page a = Markdown.parse("a", "A"), c = Markdown.parse("c", "C");
        Markdown.Page p = Markdown.parse("p", "Hallo %player_name%, willkommen!");
        List<Markdown.Page> pages = List.of(a, p, c);
        int rowsShort = assertLinesExact(pages, p, s -> "Max");
        int rowsLong = assertLinesExact(pages, p, s -> "Sehr langer Name ".repeat(30));
        assertTrue(rowsLong > rowsShort, rowsShort + " vs " + rowsLong);
        assertLinesExact(pages, p, s -> "");
        assertLinesExact(pages, p, s -> "X".repeat(200)); // ein Wort breiter als das Panel
        List<String> lines = plainLines(new WikiLayout(fm).render(pages, p, s -> "Max"));
        assertTrue(lines.stream().anyMatch(l -> l.contains("Seite 2/3")), lines.toString());
        assertTrue(lines.stream().anyMatch(l -> l.contains("Hallo Max, willkommen!")), lines.toString());
    }

    private int assertLinesExact(List<Markdown.Page> pages, Markdown.Page page) {
        return assertLinesExact(pages, page, UnaryOperator.identity());
    }

    /** Rechnet jede Zeile so nach, wie der Client den Cursor bewegt; liefert die Zeilenzahl. */
    private int assertLinesExact(List<Markdown.Page> pages, Markdown.Page page, UnaryOperator<String> value) {
        Component root = new WikiLayout(fm).render(pages, page, value);
        int lineNo = 0;
        for (Component line : root.children()) {
            if (line.equals(Component.newline())) continue;
            int cursor = 0, max = 0, min = 0;
            for (Component part : line.children()) {
                String text = ((TextComponent) part).content();
                boolean bold = part.style().decoration(TextDecoration.BOLD) == TextDecoration.State.TRUE;
                for (int cp : text.codePoints().toArray()) {
                    cursor += fm.advance(part.style().font(), cp, bold);
                    max = Math.max(max, cursor);
                    min = Math.min(min, cursor);
                }
            }
            String where = page.id() + " Zeile " + lineNo++;
            assertEquals(WikiLayout.WIDTH, cursor, where);
            // der Client misst die Dialoghöhe, indem er den Text bei der Zeilenbreite umbricht: jedes Pixel darüber = Phantomzeile
            assertTrue(max <= WikiLayout.WIDTH, where + " ragt auf " + max + " hinaus, der Dialog wird zu hoch");
            assertTrue(min >= 0, where + " geht links über den Rand: " + min);
        }
        return lineNo;
    }

    /** Gibt den Vanilla-Text jeder Zeile zurück; eine Lücke im Layout wird zu einem Leerzeichen. */
    private List<String> plainLines(Component root) {
        List<String> out = new ArrayList<>();
        for (Component line : root.children()) {
            if (line.equals(Component.newline())) continue;
            StringBuilder sb = new StringBuilder();
            int cursor = 0, end = -1;
            for (Component part : line.children()) {
                String text = ((TextComponent) part).content();
                boolean vanilla = part.style().font() == null && !text.isEmpty();
                if (vanilla && end >= 0 && cursor != end) sb.append(' ');
                boolean bold = part.style().decoration(TextDecoration.BOLD) == TextDecoration.State.TRUE;
                for (int cp : text.codePoints().toArray()) cursor += fm.advance(part.style().font(), cp, bold);
                if (vanilla) {
                    sb.append(text);
                    end = cursor;
                }
            }
            out.add(sb.toString());
        }
        return out;
    }

    @Test
    void noGapWhereTheSourceHasNoSpace() {
        Markdown.Page p = Markdown.parse("x", "Zur [Übersicht](uebersicht.md). **Spam**, un**fett**.");
        List<String> lines = plainLines(new WikiLayout(fm).render(List.of(p), p));
        assertTrue(lines.stream().anyMatch(l -> l.endsWith("Zur Übersicht. Spam, unfett.")), lines.toString());
    }

    /** Der Client-Font-Atlas ist 256x256; größere Glyphen rendert er als Fehlerkästchen mit Advance 6. */
    @Test
    void everyGlyphFitsTheClientFontAtlas() throws IOException {
        try (Stream<Path> files = Files.walk(Path.of("src/main/craftengine/wiki-ui/resourcepack/assets/wiki/textures"))) {
            for (Path f : files.filter(f -> f.toString().endsWith(".png")).toList()) {
                java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(f.toFile());
                assertTrue(img.getWidth() <= 256 && img.getHeight() <= 256, f + " ist " + img.getWidth() + "x" + img.getHeight());
            }
        }
    }

    /**
     * Setzt die Seite wie der Client zusammen (Rahmen aus den Pack-PNGs samt ascent, Schrift als Tinte-Kästchen, Zeile 0..7
     * jeder 9-px-Zeile) und misst von jedem Schriftpixel bis zum nächsten Holzpixel des Rahmens. Efeu zählt nicht als Rand.
     * Schreibt nebenbei build/preview-freunde.png.
     */
    @Test
    void textKeepsThePaddingToTheFrame() throws IOException {
        List<Markdown.Page> pages = new ArrayList<>();
        for (String id : List.of("uebersicht", "freunde", "regeln")) {
            pages.add(Markdown.parse(id, Files.readString(Path.of("src/main/resources/pages/" + id + ".md"))));
        }
        Markdown.Page page = pages.get(1);
        Component root = new WikiLayout(fm).render(pages, page);

        Path assets = Path.of("src/main/craftengine/wiki-ui/resourcepack/assets");
        java.util.Map<String, java.awt.image.BufferedImage> images = new java.util.HashMap<>();
        java.util.Map<String, Integer> ascents = new java.util.HashMap<>(), heights = new java.util.HashMap<>();
        for (String font : List.of("ui")) {
            var json = com.google.gson.JsonParser.parseString(Files.readString(assets.resolve("wiki/font/" + font + ".json"))).getAsJsonObject();
            for (var el : json.getAsJsonArray("providers")) {
                var p = el.getAsJsonObject();
                if (!p.get("type").getAsString().equals("bitmap")) continue;
                String key = "wiki:" + font + "/" + p.getAsJsonArray("chars").get(0).getAsString().codePointAt(0);
                String[] file = p.get("file").getAsString().split(":", 2);
                images.put(key, javax.imageio.ImageIO.read(assets.resolve(file[0]).resolve("textures").resolve(file[1]).toFile()));
                ascents.put(key, p.get("ascent").getAsInt());
                heights.put(key, p.get("height").getAsInt());
            }
        }

        List<Component> lines = root.children().stream().filter(c -> !c.equals(Component.newline())).toList();
        int h = lines.size() * 9;
        var canvas = new java.awt.image.BufferedImage(WikiLayout.WIDTH, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var g = canvas.createGraphics();
        boolean[][] ink = new boolean[WikiLayout.WIDTH][h];
        for (int i = 0; i < lines.size(); i++) {
            int cursor = 0, top = i * 9;
            for (Component part : lines.get(i).children()) {
                String text = ((TextComponent) part).content();
                boolean bold = part.style().decoration(TextDecoration.BOLD) == TextDecoration.State.TRUE;
                var font = part.style().font();
                for (int cp : text.codePoints().toArray()) {
                    int adv = fm.advance(font, cp, bold);
                    String key = font == null ? null : font.asString() + "/" + cp;
                    if (key != null && images.containsKey(key)) {
                        var img = images.get(key);
                        g.drawImage(img, cursor, top + 7 - ascents.get(key), img.getWidth() * heights.get(key) / img.getHeight(), heights.get(key), null);
                    } else if (font == null && !Character.isWhitespace(cp)) {
                        for (int x = cursor; x < cursor + adv - 1; x++) for (int y = top; y < top + 8; y++) ink[x][y] = true;
                    }
                    cursor += adv;
                }
            }
        }
        g.dispose();
        java.util.Set<Integer> wood = java.util.Set.of(0x35171c, 0x5c2926, 0x6c342c, 0x7a4132, 0x95543f);
        java.util.function.BiPredicate<Integer, Integer> isWood = (x, y) -> x >= 0 && y >= 0 && x < canvas.getWidth() && y < h
                && (canvas.getRGB(x, y) >>> 24) == 255 && wood.contains(canvas.getRGB(x, y) & 0xffffff);

        // Kopf = Schrift oberhalb von y 54 (6 Kopfzeilen), Panel = Schrift rechts von PANEL_X darunter
        int[][] dirs = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
        String[] names = {"links", "rechts", "oben", "unten"};
        int panelTop = 54;
        for (boolean header : new boolean[]{true, false}) {
            int[] min = {99, 99, 99, 99};
            for (int x = 0; x < WikiLayout.WIDTH; x++) {
                for (int y = 0; y < h; y++) {
                    if (!ink[x][y] || (y < panelTop) != header || (!header && x < WikiLayout.PANEL_X)) continue;
                    for (int d = 0; d < 4; d++) {
                        int dist = 0;
                        while (dist < 99 && !isWood.test(x + dirs[d][0] * (dist + 1), y + dirs[d][1] * (dist + 1))) dist++;
                        min[d] = Math.min(min[d], dist);
                    }
                }
            }
            String where = header ? "Kopf" : "Panel";
            for (int d = 0; d < 4; d++) {
                if (header || d != 1) assertEquals(WikiLayout.PAD, min[d], where + " " + names[d]);
                else assertTrue(min[d] >= WikiLayout.PAD, where + " rechts: " + min[d]);
            }
        }
        // Kopf bis Panel: letzte Holzzeile des Kopfs bis zur ersten des Panels, mittig gemessen
        int x = WikiLayout.PANEL_X + 128, y = panelTop - 1;
        while (!isWood.test(x, y)) y--;
        int gap = 0;
        while (!isWood.test(x, y + 1 + gap)) gap++;
        assertEquals(12, gap, "Abstand Kopf zu Panel");

        var preview = new java.awt.image.BufferedImage(canvas.getWidth() * 3, h * 3, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var pg = preview.createGraphics();
        pg.setColor(new java.awt.Color(0x1b1b2b));
        pg.fillRect(0, 0, preview.getWidth(), preview.getHeight());
        pg.drawImage(canvas, 0, 0, preview.getWidth(), preview.getHeight(), null);
        pg.setColor(java.awt.Color.WHITE);
        for (int px = 0; px < canvas.getWidth(); px++) for (int py = 0; py < h; py++) if (ink[px][py]) pg.fillRect(px * 3, py * 3, 3, 3);
        pg.dispose();
        Files.createDirectories(Path.of("build"));
        javax.imageio.ImageIO.write(preview, "png", Path.of("build/preview-freunde.png").toFile());
    }

    @Test
    void frontMatterAndLinks() {
        Markdown.Page p = Markdown.parse("freunde", """
                ---
                tab-title: Freunde   # Kommentar
                order: 2              # optional
                parent: Uebersicht.md
                ---\s

                # Titel
                - Punkt mit [Link](regeln.md)
                2. zwei
                """);
        assertEquals("Freunde", p.title());
        assertEquals(2, p.order());
        assertEquals("uebersicht", p.parent());
        assertEquals(null, Markdown.parse("x", "Text").parent());
        assertEquals(3, p.blocks().size());
        assertEquals("regeln", p.blocks().get(1).spans().get(1).link());
        assertEquals("2. ", p.blocks().get(2).prefix().text());
    }

    @Test
    void wordWiderThanThePanelIsBrokenInsteadOfOverflowing() {
        String url = "https://example.com/" + "ein-sehr-langer-pfad/".repeat(12);
        Markdown.Page p = Markdown.parse("x", "- Link: [" + url + "](" + url + ") Ende\n" + "W".repeat(200));
        Component root = new WikiLayout(fm).render(List.of(p), p);
        assertLinesExact(List.of(p), p);
        for (Component line : root.children()) {
            int cursor = 0;
            for (Component part : line.children()) {
                String text = ((TextComponent) part).content();
                boolean bold = part.style().decoration(TextDecoration.BOLD) == TextDecoration.State.TRUE;
                for (int cp : text.codePoints().toArray()) cursor += fm.advance(part.style().font(), cp, bold);
                if (part.style().font() == null && !text.isEmpty()) {
                    assertTrue(cursor <= WikiLayout.TEXT_END, "Text endet bei " + cursor + ", Panel bei " + WikiLayout.TEXT_END + ": " + text);
                }
            }
        }
        String all = String.join("", plainLines(root)).replace(" ", "");
        assertTrue(all.contains(url.replace(" ", "")), "URL ging beim Umbrechen verloren");
        assertTrue(all.contains("W".repeat(200)), "Wort ging beim Umbrechen verloren");
    }

    @Test
    void pageIdDropsOnlyTheMarkdownSuffix() {
        assertEquals("alt.md.backup", Markdown.pageId("Alt.md.backup.md"));
        assertEquals("regeln", Markdown.pageId("Regeln.MD"));
        assertEquals(null, Markdown.pageId("notizen.txt"));
        assertEquals("freunde", Markdown.parse("x", "[F](Freunde.md)").blocks().getFirst().spans().getFirst().link());
    }

    @Test
    void invalidOrderSortsThePageLastInsteadOfDroppingIt() {
        Markdown.Page p = Markdown.parse("x", "---\norder: zwei\n---\nText");
        assertEquals(Integer.MAX_VALUE, p.order());
        assertEquals(1, p.blocks().size());
    }

    @Test
    void commandLinkRunsTheCommandAndShowsTheMiniMessageTooltip() {
        Markdown.Page p = Markdown.parse("x", "- [Heim](/home Bett \"<green>Zu deinem Bett</green> (kostenlos)\") und [Spawn](/spawn) und [R](regeln.md \"Die Regeln\")");
        List<Markdown.Span> spans = p.blocks().getFirst().spans();
        assertEquals("/home Bett", spans.get(0).link()); // keine Seiten-ID, Groß-/Kleinschreibung bleibt
        assertEquals("/spawn", spans.get(2).link());
        assertEquals("regeln", spans.get(4).link());
        assertEquals("Zu deinem Bett (kostenlos)", PlainTextComponentSerializer.plainText().serialize(spans.get(0).hover()));
        assertEquals(null, spans.get(2).hover());

        List<String> commands = new ArrayList<>();
        List<Component> hovers = new ArrayList<>();
        new WikiLayout(fm).render(List.of(p), p).iterable(net.kyori.adventure.text.ComponentIteratorType.DEPTH_FIRST).forEach(c -> {
            if (c.clickEvent() != null && c.clickEvent().action() == ClickEvent.Action.RUN_COMMAND) {
                commands.add(((ClickEvent.Payload.Text) c.clickEvent().payload()).value());
                hovers.add((Component) c.hoverEvent().value());
            }
        });
        assertEquals(List.of("/home Bett", "/spawn"), commands.stream().distinct().toList());
        assertTrue(hovers.contains(spans.get(0).hover()), "MiniMessage-Tooltip fehlt am Command");
        assertTrue(hovers.contains(Component.text("/spawn", Markdown.TEXT)), "ohne Tooltip soll der Command selbst erscheinen");
        assertLinesExact(List.of(p), p);
    }

    /** Paper baut beim Dialog aus jedem URL-Link eine URI; eine ungültige darf nur ihren Klick kosten, nicht die Seite. */
    @Test
    void invalidUrlLosesOnlyItsClickNotThePage() {
        Markdown.Page p = Markdown.parse("x", "[Kaputt](https://shop.example/vip paket) und [Gut](https://shop.example/ok)");
        List<String> urls = new ArrayList<>();
        new WikiLayout(fm).render(List.of(p), p).iterable(net.kyori.adventure.text.ComponentIteratorType.DEPTH_FIRST).forEach(c -> {
            if (c.clickEvent() != null && c.clickEvent().action() == ClickEvent.Action.OPEN_URL) {
                urls.add(((ClickEvent.Payload.Text) c.clickEvent().payload()).value());
            }
        });
        assertEquals(List.of("https://shop.example/ok"), urls.stream().distinct().toList());
        assertLinesExact(List.of(p), p);
    }

    /** Ohne PlaceholderAPI würde Neurendern nichts ändern; mit PAPI muss jede Seite mit Platzhalter pro Spieler gebaut werden. */
    @Test
    void onlyPagesWithPlaceholdersSkipTheCacheAndOnlyWithPlaceholderApi() {
        Markdown.Page fix = Markdown.parse("fix", "Text"), dyn = Markdown.parse("dyn", "Hallo %player_name%");
        List<Markdown.Page> pages = List.of(fix, dyn);
        WikiLayout layout = new WikiLayout(fm);
        assertEquals(java.util.Set.of("fix"), WikiPlugin.prerender(pages, layout, true).keySet());
        assertEquals(java.util.Set.of("fix", "dyn"), WikiPlugin.prerender(pages, layout, false).keySet());
    }

    /** Tabs und Seitenlinks klicken als wikiui:<seiten-id>; genau darauf hört WikiPlugin.onCustomClick. */
    @Test
    void pageClicksCarryThePageIdAsKey() {
        Markdown.Page a = Markdown.parse("a", "Siehe [B](b.md)"), b = Markdown.parse("b", "Text");
        List<String> clicks = new ArrayList<>();
        new WikiLayout(fm).render(List.of(a, b), a).iterable(net.kyori.adventure.text.ComponentIteratorType.DEPTH_FIRST).forEach(c -> {
            if (c.clickEvent() != null && c.clickEvent().payload() instanceof net.kyori.adventure.text.event.ClickEvent.Payload.Custom custom) {
                clicks.add(custom.key().asString());
            }
        });
        assertTrue(clicks.containsAll(List.of("wikiui:a", "wikiui:b")) && clicks.stream().allMatch(k -> k.equals("wikiui:a") || k.equals("wikiui:b")), clicks.toString());
    }

    /** Unterseiten haben keinen Tab; beim Lesen bleibt der Tab der Elternseite aktiv und die Seitenzahl ist die der Elternseite. */
    @Test
    void subPageHasNoTabAndKeepsTheParentTabActive() {
        Markdown.Page a = Markdown.parse("a", "---\ntab-title: Experten-Skills\n---\nSiehe [Teil](sub.md)");
        Markdown.Page sub = Markdown.parse("sub", "---\ntab-title: Unterteil\nparent: a.md\n---\nText");
        Markdown.Page subsub = Markdown.parse("subsub", "---\nparent: sub.md\n---\nText");
        Markdown.Page lost = Markdown.parse("lost", "---\ntab-title: Verirrt\nparent: gibts-nicht.md\n---\nText");
        List<Markdown.Page> pages = List.of(sub, a, subsub, lost);
        assertEquals(List.of(a, lost), WikiLayout.tabs(pages));

        List<String> onA = plainLines(new WikiLayout(fm).render(pages, a));
        assertTrue(onA.stream().noneMatch(l -> l.contains("Unterteil")), onA.toString());
        assertEquals(2, onA.stream().filter(l -> l.contains("Experten-Skills")).count(), "Kopf + ungekürztes Tab-Label: " + onA);
        assertTrue(onA.stream().anyMatch(l -> l.contains("Seite 1/2")), onA.toString());

        for (Markdown.Page p : List.of(sub, subsub)) {
            assertLinesExact(pages, p);
            assertTrue(plainLines(new WikiLayout(fm).render(pages, p)).stream().anyMatch(l -> l.contains("Seite 1/2")));
            List<Component> activeLabels = new ArrayList<>();
            new WikiLayout(fm).render(pages, p).iterable(net.kyori.adventure.text.ComponentIteratorType.DEPTH_FIRST).forEach(c -> {
                if (c instanceof TextComponent t && t.content().equals("Experten-Skills") && Markdown.H1.equals(c.color())) activeLabels.add(c);
            });
            assertEquals(1, activeLabels.size(), "Tab der Elternseite nicht aktiv auf " + p.id());
        }
    }
}
