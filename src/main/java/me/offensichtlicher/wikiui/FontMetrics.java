package me.offensichtlicher.wikiui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.key.Key;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Kennt die Advance jedes Zeichens, so wie der Client sie berechnet. Ohne exakte Breiten verrutscht das ganze Layout,
 * denn der Dialog zentriert jede Zeile einzeln.
 */
final class FontMetrics {

    /** Eine Bild-Glyphe aus dem Pack, gefunden über ihren Texturpfad (z.B. "ui/header", "ui/tab"). */
    record Glyph(Key font, int codepoint, int advance) {
    }

    private static final int UNKNOWN_ADVANCE = 6; // shortcut: Unifont-Zeichen (Emoji, CJK) werden geschätzt; bei Bedarf Unifont-Tabelle generieren

    private final Map<Integer, Integer> vanilla = new HashMap<>();
    private final Map<Key, Map<Integer, Integer>> packFonts = new HashMap<>();
    private final Map<String, Glyph> byTexture = new HashMap<>();
    private final Map<Integer, Integer> spaceByAdvance = new HashMap<>();

    FontMetrics(InputStream vanillaTable, Path packAssets) throws IOException {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(vanillaTable, StandardCharsets.UTF_8))) {
            in.lines().filter(l -> !l.startsWith("#") && !l.isBlank()).forEach(l -> {
                String[] p = l.split(" ");
                vanilla.put(Integer.parseInt(p[0], 16), Integer.parseInt(p[1]));
            });
        }
        Path fontDir = packAssets.resolve("wiki/font");
        if (!Files.isDirectory(fontDir)) {
            throw new IOException("CraftEngine-Resource fehlt: " + fontDir.toAbsolutePath());
        }
        try (Stream<Path> files = Files.list(fontDir)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                String name = file.getFileName().toString().replace(".json", "");
                loadFont(Key.key("wiki", name), JsonParser.parseString(Files.readString(file)).getAsJsonObject(), packAssets);
            }
        }
    }

    private void loadFont(Key font, JsonObject json, Path assets) throws IOException {
        Map<Integer, Integer> widths = packFonts.computeIfAbsent(font, k -> new HashMap<>());
        for (JsonElement el : json.getAsJsonArray("providers")) {
            JsonObject p = el.getAsJsonObject();
            switch (p.get("type").getAsString()) {
                case "space" -> p.getAsJsonObject("advances").entrySet().forEach(e -> {
                    int cp = e.getKey().codePointAt(0);
                    widths.put(cp, e.getValue().getAsInt());
                    spaceByAdvance.put(e.getValue().getAsInt(), cp);
                });
                case "bitmap" -> {
                    String file = p.get("file").getAsString();
                    String[] nsPath = file.split(":", 2);
                    BufferedImage img = ImageIO.read(assets.resolve(nsPath[0]).resolve("textures").resolve(nsPath[1]).toFile());
                    List<String> rows = p.getAsJsonArray("chars").asList().stream().map(JsonElement::getAsString).toList();
                    int height = p.has("height") ? p.get("height").getAsInt() : 8;
                    int[][] cps = rows.stream().map(r -> r.codePoints().toArray()).toArray(int[][]::new);
                    int cellW = img.getWidth() / cps[0].length, cellH = img.getHeight() / cps.length;
                    for (int r = 0; r < cps.length; r++) {
                        for (int c = 0; c < cps[r].length; c++) {
                            if (cps[r][c] == 0) continue;
                            int adv = advance(img, c * cellW, r * cellH, cellW, cellH, (float) height / cellH);
                            widths.put(cps[r][c], adv);
                            if (cps.length == 1 && cps[0].length == 1) {
                                byTexture.put(nsPath[1].replace(".png", ""), new Glyph(font, cps[r][c], adv));
                            }
                        }
                    }
                }
                default -> throw new IOException("Provider-Typ nicht unterstützt in " + font + ": " + p.get("type"));
            }
        }
    }

    /** Wie der Client: rechteste nicht-transparente Spalte + 1, skaliert, plus 1 Pixel Abstand. */
    private static int advance(BufferedImage img, int x0, int y0, int w, int h, float scale) {
        for (int x = w - 1; x >= 0; x--) {
            for (int y = 0; y < h; y++) {
                if ((img.getRGB(x0 + x, y0 + y) >>> 24) != 0) {
                    return (int) (0.5f + (x + 1) * scale) + 1;
                }
            }
        }
        return 1;
    }

    /** Breite im Vanilla-Font. Fett = +1 je Zeichen; Leerzeichen setzt das Layout deshalb nie fett. */
    int width(String text, boolean bold) {
        return text.codePoints().map(cp -> advance(null, cp, bold)).sum();
    }

    /** Advance eines Zeichens; {@code font} null = Vanilla-Default, sonst ein Font des Packs. */
    int advance(Key font, int cp, boolean bold) {
        Map<Integer, Integer> pack = font == null ? null : packFonts.get(font);
        return (pack != null ? pack.getOrDefault(cp, UNKNOWN_ADVANCE) : vanilla.getOrDefault(cp, UNKNOWN_ADVANCE)) + (bold ? 1 : 0);
    }

    Glyph glyph(String texture) {
        Glyph g = byTexture.get(texture);
        if (g == null) throw new IllegalArgumentException("Keine Glyphe mit Textur " + texture + " im Pack");
        return g;
    }

    boolean hasGlyph(String texture) {
        return byTexture.containsKey(texture);
    }

    /** Zeichenfolge aus Leerzeichen-Glyphen, die den Cursor um genau {@code amount} verschiebt. */
    String space(int amount) {
        StringBuilder sb = new StringBuilder();
        int sign = Integer.signum(amount), rest = Math.abs(amount);
        for (int bit = 512; bit >= 1; bit >>= 1) {
            while (rest >= bit) {
                Integer cp = spaceByAdvance.get(sign * bit);
                if (cp == null) throw new IllegalStateException("Leerzeichen-Glyphe " + sign * bit + " fehlt in wiki:ui");
                sb.appendCodePoint(cp);
                rest -= bit;
            }
        }
        return sb.toString();
    }
}
