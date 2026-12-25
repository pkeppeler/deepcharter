package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.CrashSite;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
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
                views.shoot("mast-near", -22, 4, -12, -13, EYE);
                views.shoot("mast-mid", -22, 4, -12, -22, 3);
                views.shoot("mast-aerial", -22, 1, -12, -20, 17);
                views.shoot("mast-range", -22, 4, -12, -40, EYE);
                views.shoot("both-range", -6, 6, -5, -48, EYE);
                Vec3 lander = Vec3.atBottomCenterOf(site.foot()).add(4, 8, 0);
                double z = road.roadHead().pos().getZ() + 0.5;
                double eye = town.getY() + EYE;
                for (int back : new int[] {60, 25, 0}) {
                    Vec3 from = new Vec3(site.foot().getX() - 10 - back, eye, z);
                    world.view(0, from, lander.add(-10, 0, 0), SETTLE_TICKS);
                    world.still("from-road-" + back + "-west");
                }
                // Straight down the road: the town ahead, the wreck off to one side.
                Vec3 ahead = new Vec3(site.foot().getX() - 70, eye, z);
                world.view(0, ahead, ahead.add(100, 4, 0), SETTLE_TICKS);
                world.still("down-the-road");
                for (int i = 0; i < WALK_FRAMES; i++) {
                    views.look(-14 + i * 0.25, 7, -4, -52 + i * 0.55, EYE, i == 0 ? SETTLE_TICKS : FRAME_TICKS);
                    frame(context);
                }
            });
        } finally {
            HaulRoadPins.built = false;
        }
    }

    /** Cameras placed from the lander's foot, as the site lies south of the road; mirrored with it when it lies north. */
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
