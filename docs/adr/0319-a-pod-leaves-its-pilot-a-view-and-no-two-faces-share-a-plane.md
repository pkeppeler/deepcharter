---
status: accepted
---

# A pod leaves its pilot a view, and no two of its faces share a plane

Two faults came back with every new pod, because no check saw them (#2726). Pairs of faces lay in one plane and flickered in stripes. And a pilot who sits beside the drill saw one wall and a strip of floor: the Prospector covered 74% to 83% of the middle of its pilot's picture, the Hauler 60% to 66%, the Badger 62% to 66%.

## Decision

- **`tools/pod_sight.py` measures both** on the generator's model, and `tools/tests/test_pod_sight.py` holds every pod of `pod_concepts.PODS` to them, a new one by itself.
- **The view** is the share of the middle of the picture (half its width and half its height) that the pod covers, at the game's own field of view of 70 degrees, looking level, drill level. A cutter stops at any angle, so the figure is the worst of seven, 0 to 90 degrees in steps of 15. Clear glass covers nothing.
- **The limit is 55%, with every cutter.** The pods whose pilots saw no road stood at 60% and more. At about half, the pilot sees the end of the bore over the drill, as a Mole's always did. The roof's edge and a windscreen's pillar take about 20% of it, so the drill has the rest. The worst pod today is at 53%.
- **What a pilot sees past the drill** differs by pod, and `tools/pod_sight.py --parts` prints it. A Badger's pilot sees the left wall, the ground beside the drill and the end of the bore, but at a cutter's worst angle under 2% of the right wall: its bore is a row lower than the Hauler's and its cutters are the widest. A Prospector's pilot sees both walls and the end of the bore, and hardly any ground.
- **A Hauler's pilot also has to see** the ground ahead and both walls, each at least 1% of that picture.
- **How a pod keeps it:** the drill's axis is as low as its cones allow, its housing is no wider than the cone's first ring, and the yoke's arms stand behind the cone, not before the pilot. The seats, the bore, the swing and the cone rules stay.
- **No two faces in one plane that both show.** Two that would are set a hair apart (`pod_concepts.HAIR`, 0.1 pixels), and the whole drill hangs `RIG_OFF` off the hull's pixels. The check looks at every cutter, level and pointing down, with the rotor in and out, and at panes, because the game draws a face from behind too. A pane's edge stands inside its frame.

## Consequences

- A drill that swings is looked at where it rests and where it works, not on the way between them, where a pair can share a plane for a moment.
- The measure does not see the HUD, a glint on the glass or a pilot who looks another way.
- The short cones round the Badger's and the Hauler's cluster hang 0.3 and 0.8 pixels higher than the other cutters, so that they turn clear of the floor. The Prospector's still dips 0.6 pixels into it: raised, it would cover 56%.
- A cutter turns as fast as its reach lets its teeth go (`GeoModel.drillSpinScale`), so the ones that reach less now turn faster.
- The Badger's cutters are 7% narrower than they were, and the Hauler's tricone. The Badger's are still the widest.
