package io.github.pkeppeler.deepcharter.pod;

/**
 * Server entry point for pods, called from DeepCharter.
 * Each part of the pod feature registers itself from here, one line per part.
 */
public final class PodInit {
    private PodInit() {}

    public static void init() {
        PodRegistry.register();
        HullLosses.init();
        PodRenames.init();
        PodCommands.init();
        PodMovement.init();
        PodLoad.init();
        PodLooseOre.init();
        PodSprint.init();
        HardLanding.init();
        PodCollisions.init();
        PodCues.init();
        PodDrill.init();
        HardRock.init();
        FuseBox.init();
        PodCargo.init();
        PodMenu.init();
        PodDump.init();
        PodFuelSlot.init();
        PodFuel.init();
        PodComponents.init();
        PodCoat.init();
        PodLights.init();
        PodLining.init();
        PodPress.init();
        PodLiner.init();
        LiningStrain.init();
        PodTroubles.register(pod -> LiningStrain.sign(pod).isPresent());
        PodSounder.init();
        PodSeats.init();
        PodSonar.init();
        PodListening.init();
        PodStrongbox.init();
        PodHolder.init();
        PodLavaWatch.init();
        PodTroubles.register(
                PodLavaWatch::isComing, pod -> PodLavaWatch.reading(pod).isPresent());
        PodTroubles.register(PodEntity::hullBurning);
        PodTroubles.init();
        PodBrace.init();
        PodHeatShield.init();
        PodCoolant.init();
        PodSeals.init();
        PodLimpets.init();
        HullArm.init();
        PodWaterDrag.init();
        PodTowing.init();
        PodRescueHint.init();
        PodTether.init();
        PodTug.init();
        PodBadger.init();
        PodHauler.init();
        PodGrowth.init();
    }
}
