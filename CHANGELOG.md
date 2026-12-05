# Changelog

Was sich je Release ändert, englisch, für die Notizen auf GitHub und die
Beschreibung der Versionen auf Hangar. Je Release ein Abschnitt
`## <version>` mit Stichpunkten; die Plattformen des Jars, die
Links und die Hinweise aus `NOTICE` setzt
[`.github/notizen.sh`](.github/notizen.sh) dazu. Siehe
[Entwicklung](docs/entwicklung.md), „Release“.

## 0.24.0

- **Renderer 0.23.0** inside. **Trees with `relief` need a full render:** the relief is drawn differently, so their updates stop with "neuer Renderer: erst /heroicmap render <folder>" until you run it, and players with the mod load such a tree once more. Trees without relief keep updating. **A new tree now packs `good`:** colours that differ by at most 2 per channel are merged before the lossless packing; at the test world such a tree takes 52 to 65 % of the bytes of the compact lossless packing. An existing tree keeps packing as it does. The renderer also unpacks chunks in about a third less time.
- **No way back to an older plugin** from a tree that packs `good`, `small` or `minimal`: the older renderer does not know the level, packs losslessly in its first update and removes the level from `map.json`. After that the tree counts as `maximal`; with `quality` set in the config, `/heroicmap repack` brings the level back.
- **`quality`: choose how precisely the maps are packed.** `renderer.quality` for all trees or `quality` on one tree: `minimal`, `small`, `good`, `maximal_compact` or `maximal`. Empty, the default, leaves every tree as it is. A full render carries the level and redraws every tile of a tree that packs differently; from `maximal` or `maximal_compact`, `/heroicmap repack` changes it without redrawing. Updates never carry the level, so the map keeps updating; until then, `/heroicmap status` and `/heroicmap check` say that tree and config differ and which command changes it, and for a tree offered to the mod that every player loads the map once more afterwards. A tree for the mod on `minimal` gets a yellow light: with the relief "Flach" in the mod, colour areas may show. `renderer.compact` still works and is deprecated; `quality: maximal_compact` is the new key. `/heroicmap compact` skips trees that pack `good`, `small` or `minimal`.
- **`/heroicmap repack [folder]`: change the level without redrawing the world.** A tree that packs `maximal` or `maximal_compact` and should pack differently is repacked from its own tiles; afterwards it equals a full render with that level. The level always comes from the config. `/heroicmap status` and `/heroicmap check` name `repack` where it works and `render` where only a full render does: from `good`, `small` or `minimal`, and for a tree that needs a full render anyway. Right after a server start, `repack` asks for one update first: only an update tells whether a tree needs a full render anyway. If a repack is interrupted, the tree's light stays yellow until `/heroicmap repack` has finished it; updates keep running meanwhile, and the schedule never repacks by itself. For a tree offered to the mod, every player loads the map once more afterwards.
- **Areas with their own quality reach the map.** Regions that another plugin marks through the API, for example towns, are now packed at least as precisely as their level says: every full render and every update passes the areas to the renderer. **The first update after this version redraws the tiles of areas that pack more precisely than their tree,** and players with the mod load those tiles again. An area at or below the level of its tree changes nothing, so a tree that packs `maximal` redraws nothing. When only the areas change, the next update applies them, even if nobody builds there. `renderer.quality-areas: false` turns this off; the first update afterwards redraws the tiles of areas that packed more precisely than their tree.
- **`/heroicmap setup`: a guided setup in the game.** A dialog for admins who do not want to edit files. It opens with traffic lights for everything the map depends on, and each light is a button: a click opens only that point, either its question or a short page saying what is wrong, where to change it and which command helps. "Der Reihe nach" walks through every point that can be set here and is not green, for a first setup. There are up to four questions, each with a sensible default and a sentence on what it does: load the textures from Mojang (with the full text of the consent and a choice of its own; the default is "not yet"), how the map looks (only as long as it has never been drawn), the web map and its port, and the map for the mod. A port that is taken or belongs to the game server turns red and comes with a free one as a suggestion. A summary shows every line that would change before anything is written, only for the points you opened; "Speichern" writes them at once and returns to the lights. The chat then says what to do next, with commands to click: restart, `/heroicmap render`, `/heroicmap setup`. In the mod step, "Schätzen" asks the renderer how long the first render takes and how much space it needs. Choosing the top-down look together with the mod gives one map for both. The dialog starts no run, and its changes take effect after a restart.
- **The web map starts on a fresh server.** Until the first render there was no tiles folder, and the web server ended with code 1 again and again; `/heroicmap check` showed the web map red without a useful reason. The plugin now creates the folder at start, so the web server runs right away and the lights for the maps say that nothing is drawn yet.
- **API: a fifth quality level, `MAXIMAL_COMPACT`,** between `GOOD` and `MAXIMAL`: the same pixels as `MAXIMAL` in smaller files, packed more slowly. In the areas file it reads `maximal_compact`. Plugins built against 0.23 keep working.
- **`/heroicmap check`: traffic lights for the setup.** One line for each thing the map depends on, green, red, yellow or grey, with the reason in a sentence and the next command where there is one: renderer, textures, world, free space, each view, the web map and its port, the mod download, other players, updates. If the web server ended, the plugin tries the port itself and says whether another program is using it; it only binds on the server's own address, for a moment, and never looks beyond the machine. Whether the port is open from outside it cannot see. Works from the console and without a renderer, changes nothing and starts no run.
- **`/heroicmap set`: change three settings without opening the file.** `set web an|aus` turns the web map on or off, `set web port <number>` changes its port, and `set mod an|aus` sets up or removes the map for the mod: it marks a view the mod can load, or adds one, and turns the web server on. The command edits only the lines it needs in `config.yml` and keeps every comment. It checks a new port first and suggests a free one. Where the file is written in a way it cannot edit safely, it changes nothing and prints the lines to enter by hand. **Changes take effect after a server restart;** until then `/heroicmap check` lists them.

