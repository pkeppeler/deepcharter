---
status: accepted
---

# A tow cable is on record from the tower's end too

[#2590](https://github.com/pkeppeler/deepcharter/issues/2590): the cable is an attachment on the towed pod ([ADR 0022](0022-a-tow-cable-is-an-attachment-on-the-towed-pod-and-the-tower-carries-it-across.md)), so a tower knew only of the pods that were loaded. A rescue tug docked "with nothing in tow" while its tow lay on ground that was not loaded, and the pod kept a cable to a tug that was gone.

## Decision

- **`TowCables` is a saved list of every cable:** the towed pod, its tower, and where each was last seen. It is written at the hook, once a second while the towed pod ticks, when either unloads and when the server stops. So the objective line can tell a tow that lags from one at its tug's heels while neither is loaded.
- **The attachment stays the truth and the list an index of it.** A loaded pod is read, never its line. A line whose pod is loaded and off that cable is dropped, and so is one whose ground ticks without the pod there, so a wrong line holds a tug only until somebody flies to the place.
- **A tower that leaves the world for good lets go,** whatever the way: docked, lost, taken back, scrapped, destroyed. Its loaded tows come off at once. The line of one that is not loaded is marked as cut, and that pod comes off on its first tick. A wreck written off while it is not loaded is marked the same way.
- **The mark is needed because no record proves that a pod still exists.** `HangarData.held` keeps a charter's destroyed pods, since the price of the next one counts them, so a Mole that is gone is still on the books.
- **A pod on a cable with no line,** as an older build saved it, is freed when its tower is neither loaded nor on the hangar's books (`PodEvents.ON_RECORD`), after five seconds of ticking: time for a tower nobody has on record to load beside it. While the books cannot be read, nothing is freed.
- **A tug in the bay waits for a tow of its level that is not loaded** as it does for one it can see ([#2578](https://github.com/pkeppeler/deepcharter/issues/2578)), and says how far back it was last seen. A tow in another level cannot be flown back for from the bay: the tug docks and says its cable is let go.

## Considered options

- **Dock and let go of the tow, with a line that says so.** The pilot would lose the tug they paid for and learn it too late. Waiting costs nothing: they fly back, or take the cable off on foot.
- **The tow as an attachment on the tower.** A tower and its tow unload and save apart, so either end could be out of date with nothing to check it by, and the objective line could not ask about a tug that is not loaded.
- **A list of towers that are gone.** It grows for ever. The mark sits on the line of the one pod it concerns and goes with it.
- **Taking a destroyed pod off the books.** It would lower the price of the charter's next pod.

## Consequences

- Asking what a tower tows reads a short list. It no longer walks every loaded pod.
- A parked tug whose tow is not loaded is not taken back to make room, as one whose tow is loaded is not.
- In a world of an older build, a tow that has not been loaded since the update has no line yet: its tug can still dock saying it had nothing in tow. The pod is freed when its ground loads. One that an older build left on a cable to a destroyed Mole, not a tug, stays on it until somebody uses a tow cable on it.
- While the saved list cannot be read, a tower knows its loaded tows only, as before.
