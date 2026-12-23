---
status: accepted
---

# Vanilla's tutorial is kept off in our worlds, and its saved step is left alone

[#2255](https://github.com/pkeppeler/deepcharter/issues/2255): on a fresh install vanilla's beginner tutorial tells the player to find a tree and punch it. The surface has no trees.

## Decision

- **`client/handbook/mixin/TutorialMixin` cancels `Tutorial.tick()` at its head in a Deep Charter world**, and stops a step that is already running. That tick is the only place that starts a step, so none of the hints shows: movement, tree, planks, inventory.
- **The player's saved `tutorialStep` is not written.** Only a running step moves it on, so another world picks the tutorial up where the player left it.
- **A Deep Charter world is one whose server sent our layer dimension types** (`LayerChain.count` above 0). `LayerChain.isCampaign` does not tell: its type is the overworld's own id, which a server without the mod has too. In singleplayer every world opened with the mod installed counts, old vanilla saves included.

- **The screens before a world are left to vanilla on purpose** (the accessibility welcome, the multiplayer warning): they are not about the world, and what they say holds for ours.

## Considered Options

- **`ClientTickEvents.END_CLIENT_TICK` calling `getTutorial().stop()`, with no mixin.** Rejected: it works only because vanilla's `Tutorial.tick()` either starts a step or ticks one, never both in one call. If that changes, the hints come back silently, while the mixin fails the launch when its target moves. The mixin also lets the test drive the five minutes by hand.
- **Set the option to `NONE` on joining, and back on leaving.** Rejected: vanilla saves its options at any time, so a crash or a closed window in our world would lose the player's value.
- **Ship an `options.txt` in the pack.** Rejected: it misses a jar installed by hand, and a pack update can overwrite a player's own settings.
- **Drop the tutorial toasts as they are added.** Rejected: the steps would still run and save their progress.

## Consequences

- A rename of `Tutorial.tick()` in a Minecraft update fails the launch (`defaultRequire: 1`).
- Vanilla's one-time "Social Interactions" toast on joining a server uses the same toast class but is not part of the tutorial. It still shows: its key works in our worlds.
