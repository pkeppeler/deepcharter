package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.layer.BlockReadoutHud;
import io.github.pkeppeler.deepcharter.layer.HandDepth;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "hand-depth" (#1647, ADR 0131): what a hand meets with depth.
 *
 * <ol>
 *   <li>In the Stone Benches, three doublings below the Topsoil Claims, an iron pick at shale: the readout says "Hard
 *       rock: 8x slower by hand", the action bar says it while the pick works, and the block goes (still
 *       {@code slowed}).</li>
 *   <li>In layer 2, a diamond pick at the rock: the readout says it is too hard by hand, the swing makes no crack,
 *       chat names the hand drill and a pod's drill, and the action bar echoes the reason (stills {@code bare-hand}
 *       and {@code refused}).</li>
 *   <li>The same rock with a hand drill: no hint, a crack that grows over 8 s, and the block goes (still
 *       {@code drilled}).</li>
 * </ol>
 */
public class HandDepthScenario extends EvidenceScenario {
    private static final int X = 6300;
    private static final int Z = 6300;
    private static final int TICKS_PER_FRAME = 4;
    private static final int LIMIT_TICKS = 400;
    private static final int REFUSED_TICKS = 60;
    private static final int DOUBLINGS = 3;

    @Override
    protected String name() {
        return "hand-depth";
    }

    /** The floor of a chamber whose rock face, two rows up, sits {@code rows} below layer 1's first zone. */
    private static int slowedFloorY(MinecraftServer server) {
        int rows = DOUBLINGS * LayerTuning.DEFAULT.handBreak().doublingRows();
        return HandDepth.firstZoneFloor(TestLayers.band(TestLayers.level(server, 1), 1)) - rows - 1;
    }

    /** A lit chamber in {@code layer}, a face of {@code block} at eye height to the north, the player at it. */
    private static BlockPos stage(MinecraftServer server, int layer, int floorY, Block block, ItemStack held) {
        ServerLevel level = TestLayers.level(server, layer);
        stoneChamber(
                level, X, Z, floorY, new BlockPos(X - 3, floorY + 4, Z - 5), new BlockPos(X + 3, floorY + 4, Z - 5));
        BlockPos face = new BlockPos(X, floorY + 1, Z - 2);
        level.setBlock(face, block.defaultBlockState(), Block.UPDATE_ALL);
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        player.setGameMode(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        player.teleportTo(level, X + 0.5, floorY, Z + 0.5, Set.of(), 180f, 20f, true);
        return face;
    }

    private static boolean hintIs(String key) {
        return BlockReadoutHud.shown()
                .flatMap(readout -> readout.hint())
                .filter(hint -> hint.getContents() instanceof TranslatableContents translatable
                        && translatable.getKey().equals(key))
                .isPresent();
    }

    private void hold(ClientGameTestContext context, int frames) {
        for (int i = 0; i < frames; i++) {
            context.waitTicks(TICKS_PER_FRAME); // tick-wait: one frame of the recording
            frame(context);
        }
    }

    /**
     * Fails unless the client and the server give the held tool the same destroy progress at {@code face}, and it is
     * {@code expected}: ticks mean nothing on the software renderer, so the rule is checked by its value.
     */
    private static void requireAgreed(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            int layer,
            BlockPos face,
            float expected) {
        float client = context.computeOnClient(client1 -> {
            ClientLevel level = Objects.requireNonNull(client1.level, "the client has no level");
            return level.getBlockState(face).getDestroyProgress(Objects.requireNonNull(client1.player), level, face);
        });
        float server = singleplayer.getServer().computeOnServer(server1 -> {
            ServerLevel level = TestLayers.level(server1, layer);
            return level.getBlockState(face)
                    .getDestroyProgress(server1.getPlayerList().getPlayers().getFirst(), level, face);
        });
        if (Math.abs(client - expected) > 1e-6 || Math.abs(server - expected) > 1e-6) {
            throw new AssertionError("destroy progress at " + face.toShortString() + ": client " + client + ", server "
                    + server + ", expected " + expected);
        }
    }

    /** Mines {@code face} with the attack button pinned until it goes. */
    private void mine(ClientGameTestContext context, TestSingleplayerContext singleplayer, int layer, BlockPos face) {
        EvidencePins.attackHeld = true;
        try {
            for (int tick = 1; tick <= LIMIT_TICKS; tick++) {
                context.waitTicks(1); // tick-wait: the mining is the game's own, one step a tick
                if (tick % TICKS_PER_FRAME == 0) {
                    frame(context);
                }
                if (singleplayer
                        .getServer()
                        .computeOnServer(server -> TestLayers.level(server, layer)
                                .getBlockState(face)
                                .isAir())) {
                    return;
                }
            }
        } finally {
            EvidencePins.attackHeld = false;
        }
        throw new AssertionError(
                "the face at " + face.toShortString() + " was not broken in " + LIMIT_TICKS + " ticks");
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));

