package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.colony.plinth.FindSetData;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.wreck.WreckPack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

/**
 * A world saved before the crafted repair parts went (#2196, #2198): every store that may hold one still loads, and
 * reads it as the metal it was made from.
 */
public class RetiredPartsTest {
    private static final String RETIRED = "deepcharter:drill_head";
    private static final String NOW = "minecraft:iron_ingot";

    @GameTest
    public void aHoldAStrongboxAPackAndFindSetReturnsWithAPartStillLoad(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryOps<Tag> ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        ItemStack ingot = new ItemStack(Items.IRON_INGOT, 2);

        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(1.5, 2, 1.5));
        pod.cargo().stow(pod, HoldReason.GEAR, ingot.copy());
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        pod.saveWithoutId(output);
        pod.discard();
        PodEntity copy = (PodEntity) EntityType.create(
                        PodRegistry.POD,
                        TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), (CompoundTag)
                                retired(helper, output.buildResult())),
                        level,
                        EntitySpawnReason.LOAD)
                .orElseThrow(() -> failure(helper, "the saved pod should load"));
        expect(
                helper,
                copy.cargo().isReadable()
                        && copy.cargo().takeAll(copy, HoldReason.DUMPED).stream()
                                .anyMatch(stack -> stack.is(Items.IRON_INGOT)),
                "the hold reads");

        List<ItemStack> slots = new ArrayList<>(Collections.nCopies(PodStrongbox.SLOTS, ItemStack.EMPTY));
        slots.set(0, ingot.copy());
        Versioned<PodStrongbox> box = PodStrongbox.CODEC
                .parse(
                        ops,
                        retired(
                                helper,
                                PodStrongbox.CODEC
                                        .encodeStart(ops, Versioned.of(new PodStrongbox(slots)))
                                        .getOrThrow()))
                .getOrThrow();
        expect(
                helper,
                box instanceof Versioned.Readable<PodStrongbox> read
                        && read.value().slots().getFirst().is(Items.IRON_INGOT),
                "the strongbox reads: %s",
                box);

        WreckPack pack = new WreckPack(List.of(new WreckPack.Entry(UUID.randomUUID(), ingot.copy())));
        WreckPack read = WreckPack.BODY
                .codec()
                .parse(
                        ops,
                        retired(
                                helper,
                                WreckPack.BODY.codec().encodeStart(ops, pack).getOrThrow()))
                .getOrThrow();
        expect(helper, read.entries().getFirst().stack().is(Items.IRON_INGOT), "the pack reads: %s", read);

        CompoundTag sets = ((CompoundTag)
                        FindSetData.CODEC.encodeStart(ops, new FindSetData()).getOrThrow())
                .copy();
        CompoundTag entry = new CompoundTag();
        entry.put(
                "charter", CharterId.CODEC.encodeStart(ops, CharterId.random()).getOrThrow());
        entry.put("sets", new ListTag());
        ListTag returns = new ListTag();
        returns.add(ItemStack.CODEC.encodeStart(ops, ingot.copy()).getOrThrow());
        entry.put("returns", returns);
        ListTag charters = new ListTag();
        charters.add(entry);
        sets.put("charters", charters);
        FindSetData loaded = FindSetData.CODEC.parse(ops, retired(helper, sets)).getOrThrow();
        expect(helper, loaded.isReadable(), "the find sets read");
        helper.succeed();
    }

    /** Every retired id still reads as an item. */
    @GameTest
    public void everyRetiredPartReadsAsTheMetalItWasMadeFrom(GameTestHelper helper) {
        Map<String, Item> retired = Map.ofEntries(
                Map.entry("tread_assembly", Items.IRON_INGOT),
                Map.entry("rotor_hub", Items.IRON_INGOT),
                Map.entry("drill_head", Items.IRON_INGOT),
                Map.entry("fuel_injector", Items.COPPER_INGOT),
                Map.entry("smelter_coil", Items.COPPER_INGOT),
                Map.entry("crusher_gear", Items.IRON_INGOT),
                Map.entry("upgrade_board", Items.COPPER_INGOT),
                Map.entry("socket_array", Items.IRON_INGOT),
                Map.entry("welding_arm", Items.IRON_INGOT),
                Map.entry("servo_unit", Items.COPPER_INGOT),
                Map.entry("repair_circuit", Items.COPPER_INGOT));
        retired.forEach((id, metal) -> {
            Item read = BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, id));
            expect(helper, read == metal, "%s should read as %s, reads as %s", id, metal, read);
        });
        helper.succeed();
    }

    /** A copy of {@code saved} with every iron ingot renamed to the retired part, as an older build saved it. */
    private static Tag retired(GameTestHelper helper, Tag saved) {
        Tag renamed = rename(saved);
        expect(helper, renamed.toString().contains(RETIRED), "the saved form should name the item: %s", saved);
        return renamed;
    }

    private static Tag rename(Tag tag) {
        if (tag instanceof CompoundTag compound) {
            CompoundTag copy = new CompoundTag();
            compound.keySet().forEach(key -> copy.put(key, rename(Objects.requireNonNull(compound.get(key), key))));
            return copy;
        }
        if (tag instanceof ListTag list) {
            ListTag copy = new ListTag();
            list.forEach(element -> copy.add(rename(element)));
            return copy;
        }
        if (tag instanceof StringTag text && text.value().equals(NOW)) {
            return StringTag.valueOf(RETIRED);
        }
        return tag.copy();
    }
}
