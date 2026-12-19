# wiki-ui

Ein Paper-Plugin, das ein Server-Wiki direkt im Spiel anzeigt. `/wiki` öffnet ein Fenster mit Tabs links und der
Seite rechts. Die Seiten sind Markdown-Dateien im Plugin-Ordner.

![Das Wiki im Spiel](docs/screenshot.png)

- Jede `.md`-Datei wird ein Tab.
- Links springen zu anderen Seiten oder öffnen eine URL, etwa den Discord.
- Spieler brauchen keinen Mod. Das Fenster ist ein Vanilla-Dialog, Rahmen und Tabs kommen aus einem Resource Pack.
- `/wiki reload` lädt geänderte Seiten ohne Neustart.

## Voraussetzungen

- Paper 26.2
- [CraftEngine](https://github.com/Xiao-MoMi/craft-engine), liefert das Resource Pack an die Spieler aus
- optional [PlaceholderAPI](https://placeholderapi.com), für [Platzhalter](#platzhalter) in den Seiten

## Installation

1. `./gradlew build` ausführen und das Jar aus `build/libs/` nach `plugins/` legen.
2. `src/main/craftengine/wiki-ui` nach `plugins/CraftEngine/resources/wiki-ui` kopieren.
3. Server starten. Beim ersten Start legt das Plugin drei Beispielseiten in `plugins/WikiUI/pages/` an.

## Befehle

| Befehl          | Wirkung                                         |
|-----------------|-------------------------------------------------|
| `/wiki`         | öffnet das Wiki auf der ersten Seite            |
| `/wiki <seite>` | öffnet eine bestimmte Seite                     |
| `/wiki reload`  | lädt alle Seiten neu (Permission `wiki.reload`) |

## Seiten schreiben

Der Dateiname ist die Seiten-ID, die in Links und in `/wiki <seite>` verwendet wird. Erlaubt sind `a-z 0-9 _ - .`;
Großbuchstaben werden kleingeschrieben, andere Namen überspringt das Plugin. Ergeben zwei Dateien dieselbe ID
(`Regeln.md` und `regeln.md`), wird nur die erste geladen und die zweite im Log gemeldet. Eine Seite `reload.md` lässt
sich nicht über `/wiki reload` öffnen, weil das der Befehl zum Neuladen ist; über Tabs und Links geht sie trotzdem.

```markdown
---
tab-title: Freunde
order: 2              # optional, sonst sortiert nach Dateiname
parent: uebersicht.md # optional, macht die Seite zur Unterseite (siehe unten)
---

# Überschrift 1
## Überschrift 2
### Überschrift 3
- Aufzählung
1. nummeriert
Text mit **fett** und [Link](andere-seite.md) oder [Discord](https://discord.gg/…)
```

### Unterseiten

Steht im Kopf `parent: uebersicht.md`, bekommt die Seite keinen eigenen Tab, sondern gehört als Unterseite zu
`uebersicht.md`. So lässt sich langer Inhalt in kleine Abschnitte gliedern, und die Links darauf stehen gesammelt auf
der zentralen Seite. Beim Lesen einer Unterseite bleibt der Tab der Elternseite markiert, „Seite x/y“ zählt nur Tabs.
Erreichbar ist eine Unterseite über Links und über `/wiki <seite>`; einen Zurück-Link schreibt man selbst, etwa
`[← Übersicht](uebersicht.md)`. Unterseiten dürfen selbst wieder Unterseiten haben. Gibt es die Elternseite nicht, meldet
das Plugin das im Log und zeigt die Seite als normalen Tab.

```markdown
---
tab-title: Experten-Skills
parent: uebersicht.md
---
```

Tab-Titel bis zur Breite von „Experten-Skills“ passen ganz hinein, längere werden hinten abgeschnitten.

### Commands und Tooltips

Ein Link, dessen Ziel mit `/` beginnt, ist ein Command. Klickt der Spieler darauf, führt er ihn aus, als hätte er ihn
selbst getippt, also mit seinen eigenen Rechten. Der optionale Text in `"…"` hinter dem Ziel ist der Tooltip beim
Drüberfahren und wird als [MiniMessage](https://docs.papermc.io/adventure/minimessage/format/) gelesen. Das gilt für
alle Links, nicht nur für Commands. Ohne Tooltip zeigt der Hover das Ziel selbst an.

```markdown
- [/spawn](/spawn "<green>Teleportiert dich zum Spawn") - zurück zum Spawn
- [Nach Hause](/home bett "<gold><b>Home</b></gold><newline><gray>Setzen mit /sethome")
- [Regeln](regeln.md "Bitte zuerst lesen") oder [Discord](https://discord.gg/… "<#5865F2>Unser Discord")
```

Im Ziel sind `)` und `"` nicht erlaubt, im Tooltip kein `"`. Für Argumente von MiniMessage-Tags `'` verwenden.
Eine URL mit Leerzeichen oder einem einzelnen `%` ist ungültig und bleibt ohne Klick; Leerzeichen als `%20` schreiben.
Im Seitentext wirken von MiniMessage nur die Farben (siehe [Farben](#farben)), weil das Layout jedes Wort pixelgenau
vermisst und andere Tags die Breite ändern würden.

Jede Markdown-Zeile wird eine Zeile im Wiki. Zu lange Zeilen werden umbrochen, aufeinanderfolgende Zeilen aber nicht
zu Absätzen zusammengefügt. Ein einzelnes Wort, das breiter als das Panel ist (z.B. eine lange URL), wird zeichenweise
umbrochen. Ein ungültiger `order`-Wert sortiert die Seite ans Ende.

### Farben

Text lässt sich wie in [MiniMessage](https://docs.papermc.io/adventure/minimessage/format/) einfärben, mit Hex-Farben
oder den benannten Farben (`red`, `gold`, `dark_aqua`, …). Geschlossen wird mit dem passenden Endtag, mit `</>` oder gar
nicht: dann gilt die Farbe bis zum Ende der Zeile. Fett und Links funktionieren auch in farbigem Text, Links behalten
aber ihre Linkfarbe. Andere MiniMessage-Tags wie `<b>` oder `<gradient>` bleiben im Seitentext stehen, wie sie sind.

```markdown
## <#22c55e>Grüne Überschrift
Text mit <#ff8800>orangem</#ff8800> und <red>rotem **fettem**</red> Teil.
<gray>Die ganze Zeile ist grau.
```

Bei verschachtelten Farben die innere mit ihrem Namen schließen (`</red>`): `</>` schließt die äußere.

### Platzhalter

Ist [PlaceholderAPI](https://placeholderapi.com) installiert, werden `%…%`-Platzhalter beim Öffnen für den Spieler
eingesetzt, der das Wiki ansieht. Die Erweiterungen dazu lädt man über PlaceholderAPI nach, für `%player_…%` etwa mit
`/papi ecloud download Player`.

```markdown
Hallo %player_name%, du bist gerade in %player_world%.
[Deine Statistik](https://stats.example/u/%player_name%)
```

Das gilt im Seitentext und in Link-Zielen mit `http(s)://`. Titel (`tab-title`), Commands, Tooltips und Links auf andere
Seiten bleiben, wie sie sind. Werte erscheinen ohne Farbe, und Markdown in einem Wert wird nicht ausgewertet: Ein
Spielername wird also nie zu einem Link. In Link-Zielen wird der Wert URL-kodiert (`Max Mustermann` →
`Max%20Mustermann`). Werte über 256 Zeichen werden abgeschnitten. Ohne PlaceholderAPI bleibt der Text unverändert
stehen. Zeichen, die das Plugin nicht vermessen kann, wie Icons aus anderen Resource Packs oder Emoji, schätzt es. Steht
so ein Zeichen in einem Wert, kann die Zeile ein paar Pixel verrutschen.

Seiten ohne Platzhalter baut das Plugin einmal pro `/wiki reload`, Seiten mit Platzhaltern bei jedem Öffnen neu. Wie
schnell das geht, hängt vor allem von den Erweiterungen hinter den Platzhaltern ab.

## Entwicklung

`./gradlew runServer` startet einen Testserver mit Paper 26.2 und `online-mode=false`. Er spiegelt das Pack nach
`run/plugins/CraftEngine/resources/wiki-ui`. CraftEngine ist nicht im Repo: Das Paper-Plugin-Jar herunterladen und
nach `libs/` legen. Der erwartete Dateiname steht in `gradle.properties`. Beim ersten Start die EULA in
`run/eula.txt` akzeptieren. Lädt der Client das Pack nicht, in `run/plugins/CraftEngine/config.yml`
`self-host.ip: localhost` setzen.

Texturen, `font/ui.json` und `src/main/resources/vanilla-widths.txt` erzeugt `tools/gen_assets.py`. Die Ergebnisse liegen
im Repo, neu erzeugen muss man sie nur, wenn sich das Aussehen ändert. Dafür braucht man Pillow und das Minecraft-Client-Jar
26.2 (für die Zeichenbreiten), z.B. aus `.minecraft/versions/26.2/26.2.jar`:

```
python3 -I tools/gen_assets.py <pfad/zum/minecraft-client-26.2.jar>
```

## Lizenz

Code und eigene Grafiken: [MIT](LICENSE). Minecraft-Schriftdaten gehören Mojang und fallen nicht darunter.
