package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.LamplessFigure;
import io.github.pkeppeler.deepcharter.creature.Tally;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.BreachEvents;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodLights;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodMovedPayload;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for the LIGHTS switch of the pod's screen (#2820): the light block and the rules that read {@link
 * PodLights} in both of its states, the save and the restore, and the one line on the dark.
 */
public class PodLightSwitchTest {
    private static final AtomicInteger PLAYERS = new AtomicInteger();
    private static final String FIRST_LINE = "deepcharter.pod.lights.dark";
    private static final String ATTACHMENTS_KEY = "fabric:attachments";
    private static final String SWITCH_KEY = "deepcharter:pod_light_switch";

    @GameTest
    public void offTakesTheLightBlockAwayAndOnPutsItBack(GameTestHelper helper) {
        Scene scene = scene(helper, 2);
        PodEntity pod = scene.pod();
        afterTick(pod);
        expectLamps(helper, "a new pod", pod, PodLights.Lamps.ON, 9);

        press(helper, scene);
        afterTick(pod);
        expectLamps(helper, "switched off", pod, PodLights.Lamps.OFF, 0);
        expect(helper, PodLights.partLevel(pod) == 9, "the part still gives 9, it gives %s", PodLights.partLevel(pod));

        press(helper, scene);
        afterTick(pod);
        expectLamps(helper, "switched on again", pod, PodLights.Lamps.ON, 9);
        helper.succeed();
    }

    /** Two who see the same label and both press it ask for one thing: the second press turns nothing back. */
    @GameTest
    public void aSecondPressOfTheSameSideDoesNothing(GameTestHelper helper) {
        Scene scene = scene(helper, 2);
        press(helper, scene, PodMenu.MenuButton.LIGHTS_OFF);
        press(helper, scene, PodMenu.MenuButton.LIGHTS_OFF);
        expectLamps(helper, "asked out twice", scene.pod(), PodLights.Lamps.OFF, 0);
        press(helper, scene, PodMenu.MenuButton.LIGHTS_ON);
        press(helper, scene, PodMenu.MenuButton.LIGHTS_ON);
        expectLamps(helper, "asked for twice", scene.pod(), PodLights.Lamps.ON, 9);
        helper.succeed();
    }

    @GameTest
    public void aDarkPodDrawsTheTallyAndTheRetainedWhileTheSwitchIsOff(GameTestHelper helper) {
        Scene scene = scene(helper, 2);
        PodEntity pod = scene.pod();
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
        expect(helper, scene.player().startRiding(pod, true, false), "the pilot should board");
        expect(helper, !Tally.draws(pod), "a lit pod draws no Tally");
        expect(helper, !LamplessFigure.draws(pod), "a lit pod draws no Retained");

        press(helper, scene);
        expect(helper, Tally.draws(pod), "a pod switched dark should draw a Tally");
        expect(helper, LamplessFigure.draws(pod), "a pod switched dark should draw the Retained");

        press(helper, scene);
        expect(helper, !Tally.draws(pod), "a pod switched on again draws no Tally");
        expect(helper, !LamplessFigure.draws(pod), "a pod switched on again draws no Retained");
        helper.succeed();
    }

    @GameTest
    public void withNoPartOrNoPowerTheSwitchSaysWhichAndDoesNothing(GameTestHelper helper) {
        Scene bare = scene(helper, 0);
        expectLamps(helper, "no lights part", bare.pod(), PodLights.Lamps.NO_PART, 0);
        press(helper, bare);
        expect(helper, !switchedOff(bare.pod()), "a press with no lights part turned the switch");

        Scene dry = scene(helper, 2);
        dry.pod().setStranded(true);
        expectLamps(helper, "no power", dry.pod(), PodLights.Lamps.NO_POWER, 0);
        press(helper, dry);
        expect(helper, !switchedOff(dry.pod()), "a press with no power turned the switch");
        helper.succeed();
    }

    @GameTest
    public void theSwitchStaysAsItWasLeftThroughASaveAndAWrecksRestore(GameTestHelper helper) {
        Scene scene = scene(helper, 2);
        PodEntity pod = scene.pod();
        press(helper, scene);

        pod.damageHull(pod.maxHull());
        expectLamps(helper, "a wreck", pod, PodLights.Lamps.NO_POWER, 0);
        Wrecks.restore(pod, pod.maxHull());
        expectLamps(helper, "a restored wreck", pod, PodLights.Lamps.OFF, 0);

        PodEntity loaded = reload(helper, pod, null);
        expectLamps(helper, "a saved and loaded pod", loaded, PodLights.Lamps.OFF, 0);
        helper.succeed();
    }

    @GameTest
    public void aPodSavedWithNoSwitchHasItsLampsOn(GameTestHelper helper) {
        Scene scene = scene(helper, 2);
        press(helper, scene);
        CompoundTag attachments = savedAttachments(helper, scene.pod());
        expect(helper, attachments.contains(SWITCH_KEY), "the switch was not saved: %s", attachments);
        attachments.remove(SWITCH_KEY);
        expectLamps(helper, "a pod of an older world", reload(helper, scene.pod(), attachments), PodLights.Lamps.ON, 9);
        helper.succeed();
    }