## 0.23.0

- **Renderer 0.21.0** inside. **No full render and no change to the config:** tiles are drawn as with 0.20.2, and updates keep running. One thing to know for trees packed with `renderer.compact` or `/heroicmap compact`: the renderer packs compact tiles a little differently now, so the first update encodes every tile in the area it touches again. The picture stays the same, but a tile with other bytes gets a new ETag, and players with the mod load those tiles once more. Trees without compact packing do not change by a byte.
- **Faster updates with `cinematic`:** an update now redraws only along the path of each changed shadow instead of the whole rectangle around all of them. On the test world an update over 16 chunks took about half the time, 73.7 s instead of 148.7 s. Compact packing, light and smooth lighting got a few percent faster as well.
- **`/heroicmap compact` also packs the relief layer** of a tree with `relief`, so it takes longer by those tiles. Right after an aborted run it still packs, but until the next update has finished a second `compact` would encode the same tiles again; the log says so with a line `Hashes: keine neuen, solange … liegt`.
- **A `map.json` that cannot be read stops the run** and names its path, for a full render, an update and `/heroicmap compact` alike. Before, such a run went on as if the tree were new.
- **API: a region can ask for better tiles.** `Region.withQuality(Quality.GOOD)` asks the map to pack the tiles under a region at least that well, for example a town better than the wilderness. There are four levels, from the smallest files to the best picture: `MINIMAL`, `SMALL`, `GOOD` and `MAXIMAL`. Only the outline counts; the layer keeps its version, and neither the web map nor the mod load anything again. HeroicMap writes the areas to `plugins/HeroicMap/qualitaet/gebiete.json` and `/heroicmap status` lists them. The file is also the memory across restarts: an area that disappears is only dropped after ten minutes, so an update right after a restart does not redraw towns twice. **Not used by the renderer yet:** until a renderer with quality levels is inside, a quality changes nothing on the map. Plugins built against the API of 0.22 keep working.

## 0.22.2

- **Renderer 0.20.2** inside. **No full render and no change to the config:** tiles are drawn as with 0.20.1, updates keep running, and the mod needs no new version.
- **No seam at the edge of the world on the web map:** the coarse layer under the tiles now shows only fully opaque pixels, so nothing shines through where the world ends.
- **Pins look right in browsers that guard against fingerprinting:** such browsers answer with noise when a page reads its canvas back, and pins came out in wrong colours or noisy. The web map no longer reads the canvas back.
- **A run that continues after an abort no longer leaves holes on the map.** After a stop or `/heroicmap cancel` in the middle of a run, the next one first removed every tile it was about to redraw, and the map had gaps until each tile was back. It now removes only the tiles the aborted run had just written. Older tiles stay until they are redrawn, and tiles that stay the same keep their bytes, so browsers and the mod do not load them again. A tile the aborted run had already blanked is cleaned up.

