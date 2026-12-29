package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;

public final class PodRegistry {
    /**
     * A drop of the lava that a cracked brick spits (#715). It is a warning, so it shows at every setting of the
     * particles, Minimal too. Only the client makes them.
     */
    public static final SimpleParticleType LAVA_SPIT = Registry.register(
            BuiltInRegistries.PARTICLE_TYPE,
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "lava_spit"),
            FabricParticleTypes.simple(true));

    /** Declared first: each registration below adds its chassis. */
    private static final Map<EntityType<?>, Chassis> CHASSIS = new HashMap<>();

    /** How far a rider hangs below its seat (the player's vehicle attachment), so a seat this high puts its rider's feet on the pod's floor. */
    private static final double SEAT_HEIGHT = 0.6;

    /**
     * A seated rider's feet, in model pixels up: its hips, 11.25 higher, rest on the cab's floor (#1683). The same as
     * {@code SEAT_FEET} in {@code tools/pod_concepts.py}, which places the seat bones.
     */
    private static final double SEAT_FEET = 2.5;

    /**
     * Seats are Java, not look data, because the server places passengers and a dedicated server has no models. Each
     * one is the {@code seat_*} bone of the chassis model, in blocks: the rider's feet sit at the bone's pivot,
     * {@link #SEAT_FEET} up, so its hips rest on the cab's floor, and far enough back that its legs end under the dash.
     * {@code PodSeatsClientTest} holds the two together; ADR 0040 and ADR 0127.
     */
    private static final List<Vec3> MOLE_SEATS = List.of(seat(0, 9));

    /** The pilot on the left and the navigator on the right, side by side in one wide cab (#1684). */
    private static final List<Vec3> PROSPECTOR_SEATS = List.of(seat(7.5, 10), seat(-7.5, 10));

    /**
     * Three abreast in one wide cab (#2164): the pilot on the left, the navigator on the right, as in a Prospector, and
     * the operator between them, each a rider's shoulders apart.
     */
    private static final List<Vec3> BADGER_SEATS = List.of(seat(16, 14), seat(-16, 14), seat(0, 14));

    /** Three abreast, as in a Badger, six pixels further forward: the hold takes the room behind them (#2550). */
    private static final List<Vec3> HAULER_SEATS = List.of(seat(16, 8), seat(-16, 8), seat(0, 8));

    /**
     * Two rows of two (#713): the pilot on the left and the navigator on the right, then the operator on the left and
     * the fitter on the right, further out, so that each looks past the outer side of the head before them. The first
     * row sits 2 pixels higher than in another pod, to see over the drill, and the second 6 more, over the rear tracks.
     */
    private static final List<Vec3> CRAWLER_SEATS = List.of(
            seat(8.5, 5).add(0, 2 / 16.0, 0),
            seat(-8.5, 5).add(0, 2 / 16.0, 0),
            seat(21, 20).add(0, 8 / 16.0, 0),
            seat(-21, 20).add(0, 8 / 16.0, 0));

    /** The tug's one pilot sits on its middle line, six pixels back, in an open tub (#1627). */
    private static final List<Vec3> TUG_SEATS = List.of(seat(0, 6));

    // The rider sits inside the cab. Updates every tick because pods move fast.
    public static final EntityType<PodEntity> POD = register(id("pod"), Chassis.MOLE, MOLE_SEATS);
    // The pilot and the navigator sit side by side.
    public static final EntityType<PodEntity> PROSPECTOR =
            register(id("prospector"), Chassis.PROSPECTOR, PROSPECTOR_SEATS);
    // The pilot, the navigator and the operator sit three abreast.
    public static final EntityType<PodEntity> BADGER = register(id("badger"), Chassis.BADGER, BADGER_SEATS);
    // The Badger's three seats, and a longer hold behind them (#2550).
    public static final EntityType<PodEntity> HAULER = register(id("hauler"), Chassis.HAULER, HAULER_SEATS);
    // Four seats in two rows (#713).
    public static final EntityType<PodEntity> CRAWLER = register(id("crawler"), Chassis.CRAWLER, CRAWLER_SEATS);
    // One pilot, no drill: bought at the hangar console to tow a wreck home (#1627).
    public static final EntityType<PodEntity> TUG = register(id("rescue_tug"), Chassis.TUG, TUG_SEATS);

    /**
     * Used on one pod and then another by a person on foot, it hooks the first to tow the second; used on a towed pod
     * it takes the cable off (see {@link PodTowing}).
     */
    public static final Item TOW_CABLE = towCable();

    private PodRegistry() {}

    /**
     * Registers a pod entity type for {@code chassis}, with one seat offset for each of its seats, the pilot's first (rider offsets from the
     * pod's feet: they depend on the model, so they are per chassis and cannot be derived). The two chassis the game ships are registered
     * above; this is public only so that a test mod can register an odd-sized one (see {@code OddPods} in the gametest source set) before
     * the registry freezes.
     */
    public static EntityType<PodEntity> register(Identifier id, Chassis chassis, List<Vec3> seats) {
        if (seats.size() != chassis.seats()) {
            throw new IllegalArgumentException(
                    "the chassis " + chassis.id() + " has " + chassis.seats() + " seats and the seat offsets " + seats);
        }
        ResourceKey<EntityType<?>> key = ResourceKey.create(Registries.ENTITY_TYPE, id);
        EntityType<PodEntity> type = Registry.register(
                BuiltInRegistries.ENTITY_TYPE,
                key,
                EntityType.Builder.<PodEntity>of(PodEntity::new, MobCategory.MISC)
                        .sized(chassis.width(), chassis.height())
                        .passengerAttachments(seats.toArray(Vec3[]::new))
                        .fireImmune()
                        .clientTrackingRange(10)
                        .updateInterval(1)
                        .build(key));
        CHASSIS.put(type, chassis);
        return type;
    }

    /** Every chassis registered, shipped or not. */
    public static List<Chassis> chassis() {
        return List.copyOf(CHASSIS.values());
    }

    /** The chassis of the pods of {@code type}; a type that is no pod's throws. */
    public static Chassis chassisOf(EntityType<?> type) {
        Chassis chassis = CHASSIS.get(type);
        if (chassis == null) {
            throw new IllegalArgumentException("not a pod entity type: " + type);
        }
        return chassis;
    }

    /** The entity type of the pods of {@code chassis}; a chassis with none is a bug, so it throws. */
    public static EntityType<PodEntity> typeOf(Chassis chassis) {
        for (Map.Entry<EntityType<?>, Chassis> entry : CHASSIS.entrySet()) {
            if (entry.getValue().equals(chassis)) {
                @SuppressWarnings("unchecked")
                EntityType<PodEntity> type = (EntityType<PodEntity>) entry.getKey();
                return type;
            }
        }
        throw new IllegalArgumentException("no pod entity type for the chassis " + chassis.id());
    }

    /**
     * The seat whose bone pivot is at {@code x} and {@code z} pixels in the model, which faces -z: a passenger
     * attachment, in blocks, facing +z.
     */
    private static Vec3 seat(double x, double z) {
        return new Vec3(x / 16, SEAT_FEET / 16 + SEAT_HEIGHT, -z / 16);
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }

    private static Item towCable() {
        ResourceKey<Item> key =
                ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "tow_cable"));
        return Registry.register(
                BuiltInRegistries.ITEM,
                key,
                new TowCableItem(new Item.Properties().setId(key).stacksTo(1)));
    }

    public static void register() {
        // Touching this class registers the entity type. Load the data class too, so that the
        // synced data ids are assigned at startup, the same way on both sides.
        PodData.init();
    }
}
