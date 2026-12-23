package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import io.github.pkeppeler.deepcharter.transmission.RadioLine;
import io.github.pkeppeler.deepcharter.transmission.RadioTuning;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.GameType;

/**
 * Evidence scenario "hal-radio" for #2203: a new player's first minutes with Hal on the radio of their issued Mole, in
 * a dark town. They board, drive, drill at the dig yard until ore is in the hold, fly up out of the bore, see the dark
 * town, land hard, and put the power on beside the Mole. Each still is named for the line on screen.
 */
public class HalRadioScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 4;
    /** Ticks to wait for the hangar to issue the Mole, or for a line to come up and type out. */
    private static final int WAIT_TICKS = 900;

    /** Blocks a tick: faster than the drop between two slabs, well under the hard landing speed. */
    private static final double BRAKE_ABOVE = 0.45;

    private static final int ORE_DEPTH = 14;

    private static final int DROP_HEIGHT = 7;

    @Override
    protected String name() {
        return "hal-radio";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                .create()) {
            awaitWorld(context);
            EvidenceWorld.pin(context, singleplayer);
            singleplayer.getServer().runOnServer(server -> {
                player(server).setGameMode(GameType.SURVIVAL);
                player(server).addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 100_000, 0, false, false));
                Charters.found(server, player(server).getUUID(), "Radio Charter");
            });
            awaitFrames(
                    context,
                    "the Mole is issued",
                    () -> singleplayer
                            .getServer()
                            .computeOnServer(server -> mole(server).isPresent()));
            // Joy's welcome and the Mole's message play out first.
            awaitFrames(
                    context, "the screen is free", () -> !context.computeOnClient(c -> TransmissionOverlay.active()));

            BlockPos yard = singleplayer.getServer().computeOnServer(server -> {
                ColonySite.Placed colony =
                        Colony.placed(server).orElseThrow(() -> new AssertionError("the colony was not built"));
                return colony.center().offset(-34, 1, -18);
            });
            singleplayer
                    .getServer()
                    .runOnServer(server -> player(server)
                            .teleportTo(
                                    server.overworld(),
                                    yard.getX(),
                                    yard.getY(),
                                    yard.getZ(),
                                    Set.of(),
                                    180f,
                                    10f,
                                    true));
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod = mole(server).orElseThrow();
                pod.teleportTo(yard.getX(), yard.getY(), yard.getZ());
                if (!player(server).startRiding(pod, true, false)) {
                    throw new AssertionError("the player could not board the Mole");
                }
            });
            // From outside, so that the pod and the town show behind the lines.
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
            line(context, RadioLine.BOARD);

            context.getInput().holdKey(options -> options.keyUp);
            tickFrames(context, 8);
            context.getInput().releaseKey(options -> options.keyUp);
            line(context, RadioLine.DRIVE);

            // Ore a short dig down from where the drive ended: the real one is minutes of drilling away. Deep enough to
            // be a bore to climb out of.
            singleplayer.getServer().runOnServer(server -> {
                BlockPos under = mole(server).orElseThrow().blockPosition().below(ORE_DEPTH);
                BlockPos.betweenClosed(under.offset(-3, -1, -3), under.offset(3, 0, 3))
                        .forEach(pos -> server.overworld()
                                .setBlockAndUpdate(
                                        pos, OreRegistry.block(OreType.IRONIUM).defaultBlockState()));
            });

            // Down until the hold has ore, then a little more for the climb.
            context.getInput().holdKey(options -> options.keySprint);
            line(context, RadioLine.DRILL);
            // Braked with the rotor where it drops into a cave, so that the first hard landing is the one staged later.
            awaitFrames(context, "ore in the hold", () -> {
                if (singleplayer
                        .getServer()
                        .computeOnServer(server -> fallingFast(mole(server).orElseThrow()))) {
                    context.getInput().holdKey(options -> options.keyJump);
                } else {
                    context.getInput().releaseKey(options -> options.keyJump);
                }
                return singleplayer
                        .getServer()
                        .computeOnServer(server ->
                                !mole(server).orElseThrow().cargo().entries().isEmpty());
            });
            context.getInput().releaseKey(options -> options.keyJump);
            context.getInput().releaseKey(options -> options.keySprint);
            line(context, RadioLine.FIRST_ORE);

            context.getInput().holdKey(options -> options.keyJump);
            line(context, RadioLine.FLY);
            // Straight back onto the yard from the top of the climb: left alone, the pod falls down its own bore.
            onTheYard(singleplayer, yard, 1);
            context.getInput().releaseKey(options -> options.keyJump);
            // Then off along the ground with the dark town in sight.
            // tick-wait: the dark town waits for Hal to have been quiet for a fixed number of ticks
            context.waitTicks(RadioTuning.DEFAULT.quietTicks());
            context.getInput().holdKey(options -> options.keyUp);
            line(context, RadioLine.DARK_TOWN);
            context.getInput().releaseKey(options -> options.keyUp);

            // Then dropped onto it.
            onTheYard(singleplayer, yard, DROP_HEIGHT);
            line(context, RadioLine.HARD_LANDING);

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = player(server);
                if (!Terminals.powerOn(player)) {
                    throw new AssertionError("the power should go on");
                }
            });
            context.waitTicks(singleplayer.getServer().computeOnServer(TownLights::lightingTicks));
            line(context, RadioLine.LIGHTS_ON);
        }
    }

    private static boolean fallingFast(PodEntity pod) {
        return !pod.onGround() && -pod.getDeltaMovement().y > BRAKE_ABOVE;
    }

    private static void onTheYard(TestSingleplayerContext singleplayer, BlockPos yard, int above) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod = mole(server).orElseThrow();
            pod.teleportTo(yard.getX() + 3.5, yard.getY() + above, yard.getZ() + 3.5);
            pod.setDeltaMovement(0, 0, 0);
        });
    }

    /** Records until Hal's {@code line} is on screen and typed out, then takes its still. */
    private void line(ClientGameTestContext context, RadioLine line) {
        awaitFrames(
                context,
                "Hal's " + line + " line",
                () -> context.computeOnClient(c ->
                        TransmissionOverlay.radioShown().equals(Optional.of(line)) && TransmissionOverlay.typed()));
        screenshot(context, line.getSerializedName());
    }

    private interface Check {
        boolean met();
    }

    private void awaitFrames(ClientGameTestContext context, String what, Check check) {
        for (int tick = 0; tick < WAIT_TICKS; tick++) {
            if (check.met()) {
                return;
            }
            context.waitTicks(1); // tick-wait: one frame each few ticks
            if (tick % TICKS_PER_FRAME == 0) {
                frame(context);
            }
        }
        throw new AssertionError("gave up waiting for " + what);
    }

    /** The player's issued Mole, once it is loaded. */
    private static Optional<PodEntity> mole(MinecraftServer server) {
        return HangarData.readable(server)
                .flatMap(data -> data.slotOf(player(server).getUUID()))
                .map(slot -> server.overworld().getEntity(slot.pod()))
                .filter(PodEntity.class::isInstance)
                .map(PodEntity.class::cast);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