## 0.22.1

- **Renderer 0.20.1** inside. **No full render and no change to the config:** only the web map changes. Tiles are drawn as with 0.20.0, updates keep running, and the mod needs no new version.
- **Regions and other shapes stay calm while zooming the web map:** they no longer jump in size or flicker when you zoom fast, and their outlines and lines keep their width instead of growing with each step and snapping back.
- **The mouse wheel zooms by how fast you turn it:** fast turning zooms farther, slow turning less. The web map uses the built-in wheel zoom of its map library again.

## 0.22.0

- **Renderer 0.20.0** inside. **Only trees with `relief` need one full render:** the relief is drawn differently than with 0.19.0. Until then each update of such a tree stops, and `/heroicmap status` says `neuer Renderer: erst /heroicmap render <tree>`. All other trees need no full render and keep updating. Redrawing a top-down tree of a large world takes 20 to 25 min, computed, not measured.
- **What the new relief costs in the download:** players who already have the map load almost all of a tree with `relief` again, spread over about two days by the daily abgleich.
- **New in the renderer:** Grass, flowers and dead bushes no longer cast a cross of light and dark in the relief. What the game counts as height, such as cacti, bamboo, pressure plates and lanterns, keeps it. Seen from above, plants from packs lose the empty space above and below their block before they lean; a tree with such a pack shows this only on redrawn tiles.
- **The web map and the mouse wheel:** The map reacts to the wheel at once, and one wheel event gives at most one zoom level. A zoom jump of two or more levels no longer hangs the map. An info panel under the pointer no longer stops the wheel unless its content can still scroll.
- **Updates no longer start while Paper saves.** With `update-minutes` a multiple of the chunk autosave interval, as recommended, every update started just when Paper saved the chunks loaded with the server. The next update drew those chunks again, and short-lived changes could be missing from the map. Updates now follow server ticks and start half a minute beside those saves. They keep running while the server pauses with nobody online, and slow down with the server under lag. On the test world, the web map showed a change after 72 s instead of 103 s in the median, and no state lasting 160 s went missing.

## 0.21.1

- **On Windows, updates stopped while the server kept a region open.** The check whether a tree rests read the time of each region file from the folder listing, and Windows does not refresh it while a file stays open, as Paper keeps regions. The plugin now asks each file for its time. Linux servers were not affected.

## 0.21.0

- **Renderer 0.19.0** inside. **Every tree needs one full render:** the renderer draws differently than 0.18.0. Until then each update stops, and `/heroicmap status` says `neuer Renderer: erst /heroicmap render <tree>`. New in it: plants seen from above lean 45° instead of lying flat, a relief layer next to the tiles of a tree with `relief`, and less memory in the first render. The web map now fetches the banner sprites together with a layer that has designs.
- **The relief layer in the download:** for a tree with `relief` and `download: true`, the mod can now also load the relief layer and its rest, so a player can see the map without relief or with `shadows` instead of the `slope` drawn into the tiles. The `freigabe` names both with their checksum and size in a new object `relief`; the token covers them. A daily abgleich lets both through in full, so after switching, the relief comes with the next abgleich. `bytes` still counts the tree alone, and without relief the `freigabe` is byte for byte as before; older mods load as they did.

## 0.20.2

- **Layers from other plugins cost less on the server thread:** `put` checks only its own object and `design` only its own design, no longer every design and every object of the layer. Setting 197 designs and 300 banners takes about 11 ms instead of 470 ms once warm, and about 0.2 s instead of 1.05 s right after a start.
- **Banner designs and head names count toward the 4 MiB of a layer** when they are set: each design with its size, each pin with a head with the 74 bytes its name takes once the head is fetched. Before, a layer near the limit could grow past it with many designs or heads; the map then kept its last valid state and the log said so.

## 0.20.1

- **The answer to `show` names every world of the server:** `welten` maps each world key, such as `minecraft:overworld`, to `{"uid": "…"}`, the world's UID, at most 64 worlds. A coming mod uses it to tell a reset world from the old one behind the same key and seed. Older mods ignore the field.

## 0.20.0

- **A zoom limit per layer:** `Layer.maxBlocksPerPixel(blocks)` in the API, or `maxBlocksPerPixel` in the head of a layer file, shows a layer only while one screen pixel shows at most that many blocks, such as regions only until the map is far out; farther out, views do not even load it. A number from 0 to 1024; 0, the default, means no limit. Also for action layers. The field goes into `layers.json` and the list for the mod only when set; web maps and mods that do not know it yet show the layer as before.

