package io.github.pkeppeler.deepcharter.client.creature;

import io.github.pkeppeler.deepcharter.client.creature.undertow.UndertowScope;
import io.github.pkeppeler.deepcharter.client.creature.undertow.UndertowSilt;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.scab.Scab;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.renderer.entity.NoopRenderer;

public final class CreatureClientRegistry {
    private CreatureClientRegistry() {}

    // Fabric deprecated EntityRendererRegistry; vanilla EntityRenderers.register is private
    @SuppressWarnings("deprecation")
    public static void register() {
        EntityRendererRegistry.register(CreatureRegistry.LAMPLESS_FIGURE, LamplessFigureRenderer::new);
        EntityRendererRegistry.register(CreatureRegistry.DRIFTER, DrifterRenderer::new);
        EntityRendererRegistry.register(CreatureRegistry.TALLY, TallyRenderer::new);
        EntityRendererRegistry.register(CreatureRegistry.LIMPET, LimpetRenderer::new);
        EntityRendererRegistry.register(CreatureRegistry.LISTENER, ListenerRenderer::new);
        // No model until the user has picked its look (#931): it shows by the embers it sheds.
        EntityRendererRegistry.register(Scab.TYPE, NoopRenderer::new);
        SporeGasParticles.register();
        DrifterPuffs.register();
        UndertowSilt.register();
        UndertowScope.init();
    }
}
