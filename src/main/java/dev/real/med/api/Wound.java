package dev.real.med.api;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public record Wound(WoundType type, double severity, BodyPart part, long tick, boolean infected,
                    boolean bandaged, boolean splinted, double infectionExposure) {
    public static final Codec<Wound> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            WoundType.CODEC.fieldOf("type").forGetter(Wound::type),
            Codec.doubleRange(0, 1).fieldOf("severity").forGetter(Wound::severity),
            BodyPart.CODEC.fieldOf("part").forGetter(Wound::part),
            Codec.LONG.fieldOf("tick").forGetter(Wound::tick),
            Codec.BOOL.optionalFieldOf("infected", false).forGetter(Wound::infected),
            Codec.BOOL.optionalFieldOf("bandaged", false).forGetter(Wound::bandaged),
            Codec.BOOL.optionalFieldOf("splinted", false).forGetter(Wound::splinted),
            Codec.doubleRange(0, 1).optionalFieldOf("infection_exposure", 0D).forGetter(Wound::infectionExposure)
    ).apply(instance, Wound::new));

    public Wound(WoundType type, double severity, BodyPart part, long tick, boolean infected,
                 boolean bandaged, boolean splinted) {
        this(type, severity, part, tick, infected, bandaged, splinted, 0);
    }
}
