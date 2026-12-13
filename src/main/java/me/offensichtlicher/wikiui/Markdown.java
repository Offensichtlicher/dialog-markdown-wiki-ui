package me.offensichtlicher.wikiui;

import net.kyori.adventure.text.format.TextColor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Das Markdown-Subset der Wiki-Seiten: Front Matter, #/##/###, "- " Listen, "1. " Listen, **fett**, [Text](ziel).
 * Jede Zeile der Datei wird eine eigene Zeile im Dialog (kein Zusammenfügen zu Absätzen).
 */
final class Markdown {

    // Totorix-Chatpalette; "muted" (#52525c) ist auf dem dunklen Holz unlesbar, Aufzählungszeichen nehmen deshalb "highlight"
    static final TextColor TEXT = TextColor.color(0xD4D4D4);
    static final TextColor H1 = TextColor.color(0xFFEDD5);
    static final TextColor H2 = TextColor.color(0xFDBA74);
    static final TextColor H3 = TextColor.color(0xFB923C);
    static final TextColor BULLET = TextColor.color(0xFB923C);
    static final TextColor LINK = TextColor.color(0x00BCFF);

    /** Ein gleich gestaltetes Stück Text; {@code link} ist eine Seiten-ID oder eine http(s)-URL. */
    record Span(String text, TextColor color, boolean bold, String link) {
        Span with(String newText) {
            return new Span(newText, color, bold, link);
        }
    }

    /** Eine Quellzeile. {@code prefix} (Aufzählungszeichen) steht nur in der ersten umbrochenen Zeile. */
    record Block(Span prefix, List<Span> spans) {
    }

    record Page(String id, String title, int order, List<Block> blocks) {
    }

    private static final Pattern INLINE = Pattern.compile("\\*\\*(.+?)\\*\\*|\\[(.+?)]\\((.+?)\\)");
    private static final Pattern ORDERED = Pattern.compile("^(\\d+)[.)]\\s+(.*)");
    private static final Pattern COMMENT = Pattern.compile("\\s+#.*$");

    static Page parse(String id, String source) {
        List<String> lines = new ArrayList<>(source.replace("\r", "").lines().toList());
        Map<String, String> meta = new HashMap<>();
        if (!lines.isEmpty() && lines.getFirst().strip().equals("---")) {
            int end = 1;
            while (end < lines.size() && !lines.get(end).strip().equals("---")) end++;
            if (end < lines.size()) {
                for (String l : lines.subList(1, end)) {
                    int colon = l.indexOf(':');
                    // " # ..." ist wie in YAML ein Kommentar (so steht es auch im README-Beispiel)
                    if (colon > 0) meta.put(l.substring(0, colon).strip(), COMMENT.matcher(l.substring(colon + 1)).replaceFirst("").strip());
                }
                lines = new ArrayList<>(lines.subList(end + 1, lines.size()));
            }
        }
        while (!lines.isEmpty() && lines.getFirst().isBlank()) lines.removeFirst();

        List<Block> blocks = new ArrayList<>();
        for (String raw : lines) {
            String l = raw.strip();
            Matcher ordered = ORDERED.matcher(l);
            if (l.startsWith("### ")) blocks.add(new Block(null, inline(l.substring(4), H3, true)));
            else if (l.startsWith("## ")) blocks.add(new Block(null, inline(l.substring(3), H2, true)));
            else if (l.startsWith("# ")) blocks.add(new Block(null, inline(l.substring(2), H1, true)));
            else if (l.startsWith("- ") || l.startsWith("* "))
                blocks.add(new Block(new Span("› ", BULLET, false, null), inline(l.substring(2), TEXT, false)));
            else if (ordered.matches())
                blocks.add(new Block(new Span(ordered.group(1) + ". ", BULLET, false, null), inline(ordered.group(2), TEXT, false)));
            else blocks.add(new Block(null, inline(l, TEXT, false)));
        }
        String title = meta.getOrDefault("tab-title", id);
        return new Page(id, title, order(meta.get("order")), blocks);
    }

    /** Ungültiges oder fehlendes "order" sortiert die Seite ans Ende, statt sie wegzuwerfen. */
    private static int order(String value) {
        if (value == null) return Integer.MAX_VALUE;
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return Integer.MAX_VALUE;
        }
    }

    /**
     * Seiten-ID aus dem Dateinamen: nur die Endung ".md" fällt weg ("alt.md.backup.md" → "alt.md.backup"), alles klein.
     * null, wenn es keine Markdown-Datei ist.
     */
    static String pageId(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        return lower.endsWith(".md") ? lower.substring(0, lower.length() - 3) : null;
    }

    private static List<Span> inline(String text, TextColor color, boolean bold) {
        List<Span> out = new ArrayList<>();
        Matcher m = INLINE.matcher(text);
        int last = 0;
        while (m.find()) {
            if (m.start() > last) out.add(new Span(text.substring(last, m.start()), color, bold, null));
            if (m.group(1) != null) out.add(new Span(m.group(1), color, true, null));
            else out.add(new Span(m.group(2), LINK, bold, target(m.group(3))));
            last = m.end();
        }
        if (last < text.length()) out.add(new Span(text.substring(last), color, bold, null));
        return out;
    }

    /** "freunde.md" → Seiten-ID "freunde"; URLs bleiben URLs. */
    private static String target(String href) {
        if (isUrl(href)) return href;
        String file = href.substring(href.lastIndexOf('/') + 1);
        String id = pageId(file);
        return id != null ? id : file.toLowerCase(Locale.ROOT);
    }

    static boolean isUrl(String link) {
        return link.startsWith("http://") || link.startsWith("https://");
    }
}
