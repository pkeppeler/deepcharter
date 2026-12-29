---
status: accepted
---

# A client clean-up at a disconnect runs inside Minecraft.disconnect

[#2434](https://github.com/pkeppeler/deepcharter/issues/2434): about twenty client features cleared their state in Fabric's `ClientPlayConnectionEvents.DISCONNECT`, and one that threw stopped the rest without a log line.

## What 26.3 does

- Fabric fires the event from `Connection.channelInactive`, on the network thread, or from `Connection.handleDisconnection`, on the render thread, whichever gets there first. A kick can take either path: `ClientCommonPacketListenerImpl.handleDisconnect` closes the channel without moving to the render thread, while the render thread is on its way to `handleDisconnection` from `MultiPlayerGameMode.tick` (#2785).
- The render thread queues packet handlers on `Minecraft.packetProcessor()` and runs them before `runAllTasks`, so a task queued with `client.execute` has no fixed place against them.
- `Minecraft.disconnect` calls `dropAllTasks()` when the player has a connection. A clean-up queued with `client.execute` from the network thread is lost if the render thread gets there first. `ClientDisconnectClientTest` pins this.
- Every way out of a world or server ends in `Minecraft.disconnect(Screen, boolean, boolean)` on the render thread: the pause menu, `onDisconnect` for a kick, a stopped, crashed or silent server, and a transfer. Making a new connection goes through it first. A reconfiguration uses `clearClientLevel`, not `disconnect`.

## Decision

- **The door is `ClientDisconnect.onLeave(feature, body)`.** `MinecraftDisconnectMixin` runs the bodies at the head of `Minecraft.disconnect(Screen, boolean, boolean)`. No Fabric event reaches there on the render thread.
- **Once for each play connection.** `ClientPlayConnectionEvents.INIT` marks that there is something to clean, and the next leave clears the mark. A leave with no play connection behind it runs nothing.
- **A body that throws is logged with its feature's name**, and the rest run.
- **`tools/tests/test_disconnect_doors.py` fails any other use of the event in `src/main/java` and `src/client/java`.**

## Consequences

- The order needs no queue: the bodies have returned before `disconnect` returns, so before another connection exists and before the title screen is set.
- A body runs while the old level is still there, and before vanilla removes the open screen. A screen's `removed()` must not record again what a body cleared.
- A connection that dies on the network is cleaned up when the render thread notices it, up to a tick later than before. Until then the old level is still shown, and its state belongs to it.
- A leave during a reconfiguration now cleans up. Before, the play listener was gone and no event fired.

## Amendment (#2741): the server's clean-up at a leave

Fabric's `ServerPlayConnectionEvents.DISCONNECT` has the same fault. It fires from `Connection.channelInactive` on the network thread, or from `Connection.handleDisconnection` on the server thread, whichever gets there first. A quit takes the first. A kick, a timeout and a server stop close the channel from the network thread while the server thread is on its way to the second, so either can win.

- **Server code cleans up at Fabric's `ServerPlayerEvents.LEAVE`**, fired at the head of `PlayerList.remove`: on the server thread, with the player still in the list. No door of our own: the handlers need nothing the event does not give.
- **A server stop may fire it for no one aboard.** `PlayerList.removeAll` disconnects each player, and one is removed there only if the channel has closed by then. So state held in a static is also cleared at `SERVER_STOPPED`, and what must be done for each player at a stop (the play log's line) keeps its own `SERVER_STOPPING` listener, safe to run for a player twice.
- **`test_disconnect_doors.py` fails a use of the server event too.**
