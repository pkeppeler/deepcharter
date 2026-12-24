package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.serialization.Dynamic;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.fuel.ReturnGauge;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Stills for #2271 and #2276: the console with a dry Mole and a tug already out; the mark on a tug's fuel bar and its
 * two warnings, underground; and the line an owner gets at the login after their Mole was towed home.
 *
 * <p>SHORTCUT: the dry Mole stands in the bay; the tug is carried to a room dug under the pad; and the owed tow home is
 * written into the saved hangar records before the world is closed, since a lone player cannot be away while towed.
 */
public class TugReviewStillsScenario extends EvidenceScenario {
    /** Blocks under the pad's ground, and east of the hangar, of the room the tug hangs in. */
    private static final int DOWN = 60;

    private static final int EAST = 40;
    private static final int TICKS_PER_FRAME = 3;
    private static final int TYPING_FRAMES = 30;
    private static final int HOLD_FRAMES = 4;

    @Override
    protected String name() {
        return "tug-review-stills";
    }

    @Override
    protected Pacing pacing() {
        return new Pacing(TICKS_PER_FRAME, TYPING_FRAMES, HOLD_FRAMES);
    }

    @Override
    protected void run(ClientGameTestContext context) {
        TestWorldSave save;
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            save = singleplayer.getWorldSave();
            awaitWorld(context);
            BlockPos console = singleplayer.getServer().computeOnServer(RescueTugScenario::setUp);
            singleplayer.getServer().runOnServer(TownPowers::switchOn);
            singleplayer
                    .getServer()
                    .runOnServer(server -> server.getCommands()
                            .performPrefixedCommand(
                                    server.createCommandSourceStack(),
                                    "effect give @a minecraft:night_vision infinite 0 true"));
            RescueTugScenario.await(
                    context,
                    singleplayer,
                    server -> Hangar.moleOf(
                                    server,
                                    server.getPlayerList()
                                            .getPlayers()
                                            .getFirst()
                                            .getUUID())
                            .isPresent());
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity mole = Hangar.moleOf(server, player.getUUID()).orElseThrow();
                mole.setFuel(0f);
                mole.setStranded(true);
            });
            context.waitTicks(40);
            openConsole(context, console);
            context.clickScreenButton("TUG: $100");
            context.waitTicks(10);
            context.setScreen(() -> null);
            openConsole(context, console);
            quiet(context);
            screenshot(context, "console-with-a-dry-mole-and-a-tug-out");
            context.setScreen(() -> null);

            UUID tugId = singleplayer
                    .getServer()
                    .computeOnServer(server -> HangarData.readable(server)
                            .orElseThrow()
                            .tugOf(server.getPlayerList()
                                    .getPlayers()
                                    .getFirst()
                                    .getUUID())
                            .orElseThrow()
                            .pod());
            Vec3 room = singleplayer.getServer().computeOnServer(server -> {
                BlockPos anchor = Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow();
                BlockPos floor = anchor.offset(EAST, -DOWN, 0);
                TowStage.fill(
                        server.overworld(),
                        floor.getX() - 6,
                        floor.getX() + 6,
                        floor.getY() - 1,
                        floor.getY() - 1,
                        floor.getZ() - 6,
                        floor.getZ() + 6,
                        Blocks.STONE);
                TowStage.fill(
                        server.overworld(),
                        floor.getX() - 5,
                        floor.getX() + 5,
                        floor.getY(),
                        floor.getY() + 5,
                        floor.getZ() - 5,
                        floor.getZ() + 5,
                        Blocks.AIR);
                return Vec3.atBottomCenterOf(floor);
            });
            singleplayer.getServer().runOnServer(server -> {
                RescueTugScenario.pod(server, tugId).setPos(room);
                server.getPlayerList().getPlayers().getFirst().teleportTo(room.x + 2, room.y, room.z);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                if (!player.startRiding(RescueTugScenario.pod(server, tugId), true, false)) {
                    throw new AssertionError("the player could not board the tug");
                }
            });
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
            context.waitTicks(30);
            warning(context, singleplayer, tugId, 1.2f, "the-warning-to-go-and-the-mark");
            warning(context, singleplayer, tugId, 0.6f, "the-warning-to-add-coal");

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.stopRiding();
                CompoundTag saved = (CompoundTag) HangarData.CODEC
                        .encodeStart(NbtOps.INSTANCE, HangarData.get(server))
                        .getOrThrow();
                ListTag owed = new ListTag();
                owed.add(new IntArrayTag(UUIDUtil.uuidToIntArray(player.getUUID())));
                saved.put("owed_tow_notices", owed);
                HangarData written = HangarData.CODEC
                        .parse(new Dynamic<Tag>(NbtOps.INSTANCE, saved))
                        .getOrThrow();
                written.setDirty();
                // world-data: the world is closed with this record, so that the next join finds the line owed
                server.getDataStorage().set(HangarData.TYPE, written);
            });
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        }
        try (TestSingleplayerContext reopened = save.open()) {
            awaitWorld(context);
            context.waitTicks(10);
            // The owed line was said at this join: it is taken, so the records hold it no longer.
            if (reopened.getServer()
                    .computeOnServer(server ->
                            !HangarData.get(server).state().owedTowNotices().isEmpty())) {
                throw new AssertionError("the login did not say the owed tow home");
            }
            context.runOnClient(client -> TransmissionOverlay.reset());
            screenshot(context, "the-login-line-after-a-tow-home");
        }
    }

    /** Sets the tug's tank to {@code share} of the mark's fuel, and shoots the line its pilot then gets. */
    private void warning(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, UUID tugId, float share, String shot) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity tug = RescueTugScenario.pod(server, tugId);
            tug.setFuel(ReturnGauge.mark(tug).orElseThrow().percent() * share);
        });
        // Chat would cover the action bar line.
        context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
        context.waitTicks(ReturnGauge.REFRESH_TICKS + 2);
        quiet(context);
        screenshot(context, shot);
    }

    private static void quiet(ClientGameTestContext context) {
        context.runOnClient(client -> TransmissionOverlay.reset());
    }

    private void openConsole(ClientGameTestContext context, BlockPos console) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
        ClientWait.screen(context, HangarScreen.class);
        HangarScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
        typeOut(context, () -> screen.typewriter().done());
    }
}
