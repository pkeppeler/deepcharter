package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.HandbookTuning;
import io.github.pkeppeler.deepcharter.handbook.KnownRecipes;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.registry.FlammableBlockRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.FilteredText;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #2270: stalk planks make every building piece vanilla makes from one named wood. The list is
 * derived from what oak has, block and item, so a wooden piece a new Minecraft adds fails here until stalk has it or
 * {@link #LEFT_OUT} says why not; each piece is then held to oak's own class, tags and burn time.
 */
public class StalkPiecesTest {
    private static final String TREE = "a stalk is no tree: fungal_stalk is its log, and it has no leaves or sapling";
    private static final String STRIPPED = "a stalk has no bark to strip, and vanilla makes this from stripped logs";
    private static final String NO_WATER = "the surface has no water to float it on";

    /** What oak has and stalk has not, by its path with "oak" read as "stalk", and why. */
    private static final Map<String, String> LEFT_OUT = Map.ofEntries(
            Map.entry("stalk_log", TREE),
            Map.entry("stalk_wood", TREE),
            Map.entry("stalk_leaves", TREE),
            Map.entry("stalk_sapling", TREE),
            Map.entry("potted_stalk_sapling", TREE),
            Map.entry("stripped_stalk_log", STRIPPED),
            Map.entry("stripped_stalk_wood", STRIPPED),
            Map.entry("stalk_hanging_sign", STRIPPED),
            Map.entry("stalk_wall_hanging_sign", STRIPPED),
            Map.entry("stalk_shelf", STRIPPED),
            Map.entry("petrified_stalk_slab", "a leftover of old worlds that vanilla itself has no recipe for"),
            Map.entry("stalk_boat", NO_WATER),
            Map.entry("stalk_chest_boat", NO_WATER));

    private static final BlockPos FLOOR = new BlockPos(3, 1, 3);

    private static Identifier ours(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }

    private static Item item(String path) {
        return BuiltInRegistries.ITEM.getValue(ours(path));
    }

    private static Block block(String path) {
        return BuiltInRegistries.BLOCK.getValue(ours(path));
    }

    /** Vanilla's oak entries of a registry, by the path their stalk piece has. */
    private static <T> Map<String, T> oak(Registry<T> registry) {
        Map<String, T> found = new TreeMap<>();
        for (Identifier id : registry.keySet()) {
            String path = id.getPath();
            if (id.getNamespace().equals(Identifier.DEFAULT_NAMESPACE)
                    && List.of(path.split("_")).contains("oak")
                    && !path.contains("dark_oak")
                    && !path.contains("pale_oak")) {
                found.put(path.replace("oak", "stalk"), registry.getValue(id));
            }
        }
        return found;
    }

    /** The oak entries stalk has a piece for. */
    private static <T> Map<String, T> made(Registry<T> registry) {
        Map<String, T> made = oak(registry);
        made.keySet().removeIf(path -> !registry.containsKey(ours(path)));
        return made;
    }

    @GameTest
    public void stalkHasEveryPieceOakHasOrSaysWhyNot(GameTestHelper helper) {
        Set<String> oak = new TreeSet<>(oak(BuiltInRegistries.BLOCK).keySet());
        oak.addAll(oak(BuiltInRegistries.ITEM).keySet());
        Set<String> made = new TreeSet<>(made(BuiltInRegistries.BLOCK).keySet());
        made.addAll(made(BuiltInRegistries.ITEM).keySet());
        Set<String> missing = new TreeSet<>(oak);
        missing.removeAll(made);
        missing.removeAll(LEFT_OUT.keySet());
        expect(
                helper,
                missing.isEmpty(),
                "oak has these and stalk has not: %s. Add each to StalkPieces, or to LEFT_OUT with why",
                missing);
        Set<String> stale = new TreeSet<>(LEFT_OUT.keySet());
        stale.removeIf(path -> oak.contains(path) && !made.contains(path));
        expect(helper, stale.isEmpty(), "LEFT_OUT names what stalk has, or what oak has not: %s", stale);
        expect(helper, made.contains("stalk_sign") && made.contains("stalk_door"), "the walk finds pieces: %s", made);
        helper.succeed();
    }

    @GameTest
    public void eachPieceIsOaksClassInOaksTagsAndBurnsAsLong(GameTestHelper helper) {
        List<String> wrong = new ArrayList<>();
        made(BuiltInRegistries.BLOCK).forEach((path, oak) -> {
            Block stalk = block(path);
            if (stalk.getClass() != oak.getClass()) {
                wrong.add(path + " is a " + stalk.getClass().getSimpleName());
            }
            missingTags(BuiltInRegistries.BLOCK, oak, stalk).forEach(tag -> wrong.add(path + " block not in #" + tag));
        });
        made(BuiltInRegistries.ITEM).forEach((path, oak) -> {
            Item stalk = item(path);
            missingTags(BuiltInRegistries.ITEM, oak, stalk).forEach(tag -> wrong.add(path + " item not in #" + tag));
            Object burns = new ItemStack(oak).get(DataComponents.COOKING_FUEL);
            if (burns == null || !burns.equals(new ItemStack(stalk).get(DataComponents.COOKING_FUEL))) {
                wrong.add(path + " does not burn as oak's does");
            }
            if (oak.getDefaultMaxStackSize() != stalk.getDefaultMaxStackSize()) {
                wrong.add(path + " stacks to " + stalk.getDefaultMaxStackSize());
            }
        });
        expect(helper, wrong.isEmpty(), "pieces that differ from oak's: %s", wrong);
        helper.succeed();
    }

    /**
     * Fire, a map and a note block read our wood as they read oak's (#2630): the planks and salvage timber as oak
     * planks, each piece as oak's. Lava alone does not light salvage timber, which the layers' timbering stands over.
     */
    @GameTest
    public void ourPlanksAndPiecesBurnShowAndSoundAsOaks(GameTestHelper helper) {
        Map<Block, Block> pairs = new LinkedHashMap<>();
        made(BuiltInRegistries.BLOCK).forEach((path, oak) -> pairs.put(block(path), oak));
        pairs.put(SurfaceBlocks.SALVAGE_TIMBER, Blocks.OAK_PLANKS);
        List<String> wrong = new ArrayList<>();
        pairs.forEach((ours, oak) -> {
            BlockState mine = ours.defaultBlockState();
            BlockState theirs = oak.defaultBlockState();
            String name = BuiltInRegistries.BLOCK.getKey(ours).getPath();
            if (mine.getMapColor(helper.getLevel(), BlockPos.ZERO)
                    != theirs.getMapColor(helper.getLevel(), BlockPos.ZERO)) {
                wrong.add(name + " is another colour on a map");
            }
            if (mine.instrument() != theirs.instrument()) {
                wrong.add(name + " sounds as " + mine.instrument() + " on a note block");
            }
            boolean lights = ours != SurfaceBlocks.SALVAGE_TIMBER && theirs.ignitedByLava();
            if (mine.ignitedByLava() != lights) {
                wrong.add(name + " lights from lava: " + mine.ignitedByLava());
            }
            FlammableBlockRegistry fire = FlammableBlockRegistry.getDefaultInstance();
            if (!Objects.equals(fire.get(ours), fire.get(oak))) {
                wrong.add(name + " catches and burns away unlike oak's");
            }
        });
        expect(helper, wrong.isEmpty(), "wood of ours that is not as oak: %s", wrong);
        helper.succeed();
    }

    private static <T> Set<Identifier> missingTags(Registry<T> registry, T oak, T stalk) {
        Set<Identifier> missing = tags(registry, oak);
        missing.removeAll(tags(registry, stalk));
        return missing;
    }

    /** The game's own tags and the ones mods share. This mod's own say what the world yields, not what a piece is. */
    private static <T> Set<Identifier> tags(Registry<T> registry, T value) {
        return registry.wrapAsHolder(value)
                .tags()
                .map(TagKey::location)
                .filter(tag -> !tag.getNamespace().equals(DeepCharter.MOD_ID))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /** Every building piece made of stalk planks, by its path: what oak has and stalk has, the planks aside. */
    static Set<String> pieces() {
        Set<String> pieces = new TreeSet<>(made(BuiltInRegistries.BLOCK).keySet());
        pieces.remove("stalk_planks");
        return pieces;
    }

    /** One recipe's grid: P is a stalk plank, S a stick, a dot a hole. */
    private record Grid(String makes, int count, List<String> rows) {}

    private static final List<Grid> GRIDS = List.of(
            new Grid("stalk_sign", 3, List.of("PPP", "PPP", ".S.")),
            new Grid("stalk_door", 3, List.of("PP", "PP", "PP")),
            new Grid("stalk_trapdoor", 2, List.of("PPP", "PPP")),
            new Grid("stalk_fence", 3, List.of("PSP", "PSP")),
            new Grid("stalk_fence_gate", 1, List.of("SPS", "SPS")),
            new Grid("stalk_stairs", 4, List.of("P..", "PP.", "PPP")),
            new Grid("stalk_slab", 6, List.of("PPP")),
            new Grid("stalk_button", 1, List.of("P")),
            new Grid("stalk_pressure_plate", 1, List.of("PP")));

    @GameTest
    public void stalkPlanksCraftEveryPieceAndOakPlanksStillCraftOaks(GameTestHelper helper) {
        Set<String> crafted = new TreeSet<>();
        for (Grid grid : GRIDS) {
            ItemStack stalk = craft(helper, grid, item("stalk_planks"));
            expect(
                    helper,
                    stalk.is(item(grid.makes())) && stalk.getCount() == grid.count(),
                    "stalk planks should make %s %s, made %s",
                    grid.count(),
                    grid.makes(),
                    stalk);
            crafted.add(grid.makes());
            Item oak = BuiltInRegistries.ITEM.getValue(
                    Identifier.withDefaultNamespace(grid.makes().replace("stalk", "oak")));
            ItemStack made = craft(helper, grid, Items.OAK_PLANKS);
            expect(helper, made.is(oak), "oak planks should still make %s, made %s", oak, made);
        }
        Set<String> pieces = new TreeSet<>(made(BuiltInRegistries.ITEM).keySet());
        pieces.remove("stalk_planks");
        expect(helper, crafted.equals(pieces), "a grid for each piece: %s, pieces %s", crafted, pieces);
        helper.succeed();
    }

    private static ItemStack craft(GameTestHelper helper, Grid grid, Item planks) {
        List<ItemStack> cells = String.join("", grid.rows())
                .chars()
                .mapToObj(cell -> switch (cell) {
                    case 'P' -> new ItemStack(planks);
                    case 'S' -> new ItemStack(Items.STICK);
                    default -> ItemStack.EMPTY;
                })
                .toList();
        CraftingInput input =
                CraftingInput.of(grid.rows().getFirst().length(), grid.rows().size(), cells);
        ServerLevel level = helper.getLevel();
        return level.recipeAccess()
                .getRecipeFor(RecipeType.CRAFTING, input, level)
                .map(holder -> holder.value().assemble(input))
                .orElse(ItemStack.EMPTY);
    }

    /** The catalogue lists what a player knows, and holding stalk planks teaches every piece's recipe (ADR 0070). */
    @GameTest(maxTicks = 100)
    public void holdingStalkPlanksTeachesEveryPiecesRecipe(GameTestHelper helper) {
        MockPlayer mock = MockPlayers.join(helper, "stalk-planks");
        ServerPlayer player = mock.player();
        player.getInventory().clearContent();
        player.getInventory().setItem(0, new ItemStack(item("stalk_planks")));
        helper.runAfterDelay(HandbookTuning.DEFAULT.progressPollTicks() + 2, () -> {
            Set<Identifier> known = KnownRecipes.knownFor(helper.getLevel().getServer(), player.getUUID());
            List<String> unknown = GRIDS.stream()
                    .map(Grid::makes)
                    .filter(path -> !known.contains(ours(path)))
                    .toList();
            expect(helper, unknown.isEmpty(), "a player holding stalk planks does not know %s", unknown);
            mock.leave();
            helper.succeed();
        });
    }

    /** A sign goes up by hand on the ground and on a wall, takes writing, and drops itself. */
    @GameTest
    public void aStalkSignIsPlacedWrittenOnAndBrokenForItself(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        helper.setBlock(FLOOR, Blocks.STONE);
        BlockPos floor = helper.absolutePos(FLOOR);
        MockPlayer mock = MockPlayers.join(helper, "stalk-sign");
        ServerPlayer player = mock.player();
        player.setGameMode(GameType.SURVIVAL);
        signRoundTrip(helper, level, player, floor, Direction.UP, "stalk_sign");
        signRoundTrip(helper, level, player, floor, Direction.SOUTH, "stalk_wall_sign");
        mock.leave();
        helper.succeed();
    }

    private static void signRoundTrip(
            GameTestHelper helper, ServerLevel level, ServerPlayer player, BlockPos on, Direction face, String block) {
        ItemStack held = new ItemStack(item("stalk_sign"));
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        Vec3 clicked = Vec3.atCenterOf(on).relative(face, 0.5);
        player.gameMode.useItemOn(
                player, level, held, InteractionHand.MAIN_HAND, new BlockHitResult(clicked, face, on, false));
        BlockPos at = on.relative(face);
        BlockState placed = level.getBlockState(at);
        expect(helper, placed.is(block(block)), "a click on %s places %s, placed %s", face, block, placed);
        expect(helper, held.isEmpty(), "placing takes the sign out of the hand");
        if (!(level.getBlockEntity(at) instanceof SignBlockEntity sign)) {
            throw helper.assertionException("%s has no sign block entity", block);
        }
        expect(
                helper,
                player.getUUID().equals(sign.getPlayerWhoMayEdit()),
                "placing opens the sign for the player to write on");
        sign.updateSignText(
                player,
                SignTextSlot.FRONT,
                List.of(
                        FilteredText.passThrough("Mind"),
                        FilteredText.passThrough("the"),
                        FilteredText.passThrough("shaft"),
                        FilteredText.passThrough("")));
        List<String> read = sign.getText(SignTextSlot.FRONT).getMessages(false).stream()
                .map(Component::getString)
                .toList();
        expect(helper, read.equals(List.of("Mind", "the", "shaft", "")), "the sign keeps its text, reads %s", read);
        expectDrops(helper, level, at, placed, 1, "stalk_sign");
        level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    /** The two whose drop turns on their state: a double slab is two slabs, and a door is one door, not one a half. */
    @GameTest
    public void aDoubleSlabDropsTwoAndADoorOnlyOne(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(FLOOR);
        BlockState slab = block("stalk_slab").defaultBlockState();
        expectDrops(helper, level, at, slab.setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE), 2, "stalk_slab");
        BlockState door = block("stalk_door").defaultBlockState();
        expectDrops(helper, level, at, door, 1, "stalk_door");
        BlockState upper = door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER);
        expect(helper, Block.getDrops(upper, level, at, null).isEmpty(), "a door's upper half drops nothing");
        helper.succeed();
    }

    private static void expectDrops(
            GameTestHelper helper, ServerLevel level, BlockPos at, BlockState state, int count, String path) {
        List<ItemStack> drops = Block.getDrops(state, level, at, level.getBlockEntity(at));
        expect(
                helper,
                drops.size() == 1
                        && drops.getFirst().is(item(path))
                        && drops.getFirst().getCount() == count,
                "%s should drop %s %s, dropped %s",
                state,
                count,
                path,
                drops);
    }
}
