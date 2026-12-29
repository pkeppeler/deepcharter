package io.github.pkeppeler.deepcharter.sound;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/**
 * Every Deep Charter sound event. The path is also the key in {@code sounds.json} and the id in
 * {@code tools/audio-pack-map.txt}; add a constant, a map line and a sound together ({@code SoundEventsTest} fails if
 * they drift apart). A sound the original game has no counterpart of has no map line, and the private audio pack
 * leaves it alone ({@code SoundEventsTest} names them):
 *
 * <ul>
 *   <li>the drone beds, {@code ambient.*}
 *   <li>the Lamp Hymn, {@code hymn.*} (#249)
 *   <li>the cave-in and a roof bolt driven home, {@code cave_in.*} (#1293, #1700)
 *   <li>the crashed lander coming down, {@code lander.fall} (#471)
 *   <li>the chord of a machine coming online, {@code terminal.online} (#1267)
 *   <li>the gate breaker and the lamps coming on, {@code town.*} (#2198)
 *   <li>Hal keying his radio, {@code radio.hal} (#2203)
 *   <li>the wax cylinders' recordings, {@code phonograph.*} (#864)
 *   <li>the two variants of "Au clair de la lune", {@code song.*} (#861)
 *   <li>the Continuity Event's sounds, {@code continuity.*} (#1337)
 *   <li>the Tally's take and the Retained's dread bed, {@code creature.tally_take} and
 *       {@code creature.retained_dread} (#1450)
 *   <li>the Hush's own, {@code creature.hush_*} (#920)
 *   <li>a find set down on its plinth and the pit bell of a whole set, {@code find_set.*} (#1878)
 *   <li>a light going out, {@code light.out}, and a refused charge's fuse fizzling, {@code light.fizzle}: one file, two
 *       events, so the subtitle says which (#1937). {@code continuity.lamp_out} stays apart: a switched lamp, not a
 *       flame burning down
 *   <li>a light tower's tank running low, {@code light.low} (#2512)
 *   <li>a pad counting a launch down, {@code pad.count} (#2512)
 *   <li>a fuse tin turning up in the dig, {@code fuse.find}: the file of {@code find_set.place}, with its own
 *       subtitle (#2193)
 *   <li>a building's shutter rolling up, {@code town.shutter}: the file of {@code town.lamps}, with its own subtitle
 *       (#2205)
 *   <li>the cab starting to flood and its air running low, {@code pod.cab_leak} and {@code pod.air_low} (#2171)
 *   <li>an engine's soot scraped out, {@code repair.scrape}: the file of {@code repair.nanobots}, and the wreck
 *       locator's find, {@code scanner.locator}: the file of {@code scanner.ping}, each with its own subtitle (#1700)
 *   <li>the brick press, {@code pod.brick_press} (#2508)
 *   <li>a slab of hot rock on the hull, {@code pod.hot_rock}: the file of {@code pod.hull_burning}, quieter and with
 *       its own subtitle (#2717)
 *   <li>the limpets, {@code creature.limpet_*}, and the operator's arm, {@code pod.arm_reach} (#921)
 *   <li>the grained crust, {@code grain.*}, and the drill skating on it, {@code drill.skate} (#2448)
 *   <li>the tools in the hand, {@code tool.*}, and a stalk bursting, {@code stalk.collapse} (#2448)
 *   <li>the suit's warning as its reserve runs low, {@code suit.*} (#1700)
 * </ul>
 */
