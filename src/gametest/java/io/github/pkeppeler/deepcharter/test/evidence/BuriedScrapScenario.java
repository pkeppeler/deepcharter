package io.github.pkeppeler.deepcharter.test.evidence;

import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * Evidence scenario "buried-scrap" for #1959 (mechanics.md, Metal from the dig): a lit wall of layer 1's rock in its
 * top zone and in its middle, with Ironium and Bronzium set in it, shot first with plain rock between them (as on main,
 * which has no buried scrap) and then with buried scrap there ({@link TextureTestWorld#buildScrapWalls}); then buried
 * scrap in every host rock, side by side ({@link TextureTestWorld#buildScrapHostSheet}).
 */
public class BuriedScrapScenario extends EvidenceScenario {
    private static final List<TextureTestWorld.Variant> BEFORE = List.of(new TextureTestWorld.Variant("before", null));
    private static final List<TextureTestWorld.Variant> AFTER = List.of(new TextureTestWorld.Variant("after", null));

    @Override
    protected String name() {
        return "buried-scrap";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        TextureTestWorld.open(
                context,
                still -> {
                    screenshot(context, still);
                    frame(context);
                },
                world -> {
                    world.buildScrapWalls(false);
                    world.eachVariant(BEFORE, world::scrapWalls);
                    world.buildScrapWalls(true);
                    world.eachVariant(AFTER, world::scrapWalls);
                    world.buildScrapHostSheet();
                    world.eachVariant(AFTER, world::scrapHostSheet);
                });
    }
}
