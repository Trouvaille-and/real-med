package dev.real.med.api;

import dev.real.med.MedService;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

public final class MedApi {
    private MedApi() {}

    public static MedState state(Player player) { return MedService.state(player); }
    public static List<Wound> wounds(Player player) { return state(player).wounds(); }
    public static double bloodLoss(Player player) { return state(player).bloodLoss(); }
    public static boolean isInfected(Player player) { return wounds(player).stream().anyMatch(Wound::infected); }
    public static double feverK(Player player) { return MedService.feverK(player); }
    public static double coreTemperatureK(Player player) { return MedService.coreTemperatureK(player); }
    public static void addWound(Player player,WoundType type,double severity,BodyPart part) {
        MedService.addWound(player,type,severity,part);
    }

    public static void treat(Player player,Treatment treatment) {
        if (player instanceof ServerPlayer server) MedService.treat(server,treatment);
    }

    public static void addToxin(Player player,ResourceLocation toxin,double amount) {
        if (toxin != null && player instanceof ServerPlayer server) MedService.addToxin(server,amount);
    }

    public record Conditions(double ambientK,double humidity) {}

    @FunctionalInterface
    public interface EnvironmentProvider { Conditions sample(ServerPlayer player); }

    @FunctionalInterface
    public interface FluidLossListener { void onFluidLoss(ServerPlayer player,double liters); }

    public interface BodyBridge {
        double temperatureK(ServerPlayer player);
        void warm(ServerPlayer player,double deltaK);
    }

    public static void setBodyBridge(BodyBridge bridge) { MedService.body = bridge; }

    public static void setEnvironmentProvider(EnvironmentProvider provider) { MedService.environment = provider; }
    public static void setFluidLossListener(FluidLossListener listener) { MedService.fluidLoss = listener; }
    public static void setFoodRisk(Predicate<ItemStack> predicate) { MedService.foodRisk = predicate; }
}
