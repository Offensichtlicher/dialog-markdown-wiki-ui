package me.offensichtlicher.wikiui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Das Markdown-Subset der Wiki-Seiten: Front Matter (tab-title, order, parent), #/##/###, "- " Listen, "1. " Listen, **fett**, [Text](ziel "Tooltip").
 * Ein Ziel mit führendem "/" ist ein Command, den der Spieler beim Klick selbst ausführt; der Tooltip ist MiniMessage.
 * Farben wie in MiniMessage: {@code <#ff8800>…</#ff8800>} oder {@code <red>…</red>}, auch mit {@code </>} oder offen bis
 * zum Zeilenende. Nur Farben, weil andere Tags die Breite ändern, die WikiLayout pixelgenau misst.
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

    /** Ein gleich gestaltetes Stück Text; {@code link} ist eine Seiten-ID, eine http(s)-URL oder ein "/command". {@code hover} null = Ziel anzeigen. */
    record Span(String text, TextColor color, boolean bold, String link, Component hover) {
        Span(String text, TextColor color, boolean bold) {
            this(text, color, bold, null, null);
        }

        Span with(String newText) {
            return new Span(newText, color, bold, link, hover);
        }
    }

    /** Eine Quellzeile. {@code prefix} (Aufzählungszeichen) steht nur in der ersten umbrochenen Zeile. */
    record Block(Span prefix, List<Span> spans) {
    }

    /** {@code parent}: Seiten-ID der Elternseite oder null; Unterseiten bekommen keinen eigenen Tab. */
    record Page(String id, String title, int order, String parent, List<Block> blocks) {
    }

    // shortcut: Ziel darf kein ")" oder '"' enthalten, Tooltip kein '"' (in MiniMessage-Argumenten ' nehmen); reicht für Seiten, URLs und Commands
    // shortcut: "</>" schließt die äußere statt der innersten Farbe; wer verschachtelt, schließt mit "</red>" o. ä.
    private static final Pattern INLINE = Pattern.compile("\\*\\*(.+?)\\*\\*|\\[(.+?)]\\(([^)\"]+?)(?:\\s+\"([^\"]*)\")?\\)"
            + "|(?i:<(#\\p{XDigit}{6}|" + String.join("|", NamedTextColor.NAMES.keys()) + ")>(.*?)(?:</\\5>|</>|$))");
    /** Ein PlaceholderAPI-Platzhalter nach PAPIs eigener Regel: kein Leerzeichen vor dem ersten "_" ("50% bis 100%" ist keiner). */
    static final Pattern PLACEHOLDER = Pattern.compile("%[^%\\s_]+_[^%]*%");
    private static final Pattern COLOR_CODE = Pattern.compile("(?i)[§&](?:#[0-9a-f]{6}|[0-9a-fk-orx])");
    private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}");
    /** Ein Wort ohne Leerzeichen bricht WikiLayout zeichenweise um, mit überproportionalem Aufwand: längere Werte werden gekürzt. */
    private static final int MAX_VALUE = 256;
    private static final Pattern ORDERED = Pattern.compile("^(\\d+)[.)]\\s+(.*)");
    private static final Pattern COMMENT = Pattern.compile("\\s+#.*$");
    private static final Pattern QUOTED = Pattern.compile("([\"'])(.*?)\\1(?:\\s+#.*)?");
    private static final System.Logger LOG = System.getLogger("WikiUI");

    static Page parse(String id, String source) {
        List<String> lines = new ArrayList<>(source.replace("\r", "").lines().toList());
        Map<String, String> meta = new HashMap<>();
        if (!lines.isEmpty() && lines.getFirst().strip().equals("---")) {
            int end = 1;
            while (end < lines.size() && !lines.get(end).strip().equals("---")) end++;
            if (end < lines.size()) {
                for (String l : lines.subList(1, end)) {
                    int colon = l.indexOf(':');
                    if (colon <= 0) continue;
                    // wie in YAML: " # ..." ist ein Kommentar, außer innerhalb von "..." oder '...'
                    String value = l.substring(colon + 1);
                    Matcher quoted = QUOTED.matcher(value.strip());
                    meta.put(l.substring(0, colon).strip(), quoted.matches() ? quoted.group(2) : COMMENT.matcher(value).replaceFirst("").strip());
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
                blocks.add(new Block(new Span("› ", BULLET, false), inline(l.substring(2), TEXT, false)));
            else if (ordered.matches())
                blocks.add(new Block(new Span(ordered.group(1) + ". ", BULLET, false), inline(ordered.group(2), TEXT, false)));
            else blocks.add(new Block(null, inline(l, TEXT, false)));
        }
        String title = meta.getOrDefault("tab-title", id);
        String parent = meta.get("parent");
        return new Page(id, title, order(meta.get("order")), parent == null || parent.isBlank() ? null : target(parent), blocks);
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
            if (m.start() > last) out.add(new Span(text.substring(last, m.start()), color, bold));
            if (m.group(1) != null) out.addAll(inline(m.group(1), color, true));
            else if (m.group(5) != null) out.addAll(inline(m.group(6), color(m.group(5)), bold));
            else out.add(new Span(m.group(2), LINK, bold, target(m.group(3).strip()),
                    m.group(4) == null ? null : MiniMessage.miniMessage().deserialize(m.group(4)).colorIfAbsent(TEXT)));
            last = m.end();
        }
        if (last < text.length()) out.add(new Span(text.substring(last), color, bold));
        return out;
    }

    private static TextColor color(String tag) {
        return tag.startsWith("#") ? TextColor.fromHexString(tag) : NamedTextColor.NAMES.value(tag.toLowerCase(Locale.ROOT));
    }

    /** "freunde.md" → Seiten-ID "freunde"; URLs und Commands bleiben, wie sie sind. */
    private static String target(String href) {
        if (isUrl(href) || isCommand(href)) return href;
        String file = href.substring(href.lastIndexOf('/') + 1);
        String id = pageId(file);
        return id != null ? id : file.toLowerCase(Locale.ROOT);
    }

    /** Platzhalter zählen nur im Text und in URLs; Titel, Commands, Tooltips und Seiten-Links bleiben wörtlich. */
    static boolean hasPlaceholders(Page page) {
        return page.blocks().stream().flatMap(b -> b.spans().stream()).anyMatch(s ->
                PLACEHOLDER.matcher(s.text()).find() || s.link() != null && isUrl(s.link()) && PLACEHOLDER.matcher(s.link()).find());
    }

    /** Setzt Werte erst nach dem Parsen ein: ein Wert wie "[x](https://…)" bleibt so Text und wird kein Link. */
    static Block resolve(Block block, UnaryOperator<String> value) {
        // Adventure prüft URLs schon in ClickEvent.openUrl: ein wörtliches "%player_name%" oder "Max Mustermann" kostete sonst
        // den Link. Kodiert kann ein Wert außerdem weder Pfad noch Query umschreiben.
        UnaryOperator<String> urlValue = t -> URLEncoder.encode(clean(apply(value, t)), StandardCharsets.UTF_8).replace("+", "%20");
        List<Span> spans = block.spans().stream().map(s -> new Span(fill(s.text(), value), s.color(), s.bold(),
                s.link() != null && isUrl(s.link()) ? replace(s.link(), urlValue) : s.link(), s.hover())).toList();
        return new Block(block.prefix(), spans);
    }

    /**
     * Gibt jeden Platzhalter einzeln an {@code value} und setzt das Ergebnis wörtlich ein, ohne es erneut zu durchsuchen.
     * Bereinigt wird nur der Wert, damit Autorentext wie "Q&A" heil bleibt.
     */
    static String fill(String text, UnaryOperator<String> value) {
        return replace(text, t -> clean(apply(value, t)));
    }

    /** Wirft eine fremde Erweiterung, bleibt der Platzhalter stehen, statt die ganze Seite mitzunehmen. */
    private static String apply(UnaryOperator<String> value, String placeholder) {
        try {
            return value.apply(placeholder);
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "Platzhalter " + placeholder + " fehlgeschlagen", e);
            return placeholder;
        }
    }

    private static String replace(String text, UnaryOperator<String> value) {
        return PLACEHOLDER.matcher(text).replaceAll(m -> Matcher.quoteReplacement(value.apply(m.group())));
    }

    /** Werte sind reiner Text: keine Farbcodes, keine Zeilenumbrüche, die das Pixelraster zerreißen, und begrenzt lang. */
    private static String clean(String value) {
        String v = CONTROL.matcher(COLOR_CODE.matcher(value).replaceAll("")).replaceAll(" ");
        // shortcut: Zeichen, die FontMetrics nicht kennt (Pack-Icons, Emoji), werden wie im Autorentext geschätzt; die Zeile kann dann ein paar Pixel verrutschen
        return v.codePointCount(0, v.length()) > MAX_VALUE ? v.substring(0, v.offsetByCodePoints(0, MAX_VALUE)) : v;
    }

    static boolean isCommand(String link) {
        return link.startsWith("/");
    }

    static boolean isUrl(String link) {
        return link.startsWith("http://") || link.startsWith("https://");
    }
}
