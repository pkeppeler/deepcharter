package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.HandbookTuning;
import io.github.pkeppeler.deepcharter.handbook.KnownRecipes;
import io.github.pkeppeler.deepcharter.handbook.ObtainableItems;
import io.github.pkeppeler.deepcharter.handbook.RecipeUnlocksPayload;
import io.github.pkeppeler.deepcharter.layer.CaveIns;
import io.github.pkeppeler.deepcharter.layer.Overgrowth;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Server GameTests for #2443: the mine's timbering is the Company's own wood, and to everything that reads a block it
 * is what the oak was, but that it does not catch fire. What a crew of an older world built or holds of oak still
 * crafts.
 */
public class MineTimberTest {
    /** Each wood of the mine and the vanilla block that stood in its place. */
    private static final Map<Block, Block> WAS = Map.of(
            SurfaceBlocks.SALVAGE_TIMBER, Blocks.OAK_PLANKS,
            SurfaceBlocks.TIMBER_BEAM, Blocks.OAK_LOG,
            SurfaceBlocks.TIMBER_POST, Blocks.OAK_FENCE);

    /** Words in the tags that a cut timber is rightly not in: a tree's trunk, a poplar's rustle and a goat's horn. */
    private static final List<String> TREE_ONLY = List.of("oak", "natural", "poplar", "goat_horn");

    private static final BlockPos FEET = new BlockPos(3, 1, 3);

    /**
     * The same collision, faces to hang or stand a thing on, sound, note, colour on a map, furnace time, and block and
     * item tags (the game's own and those mods share). One difference stays: lava and fire set oak alight and none of
     * ours, as no wood of the mod burns where it stands.
     */
    @GameTest
    public void eachIsHeldToTheOakThatStoodThere(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(FEET);
        List<String> wrong = new ArrayList<>();
        WAS.forEach((ours, oak) -> {
            String name = BuiltInRegistries.BLOCK.getKey(ours).getPath();
            BlockState mine = ours.defaultBlockState();
            BlockState was = oak.defaultBlockState();
            for (Direction face : Direction.values()) {
                if (mine.isFaceSturdy(level, at, face) != was.isFaceSturdy(level, at, face)) {
                    wrong.add(name + " holds another thing on its " + face + " face");
                }
            }
            if (!mine.getCollisionShape(level, at)
                    .bounds()
                    .equals(was.getCollisionShape(level, at).bounds())) {
                wrong.add(name + " is another size to walk into");
            }
            if (mine.canOcclude() != was.canOcclude()) {
                wrong.add(name + " hides other faces than the oak did");
            }
            if (mine.getSoundType() != was.getSoundType()) {
                wrong.add(name + " sounds of another thing");
            }
            if (mine.instrument() != was.instrument()) {
                wrong.add(name + " gives a note block another voice");
            }
            for (Direction.Axis axis : Direction.Axis.values()) {
                if (turned(mine, axis).getMapColor(level, at)
                        != turned(was, axis).getMapColor(level, at)) {
                    wrong.add(name + " along " + axis + " is another colour on a map");
                }
            }
            if (!was.ignitedByLava() || mine.ignitedByLava()) {
                wrong.add(name + " and its oak should differ in this alone: oak burns where it stands");
            }
            missing(BuiltInRegistries.BLOCK, oak, ours).forEach(tag -> wrong.add(name + " block not in #" + tag));
            missing(BuiltInRegistries.ITEM, oak.asItem(), ours.asItem())
                    .forEach(tag -> wrong.add(name + " item not in #" + tag));
            if (!Objects.equals(
                    new ItemStack(oak).get(DataComponents.COOKING_FUEL),
                    new ItemStack(ours).get(DataComponents.COOKING_FUEL))) {
                wrong.add(name + " does not burn in a furnace as oak does");
            }
        });
        expect(helper, wrong.isEmpty(), "the mine's wood differs from the oak it took the place of: %s", wrong);
        helper.succeed();
    }

    private static BlockState turned(BlockState state, Direction.Axis axis) {
        return state.trySetValue(BlockStateProperties.AXIS, axis);
    }

    private static <T> Set<Identifier> missing(Registry<T> registry, T oak, T ours) {
        Set<Identifier> missing = tags(registry, oak);
        missing.removeAll(tags(registry, ours));
        return missing;
    }

