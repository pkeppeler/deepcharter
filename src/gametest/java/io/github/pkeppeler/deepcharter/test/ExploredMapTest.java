package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredCubesPayload;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredMap;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredMaps;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading.Kind;
import io.github.pkeppeler.deepcharter.test.support.FindBlocks;
import io.github.pkeppeler.deepcharter.test.support.GridBlocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Server GameTests for the ground a player has explored (#2264, ADR 0219): the map holds what the scanner showed and
 * where the player has been, never more, and it outlives the pod, the player's death, a logout and a full store.
 */
public class ExploredMapTest {
    /** A find in green shale. Not a constant: the class loads before the blocks are registered. */
    private static BlockState buriedFind() {
        return FindBlocks.of(FindKind.COLONY_RELICS).in(LayerBlocks.GREEN_SHALE.defaultBlockState());
    }

    private static ScanSlice scan(BlockGetter blocks, BlockPos origin, int tier) {
        return ScanSlice.scan(blocks, origin, Direction.EAST, tier, Chassis.MOLE, Set.of(), ScanSlice.FindReach.NONE);
    }

    private static void expectKind(GameTestHelper helper, ExploredProbe map, BlockPos pos, Kind kind, String what) {
        Optional<Reading> read = map.at(pos);
        expect(
                helper,
                read.map(Reading::kind).equals(Optional.of(kind)),
                "%s should be remembered as %s, it is %s",
                what,
                kind,
                read);
    }

    /**
     * No leak: rock with a gas pocket, a find and lava in reach, and gold beside the plane and under the reach. A tier
     * 1 map holds plain rock and open space, the gold is not in it at all, and nothing hidden is in the saved bytes.
     */
    @GameTest
    public void theMapHoldsOnlyWhatTheScannerShowed(GameTestHelper helper) throws IOException {
        BlockPos origin = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos gas = origin.offset(2, -1, 0);
        BlockPos find = origin.offset(2, -4, 0);
        BlockPos lava = origin.offset(-4, -4, 0);
        BlockPos beside = origin.offset(1, -1, 1);
        BlockPos under = origin.offset(0, -9, 0);
        GridBlocks blocks = new GridBlocks()
                .set(gas, HazardBlocks.GAS_POCKET.defaultBlockState())
                .set(find, buriedFind())
                .set(lava, Blocks.LAVA.defaultBlockState())
                .set(beside, Blocks.GOLD_ORE.defaultBlockState())
                .set(under, Blocks.GOLD_ORE.defaultBlockState());
        ExploredProbe map = ExploredProbe.empty(helper.getLevel());
        map.remember(scan(blocks, origin, 1), Set.of(), 0);

        Reading stone = new Reading(Kind.ROCK, Blocks.STONE.defaultBlockState());
        expect(helper, map.at(gas).equals(Optional.of(stone)), "tier 1 cannot tell gas from stone: %s", map.at(gas));
        expect(
                helper,
                map.at(find).equals(Optional.of(new Reading(Kind.ROCK, LayerBlocks.GREEN_SHALE.defaultBlockState()))),
                "tier 1 shows a find as its host rock: %s",
                map.at(find));
        expect(helper, map.at(lava).equals(Optional.of(Reading.OPEN)), "tier 1 shows lava as open: %s", map.at(lava));
        expect(
                helper,
                map.at(beside).isEmpty() && map.at(under).isEmpty(),
                "gold no scan has shown must be unknown: %s and %s",
                map.at(beside),
                map.at(under));

        Path file = Files.createTempDirectory("explored").resolve("map.dat");
        map.write(file);
        String saved = Files.readString(file, StandardCharsets.ISO_8859_1);
        for (BlockState hidden : List.of(
                HazardBlocks.GAS_POCKET.defaultBlockState(),
                buriedFind(),
                Blocks.LAVA.defaultBlockState(),
                Blocks.GOLD_ORE.defaultBlockState())) {
            String id =
                    hidden.typeHolder().unwrapKey().orElseThrow().identifier().toString();
            expect(helper, !saved.contains(id), "the saved map names %s, which the scanner never showed", id);
        }

        map.remember(scan(blocks, origin, 2), Set.of(), 1);
        expectKind(helper, map, find, Kind.FIND_GLINT, "a find at tier 2");
        expectKind(helper, map, lava, Kind.LAVA, "lava at tier 2");
        expect(helper, map.at(gas).equals(Optional.of(stone)), "tier 2 cannot tell gas either: %s", map.at(gas));
        map.remember(scan(blocks, origin, 3), Set.of(), 2);
        expectKind(helper, map, find, Kind.FIND, "a find at tier 3");
        expectKind(helper, map, gas, Kind.GAS, "gas at tier 3");
        helper.succeed();
    }

    /** Ground in a chunk that is not loaded reads as air on a scan: none of it may be remembered as a cave. */
    @GameTest
    public void groundThatIsNotLoadedOrEchoesIsLeftOut(GameTestHelper helper) {
        ExploredProbe map = ExploredProbe.empty(helper.getLevel());
        BlockPos far = helper.absolutePos(BlockPos.ZERO).offset(5_000_000, 0, 0);
        map.remember(scan(new GridBlocks(), far, 1), Set.of(), 0);
        expect(helper, map.sections() == 0, "a scan of an unloaded chunk left %d cubes", map.sections());

        BlockPos origin = helper.absolutePos(new BlockPos(1, 2, 1));
        map.remember(scan(new GridBlocks(), origin, 1), Set.of(origin.below()), 0);
        expect(
                helper,
                map.at(origin.below()).isEmpty() && map.at(origin.below(2)).isPresent(),
                "a Tally's echo must not be remembered, the rock under it must");
        helper.succeed();
    }

    /** A tier 1 scan leaves what a tier 3 scan told apart, until it shows that the block has changed. */
    @GameTest
    public void aLesserScannerCorrectsButDoesNotForget(GameTestHelper helper) {
        BlockPos origin = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos find = origin.offset(2, -4, 0);
        BlockPos gas = origin.offset(3, -1, 0);
        BlockPos lava = origin.offset(-4, -4, 0);
        BlockPos byLava = origin.offset(-6, -7, 0);
        BlockPos ore = origin.offset(-2, -1, 0);
        GridBlocks blocks = new GridBlocks()
                .set(find, buriedFind())
                .set(gas, HazardBlocks.GAS_POCKET.defaultBlockState())
                .set(lava, Blocks.LAVA.defaultBlockState())
                .set(byLava.south(), Blocks.LAVA.defaultBlockState())
                .set(ore, Blocks.GOLD_ORE.defaultBlockState());
        ExploredProbe map = ExploredProbe.empty(helper.getLevel());
        map.remember(scan(blocks, origin, 3), Set.of(), 0);
        map.remember(scan(blocks, origin, 1), Set.of(), 1);
        expectKind(helper, map, find, Kind.FIND, "a find a tier 1 scan passes");
        expectKind(helper, map, gas, Kind.GAS, "gas a tier 1 scan passes");
        expectKind(helper, map, lava, Kind.LAVA, "lava a tier 1 scan passes");
        expectKind(helper, map, byLava, Kind.LAVA_NEAR, "rock beside lava a tier 1 scan passes");

        for (BlockPos dug : List.of(find, gas, ore)) {
            blocks.set(dug, Blocks.AIR.defaultBlockState());
        }
        expectKind(helper, map, ore, Kind.ORE, "ore mined out of sight");
        map.remember(scan(blocks, origin, 1), Set.of(), 2);
        for (BlockPos dug : List.of(find, gas, ore)) {
            expectKind(helper, map, dug, Kind.OPEN, "a block seen to be dug");
        }
        helper.succeed();
    }

    /** Eyes see the surfaces in the open round them: not what is walled in, and the sky is no explored space. */
    @GameTest
    public void eyesSeeSurfacesAndNothingBehindThem(GameTestHelper helper) {
        BlockPos seen = new BlockPos(4, 2, 1);
        BlockPos hidden = new BlockPos(3, 3, 5);
        helper.setBlock(seen, Blocks.GOLD_ORE);
        for (Direction side : Direction.values()) {
            helper.setBlock(hidden.relative(side), Blocks.STONE);
        }
        helper.setBlock(hidden, Blocks.DIAMOND_ORE);
        MockPlayer mock = MockPlayers.join(helper, "Looker");
        ExploredProbe map = ExploredProbe.empty(helper.getLevel());
        map.look(mock.player(), 500);
        expectKind(helper, map, helper.absolutePos(seen), Kind.ORE, "ore in the open");
        expectKind(helper, map, helper.absolutePos(hidden.north()), Kind.ROCK, "the near side of the wall");
        expect(
                helper,
                map.at(helper.absolutePos(hidden)).isEmpty(),
                "walled-in ore must be unknown, it is %s",
                map.at(helper.absolutePos(hidden)));
        BlockPos above = mock.player().blockPosition().above(20);
        expect(helper, map.at(above).isEmpty(), "the sky should be left out, it is %s", map.at(above));
        helper.succeed();
    }

    /** The user's order for what a cut draws (2026-12-23): tunnels on top, then ore and the other marks, then rock. */
    @GameTest
    public void aCutDrawsSpaceOverOreAndOreOverRock(GameTestHelper helper) {
        for (Kind kind : Kind.values()) {
            int order = kind.drawOrder();
            boolean right = kind.isSpace()
                    ? order > Kind.ORE.drawOrder()
                    : (kind == Kind.ROCK || kind == Kind.LAVA_NEAR)
                            ? order < Kind.ORE.drawOrder()
                            : order == Kind.ORE.drawOrder();
            expect(helper, right, "%s is drawn at %d, ore at %d", kind, order, Kind.ORE.drawOrder());
        }
        helper.succeed();
    }

    /** The cubes a client is sent arrive as they left, and a kind of reading no server sends is refused. */
    @GameTest
    public void theWireCarriesCubesAndRefusesAnUnknownKind(GameTestHelper helper) {
        ExploredCubesPayload sent = new ExploredCubesPayload(
                helper.getLevel().dimension(),
                List.of(Reading.OPEN, new Reading(Kind.ORE, Blocks.GOLD_ORE.defaultBlockState())),
                List.of(new ExploredCubesPayload.Cube(42, new byte[] {1, 2, 3})),
                true);
        RegistryFriendlyByteBuf wire =
                new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        ExploredCubesPayload.CODEC.encode(wire, sent);
        ExploredCubesPayload back = ExploredCubesPayload.CODEC.decode(wire);
        expect(
                helper,
                back.level() == sent.level()
                        && back.readings().equals(sent.readings())
                        && back.more()
                        && back.cubes().getFirst().section() == 42
                        && Arrays.equals(back.cubes().getFirst().packed(), new byte[] {1, 2, 3}),
                "the cubes arrived as %s",
                back);

        RegistryFriendlyByteBuf bad =
                new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        ResourceKey.streamCodec(Registries.DIMENSION)
                .encode(bad, helper.getLevel().dimension());
        bad.writeVarInt(1);
        bad.writeVarInt(99);
        bad.writeVarInt(0);
        bad.writeVarInt(0);
        bad.writeBoolean(false);
        try {
            ExploredCubesPayload.CODEC.decode(bad);
        } catch (RuntimeException refused) {
            helper.succeed();
            return;
        }
        throw failure(helper, "a reading of the kind 99 should be refused");
    }

    /** What is packed and saved comes back the same, and a second save adds to the first. */
    @GameTest
    public void aSavedMapReadsBackTheSame(GameTestHelper helper) throws IOException {
        for (int different : new int[] {1, 256, 257, 4096}) {
            short[] cells = new short[4096];
            for (int i = 0; i < cells.length; i++) {
                cells[i] = (short) (i % different);
            }
            expect(
                    helper,
                    Arrays.equals(cells, ExploredProbe.repacked(cells)),
                    "a cube of %d readings changed in packing",
                    different);
        }
        BlockPos origin = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos ore = origin.offset(3, -2, 0);
        BlockPos stood = origin.offset(0, 40, 0);
        ExploredProbe map = ExploredProbe.empty(helper.getLevel());
        map.remember(scan(new GridBlocks().set(ore, Blocks.GOLD_ORE.defaultBlockState()), origin, 1), Set.of(), 0);
        Path file = Files.createTempDirectory("explored").resolve("map.dat");
        map.write(file);
        map.stoodIn(stood, 1);
        map.packAll(10_000);
        map.write(file);
        ExploredProbe back = ExploredProbe.read(helper.getLevel(), file);
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-7, -9, -1), origin.offset(7, 41, 1))) {
            expect(helper, map.at(pos).equals(back.at(pos)), "%s was %s, reads %s", pos, map.at(pos), back.at(pos));
        }
        expectKind(helper, back, ore, Kind.ORE, "the saved ore");
        expectKind(helper, back, stood, Kind.VISITED, "the place stood in after the first save");
        helper.succeed();
    }

    /** A file of a later version is refused, which leaves it alone; the numbers a file holds never move. */
    @GameTest
    public void aLaterVersionIsRefusedAndTheKindsKeepTheirNumbers(GameTestHelper helper) throws IOException {
        Path file = Files.createTempDirectory("explored").resolve("map.dat");
        CompoundTag later = new CompoundTag();
        later.putInt("version", 99);
        NbtIo.write(later, file);
        try {
            ExploredProbe.read(helper.getLevel(), file);
            throw failure(helper, "a map of version 99 should be refused");
        } catch (IOException refused) {
            expect(helper, refused.toString().contains("version 99"), "the refusal names no version: %s", refused);
        }
        Map<Kind, Integer> saved = Map.of(
                Kind.OPEN, 0,
                Kind.ROCK, 1,
                Kind.ORE, 2,
                Kind.LAVA, 3,
                Kind.LAVA_NEAR, 4,
                Kind.GAS, 5,
                Kind.FIND_GLINT, 6,
                Kind.CAVE_GLINT, 7,
                Kind.FIND, 8,
                Kind.VISITED, 9);
        for (Kind kind : Kind.values()) {
            expect(
                    helper,
                    Optional.of(kind.id()).equals(Optional.ofNullable(saved.get(kind))),
                    "%s is saved as %d",
                    kind,
                    kind.id());
        }
        helper.succeed();
    }

    /** A full map stays under its limit: solid rock goes before anything dug, and the longest unseen goes first. */
    @GameTest
    public void aFullMapDropsRockBeforeTunnelsAndTheOldestFirst(GameTestHelper helper) {
        int limit = 40_000;
        ExploredProbe map = ExploredProbe.holding(helper.getLevel(), limit);
        BlockPos first = helper.absolutePos(BlockPos.ZERO);
        int cubes = 150;
        for (int i = 0; i < cubes; i++) {
            map.stoodIn(first.above(16 * (i % 8)).east(16 * (i / 8)), i);
        }
        for (int i = 0; i < cubes; i++) {
            map.sawRock(first.south(16).above(16 * (i % 8)).east(16 * (i / 8)), cubes + i);
        }
        map.packAll(10_000);
        expect(helper, map.packedBytes() <= limit, "%d bytes are held, the limit is %d", map.packedBytes(), limit);
        expect(helper, map.at(first).isPresent(), "a tunnel, though the longest unseen, should outlast rock");
        int last = cubes - 1;
        expect(
                helper,
                map.at(first.south(16)).isEmpty()
                        && map.at(first.south(16).above(16 * (last % 8)).east(16 * (last / 8)))
                                .isPresent(),
                "of the rock the first seen should be gone and the last kept");
        helper.succeed();
    }

    /**
     * In play: a rider's scan and seat are remembered, a crew member's map is their own, a spectator remembers nothing,
     * and the map outlives the pod, a death and a logout.
     */
    @GameTest(maxTicks = 400)
    public void whatARiderSawOutlivesThePodADeathAndALogout(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos ore = new BlockPos(4, 1, 2);
        BlockPos oreAt = helper.absolutePos(ore);
        helper.setBlock(ore, Blocks.GOLD_ORE);
        // A roof: the open air over the ground is not explored space.
        helper.setBlock(new BlockPos(2, 6, 2), Blocks.STONE);
        UUID id = UUID.randomUUID();
        MockPlayer mock = MockPlayers.join(helper, "Explorer", id);
        MockPlayer ghost = MockPlayers.join(helper, "ExplorerGhost");
        ghost.player().setGameMode(GameType.SPECTATOR);
        ServerPlayer player = mock.player();
        player.setGameMode(GameType.SURVIVAL);
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
        pod.setYRot(Direction.EAST.toYRot());
        ScannerPods.fit(server, player, pod, 1);
        expect(helper, player.startRiding(pod), "the player should board");
        helper.startSequence()
                .thenWaitUntil(() -> remembers(helper, id, oreAt, Kind.ORE))
                // The pod settles on its treads first; each tick's place is recorded as the tick ends.
                .thenWaitUntil(() -> remembers(helper, id, pod.blockPosition(), Kind.VISITED))
                .thenExecute(() -> {
                    expect(
                            helper,
                            map(helper, ghost.player().getUUID()).sections() == 0,
                            "a spectator should remember nothing");
                    player.stopRiding();
                    pod.discard();
                    helper.setBlock(ore, Blocks.AIR);
                    player.kill(helper.getLevel());
                    expect(helper, player.isDeadOrDying(), "the player should be dead");
                    server.getPlayerList().respawn(player, false, Entity.RemovalReason.KILLED);
                    remembers(helper, id, oreAt, Kind.ORE);
                    mock.leave();
                    // Back as a spectator, who sees nothing into the map: what it says is what was saved.
                    MockPlayers.join(helper, "Explorer", id).player().setGameMode(GameType.SPECTATOR);
                })
                .thenWaitUntil(() -> remembers(helper, id, oreAt, Kind.ORE))
                .thenSucceed();
    }

    private static ExploredMap map(GameTestHelper helper, UUID id) {
        return ExploredMaps.readable(helper.getLevel().getServer(), id)
                .orElseThrow(() -> failure(helper, "the player's map is not read yet"));
    }

    private static void remembers(GameTestHelper helper, UUID id, BlockPos pos, Kind kind) {
        Optional<Reading> read = map(helper, id).at(helper.getLevel().dimension(), pos);
        if (!read.map(Reading::kind).equals(Optional.of(kind))) {
            throw failure(helper, "%s should be remembered as %s, it is %s", pos, kind, read);
        }
    }
}
