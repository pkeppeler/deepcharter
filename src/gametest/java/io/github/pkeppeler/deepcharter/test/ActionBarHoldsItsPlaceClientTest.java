package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.ActionBarClearOfReadoutClientTest.COCKPIT_OFF;
import static io.github.pkeppeler.deepcharter.test.ActionBarClearOfReadoutClientTest.atEachSize;
import static io.github.pkeppeler.deepcharter.test.ActionBarClearOfReadoutClientTest.crowded;
import static io.github.pkeppeler.deepcharter.test.ActionBarClearOfReadoutClientTest.holdsItsPlace;
import static io.github.pkeppeler.deepcharter.test.ActionBarClearOfReadoutClientTest.mend;
import static io.github.pkeppeler.deepcharter.test.ActionBarClearOfReadoutClientTest.onFootUnderChat;
import static io.github.pkeppeler.deepcharter.test.ActionBarClearOfReadoutClientTest.operatorsSeat;

import io.github.pkeppeler.deepcharter.test.support.ClientPacks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.QuietTransmissions;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * More of #2557, on {@link ActionBarClearOfReadoutClientTest}'s dive: the line holds its place while the plate changes
 * and fades as vanilla's does, finds room beside a transmission and a popup, and stays clear of the plain readout, in
 * the operator's seat and on foot.
 */
public class ActionBarHoldsItsPlaceClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        ActionBarClearOfReadoutClientTest.onTheDive(context, singleplayer -> {
            List<String> problems = new ArrayList<>(holdsItsPlace(context, singleplayer));
            mend(singleplayer);
            try (var _ = QuietTransmissions.shown()) {
                problems.addAll(crowded(context));
            }
            mend(singleplayer);
            ClientPacks.enable(context, COCKPIT_OFF);
            try {
                problems.addAll(atEachSize(context, "plain"));
                mend(singleplayer);
            } finally {
                ClientPacks.disable(context, COCKPIT_OFF);
            }
            problems.addAll(operatorsSeat(context, singleplayer));
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().stopRiding());
            ClientWait.until(
                    context,
                    "the pilot on foot",
                    client -> ClientSession.player(client).getVehicle() == null);
            problems.addAll(context.computeOnClient(ActionBarClearOfReadoutClientTest::onFootProblems));
            problems.addAll(onFootUnderChat(context, singleplayer));
            return problems;
        });
    }
}
