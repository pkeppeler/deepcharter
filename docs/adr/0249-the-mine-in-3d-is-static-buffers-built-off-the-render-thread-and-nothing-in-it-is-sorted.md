---
status: accepted
---

# The mine in 3D is static buffers built off the render thread, and nothing in it is sorted

[#2292](https://github.com/pkeppeler/deepcharter/issues/2292): with the x-ray, a $50,000 scanner part, the large view of the explored map can show the mine in 3D, to turn and zoom. This ADR settles how it is drawn. A usual campaign is 28,000 cubes of explored ground, 2,000 blocks deep ([ADR 0219](0219-explored-ground-is-kept-by-block-on-the-server-in-a-file-for-each-player.md)).

## Decision

- **It is made from what the client holds already** for the flat views (`ClientExplored`). The server sends nothing new and does no more work, and a pod without the part builds nothing. When the map closes the buffers, the textures and the model are let go.
- **Shapes, not blocks** (`XrayMesher`). What was dug and lava are closed surfaces. A cave has a wall only where rock was seen: walls towards unknown ground were 70% of all faces, and there are no such walls. The known ground is a faint shell round cells of 4 blocks, brighter where it ends in open space. Ore, gas and finds are one mark for each colour in each such cell.
- **Two levels of detail.** Where a block is under 1.25 pixels, two blocks are one cell and marks are gathered by 16.
- **Off the render thread.** The game's worker threads unpack the cubes, work the shapes out and lay the bytes out, a region of 8 cubes a side at a time, six at most. The render thread hands over packed cubes and uploads what comes back, about 4 MB a frame.
- **All regions lie in shared 16 MB buffers** (`XrayHeap`, by the game's own allocator), so each kind of shape is one multi-draw call for each buffer.
- **Nothing is sorted.** What was dug hides what is behind it. Cave walls are all but one colour, so their order does not show. Of ore the brightest shows, and the shell adds light. Finds are drawn last.
- **It is drawn to a picture** in the screen, as the game draws an entity in one, and drawn again only when the eye, the mine or the ore choice changes.
- **From far out the tunnels read first** (the review of the prototype). A tunnel is never under 1.5 pixels wide. Ore and gas fade out by the distance at which a mark is 2 pixels wide, and the shell dims to a quarter. A find is never under 3 pixels wide (6 as shipped) and never fades. Gas does fade: it is up to 6.5% of the rock of the deep zones, twice the ore, and marks of 3 pixels would cover all that was scanned there.
- **Which ore shows is the player's choice:** all, only what lies within about 8 blocks of open space (the first choice, `XrayOre.FIRST`), or none. In ground scanned all round, ore hides the tunnels. Gas and finds show whatever is chosen. The choice is kept in `config/deepcharter-map.json`.
- **The game's own shader draws the solid shapes and the caves.** Two shaders are ours, for the marks and the shell. None is registered with the game, which would stop at start-up on a driver that refuses one: they are compiled when the view is first drawn.
- **What arrives while a worker is busy is not lost.** A cube that comes in has the cubes beside it worked out again, those in a worker's hands too. A region is laid out again where the open space beside it is not what its worker was told.
- **A machine that cannot draw it**, or a worker that fails, refuses the view: a hole would read as ground not explored. The map says so when 3D is asked for and keeps the flat views, and all of the 3D view is let go. The log has the reason.

## The numbers

Counts, on made-up mines (`XrayMine`, 26,400 to 74,800 blocks of travel at tier 3) with caves, veins, gas, finds and crewmates' shafts. All the ore is shown.

| | 6 shafts | Usual campaign, 17 shafts | 3 shafts, one scanned all round |
|---|---|---|---|
| Cubes | 10,892 | 28,077 | 12,214 |
| Triangles, whole mine in view | 358,282 | 1,014,616 | 418,258 |
| Triangles, a few levels in view | 157,926 | 232,770 | 229,076 |
| Triangles, close | 91,884 | 103,722 | 208,034 |
| Draw calls | 14 | 42 | 35 |
| Buffers on the graphics card | 34 MB | 101 MB | 84 MB |
| Workers, the whole mine, all threads together | 3.0 s | 6.4 s | 2.9 s |
| Render thread, the whole mine, in all, with putting the cubes in order at the start | 151 ms | 268 ms | 96 ms |

- A mine twice the usual campaign's size has about 2 million triangles in view when whole. That was worked out from the prototype's counts and not drawn.
- **One changed cube:** at most 7 cubes worked out again, 3 to 5 ms on a worker, and at most 12 uploads, 1 MB. It does not grow with the mine (`XrayModelClientTest`).
- **Not measured on a real machine.** A cloud container renders in software. The aim is 60 frames a second for a usual campaign and never under 30 for the largest. `tools/record-evidence.sh xray-prototype` logs a machine's own times; in the game the view shows them with F3 on, and logs them when it closes.
- Not run yet: Vulkan, which takes another branch of `XrayDraws`, and Sodium. The view uses no chunk or world rendering.

## Considered options

- **Every block as a cube.** Rejected: 18 million blocks.
- **A packed format of 4 bytes a face, unpacked by a shader.** About a sixteenth of the memory. Rejected for now: every shape would need a shader of ours, and 101 MB is held only while the map is open.
- **A buffer for each region.** Rejected: 2,889 draw calls for a usual campaign.
- **See-through tunnels, or light added up for all.** Rejected: looking down a shaft adds up hundreds of layers to white.

## Consequences

- An access widener for the frame's draw list would change the dependency locks, so an accessor mixin (`GuiGraphicsStateAccess`) adds the picture.
- `ClientExplored` forgets on the client thread when the connection is lost: the event can come on a network thread, where buffers cannot be freed. A task that waits is not enough, as the game drops those (`dropAllTasks`) on its way out of a world, so it forgets on joining one too.
- The scan of now is not in the 3D view: it shows what is remembered, a moment later.
