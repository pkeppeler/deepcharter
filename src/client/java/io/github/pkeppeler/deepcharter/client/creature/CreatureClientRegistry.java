package io.github.pkeppeler.deepcharter.client.creature;

import io.github.pkeppeler.deepcharter.client.creature.machine.RecoveryUnitRenderer;
import io.github.pkeppeler.deepcharter.client.creature.machine.WardenRenderer;
import io.github.pkeppeler.deepcharter.client.creature.undertow.UndertowScope;
import io.github.pkeppeler.deepcharter.client.creature.undertow.UndertowSilt;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;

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
        EntityRendererRegistry.register(CreatureRegistry.RECOVERY_UNIT, RecoveryUnitRenderer::new);
        EntityRendererRegistry.register(CreatureRegistry.WARDEN, WardenRenderer::new);
        EntityRendererRegistry.register(CreatureRegistry.GREAT_LISTENER, GreatListenerRenderer::new);
        GreatListenerRings.register();
        SporeGasParticles.register();
        DrifterPuffs.register();
        UndertowSilt.register();
        UndertowScope.init();
    }
}
