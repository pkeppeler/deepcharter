package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.TestSites.LAST;
import static io.github.pkeppeler.deepcharter.test.support.TestSites.UNBUILT;
import static io.github.pkeppeler.deepcharter.test.support.TestSites.claim;
import static io.github.pkeppeler.deepcharter.test.support.TestSites.exempt;
import static io.github.pkeppeler.deepcharter.test.support.TestSites.row;

import io.github.pkeppeler.deepcharter.test.support.balance.CaveSurvey;

/**
 * The table of {@link TestSites}: every server test class that stages at a fixed place of the shared worlds, with the
 * block columns it takes in each layer (layer 0 is the surface). {@code LAST} is the last built layer and {@code
 * UNBUILT} the depth below it, resolved from {@code CampaignBands}, so a claim for either survives a new layer. A box
 * is one room with its shell ({@link RoomCarver} writes the shell one block outside the room) and whatever the test
 * moves or flies beyond it; a {@code row} is {@code count} boxes {@code step} columns apart. A test that only forces or
 * reads a chunk claims that chunk's 16 x 16 columns. Two owners never share a column of a layer: pick the next free
 * place and run {@code TestSitesTest}, which names the pair that does.
 */
final class TestSiteTable {
    private TestSiteTable() {}

    static void fill() {
        claim("ActiveStateTest", 0, -3536, -3521, 3536, 3551);

        row("AirCanisterTest", UNBUILT, 7805, 7815, 20, 3, 7395, 7405);

        // Each arena is the 7 x 7 chunks round its centre, at x = z.
        claim("AmbiencePlacesTest", 0, 40160, 40271, 40160, 40271);
        claim("AmbiencePlacesTest", 0, 40352, 40463, 40352, 40463);
        claim("AmbiencePlacesTest", 0, 40752, 40863, 40752, 40863);
        claim("AmbiencePlacesTest", 0, 40960, 41071, 40960, 41071);
        claim("AmbiencePlacesTest", 0, 41952, 42063, 41952, 42063);

        // The first tow's flight, in the campaign sample: a chamber of 15 x 15 and the bore over it.
        claim("TowJobTest", 0, 26492, 26508, 26492, 26508);
        claim("TowJobTest", 1, 26492, 26508, 26492, 26508);
        // The console's shafts: the stand-in yard under the colony's striped yard, west of the pad's middle.
        claim("TowJobTest", 1, -48, -16, -36, 4);
        claim("TugTripTest", 0, 28996, 29110, 28996, 29004);
        claim("TugTripTest", 1, 28996, 29110, 28996, 29004);
        claim("TugTripTest", 0, 28996, 29110, 29036, 29044);
        claim("TugTripTest", 1, 28996, 29110, 29036, 29044);
        claim("TugTripTest", 0, 28996, 29110, 29076, 29084);
        claim("TugTripTest", 1, 28996, 29110, 29076, 29084);

        claim("BadgerChassisTest", 1, 20993, 21039, 2993, 3007);
        // The Badger's shrine: one chunk of layer 3 96 to 192 blocks from the origin, wherever the seed puts it.
        claim("BadgerShrineTest", 3, -208, 207, -208, 207);
        // Convoy Nine and the node under its head: a line of layer 4 up to about 200 blocks long from a head up
        // to 192 out.
        claim("ConvoyNineTest", 4, -416, 415, -416, 415);
        claim("CrawlerWreckTest", 6, -208, 207, -208, 207);
        claim("SiphonChalkTest", 6, 33980, 34240, 35980, 36020);
        // Two rows of up to 24 crews' ways down, each with what a walk and a look reach round it.
        for (int layer = 2; layer <= LAST; layer++) {
            row("PlacedNotesCrewTest", layer, 59_888, 60_127, 2_000, 24, 59_888, 60_127);
            row("PlacedNotesExplorerTest", layer, 59_888, 60_127, 2_000, 24, 61_888, 62_127);
        }
        for (int layer = 2; layer <= LAST; layer++) {
            // The halls, in a row, and the one clearing that is looked for near the ninth.
            row("PlacedNotesTest", layer, 119_968, 120_047, 320, 9, 59_968, 60_047);
            claim("PlacedNotesTest", layer, 122_752, 123_103, 59_840, 60_191);
            row("PlacedNotesTest", layer, 126_368, 126_447, 320, 6, 59_968, 60_047);
            row("PlacedNotesMoleTest", layer, 132_768, 132_847, 320, 9, 59_968, 60_047);
            row("PlacedNotesKnownGroundTest", layer, 135_968, 136_047, 320, 9, 59_968, 60_047);
        }
        exempt("HaulerChassisTest", "only in the test structure");
        exempt("CrawlerChassisTest", "only in the test structure");
        // The halls of the Hush's fights, which its tests take turns in, a chunk of rock and more between each two.
        claim("HushTest", 3, 17008, 17055, 17008, 18079);
        claim("HushSoloTest", 3, 17008, 17055, 16880, 16927);

        row("PadLandingTest", 1, 8251, 8269, 40, 2, 9491, 9509);
        // The halls at the floors of layers 1, 3 and the last, and the rock a Badger bores on into.
        row("BadgerOutpostTest", 1, 7591, 7609, 60, 8, 9491, 9509);
        row("BadgerOutpostTest", 1, 8079, 8097, 64, 2, 9491, 9509);
        row("BadgerOutpostTest", 2, 7591, 7609, 60, 8, 9491, 9509);
        row("BadgerOutpostTest", 2, 8079, 8097, 64, 2, 9491, 9509);
        claim("BadgerOutpostTest", 3, 7591, 7609, 9491, 9509);
        claim("BadgerOutpostTest", 4, 7591, 7609, 9491, 9509);
        claim("BadgerOutpostTest", LAST, 7591, 7609, 9491, 9509);
        claim("BadgerOutpostTest", UNBUILT, 7591, 7609, 9491, 9509);

        claim("BandFiguresTest", 0, 24059, 24069, 23995, 24005);
        claim("BandFiguresTest", 0, 24255, 24257, 23999, 24001);
        row("BandFiguresTest", 1, 23995, 24005, 128, 3, 23995, 24005);
        claim("BandFiguresTest", 2, 24027, 24037, 23995, 24005);
        claim("BandFiguresTest", 2, 24187, 24197, 23995, 24005);

        claim("BandReadersTest", 0, 23379, 23389, 22995, 23005);
        claim("BandReadersTest", 1, 23183, 23201, 22991, 23009);
        claim("BandReadersTest", 1, 23695, 23713, 22991, 23009);
        claim("BandReadersTest", 1, 23315, 23325, 22995, 23005);
        claim("BandReadersTest", 1, 22997, 23003, 22997, 23003);
        claim("BandReadersTest", 1, 23511, 23513, 22999, 23001);
        claim("BandReadersTest", 2, 23347, 23357, 22995, 23005);
        claim("BandReadersTest", LAST, 22997, 23003, 22997, 23003);
        // goto cuts its sealed pocket where the last layer, flooded (#2162), has no dry place to stand.
        claim("BandReadersTest", LAST, 199998, 200002, 199998, 200002);

        row("BlastingChargeTest", 1, 2993, 3023, 64, 7, 5185, 5215);
        claim("BlastingChargeTest", 1, 3441, 3471, 5185, 5215);
        claim("BlastingChargeTest", 1, 3505, 3535, 5185, 5215);

        claim("BoltDriverPacingTest", 1, 3709, 3730, 7396, 7404);
        claim("BoltDriverPacingTest", 1, 4317, 4338, 7396, 7404);
        claim("BoltDriverPacingTest", 1, 3869, 3916, 7396, 7404);

        claim("BoltDriverTest", 1, 3197, 3218, 7396, 7404);
        claim("BoltDriverTest", 1, 3229, 3250, 7396, 7404);
        row("BoltDriverTest", 1, 3325, 3346, 32, 11, 7396, 7404);
        claim("BoltDriverTest", 1, 3965, 3986, 7396, 7404);
        row("BoltDriverTest", 1, 3997, 4018, 64, 4, 7396, 7404);
        claim("BoltDriverTest", 1, 4221, 4242, 7396, 7404);
        claim("BoltDriverTest", 1, 4253, 4274, 7396, 7404);
        claim("BoltDriverTest", 1, 4477, 4498, 7396, 7404);
        claim("BoltDriverTest", 1, 4509, 4530, 7396, 7404);
        claim("BoltDriverTest", 1, 3261, 3314, 7396, 7404);
        claim("BoltDriverTest", 1, 4605, 4632, 7396, 7404);
        claim("BoltDriverTest", 1, 4797, 4818, 7396, 7404);
        claim("BoltDriverTest", 1, 4861, 4882, 7396, 7404);
        row("BoltDriverTest", 1, 4349, 4370, 32, 4, 7396, 7404);

        claim("BreachCrossingTest", 1, 1199, 1201, 1199, 1201);
        claim("BreachCrossingTest", 1, 1399, 1401, 1399, 1401);
        claim("BreachCrossingTest", 2, 1199, 1201, 1199, 1201);
        claim("BreachCrossingTest", 2, 1399, 1401, 1399, 1401);

        row("BreachCrustMoversTest", 1, 31040, 31056, 32, 10, 31072, 31088);
        claim("BreachCrustMoversTest", 2, 31302, 31306, 31078, 31082);
        row("BreachCrustMoversTest", 2, 31040, 31056, 32, 10, 31104, 31120);
        row("BreachCrustMoversTest", 3, 31040, 31056, 32, 10, 31136, 31152);
        claim("BreachCrustMoversTest", 3, 31302, 31306, 31110, 31114);
        claim("BreachCrustMoversTest", 4, 31302, 31306, 31142, 31146);
        row("BreachCrustMoversTest", 4, 31040, 31056, 32, 10, 31168, 31184);
        claim("BreachCrustMoversTest", 5, 31302, 31306, 31174, 31178);
        row("BreachCrustMoversTest", 5, 31040, 31056, 32, 10, 31200, 31216);
        claim("BreachCrustMoversTest", 6, 31302, 31306, 31206, 31210);
        row("BreachCrustMoversTest", 6, 31040, 31056, 32, 10, 31232, 31248);
        claim("BreachCrustMoversTest", UNBUILT, 31302, 31306, 31238, 31242);

        row("BreachWaterTest", 4, 32987, 33013, 40, 6, 32987, 33013);
        claim("BreachWaterTest", 4, 33987, 34013, 32987, 33013);
        claim("BreachWaterTest", 4, 33232, 33279, 33000, 33047);
        row("BreachWaterTest", 5, 32987, 33013, 40, 6, 32987, 33013);
        claim("BreachWaterTest", 5, 33987, 34013, 32987, 33013);
        claim("BreachWaterTest", 5, 33232, 33279, 33000, 33047);

        claim("CampaignCrossingTest", 1, 21200, 21215, 21200, 21215);
        claim("CampaignCrossingTest", 2, 21200, 21215, 21200, 21215);
        claim("CampaignCrossingTest", 1, 21395, 21404, 21395, 21404);
        claim("CampaignCrossingTest", 2, 21395, 21404, 21395, 21404);

        for (int layer = 1; layer <= LAST; layer++) {
            for (int ground : CaveSurvey.GROUNDS) {
                int first = ground * 16;
                row("CaveOreSurveyTest", layer, first, first + 63, 640, 5, first, first + 63);
            }
        }

        claim("ColonyTest", 0, 9484, 9516, 9484, 9516);
        claim("ColonyTest", 0, 8910, 9090, 8910, 9090);

        row("CompanyRockBiteTest", 1, 4391, 4409, 64, 6, 5591, 5609);

        claim("CompanyRockLookTest", 1, 7499, 7501, 3007, 3009);
        claim("CompanyRockLookTest", 1, 3441, 3471, 5285, 5315);
        claim("CompanyRockLookTest", 1, 3517, 3523, 5361, 5367);
        claim("CompanyRockLookTest", 1, 3441, 3471, 5405, 5435);
        claim("CompanyRockLookTest", 1, 3441, 3471, 5525, 5555);
        claim("CompanyRockLookTest", 2, 7499, 7501, 3015, 3017);
        claim("CompanyRockLookTest", 1, 7520, 7567, 7520, 7567);
        claim("CompanyRockLookTest", 2, 7520, 7567, 7520, 7567);

        claim("CrateCaveSealTest", 2, 62656, 62671, 62656, 62671);
        claim("CrateCaveSealTest", 2, 62720, 62783, 62720, 62783);

        claim("DeepOutpostTest", 1, 7151, 7169, 9491, 9509);
        row("DeepOutpostTest", 3, 7091, 7109, 60, 3, 9491, 9509);
        claim("DeepestPointTest", 1, 9095, 9104, 9095, 9104);

        claim("DimensionCrossingTest", 0, 30999, 31001, 30999, 31001);
        claim("DimensionCrossingTest", 0, 31099, 31101, 31099, 31101);
        claim("DimensionCrossingTest", 0, 31392, 31407, 31392, 31407);
        claim("DimensionCrossingTest", 0, 31596, 31604, 31596, 31604);
        claim("DimensionCrossingTest", 0, 31699, 31701, 31699, 31701);
        claim("DimensionCrossingTest", 0, 31799, 31801, 31799, 31801);
        claim("DimensionCrossingTest", 0, 31890, 31910, 31890, 31910);
        claim("DimensionCrossingTest", 0, 31998, 32002, 31998, 32002);
        claim("DimensionCrossingTest", 0, 32192, 32207, 32192, 32207);

        // SettlingRooms slots 50 to 69 and 76 in layer 3: the four chunks of each zone, which it forces.
        row("DrifterOutpostTest", 3, 12784, 12815, 64, 20, 9584, 9615);
        claim("DrifterOutpostTest", 3, 14448, 14479, 9584, 9615);

        claim("DrifterSpawnTest", 1, 25007, 25057, 25008, 25024);
        claim("DrifterSpawnTest", 1, 25888, 25908, 25888, 25908);
        claim("DrifterSpawnTest", 2, 25007, 25057, 25008, 25024);
        claim("DrifterSpawnTest", 3, 25007, 25057, 25008, 25024);
        claim("DrifterSpawnTest", 2, 25488, 25503, 25488, 25503);
        claim("DrifterSpawnTest", 2, 25692, 25711, 25692, 25711);

        // The Drifter arenas from slot 24 (DrifterArenas.slot).
        claim("DrifterSwellTest", 0, 9216, 9232, 10752, 10768);
        claim("DrifterSwellTest", 0, 9216, 9232, 10816, 10832);
        claim("DrifterSwellTest", 0, 9216, 9232, 10880, 10896);
        claim("DrifterSwellTest", 0, 9216, 9232, 10944, 10960);
        claim("DrifterSwellTest", 0, 9216, 9232, 11008, 11024);
        claim("DrifterSwellTest", 0, 9216, 9232, 11072, 11088);
        claim("DrifterSwellTest", 0, 9216, 9232, 11136, 11152);
        claim("DrifterSwellTest", 0, 9216, 9232, 11200, 11216);
        claim("DrifterSwellTest", 0, 9216, 9232, 11264, 11280);
        claim("DrifterSwellTest", 0, 9216, 9232, 11328, 11344);
        claim("DrifterSwellTest", 0, 9216, 9232, 11392, 11408);
        claim("DrifterSwellTest", 0, 9216, 9232, 11456, 11472);
        claim("DrifterSwellTest", 0, 9216, 9232, 11520, 11536);
        claim("DrifterSwellTest", 0, 9216, 9232, 11584, 11600);
        claim("DrifterSwellTest", 0, 9216, 9232, 11648, 11664);
        claim("DrifterSwellTest", 0, 9216, 9232, 11712, 11728);

        claim("DrifterTest", 0, 9216, 9232, 9216, 9232);
        claim("DrifterTest", 0, 9216, 9232, 9280, 9296);
        claim("DrifterTest", 0, 9216, 9232, 9344, 9360);
        claim("DrifterTest", 0, 9216, 9232, 9408, 9424);
        claim("DrifterTest", 0, 9216, 9232, 9472, 9488);
        claim("DrifterTest", 0, 9216, 9232, 9536, 9552);
        claim("DrifterTest", 0, 9216, 9232, 9600, 9616);
        claim("DrifterTest", 0, 9216, 9232, 9664, 9680);
        claim("DrifterTest", 0, 9216, 9232, 9728, 9744);
        claim("DrifterTest", 0, 9216, 9232, 9792, 9808);
        claim("DrifterTest", 0, 9216, 9232, 9856, 9872);
        claim("DrifterTest", 0, 9216, 9232, 9920, 9936);
        claim("DrifterTest", 0, 9216, 9232, 9984, 10000);
        claim("DrifterTest", 1, 25992, 26015, 25992, 26015);
        claim("DrifterTest", 4, 25992, 26015, 25992, 26015);

        // The Undertow's flooded halls, which its tests take turns in, 192 apart.
        claim("UndertowTest", 4, 18011, 18069, 18011, 18069);
        claim("UndertowTest", 4, 18011, 18069, 18203, 18261);
        claim("UndertowTest", 4, 18011, 18069, 18395, 18453);
        claim("UndertowTest", 4, 18011, 18069, 18587, 18645);
        claim("UndertowTest", 4, 18011, 18069, 18779, 18837);
        claim("UndertowTest", 4, 18011, 18069, 18971, 19029);
        claim("UndertowTest", 4, 18011, 18069, 19163, 19221);
        // A block of rock for each case.
        row("DrownedShaftTest", 4, 48976, 49024, 64, 20, 55976, 56024);
        row("DrownedShaftCurrentTest", 4, 50256, 50304, 64, 9, 55976, 56024);
        row("DrownedShaftLinesTest", 4, 50832, 50880, 64, 11, 55976, 56024);
        // A dive's room in each row, and the shaft under it.
        row("StoneInShaftTest", 2, 51984, 52031, 64, 48, 51984, 52031);
        row("StoneInShaftTest", 3, 51984, 52031, 64, 48, 51984, 52031);
        row("StoneInShaftTest", 4, 51984, 52031, 64, 48, 51984, 52031);
        row("StoneInShaftTest", 5, 51984, 52031, 64, 48, 51984, 52031);
        claim("DrownedDeepTest", 4, 944, 1023, 944, 1023);
        // The same chunks, one layer down.
        claim("LatticeTest", 5, 944, 1023, 944, 1023);
        claim("LatticeTest", 5, 1056, 1151, 1056, 1151);
        // A cell of the clearings each, and the chunk round it that the lair's floor reaches into.
        claim("GreatListenerLairTest", 5, 1232, 1359, 1232, 1359);
        claim("GreatListenerLairTest", 5, 2768, 2895, 2768, 2895);
        claim("GreatListenerLairTest", 5, 1616, 1743, 1616, 1743);
        claim("GreatListenerLairTest", 5, 3344, 3471, 3344, 3471);
        claim("GreatListenerLairTest", 5, 2000, 2127, 2000, 2127);
        claim("GreatListenerLairTest", 5, 3728, 3855, 3728, 3855);
        claim("GreatListenerLairTest", 5, 2384, 2511, 2384, 2511);
        claim("GreatListenerLairTest", 5, 1616, 1743, 2768, 2895);
        // Two cells side by side.
        claim("GreatListenerLairTest", 5, 4304, 4527, 4304, 4431);
        claim("GreatListenerLairTest", 5, 5264, 5391, 5456, 5583);
        claim("GreatListenerLairTest", 5, 5264, 5391, 5648, 5775);
        // A hall each, with the chunks round it that it waits for.
        row("GreatListenerFightTest", 5, 26416, 26511, 160, 6, 31232, 31327);
        row("GreatListenerCrewTest", 5, 27376, 27471, 160, 4, 31232, 31327);
        claim("GreatListenerBodyTest", 5, 28016, 28111, 31232, 31327);
        // One room each, with the chunks round it that it waits for: far enough apart that none counts for the next.
        row("GreatListenerCallTest", 5, 27984, 28063, 400, 3, 31712, 31871);
        row("ListenerTest", 5, 26416, 26463, 128, 19, 30416, 30463);
        // The gallery that is as long as a ring under the alarm is heard, and the pocket over the last room.
        claim("ListenerTest", 5, 26416, 26511, 30704, 30751);
        claim("ListenerTest", 4, 28592, 28639, 30416, 30463);
        // Grounds of ten chunks a side, as they generate, and the rows of layer 4 over the first.
        row("ListenerStandsTest", 5, 40960, 41119, 256, 4, 33280, 33439);
        claim("ListenerStandsTest", 4, 40960, 41119, 33280, 33439);

        // One room each, with the chunks round it that it waits for.
        row("LimpetTest", 4, 26416, 26463, 64, 28, 30416, 30463);
        // Over room 20, a flooded one in layer 3.
        claim("LimpetTest", 3, 27706, 27718, 30426, 30438);

        row("ChargeLauncherTest", 1, 41015, 41065, 64, 21, 5375, 5425);
        row("LauncherRoundsTest", 1, 42975, 43025, 64, 13, 5375, 5425);

        row("DroppedChargeTest", 1, 9159, 9209, 64, 11, 5375, 5425);

        claim("EmptySurfaceTest", 0, 24995, 25005, 24995, 25005);
        claim("EmptySurfaceTest", 1, 25027, 25037, 24995, 25005);
        claim("EmptySurfaceTest", 2, 25059, 25069, 24995, 25005);

        claim("EngineSootPersistenceTest", 1, 34098, 34102, 34098, 34102);
        claim("EngineSootPersistenceTest", 2, 34098, 34102, 34098, 34102);

        claim("EntityQueryAuditTest", 0, 16000, 16015, 16000, 16015);
        claim("EntityQueryAuditTest", 0, 16192, 16207, 16192, 16207);
        claim("EntityQueryAuditTest", 0, 16288, 16303, 16288, 16303);
        claim("EntityQueryAuditTest", 0, 20000, 20015, 20000, 20015);
        claim("EntityQueryAuditTest", 0, 40000, 40015, 40000, 40015);

        claim("EntityTickingGateTest", 0, 95980, 96700, 95980, 96040);

        claim("FarChunksTest", 0, 64000, 64015, 64000, 64015);
        claim("FarChunksTest", 0, 64080, 64095, 64080, 64095);
        claim("FarChunksTest", 0, 64160, 64175, 64160, 64175);

        claim("FarChunksTest", 0, 64320, 64335, 64320, 64335);

        claim("FeltTest", 1, 11195, 11215, 11195, 11205);
        claim("FeltTest", 1, 11259, 11273, 11195, 11205);

        claim("FindSetsTest", 2, 61440, 61455, 61440, 61455);
        claim("FindSetsTest", 2, 61440, 61455, 61504, 61519);
        claim("FungalHollowsTest", 3, 368, 543, 368, 543);

        row("GrainedCrustTest", 1, 4591, 4609, 40, 11, 6191, 6209);
        row("GrainedCrustTest", 1, 5071, 5089, 40, 5, 6191, 6209);
        // Not at 5280 or 5400: a test parks a player there, out of earshot.
        claim("GrainedCrustTest", 1, 5331, 5349, 6191, 6209);

        // One strip per layer: its rooms stand 20 to 100 columns apart along z 7700.
        claim("HandBreakTest", 1, 7696, 10414, 7695, 7705);
        claim("HandBreakTest", 2, 7816, 10633, 7695, 7705);
        claim("HandBreakTest", 3, 7836, 10416, 7695, 7705);
        claim("HandBreakTest", 4, 7836, 10416, 7695, 7705);
        claim("HandBreakTest", 5, 7836, 10416, 7695, 7705);
        claim("HandBreakTest", 6, 7836, 10416, 7695, 7705);

        claim("HandDepthTest", 1, 41296, 41307, 41295, 41305);
        claim("HandDepthTest", 1, 41396, 41407, 41295, 41305);
        claim("HandDepthTest", 1, 41496, 41507, 41295, 41305);
        claim("HandDepthTest", 1, 41596, 41607, 41295, 41305);

        row("HandChargeTest", 1, 8519, 8569, 64, 10, 5375, 5425);
        claim("HandChargeTest", 1, 9863, 9913, 5375, 5425);

        claim("HandbookChaptersSixToNineTest", 0, 7200, 7215, 7200, 7215);
        claim("HandbookChaptersSixToNineTest", 1, 12992, 13007, 12992, 13007);
        claim("HandbookChaptersSixToNineTest", 2, 12992, 13007, 12992, 13007);

        claim("KellsShaftBoreTest", 1, 15536, 15551, 15488, 15503);
        claim("KellsShaftBoreTest", 1, 15952, 15967, 15488, 15503);

        claim("LamplessFigureTest", 0, 6000, 6015, 6000, 6015);
        claim("LamplessFigureTest", 0, 6000, 6015, 6064, 6079);
        claim("LamplessFigureTest", 0, 6000, 6015, 6128, 6143);
        claim("LamplessFigureTest", 0, 6000, 6015, 6192, 6207);
        claim("LamplessFigureTest", 0, 6000, 6015, 6320, 6335);
        claim("LamplessFigureTest", 0, 6000, 6015, 6448, 6463);
        claim("LamplessFigureTest", 0, 6000, 6015, 6512, 6527);
        claim("LamplessFigureTest", 0, 6000, 6015, 6576, 6591);
        claim("LamplessFigureTest", 1, 3760, 3775, 3616, 3695);

        // 100 bores: the measurement run (DEEPCHARTER_LAVA_BORES=100) as mechanics.md records it, not only the smoke 3.
        row("LavaBoreTest", 1, 40006, 40009, 32, 100, 41606, 41609);

        claim("LayerConceptsTest", 1, 3007, 3112, 3007, 3029);
        claim("LayerConceptsTest", 2, 3135, 3240, 3007, 3029);
        claim("LayerConceptsTest", 2, 3263, 3368, 3007, 3029);

        claim("LayerDimensionsTest", 2, 299999, 300001, 299999, 300001);

        claim("LayerStructuresTest", 0, 44000, 44015, 44000, 44015);
        // The layer structure sites StructureSite places from the seed, forced in layers 1 and 2: both claimed.
        claim("LayerStructuresTest", 1, 1280, 1311, 1248, 1295);
        claim("LayerStructuresTest", 1, 1344, 1359, 1312, 1391);
        claim("LayerStructuresTest", 1, 1392, 1439, 1200, 1279);
        claim("LayerStructuresTest", 1, 1472, 1487, 1472, 1487);
        claim("LayerStructuresTest", 1, 1504, 1519, 1344, 1359);
        claim("LayerStructuresTest", 2, 1280, 1311, 1248, 1295);
        claim("LayerStructuresTest", 2, 1344, 1359, 1312, 1391);
        claim("LayerStructuresTest", 2, 1392, 1439, 1200, 1279);
        claim("LayerStructuresTest", 2, 1472, 1487, 1472, 1487);
        claim("LayerStructuresTest", 2, 1504, 1519, 1344, 1359);
        // Sites StructureSite picks by seed lie anywhere in their 384-block cell: a cell is claimed whole, but for
        // the boxes other tests claim in it.
        claim("LayerStructuresTest", 1, 1152, 1535, 1152, 1198);
        claim("LayerStructuresTest", 1, 1152, 1535, 1202, 1398);
        claim("LayerStructuresTest", 1, 1152, 1535, 1402, 1535);
        claim("LayerStructuresTest", 1, 1152, 1398, 1399, 1401);
        claim("LayerStructuresTest", 1, 1402, 1535, 1399, 1401);
        claim("LayerStructuresTest", 1, 1152, 1198, 1199, 1201);
        claim("LayerStructuresTest", 1, 1202, 1535, 1199, 1201);
        claim("LayerStructuresTest", 1, 2304, 2687, 2304, 2397);
        claim("LayerStructuresTest", 1, 2304, 2687, 2403, 2498);
        claim("LayerStructuresTest", 1, 2304, 2687, 2502, 2598);
        claim("LayerStructuresTest", 1, 2304, 2687, 2602, 2687);
        claim("LayerStructuresTest", 1, 2304, 2598, 2599, 2601);
        claim("LayerStructuresTest", 1, 2602, 2687, 2599, 2601);
        claim("LayerStructuresTest", 1, 2304, 2498, 2499, 2501);
        claim("LayerStructuresTest", 1, 2502, 2687, 2499, 2501);
        claim("LayerStructuresTest", 1, 2304, 2397, 2398, 2402);
        claim("LayerStructuresTest", 1, 2403, 2497, 2398, 2402);
        claim("LayerStructuresTest", 1, 2503, 2547, 2398, 2402);
        claim("LayerStructuresTest", 1, 2553, 2597, 2398, 2402);
        claim("LayerStructuresTest", 1, 2603, 2647, 2398, 2402);
        claim("LayerStructuresTest", 1, 2653, 2687, 2398, 2402);
        claim("LayerStructuresTest", 1, 2688, 3071, 2688, 2994);
        claim("LayerStructuresTest", 1, 2688, 3071, 3006, 3006);
        claim("LayerStructuresTest", 1, 2688, 2994, 2995, 3005);
        claim("LayerStructuresTest", 1, 3007, 3058, 2995, 3005);
        claim("LayerStructuresTest", 1, 3071, 3071, 2995, 3005);
        claim("LayerStructuresTest", 1, 2688, 3071, 3030, 3071);
        claim("LayerStructuresTest", 1, 2688, 3006, 3007, 3029);
        claim("LayerStructuresTest", 1, 3072, 3455, 3072, 3194);
        claim("LayerStructuresTest", 1, 3072, 3455, 3206, 3455);
        claim("LayerStructuresTest", 1, 3072, 3194, 3195, 3205);
        claim("LayerStructuresTest", 1, 3207, 3258, 3195, 3205);
        claim("LayerStructuresTest", 1, 3271, 3322, 3195, 3205);
        claim("LayerStructuresTest", 1, 3335, 3455, 3195, 3205);
        claim("LayerStructuresTest", 1, 3456, 3839, 3456, 3487);
        claim("LayerStructuresTest", 1, 3456, 3631, 3488, 3497);
        claim("LayerStructuresTest", 1, 3744, 3839, 3488, 3497);
        claim("LayerStructuresTest", 1, 3456, 3631, 3503, 3615);
        claim("LayerStructuresTest", 1, 3744, 3839, 3503, 3615);
        claim("LayerStructuresTest", 1, 3456, 3497, 3498, 3502);
        claim("LayerStructuresTest", 1, 3503, 3631, 3498, 3502);
        claim("LayerStructuresTest", 1, 3744, 3839, 3498, 3502);
        claim("LayerStructuresTest", 1, 3456, 3839, 3696, 3697);
        claim("LayerStructuresTest", 1, 3456, 3839, 3703, 3797);
        claim("LayerStructuresTest", 1, 3456, 3839, 3803, 3839);
        claim("LayerStructuresTest", 1, 3456, 3797, 3798, 3802);
        claim("LayerStructuresTest", 1, 3803, 3839, 3798, 3802);
        claim("LayerStructuresTest", 1, 3456, 3697, 3698, 3702);
        claim("LayerStructuresTest", 1, 3703, 3839, 3698, 3702);
        claim("LayerStructuresTest", 1, 3456, 3759, 3616, 3695);
        claim("LayerStructuresTest", 1, 3776, 3839, 3616, 3695);
        claim("LayerStructuresTest", 1, 3840, 4223, 3840, 4223);
        claim("LayerStructuresTest", 1, 4224, 4607, 4224, 4607);
        claim("LayerStructuresTest", 1, 11520, 11903, 11520, 11903);
        claim("LayerStructuresTest", 1, 11904, 12287, 11904, 12287);
        claim("LayerStructuresTest", 1, 12288, 12671, 12288, 12671);
        claim("LayerStructuresTest", 1, 12672, 13055, 12672, 12991);
        claim("LayerStructuresTest", 1, 12672, 13055, 13008, 13055);
        claim("LayerStructuresTest", 1, 12672, 12991, 12992, 13007);
        claim("LayerStructuresTest", 1, 13008, 13055, 12992, 13007);
        claim("LayerStructuresTest", 1, 13056, 13439, 13056, 13439);
        claim("LayerStructuresTest", 1, 13440, 13823, 13440, 13823);
        claim("LayerStructuresTest", 2, 1152, 1535, 1152, 1198);
        claim("LayerStructuresTest", 2, 1152, 1535, 1202, 1398);
        claim("LayerStructuresTest", 2, 1152, 1535, 1402, 1535);
        claim("LayerStructuresTest", 2, 1152, 1398, 1399, 1401);
        claim("LayerStructuresTest", 2, 1402, 1535, 1399, 1401);
        claim("LayerStructuresTest", 2, 1152, 1198, 1199, 1201);
        claim("LayerStructuresTest", 2, 1202, 1535, 1199, 1201);
        claim("LayerStructuresTest", 2, 2304, 2687, 2304, 2399);
        claim("LayerStructuresTest", 2, 2304, 2687, 2416, 2687);
        claim("LayerStructuresTest", 2, 2304, 2399, 2400, 2415);
        claim("LayerStructuresTest", 2, 2416, 2687, 2400, 2415);
        claim("LayerStructuresTest", 2, 2688, 3071, 2688, 3071);
        claim("LayerStructuresTest", 2, 3072, 3455, 3072, 3455);
        claim("LayerStructuresTest", 2, 3456, 3839, 3456, 3839);
        claim("LayerStructuresTest", 2, 3840, 4223, 3840, 4223);
        claim("LayerStructuresTest", 2, 4224, 4607, 4224, 4607);
        claim("LayerStructuresTest", 2, 11520, 11903, 11520, 11903);
        claim("LayerStructuresTest", 2, 11904, 12287, 11904, 12287);
        claim("LayerStructuresTest", 2, 12288, 12671, 12288, 12671);
        claim("LayerStructuresTest", 2, 12672, 13055, 12672, 12991);
        claim("LayerStructuresTest", 2, 12672, 13055, 13008, 13055);
        claim("LayerStructuresTest", 2, 12672, 12991, 12992, 13007);
        claim("LayerStructuresTest", 2, 13008, 13055, 12992, 13007);
        claim("LayerStructuresTest", 2, 13056, 13439, 13056, 13439);
        claim("LayerStructuresTest", 2, 13440, 13823, 13440, 13823);

        claim("LayerTerrainTest", 2, 1795, 1804, 1795, 1804);
        claim("LayerTerrainTest", 1, 896, 975, 896, 975);
        claim("LayerTerrainTest", 2, 896, 975, 896, 975);
        claim("LayerTerrainTest", 1, 700, 747, 700, 747);
        claim("LayerTerrainTest", 2, 700, 747, 700, 747);
        claim("LayerTerrainTest", 1, 1695, 1705, 1695, 1705);
        claim("LayerTerrainTest", 2, 1695, 1705, 1695, 1705);
        claim("LayerTerrainTest", 1, 1745, 1755, 1745, 1755);
        claim("LayerTerrainTest", 2, 1745, 1755, 1745, 1755);

        // Chunks only, so the layer is inferred.
        claim("LightSyncRingHoldTest", 1, -36800, -36641, 40000, 40159);
        row("LightSyncRingHoldTest", 1, -36048, -35937, 320, 3, 39968, 40047);

        row("LightSyncSafetyNetTest", 1, -40048, -39937, 320, 3, 39968, 40047);
        claim("LightSyncSafetyNetTest", 1, -38720, -38705, 40000, 40015);
        claim("LightSyncSafetyNetTest", 1, -38688, -38673, 40000, 40015);
        claim("LightSyncSafetyNetTest", 1, -38080, -38065, 40000, 40015);
        claim("LightSyncSafetyNetTest", 1, -38048, -38033, 40000, 40015);
        claim("LightSyncSafetyNetTest", 1, -37488, -37377, 39968, 40047);

        claim("LightWatchReportTest", 0, -34410, -33700, 39990, 40030);

        claim("M2SliceTest", 1, 9296, 9311, 9296, 9311);
        claim("M2SliceTest", 2, 9296, 9311, 9296, 9311);

        row("ChassisChecks", 1, 8992, 9008, 48, 11, 8992, 9008);
        claim("ChassisChecks", 1, 8992, 9488, 8992, 9008);

        // Each test reads and opens one worldgen chunk of layer 1 or 2, at x = z.
        claim("OpenedLavaFlowsTest", 2, 62464, 62479, 62464, 62479);
        claim("OpenedLavaFlowsTest", 2, 62528, 62543, 62528, 62543);
        claim("OpenedLavaFlowsTest", 2, 62592, 62607, 62592, 62607);
        claim("OpenedLavaFlowsTest", 1, 62656, 62671, 62656, 62671);

        row("OreCargoTest", 1, 3195, 3206, 64, 3, 3195, 3205);

        claim("OreHostTest", 1, 7399, 7417, 3007, 3009);
        claim("OreHostTest", 2, 7399, 7417, 3015, 3017);
        claim("OreHostTest", 3, 7399, 7417, 3023, 3025);
        claim("OreHostTest", 4, 7399, 7417, 3031, 3033);
        claim("OreHostTest", 5, 7399, 7417, 3039, 3041);
        claim("OreHostTest", 6, 7399, 7417, 3047, 3049);
        claim("OreHostTest", 1, 7024, 7135, 7040, 7135);

        claim("OrePlacementTest", 1, 7088, 7103, 2992, 3007);
        claim("OrePlacementTest", 1, 7792, 7807, 2992, 3007);
        claim("OrePlacementTest", 1, 8995, 9005, 2995, 3005);
        row("OrePlacementTest", 1, 9095, 9105, 32, 3, 2995, 3005);
        claim("OrePlacementTest", 1, 6992, 7007, 2992, 3007);
        claim("OrePlacementTest", 1, 7192, 7207, 2992, 3007);
        claim("OrePlacementTest", 2, 7192, 7207, 2992, 3007);
        claim("OrePlacementTest", 1, 7492, 7507, 2992, 3006);
        claim("OrePlacementTest", 1, 6400, 6495, 6400, 6495);
        claim("OrePlacementTest", 2, 6400, 6495, 6400, 6495);

        row("LiningStrainPassingTest", 5, 37638, 37656, 32, 3, 35598, 35616);
        row("LiningStrainTest", 5, 35590, 35608, 32, 41, 35590, 35608);
        row("LiningStrainTest", 4, 35590, 35608, 32, 12, 35590, 35608);
        row("HardRockTest", 1, 33593, 33607, 32, 11, 33593, 33607);
        claim("MagmaBeltTest", 6, 35184, 35311, 35184, 35311);
        row("ScabCrustTest", 6, 36192, 36207, 96, 26, 36192, 36207);
        claim("ScabCrustTest", 5, 36192, 36207, 36192, 36207);
        row("ScabsTest", 6, 36190, 36221, 96, 15, 36264, 36279);
        row("ScabWaysTest", 6, 37630, 37661, 96, 10, 36264, 36279);
        row("ScabAnswersTest", 6, 38590, 38621, 96, 17, 36264, 36279);
        // Bores on real ground: 25 for each of three lanes.
        row("ScabDrawTest", 6, 36832, 36911, 96, 3, 36832, 38463);
        claim("HardRockTest", 5, 33600, 33600, 33600, 33600);
        claim("OldChunkFloorTest", 4, 33395, 33405, 33395, 33405);
        claim("OldChunkFloorTest", 5, 33395, 33405, 33395, 33405);
        claim("OldChunkFloorTest", 5, 33427, 33437, 33395, 33405);
        claim("OldChunkFloorTest", 5, 33456, 33487, 33392, 33407);
        row("OldChunkFloorTest", 5, 33523, 33533, 32, 2, 33395, 33405);
        // The last floor is layer 6's (#2717).
        claim("OldChunkFloorTest", 6, 33427, 33437, 33395, 33405);
        claim("OldChunkFloorTest", 6, 33456, 33487, 33392, 33407);
        row("OldChunkFloorTest", 6, 33523, 33533, 32, 3, 33395, 33405);
        row("OldChunkFloorTest", UNBUILT, 33523, 33533, 32, 3, 33395, 33405);
        row("DeepLavaTest", 5, 33715, 33725, 32, 2, 33395, 33405);
        row("DeepLavaTest", 6, 33715, 33725, 32, 4, 33395, 33405);
        claim("DeepLavaTest", 6, 33837, 33859, 33394, 33406);
        // It decorates these chunks by hand and leaves them so: a test that loaded one would get it as they are.
        for (int layer = 0; layer <= UNBUILT; layer++) {
            claim("DrownedDeepOrderTest", layer, 101552, 101679, 100784, 100879);
            claim("DrownedDeepOrderTest", layer, 14352, 14479, 140784, 140879);
            claim("DrownedDeepOrderTest", layer, 14352, 14479, 142384, 142479);
            // Checkpoint's hall at the seed's furthest site.
            claim("DrownedDeepOrderTest", layer, -3504, -3361, 3200, 3311);
        }
        claim("OutpostHabitabilityTest", 1, 6391, 6409, 9491, 9509);
        claim("OutpostHabitabilityTest", 1, 6451, 6469, 9491, 9509);
        claim("OutpostHabitabilityTest", 6, 6571, 6589, 9491, 9509);
        claim("OutpostHabitabilityTest", UNBUILT, 6515, 6525, 7395, 7405);

        claim("OutpostLeakTest", 1, 6631, 6649, 9491, 9509);
        claim("OutpostLeakTest", 1, 6947, 6965, 9491, 9509);
        claim("OutpostLeakTest", UNBUILT, 6575, 6585, 7395, 7405);

        // SettlingRooms slots 40 to 46 (44 in layer 1, the rest in layer 3): each zone's four chunks, which it forces.
        row("OutpostNoiseTest", 3, 12144, 12175, 64, 4, 9584, 9615);
        claim("OutpostNoiseTest", 1, 12400, 12431, 9584, 9615);
        row("OutpostNoiseTest", 3, 12464, 12495, 64, 2, 9584, 9615);
        claim("OutpostNoiseTest", 5, 12592, 12623, 9584, 9615);

        claim("OutpostRiskLineTest", 1, 6755, 6773, 9491, 9509);
        claim("OutpostRiskLineTest", 1, 6883, 6901, 9491, 9509);
        // The kit hall's zone, every chunk of which the test forces.
        claim("OutpostNoiseSweepTest", 1, 12976, 13023, 9472, 9519);

        claim("OutpostRiskLineTest", UNBUILT, 6823, 6833, 7395, 7405);

        claim("OutpostLateGroundTest", 1, 15344, 15391, 9584, 9615);

        claim("OutpostSettlingReloadTest", 1, 10353, 10383, 9585, 9615);

        claim("OutpostSettlingSweepTest", 1, 9691, 9709, 9491, 9509);

        claim("OutpostSettlingTest", 1, 9291, 9309, 9491, 9509);
        row("OutpostSettlingTest", 1, 9649, 9679, 64, 10, 9585, 9615);
        row("OutpostSettlingTest", 1, 10865, 10895, 64, 4, 9585, 9615);

        row("OutpostTest", 1, 7991, 8009, 100, 4, 7191, 7209);
        claim("OutpostTest", 1, 8331, 8349, 7191, 7209);
        claim("OutpostTest", 1, 8391, 8409, 7191, 7209);
        claim("OutpostTest", 1, 8491, 8509, 7191, 7209);
        row("OutpostTest", 1, 8691, 8709, 100, 3, 7191, 7209);
        row("OutpostTest", 1, 9091, 9109, 100, 3, 7191, 7209);
        row("OutpostTest", 1, 9591, 9609, 100, 6, 7191, 7209);
        claim("OutpostTest", 1, 10291, 10309, 7191, 7209);
        claim("OutpostTest", 1, 10391, 10409, 7191, 7209);
        claim("OutpostTest", 1, 10191, 10211, 7191, 7209);
        claim("OutpostTest", 1, 10691, 10711, 7191, 7209);
        claim("OutpostTest", 1, 8991, 9019, 7191, 7209);
        claim("OutpostTest", 2, 8498, 8503, 7198, 7203);

        claim("OvergrowthTest", 1, 4990, 5900, 6590, 6610);
        claim("OvergrowthVeneerTest", 1, 4990, 5740, 6890, 6910);
        // Each stage is an outpost hall at the floor of layer 1.
        claim("PadCommuteTest", 3, 7690, 7710, 7590, 7610);
        row("PadTest", 1, 11990, 12010, 100, 23, 7590, 7610);
        claim("PadTest", 6, 13670, 13690, 7590, 7610);

        claim("PodAttachmentTest", 1, 1998, 2002, 1998, 2002);
        claim("PodAttachmentTest", 2, 1998, 2002, 1998, 2002);

        claim("PodCoatTest", 1, 1898, 1902, 1898, 1902);
        row("PodCoolantTest", 1, 47995, 48006, 48, 2, 48411, 48421);
        claim("PodCoatTest", 2, 1898, 1902, 1898, 1902);

        claim("PodBraceTest", 1, 4095, 4105, 3795, 3805);
        claim("PodBraceTest", 1, 4195, 4205, 3795, 3805);

        // Seven sites four chunks apart: each is its chunk and the eight round it, which the test needs unloaded.
        row("PodChunkLoadTest", 0, 55984, 56031, 64, 7, 55984, 56031);

        claim("FuseBoxTest", 1, 9795, 9804, 3395, 3405);
        claim("FuseBoxTest", 1, 9859, 9868, 3395, 3405);
        claim("FuseBoxTest", 2, 9925, 9935, 3395, 3405);
        claim("FuseBoxTest", 2, 9955, 9977, 3395, 3405);
        claim("FuseBoxTest", 2, 9985, 10007, 3395, 3405);
        claim("FuseBoxTest", 1, 10015, 10025, 3395, 3405);
        claim("PodDrillTest", 0, 3123, 3134, 2995, 3005);
        claim("PodDrillTest", 0, 3187, 3198, 2995, 3005);
        claim("PodDrillTest", 1, 3947, 3974, 2987, 3013);
        claim("PodDrillTest", 1, 3251, 3260, 2995, 3004);
        claim("PodDrillTest", 1, 3315, 3324, 2995, 3004);
        claim("PodDrillTest", 1, 2995, 3006, 2995, 3005);
        claim("PodDrillTest", 1, 3059, 3070, 2995, 3005);
        claim("PodDrillTest", 1, 3379, 3390, 2995, 3005);
        claim("PodDrillTest", 1, 3443, 3454, 2995, 3005);
        claim("PodDrillTest", 1, 3419, 3430, 2995, 3005);
        claim("PodDrillTest", 1, 3459, 3470, 2995, 3005);
        row("PodDrillTest", 1, 3635, 3646, 64, 5, 2995, 3005);
        row("PodDrillTest", 1, 4019, 4030, 64, 3, 2995, 3005);
        claim("PodDrillTest", 1, 3509, 3515, 2997, 3003);
        claim("PodDrillTest", 1, 4275, 4286, 2995, 3005);
        claim("PodDrillTest", 1, 4339, 4350, 2995, 3005);
        claim("PodDrillTest", 1, 4403, 4414, 2995, 3005);
        claim("PodDrillTest", 1, 4467, 4478, 2995, 3005);
        claim("PodDrillTest", 2, 3509, 3515, 2997, 3003);
        claim("PodDrillTest", LAST, 3573, 3579, 2997, 3003);
        claim("PodDrillTest", LAST, 4213, 4219, 2997, 3003);
        claim("PodDrillTest", UNBUILT, 3123, 3134, 2995, 3005);
        claim("PodDrillTest", UNBUILT, 3187, 3198, 2995, 3005);
        row("PodDrillTest", 1, 9295, 9306, 64, 6, 2995, 3005);

        // Rooms 32 apart, 23 across with their shells, for the pods that cross a hole of their own size.
        claim("PodOverShaftTest", 1, 27988, 28012, 2988, 5028);

        claim("PodDriveStepTest", 1, 4259, 4270, 2995, 3005);
        claim("PodDriveStepTest", 1, 4259, 4270, 3011, 3021);
        claim("PodDriveStepTest", 1, 4259, 4270, 3027, 3037);
        claim("PodDriveStepTest", 1, 4259, 4270, 3043, 3053);
        claim("PodDriveStepTest", 1, 4259, 4270, 3059, 3069);
        claim("PodDriveStepTest", 1, 4259, 4270, 3075, 3085);
        claim("PodDriveStepTest", 1, 4259, 4270, 3091, 3101);
        claim("PodDriveStepTest", 1, 4259, 4270, 3107, 3117);
        claim("PodDriveStepTest", 1, 4259, 4270, 3123, 3133);
        claim("PodDriveStepTest", 1, 4259, 4270, 3139, 3149);
        claim("PodDriveStepTest", 1, 4259, 4270, 3155, 3165);
        claim("PodDriveStepTest", 1, 4259, 4270, 3171, 3181);
        claim("PodDriveStepTest", 1, 4259, 4270, 3187, 3197);
        claim("PodDriveStepTest", 1, 4259, 4270, 3203, 3213);
        claim("PodDriveStepTest", 1, 4259, 4270, 3219, 3229);
        claim("PodDriveStepTest", 1, 4259, 4270, 3235, 3245);
        claim("PodDriveStepTest", 1, 4259, 4270, 3251, 3261);
        claim("PodDriveStepTest", 1, 4259, 4270, 3267, 3277);
        claim("PodDriveStepTest", 1, 4259, 4270, 3283, 3293);
        claim("PodDriveStepTest", 1, 4259, 4270, 3299, 3309);

        claim("PodFuelTripTest", 1, 7396, 7410, 7396, 7404);
        claim("PodFuelTripTest", 1, 7426, 7440, 7396, 7404);

        claim("PodHardLandingTest", 1, 2398, 2402, 2398, 2402);
        row("PodHardLandingTest", 1, 2498, 2502, 50, 5, 2398, 2402);
        row("PodHardLandingTest", 1, 2796, 2812, 50, 4, 2398, 2402);

        row("PodHazardCuesTest", 1, 9793, 9807, 48, 7, 9793, 9807);

        row("PodLavaWatchTest", 1, 6996, 7021, 64, 16, 5696, 5704);

        claim("PodLightsTest", 0, 3040, 3055, 3040, 3055);
        claim("PodLightsTest", 0, 5600, 5615, 5600, 5615);
        claim("PodLightsTest", 1, 3498, 3502, 3498, 3502);

        // A grid of 5 by 9 plots, row by row: CrewBelowTest.Plot.
        for (int south = 0; south < 9 * 40; south += 40) {
            row("CrewBelowTest", 1, 4955, 5010, 80, 5, 49015 + south, 49024 + south);
        }

        row("PodLinerTest", 1, 5199, 5210, 48, 26, 3411, 3421);

        row("PodLiningDrillTest", 1, 3695, 3706, 64, 5, 3295, 3305);

        row("PodNearLethalLandingTest", 1, 22000, 22014, 64, 6, 22000, 22008);

        // The Drifter arenas from slot 16 (DrifterArenas.slot).
        claim("PodListeningTest", 0, 9216, 9232, 10240, 10256);
        claim("PodListeningTest", 0, 9216, 9232, 10304, 10320);
        claim("PodListeningTest", 0, 9216, 9232, 10368, 10384);
        claim("PodListeningTest", 0, 9216, 9232, 10432, 10448);
        claim("PodListeningTest", 0, 9216, 9232, 10496, 10512);

        row("PodSonarTest", 1, 6973, 7027, 64, 19, 6973, 7027);
        claim("PodSonarTest", 1, 8189, 8243, 6973, 7027);
        claim("PodSonarTest", 1, 8273, 8361, 6973, 7027);
        claim("PodSonarTest", 1, 8573, 8627, 6973, 7027);
        claim("PodSonarTest", 1, 8637, 8691, 6973, 7027);
        claim("PodSonarTest", 1, 8701, 8773, 6973, 7027);
        claim("PodSonarTest", 1, 9073, 9127, 6973, 7027);
        claim("PodSonarTest", 1, 9137, 9225, 6973, 7027);

        row("PodSounderTest", 1, 5993, 6007, 48, 21, 3593, 3607);

        claim("PodSprintTest", 1, 18990, 19999, 18990, 19999);

        claim("PodStatsTest", 1, 3996, 4009, 2996, 3005);
        claim("PodStatsTest", 1, 4061, 4067, 2997, 3003);
        claim("PodStatsTest", 1, 4125, 4131, 2997, 3003);
        claim("PodStatsTest", 2, 4061, 4067, 2997, 3003);

        claim("PodUnderWaterTest", 1, 21632, 21663, 27504, 27647);
        claim("PodUnderWaterTest", 3, 21696, 21727, 27504, 27647);
        claim("PodUnderWaterTest", UNBUILT, 21760, 21791, 27504, 27647);

        claim("ProspectorChassisTest", 1, 3394, 3406, 2994, 3006);
        claim("ProspectorChassisTest", 1, 3698, 3702, 3698, 3702);
        claim("ProspectorChassisTest", 1, 3798, 3802, 3798, 3802);
        claim("ProspectorChassisTest", 1, 3632, 3743, 3488, 3615);

        claim("PlayLogTest", 1, 51990, 52030, 2990, 3010);
        claim("PlayLogTest", 1, 52054, 52094, 2990, 3010);
        claim("PlayLogTest", 1, 52118, 52158, 2990, 3010);
        claim("PlayLogTest", 1, 52182, 52222, 2990, 3010);
        claim("PlayLogTest", 1, 52246, 52286, 2990, 3010);
        claim("PlayLogTest", 1, 52310, 52350, 2990, 3010);
        claim("PlayLogTest", 1, 52374, 52414, 2990, 3010);
        claim("PlayLogTest", 1, 52438, 52478, 2990, 3010);
        claim("PlayLogTest", 1, 52502, 52542, 2990, 3010);
        claim("PlayLogTest", 1, 52566, 52606, 2990, 3010);
        claim("PlayLogTest", 1, 52630, 52670, 2990, 3010);
        claim("PlayLogTest", 1, 52694, 52734, 2990, 3010);
        claim("PlayLogTest", 1, 52758, 52798, 2990, 3010);
        claim("PlayLogTest", 1, 52822, 52862, 2990, 3010);
        claim("PlayLogTest", 1, 52886, 52926, 2990, 3010);

        claim("RampUpTest", 1, 46995, 47006, 2995, 3005);
        claim("RampUpTest", 1, 47059, 47070, 2995, 3005);

        claim("RepairStationTest", 1, 27392, 27407, 27392, 27407);
        claim("RepairStationTest", 1, 27488, 27503, 27488, 27503);
        claim("RepairStationTest", 1, 27600, 27615, 27600, 27615);
        claim("RepairStationTest", 1, 27696, 27711, 27696, 27711);
        claim("RepairStationTest", 2, 27392, 27407, 27392, 27407);
        claim("RepairStationTest", 2, 27488, 27503, 27488, 27503);
        claim("RepairStationTest", 2, 27600, 27615, 27600, 27615);
        claim("RepairStationTest", 2, 27696, 27711, 27696, 27711);

        claim("RetainedOnFootTest", 0, 7424, 7439, 7424, 7439);
        claim("RetainedOnFootTest", 0, 7424, 7439, 7488, 7503);
        claim("RetainedOnFootTest", 0, 7424, 7439, 7552, 7567);
        claim("RetainedOnFootTest", 0, 7424, 7439, 7616, 7631);
        claim("RetainedOnFootTest", 0, 7424, 7439, 7680, 7695);
        claim("RetainedOnFootTest", 0, 7424, 7439, 7744, 7759);
        claim("RetainedOnFootTest", 0, 7424, 7439, 7808, 7823);
        claim("RetainedOnFootTest", 0, 7424, 7439, 7872, 7887);
        claim("RetainedOnFootTest", 0, 7424, 7439, 7936, 7951);
        claim("RetainedOnFootTest", 0, 7424, 7439, 8000, 8015);
        claim("RetainedOnFootTest", 0, 7424, 7439, 8064, 8079);
        claim("RetainedOnFootTest", 0, 7424, 7439, 8128, 8143);
        claim("RetainedOnFootTest", 0, 7424, 7439, 8192, 8207);
        claim("RetainedOnFootTest", 0, 7424, 7439, 8256, 8271);
        claim("RetainedOnFootTest", 0, 7424, 7439, 8320, 8335);
        claim("RetainedOnFootTest", 0, 7424, 7439, 8384, 8399);

        row("ReturnGaugeTest", 1, 51996, 52004, 16, 10, 51996, 52004);
        claim("ReturnGaugeTest", 0, 52140, 52148, 51996, 52004);

        claim("RetainedTest", 0, 6400, 6415, 6400, 6415);
        claim("RetainedTest", 0, 6400, 6415, 6464, 6479);
        claim("RetainedTest", 0, 6400, 6415, 6592, 6607);
        claim("RetainedTest", 0, 6400, 6415, 6656, 6671);
        claim("RetainedTest", 0, 6400, 6415, 6720, 6735);
        claim("RetainedTest", 0, 6400, 6415, 6784, 6799);
        claim("RetainedTest", 0, 6400, 6415, 6848, 6863);
        claim("RetainedTest", 0, 6400, 6415, 6912, 6927);
        claim("RetainedTest", 0, 6400, 6415, 6976, 6991);
        claim("RetainedTest", 0, 6400, 6415, 7040, 7055);
        claim("RetainedTest", 0, 6400, 6415, 7104, 7119);
        claim("RetainedTest", 0, 6400, 6415, 7232, 7247);
        claim("RetainedTest", 0, 6400, 6415, 7296, 7311);
        claim("RetainedTest", 0, 6400, 6415, 7360, 7375);
        claim("RetainedTest", 0, 6400, 6415, 7424, 7439);
        claim("RetainedTest", 1, 7204, 7212, 7204, 7212);
        claim("RetainedTest", 2, 7204, 7212, 7204, 7212);
        claim("RetainedTest", 2, 7268, 7276, 7204, 7212);
        // The treads drill west through the arena wall into the chunks beyond (#1089).
        claim("RetainedTest", 0, 6336, 6399, 6592, 6607);
        claim("RetainedTest", 0, 6336, 6399, 6784, 6799);

        claim("RescueTugTest", 1, 26999, 27013, 26999, 27013);

        claim("RoomCarverSendTest", 1, 26403, 26411, 26403, 26411);
        claim("RoomCarverSendTest", 1, 26803, 26811, 26803, 26811);
        claim("RoomCarverSendTest", 2, 26601, 26615, 26601, 26615);

        claim("SealedRoomArrivalLightTest", 1, -60016, -59985, 59984, 60015);

        // The campaign level's chunk (2688, 2500) at layer 1, forced for a mock the seam test holds there (index 3).
        claim("SeamStreamingTest", 1, 43008, 43023, 40000, 40015);

        row("ShapedChargeTest", 1, 4001, 4031, 64, 6, 5385, 5415);
        claim("ShapedChargeTest", 1, 4352, 4527, 5344, 5455);
        row("SidewaysChargeTest", 1, 4081, 4111, 64, 15, 5785, 5815);
        // SettlingRooms slots 70 to 75 in layer 3: each zone's four chunks.
        row("SleeperSettlingTest", 3, 14064, 14095, 64, 3, 9584, 9615);
        claim("SleeperSettlingPacingTest", 3, 14256, 14287, 9584, 9615);
        row("SleeperSettlingTest", 3, 14320, 14351, 64, 2, 9584, 9615);

        row("ChassisChecks", 1, 10992, 11008, 48, 10, 8992, 9008);
        row("ChassisChecks", 1, 11992, 12008, 48, 10, 8992, 9008);
        row("ChassisChecks", 1, 12992, 13008, 48, 10, 8992, 9008);
        row("ChassisChecks", 1, 13992, 14008, 48, 10, 8992, 9008);

        claim("StructureLightBorderTest", 1, 15456, 15503, 15456, 15519);
        claim("StructureLightBorderTest", 1, 18464, 18527, 15584, 15647);
        claim("StructureLightBorderTest", 1, 16576, 16623, 15552, 15615);
        claim("StructureLightBorderTest", 1, 41488, 41551, 15584, 15631);

        row("SuitPacingTest", UNBUILT, 7395, 7405, 64, 3, 7395, 7405);

        claim("SuitTimerTest", 0, 6395, 6405, 7395, 7405);
        claim("SuitTimerTest", 1, 6443, 6453, 7395, 7405);
        claim("SuitTimerTest", 2, 6491, 6501, 7395, 7405);
        row("SuitTimerTest", UNBUILT, 6595, 6605, 100, 8, 7395, 7405);

        row("SuitTracksTest", UNBUILT, 7595, 7605, 50, 4, 7395, 7405);

        claim("SurfaceBreachTest", 0, 2499, 2501, 2499, 2501);
        claim("SurfaceBreachTest", 0, 2599, 2601, 2599, 2601);
        claim("SurfaceBreachTest", 1, 2499, 2501, 2499, 2501);
        claim("SurfaceBreachTest", 1, 2599, 2601, 2599, 2601);

        claim("SurfaceTerrainTest", 0, -1040, 1040, -1040, 1040);

        claim("SurfaceWritesTest", 0, 16001590, 16001625, 16001590, 16001625);

        row("ChassisChecks", 1, 9992, 10008, 48, 11, 8992, 9008);

        claim("TallyTest", 0, 6800, 6815, 6800, 6815);
        claim("TallyTest", 0, 6800, 6815, 6864, 6879);
        claim("TallyTest", 0, 6800, 6815, 6928, 6943);
        claim("TallyTest", 0, 6800, 6815, 6992, 7007);
        claim("TallyTest", 0, 6800, 6815, 7056, 7071);
        claim("TallyTest", 0, 6800, 6815, 7120, 7135);
        claim("TallyTest", 0, 6800, 6815, 7184, 7199);
        claim("TallyTest", 0, 6800, 6815, 7248, 7263);
        claim("TallyTest", 0, 6800, 6815, 7376, 7391);
        claim("TallyTest", 0, 6800, 6815, 7440, 7455);
        claim("TallyTest", 0, 6800, 6815, 7504, 7519);
        claim("TallyTest", 0, 6800, 6815, 7568, 7583);
        claim("TallyTest", 0, 6800, 6815, 7632, 7647);
        claim("TallyTest", 0, 6800, 6815, 7696, 7711);
        claim("TallyTest", 0, 6800, 6815, 7760, 7775);
        claim("TallyTest", 0, 52000, 52015, 52000, 52015);
        claim("TallyTest", 1, 6800, 6815, 7824, 7839);
        claim("TallyTest", 1, 6800, 6815, 7888, 7903);

        claim("TeleportArrivalTest", 0, 13984, 14031, -16, 31);

        row("TetherTest", 1, 16999, 17051, 64, 3, 16999, 17027);

        claim("ThrownKitPacingTest", 1, 7751, 7801, 5375, 5425);
        claim("ThrownKitPacingTest", 1, 7815, 7865, 5375, 5425);
        claim("ThrownKitPacingTest", 1, 8391, 8441, 5375, 5425);

        row("ThrownKitTest", 1, 6983, 7033, 64, 12, 5375, 5425);
        row("ThrownKitTest", 1, 7879, 7929, 64, 8, 5375, 5425);
        claim("ThrownKitTest", 1, 8455, 8505, 5375, 5425);

        claim("TowingTest", 1, 2098, 2102, 2098, 2102);
        claim("TowingTest", 1, 2198, 2202, 2198, 2202);
        claim("TowingTest", 1, 2297, 2303, 2297, 2303);
        claim("TowingTest", 1, 15639, 15681, 15107, 15121);
        claim("TowingTest", 1, 14999, 15041, 15007, 15019);
        claim("TowingTest", 1, 15099, 15141, 15007, 15019);
        row("TowingTest", 1, 15299, 15341, 100, 5, 15007, 15019);
        claim("TowingTest", 1, 15149, 15269, 15007, 15019);
        row("TowingTest", 1, 15294, 15328, 128, 3, 15102, 15120);
        claim("TowingTest", 1, 15358, 15392, 15102, 15120);
        claim("TowingTest", 1, 16099, 16165, 15007, 15019);
        claim("TowingTest", 2, 2098, 2102, 2098, 2102);
        claim("TowingTest", 2, 2198, 2202, 2198, 2202);
        claim("TowingTest", 2, 2297, 2303, 2297, 2303);
        claim("TowNeverJumpsTest", 1, 16399, 16441, 14335, 14869);
        claim("TowNeverJumpsTest", 1, 16399, 16441, 14079, 14325);
        // From the one a teleporter takes a tower, a kilometre off, to the other.
        claim("TowNeverJumpsTest", 1, 16463, 16505, 14335, 14357);
        claim("TowNeverJumpsTest", 1, 17463, 17505, 14335, 14357);
        claim("TowThroughRealRockTest", 4, 17599, 17649, 19899, 19925);
        claim("TowThroughRealRockTest", 1, 17584, 17839, 20048, 20111);
        // A lane of 6 for each pair of pod sizes, room for eight sizes.
        claim("TowTightBoreTest", 1, 16399, 16441, 14999, 15385);
        claim("TowTightBoreTest", 1, 16399, 16421, 14983, 14992);
        claim("TowTightBoreTest", 1, 16399, 16425, 14887, 14909);
        claim("TowTightBoreTest", 1, 16399, 16425, 14919, 14941);
        claim("TowTightBoreTest", 1, 16399, 16425, 14951, 14973);
        claim("TowRescueHintTest", 2, 120000, 120335, 120000, 120015);

        claim("VoidBelowTest", 1, 9096, 9104, 9146, 9154);
        claim("VoidBelowTest", 2, 9096, 9104, 9146, 9154);
        claim("VoidBelowTest", 1, 9196, 9204, 9146, 9154);
        claim("VoidBelowTest", 2, 9196, 9204, 9146, 9154);
        claim("VoidBelowTest", 1, 9296, 9304, 9146, 9154);
        claim("VoidBelowTest", 2, 9296, 9304, 9146, 9154);
        claim("VoidBelowTest", 1, 9396, 9404, 9146, 9154);
        claim("VoidBelowTest", 2, 9396, 9404, 9146, 9154);
        claim("VoidBelowTest", 1, 9496, 9504, 9146, 9154);
        claim("VoidBelowTest", 2, 9496, 9504, 9146, 9154);
        claim("VoidBelowTest", 1, 9596, 9604, 9146, 9154);
        claim("VoidBelowTest", 2, 9596, 9604, 9146, 9154);
        claim("VoidBelowTest", 1, 9696, 9704, 9146, 9154);
        claim("VoidBelowTest", 2, 9696, 9704, 9146, 9154);
        row("VoidBelowTest", 1, 9796, 9804, 100, 3, 9146, 9154);

        claim("WorkOrdersTest", 0, 14000, 14015, 14000, 14015);
        claim("WorkOrdersTest", 0, 14992, 15007, 14992, 15007);

        claim("WreckTest", 2, 2400, 2415, 2400, 2415);
        claim("WreckTest", 1, 4597, 4603, 2997, 3003);

        // One area for all the sites: each site's wrecks lie up to 262 blocks off it, and no other test's wreck may
        // be in a locator's reach (256).
        claim("WreckLocatorTest", 1, -1520, 5120, -5520, -4880);
        // The nine spacing cells round cell (130, -130) of layer 2, one of whose wreck sites it loads.
        claim("ProspectorTrailTest", 2, 49536, 50687, -50304, -49153);
        // The wreck site nobody visits, and the chunk that is saved to disk.
        claim("WreckLocatorTest", 2, 46080, 46463, -46080, -45697);
        claim("WreckLocatorTest", 1, -30000, -29985, -30000, -29985);
        claim("WreckLocatorTest", 1, -31200, -31185, -31200, -31185);
        claim("WreckLocatorTest", 1, -30400, -30385, -30400, -30385);
        // The chunk asked about while it unloads, and the one at the edge of the loaded ground with its ticket.
        claim("WreckLocatorTest", 1, -29600, -29585, -29600, -29585);
        claim("WreckLocatorTest", 1, -29200, -29137, -29200, -29185);
        claim("TransmissionsTest", 1, 28368, 28447, 28368, 28447);
        claim("TransmissionsTest", 2, 28368, 28447, 28368, 28447);
        claim("TransmissionsTest", 2, 28576, 28639, 28576, 28639);
        // One bore for each different pod the later starts hand out.
        row("LaterStartDescentTest", 1, 33997, 34003, 32, 25, 33997, 34003);
        // One Mole-wide bore a case, with its stone walls and their shell; the last rises into the surface band.
        row("TugShaftDescentTest", 1, 11268, 11273, 32, 8, 11268, 11273);
        claim("TugShaftDescentTest", 0, 11428, 11433, 11268, 11273);
        // The seat sweep: a bore for each pod, one over another, cut to fit it.
        claim("TugShaftDescentTest", 1, 11526, 11532, 11270, 11276);

        // One surface column, AbsoluteWritesTest.CLAIMED_X and _Z: the column east of it is left unclaimed on purpose.
        claim("AbsoluteWritesTest", 0, 70000, 70000, 70000, 70000);
        String spawn =
                "stages inside the spawn square, which every test world shares (the colony, the content surveys)";
        exempt("CampaignAtmosphereTest", spawn);
        exempt("CampaignContentTest", spawn);
        // Bores campaign_sample's dig yard in a batch of its own and puts the blocks back (#2230).
        exempt(
                "ObjectiveLineTest",
                "one pod in layer 1 under the hangar, added and discarded in one tick, and no block changed");
        exempt("FuseFindsTest", "waits on its own test box's chunk and changes no block");
        exempt("FirstDiveTest", "a batch of its own, which restores the pad's columns it bores");
        exempt("ColonyInteriorLightTest", spawn);
        exempt("ColonyPhonographTest", spawn);
        exempt("ColonyPlacementTest", spawn);
        exempt("ColonyRoadTest", spawn);
        exempt(
                "ConduitCrateCaveTest",
                "its Conduit case stages at the Conduit, inside the spawn square, and puts back every block it sets within"
                        + " the one tick");
        // The clearance case: one chunk of layer 1, filled with rock and cut with its hollows.
        claim("ConduitCrateCaveTest", 1, 212992, 213007, 212992, 213007);
        claim("ColonyRoadTest", 0, 130000, 130015, 130000, 130015);
        claim("ColonyRoadTest", 0, 130040, 130131, 130000, 130031);
        // Each room is 83 blocks across with its shell, and its chunks are held 15 blocks further (TowerRoom).
        // The tower's two classes take turns along the one line of rooms, in threes: no room is both classes'.
        row("LightTowerTest", 1, 150000, 150127, 160, 3, 150000, 150127);
        row("LightTowerCrewTest", 1, 150480, 150607, 160, 3, 150000, 150127);
        row("LightTowerTest", 1, 150960, 151087, 160, 3, 150000, 150127);
        row("LightTowerCrewTest", 1, 151440, 151567, 160, 3, 150000, 150127);
        // The rooms past the tower by unloaded chunks: far enough that their tickets load nothing it needs unloaded.
        claim("LightTowerCrewTest", 1, 152240, 152687, 150000, 150127);
        // The tower by unloaded chunks: the forced chunk (9500, 9375), the three rings round it, and the two rings more
        // that a neighbour's ticket loads, so no other class holds a chunk that reaches the third.
        claim("LightTowerTest", 1, 151920, 152095, 149920, 150095);
        // Wherever the suite puts the test's own structure: they wait on the columns just past it, and change nothing.
        String pastStructure = "waits for the columns just past its own GameTest structure to take entities";
        exempt("OreProcessorTest", pastStructure);
        exempt("TerminalFrameworkTest", pastStructure);
        exempt("UpgradeTerminalTest", pastStructure);
        exempt("FoundingMoleHangarTest", spawn);
        exempt("WriteOffTest", spawn);
        claim("WriteOffTest", 0, 171008, 171023, 171008, 171023);
        claim("WriteOffTest", 0, 171328, 171343, 171008, 171023);
        claim("WriteOffTest", 0, 171648, 171663, 171008, 171023);
        claim("WriteOffTest", 0, 171968, 171983, 171008, 171023);
        exempt("GateBreakerTest", spawn);
        exempt("HangarHatchTest", spawn);
        exempt("HangarPodReachTest", spawn);
        claim("HangarHatchTest", 0, 170000, 170031, 170000, 170015);
        claim("CrashedLanderTest", 0, 172019, 172133, 171000, 171128);
        claim("LateStalkTest", 0, 401600, 401631, 401600, 401615);
        claim("LoadedBlocksTest", 1, 400000, 400015, 400000, 400015);
        exempt("HaulRoadLampReachTest", spawn);
        exempt("HaulRoadSalvageTest", "sets a pad in campaign_sample's yard and restores it within the one tick");
        exempt("HaulRoadToolboxTest", spawn);
        exempt("HaulRoadTest", spawn);
        claim("HaulRoadTest", 0, 130984, 131080, 129984, 130048);
        exempt("GrainedCrustDecoyTest", spawn);
        exempt("HandbookChaptersOneToFiveTest", spawn);
        exempt("LayerAtmosphereTest", spawn);
        exempt("PencilPathsTest", spawn);
        exempt("RescueTugHangarTest", spawn);
        exempt("SalvageBootstrapTest", spawn);
        exempt("SalvageLotsTest", spawn);
        exempt(
                "RoadRulesTest",
                "stands on the Haul Road the colony built, in a batch of its own, and discards what it makes");
        exempt(
                "ArrivalPathTest",
                "walks the Haul Road the colony built, in a batch of its own, and puts back the vein it drills");
        exempt(
                "RoadArrivalTest",
                "stands on the Haul Road the colony built, west of the pad, in batches of its own, and discards what it"
                        + " makes");
        exempt("TugDockingTest", spawn);
        exempt("TownBayGuardTest", spawn);
        exempt("TowOutOfSightTest", spawn);
        claim("TowOutOfSightTest", 0, 172000, 172015, 172000, 172015);
        claim("TowOutOfSightTest", 0, 172000, 172015, 172320, 172335);
        exempt("ServiceApronTest", spawn);
        String structure =
                "stages at its own GameTest structure, which the runner places at a different spot of the world per run";
        exempt("FlueScrapeTest", structure);
        exempt("GiantFungusTest", structure);
        exempt("PhonographTest", structure);
        exempt(
                "PodCollisionTest",
                structure + "; it also holds the chunks its drop lanes reach, up to 18 blocks past the structure");
        exempt("PodSyncTest", structure);
        exempt("StalkCollapseTest", structure);
        String ownDimension =
                "stages only in deepcharter:campaign_full, a dimension of its own that the guards do not check";
        exempt("CampaignTerrainTest", ownDimension);
        exempt("ClaimFeaturesTest", ownDimension);
        exempt("SharedSectionMapLightTest", ownDimension);
        exempt("TheClaimTest", ownDimension);
        exempt("ZoneFillHostsTest", ownDimension);
        exempt("ContinuityEventTest", "stages only in the Nether, which the guards do not check");
        exempt(
                "InlineDimensionTypeTest",
                "stages only in deepcharter:inline_type, a dimension of its own that the guards do not check");
        exempt(
                "OddChassisTest",
                "its sites are staged by ChassisChecks, whose claims cover them; a call on the test's own stack is not checked");
        exempt("TallChassisTest", "stages through ChassisChecks, whose claims cover its sites, as OddChassisTest does");
        exempt(
                "ShippedChassisTest",
                "stages through ChassisChecks, whose claims cover its sites, as OddChassisTest does");
        exempt(
                "ObtainableItemsTest",
                "only reads the layer structure sites the world generates, the cells LayerStructuresTest claims");
        String layerDimensions =
                "stages only in the layer dimensions, which the guards do not check; SeamSite's index keeps"
                        + " the seam tests' sites apart";
        exempt("CheckpointTest", "only reads the hall that the world generates, inside the spawn square");
        exempt("SeamAscentTest", layerDimensions);
        exempt("SeamSwapTest", layerDimensions);
        exempt("SeamDataAheadTest", layerDimensions);
        exempt(
                "CampaignCostTest",
                "measures a world of its own, deepcharter:campaign_layer_1, which no other test stages in");
    }
}
