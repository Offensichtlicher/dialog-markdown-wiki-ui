package me.offensichtlicher.wikiui;

import com.mojang.brigadier.arguments.StringArgumentType;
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
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import me.offensichtlicher.wikiui.Markdown.Page;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

public final class WikiPlugin extends JavaPlugin implements Listener {

    private static final List<String> SAMPLE_PAGES = List.of("uebersicht.md", "freunde.md", "regeln.md");

    /** Seiten-ID → fertig gerenderter Dialogtext, in Tab-Reihenfolge; einmal pro Reload gebaut. */
    private volatile Map<String, Component> rendered = Map.of();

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
                        .executes(ctx -> open(ctx.getSource().getExecutor(), null))
                        .then(Commands.literal("reload")
                                .requires(s -> s.getSender().hasPermission("wiki.reload"))
                                .executes(ctx -> {
                                    try {
                                        reload();
                                        ctx.getSource().getSender().sendMessage(Component.text(rendered.size() + " Wiki-Seiten geladen", NamedTextColor.GREEN));
                                    } catch (IOException | RuntimeException e) {
                                        getSLF4JLogger().error("Wiki konnte nicht neu geladen werden", e);
                                        ctx.getSource().getSender().sendMessage(Component.text("Fehler: " + e.getMessage(), NamedTextColor.RED));
                                    }
                                    return 1;
                                }))
                        .then(Commands.argument("seite", StringArgumentType.word())
                                .suggests((ctx, b) -> {
                                    rendered.keySet().forEach(b::suggest);
                                    return b.buildFuture();
                                })
                                .executes(ctx -> open(ctx.getSource().getExecutor(), StringArgumentType.getString(ctx, "seite"))))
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
        try (Stream<Path> files = Files.list(getDataPath().resolve("pages"))) {
            for (Path f : files.filter(f -> f.toString().endsWith(".md")).toList()) {
                String id = f.getFileName().toString().replace(".md", "").toLowerCase();
                if (!Key.parseableValue(id)) { // die ID reist als Key im Klick (WikiLayout.CLICK_NAMESPACE)
                    getSLF4JLogger().warn("Seite {} übersprungen: Dateiname nur aus a-z 0-9 _ - . erlaubt", f.getFileName());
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
        WikiLayout layout = new WikiLayout(fm);
        Map<String, Component> out = new LinkedHashMap<>();
        for (Page p : loaded) out.put(p.id(), layout.render(loaded, p));
        rendered = Collections.unmodifiableMap(out);
    }

    @EventHandler
    public void onCustomClick(PlayerCustomClickEvent event) {
        if (!event.getIdentifier().namespace().equals(WikiLayout.CLICK_NAMESPACE)) return;
        if (!(event.getCommonConnection() instanceof PlayerGameConnection game)) return;
        String pageId = event.getIdentifier().value();
        getServer().getScheduler().runTask(this, () -> open(game.getPlayer(), pageId)); // Event kann vom Netzwerk-Thread kommen
    }

    private int open(Audience viewer, String pageId) {
        Map<String, Component> all = rendered;
        if (viewer == null) return 0;
        if (all.isEmpty()) {
            viewer.sendMessage(Component.text("Das Wiki ist gerade nicht verfügbar.", NamedTextColor.RED));
            return 0;
        }
        Component body = pageId == null ? all.values().iterator().next() : all.get(pageId.toLowerCase());
        if (body == null) {
            viewer.sendMessage(Component.text("Unbekannte Wiki-Seite: " + pageId, NamedTextColor.RED));
            return 0;
        }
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