## 0.19.0

- **Renderer 0.18.0** inside. No full render needed. Updates write only the regions that changed and draw a changed chunk only from where it blocks the light, if nothing changed below; in a test, 42 % fewer tiles per update. The plugin resumes an aborted run with the new state as before. After the first finished run the state is in a new format; going back to an older plugin then needs a full render.
- **Quiet updates skipped:** the update every `update-minutes` no longer starts the renderer for a tree when nothing changed: no region file and no datapack written since its last finished run, and nothing left open by an aborted one. The first update after a restart, `/heroicmap update` and `/heroicmap render` always run. A tool that writes region files and keeps their old time goes unnoticed until then.
- **`karte.von` is gone.** A server no longer decides in its config that the mod shows another server's map; players decide in the mod instead, with a link in the map list (mod 0.2.69 and newer). Players who saw another server's map this way get the link once by themselves. If `karte.von` is still in `config.yml`, the log says so at start; it is not an error. Remove it after updating the mod on the players' side.
- **`karte.von-url` and `karte.von-oeffentlich` stay** for the public layers and images of another server, now on their own: `trees: []` is allowed with `karte.von-url`, and `karte.von-oeffentlich` needs `karte.von-url`. A tree with `download: true` is no longer an error there.
- **The answer to `show`** now carries the server's own name in both `karte` and `backend`.
- **`designs` in `layers.json`:** `layers.json` marks each layer with banner designs with `"designs": true`; a coming web map uses it to fetch the banner sprites together with the layer. Older web maps and mods ignore the field.

## 0.18.0

- **Renderer 0.17.0** inside. No full render needed, as long as no tree turns `relief` on; turning it on or off needs one full render of that tree.
- **Faster updates:** an update in which no chunk changed costs almost nothing, and an update rebuilds the coarser zoom levels only above new tiles.
- **Web map:** tiles are cached for one minute, regions on iso maps drag and zoom smoothly, and the map starts and zooms in without black gaps.
- **Relief on the map from above:** a tree with `camera: "top-north"` from `s` takes `relief: slope` or `relief: shadows`; `none`, the default, draws none. Not with `cinematic` or `flat`; the plugin refuses that at start. The folder stays the same, and with `download: true` the mod gets the tiles with relief. A changed value needs one full render of that tree, `/heroicmap render <folder>`; until then each update stops, and the status says "Relief geändert".

## 0.17.3

- **Renderer 0.16.0** inside. No full render needed.
- **Banners from the front:** the banner sprites of every tree now face the viewer like the top-down set, also on iso maps, so cloth and name stand straight. The plugin's `--banners` call at server start redraws them by itself.
- **Web map:** pins with a head (`Pin.withHead`) now show the face; pins, heads and banners keep their size on every zoom level, and far out only their names shrink smoothly and fade; with one top-down and one iso tree, a 2D/3D button replaces the list of trees, and the views with 1 and 2 px per block are gone from the web map.

## 0.17.2

- **The server's own name for the mod:** the answer to the mod's `show` now also carries `backend`, the name of this server, from the proxy or `karte.name`, never `karte.von`. With `karte.von: main`, build now also asks the proxy for its own name. Older mods ignore the field; a coming mod version uses it to keep what each server shows apart, also when two servers share one map. Without any name, the log line "Kein Proxy meldet …" now says so.

## 0.17.1

- **`webserver.ebenen-an`:** a list of layer ids, such as `["beispiel:staedte"]`, that are on when the web map opens; every other layer, also those of other plugins, starts off. What a viewer picks on the web map still wins. Empty, the default: each layer as its `visible` says. The mod is not affected.

## 0.17.0

- **Heads on pins:** a plugin can now show a pin of its layer as the face of a skin instead of the shield, with `Pin.withHead(texture)` in the API. It passes only the hash of a texture on textures.minecraft.net, the part after `/texture/`; HeroicMap fetches the skin itself, at most one per second, and keeps the head under `koepfe/` like the heads of players. Until the head is there, and if it cannot be fetched, the pin shows. At most 256 different heads per layer, also on layers with a permission. Web maps and mods that do not know heads yet show the pin.

## 0.16.4

