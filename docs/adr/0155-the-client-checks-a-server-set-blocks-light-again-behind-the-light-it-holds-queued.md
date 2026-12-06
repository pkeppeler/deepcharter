---
status: accepted
---

# The client checks a server-set block's light again behind the light it holds queued

Issue #1890. When opaque colony blocks were wiped while a client was in range, right after it arrived, the client was left with light that matched neither the old blocks nor the new ones: 1,286 of the 1,365 cells of `colony/lamp_and_pick` read 0/0 where the server read sky 15. The blocks themselves matched.

## Cause

Three vanilla behaviours (26.3) combine:

- **A chunk's light is applied late.** `ClientPacketListener.handleLevelChunkWithLight` sets the chunk's blocks at once, but queues its light (`applyLightData`, then `enableChunkLight`) on `ClientLevel.queueLightUpdate`. `pollLightUpdates` applies a share of it a frame, the larger of 10 entries and a tenth of the queue (all of it at 1,000 entries or more), so after a level change it takes many frames to drain. Light packets join the same queue.
- **Until then, a block check is dropped.** The column's light is off until `applyLightData` turns it on, and `BlockLightEngine.checkNode` and `SkyLightEngine.checkNode` return at once for a section that stores no light. The check that `LevelChunk.setBlockState` queues for a block the server sets in that window does nothing. When the queued light is then applied, it is the light the server read before the change, and it replaces whatever the client made of the change.
- **The server does not correct it.** `ChunkHolder.broadcastChanges` sends a light update only to the players at the edge of their view (`getPlayers(pos, true)`). A player inside it is expected to compute light from the block updates.

`LightSync` covers this for the mod's own draws, which call `holdSendUntilLit`. A block set any other way, such as a colony piece placed again or a test's wipe, has no such cover. The colony build itself runs before any player is in range, which is why play has not shown it.

## Decision

- **The client puts a check of the block behind the queued light.** When the server sets a block (`ClientLevel.setServerVerifiedBlockState`) while the level's light queue holds anything, a check of that block is queued at the back. The queue runs in order and the server's packets arrive in order, so the check runs after every light the client was sent before the change. The entry first runs the client's light engine, because a run stores polled light (`markNewInconsistencies`) only after it has checked blocks, so a light packet drained in the same frame would otherwise land on top of the check. It then checks the block, which recomputes it from the blocks the client holds, just as the server's engine did from the same starting light. By then the chunk's light is on, and so is that of every neighbour sent before the change, so light crosses into them.
- **Blocks set one after another share one entry.** They join an open batch until anything else is queued (`queueLightUpdate`), which closes it, so a block set after a later light packet is checked after that packet. A section update of thousands of blocks costs one queue entry, not thousands, which matters with a queue drained a share a frame.
- **With the queue empty, nothing is added.** The engine's own check of the block already stands, because no older light is waiting to replace it.
- **One mixin**, `client/layer/mixin/ClientLevelLightQueueMixin`. Targets, at their heads: `ClientLevel.setServerVerifiedBlockState(BlockPos, BlockState, int)V`, which `handleBlockUpdate` and `handleChunkBlocksUpdate` both call, and `ClientLevel.queueLightUpdate(Runnable)V`, the one way into the queue. No Fabric event reaches a server-sent block on the client or the light queue. The open batch is a `@Unique` field of the mixin.
- **The fix is on the client, not the server.** A server-side hold for colony pieces (`LightSync.holdSendUntilLit` after a placement) would cover only the paths that call it. A light packet sent to every tracking player on every change would double vanilla's light traffic. The drop is a client ordering fault, and the client's own engine already computes the right light once the check runs in order.

## Consequences

- A block the server changes in a chunk whose light is still queued is lit right, whatever placed it.
- A block the client predicts itself (`syncBlockState`) is not covered: the player only acts on chunks they can see lit.
- A recheck of a chunk the client has dropped meanwhile finds no light stored there and does nothing.
- A Minecraft update that renames either target stops the game at launch (`defaultRequire: 1`). One that applies chunk light at once, or sends light to every tracker, makes the mixin redundant but not wrong. `StaleClientLightClientTest.colonyPieceReplaced` wipes `colony/lamp_and_pick`, which holds opaque blocks, while the light the server read before the wipe is still in the client's queue: it pads the queue with no-op entries, under the 1,000 at which it drains at once, and sends the piece's light packets just before the wipe. It fails without the mixin, and without the engine run that comes first.
