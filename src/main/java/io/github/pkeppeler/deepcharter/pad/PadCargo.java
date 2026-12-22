package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.ore.FindItem;
import io.github.pkeppeler.deepcharter.ore.OreItem;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;

/**
 * What a pad refuses to carry: nothing mined teleports (SPEC section 11). A pod goes with an empty hold, strongbox and
 * spoil rack and on no cable, and no rider carries anything dug out of the ground, in a pack, on the cursor, in the
 * crafting grid or inside a bundle or a box. Slag brick already pressed goes: it is a supply, and nothing sells it.
 */
public final class PadCargo {
    /** Dug items that are not ore or finds: the rock of the layers and the scrap buried in it. */
    public static final TagKey<Item> MINED =
            TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "mined"));

    private PadCargo() {}

    /** Why {@code pod} cannot go by pad, or empty. */
    public static Optional<Component> refusal(PodEntity pod) {
        if (Wrecks.isWreck(pod)) {
            return line("wreck");
        }
        if (PodTowing.isTowed(pod) || !PodTowing.towed(pod).isEmpty()) {
            return line("towing");
        }
        if (!pod.cargo().isReadable() || PodStrongbox.readable(pod).isEmpty()) {
            return line("cargo_unreadable");
        }
        if (pod.cargo().occupied() > 0) {
            return line("cargo");
        }
        if (PodStrongbox.readable(pod).get().slots().stream().anyMatch(stack -> !stack.isEmpty())) {
            return line("strongbox");
        }
        boolean spoil = Versioned.readable(pod, PodLining.STATE)
                .map(state -> state.spoil() > 0)
                .orElse(true);
        return spoil ? line("spoil") : Optional.empty();
    }

    /** The first mined thing {@code rider} carries, or empty. */
    public static Optional<ItemStack> mined(ServerPlayer rider) {
        Inventory inventory = rider.getInventory();
        List<ItemStack> carried = new ArrayList<>();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            carried.add(inventory.getItem(slot));
        }
        // What a player holds on the cursor or has laid in their own crafting grid travels with them too.
        carried.add(rider.containerMenu.getCarried());
        rider.inventoryMenu.getCraftSlots().getItems().forEach(carried::add);
        return carried.stream().flatMap(PadCargo::mined).findFirst();
    }

    private static Stream<ItemStack> mined(ItemStack stack) {
        if (stack.isEmpty()) {
            return Stream.empty();
        }
        if (stack.getItem() instanceof OreItem || stack.getItem() instanceof FindItem || stack.is(MINED)) {
            return Stream.of(stack);
        }
        ItemContainerContents box = stack.get(DataComponents.CONTAINER);
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        Stream<ItemStack> boxed =
                box == null ? Stream.empty() : box.nonEmptyItemCopyStream().flatMap(PadCargo::mined);
        Stream<ItemStack> bundled =
                bundle == null ? Stream.empty() : bundle.itemCopies().flatMap(PadCargo::mined);
        return Stream.concat(boxed, bundled);
    }

    private static Optional<Component> line(String key) {
        return Optional.of(Component.translatable("message.deepcharter.pad." + key));
    }
}
