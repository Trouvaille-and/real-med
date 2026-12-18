package dev.real.med.api;

import com.mojang.serialization.Codec;

public enum WoundType {
    ABRASION, CUT, PUNCTURE, LACERATION, FRACTURE, BURN, FROSTBITE;

    public static final Codec<WoundType> CODEC = Codec.stringResolver(WoundType::name, name -> {
        for (WoundType type : values()) {
            if (type.name().equals(name)) return type;
        }
        return null;
    });
}
