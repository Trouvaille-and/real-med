package dev.real.med.api;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;

public record MedState(List<Wound> wounds, double bloodLoss, double toxin, double coreK) {
    public static final int MAX_WOUNDS = BodyPart.values().length * WoundType.values().length;
    public static final double NORMAL_CORE_K = 309.95;
    public static final double MIN_CORE_K = 302.15;
    public static final double MAX_CORE_K = 312;

    public static final MedState INITIAL = new MedState(List.of(), 0, 0, NORMAL_CORE_K);

    public static final Codec<MedState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Wound.CODEC.listOf(0, MAX_WOUNDS).optionalFieldOf("wounds", List.of()).forGetter(MedState::wounds),
            Codec.doubleRange(0, 1).optionalFieldOf("blood_loss", 0D).forGetter(MedState::bloodLoss),
            Codec.doubleRange(0, 1).optionalFieldOf("toxin", 0D).forGetter(MedState::toxin),
            Codec.doubleRange(MIN_CORE_K, MAX_CORE_K).optionalFieldOf("core_k", NORMAL_CORE_K).forGetter(MedState::coreK)
    ).apply(instance, MedState::new));

    public MedState {
        if (wounds.size() > MAX_WOUNDS) throw new IllegalArgumentException("Too many wounds");
        wounds = List.copyOf(wounds);
    }
}
