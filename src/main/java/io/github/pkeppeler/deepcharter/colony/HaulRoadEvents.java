package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import java.util.Optional;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * What the Haul Road does for a player who has signed on (#2200): its lamps light one by one ahead of them toward town,
 * and the first time they reach the old shaft the vein under it is whole again, so a late joiner does not find it mined
 * out. A lamp that is lit stays lit, which the block itself remembers.
 */
final class HaulRoadEvents {
    private HaulRoadEvents() {}

    static void init() {
        ServerTickEvents.END_SERVER_TICK.register(HaulRoadEvents::tick);
        PayloadTypeRegistry.clientboundPlay().register(TownSightPayload.TYPE, TownSightPayload.CODEC);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> showTown(server, handler.getPlayer()));
        TerminalEvents.POWERED.register(
                (server, by) -> server.getPlayerList().getPlayers().forEach(player -> showTown(server, player)));
    }

    /** Tells the client where the town is, in a world with a Haul Road. */
    private static void showTown(MinecraftServer server, ServerPlayer player) {
        Optional<ColonySite.Placed> colony = Colony.placed(server);
        TownPower power = TownPower.get(server);
        if (colony.isPresent()
                && HaulRoad.of(server).isPresent()
                && ServerPlayNetworking.canSend(player, TownSightPayload.TYPE)) {
            boolean powered = power.isReadable() && power.powered();
            ServerPlayNetworking.send(player, new TownSightPayload(colony.get().center(), powered));
        }
    }

    private static void tick(MinecraftServer server) {
        if (server.getTickCount() % HaulRoadTuning.DEFAULT.lampTicks() != 0 || !Charters.isReadable(server)) {
            return;
        }
        Optional<HaulRoad> road = HaulRoad.of(server);
        if (road.isEmpty()) {
            return;
        }
        ServerLevel level = server.overworld();
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()
                    || !player.isAlive()
                    || Charters.readableCharterOf(server, player.getUUID()).isEmpty()) {
                continue;
            }
            lightAhead(level, road.get(), player);
            fillVein(level, road.get(), player);
        }
    }

    /** Lights the first dark lamp from just behind the player to a way ahead. Town is east, up the X axis. */
    private static void lightAhead(ServerLevel level, HaulRoad road, ServerPlayer player) {
        HaulRoadTuning tuning = HaulRoadTuning.DEFAULT;
        if (Math.abs(player.getZ() - road.roadHead().pos().getZ()) > tuning.lampsAside()) {
            return;
        }
        for (BlockPos lamp : road.lamps()) {
            double ahead = lamp.getX() - player.getX();
            if (ahead < -tuning.lampsBehind() || ahead > tuning.lampsAhead() || !level.isLoaded(lamp)) {
                continue;
            }
            BlockState state = level.getBlockState(lamp);
            if (state.is(ColonyBlocks.COMPANY_LAMP) && !state.getValue(TextureProperties.ACTIVE)) {
                level.setBlock(lamp, state.setValue(TextureProperties.ACTIVE, true), Block.UPDATE_CLIENTS);
                level.playSound(null, lamp, DeepSound.TOWN_LAMPS.event(), SoundSource.BLOCKS, 0.8F, 1.0F);
                return;
            }
        }
    }

    private static void fillVein(ServerLevel level, HaulRoad road, ServerPlayer player) {
        HaulRoadData data = HaulRoadData.get(level.getServer());
        if (data.veined(player.getUUID())
                || !player.blockPosition().closerThan(road.shaft(), HaulRoadTuning.DEFAULT.veinReach())
                || !level.isLoaded(road.vein())) {
            return;
        }
        BlockState ore = OreRegistry.block(OreType.IRONIUM).defaultBlockState();
        BlockPos.betweenClosedStream(road.veinBox()).forEach(pos -> {
            // Never round a pod or a player in the hole they dug.
            // entity-query: asked round a player at the shaft, so its chunks are loaded
            if (level.getBlockState(pos).isAir()
                    && level.getEntities((Entity) null, new AABB(pos)).isEmpty()) {
                level.setBlock(pos, ore, Block.UPDATE_ALL);
            }
        });
        data.fillVeinFor(player.getUUID());
    }
}
