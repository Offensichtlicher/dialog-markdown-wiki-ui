package me.offensichtlicher.wikiui;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import io.papermc.paper.registry.set.RegistrySet;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import me.offensichtlicher.wikiui.Markdown.Page;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

public final class WikiPlugin extends JavaPlugin implements Listener {

    private static final List<String> SAMPLE_PAGES = List.of("uebersicht.md", "freunde.md", "regeln.md");

    /**
     * Stand eines Reloads: Seiten in Tab-Reihenfolge und Seiten-ID → fertig gerenderter Dialogtext. Seiten mit Platzhaltern
     * fehlen in {@code cached} und werden in {@link #open} pro Spieler gebaut.
     */
    private record Wiki(List<Page> pages, WikiLayout layout, Map<String, Component> cached) {
    }

    private volatile Wiki wiki = new Wiki(List.of(), null, Map.of());

    @Override
    public void onEnable() {
        Path pageDir = getDataPath().resolve("pages");
        if (Files.notExists(pageDir)) SAMPLE_PAGES.forEach(p -> saveResource("pages/" + p, false));
        try {
            reload();
        } catch (IOException | RuntimeException e) {
            getSLF4JLogger().error("Wiki konnte nicht geladen werden", e);
        }
        getServer().getPluginManager().registerEvents(this, this);
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> event.registrar().register(
                Commands.literal("wiki")
                        .executes(ctx -> openFor(ctx.getSource(), null))
                        .then(Commands.literal("reload")
                                .requires(s -> s.getSender().hasPermission("wiki.reload"))
                                .executes(ctx -> {
                                    try {
                                        reload();
                                        ctx.getSource().getSender().sendMessage(Component.text(wiki.pages().size() + " Wiki-Seiten geladen", NamedTextColor.GREEN));
                                    } catch (IOException | RuntimeException e) {
                                        getSLF4JLogger().error("Wiki konnte nicht neu geladen werden", e);
                                        ctx.getSource().getSender().sendMessage(Component.text("Fehler: " + e.getMessage(), NamedTextColor.RED));
                                    }
                                    return 1;
                                }))
                        .then(Commands.argument("seite", StringArgumentType.word())
                                .suggests((ctx, b) -> {
                                    wiki.pages().forEach(p -> b.suggest(p.id()));
                                    return b.buildFuture();
                                })
                                .executes(ctx -> openFor(ctx.getSource(), StringArgumentType.getString(ctx, "seite"))))
                        .build(),
                "Öffnet das Wiki"));
    }

    private void reload() throws IOException {
        Path packAssets = getServer().getPluginsFolder().toPath().resolve("CraftEngine/resources/wiki-ui/resourcepack/assets");
        FontMetrics fm;
        try (InputStream widths = getResource("vanilla-widths.txt")) {
            fm = new FontMetrics(widths, packAssets);
        }
        List<Page> loaded = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        try (Stream<Path> files = Files.list(getDataPath().resolve("pages"))) {
            // sortiert, damit bei doppelten IDs ("Regeln.md" und "regeln.md") immer dieselbe Datei gewinnt
            for (Path f : files.sorted().toList()) {
                String id = Markdown.pageId(f.getFileName().toString());
                if (id == null || !Files.isRegularFile(f)) continue;
                if (!Key.parseableValue(id)) { // die ID reist als Key im Klick (WikiLayout.CLICK_NAMESPACE)
                    getSLF4JLogger().warn("Seite {} übersprungen: Dateiname nur aus a-z 0-9 _ - . erlaubt", f.getFileName());
                    continue;
                }
                if (!seen.add(id)) { // sonst zwei Tabs, aber nur eine Seite in der Map
                    getSLF4JLogger().warn("Seite {} übersprungen: Seiten-ID \"{}\" gibt es schon", f.getFileName(), id);
                    continue;
                }
                try {
                    loaded.add(Markdown.parse(id, Files.readString(f)));
                } catch (RuntimeException e) { // eine kaputte Seite darf nicht das ganze Wiki mitnehmen
                    getSLF4JLogger().warn("Seite {} übersprungen: {}", f.getFileName(), e.toString());
                }
            }
        }
        loaded.sort(Comparator.comparingInt(Page::order).thenComparing(Page::id));
        for (Page p : loaded) {
            if (p.parent() != null && loaded.stream().noneMatch(q -> q.id().equals(p.parent()))) {
                getSLF4JLogger().warn("Seite {}: parent \"{}\" gibt es nicht, sie bekommt einen eigenen Tab", p.id(), p.parent());
            }
        }
        WikiLayout layout = new WikiLayout(fm);
        boolean papi = getServer().getPluginManager().isPluginEnabled("PlaceholderAPI");
        wiki = new Wiki(List.copyOf(loaded), layout, prerender(loaded, layout, papi));
    }

    /** Baut jede Seite vorab, die nicht pro Spieler gebaut werden muss; Seiten mit Platzhaltern fehlen, solange PAPI läuft. */
    static Map<String, Component> prerender(List<Page> pages, WikiLayout layout, boolean papi) {
        // ohne PAPI blieben Platzhalter ohnehin wörtlich stehen, pro Spieler neu zu rendern würde nichts ändern
        Map<String, Component> cached = new HashMap<>();
        for (Page p : pages) if (!papi || !Markdown.hasPlaceholders(p)) cached.put(p.id(), layout.render(pages, p));
        return Collections.unmodifiableMap(cached);
    }

    @EventHandler
    public void onCustomClick(PlayerCustomClickEvent event) {
        if (!event.getIdentifier().namespace().equals(WikiLayout.CLICK_NAMESPACE)) return;
        if (!(event.getCommonConnection() instanceof PlayerGameConnection game)) return;
        String pageId = event.getIdentifier().value();
        getServer().getScheduler().runTask(this, () -> open(game.getPlayer(), pageId)); // Event kann vom Netzwerk-Thread kommen
    }

    /** Dialoge kann nur ein Spieler sehen; die Konsole bekommt einen Hinweis statt stillem Nichtstun. */
    private int openFor(CommandSourceStack source, String pageId) {
        if (!(source.getExecutor() instanceof Player player)) {
            source.getSender().sendMessage(Component.text("/wiki kann nur ein Spieler öffnen.", NamedTextColor.RED));
            return 0;
        }
        return open(player, pageId);
    }

    private int open(Player viewer, String pageId) {
        Wiki w = wiki; // einmal lesen: Seiten, Layout und Cache stammen so aus demselben Reload
        if (viewer == null) return 0;
        if (w.pages().isEmpty()) {
            viewer.sendMessage(Component.text("Das Wiki ist gerade nicht verfügbar.", NamedTextColor.RED));
            return 0;
        }
        List<Page> tabs = WikiLayout.tabs(w.pages()); // Unterseiten haben keinen Tab und sind nie die Startseite
        String id = pageId != null ? pageId.toLowerCase(Locale.ROOT) : (tabs.isEmpty() ? w.pages() : tabs).getFirst().id();
        Page page = w.pages().stream().filter(p -> p.id().equals(id)).findFirst().orElse(null);
        if (page == null) {
            viewer.sendMessage(Component.text("Unbekannte Wiki-Seite: " + pageId, NamedTextColor.RED));
            return 0;
        }
        Component cached = w.cached().get(id);
        Component body = cached != null ? cached : w.layout().render(w.pages(), page, s -> Papi.apply(viewer, s));
        viewer.showDialog(Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.text("Wiki", NamedTextColor.GRAY))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(List.of(DialogBody.plainMessage(body, WikiLayout.BODY_WIDTH)))
                        .build())
                // dialog_list ohne Einträge = keine Vanilla-Buttons, alles Bedienbare steckt im Text
                .type(DialogType.dialogList(RegistrySet.valueSet(RegistryKey.DIALOG, List.<Dialog>of())).build())));
        return 1;
    }
}
