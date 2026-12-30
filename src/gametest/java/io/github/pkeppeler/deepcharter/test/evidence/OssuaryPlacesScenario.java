package io.github.pkeppeler.deepcharter.test.evidence;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * Evidence scenario "ossuary-places" (#2813): the Rib Vaults and the great furnace of layer 7 by one pod's lamp and no
 * other light, from outside and from the cab. {@link OssuaryLooksScenario} has every look of every place and takes
 * several times as long.
 */
public class OssuaryPlacesScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "ossuary-places";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        OssuaryLooksScenario.inTheLayer(
                context,
                OssuaryLooksScenario.PLACES_DISTANCE,
                world -> OssuaryLooksScenario.places(this, context, world));
    }
}
