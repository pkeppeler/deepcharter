package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;

import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Drifter;
import io.github.pkeppeler.deepcharter.creature.LamplessFigure;
import io.github.pkeppeler.deepcharter.outpost.BlockRatings;
import io.github.pkeppeler.deepcharter.outpost.DepthRatings;
import io.github.pkeppeler.deepcharter.outpost.OutpostRegistry;
import io.github.pkeppeler.deepcharter.outpost.OutpostSettling;
import io.github.pkeppeler.deepcharter.outpost.OutpostShell;
import io.github.pkeppeler.deepcharter.outpost.OutpostShell.Shell;
import io.github.pkeppeler.deepcharter.outpost.Ratings;
import io.github.pkeppeler.deepcharter.outpost.ShellTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.GridBlocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Server GameTests for fungal felt (#926, ADR 0179): a curtain a pod and a person push through and a creature, a sound
 * and a reach do not. A real pod drives through a curtain without drilling it; a person's move passes it and a
 * Drifter's and a lampless figure's moves stop at it; it closes a pocket for the shell's rule as any block does; it is
 * rated for nothing, so a visit or a burst that reaches it breaks it; and four glowcaps make two.
 */
public class FeltTest {
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 400;
    /** The room of the pod case, in layer 1, in a column of its own. */
    private static final int X = 11200;

    private static final int Z = 11200;
    private static final int FLOOR = TestLayers.worldY(1, 60);
    private static final float EAST = -90f;
    /** The curtain stands across the room this many blocks east of where the pod starts. */
    private static final int CURTAIN = 4;

    private static BlockState felt() {
        return OutpostRegistry.FUNGAL_FELT.defaultBlockState();
    }

    /**
     * A Mole driven east at a felt curtain three blocks thick and taller than the pod drives through it: it never
     * drills, and every felt block still stands when it is out the far side.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodDrivesThroughAFeltCurtainWithoutDrillingIt(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        RoomCarver.carve(level, X - 4, X + 14, FLOOR - 4, FLOOR - 1, Z - 4, Z + 4, Blocks.STONE);
        RoomCarver.carve(level, X - 4, X + 14, FLOOR, FLOOR + 8, Z - 4, Z + 4, Blocks.AIR);
        BlockPos from = new BlockPos(X + CURTAIN, FLOOR, Z - 4);
        BlockPos to = new BlockPos(X + CURTAIN + 2, FLOOR + 8, Z + 4);
        int curtain = 3 * 9 * 9;
        Vec3 start = new Vec3(X + 0.5, FLOOR, Z + 0.5);
        MockPlayer pilot = MockPlayers.join(helper, "felt-pilot");
        pilot.teleportTo(level, start, EAST, 0f);
        PodEntity[] pod = {null};
        TestTicks.each(helper, () -> {
            if (pod[0] == null) {
                return;
            }
            if (pod[0].drilling()) {
                throw failure(helper, "the pod drilled the felt at %s", pod[0].position());
            }
            if (pod[0].getX() > to.getX() + 3) {
                expect(
                        helper,
                        count(level, from, to) == curtain,
                        "every felt block of the curtain still stands: %s of %s",
                        count(level, from, to),
                        curtain);
                pilot.leave();
                pod[0].discard();
                helper.succeed();
            }
        });
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(start), () -> {
            RoomCarver.carve(level, from, to, felt());
            PodEntity made = TestEntities.create(PodRegistry.POD, level);
            made.setPos(start);
            made.setYRot(EAST);
            level.addFreshEntity(made);
            if (!pilot.player().startRiding(made)) {
                throw failure(helper, "the pilot could not mount the pod");
            }
            pilot.setInput(FORWARD);
            pod[0] = made;
        });
    }

    /**
     * Who passes: a person's move goes through a felt block, a Drifter's and a lampless figure's stop at its face. Each
     * moves 3 blocks east at a wall of felt one block away, in one tick, as the game moves an entity.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPersonPassesFeltAndACreatureDoesNot(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int x = X + 64;
        RoomCarver.carve(level, x - 4, x + 8, FLOOR - 2, FLOOR - 1, Z - 4, Z + 4, Blocks.STONE);
        RoomCarver.carve(level, x - 4, x + 8, FLOOR, FLOOR + 5, Z - 4, Z + 4, Blocks.AIR);
        BlockPos at = new BlockPos(x, FLOOR, Z);
        MockPlayer person = MockPlayers.join(helper, "felt-walker");
        person.teleportTo(level, Vec3.atBottomCenterOf(at.offset(-4, 0, -3)), EAST, 0f);
        FarChunks.awaitEntityTicking(helper, level, at, () -> {
            RoomCarver.carve(level, at.offset(1, 0, -4), at.offset(1, 4, 4), felt());
            int wall = at.getX() + 1;
            person.player().teleportTo(at.getX() + 0.5, FLOOR, at.getZ() - 2.5);
            expect(
                    helper,
                    movedPast(person.player(), wall),
                    "a person walks through felt: stopped at x %s",
                    person.player().getX());
            Drifter drifter = TestEntities.create(CreatureRegistry.DRIFTER, level);
            // A bladder is 2 wide: its east side starts one block short of the felt.
            drifter.setPos(new Vec3(at.getX(), FLOOR + 1, at.getZ() + 0.5));
            level.addFreshEntity(drifter);
            expect(helper, !movedPast(drifter, wall), "a Drifter passed the felt: at x %s", drifter.getX());
            LamplessFigure figure = TestEntities.create(CreatureRegistry.LAMPLESS_FIGURE, level);
            figure.setPos(Vec3.atBottomCenterOf(at.offset(0, 0, 2)));
            level.addFreshEntity(figure);
            expect(helper, !movedPast(figure, wall), "a lampless figure passed the felt: at x %s", figure.getX());
            BlockPos cell = at.offset(1, 1, 0);
            expect(
                    helper,
                    !felt().getCollisionShape(level, cell, CollisionContext.empty())
                            .isEmpty(),
                    "with no one asking, felt is a full block: the shell's rule and a reach see a wall");
            drifter.discard();
            figure.discard();
            person.leave();
            helper.succeed();
        });
    }

    /** Moves {@code entity} 3 blocks east as the game does, and says whether its west side ended past {@code wall}. */
    private static boolean movedPast(Entity entity, int wall) {
        entity.move(MoverType.SELF, new Vec3(3, 0, 0));
        return entity.getBoundingBox().minX >= wall;
    }

    /**
     * Felt closes a pocket as any block does: a hall whose only opening, a shaft over the span, is plugged with felt
     * is a room, and the same shaft open is outside. A felt booth round a block on outside air keeps it out of reach.
     */
    @GameTest
    public void feltSealsReach(GameTestHelper helper) {
        BlockPos centre = BlockPos.ZERO;
        BoundingBox zone = new BoundingBox(-8, -2, -8, 8, 12, 8);
        BlockPos inside = centre.offset(2, 2, 2);
        BlockPos plug = centre.offset(0, 6, 0);
        GridBlocks open =
                hall(centre).fill(plug, plug.above(ShellTuning.DEFAULT.openSpan()), Blocks.AIR.defaultBlockState());
        expect(helper, survey(open, zone).isOutside(inside), "the open shaft makes the hall's air outside");
        GridBlocks plugged = hall(centre)
                .fill(plug, plug.above(ShellTuning.DEFAULT.openSpan()), Blocks.AIR.defaultBlockState())
                .set(plug, felt());
        expect(
                helper,
                !survey(plugged, zone).isOutside(inside),
                "felt in the shaft closes the hall: its air is a room");

        // A furnace on the floor of the open hall, and the same furnace in a booth of felt.
        BlockPos furnace = centre.offset(-2, 1, -2);
        GridBlocks bare = hall(centre)
                .fill(plug, plug.above(ShellTuning.DEFAULT.openSpan()), Blocks.AIR.defaultBlockState())
                .set(furnace, Blocks.FURNACE.defaultBlockState());
        expect(helper, survey(bare, zone).reaches(furnace), "a furnace in the open hall is reached");
        GridBlocks booth = hall(centre)
                .fill(plug, plug.above(ShellTuning.DEFAULT.openSpan()), Blocks.AIR.defaultBlockState())
                .fill(furnace.offset(-1, 0, -1), furnace.offset(1, 1, 1), felt())
                .set(furnace, Blocks.FURNACE.defaultBlockState());
        expect(helper, !survey(booth, zone).reaches(furnace), "a felt booth keeps the furnace out of reach");
        helper.succeed();
    }

    /** A stone hall 9 across and 5 high round {@code centre}, as the kit cuts one. */
    private static GridBlocks hall(BlockPos centre) {
        return new GridBlocks()
                .fill(centre.offset(-5, 0, -5), centre.offset(5, 6, 5), Blocks.STONE.defaultBlockState())
                .fill(centre.offset(-4, 1, -4), centre.offset(4, 5, 4), Blocks.AIR.defaultBlockState());
    }

    private static Shell survey(GridBlocks grid, BoundingBox zone) {
        return OutpostShell.survey(
                grid.terrain(), zone, ShellTuning.DEFAULT, OutpostSettling.breakable(DepthRatings.forLayer(3)));
    }

    /**
     * Felt is rated for nothing: the layer 3 rule lets a visit or a burst break it wherever a creature reaches it, so
     * it belongs inside a rated shell.
     */
    @GameTest
    public void feltIsRatedForNothing(GameTestHelper helper) {
        expect(helper, BlockRatings.of(felt()).equals(Ratings.NONE), "felt holds nothing: %s", BlockRatings.of(felt()));
        Optional<Ratings> layer3 = DepthRatings.forLayer(3);
        expect(helper, OutpostSettling.breakable(layer3).test(felt()), "layer 3 breaks felt a creature reaches");
        helper.succeed();
    }

    /** Four glowcaps in a square make two felt. */
    @GameTest
    public void fourGlowcapsMakeTwoFelt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ItemStack glowcap = new ItemStack(
                BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("deepcharter", "glowcap")));
        CraftingInput input = CraftingInput.of(2, 2, List.of(glowcap.copy(), glowcap.copy(), glowcap.copy(), glowcap));
        ItemStack made = level.getServer()
                .getRecipeManager()
                .getRecipeFor(RecipeType.CRAFTING, input, level)
                .map(recipe -> recipe.value().assemble(input))
                .orElse(ItemStack.EMPTY);
        expect(
                helper,
                made.is(OutpostRegistry.FUNGAL_FELT.asItem()) && made.getCount() == 2,
                "four glowcaps make %s",
                made);
        helper.succeed();
    }

    private static int count(ServerLevel level, BlockPos from, BlockPos to) {
        int found = 0;
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) {
            if (level.getBlockState(pos).is(OutpostRegistry.FUNGAL_FELT)) {
                found++;
            }
        }
        return found;
    }
}
