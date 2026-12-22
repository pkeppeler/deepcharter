---
status: accepted
---

# Terminal repair is one world-wide, versioned state, and a terminal type is a link in a chain

*Superseded by [ADR 0204](0204-one-fuse-powers-the-town.md) (#2198), which is built: power replaces the repair chain.* *Earlier:*

*Partly superseded by [ADR 0200](0200-no-craft-stands-before-the-first-upgrade.md) (#2193): terminals are no longer repaired by inserting crafted parts in a prerequisite chain; one fuse at the gate powers them (#2198, #2205). The world-wide, versioned state, the access policy and the unbreakable blocks stand. Decided 2026-12-22 and not built yet: until its issue lands, the build still does what this ADR says.*

The colony's terminals are repaired once per world: when any charter fixes one, every charter can use it (SPEC section 3). The repair state is one `SavedData` (`terminal/RepairState`), keyed by terminal type. It holds the parts inserted so far, and a terminal is repaired when all of its parts are in. Players reach it only through `Terminals`, which validates every request and fires `TerminalEvents.REPAIRED`.

- **Repair state on the block entity**: rejected. A world has one colony terminal per type but may have more blocks of a type (outposts, #64 and later), and the repair must be shared. The block entity holds no data: it marks a block as a working terminal and names its type.
- **Repair state per charter**: rejected. It contradicts SPEC section 3.
- **Versioned through `Versioned.codec`**: the saved form is `{version, terminals}`. Data of another version loads as `Unreadable`, is written back unchanged, and every use throws. This is [ADR 0006](0006-pod-seams-attachments-and-events.md) and [ADR 0007](0007-charters-are-one-versioned-saved-data.md) again, with the same datafixer type. `TerminalFrameworkTest.aFileFromAnOlderMinecraftLoadsUnchanged` guards it.
- **A type is registered with `TerminalTypes.register(id, parts[, prerequisite])`, or `registerAlwaysOnline(id, access)`.** That makes the block and its item and adds the block to the one block entity type. The prerequisite is what makes the repair order: parts go in only once the prerequisite is repaired. The four colony terminals are registered in order: pump, processor, upgrade, repair.
- **A type has an access policy and an optional repair.** `Access` is `CHARTER_ONLY` or `ANYONE`. A type with no repair is always online, has no offline screen and runs actions at once. The contract terminal of #72 is such a type, for anyone, because a player with no charter founds one there.
- **Parts are saved by item id**, so a part that a later build removes stays in the file instead of being dropped.

## Rules

- A request is checked in this order: the player is within 6 blocks of the block (eye to block centre), the block is a terminal, the player is on a charter (for `CHARTER_ONLY` types), the repair data is readable (for types with repair), then what it needs of the repair state. A refusal changes nothing and tells the player why.
- Unreadable repair data is refused as `STATE_UNREADABLE` and logged once. Gameplay code never throws on it, and the data is written back unchanged. Only explicit calls such as `Terminals.isRepaired` throw.
- An unrepaired terminal opens its repair menu, a slot per part, where the parts go in ([ADR 0099](0099-a-slotted-menu-is-a-server-authoritative-container-of-typed-slots-and-an-offline-terminal-is-one.md)). Every action needs a repaired terminal and a handler registered with `TerminalActions.register`.
- Terminals cannot be broken in survival (hardness -1, as bedrock), and the Wither and the Ender Dragon cannot break them: the blocks are in the tag `deepcharter:terminals`, which `wither_immune` and `dragon_immune` include. A new terminal block goes into that tag.

## Consequences

- A feature that adds a terminal screen registers an action handler on the server and an online screen on the client (`TerminalScreens.register`). It never reads or writes `RepairState` directly, except to ask whether its terminal is repaired through `Terminals.isRepaired`.
- A change to the saved shape bumps `RepairState.VERSION` and makes the decode read the old one too.
