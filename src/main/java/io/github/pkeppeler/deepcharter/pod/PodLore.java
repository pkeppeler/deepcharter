package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Map;
import java.util.Optional;

/**
 * The lore mark of a pod, the body of a {@code Versioned<PodLore>}: the serial kept for it, if it is a wreck of lore
 * (ADR 0027, amended 2026-10-11): {@link Serials#FAMOUS_PROSPECTOR} or {@link Serials#FAMOUS_HAULER}.
 *
 * @param serial the number, from the wreck's placing until a restore registers it
 */
public record PodLore(Optional<String> serial) {
    /** The saved version; 1 told only whether the pod was the famous Prospector. */
    public static final int VERSION = 2;

    private static final int PROSPECTOR_ONLY = 1;

    public static final PodLore NONE = new PodLore(Optional.empty());
    public static final MapCodec<PodLore> BODY = RecordCodecBuilder.mapCodec(
            instance -> instance.group(Codec.STRING.optionalFieldOf("serial").forGetter(PodLore::serial))
                    .apply(instance, PodLore::new));

    /** What this build reads of the versions before. */
    static final Map<Integer, MapCodec<PodLore>> BEFORE = Map.of(
            PROSPECTOR_ONLY,
            Codec.BOOL
                    .fieldOf("famous_prospector")
                    .xmap(
                            famous -> famous ? new PodLore(Optional.of(Serials.FAMOUS_PROSPECTOR)) : NONE,
                            lore -> lore.serial().equals(Optional.of(Serials.FAMOUS_PROSPECTOR))));
}
