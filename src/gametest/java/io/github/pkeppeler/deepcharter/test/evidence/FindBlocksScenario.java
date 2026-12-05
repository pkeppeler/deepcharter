package io.github.pkeppeler.deepcharter.test.evidence;

import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * Evidence scenario "find-blocks" for #1659 (docs/design/ores.md, Find blocks): each find block close up in a wall of
 * its own layer's rock, between the two ores of that layer whose colours sit nearest it, by lamplight
 * ({@link TextureTestWorld#buildFindWalls}).
 */
public class FindBlocksScenario extends EvidenceScenario {
    /** The one variant: the mod as it ships, with no test pack on. */
    private static final List<TextureTestWorld.Variant> VARIANTS = List.of(new TextureTestWorld.Variant("finds", null));

    @Override
    protected String name() {
        return "find-blocks";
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
                    world.buildFindWalls();
                    world.eachVariant(VARIANTS, world::findWalls);
                });
    }
}