    @GameTest
    public void anUnreadableSwitchLeavesTheLampsOn(GameTestHelper helper) {
        Scene scene = scene(helper, 2);
        PodEntity pod = scene.pod();
        UnreadableChecks.makeUnreadable(pod, PodLights.SWITCH);
        UnreadableChecks.assertNoThrow(
                helper,
                "the pod light switch",
                Map.of("tick", () -> afterTick(pod), "press", () -> press(helper, scene)));
        afterTick(pod);
        expectLamps(helper, "an unreadable switch", pod, PodLights.Lamps.UNREADABLE, 9);
        expect(
                helper,
                pod.getAttached(PodLights.SWITCH) instanceof Versioned.Unreadable<PodLights.Switch>,
                "a press overwrote the unreadable switch");
        helper.succeed();
    }

    @GameTest
    public void noLineIsSaidAtTheSurface(GameTestHelper helper) {
        Scene scene = scene(helper, 2);
        press(helper, scene);
        helper.runAfterDelay(3, () -> {
            expect(helper, darkLines(scene.mock()) == 0, "the surface got the line on the dark");
            helper.succeed();
        });
    }

    /** The crossing is raised by hand: what a real one does to a pod is {@code BreachTest}'s to prove. */
    @GameTest
    public void lampsSwitchedOffOnTheSurfaceSayTheLineAtTheFirstLayer(GameTestHelper helper) {
        Scene scene = scene(helper, 2);
        expect(helper, scene.player().startRiding(scene.pod(), true, false), "the pilot should board");
        press(helper, scene);
        ServerLevel level = helper.getLevel();
        for (int crossing = 0; crossing < 2; crossing++) {
            BreachEvents.CROSSED.invoker().onCrossed(scene.player(), level, level, LayerChain.SURFACE, 1);
        }
        helper.runAfterDelay(3, () -> {
            expect(helper, darkLines(scene.mock()) == 1, "heard %s times, expected once", darkLines(scene.mock()));
            helper.succeed();
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void theLineOnTheDarkIsSaidOnceBelowTheSurfaceToEveryoneAboard(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos at = TestLayers.pos(1, 6300, 20, 6300);
        MockPlayer pilot = join(helper);
        MockPlayer mate = join(helper);
        CharterId charter = TestCharters.found(helper, level.getServer(), pilot.player());
        Scene[] made = {null};
        FarChunks.awaitEntityTicking(helper, level, at, () -> {
            // A Badger seats a navigator beside its pilot.
            PodEntity pod = TestEntities.create(PodRegistry.BADGER, level);
            pod.setPos(Vec3.atBottomCenterOf(at));
            pod.setNoGravity(true);
            level.addFreshEntity(pod);
            TestCleanups.onFinish(helper, pod::discard);
            PodComponents.register(pod, charter);
            PodComponents.install(pod, ComponentItems.mint(level.getServer(), ComponentTrack.LIGHTS, 2, charter));
            pilot.teleportTo(level, pod.position(), 0f, 0f);
            mate.teleportTo(level, pod.position(), 0f, 0f);
            expect(helper, pilot.player().startRiding(pod, true, false), "the pilot should board");
            expect(helper, mate.player().startRiding(pod, true, false), "the second should board");
            // The line goes to the presser's screen too, which the server sends only to a client that takes it.
            pilot.announceChannel(PodMovedPayload.TYPE);
            mate.announceChannel(PodMovedPayload.TYPE);
            made[0] = new Scene(pilot, pod);
        });
        helper.succeedWhen(() -> {
            if (made[0] == null) {
                throw failure(helper, "waiting for the pod in layer 1");
            }
            if (helper.getTick() % 2 == 0 && !ReadMarks.isRead(pilot.player(), PodLights.DARK_MARK)) {
                press(helper, made[0]);
                press(helper, made[0]);
                press(helper, made[0]);
                throw failure(helper, "waiting for the line to arrive");
            }
            expect(
                    helper,
                    darkLines(pilot) == 1 && darkLines(mate) == 1,
                    "each should hear it once: the pilot %s, the second %s",
                    darkLines(pilot),
                    darkLines(mate));
            expect(
                    helper,
                    onScreen(pilot) == 1 && onScreen(mate) == 0,
                    "the presser's screen alone should say it once: the presser %s, the second %s",
                    onScreen(pilot),
                    onScreen(mate));
        });
    }

    /** A pod of the player's charter with a lights part of {@code tier} (0 for none), and the player beside it. */
    private record Scene(MockPlayer mock, PodEntity pod) {
        ServerPlayer player() {
            return mock.player();
        }
    }

    private static Scene scene(GameTestHelper helper, int tier) {
        MockPlayer mock = join(helper);
        CharterId charter = TestCharters.found(helper, helper.getLevel().getServer(), mock.player());
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
        TestCleanups.onFinish(helper, pod::discard);
        PodComponents.register(pod, charter);
        if (tier > 0) {
            PodComponents.install(
                    pod, ComponentItems.mint(helper.getLevel().getServer(), ComponentTrack.LIGHTS, tier, charter));
        }
        mock.teleportTo((ServerLevel) pod.level(), pod.position().add(2, 0, 0), 0f, 0f);
        return new Scene(mock, pod);
    }

    private static MockPlayer join(GameTestHelper helper) {
        MockPlayer mock = MockPlayers.join(helper, "Lamp" + PLAYERS.incrementAndGet());
        TestCleanups.onFinish(helper, mock::leave);
        mock.player().setGameMode(GameType.SURVIVAL);
        return mock;
    }

    /** The screen's switch, pressed as the client does: it asks for the other of what the lamps do now. */
    private static void press(GameTestHelper helper, Scene scene) {
        press(
                helper,
                scene,
                PodLights.lamps(scene.pod()) == PodLights.Lamps.OFF
                        ? PodMenu.MenuButton.LIGHTS_ON
                        : PodMenu.MenuButton.LIGHTS_OFF);
    }

    /** {@code button} of the screen, pressed on the server's menu as a click on the client arrives. */
    private static void press(GameTestHelper helper, Scene scene, PodMenu.MenuButton button) {
        ServerPlayer player = scene.player();
        Optional<Component> refusal = PodMenu.open(player, scene.pod());
        expect(helper, refusal.isEmpty(), "the pod's crew should open its screen, was refused: %s", refusal);
        if (!(player.containerMenu instanceof PodMenu menu)) {
            throw failure(helper, "the pod screen should be open, %s is", player.containerMenu);
        }
        menu.clickMenuButton(player, button.id());
        player.closeContainer();
    }

    private static boolean switchedOff(PodEntity pod) {
        return Versioned.orThrow(pod, PodLights.SWITCH).off();
    }

    private static long darkLines(MockPlayer mock) {
        return mock.chatMessages().stream()
                .filter(line -> line.getContents() instanceof TranslatableContents words
                        && words.getKey().equals(FIRST_LINE))
                .count();
    }

    private static long onScreen(MockPlayer mock) {
        return mock.payloadsOf(PodMovedPayload.class).stream()
                .filter(sent -> sent.line().getContents() instanceof TranslatableContents words
                        && words.getKey().equals(FIRST_LINE))
                .count();
    }

    private static void afterTick(PodEntity pod) {
        PodEvents.AFTER_TICK.invoker().afterTick(pod);
    }

    /** The lamps' state, and the level of the light block in the pod's own column, 0 for none. */
    private static void expectLamps(
            GameTestHelper helper, String what, PodEntity pod, PodLights.Lamps lamps, int level) {
        afterTick(pod);
        PodLights.Lamps now = PodLights.lamps(pod);
        ServerLevel world = (ServerLevel) pod.level();
        BlockPos at = pod.blockPosition();
        List<Integer> found = BlockPos.betweenClosedStream(at.below(), at.above(3))
                .map(world::getBlockState)
                .filter(state -> state.is(Blocks.LIGHT))
                .map(state -> state.getValue(LightBlock.LEVEL))
                .toList();
        expect(
                helper,
                now == lamps && found.equals(level == 0 ? List.of() : List.of(level)),
                "%s: expected %s with light %s, got %s with %s",
                what,
                lamps,
                level,
                now,
                found);
        expect(helper, PodLights.isLit(pod) == level > 0, "%s: isLit says %s", what, PodLights.isLit(pod));
    }

    private static CompoundTag savedAttachments(GameTestHelper helper, Entity entity) {
        TagValueOutput output = TagValueOutput.createWithContext(
                ProblemReporter.DISCARDING, helper.getLevel().registryAccess());
        entity.saveWithoutId(output);
        return output.buildResult()
                .getCompound(ATTACHMENTS_KEY)
                .orElseThrow(() -> failure(helper, "the pod saved no attachments"));
    }

    /**
     * Saves {@code pod}, discards it and loads a new one from the data, with {@code attachments} in place of its own.
     */
    private static PodEntity reload(GameTestHelper helper, PodEntity pod, @Nullable CompoundTag attachments) {
        ServerLevel level = helper.getLevel();
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        pod.saveWithoutId(output);
        pod.discard();
        CompoundTag tag = output.buildResult();
        if (attachments != null) {
            tag.put(ATTACHMENTS_KEY, attachments);
        }
        Entity loaded = EntityType.create(
                        PodRegistry.POD,
                        TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag),
                        level,
                        EntitySpawnReason.LOAD)
                .orElseThrow(() -> failure(helper, "the saved pod did not load"));
        level.addFreshEntity(loaded);
        TestCleanups.onFinish(helper, loaded::discard);
        return (PodEntity) loaded;
    }
}
