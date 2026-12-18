package dev.real.med.api;

import com.mojang.serialization.Codec;

public enum BodyPart {
    HEAD, TORSO, LEFT_ARM, RIGHT_ARM, LEFT_LEG, RIGHT_LEG;

    public static final Codec<BodyPart> CODEC = Codec.stringResolver(BodyPart::name, name -> {
        for (BodyPart part : values()) {
            if (part.name().equals(name)) return part;
        }
        return null;
    });
}
