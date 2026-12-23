---
status: accepted
---

# The Director removes crew on leaving's path

Charters are open by default ([#2197](https://github.com/pkeppeler/deepcharter/issues/2197)), so anyone on a server can join one and spend its account. The Director can remove a crew member at the contract terminal (#2213).

- **Removing is leaving, done to someone else.** `Charters.remove` and `Charters.leave` end in the same code: the same roster change, events and syncs. Their Mole, place, progress and the charter's debt do what they do on leaving, because nothing tells the two apart after the roster changes.
- **A seated player keeps their seat.** Leaving ejects nobody, so removing ejects nobody: a player thrown out in a bore would be on foot deep down with no charter to send a tug. They cannot board again once out, and like a leaver they cannot open the hold, jettison, or use a consumable on the charter's Mole from the seat. The cost is that a removed pilot can drive a crewmate's Mole until they climb out; the charter tows it back.
- **The server holds the first press,** as the hangar's write-off does: who it was for, from which charter and when. Only a confirming action removes (a plain press re-arms, since the screen's clock and the server's ticks can differ), only that player, only after `ContractState.CONFIRM_DELAY_TICKS`, within `ContractState.ARM_WINDOW_TICKS`, by a player who is still the Director. A stale screen therefore removes nobody else.
- **A removal of an offline player is saved** in the charter data (version 6) until they next join, then told once.
- **The press names the player by id,** an exception to ADR 0018, so two members who share a name can both be removed.
- **A removed player is a former member,** as a leaver is, so they can revive the charter if it goes dormant ([ADR 0026](0026-a-dormant-charter-is-revived-by-the-first-player-who-asks.md)).
- **With approval off a removed player can join again at once.** The crew list says so and offers to turn approval on. There is no ban list: approval is the control.
- **The crew list sends every name,** unlike the capped lists of [ADR 0018](0018-the-contract-terminal-sends-its-own-state-by-name.md), because a member who cannot be listed cannot be removed. The screen scrolls it.
