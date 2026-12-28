---
status: accepted
---

# A new world can start at a later stage, with the kit the balance model gives

[#2345](https://github.com/pkeppeler/deepcharter/issues/2345): layers 2 to 4 are hours into a game, so nobody playtests them, and the balance model ([ADR 0222](0222-the-balance-is-a-model-of-the-games-own-values-with-its-answer-committed.md)) is checked against the first quarter hour only.

## Decision

- **`/deepcharter start <stage>`,** for operators, in a new world: `layer_2`, `wreck_found`, `layer_3`, `layer_4`, `layer_4_bottom`. Without it a world is as it was.
- **The kit is the model's answer.** `tools/balance.sh` writes `data/deepcharter/start_stages.json`: what the crew that buys everything owns as its first pilot is about to dive into the stage's layer: the pods, parts, suits and lasting tools. It goes down as soon as a pod is ready ([ADR 0230](0230-the-balance-is-judged-by-six-questions-and-three-of-them-can-fail-a-build.md)), not once it has bought all there is. `BalanceModelTest` fails when file and model differ; the model stays test code. `wreck_found` is the last moment before anybody pays for a Prospector, `layer_4_bottom` the model's end. A later pilot of the crew can still be in the pod of the layer above.
- **Two and three players are the first pods of the crew of four,** with its money and minutes. Who joins later is that crew's next pod, and past the fourth has the fourth's.
- **One Badger,** as a charter finds one ([ADR 0279](0279-the-head-of-convoy-nine-and-the-lymphium-node-never-run-out.md)), though the model sells one to each pilot. The file lists the biggest pod first, so the first player has it, and the others a Prospector at its best tiers, and it counts as the one that charter finds: the wreck is taken off its shrine, unless it is on somebody's cable or another charter in the world is due one (#2551). Prospector wrecks stay: a world has many.
- **The money is an operator's,** as `/deepcharter charter account` is: no income, price or refund, since nobody earned it or bought anything. `LaterStartMoney` puts it in under an entry of its own outside the registry ([ADR 0229](0229-every-price-is-a-registered-entry-and-the-balance-model-has-to-place-it.md)), and takes a stage, whose amount it looks up in the generated file, so that no feature can pay with it.
- **The hangar issues each player's Mole** as it always does. A bigger pod stands beside it, since the objective line, the tug and the write-off read the Mole; it takes a place in the bay only while that leaves one for the next Mole, else one before the door. With neither free its pilot is told. A pod is full once, as a new Mole is; nothing else fills a tank.
- **Everybody is brought to town and signed on to one charter,** early or late. One founded before the command is kept. Who cannot be signed on is told why once and left alone.
- **It is refused,** with the reason and no way round, once anybody has driven, sold, bought or dived, has a Mole, or has played for over 20 minutes, which stands for whatever else they did by hand; or when the town has power, or there is a second charter or one with nobody on it.
- **The world is marked.** `/deepcharter rampup` times nobody in it, and the play log ([ADR 0231](0231-the-server-keeps-a-play-log-that-names-no-one.md)) has a `start` line.
- **One shaft is dug after the start,** a few slabs a tick, as wide as the crew's widest pod, its mouth edged flush with hazard paint and lit at the corners, with what would flow in walled off. Chunks load off the server thread, on a ticket that lapses. It runs through the outposts on its way, a Badger's through the hazard band too ([ADR 0234](0234-a-pod-wider-than-an-outposts-pit-drills-its-hazard-band-too.md)).
- **Each player reads three lines as their pod is ready:** which pod has their parts, what comes next and by which shaft, and what they have to get or what waits in the comms log. They say to brake, with what a free fall down that shaft costs and the hull of that pod. The hangar's own line on the Mole is left out. Past layer 2, where no handbook step is open, the objective line has the stage's goal until that player has breached on (at the bottom, dug into that layer's rock), or drives a Prospector.
- **What goes wrong later is told to the operators online,** once. A pod and a chunk are tried again; a sign-on is not, since each try takes the player back to town; a built block in a shaft's way stays, and an outpost that cannot stand is skipped.

## What a stage writes

Every saved record and attachment. A new one belongs in this table.

| State | A stage writes |
|---|---|
| `ShrineData` | the charter has had its Badger, once a Badger or a Hauler is handed out |
| `StartData` | the stage, who has had their share, was refused it or has reached the stage's goal, how far the shaft is |
| `TownPower`, `BuildingPower` | lit; each building awake whose fuse lies above the next dive, and the first tow's |
| `CharterData` | one charter, account, debt, deepest point |
| `HangarData`, `Serials` | through the hangar's own issue |
| `TowJobData` | the first tow done and paid |
| `TransmissionData` | the messages so far, in the comms log, unplayed and unpaid: the model's money has the pay in it |
| `HandbookProgressData` | every step before the next (at `wreck_found`, to find her), and the pages of what has been met |
| `OutpostData` | the floors of layers 1 and 3, once the crew has been there |
| `SalvageLotsData`, `HaulRoadData` | each player's share as had |
| `RampUpData`, `PlayLogData` | nobody measured; the `start` line |
| `pod_components`, `suit`, `suit_tracks` | the kit, and a full reserve |
| `objective_memory`, `radio` | can walk, fly and drill; Hal's first lines said |

| Left as new | Why |
|---|---|
| `ColonySite`, `WorldFormat`, `PendingStructures`, `ColonyDisplays`, `CrashSiteData` | the world's build |
| `FuseFinds` | asked only of a shut building |
| `WreckSightings`, `LostPods`, `ConvoyData`, `ProspectorTrailData` | note wrecks, and a bigger pod that is handed out, by themselves |
| `PadData`, `FindSetData`, `WorkOrderData`, `RecordsData` | by choice, outside the model |
| `SharedWaypoints` | a crew shares its own, once it has any |
| `TowCables` | notes a tow by itself |
| `NotesData`, `PencilPathsData`, `KnownRecipesData`, `PersonalHandbookData` | found by looking |
| `UndertowData` | no charter has met the Undertow |
| `GreatListenerData` | no charter has met the Great Listener |
| `LairData` | nothing: the first crew in layer 5 gets the lair chosen |
| the explored maps ([ADR 0219](0219-explored-ground-is-kept-by-block-on-the-server-in-a-file-for-each-player.md)) | what a player has seen, and nobody has seen the shafts: the full view is dark below the town until they drive down |
| `ListenerLandings` | nobody has come down into the Lattice |
| `HushData` | no charter has met the Hush; a Badger handed out by a stage wakes nothing, and the shrine's wreck is gone while nobody else is due one |
| `OutpostVisits`, `Overgrowth`, `PodLightLedger` | begin with a first look |
| `read_marks` | a hint is for the person, who may be new |
| `rations`, `spare_fuel` (a first dive's, so none is given), `continuity`, `waypoints`, `survey_marks`, `deepest_by_pad`, `last_piloted`, `grain_explained` | the player's own from here on |
| every other attachment of a pod or a dropped item | as on a new one |

## Considered Options

- **Saved maps:** stale with the next change to the world.
- **The kit as the last pilot arrives:** the first would own parts of the layer to be played.

## Consequences

- A change of price or ore changes the stages in the same commit as the snapshot.
- A stage cannot show whether somebody who has played three hours wants a fourth.
