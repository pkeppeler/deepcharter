package io.github.pkeppeler.deepcharter.colony.plinth;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.economy.Income;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LightSync;
import io.github.pkeppeler.deepcharter.layer.RoomSeal;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * The first colony's sealed vault (#1878), the layer 2 find set's reward. When a charter completes the set, the vault
 * appears somewhere in layer 2, {@link FindSetTuning#vaultMinDistance} to {@link FindSetTuning#vaultMaxDistance} blocks
 * across from the colony, on the charter's scanners. It is placed at run time, not by worldgen: its room is carved when
 * its chunk next loads (or at once, if it is loaded), sealed first and held from the client until its light is settled.
 * Its door holds the first colony's payroll, paid to the charter's account, and the colony strongbox, handed to the
 * member who opens it. It opens once, for its own charter only.
 */
public final class FirstColonyVault {
    /** The room's half width and its height, round the door at its floor's middle. */
    private static final int HALF = 2;

    private static final int HEIGHT = 4;

    private FirstColonyVault() {}

    /** How often, in ticks, an unbuilt vault whose chunk is loaded already is built. */
    private static final int BUILD_TICKS = 20;
    /** How many places a vault tries before it takes a chunk another charter's vault holds. */
    private static final int TRIES = 64;

    static void init() {
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, newlyGenerated) -> onChunkLoad(level, chunk));
        ServerTickEvents.END_SERVER_TICK.register(FirstColonyVault::tick);
    }

    /**
     * The level the layers are bands of: the overworld of a campaign world, else the first loaded campaign level (a
     * test world's sample), else the level of layer 2 when it is a dimension of its own. Empty when there is none.
     */
    static Optional<ServerLevel> campaignLevel(MinecraftServer server) {
        if (LayerChain.isCampaign(server.overworld())) {
            return Optional.of(server.overworld());
        }
        for (ServerLevel level : server.getAllLevels()) {
            if (LayerChain.isCampaign(level)) {
                return Optional.of(level);
            }
        }
        return Optional.ofNullable(server.getLevel(LayerChain.dimension(2)));
    }

    /**
     * Makes {@code charter}'s vault, from the colony's centre: its place is chosen and saved now, in a chunk no other
     * charter's vault holds; its room is built when its chunk loads, or on the next {@link #BUILD_TICKS} tick if it is
     * loaded already. Logs and records nothing where it cannot, so a later use of the whole plinth heals it.
     */
    static void make(MinecraftServer server, CharterId charter) {
        campaignLevel(server)
                .ifPresentOrElse(
                        level -> make(server, charter, level.getRandom()),
                        () -> notMade(charter, "there is no layer 2"));
    }

    /** As {@link #make(MinecraftServer, CharterId)}, the place rolled with {@code random}. */
    public static void make(MinecraftServer server, CharterId charter, RandomSource random) {
        Optional<ServerLevel> level = campaignLevel(server);
        Optional<FindSetData> data = FindSets.readable(server);
        if (level.isEmpty() || layerTwo(level.get()).isEmpty()) {
            notMade(charter, "there is no layer 2");
            return;
        }
        if (data.isEmpty()) {
            notMade(charter, "the find sets cannot be read");
            return;
        }
        BlockPos near = Colony.placed(server)
                .map(ColonySite.Placed::center)
                .orElseGet(() -> server.overworld().getRespawnData().pos());
        Optional<BlockPos> door = doorFor(level.get(), near, random, data.get().vaultChunks());
        if (door.isEmpty()) {
            notMade(charter, "every place it rolled (" + TRIES + ") is another charter's vault chunk");
            return;
        }
        place(level.get(), charter, door.get());
    }

    private static void notMade(CharterId charter, String why) {
        DeepCharter.LOGGER.error(
                "Charter {} completed the layer 2 find set, but its vault could not be placed ({}): a use of the whole "
                        + "plinth tries again",
                charter,
                why);
    }

    /**
     * Where a vault for a colony at {@code near} goes in {@code level}: a chunk {@code vaultMinDistance} to {@code
     * vaultMaxDistance} blocks across from it, at a random bearing, that is not in {@code taken} (other charters'
     * vaults), its door at the chunk's middle and halfway up layer 2. Empty when the level has no layer 2, or when
     * {@link #TRIES} places are all taken.
     */
    public static Optional<BlockPos> doorFor(
            ServerLevel level, BlockPos near, RandomSource random, Set<ChunkPos> taken) {
        for (int i = 0; i < TRIES; i++) {
            Optional<BlockPos> door = doorFor(level, near, random);
            if (door.isEmpty() || !taken.contains(ChunkPos.containing(door.get()))) {
                return door;
            }
        }
        return Optional.empty();
    }

    /** One random place for a vault, as {@link #doorFor(ServerLevel, BlockPos, RandomSource, Set)} tries. */
    private static Optional<BlockPos> doorFor(ServerLevel level, BlockPos near, RandomSource random) {
        Optional<LayerChain.Band> band = layerTwo(level);
        if (band.isEmpty()) {
            return Optional.empty();
        }
        FindSetTuning tuning = FindSetTuning.DEFAULT;
        double angle = random.nextDouble() * 2 * Math.PI;
        int distance =
                tuning.vaultMinDistance() + random.nextInt(tuning.vaultMaxDistance() - tuning.vaultMinDistance() + 1);
        ChunkPos chunk = ChunkPos.containing(near.offset(
                (int) Math.round(Math.cos(angle) * distance), 0, (int) Math.round(Math.sin(angle) * distance)));
        int y = band.get().minY() + band.get().height() / 2;
        return Optional.of(new BlockPos(chunk.getMiddleBlockX(), y, chunk.getMiddleBlockZ()));
    }

    /** Layer 2's band in {@code level}: one of its campaign layers, or the whole level when it is layer 2's own. */
    private static Optional<LayerChain.Band> layerTwo(ServerLevel level) {
        Optional<LayerChain.Band> band = LayerChain.campaignLayersIn(level).stream()
                .filter(layer -> layer.layer() == 2)
                .findFirst();
        return band.isPresent()
                ? band
                : LayerChain.bandAt(level, level.getMinY()).filter(found -> found.layer() == 2);
    }

    /**
     * Records {@code charter}'s vault at {@code door} in {@code level}, unbuilt: its room is built when its chunk
     * loads, or by the next {@link #BUILD_TICKS} tick if it is loaded already. Does nothing while the sets cannot be
     * read.
     */
    public static void place(ServerLevel level, CharterId charter, BlockPos door) {
        FindSets.readable(level.getServer())
                .ifPresent(data -> data.setVault(
                        charter, new FindSetData.Vault(FindSetData.at(level.dimension(), door), false, false)));
    }

    /** Builds each unbuilt vault whose chunk is loaded already: one made beside a player does not wait for a reload. */
    private static void tick(MinecraftServer server) {
        if (server.getTickCount() % BUILD_TICKS != 0) {
            return;
        }
        Optional<FindSetData> data = FindSets.readable(server);
        if (data.isEmpty()) {
            return;
        }
        for (Map.Entry<CharterId, FindSetData.Vault> entry :
                data.get().unbuiltVaults().entrySet()) {
            GlobalPos pos = entry.getValue().pos();
            try {
                ServerLevel level = server.getLevel(pos.dimension());
                if (level == null) {
                    continue;
                }
                LevelChunk chunk = level.getChunkSource()
                        .getChunkNow(pos.pos().getX() >> 4, pos.pos().getZ() >> 4);
                if (chunk != null) {
                    build(level, chunk, entry.getKey(), data.get());
                }
            } catch (RuntimeException e) {
                DeepCharter.LOGGER.error("Could not build charter {}'s vault at {}", entry.getKey(), pos, e);
            }
        }
    }

    private static void onChunkLoad(ServerLevel level, LevelChunk chunk) {
        Optional<FindSetData> data = FindSets.readable(level.getServer());
        if (data.isEmpty()) {
            return;
        }
        for (Map.Entry<CharterId, FindSetData.Vault> entry :
                data.get().unbuiltVaults().entrySet()) {
            GlobalPos pos = entry.getValue().pos();
            try {
                if (pos.dimension().equals(level.dimension())
                        && ChunkPos.containing(pos.pos()).equals(chunk.getPos())) {
                    build(level, chunk, entry.getKey(), data.get());
                }
            } catch (RuntimeException e) {
                DeepCharter.LOGGER.error("Could not build charter {}'s vault at {}", entry.getKey(), pos, e);
            }
        }
    }

    /** Seals and carves the vault's room in {@code chunk}, stands its door, and marks it built. */
    private static void build(ServerLevel level, LevelChunk chunk, CharterId charter, FindSetData data) {
        FindSetData.Vault vault = data.vault(charter).orElseThrow();
        BlockPos door = vault.pos().pos();
        BlockPos min = door.offset(-HALF, 0, -HALF);
        BlockPos max = door.offset(HALF, HEIGHT - 1, HALF);
        BlockState ground = LayerBlocks.groundOf(level, door.getY()).defaultBlockState();
        // The room and its shell lie inside the one chunk (the door is at its middle), so the carve is written to the
        // chunk as it loads, as the Conduit's casing is; the shell is sealed before the room is cut (RoomSeal's rule).
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (BlockPos at : BlockPos.betweenClosed(min.offset(-1, -1, -1), max.offset(1, 1, 1))) {
            boolean inside = at.getX() >= min.getX()
                    && at.getX() <= max.getX()
                    && at.getY() >= min.getY()
                    && at.getY() <= max.getY()
                    && at.getZ() >= min.getZ()
                    && at.getZ() <= max.getZ();
            if (!inside && RoomSeal.needsSealing(chunk.getBlockState(at))) {
                chunk.setBlockState(pos.set(at), ground, 0);
            }
        }
        for (BlockPos at : BlockPos.betweenClosed(min, max)) {
            chunk.setBlockState(pos.set(at), Blocks.AIR.defaultBlockState(), 0);
        }
        chunk.setBlockState(door, PlinthRegistry.VAULT.defaultBlockState(), 0);
        chunk.markUnsaved();
        level.sendBlockUpdated(
                door, Blocks.AIR.defaultBlockState(), PlinthRegistry.VAULT.defaultBlockState(), Block.UPDATE_CLIENTS);
        LightSync.holdSendUntilLit(level, min, max);
        data.setVault(charter, new FindSetData.Vault(vault.pos(), true, vault.opened()));
    }

    /**
     * Opens the vault at {@code door} for {@code player}: pays the payroll into their charter's account and hands them
     * the colony strongbox. Refuses, and says why, another charter's vault and one already opened.
     */
    static void open(ServerPlayer player, ServerLevel level, BlockPos door) {
        MinecraftServer server = level.getServer();
        Optional<FindSetData> data = FindSets.readable(server);
        if (data.isEmpty()) {
            // action-bar: deepcharter.find_set.refusal.unreadable
            player.sendOverlayMessage(Component.translatable("deepcharter.find_set.refusal.unreadable"));
            return;
        }
        Optional<CharterId> owner = data.get().vaultAt(FindSetData.at(level.dimension(), door));
        Optional<Charter> charter = Charters.readableCharterOf(server, player.getUUID());
        if (owner.isEmpty() || charter.isEmpty() || !charter.get().id().equals(owner.get())) {
            // action-bar: deepcharter.find_set.vault.sealed
            player.sendOverlayMessage(Component.translatable("deepcharter.find_set.vault.sealed"));
            return;
        }
        FindSetData.Vault vault = data.get().vault(owner.get()).orElseThrow();
        if (vault.opened()) {
            // action-bar: deepcharter.find_set.vault.empty
            player.sendOverlayMessage(Component.translatable("deepcharter.find_set.vault.empty"));
            return;
        }
        Income payroll = FindSetPrices.VAULT.income();
        if (Charters.deposit(server, owner.get(), payroll).isPresent()) {
            // action-bar: deepcharter.find_set.refusal.unreadable
            player.sendOverlayMessage(Component.translatable("deepcharter.find_set.refusal.unreadable"));
            return;
        }
        data.get().setVault(owner.get(), new FindSetData.Vault(vault.pos(), vault.built(), true));
        ItemStack strongbox = new ItemStack(PartUnits.unit(ComponentTrack.STRONGBOX));
        if (!player.getInventory().add(strongbox)) {
            player.spawnAtLocation(player.level(), strongbox);
        }
        BlockState state = level.getBlockState(door);
        if (state.is(PlinthRegistry.VAULT)) {
            level.setBlock(door, state.setValue(VaultBlock.OPEN, true), Block.UPDATE_ALL);
        }
        level.playSound(null, door, DeepSound.FIND_SET_COMPLETE.event(), SoundSource.BLOCKS, 1f, 0.7f);
        FindSets.sendAll(server, charter.get().roster());
        FindSets.tellMembers(
                server,
                charter.get(),
                Component.translatable(
                        "deepcharter.find_set.vault.opened", player.getDisplayName(), Money.format(payroll.dollars())));
    }
}
