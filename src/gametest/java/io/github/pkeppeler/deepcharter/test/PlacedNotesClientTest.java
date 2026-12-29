package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.handbook.ClientNotes;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.MoleLamp;
import io.github.pkeppeler.deepcharter.handbook.HandbookRegistry;
import io.github.pkeppeler.deepcharter.handbook.Notes;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNote;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Mole0117Block;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HeardSounds;
import io.github.pkeppeler.deepcharter.test.support.PlacedNoteScene;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.Comparator;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Client GameTest for the placed Notes (#2760) in a real world, by the server's own tick: a player who comes down on
 * the Garden and on Black Water has the memo and MOLE-0117 set there, and a click on the Mole opens its log. Its radio
 * crackles from where it lies, and is still once the log is filed.
 */
public class PlacedNotesClientTest implements FabricClientGameTest {
    private static final int X = 420;
    private static final int Z = -380;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            PlacedNoteScene.prepare(singleplayer);
            BlockPos memo = PlacedNoteScene.comeDown(context, singleplayer, PlacedNote.MEMO, X, Z);
            boolean there = singleplayer
                    .getServer()
                    .computeOnServer(server -> TestLayers.level(server, PlacedNote.MEMO.layer())
                            .getBlockState(memo)
                            .is(HandbookRegistry.NOTE));
            require(there, "the memo lies at " + memo);
            try (HeardSounds radio = HeardSounds.listen(
                    context,
                    sound -> sound.getIdentifier()
                            .equals(DeepSound.POD_SIGNAL_CRACKLE.event().location()))) {
                checkMole(context, singleplayer, radio);
            }
        }
    }

    private static void checkMole(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, HeardSounds radio) {
        BlockPos mole = PlacedNoteScene.comeDown(context, singleplayer, PlacedNote.MOLE, X, Z);
        standBy(context, singleplayer, mole, 18, 22);
        ClientWait.until(context, "the light of its lamp from 20 blocks", client -> MoleLamp.drawn() == 1);
        standBy(context, singleplayer, mole, 5, 6);
        ClientWait.until(
                context,
                "its glass alone from 6 blocks",
                client -> MoleLamp.lamps().size() == 1 && MoleLamp.drawn() == 0);
        standBy(context, singleplayer, mole, 2.5, 4);
        ClientWait.until(
                context,
                "MOLE-0117 before the player",
                client ->
                        ClientSession.player(client).level().getBlockState(mole).is(LayerBlocks.MOLE_0117)
                                && ClientSession.player(client).position().closerThan(Vec3.atCenterOf(mole), 6));
        ClientWait.until(context, "the Mole's radio", client -> !radio.started().isEmpty());
        SoundInstance crackle = radio.started().getFirst();
        require(
                new Vec3(crackle.getX(), crackle.getY(), crackle.getZ()).closerThan(Vec3.atCenterOf(mole), 4),
                "it crackles from the Mole, not from " + crackle.getX() + " " + crackle.getY() + " " + crackle.getZ());
        ClientWait.until(
                context,
                "the one lamp that burns on it",
                client -> MoleLamp.lamps().size() == 1
                        && MoleLamp.lamps().getFirst().closerThan(Vec3.atLowerCornerWithOffset(mole, 1, 1.5, 1), 1.5));
        // Its nearest cell: the far ones may be out of a hand's reach.
        context.getInput()
                .lookAt(context.computeOnClient(client -> BlockPos.betweenClosedStream(
                                mole.above(), mole.offset(1, Mole0117Block.HEIGHT - 1, 1))
                        .map(BlockPos::immutable)
                        .min(Comparator.comparingDouble(cell -> Vec3.atCenterOf(cell)
                                .distanceToSqr(ClientSession.player(client).getEyePosition())))
                        .orElseThrow()));
        context.waitTicks(3); // tick-wait: the crosshair picks the block
        context.getInput().pressKey(options -> options.keyUse);
        ClientWait.screen(context, HandbookScreen.class);
        ClientWait.until(
                context,
                "Hal's log filed",
                client -> ClientNotes.entries().stream()
                        .anyMatch(note -> note.id().equals(Notes.id(PlacedNote.MOLE.number()))));
        context.setScreen(() -> null);
        int heard = radio.started().size();
        context.waitTicks(80); // tick-wait: longer than the time between two crackles of a round
        require(
                radio.started().size() == heard,
                "nothing crackles once the log is filed, though "
                        + (radio.started().size() - heard) + " did");
    }

    private static void standBy(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            BlockPos mole,
            double least,
            double most) {
        Vec3 to = singleplayer.getServer().computeOnServer(server -> {
            Vec3 feet = PlacedNoteScene.standBy(
                    TestLayers.level(server, PlacedNote.MOLE.layer()),
                    Vec3.atLowerCornerWithOffset(mole, 1, 3.1, 1),
                    0.6,
                    1.8,
                    1.62,
                    least,
                    most);
            // arrived-ok: across the hall the player is in, whose chunks they hold
            server.getPlayerList().getPlayers().getFirst().teleportTo(feet.x, feet.y, feet.z);
            return feet;
        });
        ClientWait.until(
                context,
                "the player at " + to,
                client -> ClientSession.player(client).position().closerThan(to, 0.1));
    }
}
