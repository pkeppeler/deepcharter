package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.inTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntitySpawnReason;
import org.slf4j.LoggerFactory;

public class TmpBayTest {
    @GameTest(maxTicks = MAX_TICKS)
    public void bayCapacity(GameTestHelper helper) {
        inTheHangar(helper, before -> {
            var level = server(helper).overworld();
            var anchor = Colony.anchor(server(helper), ColonyAnchor.HANGAR).orElseThrow();
            List<String> spots = new ArrayList<>();
            while (true) {
                var slot = Hangar.freeSlot(level, anchor, Chassis.MOLE);
                if (slot.isEmpty()) {
                    break;
                }
                PodEntity pod = PodRegistry.POD.create(level, EntitySpawnReason.TRIGGERED);
                pod.setPos(slot.get());
                level.addFreshEntity(pod);
                spots.add(slot.get().subtract(anchor.getX() + 0.5, anchor.getY(), anchor.getZ() + 0.5).toString());
            }
            LoggerFactory.getLogger("tmpbay").info("[tmpbay] free {} {}", spots.size(), spots);
            helper.succeed();
        });
    }
}