public enum DeepSound {
    TOWN_BREAKER("town.breaker"),
    TOWN_LAMPS("town.lamps"),
    /** Hal keying his radio (#2203). */
    RADIO_HAL("radio.hal"),
    POD_ENGINE_IDLE("pod.engine_idle"),
    POD_ENGINE_DRIVE("pod.engine_drive"),
    POD_ENGINE_DRILL_SIDE("pod.engine_drill_side"),
    POD_ENGINE_DRILL_DOWN("pod.engine_drill_down"),
    POD_ROTOR("pod.rotor"),
    /** The operator's charge launcher firing (#923). */
    POD_LAUNCHER_FIRE("pod.launcher_fire"),
    /** The operator's manipulator arm going out (#921). */
    POD_ARM_REACH("pod.arm_reach"),
    /** The seal of a person's suit cracking under a limpet (#921). */
    SUIT_LIMPET_CRACK("suit.limpet_crack"),
    POD_CRASH("pod.crash"),
    POD_EXPLOSION("pod.explosion"),
    POD_HULL_BURNING("pod.hull_burning"),
    /** A slab of hot rock takes its hull (#2717). */
    POD_HOT_ROCK("pod.hot_rock"),
    POD_LINING_PLACE("pod.lining_place"),
    /** The brick press closing on a brick (#2508). */
    POD_BRICK_PRESS("pod.brick_press"),
    /** A lining that holds lava back (#715): a brick's hairline, the crack opening, and each spit of lava. */
    POD_LINING_TICK("pod.lining_tick"),
    POD_LINING_CREAK("pod.lining_creak"),
    POD_LINING_SPIT("pod.lining_spit"),
    POD_GLAZE_BURN("pod.glaze_burn"),
    POD_COOLANT_QUENCH("pod.coolant_quench"),
    POD_SEEP_HISS("pod.seep_hiss"),
    POD_CAB_LEAK("pod.cab_leak"),
    POD_AIR_LOW("pod.air_low"),
    POD_SIGNAL_CRACKLE("pod.signal_crackle"),
    POD_SIGNAL_LOST("pod.signal_lost"),
    CREATURE_APPROACH("creature.approach"),
    CREATURE_HURT("creature.hurt"),
    CREATURE_DEATH("creature.death"),
    CREATURE_DRIFTER_HISS("creature.drifter_hiss"),
    CREATURE_DRIFTER_BURST("creature.drifter_burst"),
    CREATURE_ALARM_DRONE("creature.alarm_drone"),
    CREATURE_TALLY_CLICK("creature.tally_click"),
    CREATURE_TALLY_CLAMP("creature.tally_clamp"),
    CREATURE_TALLY_BREAK("creature.tally_break"),
    CREATURE_TALLY_TAKE("creature.tally_take"),
    /** A Recovery unit (#930): on its way, taking hold, an ore in its hose, struck, letting go, and broken. */
    CREATURE_RECOVERY_CHIME("creature.recovery_chime"),
    CREATURE_RECOVERY_CLAMP("creature.recovery_clamp"),
    CREATURE_RECOVERY_SIPHON("creature.recovery_siphon"),
    CREATURE_RECOVERY_BLOW("creature.recovery_blow"),
    CREATURE_RECOVERY_LET_GO("creature.recovery_let_go"),
    CREATURE_RECOVERY_BREAK("creature.recovery_break"),
    /** A warden of Checkpoint (#930). */
    CREATURE_WARDEN_REFUSE("creature.warden_refuse"),
    CREATURE_WARDEN_WAVE("creature.warden_wave"),
    CREATURE_RETAINED_DREAD("creature.retained_dread"),
    /** The Hush (#920): a noise crosses its skin, it comes down, it closes on something, a charge drives it up. */
    CREATURE_HUSH_RIPPLE("creature.hush_ripple"),
    CREATURE_HUSH_LOWER("creature.hush_lower"),
    CREATURE_HUSH_HOLD("creature.hush_hold"),
    CREATURE_HUSH_TIGHTEN("creature.hush_tighten"),
    CREATURE_HUSH_LET_GO("creature.hush_let_go"),
    CREATURE_HUSH_RECOIL("creature.hush_recoil"),
    /** A cut at the growth that holds the Badger. */
    CREATURE_HUSH_STRAND("creature.hush_strand"),
    /** The Undertow (#922): it wakes, draws, coils, crushes, loses a coil, is hurt, throws the water, and goes down. */
    CREATURE_UNDERTOW_STIR("creature.undertow_stir"),
    CREATURE_UNDERTOW_DRAW("creature.undertow_draw"),
    CREATURE_UNDERTOW_COIL("creature.undertow_coil"),
    CREATURE_UNDERTOW_CRUSH("creature.undertow_crush"),
    CREATURE_UNDERTOW_CUT("creature.undertow_cut"),
    CREATURE_UNDERTOW_HURT("creature.undertow_hurt"),
    CREATURE_UNDERTOW_THROW("creature.undertow_throw"),
    /** A pod the water has thrown strikes rock. */
    CREATURE_UNDERTOW_WALL("creature.undertow_wall"),
    CREATURE_UNDERTOW_SINK("creature.undertow_sink"),
    /** A limpet grinding loose from the rock (#921). */
    CREATURE_LIMPET_STIR("creature.limpet_stir"),
    /** A limpet settling on the hull, heard through it: three knocks. */
    CREATURE_LIMPET_KNOCK("creature.limpet_knock"),
    /** A limpet's seal letting go. */
    CREATURE_LIMPET_PRY("creature.limpet_pry"),
    /** The navigator's sonar burst (#928), at the pod. */
    POD_SONAR_BURST("pod.sonar_burst"),
    /** A Listener (#928) lifting itself to a ring, walking, cutting, going still, and falling to dust. */
    CREATURE_LISTENER_WAKE("creature.listener_wake"),
    CREATURE_LISTENER_WALK("creature.listener_walk"),
    CREATURE_LISTENER_CUT("creature.listener_cut"),
    CREATURE_LISTENER_FREEZE("creature.listener_freeze"),
    CREATURE_LISTENER_LEAVE("creature.listener_leave"),
    CREATURE_LISTENER_BREAK("creature.listener_break"),
    CREATURE_GREAT_LISTENER_WAKE("creature.great_listener_wake"),
    CREATURE_GREAT_LISTENER_STAND("creature.great_listener_stand"),
    CREATURE_GREAT_LISTENER_LIFT("creature.great_listener_lift"),
    CREATURE_GREAT_LISTENER_STRIKE("creature.great_listener_strike"),
    CREATURE_GREAT_LISTENER_FOLD("creature.great_listener_fold"),
    CREATURE_GREAT_LISTENER_RISE("creature.great_listener_rise"),
    CREATURE_GREAT_LISTENER_DRAW("creature.great_listener_draw"),
    CREATURE_GREAT_LISTENER_LEAVE("creature.great_listener_leave"),
    CREATURE_GREAT_LISTENER_CALL("creature.great_listener_call"),
    DRILL_DIG("drill.dig"),
    DRILL_BLOCKED("drill.blocked"),
    DRILL_SKATE("drill.skate"),
    DRILL_DYNAMITE("drill.dynamite"),
    DRILL_PLASTIC("drill.plastic"),
    CARGO_COLLECT("cargo.collect"),
    CARGO_JETTISON("cargo.jettison"),
    CARGO_FULL("cargo.full"),
    FUEL_LOW("fuel.low"),
    /** The return gauge's point-of-no-return chime (#1275): the tank nears the fuel the climb home takes. */
    FUEL_RETURN_CHIME("fuel.return_chime"),
    FUEL_REFUEL("fuel.refuel"),
    REPAIR_NANOBOTS("repair.nanobots"),
    REPAIR_SCRAPE("repair.scrape"),
    BREACH_RUMBLE("breach.rumble"),
    CAVE_IN_COLLAPSE("cave_in.collapse"),
    CAVE_IN_CREAK("cave_in.creak"),
    CAVE_IN_SHATTER("cave_in.shatter"),
    LANDER_FALL("lander.fall"),
    CAVE_IN_BOLT("cave_in.bolt"),
    GRAIN_TIGHTEN("grain.tighten"),
    GRAIN_SQUEEZE("grain.squeeze"),
    GRAIN_CRUMBLE("grain.crumble"),
    GRAIN_SOAK("grain.soak"),
    TOOL_WINCH("tool.winch"),
    TOOL_BOLT_SHOT("tool.bolt_shot"),
    TOOL_THROW("tool.throw"),
    TOOL_DECOY("tool.decoy"),
    STALK_COLLAPSE("stalk.collapse"),
    SCANNER_PING("scanner.ping"),
    SCANNER_LOCATOR("scanner.locator"),
    UI_TYPEWRITER("ui.typewriter"),
    UI_HOVER("ui.hover"),
    UI_SELECT("ui.select"),
    UI_CONFIRM("ui.confirm"),
    UI_PURCHASE("ui.purchase"),
    UI_SALE("ui.sale"),
    UI_ERROR("ui.error"),
    UI_REFUSED("ui.refused"),
    TERMINAL_POWER_ON("terminal.power_on"),
    TERMINAL_ONLINE("terminal.online"),
    TERMINAL_TELEPORT("terminal.teleport"),
    TRANSMISSION_INCOMING("transmission.incoming"),
    TRANSMISSION_MENACE("transmission.menace"),
    ALARM_FUEL_CRITICAL("alarm.fuel_critical"),
    ALARM_HULL_CRITICAL("alarm.hull_critical"),
    SUIT_WARNING("suit.warning"),
    /** The suit's reserve nearly gone, once a second, and low when it is spent. */
    SUIT_CRITICAL("suit.critical"),
    MUSIC_LAYER_1("music.layer_1"),
    MUSIC_LAYER_2("music.layer_2"),
    MUSIC_TERMINAL("music.terminal"),
    AMBIENT_SURFACE_LOOP("ambient.surface_loop"),
    AMBIENT_SURFACE_GROAN("ambient.surface_groan"),
    AMBIENT_LAYER_1_LOOP("ambient.layer_1_loop"),
    AMBIENT_LAYER_1_CREAK("ambient.layer_1_creak"),
    AMBIENT_LAYER_1_KNOCK("ambient.layer_1_knock"),
    AMBIENT_LAYER_2_LOOP("ambient.layer_2_loop"),
    AMBIENT_LAYER_2_CREAK("ambient.layer_2_creak"),
    AMBIENT_LAYER_2_KNOCK("ambient.layer_2_knock"),
    AMBIENT_LAYER_5_LOOP("ambient.layer_5_loop"),
    AMBIENT_LAYER_5_CHIME("ambient.layer_5_chime"),
    AMBIENT_LAYER_6_LOOP("ambient.layer_6_loop"),
    AMBIENT_LAYER_6_PULSE_LOOP("ambient.layer_6_pulse_loop"),
    HYMN_COLONY("hymn.colony"),
    HYMN_LAYER_1("hymn.layer_1"),
    HYMN_LAYER_2("hymn.layer_2"),
    HYMN_CHAPTER("hymn.chapter"),
    /** Convoy Nine singing (#2550), from the head of its line or in answer to a ping. */
    HYMN_CONVOY("hymn.convoy"),
    PHONOGRAPH_GAMME_DE_LA_VOIX("phonograph.gamme_de_la_voix"),
    PHONOGRAPH_JEUNE_JOUVENCELLE("phonograph.jeune_jouvencelle"),
    PHONOGRAPH_OTHELLO("phonograph.othello"),
    PHONOGRAPH_VOLTA_COUNTING("phonograph.volta_counting"),
    PHONOGRAPH_VOLTA_HAMLET("phonograph.volta_hamlet"),
    PHONOGRAPH_SULLIVAN_TOAST("phonograph.sullivan_toast"),
    PHONOGRAPH_EDISON_AROUND_THE_WORLD("phonograph.edison_around_the_world"),
    PHONOGRAPH_LOST_CHORD("phonograph.lost_chord"),
    PHONOGRAPH_EDISON_DOLL("phonograph.edison_doll"),
    PHONOGRAPH_VOLTA_NURSERY_RHYME("phonograph.volta_nursery_rhyme"),
    AMBIENCE_FAINT_BREATH_A("ambience.faint.breath_a"),
    AMBIENCE_WORN_BREATH_A("ambience.worn.breath_a"),
    AMBIENCE_BROKEN_BREATH_A("ambience.broken.breath_a"),
    AMBIENCE_FAINT_BREATH_B("ambience.faint.breath_b"),
    AMBIENCE_WORN_BREATH_B("ambience.worn.breath_b"),
    AMBIENCE_BROKEN_BREATH_B("ambience.broken.breath_b"),
    AMBIENCE_WORN_BREATH_C("ambience.worn.breath_c"),
    AMBIENCE_BROKEN_BREATH_C("ambience.broken.breath_c"),
    AMBIENCE_FAINT_BREATH_D("ambience.faint.breath_d"),
    AMBIENCE_WORN_BREATH_D("ambience.worn.breath_d"),
    AMBIENCE_BROKEN_BREATH_D("ambience.broken.breath_d"),
    AMBIENCE_WORN_OTHELLO_A("ambience.worn.othello_a"),
    AMBIENCE_BROKEN_OTHELLO_A("ambience.broken.othello_a"),
    AMBIENCE_WORN_OTHELLO_B("ambience.worn.othello_b"),
    AMBIENCE_BROKEN_OTHELLO_B("ambience.broken.othello_b"),
    AMBIENCE_WORN_OTHELLO_C("ambience.worn.othello_c"),
    AMBIENCE_BROKEN_OTHELLO_C("ambience.broken.othello_c"),
    AMBIENCE_FAINT_VOLE_A("ambience.faint.vole_a"),
    AMBIENCE_WORN_VOLE_A("ambience.worn.vole_a"),
    AMBIENCE_BROKEN_VOLE_A("ambience.broken.vole_a"),
    AMBIENCE_WORN_VOLE_B("ambience.worn.vole_b"),
    AMBIENCE_BROKEN_VOLE_B("ambience.broken.vole_b"),
    AMBIENCE_WORN_AMINTA_A("ambience.worn.aminta_a"),
    AMBIENCE_BROKEN_AMINTA_A("ambience.broken.aminta_a"),
    AMBIENCE_BROKEN_AMINTA_B("ambience.broken.aminta_b"),
    AMBIENCE_BROKEN_AMINTA_C("ambience.broken.aminta_c"),
    AMBIENCE_FAINT_FORK_SURFACES("ambience.faint.fork_surfaces"),
    AMBIENCE_WORN_FORK_SURFACES("ambience.worn.fork_surfaces"),
    AMBIENCE_BROKEN_FORK_SURFACES("ambience.broken.fork_surfaces"),
    AMBIENCE_WORN_FORK_TONE("ambience.worn.fork_tone"),
    AMBIENCE_BROKEN_FORK_TONE("ambience.broken.fork_tone"),
    AMBIENCE_HORN_WARMUP("ambience.horn_warmup"),
    AMBIENCE_CLOCK_HOUR_1("ambience.clock.hour_1"),
    AMBIENCE_CLOCK_HOUR_2("ambience.clock.hour_2"),
    AMBIENCE_CLOCK_HOUR_3("ambience.clock.hour_3"),
    AMBIENCE_CLOCK_HOUR_4("ambience.clock.hour_4"),
    AMBIENCE_CLOCK_HOUR_5("ambience.clock.hour_5"),
    AMBIENCE_CLOCK_HOUR_6("ambience.clock.hour_6"),
    AMBIENCE_CLOCK_HOUR_7("ambience.clock.hour_7"),
    AMBIENCE_CLOCK_HOUR_8("ambience.clock.hour_8"),
    AMBIENCE_CLOCK_HOUR_9("ambience.clock.hour_9"),
    AMBIENCE_CLOCK_HOUR_11("ambience.clock.hour_11"),
    AMBIENCE_CLOCK_HOUR_12("ambience.clock.hour_12"),
    AMBIENCE_CLOCK_FRAGMENT("ambience.clock.fragment"),
    AMBIENCE_BROKEN_EAR_A("ambience.broken.ear_a"),
    AMBIENCE_BROKEN_DONDERS_KI("ambience.broken.donders_ki"),
    AMBIENCE_BROKEN_MOREY_OO("ambience.broken.morey_oo"),
    AMBIENCE_BROKEN_SCALE_CROSSTALK("ambience.broken.scale_crosstalk"),
    AMBIENCE_BROKEN_CHOIR_A("ambience.broken.choir_a"),
    AMBIENCE_BROKEN_CHOIR_B("ambience.broken.choir_b"),
    AMBIENCE_HORN_DIAPASON("ambience.horn.diapason"),
    AMBIENCE_HORN_RAILWAY("ambience.horn.railway"),
    AMBIENCE_HORN_TEST_VOICES("ambience.horn.test_voices"),
    AMBIENCE_HORN_BAROMETER("ambience.horn.barometer"),
    SONG_WRECK("song.wreck"),
    SONG_DARK("song.dark"),
    CONTINUITY_LAUGH("continuity.laugh"),
    CONTINUITY_NEEDLE("continuity.needle"),
    CONTINUITY_LAMP_OUT("continuity.lamp_out"),
    LIGHT_OUT("light.out"),
    LIGHT_FLARE("light.flare"),
    LIGHT_FIZZLE("light.fizzle"),
    LIGHT_LOW("light.low"),
    PAD_COUNT("pad.count"),
    FIND_SET_PLACE("find_set.place"),
    FIND_SET_COMPLETE("find_set.complete"),
    FUSE_FIND("fuse.find"),
    TOWN_SHUTTER("town.shutter");

    private final SoundEvent event;

    DeepSound(String path) {
        this.event = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path));
    }

    public SoundEvent event() {
        return event;
    }
}
