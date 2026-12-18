package me.offensichtlicher.wikiui;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarkdownTest {

    @Test
    void detectsOnlyRealPlaceholders() {
        assertFalse(Markdown.hasPlaceholders(Markdown.parse("x", "50 % bis 100 %")));
        assertFalse(Markdown.hasPlaceholders(Markdown.parse("x", "50% bis 100%")));
        assertFalse(Markdown.hasPlaceholders(Markdown.parse("x", "%player%")));
        assertTrue(Markdown.hasPlaceholders(Markdown.parse("x", "Bis 100% %player_name%")));
        assertTrue(Markdown.hasPlaceholders(Markdown.parse("x", "[Profil](https://stats.example/u/%player_name%)")));
    }

    @Test
    void titleCommandsTooltipsAndPageLinksStayStatic() {
        assertFalse(Markdown.hasPlaceholders(Markdown.parse("x", "---\ntab-title: Hallo %player_name%\n---\nText")));
        assertFalse(Markdown.hasPlaceholders(Markdown.parse("x", "[Msg](/msg %player_name% hi \"Hallo %player_name%\")")));
        assertFalse(Markdown.hasPlaceholders(Markdown.parse("x", "[Seite](%player_name%.md)")));
    }

    @Test
    void fillReplacesEachPlaceholderAndCleansOnlyTheValue() {
        assertEquals("Q&A Rot", Markdown.fill("Q&A %x_y%", s -> "&cRot"));
        assertEquals("Bis 100% Max", Markdown.fill("Bis 100% %player_name%", s -> "Max"));
        assertEquals("Gold!", Markdown.fill("%a_b%", s -> "§x§f§f§a§a§0§0Gold&#FFAA00!"));
        assertEquals("zwei Zeilen", Markdown.fill("%a_b%", s -> "zwei\nZeilen"));
        assertEquals("ok", Markdown.fill("%player_name%", s -> s.equals("%player_name%") ? "ok" : "falsch"));
    }

    @Test
    void valuesAreInsertedLiterallyAndNeverExpandedAgain() {
        assertEquals("5$ \\o/", Markdown.fill("%a_b%", s -> "5$ \\o/"));
        assertEquals("%c_d% X", Markdown.fill("%a_b% %c_d%", s -> s.equals("%a_b%") ? "%c_d%" : "X"));
        assertEquals("%unbekannt_x%", Markdown.fill("%unbekannt_x%", UnaryOperator.identity()));
    }

    @Test
    void valuesCannotAddLinksBoldOrBlocks() {
        Markdown.Page p = Markdown.parse("x", "- %a_b% und [Profil](https://stats.example/u/%player_name%)");
        Markdown.Block b = Markdown.resolve(p.blocks().getFirst(),
                s -> s.equals("%a_b%") ? "**fett** [x](https://evil.example)\n# Kopf" : "Max");
        assertEquals("**fett** [x](https://evil.example) # Kopf und ", b.spans().get(0).text());
        assertNull(b.spans().get(0).link());
        assertFalse(b.spans().get(0).bold());
        assertEquals("https://stats.example/u/Max", b.spans().get(1).link());
        assertEquals(p.blocks().getFirst().prefix(), b.prefix());
    }

    /** Paper baut aus dem Link sofort eine URI; ein wörtlicher oder ungültiger Wert ließe die Seite nie öffnen. */
    @Test
    void urlValuesAreEncodedSoTheLinkStaysAValidUri() {
        Markdown.Block b = Markdown.parse("x", "[Profil](https://stats.example/u/%player_name%)").blocks().getFirst();
        for (UnaryOperator<String> value : List.<UnaryOperator<String>>of(UnaryOperator.identity(),
                s -> "Max Mustermann", s -> "50%", s -> "a/../b?x=\"1\"")) {
            String link = Markdown.resolve(b, value).spans().getFirst().link();
            assertDoesNotThrow(() -> URI.create(link), link);
        }
        assertEquals("https://stats.example/u/Max%20Mustermann", Markdown.resolve(b, s -> "Max Mustermann").spans().getFirst().link());
        assertEquals("https://stats.example/u/a%2F..%2Fb", Markdown.resolve(b, s -> "a/../b").spans().getFirst().link());
    }

    /** Ein Wort ohne Leerzeichen wird zeichenweise umbrochen, das kostet mit der Länge überproportional Zeit auf dem Main-Thread. */
    @Test
    void longValuesAreCut() {
        assertEquals(256, Markdown.fill("%a_b%", s -> "x".repeat(5000)).length());
        assertEquals(256, Markdown.fill("%a_b%", s -> "😀".repeat(300)).codePoints().count());
        assertEquals("kurz", Markdown.fill("%a_b%", s -> "kurz"));
    }

    /** Fremde Erweiterungen können werfen; dann bleibt der Platzhalter stehen, statt die Seite mitzunehmen. */
    @Test
    void aFailingExpansionKeepsThePlaceholder() {
        UnaryOperator<String> broken = s -> {
            throw new IllegalStateException("Datenbank weg");
        };
        assertEquals("Rang: %vault_rank%", Markdown.fill("Rang: %vault_rank%", broken));
        Markdown.Block b = Markdown.parse("x", "[Profil](https://stats.example/u/%player_name%)").blocks().getFirst();
        String link = Markdown.resolve(b, broken).spans().getFirst().link();
        assertDoesNotThrow(() -> URI.create(link), link);
    }

    @Test
    void frontMatterValuesMayBeQuotedLikeYaml() {
        Markdown.Page p = Markdown.parse("x", "---\ntab-title: \"Kanal #1\" # Kommentar\norder: '2'\n---\nText");
        assertEquals("Kanal #1", p.title());
        assertEquals(2, p.order());
        assertEquals("Regeln", Markdown.parse("x", "---\ntab-title: Regeln # Kommentar\n---\n").title());
    }

    /** Farbtags verschwinden aus dem Text, damit WikiLayout die Breite wie ohne Farbe misst. */
    @Test
    void colorTagsColorTextWithoutChangingIt() {
        List<Markdown.Span> s = spans("a <#FF8800>b</#ff8800> c");
        assertEquals(List.of("a ", "b", " c"), s.stream().map(Markdown.Span::text).toList());
        assertEquals(TextColor.color(0xFF8800), s.get(1).color());
        assertEquals(Markdown.TEXT, s.get(2).color());

        s = spans("<red>x **y** [z](regeln.md)"); // offen bis zum Zeilenende
        assertEquals(NamedTextColor.RED, s.get(0).color());
        assertEquals(NamedTextColor.RED, s.get(1).color());
        assertTrue(s.get(1).bold());
        assertEquals(Markdown.LINK, s.get(3).color());

        s = spans("<gold>a <red>b</red> c</gold> **<aqua>d</>**");
        assertEquals(List.of(NamedTextColor.GOLD, NamedTextColor.RED, NamedTextColor.GOLD, Markdown.TEXT, NamedTextColor.AQUA),
                s.stream().map(Markdown.Span::color).toList());
        assertTrue(s.get(4).bold());

        assertEquals("<b>nein</b> <foo> <#12345>", spans("<b>nein</b> <foo> <#12345>").getFirst().text());
        assertEquals(Markdown.H1, Markdown.parse("x", "# Kopf").blocks().getFirst().spans().getFirst().color());
    }

    @Test
    void valuesCannotAddColors() {
        Markdown.Block b = Markdown.resolve(Markdown.parse("x", "%a_b%").blocks().getFirst(), v -> "<red>x");
        assertEquals("<red>x", b.spans().getFirst().text());
        assertEquals(Markdown.TEXT, b.spans().getFirst().color());
    }

    private static List<Markdown.Span> spans(String line) {
        return Markdown.parse("x", line).blocks().getFirst().spans();
    }
}
