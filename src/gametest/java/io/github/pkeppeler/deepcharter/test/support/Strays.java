package io.github.pkeppeler.deepcharter.test.support;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;

/** The mobs and loose items that wander into a still. */
public final class Strays {
    private Strays() {}

    public static boolean isStray(Entity entity) {
        return entity instanceof Mob || entity instanceof ItemEntity;
    }

    /** 
     * Discards the strays of every level. {@code getAllEntities} is the live list, so they are collected first (#2378).
     */
    public static void discard(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            List<Entity> strays = new ArrayList<>();
            level.getAllEntities().forEach(entity -> {
                if (isStray(entity)) {
                    strays.add(entity);
                }
            });
            strays.forEach(Entity::discard);
        }
    }
}
