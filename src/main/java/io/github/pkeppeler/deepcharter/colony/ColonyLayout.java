package io.github.pkeppeler.deepcharter.colony;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * The colony's layout, the data file {@code data/deepcharter/colony/layout.json} that tools/colony/build.py writes with
 * the structure pieces it names (ADR 0030): which structure goes where, from the centre of the pad, in the order it is
 * placed, which pieces wait for a work order, where each {@link ColonyAnchor} is, which way each terminal faces, and
 * the roads that leave the pad ({@link ColonyRoad}). Every offset is from the pad's centre, which is at ground level; X
 * is east and Z is south. It is read each time the colony is built or a piece is placed, so a data pack replaces it.
 */
public record ColonyLayout(
        List<Piece> pieces,
        List<Piece> later,
        Map<ColonyAnchor, BlockPos> anchors,
        Map<ColonyAnchor, Direction> facings,
        List<ColonyRoad> roads,
        Optional<Power> power,
        Optional<HaulRoadPlan> haulRoad,
        Optional<CrashSitePlan> crashSite,
        Optional<DigYard> digYard) {
    public static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "colony/layout.json");
    /** The Host's hands, which the first work order places ({@link FounderStatue}). */
    public static final Identifier HOST_HANDS =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "colony/host_hands");

    /**
     * One structure piece. {@code blocks} and {@code displays} are what its file holds, which the tests check.
     *
     * @param offset where the piece's lowest corner goes, from the pad's centre
     */
    public record Piece(Identifier structure, BlockPos offset, int blocks, int displays) {
        static final Codec<Piece> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Identifier.CODEC.fieldOf("structure").forGetter(Piece::structure),
                        BlockPos.CODEC.fieldOf("offset").forGetter(Piece::offset),
                        Codec.INT.fieldOf("blocks").forGetter(Piece::blocks),
                        Codec.INT.fieldOf("displays").forGetter(Piece::displays))
                .apply(instance, Piece::new));

        /**
         * Places the piece, its blocks and its displays, with {@code centre} as the pad's centre.
         *
         * @throws IllegalStateException when the structure file does not load
         */
        void place(ServerLevel level, BlockPos centre) {
            place(level, centre, Mirror.NONE);
        }

        /** Places the piece as a mirror shows it, turned over about {@code centre}. */
        void place(ServerLevel level, BlockPos centre, Mirror mirror) {
            StructureTemplate template = level.getServer()
                    .getStructureTemplateManager()
                    .get(structure)
                    .orElseThrow(
                            () -> new IllegalStateException("the colony's structure " + structure + " does not load"));
            BlockPos at = centre.offset(StructureTemplate.transform(offset, mirror, Rotation.NONE, BlockPos.ZERO));
            template.placeInWorld(
                    level,
                    at,
                    at,
                    new StructurePlaceSettings().setMirror(mirror),
                    level.getRandom(),
                    Block.UPDATE_CLIENTS);
        }
    }

    /**
     * One block the town's power switches ({@link TownLights}). One that names a building ({@link Building#id}) is
     * that building's, and stays out until it is awake.
     */
    public record Light(BlockPos at, Identifier block, Optional<String> building) {
        private static final Codec<Light> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        BlockPos.CODEC.fieldOf("at").forGetter(Light::at),
                        Identifier.CODEC.fieldOf("block").forGetter(Light::block),
                        Codec.STRING.optionalFieldOf("building").forGetter(Light::building))
                .apply(instance, Light::new));
    }

    /**
     * Where a {@link Building}'s parts stand.
     *
     * @param breaker  where its breaker stands, outside its door
     * @param facing   the way the door and the breaker face, out of the building
     * @param door     the cells of its doorway, which the shutter fills while it is shut
     * @param terminal where the lower half of its own terminal stands inside, when it has one
     * @param houseBefore whether the house stood before it had a breaker: a colony without the building keeps its lamps
     */
    public record Site(
            BlockPos breaker, Direction facing, List<BlockPos> door, Optional<BlockPos> terminal, boolean houseBefore) {
        private static final Codec<Site> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        BlockPos.CODEC.fieldOf("breaker").forGetter(Site::breaker),
                        Direction.CODEC.fieldOf("facing").forGetter(Site::facing),
                        BlockPos.CODEC.listOf().fieldOf("door").forGetter(Site::door),
                        BlockPos.CODEC.optionalFieldOf("terminal").forGetter(Site::terminal),
                        Codec.BOOL.optionalFieldOf("house_before", false).forGetter(Site::houseBefore))
                .apply(instance, Site::new));

        public Site {
            door = List.copyOf(door);
        }
    }

    /**
     * What the town's power runs: where the breaker and the fuse box stand, and the blocks it switches.
     *
     * @param glowLevel the light of the dim glow that stands in a dark room
     * @param buildings the sites of the buildings with breakers of their own, by {@link Building#id}
     * @param retired   lamps a colony built earlier has and a new one does not, which the power still switches there
     */
    public record Power(
            BlockPos breaker,
            BlockPos fuseRack,
            int glowLevel,
            List<Light> lights,
            Map<String, Site> buildings,
            List<Light> retired) {
        private static final Codec<Power> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        BlockPos.CODEC.fieldOf("breaker").forGetter(Power::breaker),
                        BlockPos.CODEC.fieldOf("fuse_rack").forGetter(Power::fuseRack),
                        Codec.INT.fieldOf("glow_level").forGetter(Power::glowLevel),
                        Light.CODEC.listOf().fieldOf("lights").forGetter(Power::lights),
                        // Optional, so a data pack's layout from before #2205 still reads: no building has a breaker.
                        Codec.unboundedMap(Codec.STRING, Site.CODEC)
                                .optionalFieldOf("buildings", Map.of())
                                .forGetter(Power::buildings),
                        Light.CODEC
                                .listOf()
                                .optionalFieldOf("retired_lights", List.of())
                                .forGetter(Power::retired))
                .apply(instance, Power::new));

        public Power {
            lights = List.copyOf(lights);
            buildings = Map.copyOf(buildings);
            retired = List.copyOf(retired);
        }
    }

    /** The patch of bare ground a crew digs its first shaft in: two corners, as offsets from the pad's centre. */
    public record DigYard(List<Integer> from, List<Integer> to) {
        private static final Codec<DigYard> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Codec.INT.listOf(2, 2).fieldOf("from").forGetter(DigYard::from),
                        Codec.INT.listOf(2, 2).fieldOf("to").forGetter(DigYard::to))
                .apply(instance, DigYard::new));

        public DigYard {
            from = List.copyOf(from);
            to = List.copyOf(to);
        }

        /** The middle of the yard, when the pad's centre is at {@code centre}. */
        public BlockPos middle(BlockPos centre) {
            return centre.offset((from.get(0) + to.get(0)) / 2, 0, (from.get(1) + to.get(1)) / 2);
        }
    }

    /**
     * The layout file's codec. Its decode throws {@link IllegalArgumentException} for a layout that lacks an anchor or
     * faces a terminal up or down.
     */
    public static final Codec<ColonyLayout> CODEC = RecordCodecBuilder.<ColonyLayout>create(instance -> instance.group(
                    Piece.CODEC.listOf().fieldOf("pieces").forGetter(ColonyLayout::pieces),
                    Piece.CODEC.listOf().fieldOf("later").forGetter(ColonyLayout::later),
                    Codec.unboundedMap(ColonyAnchor.CODEC, BlockPos.CODEC)
                            .fieldOf("anchors")
                            .forGetter(ColonyLayout::anchors),
                    // Optional, so a data pack's layout from before #1435 still reads: its terminals face south.
                    Codec.unboundedMap(ColonyAnchor.CODEC, Direction.CODEC)
                            .optionalFieldOf("facings", Map.of())
                            .forGetter(ColonyLayout::facings),
                    // Optional, so a data pack's layout from before #1908 still reads: no road leaves its pad.
                    ColonyRoad.CODEC
                            .listOf()
                            .optionalFieldOf("roads", List.of())
                            .forGetter(ColonyLayout::roads),
                    // Optional, so a data pack's layout from before #2198 still reads: its colony has no breaker.
                    Power.CODEC.optionalFieldOf("power").forGetter(ColonyLayout::power),
                    // Optional, so a data pack's layout from before #2200 still reads: its world gets no Haul Road.
                    HaulRoadPlan.CODEC.optionalFieldOf("haul_road").forGetter(ColonyLayout::haulRoad),
                    // Optional, so a data pack's layout from before #471 still reads: no lander fell in its world.
                    CrashSitePlan.CODEC.optionalFieldOf("lander").forGetter(ColonyLayout::crashSite),
                    DigYard.CODEC.optionalFieldOf("dig_yard").forGetter(ColonyLayout::digYard))
            .apply(instance, ColonyLayout::new));

    public ColonyLayout {
        EnumMap<ColonyAnchor, BlockPos> sorted = new EnumMap<>(ColonyAnchor.class);
        sorted.putAll(anchors);
        if (!sorted.keySet().containsAll(List.of(ColonyAnchor.values()))) {
            throw new IllegalArgumentException(
                    "the colony's layout names the anchors " + sorted.keySet() + ", not every anchor");
        }
        facings.forEach((anchor, facing) -> {
            if (!facing.getAxis().isHorizontal()) {
                throw new IllegalArgumentException(
                        "the colony's layout faces " + anchor.getSerializedName() + " " + facing + ", not a side");
            }
        });
        pieces = List.copyOf(pieces);
        later = List.copyOf(later);
        anchors = Map.copyOf(sorted);
        facings = Map.copyOf(facings);
        roads = List.copyOf(roads);
    }

    /**
     * Which way the terminal at {@code anchor} faces: the layout's, or south, toward the square, when it names none.
     */
    public Direction facing(ColonyAnchor anchor) {
        return facings.getOrDefault(anchor, Direction.SOUTH);
    }

    /**
     * Reads the layout from the server's data.
     *
     * @throws IllegalStateException when the file is missing or does not parse: the colony cannot be built without it
     */
    public static ColonyLayout read(MinecraftServer server) {
        try (Reader reader = server.getResourceManager().getResourceOrThrow(ID).openAsReader()) {
            return decode(JsonParser.parseReader(reader));
        } catch (IOException e) {
            throw new UncheckedIOException("the colony's layout " + ID + " cannot be read", e);
        }
    }

    private static ColonyLayout decode(JsonElement json) {
        return CODEC.parse(JsonOps.INSTANCE, json)
                .getOrThrow(message -> new IllegalStateException("the colony's layout " + ID + ": " + message));
    }

    /** Every anchor's position when the pad's centre is at {@code centre}. */
    Map<ColonyAnchor, BlockPos> anchorsAt(BlockPos centre) {
        EnumMap<ColonyAnchor, BlockPos> at = new EnumMap<>(ColonyAnchor.class);
        anchors.forEach((anchor, offset) -> at.put(anchor, centre.offset(offset)));
        return at;
    }

    /** The piece that waits for a work order, by its structure, or throws when the layout holds no such piece. */
    Piece later(Identifier structure) {
        return later.stream()
                .filter(piece -> piece.structure().equals(structure))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("the colony's layout holds no later piece " + structure));
    }
}
