package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveMemory;
import io.github.pkeppeler.deepcharter.layer.StructureKind;
import io.github.pkeppeler.deepcharter.layer.StructureSite;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "next-prospector" for #2648: PROSPECTOR-0002 in her bay and the line a crew reads there; the bay
 * lit and empty once another crew has her, and the line that names the way to the next; and that line kept in a pod
 * out of the bay.
 */
public class NextProspectorScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 80;
    private static final int TICKS_PER_FRAME = 5;

    /** Rows over the bay's floor that the pod of the last still hangs at: out of the bay. */
    private static final int RISE = 24;

    @Override
    protected String name() {
        return "next-prospector";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext game = context.worldBuilder().create()) {
            awaitWorld(context);
            EvidencePins.handsHidden = true;
            EvidencePins.itemNameHidden = true;
            EvidencePins.vignetteHidden = true;
            try {
                scenes(context, game);
            } finally {
                EvidencePins.reset();
            }
        }
    }

    private void scenes(ClientGameTestContext context, TestSingleplayerContext game) {
        aCrewPastTheBreach(game);
        StructureSite bay = LayerStructuresScenario.prepare(game, StructureKind.WRECK);
        ResourceKey<Level> layer =
                game.getServer().computeOnServer(server -> TestLayers.dimension(server, StructureKind.WRECK.layer()));
        // Past the 10 blocks at which she is found, from the seat of the Mole they came down in.
        Vec3 view = along(bay, -12, 1.5, -4);
        LayerStructuresScenario.fly(game, layer, view, along(bay, 0, 1.5, -4));
        ClientWait.arrived(context, game.getServer());
        game.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity mole = TestEntities.create(PodRegistry.POD, player.level());
            mole.setNoGravity(true);
            mole.setPos(view);
            mole.setYRot(player.getYRot());
            player.level().addFreshEntity(mole);
            PodFuel.fillTank(mole);
            ObjectiveMemory.change(player, memory -> memory.withFlown().withDrilled());
            player.startRiding(mole, true, false);
        });
        context.runOnClient(client -> {
            // The view a pilot has on taking a seat, which scenarios start without.
            client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            client.gui.hud.getChat().clearMessages(false);
            TransmissionOverlay.reset();
        });
        context.waitTicks(SETTLE_TICKS); // tick-wait: the bay's chunks draw
        // Hal greets whoever drives first.
        context.runOnClient(client -> TransmissionOverlay.reset());
        context.waitTicks(TICKS_PER_FRAME); // tick-wait: the line moves up to where the message was
        requireLine(context, "Find the Prospector in the Old Workings");
        screenshot(context, "1-she-lies-in-her-bay");
        hold(context, 30);

        game.getServer().runOnServer(server -> {
            ServerLevel level = TestLayers.level(server, StructureKind.WRECK.layer());
            for (PodEntity wreck : level.getEntitiesOfClass(PodEntity.class, new AABB(bay.origin()).inflate(6))) {
                // SHORTCUT: another crew has towed her home and restored her.
                PodComponents.register(wreck, CharterId.random());
                wreck.discard();
            }
        });
        requireLine(context, "This one's gone. Another lies about");
        hold(context, 20);
        screenshot(context, "2-the-next-crew-in-the-empty-bay");
        hold(context, 50);

        BlockPos over = bay.origin().above(RISE);
        game.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            RoomCarver.carve(
                    player.level(), over.offset(-9, -1, -9), over.offset(9, 5, 9), Blocks.AIR.defaultBlockState());
            if (player.getVehicle() instanceof PodEntity mole) {
                mole.setPos(Vec3.atBottomCenterOf(over));
            }
        });
        requireLine(context, "Another Prospector: about");
        context.waitTicks(SETTLE_TICKS); // tick-wait: the cockpit comes up
        screenshot(context, "3-the-way-is-kept-out-of-the-bay");
        hold(context, 30);
    }

    /** SHORTCUT: a crew with every step done up to finding her. */
    private static void aCrewPastTheBreach(TestSingleplayerContext game) {
        game.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setPermanentlyInvulnerable(true);
            player.getAbilities().mayfly = true;
            player.addEffect(new MobEffectInstance(
                    MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION, 0, false, false));
            player.getInventory().clearContent();
            Charters.found(server, player.getUUID(), "Second Shift").ifPresent(refusal -> {
                throw new AssertionError("founding was refused: " + refusal);
            });
            CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                    .orElseThrow()
                    .id();
            // Heard long ago: a message would cover the bay.
            TransmissionCatalog.all()
                    .forEach(message -> TransmissionData.get(server).fire(charter, message));
            HandbookChapters.all(server).stream()
                    .filter(chapter -> !chapter.key().identifier().getPath().equals("company_property"))
                    .flatMap(chapter -> chapter.value().directives().stream())
                    .forEach(entry -> HandbookProgressData.get(server).complete(charter, entry.id()));
        });
    }

    private static void requireLine(ClientGameTestContext context, String words) {
        ClientWait.until(
                context,
                "the line \"" + words + "\"",
                client -> ObjectiveHud.shown(client)
                        .filter(line -> line.getString().contains(words))
                        .isPresent());
    }

    private static Vec3 along(StructureSite site, double u, double up, double v) {
        Vec3 middle = Vec3.atBottomCenterOf(site.origin());
        return site.alongZ() ? middle.add(v, up, u) : middle.add(u, up, v);
    }

    /** Records {@code ticks} ticks. */
    private void hold(ClientGameTestContext context, int ticks) {
        for (int tick = 0; tick < ticks; tick += TICKS_PER_FRAME) {
            context.waitTicks(TICKS_PER_FRAME - 1); // tick-wait: the recording's pace
            frame(context);
        }
    }
}
