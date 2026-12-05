package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.mojang.serialization.Dynamic;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestAttachments;
import io.github.pkeppeler.deepcharter.test.support.TestAttachments.Example;
import io.github.pkeppeler.deepcharter.test.support.TestAttachments.Other;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Objects;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import org.jspecify.annotations.Nullable;

/** Server GameTests for the versioned pod attachment pattern: defaults, save/load, unreadable versions and a breach crossing. */
public class PodAttachmentTest {
    private static final String ATTACHMENTS_KEY = "fabric:attachments";
    /** Ticks the pod needs, once its chunk ticks, to fall through the shaft and cross. */
    private static final int CROSSING_TICKS = 200;

    @GameTest
    public void aNewPodHasTheDefaultAttachment(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        try {
            if (!Versioned.orThrow(pod, TestAttachments.EXAMPLE).equals(Example.DEFAULT)) {
                throw failure(helper, "a new pod should carry %s", Example.DEFAULT);
            }
            helper.succeed();
        } finally {
            pod.discard();
        }
    }

    @GameTest
    public void theAttachmentSurvivesSaveAndLoad(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        Versioned.modifyOrThrow(pod, TestAttachments.EXAMPLE, example -> new Example(42));
        Entity loaded = reload(helper, pod, null);
        try {
            if (!new Example(42).equals(Versioned.orThrow(loaded, TestAttachments.EXAMPLE))) {
                throw failure(
                        helper,
                        "the attachment did not survive save and load, got %s",
                        loaded.getAttached(TestAttachments.EXAMPLE));
            }
            helper.succeed();
        } finally {
            loaded.discard();
        }
    }

    /**
     * The real load path. Fabric skips a saved attachment entry that fails to decode, and the next save
     * omits it, so a bad entry must not fail: it must load as Unreadable, leave the valid attachment
     * intact, fail loud when a feature reads it, and be written back unchanged.
     */
    @GameTest
    public void anUnreadableVersionLoadsKeepsItsDataAndCostsOtherAttachmentsNothing(GameTestHelper helper) {
        String exampleKey = TestAttachments.EXAMPLE.identifier().toString();
        String otherKey = TestAttachments.OTHER.identifier().toString();
        CompoundTag future = new CompoundTag();
        future.putInt("version", 99);
        future.putInt("counter", 5);
        future.putString("added-in-v99", "kept");
        CompoundTag other = new CompoundTag();
        other.putInt("version", TestAttachments.VERSION);
        other.putString("text", "hi");
        CompoundTag attachments = new CompoundTag();
        attachments.put(exampleKey, future);
        attachments.put(otherKey, other);

        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        Entity loaded = reload(helper, pod, attachments);
        try {
            if (!new Other("hi").equals(Versioned.orThrow(loaded, TestAttachments.OTHER))) {
                throw failure(helper, "the valid attachment was lost: %s", loaded.getAttached(TestAttachments.OTHER));
            }
            if (!(loaded.getAttached(TestAttachments.EXAMPLE) instanceof Versioned.Unreadable<Example> unreadable)) {
                throw failure(
                        helper,
                        "version 99 should load as Unreadable, got %s",
                        loaded.getAttached(TestAttachments.EXAMPLE));
            }
            if (!"99".equals(unreadable.version())) {
                throw failure(helper, "the unreadable value should report version 99, got %s", unreadable.version());
            }
            try {
                Versioned.orThrow(loaded, TestAttachments.EXAMPLE);
                throw failure(helper, "reading an unreadable attachment must fail loud");
            } catch (IllegalStateException expected) {
                if (!String.valueOf(expected.getMessage()).contains(exampleKey)
                        || !String.valueOf(expected.getMessage()).contains("99")) {
                    throw failure(
                            helper,
                            "the failure should name the attachment and version, got: %s",
                            expected.getMessage());
                }
            }
            try {
                Versioned.modifyOrThrow(loaded, TestAttachments.EXAMPLE, example -> new Example(1));
                throw failure(helper, "modifying an unreadable attachment must fail rather than overwrite it");
            } catch (IllegalStateException expected) {
                // Expected.
            }

            CompoundTag saved = savedAttachments(helper, loaded);
            if (!future.equals(Objects.requireNonNull(saved.get(exampleKey), "saved.get(exampleKey) is absent"))) {
                throw failure(helper, "the unreadable data was not written back unchanged: %s", saved.get(exampleKey));
            }
            if (!other.equals(Objects.requireNonNull(saved.get(otherKey), "saved.get(otherKey) is absent"))) {
                throw failure(helper, "the valid attachment was not saved intact: %s", saved.get(otherKey));
            }
            helper.succeed();
        } finally {
            loaded.discard();
        }
    }