- **Renderer 0.15.3** inside: it also reads version 2 of the leaf-colour data contract `heroicmap:leaf_colors`, with a secondary and a blossom colour per group. Both are checked but not drawn yet; leaves look exactly as with version 1. No full render needed.
- **tokio 1.54.1** in the renderer, against RUSTSEC-2026-0386.

## 0.16.3

- **Renderer 0.15.2** inside: on the web map, pins and banners with their names shrink to half per zoom level once a pixel shows more than 16 blocks, so city names far out no longer pile up; a name that would fall below 6 pixels is hidden. Only the web map changes; no full render needed.

## 0.16.2

- **Renderer 0.15.1** inside: on the web map, a click into an area that has only a name and no panel no longer leaves a focus box around it in Chromium, and the arrow keys move the map again afterwards. No full render needed.
- **rustls-webpki 0.103.16** in the renderer, against RUSTSEC-2026-0382.

## 0.16.1

- **No misleading "no proxy" line:** behind a proxy, the plugin now waits 10 seconds after the first join without the BungeeCord channel before it logs that no proxy reports it. The proxy sometimes registers the channel just after the join; then only the line with the server's name appears.
- **Larger sync:** a sync may now load up to half of the full download instead of 10 %. A mod before 0.2.67 asks in a dialog before such a sync; from 0.2.67 on it loads it silently.
- **`karte.von`, number of layers in the log:** the line with the number of layers fetched from the other server now also appears when that number changes, not only after an error.

## 0.16.0

- **Renderer 0.15.0** inside, with biomes from the world's datapacks: the renderer now reads the datapacks of the world itself, from `level.dat` and `datapacks/`, as folders or zips, the way the game picks them. Grass, leaves and water take the colours of their biomes instead of looking like plains. Each world whose datapacks carry biomes, banner patterns or dimensions needs one full render; `/heroicmap status` then says `neue Assets: erst /heroicmap render <tree>`. A pack that so far came unpacked through `renderer.data` should be removed there, or it comes twice.
- **`--cache-dir` on every run:** the plugin now always passes `plugins/HeroicMap/client-jar` as the cache, also without consent to the client jar, because the renderer keeps the world's datapacks there.
- **`renderer.nexo`:** with `true`, the map draws the custom blocks of Nexo with their own textures instead of the vanilla block they sit on. The plugin unpacks the `assets/` of Nexo's generated pack into `plugins/HeroicMap/nexo/` and passes it as the last asset root; furniture stays out, it is entities. Each new pack needs one full render; `/heroicmap status` then says `neue Assets: erst /heroicmap render <tree>`, also after a change to `renderer.assets` or `renderer.data`.
- **Quieter start with `karte.von`:** while the other server is still starting, errors fetching its layers in the first 60 seconds are logged as info instead of warnings. An error that lasts longer is then logged once as a warning.

## 0.15.0

- **Heads on the web map:** with login on the web map, each player's face from their skin, with the hat layer as in the game, replaces the dot for themselves and the players they see. The plugin fetches skins only from `textures.minecraft.net` and stores small 8 × 8 images under `koepfe/` in the tiles root; heads unused for 30 days, or beyond 4096, are removed. Without a skin, or with `karte.von`, the dot stays.
- **Renderer 0.14.0** inside: layers on the web map move with the map without stutter, each viewer can reorder them, and the server delivers the players' heads. No full render needed.

## 0.14.1

- **`karte.von-oeffentlich`:** a server with `karte.von` can point the mod to the public address of the other server's web map. The mod then loads the images and banners of the layers there, and this server needs no web server of its own. "Open in browser" is off on it, since its login would not work there.
- **No trees needed with `karte.von`:** `trees: []` is allowed then. The server renders nothing itself; before, the plugin refused to start with "trees: kein Baum".

## 0.14.0

- **One map per server behind a proxy:** the plugin tells the companion mod the name of the map, so two servers with the same world no longer share one folder in the mod. The name comes from the proxy via `GetServer` on the BungeeCord channel: Velocity answers with `bungee-plugin-message-channel = true`, or a plugin on the proxy does. The plugin only asks when Paper runs behind a proxy with forwarding (Velocity forwarding or BungeeCord mode); otherwise set `karte.name` in `config.yml`.
- **Show another server's map in the mod:** with `karte.von: main`, a server such as a building copy of the world tells the mod to use the map folder of `main`: the map downloaded there, the same waypoints, regions and own layers. It has no download of its own; the map updates on `main`. With `karte.von-url`, it fetches the public layers of `main` over HTTP from its web server.