    private static <T> Set<Identifier> tags(Registry<T> registry, T value) {
        return registry.wrapAsHolder(value)
                .tags()
                .map(TagKey::location)
                .filter(tag -> !tag.getNamespace().equals(DeepCharter.MOD_ID))
                .filter(tag -> TREE_ONLY.stream().noneMatch(tag.getPath()::contains))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /** Rock with a timber under it is no loose roof, the timber itself never falls, and none of it is a bore's wall. */
    @GameTest
    public void eachHoldsTheRoofOverItAsTheOakDid(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos feet = helper.absolutePos(FEET);
        BlockPos rock = feet.above(3);
        level.setBlock(rock, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(rock.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        expect(helper, CaveIns.looseRoof(level, feet).contains(rock), "bare rock over a person is loose");
        WAS.forEach((ours, oak) -> List.of(ours, oak).forEach(block -> {
            level.setBlock(rock.below(), block.defaultBlockState(), Block.UPDATE_CLIENTS);
            List<BlockPos> loose = CaveIns.looseRoof(level, feet);
            expect(
                    helper,
                    !loose.contains(rock) && !loose.contains(rock.below()),
                    "%s holds the rock over it, loose: %s",
                    block,
                    loose);
            expect(helper, !Overgrowth.cutsBore(block.defaultBlockState()), "%s is no wall growth starts from", block);
        }));
        helper.succeed();
    }

    /** A beam makes boards, or charcoal. The boat and the posts are {@code SalvageBootstrapTest}'s. */
    @GameTest
    public void aBeamIsBoardsOrCharcoal(GameTestHelper helper) {
        ItemStack beam = new ItemStack(SurfaceBlocks.TIMBER_BEAM);
        ItemStack boards = craft(helper, 1, List.of(beam));
        expect(
                helper,
                boards.is(SurfaceBlocks.SALVAGE_TIMBER.asItem()) && boards.getCount() == 4,
                "a beam makes 4 boards, made %s",
                boards);
        ServerLevel level = helper.getLevel();
        SingleRecipeInput input = new SingleRecipeInput(beam);
        ItemStack smelted = level.recipeAccess()
                .getRecipeFor(RecipeType.SMELTING, input, level)
                .map(holder -> holder.value().assemble(input))
                .orElse(ItemStack.EMPTY);
        expect(helper, smelted.is(Items.CHARCOAL), "a beam chars to charcoal, made %s", smelted);
        helper.succeed();
    }

    /** Oak is not of the world any more, but the oak a crew already has still makes its pieces. */
    @GameTest
    public void theOakOfAnOlderWorldStillCrafts(GameTestHelper helper) {
        ItemStack plank = new ItemStack(Items.OAK_PLANKS);
        expect(helper, !ObtainableItems.isObtainable(plank), "a new world yields no oak, so it is not listed");
        expectMakes(helper, Items.OAK_PLANKS, 1, List.of(new ItemStack(Items.OAK_LOG)));
        expectMakes(helper, Items.OAK_DOOR, 2, List.of(plank, plank, plank, plank, plank, plank));
        expectMakes(helper, Items.OAK_SLAB, 3, List.of(plank, plank, plank));
        expectMakes(helper, Items.OAK_BOAT, 3, List.of(plank, ItemStack.EMPTY, plank, plank, plank, plank));
        expectMakes(helper, Items.CRAFTING_TABLE, 2, List.of(plank, plank, plank, plank));
        helper.succeed();
    }

    /** The catalogue lists what a crew knows: oak's pieces only to one that holds oak, though a stick is in some. */
    @GameTest(maxTicks = 100)
    public void onlyACrewThatHoldsOakKnowsItsPieces(GameTestHelper helper) {
        MockPlayer newcomer = holding(helper, "new-world", Items.STICK, Items.CHEST);
        MockPlayer veteran = holding(helper, "older-world", Items.OAK_PLANKS);
        helper.runAfterDelay(HandbookTuning.DEFAULT.progressPollTicks() + 2, () -> {
            List<String> oak = known(helper, newcomer).stream()
                    .map(Identifier::getPath)
                    .filter(path -> path.startsWith("oak_"))
                    .toList();
            expect(helper, oak.isEmpty(), "a stick and a chest teach a crew with no oak %s", oak);
            Set<Identifier> known = known(helper, veteran);
            for (String piece : List.of("oak_door", "oak_fence", "oak_boat")) {
                expect(
                        helper,
                        known.contains(Identifier.withDefaultNamespace(piece)),
                        "oak planks teach %s, known: %s",
                        piece,
                        known);
            }
            newcomer.leave();
            veteran.leave();
            helper.succeed();
        });
    }

    /** The server names nothing that teaches an older world's piece: a search there would offer an oak door to all. */
    @GameTest
    public void noUnlockLineNamesAnOlderWorldsPiece(GameTestHelper helper) {
        Set<Item> named = RecipeUnlocksPayload.of(helper.getLevel().getServer())
                .unlockers()
                .keySet();
        List<Item> older = BuiltInRegistries.ITEM.stream()
                .filter(item -> new ItemStack(item).is(ObtainableItems.OLDER_WORLDS))
                .toList();
        expect(helper, older.contains(Items.OAK_DOOR), "the oak door is of an older world: %s", older);
        List<Item> wrong = older.stream().filter(named::contains).toList();
        expect(helper, wrong.isEmpty(), "unlock lines are sent for %s", wrong);
        helper.succeed();
    }

    private static MockPlayer holding(GameTestHelper helper, String name, Item... items) {
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.player().getInventory().clearContent();
        for (Item item : items) {
            mock.player().getInventory().add(new ItemStack(item));
        }
        return mock;
    }

    private static Set<Identifier> known(GameTestHelper helper, MockPlayer mock) {
        return KnownRecipes.knownFor(
                helper.getLevel().getServer(), mock.player().getUUID());
    }

    private static void expectMakes(GameTestHelper helper, Item made, int width, List<ItemStack> grid) {
        ItemStack result = craft(helper, width, grid);
        expect(helper, result.is(made), "%s should make %s, made %s", grid, made, result);
    }

    private static ItemStack craft(GameTestHelper helper, int width, List<ItemStack> grid) {
        ServerLevel level = helper.getLevel();
        CraftingInput input = CraftingInput.of(width, grid.size() / width, grid);
        return level.recipeAccess()
                .getRecipeFor(RecipeType.CRAFTING, input, level)
                .map(holder -> holder.value().assemble(input))
                .orElse(ItemStack.EMPTY);
    }
}
