package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import java.util.Optional;
import net.minecraft.network.chat.Component;

/**
 * The block readout's hints for the colony's right-click blocks (#892): the canteen gives a ration, and an ore car
 * gives its tins until it is looted, after which there is nothing to do and no hint. While the power is off the fuse
 * box offers its fuse and the breaker asks for it (#2198). The hauler's toolbox on the Haul Road is searched as an
 * ore car is, and says when a player's share is taken. A shut building's shutter says what it needs (#2205).
 */
final class ColonyReadout {
    private static final Component CANTEEN = Component.translatable("hint.deepcharter.right_click_ration");
    private static final Component SEARCH = Component.translatable("hint.deepcharter.right_click_search");

    private static final Component TAKE_FUSE =
            Component.translatable("hint.deepcharter.take_fuse", Component.keybind("key.use"));
    private static final Component PUT_FUSE =
            Component.translatable("hint.deepcharter.put_fuse", Component.keybind("key.use"));

    private static final Component SHUT_DOOR = Component.translatable("hint.deepcharter.shut_door");

    private static final Component SHARE_TAKEN = Component.translatable("hint.deepcharter.share_taken");

    private ColonyReadout() {}

    static void init() {
        BlockReadouts.SHARED.addHint((state, level, pos, viewer) -> {
            if (state.getBlock() instanceof CanteenBlock) {
                return Optional.of(CANTEEN);
            }
            if (state.getBlock() instanceof OreCarBlock && !state.getValue(OreCarBlock.LOOTED)) {
                return Optional.of(SEARCH);
            }
            // The box holds its spare and the breaker's lever is down only while there is no power.
            if (state.getBlock() instanceof FuseRackBlock && state.getValue(TextureProperties.ACTIVE)) {
                return Optional.of(TAKE_FUSE);
            }
            if (state.getBlock() instanceof BreakerBlock && !state.getValue(TextureProperties.ACTIVE)) {
                return Optional.of(PUT_FUSE);
            }
            if (state.getBlock() instanceof HaulerLockerBlock) {
                if (!HaulShare.taken(viewer)) {
                    return Optional.of(SEARCH);
                }
                // A share already taken: the box still replaces a lost fuse while the town is dark.
                boolean wantsFuse = state.getValue(TextureProperties.ACTIVE)
                        && !viewer.getInventory().contains(stack -> stack.is(TownFuse.ITEM));
                return Optional.of(wantsFuse ? TAKE_FUSE : SHARE_TAKEN);
            }
            if (state.getBlock() instanceof ShutterBlock) {
                return Optional.of(SHUT_DOOR);
            }
            return Optional.empty();
        });
    }
}
