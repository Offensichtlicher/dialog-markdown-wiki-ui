package me.offensichtlicher.wikiui;

import me.clip.placeholderapi.PlaceholderAPI;
import org.bukkit.entity.Player;

/**
 * Einziger Ort mit PlaceholderAPI-Klassen. Nur aufrufen, wenn PAPI beim Reload lief (WikiPlugin cacht sonst jede Seite),
 * denn ohne PAPI fehlt die Klasse zur Laufzeit.
 */
final class Papi {

    private Papi() {
    }

    static String apply(Player player, String placeholder) {
        return PlaceholderAPI.setPlaceholders(player, placeholder);
    }
}
