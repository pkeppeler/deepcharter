---
status: accepted
---

# A chase view with no room behind the rider goes to its eyes, through one mixin

Issue #1972, found while fixing #1956 (PR #1965, its "Not covered" list). Every pod seat forces the third-person chase view ([ADR 0095](0095-pods-steer-like-a-boat-and-the-pilots-camera-chases-them.md)). Vanilla's third-person camera stands up to 4 blocks behind the viewer's eyes and stops 0.1 short of the first block in the way. With a rescue tug backed against the end of a Mole's bore (two wide, three tall), it stood 0.27 behind the pilot's eyes, and the view was the back of the pilot's head, filling the screen. Moles cut two-wide bores, so this is the view a tug pilot meets most often in tight shafts.

Amended 2026-12-25 ([#923](https://github.com/pkeppeler/deepcharter/issues/923)): the operator's chase view moves back from a place over the pod and not from their eyes. The last bullet of the decision says so.

Amended 2026-12-29 ([#713](https://github.com/pkeppeler/deepcharter/issues/713)): the two thresholds are 1.7 and 2.2 blocks, not 1.5 and 2. The Crawler's front row sits only 0.31 blocks behind the pod's middle, so in a shaft of its own bore, four wide, the camera found 1.59 blocks of room and stayed out, right behind the hull, whose back plate filled the view for the whole dig. The Badger's pilot has 1.02 there and the Hauler's 1.40. The figures below are the first ones.

## Decision

- **No room behind, the camera goes to the rider's eyes.** In the chase view (`THIRD_PERSON_BACK`) of a pod's rider, when vanilla's camera stands under 1.5 blocks behind the eyes, it stands at the eyes instead and is no longer detached, so the level does not draw the rider and the view is the bore ahead, as first person shows it. Once the room is over 2 blocks again the chase view comes back. The room is measured along the view, so it is the same whether the pod is backed against a wall or the view is turned toward a side wall a block from the rider in a two-wide bore: either way the camera would sit a hand's width from the rider's head. The two thresholds differ so a pod sitting at the edge never flickers between the two. Under 1.5 blocks the rider's head and the pod's tail fill most of the view.
- **The camera setting is not changed.** The player's view stays `THIRD_PERSON_BACK`: F5 cycles from it as before, `PodChase` restores the view the player had when they leave the seat, and no hands or front camera feed appear (both read the setting, not the camera): the eyes view shows the canopy but no hands, unlike first person.
- **Up and over was not taken.** A Mole's bore is three tall and a seated pilot's eyes sit high in it, so a camera lifted over the rider meets the roof as soon as it meets the wall. A switch to first person would change the player's setting under them.
- **The front view (`THIRD_PERSON_FRONT`) is left as vanilla.** It is a look at the rider, chosen with F5, and a camera at the eyes would turn it round.
- **One mixin**, `client/pod/mixin/ChaseRoomMixin`. Target: `Camera.alignWithEntity(float)`, which puts the camera at the viewer's eyes and then, in a third-person view, moves it back by `getMaxZoom`. The mixin keeps the eyes just before the `getMaxZoom` call and, at the method's tail, asks `PodChase.cameraAtEyes` with the room the camera found; when it says so, it puts the camera back at the eyes and clears `detached`, which `LevelExtractor` reads to skip the camera's own entity. No Fabric event reaches the camera's position. The rule and its thresholds live in `PodChase` (`EYES_BELOW`, `CHASE_ABOVE`), beside the rest of the chase view.
- **An operator looks over the pod (amended by #923).** The operator aims the launcher with the view, and from behind their eyes the pod stands in front of every target ahead of it. So the same mixin moves the camera back from 4 blocks over their eyes (`PodChase.pivot`), lower under a roof. Where the roof is too low to see over the pod, as in a bore, or there is no room behind, it goes to the launcher's sight: 1.6 blocks past the hull along the view, short of any rock. Every other seat is untouched.

## Consequences

- The change between the two places is a cut, not a glide: the camera cannot pass through the rider's head on the way without showing its inside. Vanilla's own zoom against a wall also jumps. The cut is its own cue; no action-bar line goes with it, because a mouse sweep past a side wall would send one each time.
- A full mouse sweep in a two-wide bore cuts to the eyes once for each side wall the view crosses (`TugChaseViewClientTest` measures 2 in the middle of a bore and 1 backed against its end), with no flicker at any angle.
- Any pod's chase view does it, not only the tug's: a Mole or a Prospector backed against a wall shows the bore ahead from the pilot's eyes too.
- A Minecraft update that renames `alignWithEntity`, `getMaxZoom`, or the camera's `detached`, `entity`, `position` or `minecraft` fields stops the game at launch (`defaultRequire: 1`); one that stops reading `isDetached()` to skip the camera's entity fails `TugChaseViewClientTest`, which checks through a test-only mixin on `LevelExtractor.extractVisibleEntities` that the frame's entities hold the pilot in the chase view and not with the camera at its eyes.
- In a bore the chase view now looks at the canopy from a hand's width, where the rider's head was in the way before, so the hull's drill shake blurred it ([#2257](https://github.com/pkeppeler/deepcharter/issues/2257)). A pod does not shake while the camera is at the eyes of a rider in it (`PodGeoRenderer.cameraRides`).
- A mod that also moves the third-person camera in `alignWithEntity` and runs after this one wins.
