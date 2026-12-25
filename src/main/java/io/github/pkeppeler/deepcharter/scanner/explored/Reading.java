package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreBlock;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice.Cell;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import java.util.Arrays;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What a player remembers of one block (#2264): what their scanner showed there, never more. {@code state} is the block
 * as it was drawn, so whatever the scanner's tier hides is not in it: a gas pocket the tier cannot tell is the stone it
 * looks like, a find it cannot tell is its host rock, and lava it reads as open space is air.
 */
public record Reading(Kind kind, BlockState state) {
    private static final ScannerTuning TUNING = ScannerTuning.DEFAULT;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    /** Open space a scan or the player's eyes have shown. */
    public static final Reading OPEN = new Reading(Kind.OPEN, AIR);

    /** Open space the player or their pod has been in, or dug: their own tunnels, and their way through a cave. */
    public static final Reading VISITED = new Reading(Kind.VISITED, AIR);

    static final Reading LAVA = new Reading(Kind.LAVA, AIR);

    /** On the wire, by the game's own numbers for block states: both sides run the same blocks. */
    static final StreamCodec<ByteBuf, Reading> STREAM = StreamCodec.composite(
            ByteBufCodecs.VAR_INT.map(
                    id -> Kind.byId(id).orElseThrow(() -> new DecoderException("no reading has the kind " + id)),
                    Kind::id),
            Reading::kind,
            ByteBufCodecs.idMapper(Block.BLOCK_STATE_REGISTRY),
            Reading::state,
            Reading::new);

    /** What a player sees at a block with their own eyes: gas looks like stone, and a find like what it is. */
    static Reading byEye(BlockState state) {
        if (state.getFluidState().is(FluidTags.LAVA)) {
            return LAVA;
        }
        if (isOpen(state)) {
            return OPEN;
        }
        if (state.is(ScanSlice.ORES)) {
            return new Reading(Kind.ORE, state);
        }
        return state.is(ScanSlice.GLINTS) ? new Reading(Kind.FIND, state) : rock(state);
    }

    /**
     * What a scanner that reads all round the pod shows of a block, being one that tells everything apart. Lava is
     * shown where it is, so nothing is marked as beside it.
     */
    static Reading allRound(BlockState state) {
        if (state.is(HazardBlocks.GAS_POCKET)) {
            return new Reading(Kind.GAS, AIR);
        }
        return state.is(ScanSlice.GLINTS) ? new Reading(Kind.FIND, state) : byEye(state);
    }

    /**
     * What a player makes out of a block at arm's length in the dark: space or plain rock, as they could not see an ore
     * or a find there.
     */
    static Reading inTheDark(BlockState state) {
        Reading seen = byEye(state);
        return switch (seen.kind()) {
            case ORE, FIND ->
                rock(
                        state.getBlock() instanceof OreBlock
                                ? OreBlock.hostRock(state)
                                : Blocks.STONE.defaultBlockState());
            case OPEN, ROCK, LAVA, LAVA_NEAR, GAS, FIND_GLINT, CAVE_GLINT, VISITED -> seen;
        };
    }

    /**
     * How much this says of a block against what another player's memory says of it: the most is believed, so it does
     * not matter whose is asked first. A sharper scanner's word stands over a duller one's, and space somebody has made
     * or found over the ground that was there. Lava stands over all, as it is what must not be missed.
     */
    private int weight() {
        return switch (kind) {
            case ROCK -> 0;
            case LAVA_NEAR -> state.isAir() ? 7 : 1;
            case FIND_GLINT -> 2;
            case GAS -> 3;
            case ORE -> 4;
            // One in rock leaves space when it is dug out; one in a cave is what a duller scanner reads as space.
            case FIND -> state.getBlock() instanceof OreBlock ? 5 : 9;
            case OPEN -> 6;
            case CAVE_GLINT -> 8;
            case VISITED -> 10;
            case LAVA -> 11;
        };
    }

    /** What two players' memories of one block say together. */
    Reading with(Reading other) {
        return other.weight() > weight() ? other : this;
    }

    /**
     * Whether this, a crewmate's memory, is shown over the player's own memory {@code own} of the block. That the mate
     * has been in space the player knows is not: it stays the player's.
     */
    public boolean addsTo(Reading own) {
        return weight() > own.weight() && !(kind == Kind.VISITED && own.kind == Kind.OPEN);
    }

    /** Whether a body cannot pass here. */
    private boolean isSolid() {
        return switch (kind) {
            case ROCK, ORE, GAS, FIND_GLINT, CAVE_GLINT, FIND -> true;
            case LAVA_NEAR -> !state.isAir();
            case OPEN, VISITED, LAVA -> false;
        };
    }

    /** What to remember of a block remembered as this, now that it was felt as {@code felt}, {@link #inTheDark}. */
    Reading afterDark(Reading felt) {
        return isSolid() == felt.isSolid() ? this : felt;
    }

    public static final int ROCK_ORDER = 1;
    public static final int MARK_ORDER = 2;
    public static final int SPACE_ORDER = 3;

    /** What a block read as. The ids are saved: never change or reuse one. */
    public enum Kind {
        OPEN(0),
        ROCK(1),
        ORE(2),
        LAVA(3),
        LAVA_NEAR(4),
        GAS(5),
        FIND_GLINT(6),
        CAVE_GLINT(7),
        FIND(8),
        VISITED(9);

        /**
         * Which of the blocks in line with each other a cut draws: the highest. Open space comes over ore and
         * everything else the scanner marks, and those over rock (the user's "tunnels on top", 2026-12-23).
         */
        public int drawOrder() {
            return switch (this) {
                case OPEN, VISITED -> SPACE_ORDER;
                case ORE, LAVA, GAS, FIND_GLINT, CAVE_GLINT, FIND -> MARK_ORDER;
                case ROCK, LAVA_NEAR -> ROCK_ORDER;
            };
        }

        /** Whether this is open space. */
        public boolean isSpace() {
            return this == OPEN || this == VISITED;
        }

        private final int id;

        Kind(int id) {
            this.id = id;
        }

        public int id() {
            return id;
        }

        static Optional<Kind> byId(int id) {
            return Arrays.stream(values()).filter(kind -> kind.id == id).findFirst();
        }
    }

    /** What the slice shows at ({@code ahead}, {@code up}). */
    static Reading of(ScanSlice slice, int ahead, int up) {
        BlockState state = slice.state(ahead, up);
        return switch (slice.cell(ahead, up)) {
            case Cell.Air _ -> OPEN;
            case Cell.Rock _ -> rock(state);
            case Cell.Ore _ -> new Reading(Kind.ORE, state);
            case Cell.Lava _ -> LAVA;
            case Cell.LavaNear _ -> new Reading(Kind.LAVA_NEAR, isOpen(state) ? AIR : drawnAs(state));
            case Cell.Gas _ -> new Reading(Kind.GAS, AIR);
            case Cell.FindGlint glint -> new Reading(glint.cave() ? Kind.CAVE_GLINT : Kind.FIND_GLINT, state);
            case Cell.Find _ -> new Reading(Kind.FIND, state);
        };
    }

    /**
     * What to remember of a block remembered as this, now that a scanner of {@code tier} shows {@code seen} there. A
     * lesser scanner that shows what it would show if nothing had changed has not contradicted the memory, so the
     * memory stays; anything else replaces it. It is worked out from the two readings alone, never from the block, so
     * it tells nothing the scanner does not.
     */
    Reading after(Reading seen, int tier, boolean findPerk) {
        return seenBy(tier, findPerk).equals(seen) ? this : seen;
    }

    /** What a scanner of {@code tier} would show of a block that is still what this says. */
    private Reading seenBy(int tier, boolean findPerk) {
        boolean glints = TUNING.glintsAtFinds(tier) || findPerk;
        return switch (kind) {
            case OPEN, ROCK, ORE -> this;
            case VISITED -> OPEN;
            case LAVA -> TUNING.showsLava(tier) ? this : OPEN;
            case LAVA_NEAR -> TUNING.showsLava(tier) ? this : state.isAir() ? OPEN : rock(state);
            case GAS -> TUNING.showsGas(tier) ? this : rock(Blocks.STONE.defaultBlockState());
            case FIND_GLINT -> glints ? this : rock(state);
            case CAVE_GLINT -> glints ? this : OPEN;
            case FIND -> {
                if (TUNING.namesFinds(tier)) {
                    yield this;
                }
                if (state.getBlock() instanceof OreBlock) {
                    BlockState host = OreBlock.hostRock(state);
                    yield glints ? new Reading(Kind.FIND_GLINT, host) : rock(host);
                }
                yield glints ? new Reading(Kind.CAVE_GLINT, AIR) : OPEN;
            }
        };
    }

    private static Reading rock(BlockState state) {
        return new Reading(Kind.ROCK, drawnAs(state));
    }

    private static BlockState drawnAs(BlockState state) {
        return BlockReadouts.SHARED.shown(state);
    }

    /** The scanner's own rule for open space: no collision shape, or a fluid. */
    static boolean isOpen(BlockState state) {
        return state.getBlock() instanceof LiquidBlock
                || state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)
                        .isEmpty();
    }
}
