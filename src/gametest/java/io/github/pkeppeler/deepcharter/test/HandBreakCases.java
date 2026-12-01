package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.HandBreakChecks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Client GameTests for the hand rule (#1647, ADR 0131), in two classes, {@link HandBreakClientTest} and {@link
 * HandBreakIronClientTest}, so that neither outruns a CI shard (#1574): the real client mines as the attack button
 * does, and the client and the server agree. A pick at layer 2 rock makes no crack and breaks nothing on either side;
 * a hand drill cuts it in its 8 s; an iron pick in the Stone Benches is slowed on both sides alike, with no ghost
 * break and no block that comes back.
 */
abstract class HandBreakCases implements FabricClientGameTest {
    static final int X = 9300;
    static final int Z = 9300;

    /** The ticks after which a tool must have moved the client's progress: the pin is the only miner. */
    static final int PROGRESS_TICKS = 40;

    /** How long a refused tool swings, past any break time it could have had. */
    static final int REFUSED_TICKS = 160;

    static final int SETTLE_TICKS = 40;

    /**
     * What each concrete class's {@code runTest} runs after {@code ClientTestLog.start(this)}: the call stays in the
     * concrete class, which the
     * log lint reads, and this base is a client test in the scan's eyes (so its code is judged by the client gates,
     * not the server ones).
     */
    final void runCases(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            try {
                cases(context, two);
            } finally {
                EvidencePins.attackHeld = false;
            }
        }
    }

    /** What this class mines, with the two players in. */
    abstract void cases(ClientGameTestContext context, TwoPlayerServer two);

    /**
     * A room in {@code layer} at column {@code x}, its floor {@code localY} up the layer, with {@code block} in front
     * of the real player, who holds nothing yet. Returns the block's position.
     */
    static BlockPos prepare(TwoPlayerServer two, int layer, int x, int localY, Block block) {
        return two.server().computeOnServer(server -> {
            ServerLevel level = TestLayers.level(server, layer);
            BlockPos floor = TestLayers.pos(layer, x, localY, Z);
            RoomCarver.carve(level, x - 4, x + 4, floor.getY() - 3, floor.getY(), Z - 5, Z + 5, Blocks.STONE);
            RoomCarver.carve(level, x - 4, x + 4, floor.getY() + 1, floor.getY() + 6, Z - 5, Z + 5, Blocks.AIR);
            BlockPos target = floor.offset(0, 2, -2);
            level.setBlock(target, block.defaultBlockState(), Block.UPDATE_ALL);
            ServerPlayer player = realPlayer(server);
            player.setGameMode(GameType.SURVIVAL);
            // Facing north, at the block: a teleport that reaches the client after the test aims must not turn the
            // player away.
            player.teleportTo(level, x + 0.5, floor.getY() + 1, Z + 0.5, Set.of(), 180, 0, true);
            return target;
        });
    }

    static void hold(TwoPlayerServer two, ItemStack stack) {
        two.server().runOnServer(server -> realPlayer(server).setItemInHand(InteractionHand.MAIN_HAND, stack));
    }

    /**
     * Mines for up to {@code limit} ticks with the attack button held (the pin is on, see {@link
     * EvidencePins#attackHeld}). With {@code bites}, the client's progress must have moved by then (the pin is the
     * only miner, nothing steps the game mode here). Returns the ticks until the client saw the block gone, or {@code
     * limit} when it never did; when {@code expectBreak} the block must go.
     */
    static int mine(
            ClientGameTestContext context,
            BlockPos target,
            Block block,
            int limit,
            boolean bites,
            boolean expectBreak) {
        float start = HandBreakChecks.clientProgress(context);
        for (int tick = 0; tick < limit; tick++) {
            if (bites && tick == PROGRESS_TICKS) {
                HandBreakChecks.requireProgressedFrom(context, start, tick);
            }
            context.waitTicks(1); // tick-wait: the mining is one step a tick
            if (!clientHolds(context, target, block)) {
                return tick;
            }
        }
        require(!expectBreak, "the client never broke " + block + " in " + limit + " ticks");
        return limit;
    }

    /**
     * Waits for the client to hold the block the server placed: a block set on the server reaches the client a few
     * ticks later, and a new layer is a new level.
     */
    static void awaitBlock(ClientGameTestContext context, BlockPos target, Block block) {
        ClientWait.until(
                context,
                block + " at " + target.toShortString() + " in the client's level",
                client -> client.level != null
                        && client.level.getBlockState(target).is(block)
                        && client.player != null
                        && client.player.blockPosition().distSqr(target) < 36);
        context.getInput().lookAt(target);
        // The crosshair, which the game's own mining follows, must be on the block before anything is mined.
        ClientWait.until(
                context,
                "the crosshair on the block at " + target.toShortString(),
                client -> client.hitResult instanceof BlockHitResult hit
                        && hit.getBlockPos().equals(target),
                client -> "the crosshair is " + client.hitResult
                        + (client.hitResult instanceof BlockHitResult hit
                                ? " at " + hit.getBlockPos().toShortString() + " on "
                                        + Objects.requireNonNull(client.level).getBlockState(hit.getBlockPos())
                                : "")
                        + ", the player at "
                        + (client.player == null
                                ? "(none)"
                                : client.player.position() + " facing " + client.player.getYRot() + "/"
                                        + client.player.getXRot()));
    }

    /**
     * What the client holds of the block, for a failure message: its block, the player's game mode and the held item.
     */
    static String clientFacts(ClientGameTestContext context, BlockPos target) {
        return context.computeOnClient(
                client -> client.level == null || client.player == null || client.gameMode == null
                        ? "no level or player yet"
                        : "block " + client.level.getBlockState(target) + " at " + target.toShortString()
                                + ", game mode "
                                + client.gameMode.getPlayerMode() + ", held " + client.player.getMainHandItem()
                                + ", player at " + client.player.blockPosition().toShortString());
    }

    static boolean clientHolds(ClientGameTestContext context, BlockPos target, Block block) {
        return context.computeOnClient(client -> {
            ClientLevel level = Objects.requireNonNull(client.level, "the client has no level");
            return level.getBlockState(target).is(block);
        });
    }

    static boolean serverHolds(TwoPlayerServer two, int layer, BlockPos target, Block block) {
        return two.server()
                .computeOnServer(server ->
                        TestLayers.level(server, layer).getBlockState(target).is(block));
    }

    /**
     * Fails unless the client and the server give the real player's held tool the same destroy progress at {@code
     * target}, and it is {@code expected}: the client predicts what the server checks. Ticks mean nothing on the
     * software renderer, so the rule is checked by its value, not by how long a break took.
     */
    static void requireAgreed(
            ClientGameTestContext context, TwoPlayerServer two, int layer, BlockPos target, float expected) {
        // A held item set on the server reaches the client a few ticks later.
        Item held = two.server()
                .computeOnServer(
                        minecraft -> realPlayer(minecraft).getMainHandItem().getItem());
        ClientWait.until(
                context,
                "the client holding " + held,
                minecraft -> minecraft.player != null
                        && minecraft.player.getMainHandItem().is(held));
        float client = context.computeOnClient(minecraft -> {
            ClientLevel level = Objects.requireNonNull(minecraft.level, "the client has no level");
            return level.getBlockState(target)
                    .getDestroyProgress(Objects.requireNonNull(minecraft.player), level, target);
        });
        float server = two.server().computeOnServer(minecraft -> {
            ServerLevel level = TestLayers.level(minecraft, layer);
            return level.getBlockState(target).getDestroyProgress(realPlayer(minecraft), level, target);
        });
        require(
                Math.abs(client - expected) < 1e-6 && Math.abs(server - expected) < 1e-6,
                "destroy progress at " + target.toShortString() + ": client " + client + ", server " + server
                        + ", expected " + expected);
    }

    /** Fails unless {@code block} stands on both sides for {@link #SETTLE_TICKS} more ticks. */
    static void requireStands(
            ClientGameTestContext context, TwoPlayerServer two, int layer, BlockPos target, Block block, String what) {
        for (int tick = 0; tick < SETTLE_TICKS; tick++) {
            context.waitTicks(1); // tick-wait: a ghost break shows within a few ticks
            require(
                    clientHolds(context, target, block),
                    what + " broke on the client: " + clientFacts(context, target));
        }
        require(serverHolds(two, layer, target, block), what + " broke on the server");
    }

    /** Fails unless {@code block} stays gone on both sides for {@link #SETTLE_TICKS} more ticks: no ghost break. */
    static void requireGone(
            ClientGameTestContext context, TwoPlayerServer two, int layer, BlockPos target, Block block, String what) {
        for (int tick = 0; tick < SETTLE_TICKS; tick++) {
            context.waitTicks(1); // tick-wait: the server's correction of a ghost break arrives within a few ticks
            require(!clientHolds(context, target, block), what + ": the block came back on the client (a ghost break)");
        }
        require(!serverHolds(two, layer, target, block), what + ": the client broke it but the server still has it");
    }

    /**
     * The real client's player, who joined before the mock ({@link TwoPlayerServer} joins the mock beside the first).
     */
    static ServerPlayer realPlayer(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
