---
status: accepted
---

# Chat wraps short of the cockpit's readout plate, through one mixin

Issue #1888. On the smallest supported window (854x480 at GUI scale 2, a 427x240 GUI) vanilla chat's lines reach under the cockpit's readout plate, which hangs at the right edge under the scanner. The first lava burn sends its line to chat at the moment the plate lights COOLANT DRY or COOLANT PRIMING, so the warning was unreadable exactly when it mattered (#1666's `pod-coolant-dry` still). `HudKeepClear` keeps the mod's own HUD parts apart; chat is vanilla's.

## Decision

- **Chat is narrowed, never covered.** While the plate shares rows with chat, chat wraps narrower, so its backdrop ends `chatGap` (cockpit theme, 2 GUI pixels) left of the plate. Both read in full: the warning, and the chat line beside it, which says what to do about it (load canisters at the pump, line with slag brick). Drawing the plate over chat would have cut that line, and would still cover it with chat open, since the open chat is drawn by the same HUD element.
- **Neither moves.** The plate hangs from the scanner, and lifting chat above it leaves no room on a 240 high GUI; moving either while chat shows would make it jump.
- **One mixin**, `client/pod/mixin/ChatWidthMixin`. Target: the return of the instance `ChatComponent.getWidth()`, which both the wrap of a new line and the drawing of each line and its backdrop read, so the two cannot disagree. It returns the smaller of vanilla's width and `ChatKeepsClear`'s cap. No Fabric event reaches chat's width, and the width option is the player's own setting, which the mod must not rewrite. An invoker (`ChatComponentAccess`) calls `refreshTrimmedMessages` to rewrap the lines chat already holds; `rescaleChat` would also scroll an open chat back to the bottom.
- **The cap is worked out once a client tick** from the plate as it draws now, and chat rewraps only when it changes: a warning that widens the plate rewraps chat once. Whether chat and the plate share rows is judged against chat's tallest page (the larger of the focused and unfocused height options), not the lines it shows now, so the narrower wrap's extra lines never move the test it was decided by. The cap never goes under vanilla's narrowest chat (40 GUI pixels).
- **The cap needs vanilla's chat geometry** (26.3): the lowest line's bottom 40 above the GUI's bottom, a backdrop from 4 left of the text to 8 past the wrap width, the whole scaled by the chat scale. These are figures in `ChatKeepsClear`; `ChatClearsPlateClientTest` measures chat with its own copy of them in `VanillaHudRows.chat` and the width vanilla's `getWidth()` really returns.

## Consequences

- On a GUI where the plate reaches chat's column (every GUI 240 high, which includes 1280x720 at scale 3), a seated pilot's chat is narrower than their setting, and longer lines wrap onto more rows. On foot, as a passenger, or on a GUI wide enough, chat is vanilla's.
- A Minecraft update that renames or changes `getWidth()` or `refreshTrimmedMessages` stops the game at launch (`defaultRequire: 1`); one that changes chat's geometry fails `ChatClearsPlateClientTest`, and both copies of the figures move together.
- Other mods that change chat's width see the cap applied after them; a mod that draws chat itself is not narrowed.