    /**
     * A removed attachment type (ADR 0104): a pod saved with the Company recovery's clock, {@code
     * deepcharter:company_recovery}, loads, keeps its other attachments, and is saved without the clock. Fabric skips an
     * entry whose type is not registered and keeps the rest of the map, so the retired id needs no reader.
     */
    @GameTest
    public void aRetiredCompanyRecoveryClockLoadsAndIsDroppedOnSave(GameTestHelper helper) {
        String retiredKey = "deepcharter:company_recovery";
        String otherKey = TestAttachments.OTHER.identifier().toString();
        // The clock exactly as version 1 saved it: the game time the wait began.
        CompoundTag clock = new CompoundTag();
        clock.putInt("version", 1);
        clock.putLong("since", 123_456L);
        CompoundTag other = new CompoundTag();
        other.putInt("version", TestAttachments.VERSION);
        other.putString("text", "kept");
        CompoundTag attachments = new CompoundTag();
        attachments.put(retiredKey, clock);
        attachments.put(otherKey, other);

        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        Entity loaded = reload(helper, pod, attachments);
        try {
            if (!new Other("kept").equals(Versioned.orThrow(loaded, TestAttachments.OTHER))) {
                throw failure(
                        helper,
                        "the retired clock cost the pod its other attachment: %s",
                        loaded.getAttached(TestAttachments.OTHER));
            }
            CompoundTag saved = savedAttachments(helper, loaded);
            if (saved.contains(retiredKey)) {
                throw failure(helper, "the retired clock was written back: %s", saved.get(retiredKey));
            }
            if (!other.equals(Objects.requireNonNull(saved.get(otherKey), "saved.get(otherKey) is absent"))) {
                throw failure(helper, "the other attachment was not saved intact: %s", saved.get(otherKey));
            }
            helper.succeed();
        } finally {
            loaded.discard();
        }
    }

    @GameTest
    public void theDiskCodecNeverFails(GameTestHelper helper) {
        CompoundTag noVersion = new CompoundTag();
        noVersion.putInt("counter", 1);
        CompoundTag badBody = new CompoundTag();
        badBody.putInt("version", TestAttachments.VERSION);
        badBody.putString("counter", "not a number");
        CompoundTag current = new CompoundTag();
        current.putInt("version", TestAttachments.VERSION);
        current.putInt("counter", 3);
        var codec = Objects.requireNonNull(
                TestAttachments.EXAMPLE.persistenceCodec(), "the example attachment is persistent");
        for (CompoundTag bad : new CompoundTag[] {noVersion, badBody}) {
            Versioned<Example> read = codec.parse(NbtOps.INSTANCE, bad).getOrThrow();
            if (!(read instanceof Versioned.Unreadable<Example> unreadable) || !bad.equals(unreadable.raw())) {
                throw failure(helper, "%s should decode to Unreadable holding it, got %s", bad, read);
            }
            if (!bad.equals(codec.encodeStart(NbtOps.INSTANCE, read).getOrThrow())) {
                throw failure(helper, "%s was not re-encoded unchanged", bad);
            }
        }
        if (!Versioned.of(new Example(3))
                .equals(codec.parse(new Dynamic<>(NbtOps.INSTANCE, current)).getOrThrow())) {
            throw failure(helper, "the current version should decode");
        }
        helper.succeed();
    }

    @GameTest
    public void theWireCarriesAnUnreadableValueAsAMarkerAndRefusesAForeignVersion(GameTestHelper helper) {
        var codec = Versioned.streamCodec(TestAttachments.VERSION, Example.STREAM);
        ByteBuf buf = Unpooled.buffer();
        codec.encode(buf, Versioned.of(new Example(8)));
        if (!Versioned.of(new Example(8)).equals(codec.decode(buf))) {
            throw failure(helper, "a readable value should round-trip on the wire");
        }
        codec.encode(buf, new Versioned.Unreadable<>(new CompoundTag()));
        if (!(codec.decode(buf) instanceof Versioned.Unreadable<Example>)) {
            throw failure(helper, "an unreadable value should arrive as Unreadable");
        }
        ByteBuf foreign = Unpooled.buffer();
        ByteBufCodecs.VAR_INT.encode(foreign, TestAttachments.VERSION + 1);
        try {
            codec.decode(foreign);
        } catch (IllegalStateException expected) {
            helper.succeed();
            return;
        }
        throw failure(helper, "a foreign wire version must throw");
    }