## 0.13.3

- **Renderer 0.13.1** inside: an update that is cancelled, for example by a server stop, no longer makes the next update much larger; with cinematic it grew many times over with each cancel. No full render needed. A tree that already grew large after many cancelled updates is faster with one full render.

## 0.13.2

- **Invisible players stay hidden:** a player hidden by a vanish plugin (metadata `vanished`) or hidden from a viewer (`hidePlayer`) no longer appears as another player on the map, neither in the mod nor on the web map. They still see the others.

## 0.13.1

- **Renderer 0.13.0** inside: other players on the web map, seen as in the mod; about 30 % less memory for flat maps. No full render needed.

## 0.13.0

- **Renderer 0.12.0** inside: it serves the players on the web map and the recognition by IP. No full render needed: maps rendered with renderer 0.11.0 keep updating.
- **Players on the web map:** a player recognized on the web map sees themselves and the players they would see in the companion mod, by the same rules (`show`, `heroicmap.show`, Simple Voice Chat). Without Simple Voice Chat, only themselves.
- **Recognized by IP:** when the browser comes from the IP of exactly one player online, the web map recognizes them without `/karte anmelden`, for viewing only; clicking buttons still needs `/karte anmelden`. `/karte ip aus` turns this off for a player. New keys `webserver.trusted-proxy` for a reverse proxy and `webserver.erkennen-url` for a second, IPv4-only name of the map, so that browsers with IPv6 are recognized too.
- **For admins behind a reverse proxy:** set `webserver.trusted-proxy` to the IP the proxy connects from, for example `["127.0.0.1"]`, and let the proxy overwrite `X-Real-IP` (nginx: `proxy_set_header X-Real-IP $remote_addr;`). Without both, recognition by IP only sees the proxy and recognizes nobody. For browsers with IPv6, point `webserver.erkennen-url` to a second name of the map with only an IPv4 address.
- **Open in the browser from the mod:** the companion mod can ask the plugin for the same login as `/karte anmelden` and open the web map with it, also without `webserver.url`. Same rules: `heroicmap.web`, one link per 15 s.
- **Losing `heroicmap.web` ends web map sessions:** when a player who logged in on the web map joins without the permission, the plugin logs them out everywhere, as `/karte abmelden` does.
- **Button labels without §:** `HeroicMapApi.button` rejects a label with formatting codes. The companion mod removes them, and the web map would show them as they are.
- **Fewer writes:** the plugin writes the files of a player for the web map only while they look at it.

## 0.12.0

- **Log in on the web map:** players run `/karte anmelden` in game and get a link. Logged in, the web map shows them their action layers and the buttons of the layer API, and a click there is the same event for the plugin as a click in the companion mod. `/karte abmelden` ends every session of the player. New permission `heroicmap.web`, by default everyone. The link needs `webserver.url`.

## 0.11.0

