---
status: accepted
---

# A creature hears through the same open space it reaches, and felt is a seal pods pass

[ADR 0072](0072-creatures-break-exposed-unrated-blocks-even-while-nobody-is-near.md) says the Sleeper's things come to an outpost's noise (pads, machines, a parked pod's engine), break exposed blocks not rated for the depth, and that damping blocks muffle noise. [ADR 0135](0135-a-shell-is-exposed-where-it-faces-a-pocket-of-open-air-too-big-to-be-a-room.md) (#1239, slice A of [#926](https://github.com/pkeppeler/deepcharter/issues/926)) defined reach: open air too big to be a room is outside, and a block with a face on it is reached. This ADR (slice B) adds noise, damping and live breaking. Slice C, [#1005](https://github.com/pkeppeler/deepcharter/issues/1005), sets the Sleeper's away-settling rate from the noise defined here.

## Decision

- **Heard is reached.** A source of noise is heard when the shell's rule reaches it: one of its blocks has a face on an outside cell (`OutpostNoise.heard`). No second flood, no sound propagation: the gap a creature walks in by is the gap sound walks out by, so a player learns one rule. A tall machine is one source, heard if either block is reached.
- **What makes a noise, and how loud** (`ShellTuning`):
  - a machine, tag `deepcharter:noise/machine` (the terminals, the furnace, the blast furnace, the smoker): 1;
  - a parked pod's engine, a pod that is not a wreck whose box touches an outside cell: 2;
  - a pad, tag `deepcharter:noise/pad`: 3. No pad is built, so the tag ships empty; the test pack makes lodestone one. Pads join `never_settled`, so nothing ever breaks one.
- **Only the Drifters hunt by ear, so noise counts only in the hollows.** A heard source outside `#deepcharter:fungal_hollows` is not counted. The pump's risk line names noise only where something listens, and felt, a layer 3 material, is never asked for above layer 3.
- **Felt is a seal pods pass.** `deepcharter:fungal_felt` has no collision for a pod or a player and a full cube for anyone else, the context with no entity included. The shell's rule asks with no entity, so felt closes a pocket like any block: it stops reach and noise. A pod's drill skips the tag `deepcharter:pod_passes` (felt), so a pod drives through a curtain and leaves it standing. Felt is not suffocating, does not block the view and does not occlude, so a person standing in it sees out. It is rated for nothing (`rating/none`), so felt on outside air is itself exposed: it muffles what is behind it, and a creature that reaches it eats it. It is a dampener for inside a rated shell, not a shell: felt across an open hatch leaves one exposed block for every felt block, with nothing heard; felt under a rated plug in a rated hall leaves the hall SEALED AND QUIET. Four glowcaps make two.
- **A heard outpost draws Drifters while a player is near.** Every settling sweep (100 ticks), for each outpost whose middle is in the hollows (any other is skipped before any survey), `OutpostNoise.refresh` gives each outpost whose zone is loaded and that has a non-spectator player within `SettlingTuning.nearBlocks` (48) one live noise: at its loudest heard source (ties to the nearest the hall's middle), carrying `DrifterTuning.Noise.outpost` (24 blocks), with its cue for the nearest player. The creature feature knows nothing of outposts: the outpost feature hands its noises in through `Drifters.listen`. A noise has a kind now (`DRILL`, `STEPS`, `MACHINE`) instead of a pod flag; an outpost is one spawn source, as a drilling pod is. Nothing is saved: an outpost nobody is near is away settling's ([ADR 0079](0079-away-settling-rolls-visits-in-fixed-windows-of-game-time-from-draws-surveyed-while-loaded-and-applies-them-when-the-zone-is-loaded.md)), not the Drifters'.
- **A drifter bursts beside a machine as it bursts beside a drill.** Armed (`armTicks` of hearing), a drifter within `drilledBeside` (2.5 blocks) of the machine it hears bursts. The cue is its own line: "A pale glow drifts to the hall's machines. Seal it or hang felt."
- **A burst breaks what its gas reaches, from a closed set.** `SporeClouds.release` fires `SporeClouds.RELEASED`; `BurstBreaks` floods open cells from the burst inside the cloud's ball (4.5 blocks; since #1212 3.5 to 5.5 by the drifter's form, `OutpostShell.reachFrom`), takes the blocks with a face on that air whose middle is in the ball, and breaks the nearest `ShellTuning.burstBreaks` (2) that are in the closed tag `deepcharter:burst_breaks` (what players build with: felt, stalk planks, wool, glass, the furnaces, a chest, a crafting table) and that `OutpostSettling.breakable` allows at that depth (`DepthRatings.requiredAt`). A burst applies everywhere, so it never eats a worldgen or structure block: `#wild` does not hold every one of those (plinths, vaults, spires, wreck plates, cave crates, and the oak and spruce planks and barrels the layers' structures are built of), and widening it would change what a Sleeper's visit and the ratings mean, so the burst keeps its own allow-list. A storage block spills into a salvage heap. Each break shows the block's own crumble, and the players within 16 blocks are told "The spore gas ate what this depth does not hold. Build rated.", at most once every 30 seconds each. It applies wherever a drifter bursts, a lined bore far from any outpost included.
- **No block-change mixin and no cross-tick cache.** The live noise floods once more per near outpost in the hollows per sweep: away settling and the pump's risk line each build their own shell, so this is a third survey, not a shared one.

## Considered options

- **A sound flood with its own range and damping per block.** Rejected: two rules for one gap, and a player could not tell why a sealed hall is loud.
- **Felt with no collision at all.** Rejected: the shell's rule reads collision, so felt would be open air and seal nothing.
- **Felt as a door the player opens.** Rejected: a pod would have to stop at every curtain, and a hatch left open is the gap this mechanic exists to close.
- **Bursts that break only near an outpost.** Rejected: ADR 0072's consequence is that a lined shaft far from any outpost can lose unrated lining; one rule everywhere is simpler and honest.
- **Bursts that break anything not in `#wild`.** Rejected: structures and landmarks are built of blocks outside it, so a burst in the Hollows would delete plinths and quest props. The allow-list is closed instead.
- **Count noise in every layer.** Rejected: the line would ask for felt where nothing listens and felt does not grow.

## Consequences

- Layer 3's halls gain a second risk: "N MACHINES HEARD OUTSIDE: HANG FELT" on the pump's risk line, and SEALED AND QUIET now also means quiet.
- Drifters steer straight at a noise, as they do at a drill; one drawn to a machine behind rock presses against the rock and drifts on when the noise stops. They do not path-find into a hall.
- Slice C ([#1005](https://github.com/pkeppeler/deepcharter/issues/1005)) reads the summed `Kind.loudness` of `OutpostNoise.heard` as the Sleeper's draw and caps it ([ADR 0079](0079-away-settling-rolls-visits-in-fixed-windows-of-game-time-from-draws-surveyed-while-loaded-and-applies-them-when-the-zone-is-loaded.md)'s amendment). Because only the Hollows count, a hall outside them draws none of the Sleeper's while away either.
- Damped crystal, layer 5's rung, is planned, not built.

## Amendment (2026-12-26, #2443)

The timbering of the layers' structures is our own building wood now: `salvage_timber`, `timber_beam` and `timber_post`, all in `burst_breaks`, because what players build with breaks alike. So the closed set no longer keeps a structure's boards by itself. The depth rating does: a burst eats only what the depth does not hold, layers 1 and 2 ask no rating, and every timbered structure stands there. A drifter can reach them, up the Kells' shaft from layer 3, and breaks nothing. `LayerStructuresTest` lets a burst off in that shaft and fails if a structure is ever placed in a layer that asks a rating.

## Amendment (2026-12-27, #928)

The Lattice listens too, so noise counts there, and only a running machine does: a pad and a parked pod's engine do not ring crystal. It is a ring for the Listeners (`Rings.Cause.MACHINE`, 24 blocks) and a draw for away settling. Damped crystal is built: `deepcharter:damped_crystal` is felt's rule and felt's code, but rated for the Lattice, so there a shell and its curtain can be one block.
