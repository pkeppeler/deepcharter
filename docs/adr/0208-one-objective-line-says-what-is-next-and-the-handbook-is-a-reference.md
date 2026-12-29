---
status: accepted
---

# One objective line says what is next, and the handbook is a reference

Issue [#2202](https://github.com/pkeppeler/deepcharter/issues/2202), epic [#2193](https://github.com/pkeppeler/deepcharter/issues/2193). Reverses "nothing is pinned on screen", and supersedes the popup that named the next step ([ADR 0206](0206-the-first-chapters-follow-the-first-run-and-ask-for-no-craft.md)) and its join-chat line.

## Decision

- **One line on screen names the next thing to do.** The server decides it from an ordered table of states (`handbook/ObjectiveState`, each a case of `ObjectiveLine`), the first that holds winning. It cannot name a step already done.
- **Facts about a player's Mole come from their place in the hangar records,** from the pod when it is loaded, and from where it was last seen (`ObjectiveMemory`, on the player) when it is not. "Below" is more than 8 blocks under the town's ground or in a layer: the campaign world is one dimension.
- **Below, a player is sent up only** for the first sale ever, or when what they carry pays for the scanner.
- **An arrow only when it can be followed:** none from below at much the same height, and "up" or "down" with metres when the place is mostly that.
- **An open step never leaves the line blank** (#2303). When nothing open in the open chapters can be done yet, the line sends the player on to dig, a tug's pilot to get out.
- **A shut building's fuse in the pack is named with its breaker,** above the open step and below danger, fuel and a wreck, once the player is up in a lit town (#2303). It reads `Building`, so a new building needs no line. Where the fuse is neither carried nor sold, the line says where the dig finds it, for a dug fuse only; a crate or tow-job fuse gets no line of its own. The first tow's offer gets no line of its own: it is optional, and the hangar console that the player visits shows it.
- **The scanner is per Mole, the handbook per charter** (#2284). Once the crew has ticked "install the scanner", a member whose own Mole has none is walked through earning, selling and buying one. The player's memory keeps which Mole has had a scanner, and its pilot is left alone, so taking one out (to a bigger pod, or on purpose) is not undone. The terminal sells only to a parked pod, so a Mole that is not parked there is driven to it first, for the first player too. The Mole is what is read; the tick only says the crew is past that step, so a charter with nothing done is unchanged.
- **Walking keys are named once ever** (#2296), before a player signs on, until they have moved 4 blocks or boarded. A save from before the line counts as walked.
- **A respawn with a wrecked Mole says once, in chat, that the hangar console sells a tug** (#2269), with its price, debt and cable, and the line names the same console until the Mole is home. Not while the town is dark, when the console is dead.
- **Controls are prompted per player, not per charter,** and worded on the client: an unchanged binding reads as the action or key ("right-click", "Space"), a rebound one in brackets.
- **One hidden state.** The dismiss key drops one thing a press: the transmission, else the popups, else the line, which stays hidden across steps and relogs until the key shows it. Hiding, and logging in while hidden, say so on the action bar. No new key.
- **Adding a step is data:** a directive in a chapter file with `places` (an `ObjectivePlace`), `keys`, `aboard` when done from a seat and `before_charter` when done before signing on, and its line `deepcharter.objective.<step>` in `handbook.json`. A new place is a constant and its case. A step with a condition of its own, or one done before a charter (nothing records those yet), takes code. A new state is a constant at its place in the order and its case in `ObjectiveLine`; its target is any position, not only a town anchor.
- **The handbook's pages are bound by what they cover** (the chapter file's `pages`): a step, or something the player meets (`handbook/met/`: a hazard's hurt, heat, static from the first relay, a hand drill, an outpost, a listener, a light tower's part, trouble with a Mole). At most two per event. They show whether or not their chapter is open yet. Met events are ids beside the charter's directives, so the saved shape is unchanged.
- **A new book is short:** cover, slip, letter, contents, chapter 1, the next chapter's preview, one classified page and the page about the book itself. Chapters further on are not listed. Each controls sheet sits behind the chapters and arrives with its step; Appendix A arrives with the first sale.
- **Budgets** (#2753): the book must not get longer for a new player, so `deepcharter.handbook.*` text has two, and the key says which (`tools/tests/test_handbook_length.py`). What a charter can hold before it breaks into layer 3 has at most what it was at 2,179 words, and that figure only goes down. What comes later has at most 800: the revised texts (`<key>.rev<N>`), the revision's own lines (`deepcharter.handbook.revision.*`), the Notes N12 on, and the find sets of layer 3 on. A chapter page with its margin is at most 60, in every revision. At most 150 words to read before the first dig (`ObjectiveLineTest`, which takes the step lines from the chapter files). This replaces one budget of 2,400 words over all of it, which left no room for a revision.
- **Revisions** (#2753): the revision a charter is at is worked out from the transmissions its record has fired (`handbook/Revisions`), not saved, and travels in the handbook's sync. A revised text is data beside the one it replaces, at `<key>.rev<N>`, and marks each line it changed with ▸; the book shows the newest at or below the charter's revision. A later revision is a row (number and transmission), text, and a cover line of its own (`deepcharter.handbook.revision.<N>.notice`) that names every page it changed. A changed page has a read mark of its own (`deepcharter:passage/<key>`), which the server accepts for a key the jar's language file has at the reader's revision. An open book keeps the revision it opened at.

## Considered options

- **Keep the popup naming the next step.** Rejected: it vanishes, it named the step for the charter and not for where the player stood, and the line says it better.
- **Work the line out on the client.** Rejected: the client does not know the town's places or where another chunk's Mole stands.
- **A key or a command of its own to hide the line.** Rejected: the dismiss key already means "take this off my screen", and one hidden state is enough.
- **Hiding only the current step.** Rejected: a player who hides the line does not want the next one.
- **Pages as their own data registry.** Rejected: a list of step ids in the chapter file is enough.
