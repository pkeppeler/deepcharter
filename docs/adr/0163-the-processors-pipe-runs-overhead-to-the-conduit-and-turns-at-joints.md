---
status: accepted
---

# The processor's pipe runs overhead to the Conduit, and a kit pipe turns at a joint

This amends [ADR 0146](0146-a-road-leaves-the-colony-as-a-seeded-fading-strip-laid-after-the-grade.md)'s "both ends shown, the run between them implied". In a world built with the West gate layout, the host saw both ends of the ore processor's pipe as broken (#1938): a stub out of the Conduit's casing into the ground, and another out of the ground behind the processor, 19 blocks apart, with nothing visible joining them. A playtester also asked for elbows where a pipe turns. The orchestrator picked building the run (the decision comment on #1938): moving the headframe and the Conduit, or the processor, would reopen #1908's picks.

## Decision

- **The pipe is one overhead run, one structure piece (`pipe_run`).** It leaves the casing's south face at its west column, one block west of the old stub so the design tour's view up the casing's middle stays clear, turns up just outside the headframe's open south face (so it never threads the braced west face, the reason ADR 0146 gave for rejecting an overhead run), and runs west at Y 6 over the square's north-west edge and across the west street. It turns north past the apron's east side, west behind the processor, and down into the back of the processor's monitor. Its corners are `PIPE_RUN` in `tools/colony/town.py`.
- **Overhead, not in a trench.** Y 6 leaves five blocks of air over the west street, a block more than a 4-high bay, so a pod on the street passes under it. It crosses no door's line of sight, no bay and the road (it stays north of the road's Z span). A covered trench would cut the west street and the square, put unbreakable kit in the ground a crew might dig across, and show no more than a strip of covers.
- **Four steel posts carry it** (`PIPE_POSTS`): none on the west street's paving, which it spans in one go between posts at x -16 and -10. Each stands on a concrete footing, except the one at (-10, -10), which stands on the square's hazard band: the band runs the whole of the square's north edge, so any post there would sit on it, and a footing would break the band. The rises at the casing and the processor carry their own ends.
- **A kit pipe turns at a joint, not at two straight pieces butting.** `pipe_brass_joint` (`KitJointBlock`) is a flanged knuckle with an arm out of each face its six booleans name, vanilla's `PipeBlock` properties drawn as a multipart model like a fence. The layout sets the arms: `lay_pipe` puts a straight pipe where the run goes on and a joint wherever it turns, with arms to the cells it joins. Like all kit it is Company property (unbreakable in survival, no drops) and never changes after it is placed, so it does not watch its neighbours: a joint placed by hand in creative is a bare knuckle with no arms. It reuses the brass pipe's two textures, so no new art.
- **Old worlds keep their stubs.** The colony is built once per world; only a world built after this gets the run. A build that stopped half way under the old layout finishes with the run: `ColonyBuilder` refuses a resumed build only when an anchor moved (none did), and each build clears the whole pad and places every piece of the current layout by its structure path, so the old `terminals` piece and the apron's old stub are wiped and `pipe_run` is placed. `ColonyTest.aBuildThatStoppedHalfWayUnderTheOldPipeStubsFinishesWithTheRun` plants the old stubs, rebuilds and checks.

## Considered Options

- **A covered trench across the street.** Rejected, above.
- **A route west through the headframe at the casing's own height.** Rejected: the headframe's west face is X-braced from Y 2 up, so the pipe would cut a brace or weave through it.
- **A pipe block that connects to its neighbours on placement, as a fence.** Not needed: nothing places kit by hand in play, so the layout setting the arms gives the same look with no update logic.

## Consequences

- `test_colony.py` walks the run cell by cell from the casing's face, by each cell's pipe axis or joint arms, and fails unless it ends in the processor's monitor with every joint answered; another test keeps the street crossing clear for a pod.
- The `colony-pipe-run` evidence scenario takes the before and after stills.
