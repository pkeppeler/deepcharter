---
status: accepted
---

# Charter accounts show on vanilla's scoreboard sidebar

The friends server's host asked for a sidebar listing every charter with its money, as a friendly score ([#1940](https://github.com/pkeppeler/deepcharter/issues/1940)). It must list dormant charters, move when a balance changes, reach a player who joins after the change, stay off the cockpit, the scanner and the other HUD panels, and let each player hide it.

## Decision

- **The rows are a vanilla scoreboard objective.** `CharterSidebar` keeps a dummy objective, `deepcharter_accounts`, on the server's scoreboard: one score per charter. Vanilla sorts the rows highest first, saves them with the world, and sends them to every player, including one who joins later, so the mod adds no payload and no client cache. In Minecraft "the sidebar" is this panel, which is what the host named.
- **A row's holder is the charter's id.** The holder name is the charter's UUID, so no player name can share it, and it never starts with `#`, which vanilla hides. The row shows the charter's name as the score's display name and the exact balance, `$12,345` in green, as a fixed number format. The title is `CHARTER ACCOUNTS`, in capitals like the Company's other labels.
- **A long name is cut to 14 characters**, the last an ellipsis, so on the narrowest GUI (320 wide) a maximum-length name with a $9,999,999 balance stays clear of the crosshair. Vanilla draws the row as it is sent, so the cut is made on the server. A wider row, such as a balance in the billions, makes the sidebar step aside from the crosshair instead (below).
- **The score only sorts.** It is the balance capped at `Integer.MAX_VALUE`. Two charters at or past the cap ($2,147,483,647) tie, and vanilla orders a tie by holder, so the richer can sit below the poorer while both rows show their exact balances. No charter is near that today; breaking the tie would need a second sort key that vanilla's sidebar does not have.
- **One hook covers every balance change.** Every sale, purchase, repair, bonus and payroll goes through `Charters.deposit` or `Charters.spend`, which fire `CharterEvents.ACCOUNT_CHANGED`; founding fires `FOUNDED`. Server start rebuilds every row and drops rows whose charter is gone. A change that finds the objective missing, or holding another number of rows than there are charters, rebuilds every row rather than writing one, so a host's `/scoreboard objectives remove` or `/scoreboard players reset` never leaves the sidebar listing only the charters that changed since. While the saved charters are unreadable, a rebuild logs a warning and leaves the rows as they were.
- **The slot is claimed only when the mod makes the objective, and only if the slot is empty.** A host who puts their own objective there, or clears the slot (`/scoreboard objectives setdisplay sidebar`), keeps that choice across restarts: the objective still exists, so the mod never touches the slot again. A host who removes the objective itself gets it back on the next change or restart, every row rebuilt, and in the slot again if the slot is empty. Clearing the slot is the way to turn it off.
- **The client gates vanilla's element; it does not redraw it.** `CharterSidebarHud` replaces `VanillaHudElements.SCOREBOARD` with a wrapper. While the slot shows the charters' objective, the wrapper calls vanilla's element only if the player has not hidden it (B, `CharterSidebarKeys`) and if its box overlaps no other `HudKeepClear` rectangle and not the crosshair. B says on the action bar what is true after the press: hidden, shown, shown again when the player leaves the pod or when its spot is clear, or, with fewer than two charters, that the accounts show once there are two, or, while the slot shows a host's objective or none, that the server's sidebar is not showing charter accounts. The box is vanilla's own geometry from 26.3's `Hud.displayScoreboardSidebar`, measured over the 15 rows vanilla draws in its order, registered with `HudKeepClear` while it draws. Seated, the cockpit and the scanner's bezel cover the right of the screen, so the sidebar steps aside there and comes back on foot. With fewer than two charters it draws nothing (amendment below). A host's own objective in the slot draws as vanilla draws it.
- **Hidden is per session.** Hiding lasts until the client restarts, as the wreck locator's fold does.

## Amendment: two charters or more (#2266)

With one charter the sidebar and the money line at the bottom left read the same name and amount. The client draws the sidebar only while the objective holds two or more charters' own rows (a debt row is not a charter), so it comes and goes as charters are founded, with no rejoin. The server's objective and slot are unchanged, so a host's choice still holds. Below two charters B changes nothing and says why without naming itself. The money line carries the debt (#2272), so nothing is lost on screen.

With two or more, the money line leaves out what the drawn sidebar says of the player's own charter, so no figure shows twice. It is back, with its debt, whenever the sidebar is not drawn (hidden with B, covered, seated) or does not list that charter in its 15 rows. If the rows cut the debt row only, the line says just what is owed. The client knows its row by the holder name the charter view carries.

## Considered options

- **A mod HUD panel in the cockpit's style, with its own sync payload.** It would match the CRT look and could be placed anywhere. But it needs a payload sent to everyone on every change and on join, a client cache, its own sort and its own layout, all of which vanilla's scoreboard already has. It would also reinvent a control every Minecraft player knows, which the player-experience checklist warns against.
- **Vanilla's sidebar, drawn as it is.** It cannot be hidden per player (display slots are world-wide), and it would sit on the cockpit in the seat.
- **Move the sidebar down or up when it would cover something, instead of hiding it.** On the narrow GUIs the right half of the screen is the cockpit's when seated, so there is often no free place; stepping aside is simpler and the Done when accepts it.
- **Claim the slot on every start or change.** It would undo a host who cleared the slot.

## Consequences

- The objective stays in `scoreboard.dat` if the mod is removed: harmless, and `/scoreboard objectives remove deepcharter_accounts` clears it.
- The sidebar's look is vanilla's (white names on a dark backdrop), not the cockpit's theme. The money is green so it reads as money, not vanilla's red.
- If a game update changes vanilla's sidebar geometry, the keep-clear box is wrong until `CharterSidebarHud` follows it. `CharterSidebarClientTest` checks the drawn box against the pixels vanilla paints.