- **Action layers and buttons** in the [layer API](https://github.com/VonNekyia/heroic-map-renderer-plugin/blob/main/docs/api.md): a plugin can show each player objects of their own, and hang buttons below the panel of objects, also of layers of other plugins. A click in the companion mod is an event for the plugin that owns the button. The web map follows in a later release.

## 0.10.1

- **Renderer 0.11.0** inside: seen from above, grass, flowers, crops and seagrass now lie flat on their block instead of disappearing, in the views from the top and in the flat map.
- **Full render needed** for maps with look `map` and `flat`: renderer 0.11.0 draws them differently (drawing stand 4 and 5). Maps with look `cinematic` keep updating.

## 0.10.0

- **Renderer 0.10.0** inside: the companion mod can now download a whole map in one stream instead of tile by tile, which is much faster behind a proxy and can resume after an interruption.
- **Faster map downloads:** the built-in web server now reads tiles with four threads instead of one, so tiles that are not cached by the system no longer come from the disk one by one.
- **No full render needed:** maps rendered with renderer 0.9.2 keep updating.

## 0.9.4

- **Renderer 0.9.2** inside: in the tilted views of the web map, regions no longer show fog inside their edge; only the edge and the wall remain. Seen from above, regions keep their fill. No full render needed.

## 0.9.3

- **Renderer 0.9.1** inside, with a smoother web map: edges and lines of regions no longer jump up and down over houses and walls, and a short stretch behind a house stays solid instead of dashed. The fog at the edge of a region is a band 16 blocks wide inside the edge, with a fixed pattern. No full render needed.

## 0.9.2

- **Server name for the mod:** with `download.server-name`, such as `play.example.net`, the plugin tells the mod a fixed name, and the mod keeps its maps under that name instead of the address the player typed. Only a hostname is accepted; anything else is left out with a line in the log.

## 0.9.1

- **Downloads and the web map stay fast under load:** the web server no longer runs at the lowest priority. On a busy machine the map download in the mod dropped to under 1 MB/s; at normal priority it stays near 90 MB/s. Renders still run at the lowest priority.

## 0.9.0

- **Shapes on the ground under leaves:** renderer 0.9.0 writes the ground without leaves next to the heights, and the web map lays regions, circles and lines on it, so they no longer float above forests. At the first update after start, the plugin calls `--heights` once for every tree that does not have it yet, about a minute per tree on a large world; no tile changes.
- **Renderer 0.9.0** inside.

## 0.8.0

- **Banners of secret layers in the mod:** the mod asks for the sprite of a banner in a layer with `permission` over the plugin channel and gets it with the rights of the layer, at most 20 requests per player and second. The layer list marks such layers as `secret`.

## 0.7.0

- **Banners drawn by the renderer:** every banner design of a layer now gets its sprite from the renderer, in each tree's camera, with and without the crown of a capital. The plugin calls the renderer's `--banners` at start, after design changes and after a run that adds a tree; a layer's `version` changes when its sprites do, so the web map reloads them. Banners of layers with `permission` are drawn too, but reach the mod only in a later release.
- **Renderer 0.8.0** inside: banner sprites and the web map that shows them. Only trees with `flat: true` need one `/heroicmap render`; map and cinematic trees keep updating.

## 0.6.0

- **Render one tree:** `/heroicmap render <tree>` renders only that tree, with tab completion. When a new renderer needs a full render, the status names each tree that needs one.
- **Banner designs** in layer files and in the [layer API](https://github.com/VonNekyia/heroic-map-renderer-plugin/blob/main/docs/api.md): a banner names a design of its layer, a base colour and up to 16 patterns as in the game, and may carry the crown of a capital. The renderer will draw such banners in a later release; until then the map shows the banner's image.

## 0.5.0

- **One jar again** for Windows and Linux on x86_64, and one version per release on Hangar. The renderer inside is packed with xz and unpacked once per version, as before.
- **Flat view:** a tree with `flat: true` renders the flat map of the renderer: from above, one pixel per block, in its own folder `top-north-s-flat`.
- **Renderer 0.7.0** inside: the flat view, the ground under mangrove roots stays visible, and the web map writes names in its map font with panels dark like in the mod.
- **Full render needed:** renderer 0.7.0 draws differently. After the update, every tree needs one `/heroicmap render`; until then updates stop, and `/heroicmap status` says so.
- **Layer API on JitPack under the release tag,** such as `v0.5.0`: JitPack now takes the files from the GitHub release instead of building them, so it no longer fails at random.

## 0.4.0

- **Banners:** a new object for places such as towns, an image of up to 32 × 64 pixels drawn pixel for pixel, with a panel; in layer files and through the [layer API](https://github.com/VonNekyia/heroic-map-renderer-plugin/blob/main/docs/api.md) as `MapObject.Banner`.
- **More for the companion mod:** banners, labels and lines now reach the mod as well.
- **Panels in the mod:** the mod asks the server for the panel of an object when the pointer rests on it, also for layers with a permission.
- **Renderer 0.6.0** inside: the web map draws banners, keeps pins and banners the same size on every zoom level and opens a panel when the pointer rests on an object.
- **No full render needed:** maps rendered with renderer 0.4.0 or 0.5.0 keep updating.

## 0.3.3

- **Map sync fixed:** the daily sync no longer stops with "budget used up" when more than a tenth of the map changed; it downloads its share and the rest follows with the next sync or a full download.

## 0.3.2

- **Layers on the web map:** pins, labels, regions, circles and lines, in 2D and isometric, lying on the terrain.
- **Layer API** for other plugins (`HeroicMapApi`), see the [API docs](https://github.com/VonNekyia/heroic-map-renderer-plugin/blob/main/docs/api.md).
- **Renderer 0.5.0** inside.
