package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.fuel.CoolantPump;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;

/**
 * Client GameTest for the cells a coolant canister quenches (#1888). The fuel pump's tip for LOAD COOLANT and the
 * handbook's page on the hull's defences quote {@link PodCoolantTuning#quenchesPerCanister}, as the upgrade note does:
 * each is a line whose argument is the tuned number and whose lang text holds a slot for it, never a number typed in,
 * so a retune cannot leave the text behind.
 */
public class CoolantCellsTextClientTest implements FabricClientGameTest {
    private static final Identifier STAYING_SAFE = Identifier.fromNamespaceAndPath("deepcharter", "staying_safe");

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        List<String> problems = context.computeOnClient(client -> {
            List<String> found = new ArrayList<>();
            check(
                    found,
                    "the pump's coolant tip",
                    TerminalWares.about(TerminalTypes.FUEL_PUMP, FuelPump.ware(CoolantPump.LOAD)));
            check(found, "the handbook's hull defences page", HandbookScreen.chapterText(STAYING_SAFE, 4));
            return found;
        });
        if (!problems.isEmpty()) {
            throw new AssertionError(String.join("\n", problems));
        }
    }

    private static void check(List<String> found, String what, Component text) {
        int cells = PodCoolantTuning.DEFAULT.quenchesPerCanister();
        if (!(text.getContents() instanceof TranslatableContents contents)) {
            found.add(what + " is not a lang line: " + text.getString());
            return;
        }
        if (!Arrays.asList(contents.getArgs()).contains(cells)) {
            found.add(what + " (" + contents.getKey() + ") does not quote quenchesPerCanister " + cells + ": args "
                    + Arrays.toString(contents.getArgs()));
        }
        String template = Language.getInstance().getOrDefault(contents.getKey());
        if (!template.contains("%s")
                || template.contains(" " + cells + " lava")
                || template.contains(cells + " cells")) {
            found.add(what + " (" + contents.getKey() + ") types the number in instead of a slot for it: " + template);
        }
        if (!text.getString().contains(cells + " ")) {
            found.add(what + " does not read the " + cells + " cells: " + text.getString());
        }
    }
}