    /** A crossing in place (ADR 0061), with a piloted pod: it is the same entity, and its attachment is untouched. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + CROSSING_TICKS)
    public void theAttachmentSurvivesABreachCrossingInPlace(GameTestHelper helper) {
        double x = 2000.5;
        double z = 2000.5;
        ServerLevel one = TestLayers.level(helper, 1);
        openShaft(one, x, z);
        MockPlayer mock = MockPlayers.join(helper, "attachment-crossing");
        mock.teleportTo(one, TestLayers.vec(1, x, 8, z), 0, 0);
        PodEntity[] pod = {null};
        FarChunks.awaitEntityTicking(helper, one, BlockPos.containing(x, TestLayers.worldY(1, 8), z), () -> {
            pod[0] = TestEntities.create(PodRegistry.POD, one);
            pod[0].setPos(x, TestLayers.worldY(1, 8), z);
            one.addFreshEntity(pod[0]);
            Versioned.modifyOrThrow(pod[0], TestAttachments.EXAMPLE, example -> new Example(7));
            // The colony strongbox (#1878) rides through a crossing as every pod attachment does.
            pod[0].setAttached(
                    PodStrongbox.STATE, Versioned.of(PodStrongbox.EMPTY.with(1, new ItemStack(Items.EMERALD, 2))));
            if (!mock.player().startRiding(pod[0], true, false)) {
                throw failure(helper, "the mock could not board the pod");
            }
        });
        // The pod falls by itself (PodMovement brings its own gravity) and leaves layer 1 through the open floor.
        helper.succeedWhen(() -> {
            if (pod[0] == null) {
                throw failure(
                        helper,
                        "waiting for the chunk at %s to tick entities",
                        BlockPos.containing(x, TestLayers.worldY(1, 8), z));
            }
            ServerPlayer player = mock.player();
            if (!TestLayers.isIn(player, 2)) {
                throw failure(
                        helper,
                        "the rider is still in %s (pod ticked %s times)",
                        player.level().dimension(),
                        pod[0].tickCount);
            }
            if (!(player.getVehicle() instanceof PodEntity arrived)) {
                throw failure(helper, "the rider is on %s after crossing, not a pod", player.getVehicle());
            }
            if (arrived != pod[0] || pod[0].isRemoved()) {
                throw failure(helper, "expected the same pod instance after the crossing, still in the world");
            }
            if (!new Example(7).equals(Versioned.orThrow(arrived, TestAttachments.EXAMPLE))) {
                throw failure(
                        helper,
                        "the attachment changed in the crossing, got %s",
                        arrived.getAttached(TestAttachments.EXAMPLE));
            }
            Optional<PodStrongbox> box = PodStrongbox.readable(arrived);
            int kept = box.map(found -> found.slots().get(1).getCount()).orElse(0);
            if (kept != 2) {
                throw failure(helper, "the strongbox changed in the crossing, got %s", box);
            }
        });
    }

    /** The attachments {@code entity} writes when it is saved. */
    private static CompoundTag savedAttachments(GameTestHelper helper, Entity entity) {
        TagValueOutput output = TagValueOutput.createWithContext(
                ProblemReporter.DISCARDING, helper.getLevel().registryAccess());
        entity.saveWithoutId(output);
        return output.buildResult()
                .getCompound(ATTACHMENTS_KEY)
                .orElseThrow(() -> failure(helper, "the pod saved no attachments"));
    }

    /** Saves {@code pod} (replacing its attachments with {@code attachments} if given), discards it and loads a new pod from the data. */
    private static Entity reload(GameTestHelper helper, PodEntity pod, @Nullable CompoundTag attachments) {
        ServerLevel level = helper.getLevel();
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        pod.saveWithoutId(output);
        pod.discard();
        CompoundTag tag = output.buildResult();
        if (attachments != null) {
            tag.put(ATTACHMENTS_KEY, attachments);
        }
        return EntityType.create(
                        PodRegistry.POD,
                        TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag),
                        level,
                        EntitySpawnReason.LOAD)
                .orElseThrow(() -> failure(helper, "the saved pod did not load"));
    }

    /** Clear a 3x3 shaft through the floor of layer 1 into a pocket under it, wide enough for the pod's 1.9-block hull. */
    private static void openShaft(ServerLevel level, double x, double z) {
        BlockPos column = BlockPos.containing(x, 0, z);
        RoomCarver.carvePocketBelow(
                level, 1, column.getX() - 1, column.getX() + 1, column.getZ() - 1, column.getZ() + 1);
        RoomCarver.carve(
                level,
                column.offset(-1, 0, -1).atY(TestLayers.band(level, 1).minY()),
                column.offset(1, 0, 1).atY(TestLayers.band(level, 1).minY() + 10),
                Blocks.AIR.defaultBlockState(),
                Block.UPDATE_ALL);
    }
}
