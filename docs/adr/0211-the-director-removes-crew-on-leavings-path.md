---
status: accepted
---

# The Director removes crew on leaving's path

Charters are open by default ([#2197](https://github.com/pkeppeler/deepcharter/issues/2197)), so anyone on a server can join one and spend its account. The Director can remove a crew member at the contract terminal (#2213).

- **Removing is leaving, done to someone else.** `Charters.remove` and `Charters.leave` end in the same code: the same roster change, events and syncs. Their Mole, place, progress and the charter's debt do what they do on leaving, because nothing tells the two apart after the roster changes.
- **A seated player keeps their seat, and a line that is on stays on.** Leaving ejects nobody, so removing ejects nobody, and a player on the winch is not dropped down a shaft. So a removed pilot still seated in a crewmate's Mole can drive it until they climb out; once out they cannot board it or clip to it again.
- **A player in no charter may use the Mole they hold.** The Mole stays on the old charter's books until they sign on, in town, so without this a player removed or gone while deep in the dig is stranded beside their own Mole. They board it, drive it, clip to its winch and use its hold, jettison, slag rack and consumables until they sign on or found a charter. `PodComponents.mayUse` decides it, from the hangar's record of who holds which Mole; an unreadable record answers no. They still cannot tow with it, take another crew's cable off it or fit a reserve tank. It gives nobody else anything, and not their old charter's other Moles or its tug. The old charter's crew may still use the Mole until it moves. Charter-only terminals still refuse a player without a charter; the contract terminal serves anyone.
- **The server holds the first press,** as the hangar's write-off does: who it was for, from which charter and when. Only a confirming action removes (a plain press re-arms, since the screen's clock and the server's ticks can differ), only that player, only after `ContractState.CONFIRM_DELAY_TICKS`, within `ContractState.ARM_WINDOW_TICKS`, by a player who is still the Director. A stale screen therefore removes nobody else.
- **A removal of an offline player is saved** in the charter data (version 6) until they next join, then told once.
- **The press names the player by id,** an exception to ADR 0018, so two members who share a name can both be removed.
- **A removed player is a former member,** as a leaver is, so they can revive the charter if it goes dormant ([ADR 0026](0026-a-dormant-charter-is-revived-by-the-first-player-who-asks.md)).
- **With approval off a removed player can join again at once.** The crew list says so and offers to turn approval on. There is no ban list: approval is the control.
- **The crew list sends every name,** unlike the capped lists of [ADR 0018](0018-the-contract-terminal-sends-its-own-state-by-name.md), because a member who cannot be listed cannot be removed. The screen scrolls it.
