package dev.real.med;

import dev.real.med.api.BodyPart;
import dev.real.med.api.MedState;
import dev.real.med.api.Treatment;
import dev.real.med.api.Wound;
import dev.real.med.api.WoundType;
import java.util.ArrayList;
import java.util.List;

public final class MedModel {
    private static final double MILD_AMBIENT_K = 295;
    private static final double DEFAULT_HUMIDITY = 0.5;
    private static final double MIN_WOUND_SEVERITY = 0.015;

    private MedModel() {}

    public static MedState addWound(MedState state, WoundType type, double severity, BodyPart part, long tick) {
        if (type == null || part == null || !Double.isFinite(severity) || severity <= 0) return state;

        List<Wound> wounds = new ArrayList<>(state.wounds());
        for (int index = 0; index < wounds.size(); index++) {
            Wound existing = wounds.get(index);
            if (existing.type() == type && existing.part() == part) {
                wounds.set(index, new Wound(type, Math.min(1, existing.severity() + severity), part, tick,
                        existing.infected(), false, false, existing.infectionExposure()));
                return new MedState(wounds, state.bloodLoss(), state.toxin(), state.coreK());
            }
        }

        if (wounds.size() >= MedState.MAX_WOUNDS) return state;
        wounds.add(new Wound(type, Math.min(1, severity), part, tick, false, false, false));
        return new MedState(wounds, state.bloodLoss(), state.toxin(), state.coreK());
    }

    public static MedState addToxin(MedState state, double amount) {
        if (!Double.isFinite(amount) || amount <= 0 || state.toxin() >= 1) return state;
        return new MedState(state.wounds(), state.bloodLoss(), Math.min(1, state.toxin() + amount), state.coreK());
    }

    public static MedState treat(MedState state, Treatment treatment) {
        if (treatment == null) return state;

        if (treatment == Treatment.WARM_DRINK) {
            if (state.coreK() >= MedState.NORMAL_CORE_K - 0.1) return state;
            double coreK = Math.min(MedState.NORMAL_CORE_K, state.coreK() + 0.8);
            return new MedState(state.wounds(), state.bloodLoss(), state.toxin(), coreK);
        }

        if (treatment == Treatment.REST) {
            double bloodLoss = bleeding(state) == 0 ? Math.max(0, state.bloodLoss() - 0.025) : state.bloodLoss();
            double toxin = Math.max(0, state.toxin() - 0.01);
            if (bloodLoss == state.bloodLoss() && toxin == state.toxin()) return state;
            return new MedState(state.wounds(), bloodLoss, toxin, state.coreK());
        }

        int selectedIndex = -1;
        double priority = 0;
        for (int index = 0; index < state.wounds().size(); index++) {
            Wound wound = state.wounds().get(index);
            double candidate = treatmentPriority(wound, treatment);
            if (candidate > priority) {
                selectedIndex = index;
                priority = candidate;
            }
        }

        if (selectedIndex < 0) return state;

        List<Wound> wounds = new ArrayList<>(state.wounds());
        Wound selected = wounds.get(selectedIndex);
        boolean bandaged = selected.bandaged() || treatment == Treatment.BANDAGE;
        boolean splinted = selected.splinted() || treatment == Treatment.SPLINT;
        boolean disinfected = treatment == Treatment.DISINFECT || treatment == Treatment.HERBAL_SALVE;
        double severity = treatment == Treatment.HERBAL_SALVE ? selected.severity() - 0.15 : selected.severity();
        if (severity <= MIN_WOUND_SEVERITY) {
            wounds.remove(selectedIndex);
        } else {
            wounds.set(selectedIndex, new Wound(selected.type(), severity, selected.part(), selected.tick(),
                    selected.infected() && !disinfected, bandaged, splinted, disinfected ? 0 : selected.infectionExposure()));
        }
        return new MedState(wounds, state.bloodLoss(), state.toxin(), state.coreK());
    }

    private static double treatmentPriority(Wound wound, Treatment treatment) {
        return switch (treatment) {
            case BANDAGE -> {
                if (wound.bandaged() || wound.type() == WoundType.FRACTURE) yield 0;
                double bleed = woundBleeding(wound);
                yield bleed > 0 ? 1 + bleed : wound.severity();
            }
            case SPLINT -> wound.type() == WoundType.FRACTURE && !wound.splinted() ? wound.severity() : 0;
            case DISINFECT -> wound.infected() ? 1 + wound.severity() : wound.infectionExposure();
            case HERBAL_SALVE -> wound.type() == WoundType.FRACTURE ? 0 :
                    (wound.infected() ? 1 : 0) + wound.severity();
            default -> 0;
        };
    }

