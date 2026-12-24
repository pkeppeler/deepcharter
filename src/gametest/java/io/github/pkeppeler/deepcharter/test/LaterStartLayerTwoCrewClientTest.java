package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.start.Stage;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;

/** {@code /deepcharter start layer_2} by four players, with one more who joins afterwards. */
public class LaterStartLayerTwoCrewClientTest extends LaterStartCases implements FabricClientGameTest {
    public LaterStartLayerTwoCrewClientTest() {
        super(Stage.LAYER_2, 4);
    }

    @Override
    Optional<String> nextStep() {
        return Optional.of("handbook/first_breach/breach_workings");
    }

    @Override
    List<Building> awake() {
        return List.of(Building.PAY_OFFICE, Building.BRICKWORKS);
    }

    @Override
    int foot() {
        return CampaignBands.layer(1).minY() + CampaignBands.crustRows();
    }

    @Override
    List<Integer> outposts() {
        return List.of(1);
    }
}
