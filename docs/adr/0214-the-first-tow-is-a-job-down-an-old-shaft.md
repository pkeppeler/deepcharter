---
status: accepted
---

# The first tow is a job down an old shaft

Issue [#2204](https://github.com/pkeppeler/deepcharter/issues/2204), part of [#2193](https://github.com/pkeppeler/deepcharter/issues/2193). The user wants towing to be met before it is needed. It sits beside [ADR 0129](0129-the-rescue-tug-is-a-one-use-pod-for-one-that-tows-only-a-wreck.md), whose tug the job hands out, and leaves [ADR 0104](0104-a-stranded-pod-is-the-players-to-get-home-and-the-company-sends-no-crew.md) alone.

## Decision

- **The shaft is already dug.** The job is the tow alone: take the free tug, go down, hook, climb, dock. A 3 x 3 shaft in the striped yard by the west gate, railed two high and lamped at its mouth with a sign, ends 199 m down in a lamplit chamber in the Stone Benches, where the wreck lies.
- **Offered once a charter has drilled down to layer 1**, so nobody skips their first dig. Before that the console shows nothing.
- **Cut when first needed, once.** A shaft is cut when a charter takes the job, a few rows a tick, and recorded in `TowJobData`; a later charter reuses it and it is never cut again. Before the first cut a place is refused if its mouth, shaft or chamber holds anything but ground (rock, ore, soil, fluid, gas) or air, if the pad's top rows have a hole in them, or if anything alive or parked is anywhere down the column. The shell is solid, so nothing runs in.
- **The cut waits for people.** Before the first row, again after a restart, and before each row, a body in the way pauses it and the console says so. A block placed since the check is broken with its drops. Nothing is cut or laid until the shaft's chunks tick their entities and have them loaded.
- **Only where layer 1 is in the town's own world.** Elsewhere there is no offer, and the Pay Office's fuse comes by the sale rule.
- **One job a charter, first tug free.** Each open job holds one shaft. With all held, one whose charter is offline, with its wreck where it was laid, empty, on no cable and nobody near, is let go.
- **The job's tug.** While the job is on offer the console sells no other tug to a player whose Mole works. A free tug that docks with nothing in tow and its cable still aboard leaves the next one free, and the cable goes with it (A): without the cable it is used up, so docking one never leaves a cable to keep. The refusal holds only while a shaft can be had.
- **The objective line names each step** (ADR 0208) to the one doing it: the pilot of the job's tug, whoever holds the cable down the shaft, the member whose tug is out, and whoever took the job. A crewmate standing by gets none. It ranks above the driving states, except that a stranded pod says it is dry. A free tug that has towed any other wreck is not given back.
- **Nothing else takes the wreck.** No hangar action restores or scraps it. A wreck that leaves the world some other way opens the job again.
- **Home is the bay.** The job pays when the wreck is off its cable by the bay, or is on a working pod that has landed in it; a tug's wreck counts once the tug docks. It pays $250 as a sale, so half goes to a debt. The Pay Office fuse goes to a living member there who is not a spectator, or stays owed until one comes to the hangar.
- **A click with the cable boards a towing tug**, so hooking is followed by getting in. The cable comes off by a click on the towed pod.

## Considered options

- **The player drills their own way to the wreck.** Built first and dropped after review: from a fresh start it was 12 to 15 minutes, and the lesson is the tow.
- **A worldgen structure**, as the Prospector's scar is. Rejected: it misses chunks already generated and adds to every layer 1 chunk's cost.
- **The fuse as an item in the wreck's hold.** Rejected: a pilot could take it and walk off without towing.

## Consequences

- A yard dug full of holes may leave no clear place for a shaft; the console then says so. There are six places.
- A charter whose wreck is lost with its chunk's entities (a crash between two saves) cannot take the job again. The same is accepted for a Prospector's wreck.
- The bounty is one to two layer 1 runs: more than a tier 1 part ($200), less than a tier 2 one ($500).
