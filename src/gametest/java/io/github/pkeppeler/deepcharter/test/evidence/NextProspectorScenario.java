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
import io.github.pkeppeler.deepcharter.wreck.ProspectorTrail;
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
 * out of the bay, then right over the next site.
 */
public class NextProspectorScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 80;
    private static final int TICKS_PER_FRAME = 5;
    private static final int FOV = 60;
    private static final int LIGHT_RADIUS = 16;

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
        // Past the 10 blocks at which she is found, from the seat of the Mole they came down in, looking past it.
        inAMole(context, game, layer, along(bay, -12, 1.5, -4), along(bay, 0, 1, -7.5));
        context.runOnClient(client -> {
            // The view a pilot has on taking a seat, which scenarios start without.
            client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            client.options.fov().set(FOV);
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
        requireLine(context, "Her bay is empty. Another Prospector lies about");
        hold(context, 20);
        screenshot(context, "2-the-next-crew-in-the-empty-bay");
        hold(context, 50);

        hang(context, game, layer, bay.origin().above(RISE));
        requireLine(context, "Another Prospector: about");
        screenshot(context, "3-the-way-is-kept-out-of-the-bay");
        hold(context, 30);

        BlockPos next = game.getServer()
                .computeOnServer(server -> ProspectorTrail.search(
                                TestLayers.level(server, StructureKind.WRECK.layer()), bay.origin())
                        .best()
                        .orElseThrow()
                        .pos());
        hang(context, game, layer, next.above(RISE));
        requireLine(context, "Another Prospector lies close by below you");
        screenshot(context, "4-close-by-and-under-them");
        hold(context, 30);
    }

    /** Hangs the player in a Mole in a room of its own at {@code at}. */
    private static void hang(
            ClientGameTestContext context, TestSingleplayerContext game, ResourceKey<Level> layer, BlockPos at) {
        Vec3 middle = Vec3.atBottomCenterOf(at);
        LayerStructuresScenario.fly(game, layer, middle, middle.add(5, 0, 0));
        ClientWait.arrived(context, game.getServer());
        game.getServer()
                .runOnServer(server -> RoomCarver.carve(
                        TestLayers.level(server, StructureKind.WRECK.layer()),
                        at.offset(-9, -1, -9),
                        at.offset(9, 5, 9),
                        Blocks.AIR.defaultBlockState()));
        ClientWait.lightSettled(
                context, game.getServer(), StructureKind.WRECK.layer(), at.getX(), at.getZ(), LIGHT_RADIUS);
        inAMole(context, game, layer, middle, middle.add(5, 0, 0));
        context.waitTicks(SETTLE_TICKS); // tick-wait: the room draws
    }

    /** Puts the player in the seat of a new Mole at {@code at}, and takes away the one they came in. */
    private static void inAMole(
            ClientGameTestContext context,
            TestSingleplayerContext game,
            ResourceKey<Level> layer,
            Vec3 at,
            Vec3 target) {
        game.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            if (player.getVehicle() instanceof PodEntity before) {
                player.stopRiding();
                before.discard();
            }
        });
        LayerStructuresScenario.fly(game, layer, at, target);
        ClientWait.arrived(context, game.getServer());
        game.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity mole = TestEntities.create(PodRegistry.POD, player.level());
            mole.setNoGravity(true);
            mole.setPos(at);
            mole.setYRot(player.getYRot());
            player.level().addFreshEntity(mole);
            PodFuel.fillTank(mole);
            ObjectiveMemory.change(player, memory -> memory.withFlown().withDrilled());
            player.startRiding(mole, true, false);
        });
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
