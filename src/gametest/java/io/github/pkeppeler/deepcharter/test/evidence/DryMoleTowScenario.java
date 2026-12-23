package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "tug-tows-a-dry-mole" for #2276: a rescue tug hooks a Mole that still works and has no fuel at the
 * foot of a shaft, climbs out with it on the cable and docks in the bay, where the Mole stays, unharmed.
 *
 * <p>SHORTCUT: as {@link RescueTugScenario}, the shaft is a rock in the sky, and the tug is carried to it and back.
 */
public class DryMoleTowScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int TYPING_FRAMES = 30;
    private static final int HOLD_FRAMES = 8;
    private static final int MAX_CLIMB_TICKS = 600;
    private static final int OVER_THE_TOP = 10;
    private static final int OVER_THE_BAY = 3;
    private static final double BESIDE = 4;
    private static final float CHASE_PITCH = 55f;

    @Override
    protected String name() {
        return "tug-tows-a-dry-mole";
    }

    @Override
    protected Pacing pacing() {
        return new Pacing(TICKS_PER_FRAME, TYPING_FRAMES, HOLD_FRAMES);
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            singleplayer.getServer().computeOnServer(RescueTugScenario::setUp);
            // The rock in the sky is unlit, and the pods must show.
            singleplayer
                    .getServer()
                    .runOnServer(server -> server.getCommands()
                            .performPrefixedCommand(
                                    server.createCommandSourceStack(),
                                    "effect give @a minecraft:night_vision infinite 0 true"));
            context.waitTicks(40);
            Vec3 bay = singleplayer
                    .getServer()
                    .computeOnServer(server -> Vec3.atBottomCenterOf(
                            Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow()));
            BlockPos rock = singleplayer.getServer().computeOnServer(RescueTugScenario::stageShaft);
            int floor = RescueTugScenario.FLOOR_Y;
            UUID[] ids = singleplayer.getServer().computeOnServer(server -> {
                ServerLevel level = server.overworld();
                // The lid the other scenario's tug drops through: this one only climbs.
                int lid = floor + RescueTugScenario.ROCK_HEIGHT;
                TowStage.fill(
                        level,
                        rock.getX() + 1,
                        rock.getX() + 2,
                        lid,
                        lid,
                        rock.getZ() + 1,
                        rock.getZ() + 2,
                        Blocks.AIR);
                PodEntity tug = TestEntities.create(PodRegistry.TUG, level);
                tug.setPos(rock.getX() + 2.0, floor, rock.getZ() + 2.0);
                tug.setYRot(-90f);
                level.addFreshEntity(tug);
                PodEntity mole = TestEntities.create(PodRegistry.POD, level);
                mole.setPos(rock.getX() + 5.0, floor, rock.getZ() + 2.0);
                mole.setYRot(-90f);
                level.addFreshEntity(mole);
                mole.setFuel(0f);
                mole.setStranded(true);
                return new UUID[] {tug.getUUID(), mole.getUUID()};
            });
            UUID tugId = ids[0];
            UUID moleId = ids[1];
            Vec3 tunnel = new Vec3(rock.getX() + 3.2, floor, rock.getZ() + 2.0);
            teleportLooking(
                    singleplayer,
                    tunnel,
                    tunnel.add(0, 1.62, 0),
                    new Vec3(rock.getX() + 5.0, floor + 1, rock.getZ() + 2.0));
            ClientWait.arrived(context, singleplayer.getServer());
            quiet(context);
            still(context, "a-dry-mole-at-the-foot-of-the-shaft");
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
                UseEntity.on(player, player.level(), InteractionHand.MAIN_HAND, RescueTugScenario.pod(server, tugId));
                UseEntity.on(player, player.level(), InteractionHand.MAIN_HAND, RescueTugScenario.pod(server, moleId));
                if (!PodTowing.towerId(RescueTugScenario.pod(server, moleId)).equals(Optional.of(tugId))) {
                    throw new AssertionError("the tug did not hook the dry Mole");
                }
            });
            quiet(context);
            still(context, "the-dry-mole-hooked");
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                if (!player.startRiding(RescueTugScenario.pod(server, tugId))) {
                    throw new AssertionError("the player could not board the tug");
                }
            });
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
            quiet(context);
            hold(context);
            context.getInput().holdKey(options -> options.keyJump);
            double out = floor + RescueTugScenario.ROCK_HEIGHT + OVER_THE_TOP;
            // Down the line at the Mole, which hangs below the tug.
            context.runOnClient(client -> ClientSession.player(client).setXRot(CHASE_PITCH));
            boolean climbed = false;
            for (int ticks = 0; ticks < MAX_CLIMB_TICKS && !climbed; ticks += TICKS_PER_FRAME) {
                context.waitTicks(TICKS_PER_FRAME);
                quiet(context);
                frame(context);
                climbed = singleplayer
                                .getServer()
                                .computeOnServer(server ->
                                        RescueTugScenario.pod(server, tugId).getY())
                        >= out;
            }
            context.getInput().releaseKey(options -> options.keyJump);
            if (!climbed) {
                throw new AssertionError("the tug did not climb out of the shaft in " + MAX_CLIMB_TICKS + " ticks");
            }
            quiet(context);
            screenshot(context, "climbing-out-with-the-dry-mole");
            singleplayer.getServer().runOnServer(server -> {
                RescueTugScenario.pod(server, tugId).setPos(bay.add(0, OVER_THE_BAY, 0));
                RescueTugScenario.pod(server, moleId).setPos(bay.add(0, 2 * OVER_THE_BAY, 0));
            });
            RescueTugScenario.await(
                    context, singleplayer, server -> server.overworld().getEntity(tugId) == null);
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
            quiet(context);
            screenshot(context, "docked-with-the-dry-mole");
            Vec3 moleAt = singleplayer
                    .getServer()
                    .computeOnServer(
                            server -> RescueTugScenario.pod(server, moleId).position());
            Vec3 near = moleAt.add(BESIDE, 0, BESIDE);
            teleportLooking(singleplayer, near, near.add(0, 1.62, 0), moleAt.add(0, 1, 0));
            context.waitTicks(20);
            quiet(context);
            still(context, "the-dry-mole-in-the-bay");
        }
    }

    /** Clears the story boxes, which would cover what the shot is about. */
    private static void quiet(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.hud.getChat().clearMessages(false);
        });
    }

    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }
}
