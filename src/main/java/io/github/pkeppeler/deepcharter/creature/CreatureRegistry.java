package io.github.pkeppeler.deepcharter.creature;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerBody;
import io.github.pkeppeler.deepcharter.creature.listener.Listener;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnit;
import io.github.pkeppeler.deepcharter.creature.warden.Warden;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

public final class CreatureRegistry {
    private static final ResourceKey<EntityType<?>> LAMPLESS_FIGURE_KEY = ResourceKey.create(
            Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "lampless_figure"));

    /** A Retained (ADR 0046). A monster for the game's spawner, which the layer biomes list; it never attacks. Not saved, so there is nothing to version. */
    public static final EntityType<LamplessFigure> LAMPLESS_FIGURE = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            LAMPLESS_FIGURE_KEY,
            EntityType.Builder.<LamplessFigure>of(LamplessFigure::new, MobCategory.MONSTER)
                    .sized(0.6f, 1.95f)
                    .noSave()
                    .fireImmune()
                    .clientTrackingRange(8)
                    .build(LAMPLESS_FIGURE_KEY));

    private static final ResourceKey<EntityType<?>> DRIFTER_KEY =
            ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "drifter"));

    /**
     * A Drifter (#973): a pod-sized spore bladder. The game's spawner never makes one: {@link Drifters} places them, in
     * the biomes of the {@link Drifters#FUNGAL_HOLLOWS} tag. Not saved, so there is nothing to version. The sonar's
     * cave tag ({@code SonarTags.CAVE_ECHOING}) names it: a ping reads it as empty cave, and the passive listener hears
     * it move (#1028). The size here is the room a placement needs, whatever the form; the box a drifter has is its
     * form's ({@link DrifterTuning.Body}).
     */
    public static final EntityType<Drifter> DRIFTER = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            DRIFTER_KEY,
            EntityType.Builder.<Drifter>of(Drifter::new, MobCategory.MONSTER)
                    .sized(2.0f, 2.0f)
                    .noSave()
                    .fireImmune()
                    .clientTrackingRange(10)
                    .build(DRIFTER_KEY));

    private static final ResourceKey<EntityType<?>> TALLY_KEY =
            ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "tally"));

    /** A Tally (#917). Made by {@link Tallies}, never by the game's spawner, and not saved, so there is nothing to version. */
    public static final EntityType<Tally> TALLY = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            TALLY_KEY,
            EntityType.Builder.<Tally>of(Tally::new, MobCategory.MONSTER)
                    .sized(0.5f, 0.4f)
                    .notInPeaceful()
                    .noSave()
                    .fireImmune()
                    .clientTrackingRange(8)
                    .build(TALLY_KEY));

    private static final ResourceKey<EntityType<?>> LIMPET_KEY =
            ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "limpet"));

    /**
     * A limpet (#921). Made by {@link Limpets}, never by the game's spawner, and not saved: what it is sealed on
     * remembers it. The sonar's echo tag names it: one that swims is something that moved, and one on a hull or on the
     * rock an ore's return.
     */
    public static final EntityType<Limpet> LIMPET = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            LIMPET_KEY,
            EntityType.Builder.<Limpet>of(Limpet::new, MobCategory.MONSTER)
                    .sized(0.7f, 0.5f)
                    .notInPeaceful()
                    .noSave()
                    .fireImmune()
                    .clientTrackingRange(8)
                    .build(LIMPET_KEY));

    private static final ResourceKey<EntityType<?>> LISTENER_KEY =
            ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "listener"));

    /**
     * A Listener (#928). Made by {@code Listeners}, never by the game's spawner, and not saved: the world's seed says
     * where each stands. The sonar's echo tag names it: an ore's return while it is still, else something that moved.
     * It is tracked for 80 blocks, beyond which one may be put in its place in plain sight.
     */
    public static final EntityType<Listener> LISTENER = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            LISTENER_KEY,
            EntityType.Builder.<Listener>of(Listener::new, MobCategory.MONSTER)
                    .sized(0.9f, 1.9f)
                    .notInPeaceful()
                    .noSave()
                    .fireImmune()
                    .clientTrackingRange(5)
                    .build(LISTENER_KEY));

    private static final ResourceKey<EntityType<?>> RECOVERY_UNIT_KEY = ResourceKey.create(
            Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "recovery_unit"));

    /**
     * A Recovery unit (#930). Made by {@code RecoveryUnits}, never by the game's spawner, and not saved: the pod it
     * held is free, with all its ore. The sonar's ore tag names it: a Company machine echoes as what was sold.
     */
    public static final EntityType<RecoveryUnit> RECOVERY_UNIT = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            RECOVERY_UNIT_KEY,
            EntityType.Builder.<RecoveryUnit>of(RecoveryUnit::new, MobCategory.MONSTER)
                    .sized(0.9f, 0.7f)
                    .notInPeaceful()
                    .noSave()
                    .fireImmune()
                    .clientTrackingRange(8)
                    .build(RECOVERY_UNIT_KEY));

    private static final ResourceKey<EntityType<?>> WARDEN_KEY =
            ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "warden"));

    /**
     * A warden of Checkpoint (#930), a presence that harms nobody and that nothing harms. Not saved: {@code Wardens}
     * puts it at its post as the ground loads.
     */
    public static final EntityType<Warden> WARDEN = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            WARDEN_KEY,
            EntityType.Builder.<Warden>of(Warden::new, MobCategory.MISC)
                    .sized(0.8f, 3f)
                    .eyeHeight(2.7f)
                    .noSave()
                    .fireImmune()
                    .clientTrackingRange(5)
                    .build(WARDEN_KEY));

    private static final ResourceKey<EntityType<?>> GREAT_LISTENER_KEY = ResourceKey.create(
            Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "great_listener"));

    /**
     * The Great Listener's body (#929), which only shows what it does ({@link GreatListenerBody}). Not saved: the
     * world knows where its lair is and whether it is awake. No sonar tag names it: its nodes are what a ping marks. It
     * is sent for 160 blocks, or as far as the player sees if that is less.
     */
    public static final EntityType<GreatListenerBody> GREAT_LISTENER = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            GREAT_LISTENER_KEY,
            EntityType.Builder.<GreatListenerBody>of(GreatListenerBody::new, MobCategory.MISC)
                    .sized(0.5f, 0.5f)
                    .noSave()
                    .fireImmune()
                    .noSummon()
                    .clientTrackingRange(10)
                    .updateInterval(Integer.MAX_VALUE)
                    .build(GREAT_LISTENER_KEY));

    /** Ticks for which one {@link #SPORE_GAS} shows the edge of the gas: a cloud sends the next as it ends. */
    public static final int SPORE_GAS_TICKS = 10;

    /**
     * The edge of a cloud of spore gas (#1212), sent to its middle with the blocks it reaches as the x of its speed. It
     * draws nothing itself: the client strews {@link #SPORE_MOTE}s round it.
     */
    public static final SimpleParticleType SPORE_GAS = particle("spore_gas");

    /** A lit mote of the gas's edge. No biome scatters it, so whoever sees one is by a burst Drifter. */
    public static final SimpleParticleType SPORE_MOTE = particle("spore_mote");

    /** A speck of what a spore sac breathes out (#1205): it harms nothing. Only the client makes one. */
    public static final SimpleParticleType SPORE_PUFF = particle("spore_puff");

    /**
     * A mote of the silt that goes with the Undertow's water (#922). It says where the water goes, so it shows at every
     * setting of the particles, Minimal too. Only the client makes one.
     */
    public static final SimpleParticleType SILT = Registry.register(
            BuiltInRegistries.PARTICLE_TYPE,
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "silt"),
            FabricParticleTypes.simple(true));

    private static SimpleParticleType particle(String name) {
        return Registry.register(
                BuiltInRegistries.PARTICLE_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, name),
                FabricParticleTypes.simple());
    }

    private CreatureRegistry() {}

    public static void register() {
        LamplessFigure.init();
        FabricDefaultAttributeRegistry.register(LAMPLESS_FIGURE, LamplessFigure.attributes());
        Drifter.init();
        FabricDefaultAttributeRegistry.register(DRIFTER, Drifter.attributes());
        Tally.init();
        FabricDefaultAttributeRegistry.register(TALLY, Tally.attributes());
        Limpet.init();
        FabricDefaultAttributeRegistry.register(LIMPET, Limpet.attributes());
        Listener.init();
        FabricDefaultAttributeRegistry.register(LISTENER, Listener.attributes());
        RecoveryUnit.init();
        FabricDefaultAttributeRegistry.register(RECOVERY_UNIT, RecoveryUnit.attributes());
        Warden.init();
        GreatListenerBody.init();
    }
}
