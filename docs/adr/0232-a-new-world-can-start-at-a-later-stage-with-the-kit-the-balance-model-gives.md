---
status: accepted
---

# A new world can start at a later stage, with the kit the balance model gives

[#2345](https://github.com/pkeppeler/deepcharter/issues/2345): layers 2 to 4 are hours into a game, so nobody playtests them, and the balance model ([ADR 0222](0222-the-balance-is-a-model-of-the-games-own-values-with-its-answer-committed.md)) is checked against the first quarter hour only.

## Decision

- **`/deepcharter start <stage>`,** for operators, in a new world. Five stages: `layer_2`, `wreck_found`, `layer_3`, `layer_4`, `layer_4_bottom`. Without the command a world is as it was.
- **The kit is the model's answer.** `tools/balance.sh` writes `data/deepcharter/start_stages.json`: parts, suits, pods, money, debt and minutes of the crew that buys everything, as its first pilot is about to dive into the stage's layer. `BalanceModelTest` fails when file and model differ. The model stays test code.
  - `wreck_found` is the last moment at which nobody has paid for a Prospector. `layer_4_bottom` is the model's end.
  - A crew arrives one by one, so its last pilot can still be in the pod of the layer above.
- **Two and three players are the first two or three pods of the crew of four,** with its money and its minutes. A player who joins later is the next pod of that crew, also in a world that one player started. Past the fourth pod everybody has the fourth.
- **One Badger.** A world has one Badger wreck, though the model sells a Badger to each pilot. The file gives it to the first pilot who has one, and each other a Prospector with those parts at its best tier.
- **A bigger pod stands beside its pilot's Mole,** which is bare. Every player has a Mole on the hangar's record, and the objective line, the tug and the write-off read it. With the bay full, it stands on the apron before it.
- **The hangar issues each player their Mole** the way it always does, and the kit goes on it. It is full once, as a new Mole is. Nothing else fills a tank.
- **Everybody is brought to town and signed on to one charter,** who is there at the start and who joins later alike. One charter founded at the road head before the command is kept.
- **It is refused,** with the reason and no way round, once anybody has driven, dug, sold, bought or dived, a Mole is issued, the town has power, or a second charter exists.
- **The world is marked.** `/deepcharter rampup` times nobody in it, and the play log ([ADR 0231](0231-the-server-keeps-a-play-log-that-names-no-one.md)) has a `start` line: `stage`, `crew`, `model_minutes`. Older readers skip a kind they do not know, so `v` stays 1.
- **The shafts are dug after the start,** four slabs a tick, as wide as the pods that went down them, with fluids and gas walled off and caves left open. A chunk that is not loaded is asked for off the server thread, with a ticket that lapses. The progress is saved.
  - A Badger (4 wide) cannot drill through the 3 x 3 pit in an outpost's floor, whose rim does not break. So it has a shaft of its own beside the first, which drops into the outpost of layer 3 and goes on round it.
- **Outposts stand where the model's crew flies from:** the floors of layer 1 and layer 3, once the crew has been there.

## What a stage writes

Every saved record and every saved attachment. A new one belongs in this table.

| State | A stage writes |
|---|---|
| `StartData` | the stage, who has had their share, how far the shafts are |
| `TownPower`, `BuildingPower` | lit at once; each building awake whose fuse lies above where the crew dives next (`FuseFinds.where`), and the first tow's |
| `CharterData` | one charter, everybody on it, account, debt, deepest point |
| `HangarData`, `Serials` | through the hangar's own issue |
| `TowJobData` | the first tow done and paid |
| `TransmissionData` | every message of the way so far, filed in the comms log unplayed and unpaid: the model's money has the pay in it |
| `HandbookProgressData` | every step before the next one, and the pages of heat, hazards, recovery, outposts, and of static and listening once met |
| `OutpostData` | the outposts above |
| `SalvageLotsData` | each player's lot, untold |
| `HaulRoadData` | each player's share of the hauler and the vein as had |
| `RampUpData`, `PlayLogData` | nobody is measured; the log's `start` line |
| `pod_components` | registration and parts |
| `suit`, `suit_tracks` | the suit's tiers and a full reserve |
| `objective_memory`, `radio` | can walk, fly and drill; Hal's first lines said |

Left as a new world has it, and why:

| State | Why |
|---|---|
| `ColonySite`, `WorldFormat`, `PendingStructures`, `ColonyDisplays` | the world's build, the same at any stage |
| `FuseFinds` | asked only of a shut building, and its fuse has not turned up |
| `WreckSightings` | notes the wrecks by itself as their chunks are drawn |
| `BadgerWreck`, the wreck sites (worldgen) | a site the crew took a pod from would be empty; which one is not said, and each site a player finds has one |
| `PadData`, `FindSetData`, `WorkOrderData`, `RecordsData` | bought, found or delivered by choice, outside the model; the records count from here |
| `NotesData`, `PencilPathsData`, `KnownRecipesData`, `PersonalHandbookData` | found by looking, never required |
| `OutpostVisits`, `Overgrowth`, `PodLightLedger` | begin with the first look at an outpost, a clearing or a pod |
| `read_marks` | a one-time hint is for the person, who may be new, and comes at its moment |
| `rations`, `spare_fuel`, `continuity`, `survey_marks`, `deepest_by_pad`, `last_piloted`, `grain_explained` | the player's own from here on |
| every other pod attachment (cargo, soot, coolant, coat, liner, lining, sonar, sounder, strongbox, tether, tow, reserve tank, wreck) | a new pod's |

## Considered Options

- **Saved maps.** Rejected in the issue: stale with the next change to the world.
- **The kit at the moment the last pilot arrives.** Everybody would have the stage's pod, but the first would own parts of the layer they are here to play.
- **The model's crew of two and of three.** It can be asked, but the file would double for a difference of one or two parts.

## Consequences

- A change of price or ore changes the stages with it, in the same commit as the snapshot.
- What a stage cannot show: whether somebody who has played three hours wants a fourth.
