package me.offensichtlicher.wikiui;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import me.offensichtlicher.wikiui.Markdown.Block;
import me.offensichtlicher.wikiui.Markdown.Page;
import me.offensichtlicher.wikiui.Markdown.Span;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Baut den kompletten Dialog als einen Textblock: jede Zeile ist exakt {@link #WIDTH} breit, damit das zeilenweise
 * Zentrieren des Dialogs nichts verschiebt. Rahmen und Tabs sind Bild-Glyphen, Positionen entstehen aus Leerzeichen-Glyphen.
 */
final class WikiLayout {

    static final int BODY_WIDTH = 405;  // Breite des plain_message
    static final int WIDTH = 391;       // jede Zeile; < BODY_WIDTH, damit nichts umbricht
    // Abstände nach der Reihe 2/4/8/12/16, gemessen von der Innenkante des Rahmens bis zur Tinte der Schrift.
    // Eine Advance ist Tinte + 1 px, deshalb endet Text rechts bei x + Breite - 1.
    static final int FRAME = 9;                     // Pfosten/Balken bis zur Innenkante (tools/wood/corner.png)
    static final int PAD = 8;                       // Innenabstand von Kopf und Panel, waagerecht und senkrecht
    private static final int HEADER_LINES = 6;      // ui/header: 51 px ab y 1, Titel in Zeile 2, "Wiki" in Zeile 3 (tools/gen_assets.py)
    private static final int HEADER_TEXT_X = FRAME + PAD;
    private static final int HEADER_TEXT_END = WIDTH - 1 - FRAME - PAD + 1; // Advance-Ende des letzten Zeichens
    private static final int TAB_WIDTH = 94;        // = tools/gen_assets.py; Label-Platz 77 px, genau "Experten-Skills"
    static final int PANEL_X = TAB_WIDTH + 6;       // rechtes Inhaltspanel
    private static final int PANEL_WIDTH = WIDTH - 1 - PANEL_X; // = tools/gen_assets.py, endet wie der Kopf bei x 390
    static final int TEXT_X = PANEL_X + FRAME + PAD;
    static final int TEXT_END = PANEL_X + PANEL_WIDTH - FRAME - PAD + 1;
    /** Leere Panelzeilen über und unter dem Text; mit den verschobenen Rahmen-Glyphen ergibt das genau {@link #PAD}. */
    private static final int PAD_ROWS = 1;
    static final int SLICE = 128;                   // Streifenbreite aus tools/gen_assets.py (Client-Font-Atlas fasst max. 256 px)
    private static final int TAB_LABEL_X = 1 + PAD; // 1 px Kontur, dann PAD
    private static final int TAB_LABEL_MAX = TAB_WIDTH - 1 - PAD - TAB_LABEL_X + 1;

    private static final TextColor UNTINTED = NamedTextColor.WHITE; // Rahmen-Texturen sind farbig, nicht einfärben
    private static final TextColor TAB_LABEL = Markdown.TEXT;
    private static final TextColor TAB_LABEL_ACTIVE = Markdown.H1;
    /** Klicks auf Seiten senden {@code wikiui:<seiten-id>} als Custom Click; WikiPlugin hört darauf. Der Server merkt sich nichts. */
    static final String CLICK_NAMESPACE = "wikiui";

    private final FontMetrics fm;

    WikiLayout(FontMetrics fm) {
        this.fm = fm;
    }

    /** null, wenn die ID kein gültiger Key-Wert ist: dann kann es auch keine Seite dazu geben (WikiPlugin lädt solche nicht). */
    private static ClickEvent openPage(String pageId) {
        return Key.parseableValue(pageId) ? ClickEvent.custom(Key.key(CLICK_NAMESPACE, pageId)) : null;
    }

    /** null, wenn Adventure die URL ablehnt (Leerzeichen, einzelnes %): sonst nähme ein Tippfehler den ganzen Reload mit. */
    private static ClickEvent openUrl(String url) {
        try {
            return ClickEvent.openUrl(url);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Eine Zeile aus Elementen an absoluten x-Positionen; dazwischen Leerzeichen-Glyphen. */
    private final class Line {
        private final List<Component> parts = new ArrayList<>();
        private int cursor;

        Line put(int x, Component c, int advance) {
            parts.add(space(x - cursor));
            parts.add(c);
            cursor = x + advance;
            return this;
        }

        Line glyph(int x, String texture, TextColor color, ClickEvent click) {
            if (!fm.hasGlyph(texture) && fm.hasGlyph(texture + "_0")) { // breite Textur, in Streifen zerlegt
                for (int i = 0; fm.hasGlyph(texture + "_" + i); i++) glyph(x + i * SLICE, texture + "_" + i, color, click);
                return this;
            }
            FontMetrics.Glyph g = fm.glyph(texture);
            TextComponent c = Component.text(Character.toString(g.codepoint())).font(g.font()).color(color)
                    .shadowColor(ShadowColor.none()).clickEvent(click);
            return put(x, c, g.advance());
        }

        Component build() {
            parts.add(space(WIDTH - cursor));
            return Component.textOfChildren(parts.toArray(Component[]::new));
        }
    }

    private Component space(int amount) {
        return amount == 0 ? Component.empty() : Component.text(fm.space(amount)).font(Key.key("wiki", "ui"));
    }

    /** Seiten mit eigenem Tab: ohne parent, oder mit einem parent, den es nicht gibt (ein Tippfehler versteckt die Seite nicht). */
    static List<Page> tabs(List<Page> pages) {
        return pages.stream().filter(p -> p.parent() == null || pages.stream().noneMatch(q -> q.id().equals(p.parent()))).toList();
    }

    /** Der Tab, unter dem {@code page} hängt: läuft die parent-Kette hoch. */
    private static Page tabOf(List<Page> tabs, List<Page> pages, Page page) {
        // shortcut: Zyklen (a → b → a) enden nach pages.size() Schritten ohne Tab; melden, falls das jemand baut
        for (int i = 0; page != null && i <= pages.size(); i++) {
            if (tabs.contains(page)) return page;
            String parent = page.parent();
            page = pages.stream().filter(p -> p.id().equals(parent)).findFirst().orElse(null);
        }
        return null;
    }

    Component render(List<Page> pages, Page current) {
        return render(pages, current, UnaryOperator.identity());
    }

    /** {@code value} füllt die Platzhalter im Inhalt; {@code current} bleibt das Original, Seitenzahl und aktiver Tab hängen daran. */
    Component render(List<Page> pages, Page current, UnaryOperator<String> value) {
        List<Page> tabs = tabs(pages);
        Page active = tabOf(tabs, pages, current);
        List<Line> lines = new ArrayList<>();
        for (int i = 0; i < HEADER_LINES + 1; i++) lines.add(new Line());

        // Kopf: Rahmen über HEADER_LINES Zeilen, Titel, rechts die Seitenzahl
        lines.get(0).glyph(0, "ui/header", UNTINTED, null);
        int titleX = HEADER_TEXT_X;
        String title = fit(current.title(), true, HEADER_TEXT_END - titleX);
        lines.get(2).put(titleX, Component.text(title, Markdown.H1, TextDecoration.BOLD), fm.width(title, true));
        String pageNo = "Seite " + (tabs.indexOf(active) + 1) + "/" + tabs.size();
        lines.get(3).put(titleX, Component.text("Wiki", Markdown.H2), fm.width("Wiki", false));
        int pageNoWidth = fm.width(pageNo, false);
        lines.get(3).put(HEADER_TEXT_END - pageNoWidth, Component.text(pageNo, Markdown.TEXT), pageNoWidth);

        // Rumpf: Rahmen-Zeile, PAD_ROWS Luft, Inhalt, PAD_ROWS Luft, Rahmen-Zeile; Tabs in jeder zweiten Zeile
        List<Line> content = new ArrayList<>();
        for (Block b : current.blocks()) content.addAll(wrap(Markdown.resolve(b, value)));
        int rows = Math.max(content.size() + 2 + 2 * PAD_ROWS, tabs.size() * 2 + 1);
        int first = lines.size();
        for (int r = 0; r < rows; r++) {
            Line line = new Line();
            String bg = r == 0 ? "ui/body_top" : r == rows - 1 ? "ui/body_bottom" : "ui/body_mid";
            int tab = (r - 1) / 2;
            if (r % 2 == 1 && tab < tabs.size()) tab(line, tabs.get(tab), tabs.get(tab) == active);
            line.glyph(PANEL_X, bg, UNTINTED, null);
            lines.add(line);
        }
        // Text kommt nach dem Hintergrund-Glyph, sonst übermalt der Rahmen die Schrift
        List<Component> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            int c = i - first - 1 - PAD_ROWS;
            Line line = c >= 0 && c < content.size() ? merge(lines.get(i), content.get(c)) : lines.get(i);
            if (i > 0) out.add(Component.newline());
            out.add(line.build());
        }
        return Component.textOfChildren(out.toArray(Component[]::new));
    }

    private Line merge(Line into, Line text) {
        into.parts.add(space(-into.cursor));
        into.parts.addAll(text.parts);
        into.cursor = text.cursor;
        return into;
    }

    private void tab(Line line, Page page, boolean active) {
        ClickEvent click = openPage(page.id());
        HoverEvent<Component> hover = HoverEvent.showText(Component.text(page.title() + " öffnen", Markdown.H2));
        line.glyph(0, active ? "ui/tab_active" : "ui/tab", UNTINTED, click);
        String label = fit(page.title(), false, TAB_LABEL_MAX);
        line.put(TAB_LABEL_X, Component.text(label, active ? TAB_LABEL_ACTIVE : TAB_LABEL).clickEvent(click).hoverEvent(hover),
                fm.width(label, false));
    }

    /** Kürzt {@code text} von hinten, bis er in {@code max} Pixel passt. */
    private String fit(String text, boolean bold, int max) {
        while (!text.isEmpty() && fm.width(text, bold) > max) text = text.substring(0, text.offsetByCodePoints(text.length(), -1));
        return text;
    }

    /** Bricht einen Block bis {@link #TEXT_END} um. Liefert Zeilen, deren x schon im rechten Panel liegt. */
    private List<Line> wrap(Block block) {
        List<Line> out = new ArrayList<>();
        Line line = new Line();
        int indent = 0;
        if (block.prefix() != null) {
            indent = fm.width(block.prefix().text(), false);
            line.put(TEXT_X, component(block.prefix()), indent);
        }
        int lineStart = TEXT_X + indent;
        boolean empty = true;
        boolean spaceBefore = false; // stand im Quelltext ein Leerzeichen vor dem Wort? "[Link](x)." bekommt sonst eine Lücke vor dem Punkt
        for (Span span : block.spans()) {
            String[] words = span.text().split(" ", -1);
            for (int i = 0; i < words.length; i++) {
                String word = words[i];
                if (i > 0) spaceBefore = true;
                if (word.isEmpty()) continue;
                // shortcut: angeklebte Stücke ("[Link](x)." / "un**fett**") brechen einzeln um, ein Punkt kann allein in die nächste Zeile rutschen; bei Bedarf als Gruppe messen
                int w = fm.width(word, span.bold());
                int full = TEXT_END - lineStart;
                if (w > full) { // passt nicht mal in eine leere Zeile (lange URL o.ä.): zeichenweise umbrechen
                    if (!empty) {
                        out.add(line);
                        line = new Line();
                    }
                    while (w > full) {
                        String piece = fit(word, span.bold(), full);
                        if (piece.isEmpty()) piece = word.substring(0, word.offsetByCodePoints(0, 1)); // ein Zeichen breiter als das Panel
                        line.put(lineStart, component(span.with(piece)), fm.width(piece, span.bold()));
                        out.add(line);
                        line = new Line();
                        word = word.substring(piece.length());
                        w = fm.width(word, span.bold());
                    }
                    empty = true;
                    if (word.isEmpty()) continue;
                }
                int gap = empty || !spaceBefore ? 0 : fm.width(" ", false);
                spaceBefore = false;
                if (!empty && line.cursor + gap + w > TEXT_END) {
                    out.add(line);
                    line = new Line();
                    empty = true;
                    gap = 0;
                }
                int x = empty ? lineStart : line.cursor + gap;
                line.put(x, component(span.with(word)), w);
                empty = false;
            }
        }
        out.add(line);
        return out;
    }

    private Component component(Span s) {
        TextComponent c = Component.text(s.text(), s.color()).decoration(TextDecoration.BOLD, s.bold());
        if (s.link() == null) return c;
        String link = s.link();
        // Commands schickt der Client mit den Rechten des Spielers, wie selbst getippt
        ClickEvent click = Markdown.isCommand(link) ? ClickEvent.runCommand(link) : Markdown.isUrl(link) ? openUrl(link) : openPage(link);
        return c.decorate(TextDecoration.UNDERLINED).clickEvent(click)
                .hoverEvent(HoverEvent.showText(s.hover() != null ? s.hover() : Component.text(link, Markdown.TEXT)));
    }
}
