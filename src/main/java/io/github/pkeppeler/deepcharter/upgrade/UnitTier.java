package io.github.pkeppeler.deepcharter.upgrade;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponentGetter;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipProvider;

/**
 * The tier a part unit fits (#1653), 2 or more: a deep crate's free unit. Its tooltip says what it needs fitted under it,
 * so a player knows before the use, as the terminal says before a buy.
 */
public record UnitTier(int tier) implements TooltipProvider {
    public static final Codec<UnitTier> CODEC =
            Codec.intRange(2, Integer.MAX_VALUE).xmap(UnitTier::new, UnitTier::tier);
    public static final StreamCodec<ByteBuf, UnitTier> STREAM_CODEC =
            ByteBufCodecs.VAR_INT.map(UnitTier::new, UnitTier::tier);

    @Override
    public void addToTooltip(
            Item.TooltipContext context,
            Consumer<Component> consumer,
            TooltipFlag flag,
            DataComponentGetter components) {
        consumer.accept(Component.translatable("deepcharter.upgrade.unit_tier.tooltip", tier, tier - 1)
                .withStyle(ChatFormatting.GRAY));
    }
}
