---
status: accepted
---

# The campaign world applies the biome layer again after the timelines and the weather

Issue #797, slice 1 of the cutover (#214). Amends [ADR 0059](0059-the-campaign-world-has-fixed-bands-from-y-320-to-y-minus-2032-and-old-worlds-are-not-migrated.md) (its cutover list, items 1, 2, 3 and 5).

Amended 2026-11-22 (#915): the guard on surface biomes covers visual and audio attributes only. The mixin adds its layer for those, and the biomes set `gameplay/can_pillager_patrol_spawn` false, which its timeline `and`s.

## Decision

- **A mixin adds a positional layer after the dynamic ones, in a campaign level only.** Target: `EnvironmentAttributeSystem.Builder.addDefaultLayers(Level)` in 26.3, at its return, after the static layers (type, then biome) and the dynamic ones (timelines, then weather). The layer is vanilla's own biome layer, built by vanilla's private static `addBiomeLayerForAttribute(Builder, EnvironmentAttribute, BiomeManager)` through a static `@Invoker` (`layer/mixin/EnvironmentAttributeSystemInvoker`): it uses the camera's blend for a spatially interpolated attribute and the biome at the position for the rest. It is added for each `visual/*` and `audio/*` attribute that a biome sets and that a timeline or the weather also drives. The mixin is `layer/mixin/EnvironmentAttributeSystemBuilderMixin`, in `deepcharter.layer.mixins.json`. A campaign level is one whose dimension type is `deepcharter:campaign_sample` (`LayerChain.isCampaign`).
- **A biome sets such an attribute with `override`, and the game enforces it.** The biome's entry is applied twice, once in vanilla's layer and once in ours, which only an override survives. When the level's attributes are built, a biome the level's generator can place (a data pack's too, or a later layer's) that sets a re-added attribute with another modifier makes the build throw, naming the biome and the attribute.
- **The six layer zone biomes set `visual/ambient_particles: []`.** Without it the sky timeline's dust reaches the layers.
- **The surface reads as the flat overworld does.** No surface biome sets an attribute a timeline sets, so the new layer changes nothing there. A test pins both facts. It compares visual attributes: the audio differs, because the flat overworld's biome has its own music.
- **A timeline attribute is either seen underground or listed as not.** Each layer biome sets every one a player sees or hears underground (fog colour and distances, sky light factor, particles). A new timeline attribute fails a test until it is placed in one list.
- **`campaign_sample`'s type is the shipping type.** It is vanilla 26.3's `overworld.json` with `min_y` -2032, `height` and `logical_height` 2352, and `minecraft:gameplay/can_start_raid: false` (a layer has no villages). `ambient_light` (0.0) and `cardinal_light` (the default) keep vanilla's values. **Both are provisional**: the user approves them with the stills of #798. The measured effect of the default `cardinal_light` is that a layer's ceiling reads 0.56x of today's and its floor 1.14x ([art direction section 6](../design/art-direction.md#6-layers-1-and-2)); `ambient_light` has no visible effect on blocks.

## Why

- ADR 0059's data-only option does not work for the fog colour. The sky timeline overrides it (`#a0603c` brown at sky time 0), and a `multiply` track gives brown times the biome's colour, not the biome's colour. The surface would need a neutral base on every track, and each fog value has the same problem.
- Re-adding the layer after the timelines is the one change that makes a biome's value final, with no per-band client hook. It leaves the surface identical by construction.
- A hook per band for `cardinal_light` is not possible: the shading is baked into chunk meshes, and Sodium builds its own.

## Consequences

- A biome that sets a timeline's attribute wins over the timeline in a campaign level, at the surface too. The guard test keeps the surface biomes clear of them.
- The blend at a layer's edge is the camera's, as measured in #744: against the surface's own factor it is 0.29 at the edge and 0 twelve blocks in (the study read 0.32 and 0; the sample here is 1/32 steps).
- A rename of `addDefaultLayers` or `addBiomeLayerForAttribute`, or a change to its signature, fails the game at startup (`defaultRequire: 1`), not silently.
- The server still keeps sky light 15 in an open shaft (cutover item 4, unchanged).

## Note, 2026-11-21 (#803)

The user approved the look on 2026-11-21 (#214): the default `cardinal_light`, `ambient_light` 0.0, and the soft fade at the surface floor. The two provisional values are final. The type now ships as `minecraft:overworld` (`data/minecraft/dimension_type/overworld.json`), and a campaign level is one whose type is `minecraft:overworld`. The test pack's `campaign_sample` uses it; the flat test overworld uses `deepcharter:test_overworld`, so it is not a campaign level. The darkening with depth comes from each zone biome's ambient colour; the dimension's own ambient light is 0.


## Note, 2026-11-24 (#1161)

The sky is seen underground: the shared type draws it, and a cavern shows it wherever a line of sight runs past the render distance. Each layer zone biome now also sets `sky_color` (its fog colour), `sunrise_sunset_color` (alpha 0), `star_brightness` (0), and `sun_angle` and `moon_angle` (180, under the horizon, where the client draws its dark disc over them below y 63), plus `sky_fog_end_distance` (0, which no timeline sets, so the sky dome and the dark disc are all fog). `CampaignAtmosphereTest.everyUndergroundBiomeTurnsTheSkyIntoItsFog` names what a new zone biome must add.

Under water the client draws no dark disc, and the sun and the moon are drawn without fog, so from under water a line of sight past the drawn sections still showed them at 180 degrees; no biome value reaches that. `client/layer/LayerSky` sets the sky's rain brightness, the alpha both are drawn with, to 0 while the camera is in a layer of the campaign world. It listens to Fabric's `LevelExtractionEvents.END_EXTRACTION`, which fires after the sky's state is extracted, so it needs no mixin. Since #1188 `BreachVoidCover` also covers the nadir past the drawn sections in play; `LayerSky` and the sky fog are the guard that holds without it, which `CavernSkyClientTest` checks with the cover off.

## Note, 2026-11-24 (#1192)

The unbuilt depth under the last layer is underground too, and its biome (`deepcharter:unbuilt_depth`) now sets everything a zone biome sets for the fog and the sky, so it no longer takes the surface's sky timeline (orange fog at dusk). Its fog is black, from 2 to 20 blocks: darker than every zone's, starting no farther out than any zone's (2 at the least) and ending no farther out (layer 3's spore fields end at 20), so it is at least as thick as any at every distance, while a pod's own two blocks stay clear. Night vision brightens a fog colour by scaling its brightest channel to full, but leaves a colour with a channel of 0 alone (`FogRenderer` in 26.3), so the abyss stays dark under the potion where a zone's fog turns to a pale haze. Where the camera's biome blend still mixes in the last layer's fog, within about 12 blocks of the crust, night vision lifts the mix and then snaps to black (#1201). Its water fog is black too, so water within the blend of the last layer's floor stays dark (#1187). `LayerSky` hides the sun and the moon anywhere under the surface band of a campaign level, the unbuilt depth included. `CampaignAtmosphereTest` holds the unbuilt depth to the zone biomes' rules, and `UnbuiltDepthClientTest` checks the views.

## Note, 2026-11-24 (#1187)

Under water the client lifts the water's fog colour as the eyes adjust (26.3 `FogRenderer.computeFogColor`, by `LocalPlayer.getWaterVision`, 0 to 1 over 600 ticks, 60 for a spectator), until its brightest channel is at full; night vision plays no part there. Only a channel at exactly 0 skips the lift, so vanilla's `#050533` shows as `#1919ff` and any dark tint without a zero becomes as bright. Each layer zone biome, and the unbuilt depth, sets `water_fog_color`, dark with a zero channel, and `water_fog_end_distance`, its air fog's end, so water is never clearer than air. No timeline sets either, so no second biome layer is added for them. The camera blends the colours of biomes one above the other, crust included, and a blend of different zeros has none, so neighbours share a zero: layer 1 has blue at 0, layer 2 red and blue, layer 3 red, and the unbuilt depth is black. A pair is enough while a zone (at least 64 blocks) is taller than the blend window (about 24), so the camera never blends three biomes. The surface keeps vanilla's water fog, so player-placed water within the blend over layer 1 is still lifted ([#1213](https://github.com/pkeppeler/deepcharter/issues/1213)). `CampaignAtmosphereTest.everyUndergroundBiomeSetsADarkWaterFogTheEyesCannotLift` holds these rules.

## Note, 2026-12-24 (#1201, #1213)

The surface biomes now set a water fog too, Topsoil Claims' silty brown with blue at 0, so the blend into the water at the top of layer 1 is no longer lifted; `CampaignAtmosphereTest.everyBiomeSetsADarkWaterFogTheEyesCannotLift` replaces the underground-only test the note above names. Night vision no longer lifts any air fog under the surface, so the snap the note of #1192 describes is gone ([ADR 0248](0248-a-biome-says-how-much-of-night-visions-fog-lift-it-keeps.md)).

## Note, 2026-12-25 (#2496)

The water fog is one flat colour: 26.3's `WaterFogEnvironment` reads the biome's attribute, with no sky or light input. A colour brighter than the unlit rock beside the player therefore makes a far wall read as a lit screen, as `#1d1700` (luminance 23) did at the surface. The surface's biomes and Topsoil Claims now set `#050400`, the same hue, under the darkest rock their pools are cut in: the surface's `basalt_outcrop` under open sky a few blocks deep (about 4) and Topsoil's closed shale (about 9). The other zones' colours are unchanged, though several are brighter than their unlit rock too, because the water's colour is what tells the zones apart. `UnderwaterPoolClientTest` holds the rule on real frames for the surface's biomes and Topsoil Claims, and holds every other biome's colour to today's luminance. Rock in deeper shadow can still draw darker than the fog, and at the surface rock with no sky light draws black. A fog that took the camera's light into account would need a client mixin, and was not built.
