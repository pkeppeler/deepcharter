package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.HandBreak;
import io.github.pkeppeler.deepcharter.layer.HandDrill;
import io.github.pkeppeler.deepcharter.layer.HandRefusal;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.BuriedScrap;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.test.support.AbsoluteWrites;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RepairItemRecipe;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for what a hand breaks below layer 1 (#1647, ADR 0131, which supersedes ADR 0069's brute force): no
 * vanilla tool breaks a pod-only block (the breach and grained crusts, Company rock, and rock below layer 1) however
 * good or enchanted, and the game says why; the two drills cut rock down to their reach at their flat speed and drop
 * what it holds, and never cut the crusts or Company rock; buried scrap (#1959) is pod drill only at any depth;
 * creative players are exempt. {@link HandDepthTest} holds the slowdown through layer 1. Every test has its own column.
 */
public class HandBreakTest {
    /** Every vanilla pick, the best enchanted: none may break a pod-only block. */
    private static final List<Item> PICKS = List.of(
            Items.WOODEN_PICKAXE,
            Items.STONE_PICKAXE,
            Items.COPPER_PICKAXE,
            Items.IRON_PICKAXE,
            Items.GOLDEN_PICKAXE,
            Items.DIAMOND_PICKAXE,
            Items.NETHERITE_PICKAXE);

    private static final int Z = 7700;
    private static final int X_KINDS = 7900;
    private static final int X_DRILL_ONE = 8000;
    private static final int X_DRILL_TWO = 8200;
    private static final int X_DRILL_THREE = 8300;
    private static final int X_DRILL_REFUSED = 8500;
    private static final int X_CREATIVE = 8400;
    private static final int X_TOLD = 8700;
    private static final int X_READOUT = 9700;
    private static final int X_PACKET = 9900;
    private static final int X_CAMPAIGN = 21800;
    private static final String SAMPLE = "deepcharter:campaign_sample";

    /** A block a hand cannot break, in one layer. */
    private record Kind(String name, int layer, BlockState state, String line) {}

    private static List<Kind> kinds() {
        BlockState crust = LayerBlocks.BREACH_CRUST.defaultBlockState();
        BlockState grained = LayerBlocks.GRAINED_CRUST.defaultBlockState();
        BlockState company = HazardBlocks.COMPANY_ROCK.defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState ore = ore();
        return List.of(
                new Kind("crust in layer 1", 1, crust, HandRefusal.POD_ONLY.chat()),
                new Kind("crust in layer 2", 2, crust, HandRefusal.POD_ONLY.chat()),
                new Kind("crust in layer 3", 3, crust, HandRefusal.POD_ONLY.chat()),
                new Kind("grained crust in layer 1", 1, grained, HandRefusal.POD_ONLY.chat()),
                new Kind("grained crust in layer 2", 2, grained, HandRefusal.POD_ONLY.chat()),
                new Kind("Company rock in layer 1", 1, company, HandRefusal.POD_ONLY.chat()),
                new Kind("Company rock in layer 2", 2, company, HandRefusal.POD_ONLY.chat()),
                new Kind(
                        "buried scrap in layer 1",
                        1,
                        BuriedScrap.BLOCK.defaultBlockState(),
                        HandRefusal.POD_DRILL_ONLY.chat()),
                new Kind("rock in layer 2", 2, stone, HandRefusal.TOO_HARD.chat()),
                new Kind(
                        "shale in layer 2",
                        2,
                        LayerBlocks.GREEN_SHALE.defaultBlockState(),
                        HandRefusal.TOO_HARD.chat()),
                new Kind("ore in layer 2", 2, ore, HandRefusal.TOO_HARD.chat()),
                new Kind("rock in layer 3", 3, stone, HandRefusal.TOO_HARD.chat()));
    }

    private static BlockState ore() {
        return BuiltInRegistries.BLOCK.getValue(OreType.IRONIUM.blockId()).defaultBlockState();
    }

    /** The player, the level and a stone-floored room above which the blocks under test go, in a room of its own. */
    private record Rig(ServerLevel level, MockPlayer mock, BlockPos floor) {
        ServerPlayer player() {
            return mock.player();
        }

        /** The cell {@code dx} blocks east of the first, one above the floor. */
        BlockPos cell(int dx) {
            return floor.offset(dx, 1, 0);
        }
    }

    private static Rig rig(GameTestHelper helper, int layer, int x, String name) {
        ServerLevel level = TestLayers.level(helper, layer);
        BlockPos floor = TestLayers.pos(layer, x, 80, Z);
        RoomCarver.carve(
                level, x - 3, x + 12, floor.getY() - 3, floor.getY(), floor.getZ() - 4, floor.getZ() + 4, Blocks.STONE);
        RoomCarver.carve(level, x - 3, x + 12, floor.getY() + 1, floor.getY() + 6, Z - 4, Z + 4, Blocks.AIR);
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.teleportTo(level, Vec3.atBottomCenterOf(floor.above().offset(0, 0, 2)), 180f, 0f);
        mock.player().setGameMode(GameType.SURVIVAL);
        return new Rig(level, mock, floor);
    }

    private static ItemStack drill(HandDrill drill) {
        return new ItemStack(
                RepairRegistry.item(drill == HandDrill.HAND_DRILL ? Consumable.HAND_DRILL : Consumable.ROCK_DRILL));
    }

    private static ItemStack enchanted(ServerLevel level, ItemStack stack, ResourceKey<Enchantment> key, int rank) {
        stack.enchant(
                level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key), rank);
        return stack;
    }

    private static void hold(ServerPlayer player, ItemStack stack) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
    }

    private static List<ItemEntity> dropsAround(ServerLevel level, BlockPos pos) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3));
    }

    /** How many chat lines with {@code key} the player got; other lines, such as a join notice, do not count. */
    private static long toldCount(MockPlayer mock, String key) {
        return mock.chatMessages().stream()
                .filter(message -> message.getContents() instanceof TranslatableContents translatable
                        && translatable.getKey().equals(key))
                .count();
    }

    private static float progress(Rig rig, BlockPos pos) {
        return rig.level.getBlockState(pos).getDestroyProgress(rig.player(), rig.level, pos);
    }

    private static InteractionResult swing(Rig rig, BlockPos pos) {
        return AttackBlockCallback.EVENT
                .invoker()
                .interact(rig.player(), rig.level, InteractionHand.MAIN_HAND, pos, Direction.UP);
    }

    /**
     * Every pod-only kind in every layer refuses every vanilla pick, Efficiency V netherite included: no progress, a
     * refused swing and a refused break, the block standing and the pick unworn.
     */
    @GameTest
    public void noVanillaPickBreaksAPodOnlyBlockInAnyLayer(GameTestHelper helper) {
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            Rig rig = rig(helper, layer, X_KINDS, "hb-kinds-" + layer);
            BlockPos pos = rig.cell(0);
            List<ItemStack> tools = new ArrayList<>();
            PICKS.forEach(pick -> tools.add(new ItemStack(pick)));
            tools.add(enchanted(rig.level, new ItemStack(Items.NETHERITE_PICKAXE), Enchantments.EFFICIENCY, 5));
            tools.add(ItemStack.EMPTY);
            for (Kind kind : kinds()) {
                if (kind.layer != layer) {
                    continue;
                }
                for (ItemStack tool : tools) {
                    rig.level.setBlock(pos, kind.state, 3);
                    hold(rig.player(), tool);
                    String what = kind.name + " with " + (tool.isEmpty() ? "a bare hand" : tool.toString());
                    if (!HandBreak.isPodOnly(rig.level, pos, kind.state)) {
                        throw failure(helper, "%s is not pod-only", what);
                    }
                    if (progress(rig, pos) != 0.0F) {
                        throw failure(helper, "%s makes progress %s, expected none", what, progress(rig, pos));
                    }
                    if (swing(rig, pos) != InteractionResult.FAIL) {
                        throw failure(helper, "a swing at %s was not refused", what);
                    }
                    if (rig.player().gameMode.destroyBlock(pos)
                            || !rig.level.getBlockState(pos).is(kind.state.getBlock())) {
                        throw failure(helper, "%s broke", what);
                    }
                    if (tool.getDamageValue() != 0) {
                        throw failure(helper, "%s wore the tool by %d", what, tool.getDamageValue());
                    }
                    String line = HandBreak.refusal(rig.player(), rig.level, pos, kind.state)
                            .map(HandRefusal::chat)
                            .orElse("(none)");
                    if (!line.equals(kind.line)) {
                        throw failure(helper, "%s says %s, expected %s", what, line, kind.line);
                    }
                }
            }
        }
        helper.succeed();
    }

    /**
     * No drill cuts the crusts or Company rock, in any layer: those stay a pod's or a charge's. Nor buried scrap
     * (#1959), which only a pod's drill frees, and which says so.
     */
    @GameTest
    public void noDrillCutsACrustCompanyRockOrBuriedScrap(GameTestHelper helper) {
        Rig rig = rig(helper, 1, X_DRILL_REFUSED, "hb-drill-crust");
        BlockPos pos = rig.cell(0);
        Map<BlockState, HandRefusal> refused = Map.of(
                LayerBlocks.BREACH_CRUST.defaultBlockState(), HandRefusal.POD_ONLY,
                LayerBlocks.GRAINED_CRUST.defaultBlockState(), HandRefusal.POD_ONLY,
                HazardBlocks.COMPANY_ROCK.defaultBlockState(), HandRefusal.POD_ONLY,
                BuriedScrap.BLOCK.defaultBlockState(), HandRefusal.POD_DRILL_ONLY);
        for (HandDrill drill : HandDrill.values()) {
            refused.forEach((state, expected) -> {
                rig.level.setBlock(pos, state, 3);
                ItemStack held = drill(drill);
                hold(rig.player(), held);
                if (progress(rig, pos) != 0.0F || rig.player().gameMode.destroyBlock(pos)) {
                    throw failure(helper, "the %s cut %s", drill, state.getBlock());
                }
                String line = HandBreak.refusal(rig.player(), rig.level, pos, state)
                        .map(HandRefusal::chat)
                        .orElse("(none)");
                if (!line.equals(expected.chat())) {
                    throw failure(helper, "the %s at %s says %s, expected %s", drill, state.getBlock(), line, expected);
                }
            });
        }
        helper.succeed();
    }

    /**
     * Each drill cuts layer 1 rock and ore at its flat speed, at the top of the layer and at its floor alike: the
     * slowdown is a pick's, not a drill's.
     */
    @GameTest
    public void aDrillCutsLayerOneAtItsFlatSpeedAtAnyDepth(GameTestHelper helper) {
        Rig rig = rig(helper, 1, X_DRILL_ONE, "hb-drill-1");
        BlockPos high = rig.cell(0);
        BlockPos deep = TestLayers.pos(1, X_DRILL_ONE + 4, 5, Z);
        RoomCarver.carve(
                rig.level, deep.getX() - 1, deep.getX() + 1, deep.getY(), deep.getY(), Z - 1, Z + 1, Blocks.AIR);
        for (HandDrill drill : HandDrill.values()) {
            float expected = 1.0F / drill.ticksIn(1);
            hold(rig.player(), drill(drill));
            for (BlockPos pos : List.of(high, deep)) {
                for (BlockState state : List.of(LayerBlocks.PACKED_SHALE.defaultBlockState(), ore())) {
                    rig.level.setBlock(pos, state, 3);
                    if (progress(rig, pos) != expected) {
                        throw failure(
                                helper,
                                "the %s on %s at Y %d makes %s a tick, expected %s",
                                drill,
                                state.getBlock(),
                                pos.getY(),
                                progress(rig, pos),
                                expected);
                    }
                }
            }
        }
        helper.succeed();
    }

    /**
     * The hand drill cuts layer 2 rock in 8 s a block and drops the ore it holds, for one use of its durability; the
     * rock drill does it in 4 s.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aDrillCutsLayerTwoRockSlowlyAndDropsTheOre(GameTestHelper helper) {
        Rig rig = rig(helper, 2, X_DRILL_TWO, "hb-drill-2");
        BlockPos pos = rig.cell(0);
        boolean[] ready = {false};
        FarChunks.awaitEntityTicking(helper, rig.level, pos, () -> ready[0] = true);
        TestTicks.each(helper, () -> {
            if (!ready[0]) {
                return;
            }
            for (HandDrill drill : HandDrill.values()) {
                rig.level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
                hold(rig.player(), drill(drill));
                float expected = 1.0F / drill.ticksIn(2);
                if (progress(rig, pos) != expected) {
                    throw failure(
                            helper,
                            "the %s makes %s a tick on layer 2 rock, expected %s",
                            drill,
                            progress(rig, pos),
                            expected);
                }
            }
            if (HandDrill.HAND_DRILL.ticksIn(2) != 160 || HandDrill.ROCK_DRILL.ticksIn(2) != 80) {
                throw failure(
                        helper,
                        "layer 2 takes %d and %d ticks, expected 160 (8 s) and 80 (4 s)",
                        HandDrill.HAND_DRILL.ticksIn(2),
                        HandDrill.ROCK_DRILL.ticksIn(2));
            }
            ItemStack held = drill(HandDrill.HAND_DRILL);
            hold(rig.player(), held);
            rig.level.setBlock(pos, ore(), 3);
            if (swing(rig, pos) != InteractionResult.PASS) {
                throw failure(helper, "a swing of the hand drill at layer 2 ore was refused");
            }
            if (!rig.player().gameMode.destroyBlock(pos)
                    || !rig.level.getBlockState(pos).isAir()) {
                throw failure(helper, "the hand drill could not break layer 2 ore");
            }
            if (held.getDamageValue() != 1) {
                throw failure(helper, "a block cost the hand drill %d uses, expected 1", held.getDamageValue());
            }
            boolean dropped = dropsAround(rig.level, pos).stream()
                    .anyMatch(drop -> OreRegistry.typeOf(drop.getItem()).isPresent());
            if (!dropped) {
                throw failure(helper, "the ore the hand drill broke dropped no ore");
            }
            helper.succeed();
        });
    }

    /** Layer 3 refuses the hand drill and says it is below its reach; the rock drill cuts it in 10 s. */
    @GameTest
    public void layerThreeRefusesTheHandDrillAndTheRockDrillCutsIt(GameTestHelper helper) {
        Rig rig = rig(helper, 3, X_DRILL_THREE, "hb-drill-3");
        BlockPos pos = rig.cell(0);
        rig.level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        ItemStack hand = drill(HandDrill.HAND_DRILL);
        hold(rig.player(), hand);
        if (progress(rig, pos) != 0.0F || swing(rig, pos) != InteractionResult.FAIL) {
            throw failure(helper, "the hand drill bit layer 3 rock");
        }
        if (rig.player().gameMode.destroyBlock(pos) || hand.getDamageValue() != 0) {
            throw failure(helper, "the hand drill broke layer 3 rock or wore on it");
        }
        hold(rig.player(), drill(HandDrill.ROCK_DRILL));
        if (progress(rig, pos) != 1.0F / 200) {
            throw failure(
                    helper, "the rock drill makes %s a tick in layer 3, expected 1/200 (10 s)", progress(rig, pos));
        }
        // The mock reads its chat on its own tick, so a line shows a tick or two later.
        helper.runAfterDelay(3, () -> {
            if (toldCount(rig.mock, HandRefusal.BEYOND_DRILL.chat()) != 1) {
                throw failure(helper, "the hand drill in layer 3 was not told it is below its reach");
            }
            helper.succeed();
        });
    }

    /** The campaign world's unbuilt depth counts as the layer below the last built: below every drill's reach. */
    @GameTest(environment = CampaignEnvironments.B, dimension = SAMPLE)
    public void unbuiltDepthIsBelowEveryDrillsReach(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        ServerLevel level = helper.getLevel();
        int y = CampaignBands.layer(CampaignBands.lastLayer()).minY() - 100;
        BlockPos pos = new BlockPos(X_CAMPAIGN, y, X_CAMPAIGN);
        MockPlayer mock = MockPlayers.join(
                helper.getLevel().getServer(), "hb-campaign", level, Vec3.atBottomCenterOf(pos.above(3)));
        ServerPlayer player = mock.player();
        player.setNoGravity(true);
        player.setGameMode(GameType.SURVIVAL);
        level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        int unbuilt = CampaignBands.lastLayer() + 1;
        if (HandBreak.layerOf(level, pos) != unbuilt) {
            throw failure(
                    helper, "unbuilt depth counts as layer %d, expected %d", HandBreak.layerOf(level, pos), unbuilt);
        }
        for (HandDrill drill : HandDrill.values()) {
            hold(player, drill(drill));
            if (!HandBreak.refuses(player, level, pos, level.getBlockState(pos))) {
                throw failure(helper, "the %s cuts rock in unbuilt depth", drill);
            }
            // No drill goes deeper, so the line must not send the player to buy one.
            HandRefusal why = HandBreak.refusal(player, level, pos, level.getBlockState(pos))
                    .orElse(null);
            if (why != HandRefusal.BEYOND_EVERY_DRILL) {
                throw failure(helper, "the %s in unbuilt depth is told %s, expected BEYOND_EVERY_DRILL", drill, why);
            }
        }
        helper.succeed();
    }

    /** A creative player breaks any of them, as any block. */
    @GameTest
    public void aCreativePlayerIsExempt(GameTestHelper helper) {
        Rig rig = rig(helper, 2, X_CREATIVE, "hb-creative");
        BlockPos pos = rig.cell(0);
        rig.player().setGameMode(GameType.CREATIVE);
        for (BlockState state :
                List.of(LayerBlocks.BREACH_CRUST.defaultBlockState(), Blocks.STONE.defaultBlockState())) {
            rig.level.setBlock(pos, state, 3);
            if (HandBreak.progress(rig.player(), rig.level, pos, state).isPresent()) {
                throw failure(helper, "a creative player is held to the rule at %s", state.getBlock());
            }
            if (!rig.player().gameMode.destroyBlock(pos)
                    || !rig.level.getBlockState(pos).isAir()) {
                throw failure(helper, "a creative player could not break %s", state.getBlock());
            }
        }
        helper.succeed();
    }

    /**
     * The refusal line comes once a session for each case, however often the player swings, and names the way through:
     * the drill and the Mole for rock, a pod or a charge for a crust.
     */
    @GameTest
    public void eachRefusalLineIsToldOnceASession(GameTestHelper helper) {
        Rig rig = rig(helper, 2, X_TOLD, "hb-told");
        BlockPos pos = rig.cell(0);
        hold(rig.player(), new ItemStack(Items.DIAMOND_PICKAXE));
        rig.level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        for (int i = 0; i < 3; i++) {
            swing(rig, pos);
        }
        rig.level.setBlock(pos, LayerBlocks.BREACH_CRUST.defaultBlockState(), 3);
        for (int i = 0; i < 3; i++) {
            swing(rig, pos);
        }
        // The mock reads its chat on its own tick, so a line shows a tick or two later.
        helper.runAfterDelay(3, () -> {
            long echoes = rig.mock.actionBarMessages().stream()
                    .filter(message -> message.getContents() instanceof TranslatableContents translatable
                            && translatable.getKey().equals(HandRefusal.TOO_HARD.hint()))
                    .count();
            // The echo is the client's, which sees the readout and the bar; the server never takes the bar.
            if (echoes != 0) {
                throw failure(helper, "the server echoed a refusal on the action bar %d times, expected none", echoes);
            }
            if (toldCount(rig.mock, HandRefusal.TOO_HARD.chat()) != 1
                    || toldCount(rig.mock, HandRefusal.POD_ONLY.chat()) != 1) {
                throw failure(
                        helper,
                        "told the rock line %d times and the crust line %d times, expected once each",
                        toldCount(rig.mock, HandRefusal.TOO_HARD.chat()),
                        toldCount(rig.mock, HandRefusal.POD_ONLY.chat()));
            }
            helper.succeed();
        });
    }

    /**
     * The real packets: a START and a STOP well past vanilla's break time from a diamond pick at layer 2 rock break
     * nothing, and the client is sent the block back.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aStopPacketFromAPickBreaksNoLayerTwoRock(GameTestHelper helper) {
        Rig rig = rig(helper, 2, X_PACKET, "hb-packet");
        BlockPos pos = rig.cell(0);
        rig.level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        hold(rig.player(), new ItemStack(Items.DIAMOND_PICKAXE));
        boolean[] ready = {false};
        int[] startedAt = {-1};
        FarChunks.awaitEntityTicking(helper, rig.level, pos, () -> ready[0] = true);
        TestTicks.each(helper, () -> {
            if (!ready[0]) {
                return;
            }
            if (startedAt[0] < 0) {
                startedAt[0] = (int) helper.getTick();
                rig.player()
                        .gameMode
                        .handleBlockBreakAction(
                                pos, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, Direction.UP, 319, 0);
                return;
            }
            if (helper.getTick() - startedAt[0] < 60) {
                return;
            }
            rig.player()
                    .gameMode
                    .handleBlockBreakAction(
                            pos, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, Direction.UP, 319, 1);
            if (!rig.level.getBlockState(pos).is(Blocks.STONE)) {
                throw failure(helper, "a diamond pick broke layer 2 rock through the packets");
            }
            helper.succeed();
        });
    }

    private static String hintOf(BlockState state, ServerLevel level, int layer, ServerPlayer viewer) {
        // The layer is read from the position's height, so the block must sit inside it.
        return BlockReadouts.SHARED
                .readout(state, level, TestLayers.pos(layer, X_READOUT, 40, 0), viewer)
                .flatMap(readout -> readout.hint())
                .map(hint -> hint.getContents() instanceof TranslatableContents translatable
                        ? translatable.getKey()
                        : hint.getString())
                .orElse("(none)");
    }

    /**
     * The crosshair readout says why for as long as it holds: a crust is pod drill only, deep rock is too hard by hand
     * (a hand drill or a pod), rock below the held drill's reach says so, and Company rock reads what does break it.
     */
    @GameTest
    public void theReadoutSaysWhyAHandCannotBreakIt(GameTestHelper helper) {
        ServerLevel one = TestLayers.level(helper, 1);
        ServerLevel two = TestLayers.level(helper, 2);
        ServerLevel three = TestLayers.level(helper, 3);
        BlockState crust = LayerBlocks.BREACH_CRUST.defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();
        ServerPlayer viewer = rig(helper, 1, X_READOUT, "hb-readout").player();
        hold(viewer, new ItemStack(Items.NETHERITE_PICKAXE));
        expectHint(helper, "hint.deepcharter.pod_drill_only", hintOf(crust, one, 1, viewer), "crust, netherite");
        expectHint(
                helper,
                "hint.deepcharter.company_rock",
                hintOf(HazardBlocks.COMPANY_ROCK.defaultBlockState(), one, 1, viewer),
                "Company rock, netherite");
        expectHint(helper, "hint.deepcharter.too_hard_by_hand", hintOf(stone, two, 2, viewer), "layer 2, netherite");
        BlockState scrap = BuriedScrap.BLOCK.defaultBlockState();
        expectHint(
                helper,
                "hint.deepcharter.buried_scrap_pod_drill",
                hintOf(scrap, one, 1, viewer),
                "buried scrap, netherite");
        hold(viewer, drill(HandDrill.HAND_DRILL));
        expectHint(helper, "(none)", hintOf(stone, two, 2, viewer), "layer 2, hand drill");
        expectHint(helper, "hint.deepcharter.beyond_drill", hintOf(stone, three, 3, viewer), "layer 3, hand drill");
        expectHint(helper, "hint.deepcharter.pod_drill_only", hintOf(crust, two, 2, viewer), "crust, hand drill");
        expectHint(
                helper,
                "hint.deepcharter.buried_scrap_pod_drill",
                hintOf(scrap, one, 1, viewer),
                "buried scrap, hand drill");
        viewer.setGameMode(GameType.CREATIVE);
        expectHint(helper, "(none)", hintOf(crust, one, 1, viewer), "crust read by a creative player");
        helper.succeed();
    }

    private static void expectHint(GameTestHelper helper, String expected, String actual, String what) {
        if (!expected.equals(actual)) {
            throw failure(helper, "%s: hint %s, expected %s", what, actual, expected);
        }
    }

    /**
     * A drill's uses are what it is priced for, so nothing lifts them: it takes no Unbreaking, Mending or Efficiency,
     * and the anvil, the grindstone and the crafting grid will not combine two worn drills. Two worn iron picks do
     * combine in each, which shows the check reaches the path it guards.
     */
    @GameTest
    public void aDrillTakesNoEnchantmentAndNeverCombines(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.join(helper, "hb-no-combine").player();
        for (HandDrill drill : HandDrill.values()) {
            ItemStack stack = drill(drill);
            List<EnchantmentInstance> table = EnchantmentHelper.selectEnchantment(
                    helper.getLevel().getRandom(),
                    stack,
                    30,
                    helper.getLevel()
                            .registryAccess()
                            .lookupOrThrow(Registries.ENCHANTMENT)
                            .listElements()
                            .map(holder -> (Holder<Enchantment>) holder));
            if (!table.isEmpty()) {
                throw failure(helper, "an enchanting table offers the %s %s", drill, table);
            }
            for (ResourceKey<Enchantment> key :
                    List.of(Enchantments.UNBREAKING, Enchantments.MENDING, Enchantments.EFFICIENCY)) {
                Enchantment enchantment = helper.getLevel()
                        .registryAccess()
                        .lookupOrThrow(Registries.ENCHANTMENT)
                        .getOrThrow(key)
                        .value();
                if (enchantment.canEnchant(stack)) {
                    throw failure(helper, "%s can go on the %s", key.identifier(), drill);
                }
            }
            if (combinesAtAnvil(player, worn(drill(drill)), worn(drill(drill)))
                    || combinesAtGrindstone(player, worn(drill(drill)), worn(drill(drill)))
                    || combinesInGrid(helper, worn(drill(drill)), worn(drill(drill)))) {
                throw failure(helper, "two worn %s drills combined", drill);
            }
        }
        if (!combinesAtAnvil(player, worn(new ItemStack(Items.IRON_PICKAXE)), worn(new ItemStack(Items.IRON_PICKAXE)))
                || !combinesAtGrindstone(
                        player, worn(new ItemStack(Items.IRON_PICKAXE)), worn(new ItemStack(Items.IRON_PICKAXE)))
                || !combinesInGrid(
                        helper, worn(new ItemStack(Items.IRON_PICKAXE)), worn(new ItemStack(Items.IRON_PICKAXE)))) {
            throw failure(helper, "two worn iron picks did not combine, so the drill checks prove nothing");
        }
        helper.succeed();
    }

    private static ItemStack worn(ItemStack stack) {
        stack.setDamageValue(stack.getMaxDamage() / 2);
        return stack;
    }

    private static boolean combinesAtAnvil(ServerPlayer player, ItemStack first, ItemStack second) {
        AnvilMenu menu = new AnvilMenu(0, player.getInventory());
        menu.getSlot(AnvilMenu.INPUT_SLOT).set(first);
        menu.getSlot(AnvilMenu.ADDITIONAL_SLOT).set(second);
        menu.createResult();
        return !menu.getSlot(AnvilMenu.RESULT_SLOT).getItem().isEmpty();
    }

    private static boolean combinesAtGrindstone(ServerPlayer player, ItemStack first, ItemStack second) {
        GrindstoneMenu menu = new GrindstoneMenu(0, player.getInventory());
        menu.getSlot(GrindstoneMenu.INPUT_SLOT).set(first);
        menu.getSlot(GrindstoneMenu.ADDITIONAL_SLOT).set(second);
        return !menu.getSlot(GrindstoneMenu.RESULT_SLOT).getItem().isEmpty();
    }

    private static boolean combinesInGrid(GameTestHelper helper, ItemStack first, ItemStack second) {
        return RepairItemRecipe.INSTANCE.matches(CraftingInput.of(2, 1, List.of(first, second)), helper.getLevel());
    }

    /**
     * The refusal echo never takes the action bar from anything else: not while the readout already says the reason,
     * not while another line (a cave-in warning) is still on the bar, and at most every 3 s. A clear bar, or the echo's
     * own line still showing, lets it through once the 3 s are up.
     */
    @GameTest
    public void theRefusalEchoNeverTakesTheBarFromAnotherLine(GameTestHelper helper) {
        HandRefusal why = HandRefusal.TOO_HARD;
        int gap = 60;
        record Case(String what, long last, long now, boolean readout, Optional<String> live, boolean echoes) {}
        List<Case> cases = List.of(
                new Case("a clear bar, never echoed", -1, 100, false, Optional.empty(), true),
                new Case("the readout already says it", -1, 100, true, Optional.empty(), false),
                new Case(
                        "a cave-in warning still up",
                        -1,
                        100,
                        false,
                        Optional.of("deepcharter.layer.cave_in_warn"),
                        false),
                new Case("a gas blast still up", -1, 100, false, Optional.of("deepcharter.ore.gas_blast"), false),
                new Case("its own line still up, 3 s on", 100, 100 + gap, false, Optional.of(why.hint()), true),
                new Case("a clear bar inside 3 s", 100, 100 + gap - 1, false, Optional.empty(), false),
                new Case("a clear bar 3 s on", 100, 100 + gap, false, Optional.empty(), true));
        for (Case c : cases) {
            if (HandBreak.echoDue(why, c.last(), c.now(), c.readout(), c.live()) != c.echoes()) {
                throw failure(helper, "%s: echo %s, expected %s", c.what(), !c.echoes(), c.echoes());
            }
        }
        helper.succeed();
    }
}
