package dev.real.med;

import com.mojang.serialization.JsonOps;
import dev.real.med.api.BodyPart;
import dev.real.med.api.MedState;
import dev.real.med.api.Treatment;
import dev.real.med.api.Wound;
import dev.real.med.api.WoundType;

public final class MedModelTest {
    private static final double MILD_K = 295;
    private static final double COLD_K = 253;
    private static final double WET = 0.90;
    private static final int GAME_DAY_SECONDS = 1200;

    public static void main(String[] args) {
        splintAllowsLegFractureToHeal();
        bandageStopsBleeding();
        bandagePrioritizesBleedingAndProtectsBurns();
        wetUntreatedWoundBecomesInfected();
        toxinPersistsAndClears();
        coreTemperatureDropsAndRecovers();
        stateSurvivesCodecRoundTrip();
        repeatedWoundsStayBounded();
        System.out.println("Medical model checks passed");
    }

    private static void splintAllowsLegFractureToHeal() {
        MedState fractured = MedModel.addWound(MedState.INITIAL, WoundType.FRACTURE, 0.75, BodyPart.LEFT_LEG, 100);
        check(MedModel.movementPenalty(fractured) == 0.5, "Leg fracture halves movement speed");
        MedState untreated = advance(fractured, 100, GAME_DAY_SECONDS, MILD_K, false);
        check(!untreated.wounds().isEmpty(), "Untreated fracture persists");
        MedState splinted = MedModel.treat(fractured, Treatment.SPLINT);
        check(splinted.wounds().getFirst().splinted(), "Splint applies to fracture");
        check(advance(splinted, 100, GAME_DAY_SECONDS, MILD_K, true).wounds().isEmpty(), "Splinted fracture heals with rest");
    }

    private static void bandageStopsBleeding() {
        MedState bleeding = cut();
        MedState after = advance(bleeding, 100, 20, MILD_K, false);
        check(after.bloodLoss() > 0, "Cut accumulates blood loss");
        MedState bandaged = MedModel.treat(after, Treatment.BANDAGE);
        check(MedModel.bleeding(bandaged) == 0, "Bandage stops bleeding");
        check(advance(bandaged, 500, 20, MILD_K, false).bloodLoss() < after.bloodLoss(), "Blood loss recovers after bleeding stops");
    }


    private static void bandagePrioritizesBleedingAndProtectsBurns() {
        MedState injured = MedModel.addWound(cut(), WoundType.BURN, 0.90, BodyPart.TORSO, 120);
        MedState cutCovered = MedModel.treat(injured, Treatment.BANDAGE);
        check(cutCovered.wounds().getFirst().bandaged(), "Bandages prioritize bleeding wounds");
        MedState bothCovered = MedModel.treat(cutCovered, Treatment.BANDAGE);
        check(bothCovered.wounds().getLast().bandaged(), "Bandages can protect burns after bleeding is stopped");
        MedState recovered = advance(bothCovered, 120, GAME_DAY_SECONDS, MILD_K, false);
        check(recovered.wounds().stream().noneMatch(Wound::infected), "A bandaged burn avoids infection over one game day");
    }

    private static void wetUntreatedWoundBecomesInfected() {
        MedState untreated = advance(cut(), 100, GAME_DAY_SECONDS, MILD_K, false);
        check(untreated.wounds().stream().anyMatch(Wound::infected), "Wet untreated cut becomes infected within one game day");
        check(MedModel.feverK(untreated) >= 1 && MedModel.feverK(untreated) <= 2, "Infection adds 1–2 K of fever");
        MedState bandaged = MedModel.treat(cut(), Treatment.BANDAGE);
        check(advance(bandaged, 100, GAME_DAY_SECONDS, MILD_K, false).wounds().stream().noneMatch(Wound::infected),
                "Bandage slows infection while the cut heals");
        check(MedModel.treat(untreated, Treatment.DISINFECT).wounds().stream().noneMatch(Wound::infected),
                "Disinfect clears the wound's infection");
    }

    private static void toxinPersistsAndClears() {
        MedState poisoned = MedModel.addToxin(MedState.INITIAL, 0.60);
        check(advance(poisoned, 0, 20, MILD_K, false).toxin() > 0, "Poisoning persists past one update");
        check(advance(poisoned, 0, GAME_DAY_SECONDS, MILD_K, false).toxin() == 0, "Poisoning clears over time");
        check(MedModel.addToxin(poisoned, Double.NaN) == poisoned, "Invalid toxin input leaves the state unchanged");
    }

    private static void coreTemperatureDropsAndRecovers() {
        MedState chilled = advance(MedState.INITIAL, 0, 300, COLD_K, false);
        check(chilled.coreK() < 307.15, "Sustained cold drops core temperature below the threshold");
        MedState warmed = MedModel.treat(chilled, Treatment.WARM_DRINK);
        check(warmed.coreK() > chilled.coreK(), "Warm drink raises core temperature");
        check(advance(warmed, 6000, 180, 310, true).coreK() > 308.15, "Shelter and heat continue recovery");
    }

    private static void stateSurvivesCodecRoundTrip() {
        MedState infected = advance(cut(), 100, GAME_DAY_SECONDS, MILD_K, false);
        MedState original = MedModel.addToxin(MedModel.treat(infected, Treatment.BANDAGE), 0.4);
        var encoded = MedState.CODEC.encodeStart(JsonOps.INSTANCE, original).getOrThrow();
        check(MedState.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow().equals(original), "All medical state survives saving");
    }

    private static void repeatedWoundsStayBounded() {
        MedState state = MedState.INITIAL;
        for (int hit = 0; hit < 100; hit++) {
            state = MedModel.addWound(state, WoundType.ABRASION, 0.10, BodyPart.HEAD, hit);
        }
        check(state.wounds().size() == 1, "Repeated injuries of the same type at the same site accumulate in one wound");
        check(state.wounds().getFirst().severity() <= 1, "Repeated injuries respect maximum severity");
    }

    private static MedState cut() {
        return MedModel.addWound(MedState.INITIAL, WoundType.CUT, 0.65, BodyPart.RIGHT_ARM, 100);
    }

    private static MedState advance(MedState state, long startTick, int seconds, double ambientK, boolean resting) {
        for (int second = 1; second <= seconds; second++) {
            state = MedModel.step(state, startTick + second * 20L, WET, ambientK, resting);
        }
        return state;
    }

    private static void check(boolean condition, String failure) {
        if (!condition) throw new AssertionError(failure);
    }
}
