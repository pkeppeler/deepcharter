package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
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
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "first-dive" for #2230: a new charter's issued Mole, moved to the dig yard, holds sprint and bores
 * down through the surface band into layer 1, with the cockpit's fuel gauge in view.
 */
public class FirstDiveScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 10;
    /** Blocks into layer 1 where the recording ends. */
    private static final int INTO_LAYER_1 = 12;

    private static final int MAX_FRAMES = 200;
    private static final int CLOSE_FRAMES = 45;
    private static final int CLOSE_TICKS_PER_FRAME = 2;
    private static final int TRENCH_DEPTH = 18;
    private static final int READ_TICKS = 260;
    /** Blocks a tick: faster than a one-block fall between slabs, well under the hard landing speed. */
    private static final double BRAKE_ABOVE = 0.45;

    private record PodState(double y, double sink, boolean onGround) {
        static PodState of(PodEntity pod) {
            return new PodState(pod.getY(), -pod.getDeltaMovement().y, pod.onGround());
        }
    }
    /** Ticks to wait for the hangar to issue the Mole. */
    private static final int ISSUE_TICKS = 600;

    @Override
    protected String name() {
        return "first-dive";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                .create()) {
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            EvidenceWorld.pin(context, singleplayer);
            singleplayer
                    .getServer()
                    .runOnServer(server -> Charters.found(server, player(server).getUUID(), "First Dive"));
            for (int i = 0;
                    i < ISSUE_TICKS
                            && !singleplayer
                                    .getServer()
                                    .computeOnServer(server -> mole(server).isPresent());
                    i++) {
                context.waitTick();
            }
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
            ClientWait.until(
                    context,
                    "the player riding the Mole",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
            // A trench south of the shaft, so the chase camera sees the pod and its drill from outside.
            singleplayer
                    .getServer()
                    .runOnServer(server -> BlockPos.betweenClosed(
                                    yard.getX() - 3,
                                    yard.getY() - TRENCH_DEPTH,
                                    yard.getZ() + 1,
                                    yard.getX() + 2,
                                    yard.getY() - 1,
                                    yard.getZ() + 7)
                            .forEach(pos -> server.overworld().setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState())));
            // So the dark trench reads. Then the chat lines fade and the welcome message is waved off.
            singleplayer
                    .getServer()
                    .runOnServer(server -> player(server)
                            .addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 100_000, 0, false, false)));
            context.waitTicks(READ_TICKS);
            context.getInput().pressKey(InputConstants.KEY_Z);
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
            context.waitTicks(10);
            screenshot(context, "dig-yard-full-tank");
            context.getInput().holdKey(options -> options.keySprint);
            int layer1Top = CampaignBands.LAYER_1.maxY();
            double y = yard.getY();
            boolean halfway = false;
            boolean arrived = false;
            // The first stretch at a close pace from outside: the drill stays down through each one-block fall.
            for (int i = 0; i < CLOSE_FRAMES; i++) {
                context.waitTicks(CLOSE_TICKS_PER_FRAME);
                frame(context);
                if (i == CLOSE_FRAMES / 2) {
                    screenshot(context, "drill-from-outside");
                }
            }
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            // Ticked one at a time: the pilot holds jump as soon as the pod drops fast, as into a cave, and lets go
            // once
            // it sinks slowly, so the landing is braked.
            boolean braking = false;
            boolean braked = false;
            boolean landed = true;
            for (int i = 0; i < MAX_FRAMES * TICKS_PER_FRAME && (y > layer1Top - INTO_LAYER_1 || !landed); i++) {
                context.waitTick();
                if (i % TICKS_PER_FRAME == 0) {
                    frame(context);
                }
                PodState state = singleplayer
                        .getServer()
                        .computeOnServer(server -> PodState.of(mole(server).orElseThrow()));
                y = state.y();
                landed = state.onGround();
                boolean fast = !state.onGround() && state.sink() > BRAKE_ABOVE;
                if (fast != braking) {
                    braking = fast;
                    if (braking) {
                        braked = true;
                        context.getInput().holdKey(options -> options.keyJump);
                    } else {
                        context.getInput().releaseKey(options -> options.keyJump);
                    }
                }
                if (!halfway && y <= 0) {
                    halfway = true;
                    screenshot(context, "surface-band-halfway");
                }
                if (!arrived && y <= layer1Top) {
                    arrived = true;
                    screenshot(context, "layer-1-reached");
                }
            }
            context.getInput().releaseKey(options -> options.keyJump);
            DeepCharter.LOGGER.info(
                    "first-dive: braked {}, hull {} at y {}",
                    braked,
                    singleplayer
                            .getServer()
                            .computeOnServer(
                                    server -> mole(server).orElseThrow().hull()),
                    y);
            context.getInput().releaseKey(options -> options.keySprint);
            if (!arrived) {
                throw new AssertionError("the Mole did not reach layer 1, it is at y " + y);
            }
            context.waitTicks(20);
            context.getInput().pressKey(InputConstants.KEY_Z);
            context.waitTicks(10);
            context.getInput().pressKey(InputConstants.KEY_Z);
            context.waitTicks(10);
            screenshot(context, "into-layer-1");
        }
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