    /** Advances the model by one second with an absolute world tick and relative humidity in [0, 1]. */
    public static MedState step(MedState state, long tick, double humidity, double ambientK, boolean resting) {
        double wetness = Double.isFinite(humidity) ? Math.clamp(humidity, 0, 1) : DEFAULT_HUMIDITY;
        List<Wound> wounds = new ArrayList<>(state.wounds().size());
        for (Wound wound : state.wounds()) {
            Wound updated = stepWound(wound, tick, wetness, resting);
            if (updated.severity() > MIN_WOUND_SEVERITY) wounds.add(updated);
        }

        double bleed = bleeding(state);
        double bloodLoss = bleed > 0 ? Math.min(1, state.bloodLoss() + bleed) :
                Math.max(0, state.bloodLoss() - (resting ? 0.0015 : 0.0007));
        double toxin = Math.max(0, state.toxin() - (resting ? 0.0025 : 0.0016));
        double temperature = Double.isFinite(ambientK) && ambientK > 0 ? ambientK : MILD_AMBIENT_K;
        double coldOffset = Math.max(0, (MILD_AMBIENT_K - temperature) * 0.14);
        double target = Math.clamp(MedState.NORMAL_CORE_K + feverK(wounds) - coldOffset,
                MedState.MIN_CORE_K, MedState.MAX_CORE_K);
        double coreK = state.coreK() + (target - state.coreK()) * (temperature >= 300 ? 0.016 : 0.007);
        if (Math.abs(target - coreK) < 0.001) coreK = target;

        if (wounds.equals(state.wounds()) && bloodLoss == state.bloodLoss() &&
                toxin == state.toxin() && coreK == state.coreK()) return state;
        return new MedState(wounds, bloodLoss, toxin, coreK);
    }

    private static Wound stepWound(Wound wound, long tick, double humidity, boolean resting) {
        boolean infected = wound.infected();
        double exposure = wound.infectionExposure();
        if (!infected && wound.type() != WoundType.FRACTURE && tick > wound.tick()) {
            // Vary the threshold by injury so reloading leaves the same outcome under the same conditions.
            long seed = wound.tick() ^ (wound.part().ordinal() * 0x9E3779B9L) ^ (wound.type().ordinal() * 0x85EBCA6BL);
            double exposureLimit = 450 + Math.floorMod(seed ^ (seed >>> 16), 240);
            double exposureRate = (0.7 + humidity * 0.65) * (wound.bandaged() ? 0.10 : 1);
            exposure = Math.min(1, exposure + exposureRate / exposureLimit);
            infected = exposure >= 1;
        }

        double healing = 0;
        if (!infected) {
            healing = switch (wound.type()) {
                case FRACTURE -> wound.splinted() ? 0.00048 : 0;
                case BURN, FROSTBITE -> 0.00024;
                default -> wound.bandaged() ? 0.0009 : 0.00013;
            };
        }
        double severity = Math.max(0, wound.severity() - healing * (resting ? 1.65 : 1));
        if (severity == wound.severity() && exposure == wound.infectionExposure() && infected == wound.infected()) {
            return wound;
        }
        return new Wound(wound.type(), severity, wound.part(), wound.tick(), infected,
                wound.bandaged(), wound.splinted(), exposure);
    }

    /** Returns the fever contribution to body temperature in kelvins. */
    public static double feverK(MedState state) {
        return feverK(state.wounds());
    }

    private static double feverK(List<Wound> wounds) {
        double fever = 0;
        for (Wound wound : wounds) {
            if (wound.infected()) fever += 1 + wound.severity();
        }
        return Math.min(2, fever);
    }

    /** Returns the fraction of movement speed lost due to a leg fracture. */
    public static double movementPenalty(MedState state) {
        double penalty = 0;
        for (Wound wound : state.wounds()) {
            if (wound.type() == WoundType.FRACTURE &&
                    (wound.part() == BodyPart.LEFT_LEG || wound.part() == BodyPart.RIGHT_LEG)) {
                penalty = Math.max(penalty, wound.splinted() ? 0.3 * wound.severity() : 0.5);
            }
        }
        return penalty;
    }

    /** Returns the fraction of the player's blood pool lost during the next one-second update. */
    public static double bleeding(MedState state) {
        double bleeding = 0;
        for (Wound wound : state.wounds()) {
            bleeding += woundBleeding(wound);
        }
        return bleeding;
    }

    private static double woundBleeding(Wound wound) {
        if (wound.bandaged()) return 0;
        double rate = switch (wound.type()) {
            case ABRASION -> 0.00015;
            case CUT -> 0.0007;
            case PUNCTURE -> 0.0010;
            case LACERATION -> 0.00145;
            default -> 0;
        };
        return wound.severity() * rate;
    }
}
