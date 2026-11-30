package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.PARTS;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.act;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.balance;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.charterOf;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.clearFloor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.console;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.deposit;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.expectDone;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.expectRefused;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.give;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.inTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.madeSince;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.repairTheConsole;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.withFreshWorld;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTug;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #1627, the rescue tug at the hangar (ADR 0128): it is bought at the console for its price and
 * holds no Mole place, and it is used up when it docks back in the bay, the wreck it towed coming off the cable there.
 * {@link RescueTugTest} has the tug's own rules.
 */
public class RescueTugHangarTest {
    /** Ticks a tug that has not left the bay is watched, to show it does not dock. */
    private static final int STAY_TICKS = 30;
    /** Ticks a launched tug back in the bay has to dock. */
    private static final int DOCK_TICKS = 40;

    @GameTest(maxTicks = MAX_TICKS)
    public void aMemberBuysATugForItsPriceAndItHoldsNoPlace(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    repairTheConsole(helper);
                    MockPlayer buyer = member(helper, "TugBuyer");
                    BlockPos console = console(helper, buyer);
                    long price = HangarTuning.DEFAULT.tugPrice();
                    long start = balance(helper, buyer);
                    if (start >= price) {
                        expect(
                                helper,
                                Charters.spend(
                                                server(helper),
                                                charterOf(helper, buyer).id(),
                                                start - price + 1)
                                        .isEmpty(),
                                "emptying the account to a dollar short should work");
                    } else {
                        deposit(helper, buyer, price - 1 - start);
                    }
                    expectRefused(helper, act(buyer.player(), console, HangarTerminal.BUY_TUG), "a tug a dollar short");
                    deposit(helper, buyer, 1);
                    expectDone(helper, act(buyer.player(), console, HangarTerminal.BUY_TUG), "buying a tug");
                    List<PodEntity> made = madeSince(helper, before);
                    expect(
                            helper,
                            made.size() == 1 && made.getFirst().getType() == PodRegistry.TUG,
                            "the purchase makes one tug in the bay, made %s",
                            made);
                    PodEntity tug = made.getFirst();
                    expect(
                            helper,
                            PodComponents.registration(tug)
                                    .map(registration -> registration
                                            .owner()
                                            .equals(charterOf(helper, buyer).id()))
                                    .orElse(false),
                            "the tug is the buyer's charter's");
                    expect(
                            helper,
                            tug.fuel() == PodTuning.DEFAULT.shell().fullFuel() && !PodTug.launched(tug),
                            "a bought tug is full and has not left the bay, has %s%%",
                            tug.fuel());
                    expect(
                            helper,
                            balance(helper, buyer) == 0,
                            "the tug cost $%s, %s is left",
                            price,
                            balance(helper, buyer));
                    HangarData data = HangarData.readable(server(helper))
                            .orElseThrow(() -> failure(helper, "the hangar data is unreadable"));
                    expect(
                            helper,
                            data.slotOf(buyer.player().getUUID()).isEmpty()
                                    && data.slotHolding(tug.getUUID()).isEmpty()
                                    && !data.held(charterOf(helper, buyer).id()).contains(tug.getUUID()),
                            "a tug holds no Mole place and is no pod of the charter's count");
                    PARTS.forEach(part -> give(buyer.player(), part, 1));
                    expectDone(
                            helper,
                            act(buyer.player(), console, HangarTerminal.ASSEMBLE_MOLE),
                            "assembling a Mole beside a tug");
                    expect(
                            helper,
                            TerminalWares.of(HangarTerminal.TYPE).stream()
                                    .anyMatch(ware -> ware.action().equals(HangarTerminal.BUY_TUG)),
                            "the console sells the tug as a ware, with its line");
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + STAY_TICKS + DOCK_TICKS + 40)
    public void aTugThatComesHomeDocksAndIsUsedUpAndLetsTheWreckGo(GameTestHelper helper) {
        ServerLevel level = server(helper).overworld();
        BlockPos anchor = Colony.anchor(server(helper), ColonyAnchor.HANGAR)
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
        PodEntity[] pods = {null, null};
        int[] age = {0};
        FarChunks.awaitEntityTicking(helper, level, anchor, () -> {
            Vec3 slot = Hangar.freeSlot(level, anchor, Chassis.TUG)
                    .orElseThrow(() -> failure(helper, "the bay has no free place for a tug"));
            pods[0] = TestEntities.create(PodRegistry.TUG, level);
            pods[0].setPos(slot);
            level.addFreshEntity(pods[0]);
            pods[1] = TestEntities.create(PodRegistry.POD, level);
            pods[1].setPos(slot.add(0, 3, 0));
            level.addFreshEntity(pods[1]);
            pods[1].damageHull(pods[1].maxHull());
            PodTowing.attach(pods[0], pods[1]);
        });
        TestTicks.each(helper, () -> {
            PodEntity tug = pods[0];
            PodEntity wreck = pods[1];
            if (tug == null) {
                return;
            }
            try {
                age[0]++;
                if (age[0] < STAY_TICKS) {
                    expect(helper, !tug.isRemoved(), "a tug that never left the bay must not dock");
                    return;
                }
                if (age[0] == STAY_TICKS) {
                    // As if it had flown down a shaft and back: the hangar marks a tug out of the bay.
                    PodTug.markLaunched(tug);
                    return;
                }
                if (!tug.isRemoved()) {
                    expect(helper, age[0] < STAY_TICKS + DOCK_TICKS, "a launched tug on the bay's floor should dock");
                    return;
                }
                expect(helper, !PodTowing.isTowed(wreck), "the wreck comes off the cable when the tug docks");
                expect(helper, !wreck.isRemoved(), "the wreck stays in the bay to be restored or scrapped");
                wreck.discard();
                helper.succeed();
            } catch (RuntimeException failed) {
                tug.discard();
                wreck.discard();
                throw failed;
            }
        });
    }
}