            // 1. Slowed: an iron pick in the Stone Benches.
            BlockPos shale = singleplayer
                    .getServer()
                    .computeOnServer(server -> stage(
                            server,
                            1,
                            slowedFloorY(server),
                            LayerBlocks.PACKED_SHALE,
                            new ItemStack(Items.IRON_PICKAXE)));
            ClientWait.until(context, "the player in layer 1", client -> TestLayers.clientIsIn(client, 1));
            context.getInput().lookAt(shale);
            ClientWait.until(
                    context, "the slowed hint on the shale", client -> hintIs("deepcharter.layer.hand.slowed"));
            hold(context, 6);
            requireAgreed(context, singleplayer, 1, shale, 6.0F / 1.5F / 30 / (1 << DOUBLINGS));
            mine(context, singleplayer, 1, shale);
            hold(context, 2);
            screenshot(context, "slowed");

            // 2. Refused: a bare hand, then a diamond pick, at layer 2 rock. The readout is the same for both: it
            // names what does cut it and never says "pick" to an empty hand.
            BlockPos rock = singleplayer
                    .getServer()
                    .computeOnServer(
                            server -> stage(server, 2, TestLayers.worldY(2, 80), Blocks.STONE, ItemStack.EMPTY));
            ClientWait.until(context, "the player in layer 2", client -> TestLayers.clientIsIn(client, 2));
            context.getInput().lookAt(rock);
            ClientWait.until(
                    context,
                    "the too-hard hint on layer 2 rock, bare handed",
                    client -> hintIs("hint.deepcharter.too_hard_by_hand"));
            hold(context, 4);
            screenshot(context, "bare-hand");
            singleplayer
                    .getServer()
                    .runOnServer(server -> server.getPlayerList()
                            .getPlayers()
                            .getFirst()
                            .setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_PICKAXE)));
            ClientWait.until(
                    context,
                    "the too-hard hint on layer 2 rock, with a diamond pick",
                    client -> hintIs("hint.deepcharter.too_hard_by_hand")
                            && client.player != null
                            && client.player.getMainHandItem().is(Items.DIAMOND_PICKAXE));
            EvidencePins.attackHeld = true;
            try {
                hold(context, REFUSED_TICKS / TICKS_PER_FRAME);
            } finally {
                EvidencePins.attackHeld = false;
            }
            boolean stands = singleplayer
                    .getServer()
                    .computeOnServer(server ->
                            TestLayers.level(server, 2).getBlockState(rock).is(Blocks.STONE));
            if (!stands) {
                throw new AssertionError("a diamond pick broke layer 2 rock");
            }
            screenshot(context, "refused");

            // 3. Drilled: the hand drill at the same rock.
            singleplayer
                    .getServer()
                    .runOnServer(server -> server.getPlayerList()
                            .getPlayers()
                            .getFirst()
                            .setItemInHand(
                                    InteractionHand.MAIN_HAND,
                                    new ItemStack(RepairRegistry.item(Consumable.HAND_DRILL))));
            hold(context, 4);
            requireAgreed(context, singleplayer, 2, rock, 1.0F / 160);
            mine(context, singleplayer, 2, rock);
            hold(context, 2);
            screenshot(context, "drilled");
        }
    }
}
