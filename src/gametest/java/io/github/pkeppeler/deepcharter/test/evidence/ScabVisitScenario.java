package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.DrifterAlarm;
import io.github.pkeppeler.deepcharter.creature.scab.Scab;
import io.github.pkeppeler.deepcharter.creature.scab.ScabTuning;
import io.github.pkeppeler.deepcharter.creature.scab.Scabs;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "scab-visit" (#931): the Scabs themselves, in a hall of layer 6 with lamps in its roof. Seen by
 * somebody on foot: a real pair comes out of the lava, crosses to the mouth and shuts five rows over a pod that drills
 * on; a second one turns back from a flare; the next is killed, the alarm rings and three come; and they climb down an
 * old shaft. Then from the seat of a pod that is parked beside their way.
 */
public class ScabVisitScenario extends EvidenceScenario {
    /** Rows of the old shaft. */
    private static final int OLD = 7;
    /** A narrow view: they are small in a hall. */
    private static final int FOV = 55;

    @Override
    protected String name() {
        return "scab-visit";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        context.runOnClient(client -> client.options.guiScale().set(2));
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            awaitWorld(context);
            world.getServer().runOnServer(ScabHall::enter);
            ClientWait.arrived(context, world.getServer());
            world.getServer().runOnServer(ScabHall::hall);
            ClientWait.lightSettled(context, world.getServer(), ScabHall.LAYER, ScabHall.X, ScabHall.Z, 24);
            EvidencePins.handsHidden = true;
            context.runOnClient(client -> client.options.fov().set(FOV));
            setHudHidden(context, true);
            MockPlayer pilot = world.getServer().computeOnServer(ScabHall::crew).getFirst();
            shutsTheBore(context, world, pilot);
            flare(context, world, pilot);
            killed(context, world, pilot);
            downAnOldShaft(context, world, pilot);
            fromASeat(context, world, pilot);
        } finally {
            EvidencePins.reset();
        }
    }

    private void shutsTheBore(ClientGameTestContext context, TestSingleplayerContext world, MockPlayer pilot) {
        PodEntity pod = seen(context, world, pilot);
        ScabHall.film(this, context, 20);
        ScabHall.clean(this, context, "1-out-of-the-lava", false);
        ScabHall.film(
                this,
                context,
                world,
                "one half way",
                server -> ScabHall.scabs(server).stream().anyMatch(scab -> scab.getX() < ScabHall.X + 11));
        ScabHall.clean(this, context, "2-on-the-way", false);
        ScabHall.film(this, context, world, "a first cell", server -> ScabHall.crusted(server) > 0);
        ScabHall.clean(this, context, "3-at-the-mouth", false);
        ScabHall.film(this, context, world, "a first row", server -> ScabHall.crusted(server) >= 16);
        ScabHall.clean(this, context, "4-first-row", false);
        ScabHall.film(
                this,
                context,
                world,
                "five rows",
                server -> ScabHall.crusted(server)
                        >= 16L * ScabTuning.DEFAULT.draw().rows());
        ScabHall.clean(this, context, "5-five-rows", false);
        ScabHall.film(this, context, 20);
        away(world, pilot, pod);
    }

    /** A flare beside the mouth while they are on their way. */
    private void flare(ClientGameTestContext context, TestSingleplayerContext world, MockPlayer pilot) {
        PodEntity pod = seen(context, world, pilot);
        ScabHall.film(
                this,
                context,
                world,
                "one half way",
                server -> ScabHall.scabs(server).stream().anyMatch(scab -> scab.getX() < ScabHall.X + 9));
        BlockPos at = ScabHall.shaft().offset(5, 0, 4);
        world.getServer().runOnServer(server -> {
            ServerLevel level = TestLayers.level(server, ScabHall.LAYER);
            level.setBlockAndUpdate(at, RepairRegistry.FLARE_LIGHT.defaultBlockState());
            DrawSources.addFlare(level, at, RepairRegistry.FLARE_LIGHT, 1, level.getGameTime() + 6000);
        });
        ScabHall.film(this, context, 10);
        ScabHall.clean(this, context, "6-flare", false);
        ScabHall.film(
                this,
                context,
                world,
                "them gone",
                server -> ScabHall.scabs(server).isEmpty());
        world.getServer().runOnServer(server -> pod.level().removeBlock(at, false));
        away(world, pilot, pod);
    }

    private void killed(ClientGameTestContext context, TestSingleplayerContext world, MockPlayer pilot) {
        PodEntity pod = seen(context, world, pilot);
        ScabHall.film(this, context, 40);
        world.getServer().runOnServer(server -> {
            for (Scab scab : ScabHall.scabs(server)) {
                scab.hurtServer(
                        (ServerLevel) scab.level(),
                        scab.damageSources().playerAttack(ScabHall.player(server)),
                        ScabTuning.DEFAULT.draw().health());
            }
            if (!DrifterAlarm.isRinging((ServerLevel) pod.level(), ScabHall.FLOOR)) {
                throw new AssertionError("the alarm should ring for a dead Scab");
            }
        });
        setHudHidden(context, false);
        ScabHall.film(this, context, 8);
        ScabHall.clean(this, context, "7-killed-and-alarm", false);
        setHudHidden(context, true);
        ScabHall.film(
                this,
                context,
                world,
                "three",
                server -> ScabHall.scabs(server).size()
                        == ScabTuning.DEFAULT.draw().alarmPair());
        ScabHall.film(this, context, 40);
        ScabHall.clean(this, context, "8-three-come", false);
        away(world, pilot, pod);
    }

    /** Down the wall of a shaft that was there before, to where the pod bores on: seen from its lip. */
    private void downAnOldShaft(ClientGameTestContext context, TestSingleplayerContext world, MockPlayer pilot) {
        world.getServer().runOnServer(server -> {
            solid(server);
            ScabHall.fill(
                    server,
                    ScabHall.shaft().below(OLD),
                    ScabHall.shaft().offset(3, -1, 3),
                    Blocks.AIR.defaultBlockState());
        });
        PodEntity pod = ScabHall.driven(world, pilot, new BlockPos(0, -OLD, 0));
        ScabHall.stand(context, world, new BlockPos(-1, 0, 1), 0, -90f, 62f);
        drills(context, world, pilot, pod);
        ScabHall.film(
                this,
                context,
                world,
                "one down the shaft",
                server -> ScabHall.scabs(server).stream().anyMatch(scab -> scab.getY() < ScabHall.FLOOR - 3));
        ScabHall.clean(this, context, "9-down-an-old-shaft", false);
        ScabHall.film(this, context, world, "a first row", server -> ScabHall.crusted(server) >= 16);
        ScabHall.clean(this, context, "10-shut-below", false);
        away(world, pilot, pod);
    }

    /** From the seat of a pod that is parked in a bay of the hall, while they pass. */
    private void fromASeat(ClientGameTestContext context, TestSingleplayerContext world, MockPlayer pilot) {
        world.getServer().runOnServer(server -> {
            solid(server);
            BlockPos bay = ScabHall.shaft().offset(11, 0, 6);
            ScabHall.fill(server, bay, bay.offset(6, 5, 11), Blocks.AIR.defaultBlockState());
        });
        PodEntity pod = ScabHall.driven(world, pilot, BlockPos.ZERO);
        ScabHall.board(context, world, new BlockPos(13, 0, 13));
        world.getServer().runOnServer(server -> {
            ScabHall.pod(server).setYRot(180f);
            ScabHall.player(server).setYRot(180f);
        });
        context.runOnClient(client -> {
            ClientSession.player(client).setYRot(180f);
            ClientSession.player(client).setXRot(15f);
        });
        drills(context, world, pilot, pod);
        ScabHall.film(
                this,
                context,
                world,
                "one before the cab",
                server -> ScabHall.scabs(server).stream().anyMatch(scab -> scab.getX() < ScabHall.X + 11));
        ScabHall.clean(this, context, "11-from-a-seat", false);
        ScabHall.film(this, context, 30);
        away(world, pilot, pod);
        ScabHall.leave(context, world);
    }

    /** {@code pilot}'s pod at the shaft, drilling, until a pair is out; the player watches from the corner behind. */
    private static PodEntity seen(ClientGameTestContext context, TestSingleplayerContext world, MockPlayer pilot) {
        world.getServer().runOnServer(ScabVisitScenario::solid);
        PodEntity pod = ScabHall.driven(world, pilot, BlockPos.ZERO);
        ScabHall.stand(context, world, new BlockPos(-1, 0, 5), 2, -108f, 18f);
        drills(context, world, pilot, pod);
        return pod;
    }

    private static void drills(
            ClientGameTestContext context, TestSingleplayerContext world, MockPlayer pilot, PodEntity pod) {
        ScabHall.quiet(context);
        world.getServer().runOnServer(server -> pilot.setInput(Inputs.SPRINT));
        ScabHall.awaitOnServer(context, world, "a pair on its way", server -> Scabs.outFor(pod));
    }

    /** Whole rock where the last bore was. */
    private static void solid(MinecraftServer server) {
        ScabHall.fill(
                server,
                ScabHall.shaft().below(ScabHall.DEEP - 1),
                ScabHall.shaft().offset(3, -1, 3),
                LayerBlocks.SCORIA.defaultBlockState());
    }

    private static void away(TestSingleplayerContext world, MockPlayer pilot, PodEntity pod) {
        world.getServer().runOnServer(server -> {
            pilot.releaseInput();
            pilot.player().stopRiding();
            pod.discard();
            ScabHall.scabs(server).forEach(Scab::discard);
        });
    }
}
