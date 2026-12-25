package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.CrashSite;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HaulRoadPins;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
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
                views.shoot("lander-near", 4, 8, 0, -21, EYE);
                views.shoot("lander-mid", 0, 8, 0, -30, 3);
                views.shoot("lander-aerial", 0, 3, 0, -30, 20);
                views.shoot("lander-range", 2, 7, 0, -40, EYE);
                views.shoot("lander-behind", 4, 8, 0, 24, EYE);
                views.shoot("mast-near", -24, 4, -12, -13, EYE);
                views.shoot("mast-mid", -24, 4, -12, -22, 3);
                views.shoot("mast-aerial", -24, 1, -12, -20, 17);
                views.shoot("mast-range", -24, 4, -12, -40, EYE);
                views.shoot("both-range", -6, 6, -5, -48, EYE);
                for (int i = 0; i < WALK_FRAMES; i++) {
                    views.look(-14 + i * 0.25, 7, -4, -52 + i * 0.55, EYE, i == 0 ? SETTLE_TICKS : FRAME_TICKS);
                    frame(context);
                }
                // From the road, where a walker first has it in sight and as they come up to it, and straight on
                // toward the town with it off to one side.
                double z = road.roadHead().pos().getZ() + 0.5;
                double eye = town.getY() + EYE;
                Vec3 windows = Vec3.atBottomCenterOf(site.foot()).add(4, 8, 0);
                // As far as a player's own client draws, so these show what a walker sees.
                context.runOnClient(client -> client.options.renderDistance().set(RENDER_CHUNKS));
                for (int back : new int[] {80, 55, 30, 0}) {
                    Vec3 from = new Vec3(site.foot().getX() - back, eye, z);
                    far(context, world, from, windows, "from-road-" + back + "-west");
                    far(
                            context,
                            world,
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
    private void far(ClientGameTestContext context, TextureTestWorld world, Vec3 eye, Vec3 target, String still) {
        world.view(0, eye, target, FAR_TICKS);
        ClientWait.until(context, "the far chunks drawn", ClientWait::isWorldDrawn);
        screenshot(context, still);
    }

    /**
     * Cameras placed from the lander's foot, as the site lies south of the road; mirrored with it when it lies
     * north.
     */
    private record Views(TextureTestWorld world, CrashSite site) {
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

    /** The Y just over the ground at a camera's place, its chunk loaded first. */
    private static double ground(ServerLevel level, Vec3 eye) {
        BlockPos at = BlockPos.containing(eye);
        level.getChunk(at);
        return level.getHeight(Heightmap.Types.WORLD_SURFACE, at.getX(), at.getZ());
    }
}
