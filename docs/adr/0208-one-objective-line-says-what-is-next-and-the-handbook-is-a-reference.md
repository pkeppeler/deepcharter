---
status: accepted
---

# One objective line says what is next, and the handbook is a reference

Issue [#2202](https://github.com/pkeppeler/deepcharter/issues/2202), epic [#2193](https://github.com/pkeppeler/deepcharter/issues/2193). Reverses "nothing is pinned on screen", and supersedes the popup that named the next step ([ADR 0206](0206-the-first-chapters-follow-the-first-run-and-ask-for-no-craft.md)) and its join-chat line.

## Decision

- **One line on screen names the next thing to do.** The server works it out from the player's state (`handbook/ObjectiveLine`): the first open step they can act on, reworded where the state asks for something first (a fuse in hand, a seat, ore to sell, money to spend). It cannot name a step already done. It is sent only when it changes.
- **Adding an objective is data plus a place:** a directive in a chapter file with its `place` (an `ObjectivePlace`, a new constant only for a new place) and `aboard` when it is done from a seat, and its line `deepcharter.objective.<step>` in `handbook.json`. The gate `ObjectiveLineTest` fails a step with no line.
- **The line prompts the controls.** Each step's line names the keys it needs as bound.
- **Trouble comes before the next step:** the player's Mole a wreck (restore it in the hangar's reach, else tow it; never the write-off), a pod run dry, or no Mole left.
- **The drill step gives the blocks left to the ore,** which is minutes away at the drill's speed.
- **Z hides the line the player has** until it says something else: one press of the dismiss key drops one thing, the transmission, else the popups, else the line. **`/deepcharter objective off` hides it for good,** `on` brings it back. Both are a player attachment (`ObjectiveSettings`), saved and kept on death. No new key.
- **The handbook's text pages are bound by the step they cover, or by what the player meets** (the chapter file's `pages`): a hazard's hurt, static, hard rock, an outpost, the Hollows, a light tower's part, trouble with a Mole. No event hands over more than two. A met event is saved with the charter's directives as an id under `handbook/met/`, so the saved shape is unchanged. A page still waits until its chapter is open.
- Pages are at most 60 words each and half the old total (`tools/tests/test_handbook_length.py`). An older world gets the pages of the steps it has done, and meets the rest again.
- **At most 150 words are required before the first dig** (`ObjectiveLineTest`): the transmissions that hold the screen, the chat that comes with the Mole, the lines up to the dig and the block hints. Screens a player opens to do a step are not counted.

## Considered options

- **Keep the popup naming the next step.** Rejected: it vanishes, it named the step for the charter and not for where the player stood, and the line says it better.
- **Work the line out on the client.** Rejected: the client does not know the town's places or where another chunk's Mole stands.
- **A key of its own to hide the line.** Rejected: the dismiss key already means "take this off my screen".
- **Pages as their own data registry.** Rejected: a list of step ids in the chapter file is enough.
