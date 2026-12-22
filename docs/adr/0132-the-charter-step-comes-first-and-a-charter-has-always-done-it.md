---
status: accepted
---

# The charter step comes first, and a charter has always done it

*Partly superseded by [ADR 0200](0200-no-craft-stands-before-the-first-upgrade.md) (#2193): chapter 1 is no longer how a new player is told to sign on, and the gathering and crafting steps behind the charter step go (#2202). A player on no charter still completes no Directive, and a charter has always done the charter step. Decided 2026-12-22 and not built yet: until its issue lands, the build still does what this ADR says.*

*Status note ([ADR 0206](0206-the-first-chapters-follow-the-first-run-and-ask-for-no-craft.md), #2218): the chat line "Sign on at the contract terminal first: Directives wait on it." is gone, since no shipped step has a vanilla criterion. A line on joining says where to sign on.*

Amends [ADR 0065](0065-the-handbooks-directives-are-a-quest-map-and-earlier-miners-pencil-paths-continue-it-past-layer-2.md) (#843, progress before a charter) and departs in one store from [ADR 0107](0107-a-step-added-to-a-shipped-chapter-reaches-old-saves-once-through-a-version-bump.md) (a step added to a shipped chapter reaches old saves through a version bump). Issue #1585, a user decision of 2026-11-27.

Until now a player on no charter made Directive progress of their own (`PersonalHandbookData`), which carried into a charter they founded. The user decided that founding or joining a charter is chapter 1's first step and that every other step waits on it.

## Decision

- **The first step is `handbook/welcome/join_charter`**: found a charter at the colony's contract terminal, or apply to join one.
- **A player on no charter completes no Directive.** `Directives.fire` and the progress poll record nothing for them. The first deed that would have counted (a step's vanilla criterion, such as picking up a log) says in chat: "Sign on at the contract terminal first: Directives wait on it." It shows once until the player logs out. It goes to chat, not the action bar, so it never replaces a refusal or hazard line there, and the deeds our own code fires (pod polls, terminal actions, crossings) do not send it. Recipe discoveries, Notes and pencil paths found before a charter still carry into it, as ADR 0065 says.
- **A charter has always done the step, so it is derived, not migrated.** `HandbookProgress` records it for a charter whenever a member joins the server, founds, joins or revives it, and at the top of every poll. The poll records it before reading what is done, so a charter saved before #1585 announces no chapter it had already finished. `HandbookProgressData` stays at version 2. This is the departure from ADR 0107. The grant has no condition, since every charter was founded by someone. It must also reach a charter that has no saved entry at all, and a load-time reader cannot see that charter.
- **The personal store follows ADR 0107.** `PersonalHandbookData` goes to version 3. A version 2 entry that finished chapter 1 as it stood before #1585 gets the new step (`DirectiveCarry.beforeTheGate`). A version 1 entry gets the charcoal step first, then this. So a player on no charter, or a leaver who falls back to their own progress, does not see a finished chapter 1 reopen and the chapters after it hidden again. Play adds nothing to this store's directives any more; only saved ones are read, shown on no charter and carried into a charter the player founds.

## Consequences

- A player who gathered wood or crafted a table before founding must do it again once on a charter. Founding clears the step markers the charter lacks, as joining already did (ADR 0013).
- A build from before this change reads a version 3 personal store as `Unreadable`, as ADR 0107 accepts for every bump.
- The next step added to a shipped chapter bumps both stores again, as ADR 0107 says. The charter step is the one exception, because every charter meets it by existing.
