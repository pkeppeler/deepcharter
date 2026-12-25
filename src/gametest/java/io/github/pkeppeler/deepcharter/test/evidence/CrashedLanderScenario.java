package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.layer.BlockReadoutHud;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.CrashSite;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HaulRoadPins;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "crashed-lander" (#471): the supply lander and the derrick mast where a new world has them, in the
 * yard beside the Haul Road under the night sky. Each is shot near, mid, from the air and from 40 blocks off, both from
 * the road, and the GIF is a walk up to them.
 */
public class CrashedLanderScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 20;
    private static final int FRAME_TICKS = 2;
    private static final int WALK_FRAMES = 60;
    private static final double EYE = 2.62;
    private static final int RENDER_CHUNKS = 12;
    private static final int FAR_TICKS = 100;

    @Override
    protected String name() {
        return "crashed-lander";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        HaulRoadPins.built = true;
        try {
            TextureTestWorld.open(context, shot -> screenshot(context, shot), world -> {
                world.settleLimit(240);
                CrashSite site = world.serverGet(
                        server -> CrashSite.of(server).orElseThrow(() -> new AssertionError("no lander fell")));
                HaulRoad road = world.serverGet(server -> HaulRoad.of(server).orElseThrow());
                BlockPos town = world.serverGet(
                        server -> Colony.placed(server).orElseThrow().center());
                Views views = new Views(world, site);
                // The lander's own middle is east of its foot, the mast's far west of it.
                views.shoot("lander-near", 5, 9, 0, -24, EYE);
                views.shoot("lander-mid", 2, 8, 0, -32, 3);
                views.shoot("lander-aerial", 2, 8, 0, -38, 24);
                views.shoot("lander-range", 2, 8, 0, -40, EYE);
                views.shoot("lander-behind", 4, 8, 0, 24, EYE);
                views.shoot("tear", 8, 9, -4, -13, 5);
                views.shoot("hatch", 3, 9, -4, -14, EYE);
                views.shoot("soot", 1, 12, -4, -15, 6);
                views.shoot("canopy", 22, 2, 0, -12, 4);
                named(context, views, "name-hull", 0, 1, -9, -4);
                named(context, views, "name-strut", -43, 1.5, -15, -3);
                named(context, views, "name-wheel", -18, 1.6, -12, -4);
                views.shoot("mast-near", -28, 4, -12, -13, EYE);
                views.shoot("mast-mid", -28, 4, -12, -22, 3);
                views.shoot("mast-aerial", -28, 1, -12, -20, 17);
                views.shoot("mast-range", -28, 4, -12, -40, EYE);
                views.shoot("both-range", -9, 6, -5, -50, EYE);
                for (int i = 0; i < WALK_FRAMES; i++) {
                    views.look(-14 + i * 0.25, 7, -4, -52 + i * 0.55, EYE, i == 0 ? SETTLE_TICKS : FRAME_TICKS);
                    frame(context);
                }
                world.serverDo(server -> stand(server, site));
                views.shoot("size", 3, 7, 0, -30, 3);
                // From the road, where a walker first has it in sight and as they come up to it, and straight on
                // toward the town with it off to one side.
                double z = road.roadHead().pos().getZ() + 0.5;
                double eye = town.getY() + EYE;
                Vec3 windows = Vec3.atBottomCenterOf(site.foot()).add(4, 8, 0);
                // As far as a player's own client draws, so these show what a walker sees.
                context.runOnClient(client -> {
                    client.options.renderDistance().set(RENDER_CHUNKS);
                    // The server sends as far as the client last told it.
                    client.options.broadcastOptions();
                });
                for (int back : new int[] {80, 55, 30, 0}) {
                    Vec3 from = new Vec3(site.foot().getX() - back, eye, z);
                    far(context, world, site, from, windows, "from-road-" + back + "-west");
                    far(
                            context,
                            world,
                            site,
                            from,
                            from.add(100, 12, site.mirrored() ? -45 : 45),
                            "along-road-" + back + "-west");
                }
            });
        } finally {
            HaulRoadPins.built = false;
        }
    }

    /**
     * A still at a player's view distance. {@link TextureTestWorld#still} waits for a whole square of chunks, and the
     * server sends a round of them, so this waits for what the client holds to be drawn.
     */
    private void far(
            ClientGameTestContext context,
            TextureTestWorld world,
            CrashSite site,
            Vec3 eye,
            Vec3 target,
            String still) {
        world.view(0, eye, target, FAR_TICKS);
        // The wreck's chunks are the last to arrive: a still taken before they do shows half of it.
        ClientWait.until(context, "the wreck's chunks", client -> holds(client, site));
        context.waitTicks(SETTLE_TICKS);
        ClientWait.until(context, "the far chunks drawn", ClientWait::isWorldDrawn);
        screenshot(context, still);
    }

    /** A still with the HUD on, its readout naming what the crosshair rests on. */
    private void named(
            ClientGameTestContext context, Views views, String still, double x, double y, double z, double fromZ) {
        views.look(x, y, z, fromZ, y + 0.5, SETTLE_TICKS);
        ClientChecks.withHudShown(context, () -> {
            context.waitTicks(SETTLE_TICKS);
            ClientWait.until(
                    context, "a readout", client -> BlockReadoutHud.shown().isPresent());
            context.waitTicks(SETTLE_TICKS);
            screenshot(context, still);
        });
    }

    /**
     * Cameras placed from the lander's foot, as the site lies south of the road; mirrored with it when it lies
     * north.
     */
    record Views(TextureTestWorld world, CrashSite site) {
        void shoot(String still, double x, double y, double z, double fromZ, double up) {
            look(x, y, z, fromZ, up, SETTLE_TICKS);
            world.still(still);
        }

        void look(double x, double y, double z, double fromZ, double up, int ticks) {
            int side = site.mirrored() ? -1 : 1;
            Vec3 foot = Vec3.atBottomCenterOf(site.foot());
            Vec3 eye = foot.add(x, up, (z + fromZ) * side);
            double ground = world.serverGet(server -> ground(server.overworld(), eye));
            world.view(0, new Vec3(eye.x, Math.max(eye.y, ground + 1.62), eye.z), foot.add(x, y, z * side), ticks);
        }
    }

    private static boolean holds(Minecraft client, CrashSite site) {
        return site.areas().stream()
                .flatMap(area -> ChunkPos.rangeClosed(
                        new ChunkPos(area.minX() >> 4, area.minZ() >> 4),
                        new ChunkPos(area.maxX() >> 4, area.maxZ() >> 4)))
                .allMatch(chunk -> ClientLight.clientLevel(client)
                                .getChunkSource()
                                .getChunk(chunk.x(), chunk.z(), ChunkStatus.FULL, false)
                        != null);
    }

    /** A Mole and a player in front of the lander, for its size. */
    private static void stand(MinecraftServer server, CrashSite site) {
        ServerLevel level = server.overworld();
        int side = site.mirrored() ? -1 : 1;
        Vec3 foot = Vec3.atBottomCenterOf(site.foot());
        Vec3 mole = foot.add(-7, 0, -17 * side);
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(mole.x, ground(level, mole), mole.z);
        pod.setYRot(site.mirrored() ? 145 : 35);
        level.addFreshEntity(pod);
        Vec3 player = foot.add(-3, 0, -17 * side);
        server.getCommands()
                .performPrefixedCommand(
                        server.createCommandSourceStack(),
                        "summon minecraft:mannequin %s %s %s {Rotation:[%sf,0f],immovable:1b,hide_description:1b}"
                                .formatted(player.x, ground(level, player), player.z, site.mirrored() ? 180 : 0));
    }

    /** The Y just over the ground at a camera's place, its chunk loaded first. */
    private static double ground(ServerLevel level, Vec3 eye) {
        BlockPos at = BlockPos.containing(eye);
        level.getChunk(at);
        return level.getHeight(Heightmap.Types.WORLD_SURFACE, at.getX(), at.getZ());
    }
}
