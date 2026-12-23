---
status: accepted
---

# One objective line says what is next, and the handbook is a reference

Issue [#2202](https://github.com/pkeppeler/deepcharter/issues/2202), epic [#2193](https://github.com/pkeppeler/deepcharter/issues/2193). Reverses "nothing is pinned on screen", and supersedes the popup that named the next step ([ADR 0206](0206-the-first-chapters-follow-the-first-run-and-ask-for-no-craft.md)) and its join-chat line.

## Decision

- **One line on screen names the next thing to do.** The server decides it from an ordered table of states (`handbook/ObjectiveState`, each a case of `ObjectiveLine`), the first that holds winning: spectator, no charter, passenger (no line), driving a tug to a wreck, driving dry, low below, full below, never flown, never drilled, a damaged hull in town (sell, then repair, before anything is bought), low on fuel in town, wreck, dry Mole, no Mole, Mole elsewhere, the open step, nothing. It cannot name a step already done.
- **Facts about a player's Mole come from their place in the hangar records,** from the pod when it is loaded, and from where it was last seen (`ObjectiveMemory`, on the player) when it is not. "Below" is more than 8 blocks under the town's ground or in a layer: the campaign world is one dimension.
- **Below, a player is sent up only** for the first sale ever, or when what they carry pays for the scanner.
- **An arrow only when it can be followed:** none from below at much the same height, and "up" or "down" with metres when the place is mostly that.
- **Controls are prompted per player, not per charter,** and worded on the client: an unchanged binding reads as the action or key ("right-click", "Space"), a rebound one in brackets.
- **One hidden state.** The dismiss key drops one thing a press: the transmission, else the popups, else the line, which stays hidden across steps and relogs until the key shows it. Hiding, and logging in while hidden, say so on the action bar. No new key.
- **Adding a step is data:** a directive in a chapter file with `places` (an `ObjectivePlace`), `keys`, `aboard` when done from a seat and `before_charter` when done before signing on, and its line `deepcharter.objective.<step>` in `handbook.json`. A new place is a constant and its case. A step with a condition of its own, or one done before a charter (nothing records those yet), takes code. A new state is a constant at its place in the order and its case in `ObjectiveLine`; its target is any position, not only a town anchor.
- **The handbook's pages are bound by what they cover** (the chapter file's `pages`): a step, or something the player meets (`handbook/met/`: a hazard's hurt, heat, static from the first relay, a hand drill, an outpost, a listener, a light tower's part, trouble with a Mole). At most two per event. They show whether or not their chapter is open yet. Met events are ids beside the charter's directives, so the saved shape is unchanged.
- **A new book is short:** cover, slip, letter, contents, chapter 1, the next chapter's preview, one classified page and the page about the book itself. Chapters further on are not listed. Each controls sheet sits behind the chapters and arrives with its step; Appendix A arrives with the first sale.
- **Budgets:** all `deepcharter.handbook.*` text at most 2,400 words, a chapter page with its margin at most 60 (`tools/tests/test_handbook_length.py`); at most 150 words to read before the first dig (`ObjectiveLineTest`, which takes the step lines from the chapter files).

## Considered options

- **Keep the popup naming the next step.** Rejected: it vanishes, it named the step for the charter and not for where the player stood, and the line says it better.
- **Work the line out on the client.** Rejected: the client does not know the town's places or where another chunk's Mole stands.
- **A key or a command of its own to hide the line.** Rejected: the dismiss key already means "take this off my screen", and one hidden state is enough.
- **Hiding only the current step.** Rejected: a player who hides the line does not want the next one.
- **Pages as their own data registry.** Rejected: a list of step ids in the chapter file is enough.
