package io.github.pkeppeler.deepcharter.colony;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;

/**
 * The loot condition {@code deepcharter:building_shut}: true while {@code building} is still shut, so a building's fuse
 * stops turning up once it is in.
 */
public record BuildingShutCondition(Building building) implements LootItemCondition {
    private static final Codec<Building> BUILDING = Codec.STRING.comapFlatMap(
            id -> Building.byId(id)
                    .map(DataResult::success)
                    .orElseGet(() -> DataResult.error(() -> "no building is called " + id)),
            Building::id);
    private static final MapCodec<BuildingShutCondition> MAP_CODEC = RecordCodecBuilder.mapCodec(
            instance -> instance.group(BUILDING.fieldOf("building").forGetter(BuildingShutCondition::building))
                    .apply(instance, BuildingShutCondition::new));

    static void register() {
        Registry.register(
                BuiltInRegistries.LOOT_CONDITION_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "building_shut"),
                MAP_CODEC);
    }

    @Override
    public MapCodec<BuildingShutCondition> codec() {
        return MAP_CODEC;
    }

    @Override
    public boolean test(LootContext context) {
        return !Buildings.isAwake(context.getLevel().getServer(), building);
    }
}
