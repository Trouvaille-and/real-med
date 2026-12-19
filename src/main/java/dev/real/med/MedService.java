package dev.real.med;

import dev.real.med.api.BodyPart;
import dev.real.med.api.MedApi;
import dev.real.med.api.MedState;
import dev.real.med.api.Treatment;
import dev.real.med.api.WoundType;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.level.block.CampfireBlock;

public final class MedService {
    private static final ResourceLocation IMPAIRMENT = ResourceLocation.fromNamespaceAndPath(RealMed.ID,"injury_penalty");
    private static final BodyPart[] PARTS = BodyPart.values();
    private static final Set<Item> RAW = Set.of(Items.BEEF,Items.PORKCHOP,Items.CHICKEN,Items.MUTTON,Items.RABBIT,Items.COD,Items.SALMON,Items.ROTTEN_FLESH);
    public static volatile MedApi.EnvironmentProvider environment;
    public static volatile MedApi.BodyBridge body;
    public static volatile MedApi.FluidLossListener fluidLoss;
    public static volatile Predicate<ItemStack> foodRisk;

    private MedService() {}

    public static MedState state(Player player) { return player.getData(RealMed.STATE.get()); }
    public static double feverK(Player player) { return MedModel.feverK(state(player)); }
    public static double coreTemperatureK(Player player) {
        var bridge = body;
        if (bridge != null && player instanceof ServerPlayer server) {
            double kelvin = bridge.temperatureK(server);
            if (Double.isFinite(kelvin)) return kelvin;
        }
        return state(player).coreK();
    }

    private static void update(ServerPlayer player,MedState old,MedState next) {
        if (!old.equals(next)) player.setData(RealMed.STATE.get(),next);
    }

    public static boolean treat(ServerPlayer player,Treatment treatment) {
        if (!player.isAlive() || player.isSpectator()) return false;
        var bridge = body;
        if (treatment == Treatment.WARM_DRINK && bridge != null) {
            double core = bridge.temperatureK(player);
            if (!Double.isFinite(core) || core >= MedState.NORMAL_CORE_K-0.1) return false;
            bridge.warm(player,Math.min(0.8,MedState.NORMAL_CORE_K-core));
            return true;
        }
        var old = state(player);
        var next = MedModel.treat(old,treatment);
        if (old.equals(next)) return false;
        update(player,old,next);
        adjustMovement(player,next);
        return true;
    }

    public static void addToxin(ServerPlayer player,double amount) {
        if (!Double.isFinite(amount)) return;
        var old = state(player);
        update(player,old,MedModel.addToxin(old,amount));
    }

    public static void addWound(Player player,WoundType type,double severity,BodyPart part) {
        if (!(player instanceof ServerPlayer server) || !server.isAlive() || type == null || part == null
                || !Double.isFinite(severity) || severity <= 0) return;
        var old = state(server);
        var next = MedModel.addWound(old,type,severity,part,server.serverLevel().getGameTime());
        update(server,old,next);
        adjustMovement(server,next);
    }

    static void damage(ServerPlayer player,DamageSource source,float damage) {
        if (!active(player) || damage <= 0) return;
        double severity = Math.clamp(0.14+damage/16,0.14,1);
        if (source.is(DamageTypes.FALL)) {
            if (damage >= 1) injury(player,WoundType.FRACTURE,severity,player.getRandom().nextBoolean() ? BodyPart.LEFT_LEG : BodyPart.RIGHT_LEG);
        } else if (source.is(DamageTypes.FALLING_BLOCK) || source.is(DamageTypes.FALLING_ANVIL)
                || source.is(DamageTypes.FALLING_STALACTITE)) {
            injury(player,WoundType.LACERATION,severity,BodyPart.HEAD);
        } else if (source.is(DamageTypeTags.IS_PROJECTILE) || source.is(DamageTypes.STALAGMITE)) {
            injury(player,WoundType.PUNCTURE,severity,randomPart(player));
        } else if (source.is(DamageTypeTags.IS_FIRE)) {
            if (source.is(DamageTypes.IN_FIRE) || source.is(DamageTypes.LAVA)) injury(player,WoundType.BURN,severity,BodyPart.TORSO);
        } else if (source.is(DamageTypes.FREEZE)) {
            injury(player,WoundType.FROSTBITE,severity,BodyPart.LEFT_LEG);
        } else if (source.is(DamageTypes.CACTUS) || source.is(DamageTypeTags.IS_EXPLOSION)) {
            injury(player,WoundType.LACERATION,severity,randomPart(player));
        } else if (source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypes.MOB_ATTACK)) {
            boolean blade = source.getEntity() instanceof net.minecraft.world.entity.LivingEntity attacker
                    && attacker.getMainHandItem().getItem() instanceof SwordItem;
            injury(player,blade ? WoundType.CUT : WoundType.ABRASION,severity,randomPart(player));
        }
    }

    private static BodyPart randomPart(ServerPlayer player) { return PARTS[player.getRandom().nextInt(PARTS.length)]; }

    private static void injury(ServerPlayer player,WoundType type,double severity,BodyPart part) {
        addWound(player,type,severity,part);
        tell(player,"injury");
    }

    static void ate(ServerPlayer player,ItemStack stack) {
        if (!active(player)) return;
        Predicate<ItemStack> risk = foodRisk;
        if (!(risk == null ? RAW.contains(stack.getItem()) : risk.test(stack))) return;
        addToxin(player,0.45);
        player.addEffect(new MobEffectInstance(MobEffects.CONFUSION,160,0,false,false));
        tell(player,"nausea");
    }

    static void tick(ServerPlayer player) {
        if (!active(player)) {
            var movement = player.getAttribute(Attributes.MOVEMENT_SPEED);
            if (movement != null) movement.removeModifier(IMPAIRMENT);
            return;
        }
        var old = state(player);
        var conditions = conditions(player);
        var next = MedModel.step(old,player.serverLevel().getGameTime(),conditions.humidity(),
                conditions.ambientK(),resting(player));
        if (body != null) {
            double core = Math.clamp(coreTemperatureK(player),MedState.MIN_CORE_K,MedState.MAX_CORE_K);
            next = new MedState(next.wounds(),next.bloodLoss(),next.toxin(),core);
        }
        update(player,old,next);
        adjustMovement(player,next);
        if (next.wounds().stream().anyMatch(wound -> wound.infected()) && old.wounds().stream().noneMatch(wound -> wound.infected())) {
            tell(player,"infection");
        }
        if (player.tickCount%100 == 0) symptoms(player,next);
    }

    private static void symptoms(ServerPlayer player,MedState state) {
        if (state.coreK() <= 307.15) {
            player.addEffect(new MobEffectInstance(MobEffects.DARKNESS,110,0,false,false));
            player.addEffect(new MobEffectInstance(MobEffects.CONFUSION,110,0,false,false));
        }
        if (state.toxin() > 0.2) {
            player.addEffect(new MobEffectInstance(MobEffects.HUNGER,110,0,false,false));
            var listener = fluidLoss;
            if (listener != null) listener.onFluidLoss(player,0.075*state.toxin());
            else player.causeFoodExhaustion((float)(0.6*state.toxin()));
        }
        if (state.bloodLoss() >= 0.4 || state.toxin() >= 0.7 || body == null && state.coreK() <= 307.15 || MedModel.feverK(state)>=1) {
            player.hurt(player.damageSources().generic(),1);
        }
    }

    private static boolean active(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && !player.getAbilities().instabuild;
    }

    private static boolean resting(ServerPlayer player) {
        if (player.isSleeping()) return true;
        if (!player.isShiftKeyDown()) return false;
        var level = player.serverLevel();
        BlockPos pos = player.blockPosition();
        for (BlockPos iter : BlockPos.withinManhattan(pos,1,1,1)) {
            if (level.hasChunkAt(iter) && level.getBlockState(iter).is(RealMed.BED.get())) return true;
        }
        return false;
    }

    private static MedApi.Conditions conditions(ServerPlayer player) {
        var provider = environment;
        var supplied = provider == null ? null : provider.sample(player);
        if (supplied != null && Double.isFinite(supplied.ambientK()) && Double.isFinite(supplied.humidity())) {
            return new MedApi.Conditions(Math.clamp(supplied.ambientK(),200,400),Math.clamp(supplied.humidity(),0,1));
        }
        var level = player.serverLevel();
        BlockPos pos = player.blockPosition();
        boolean rain = level.isRainingAt(pos.above());
        double humidity = player.isInWater() ? 1 : rain ? 0.95 : 0.35;
        double ambient = 273.15+level.getBiome(pos).value().getBaseTemperature()*27-(player.isInWater() ? 8 : 0);
        if (!level.canSeeSky(pos.above())) ambient += 3;
        for (BlockPos iter : BlockPos.withinManhattan(pos,3,3,3)) {
            if (pos.distSqr(iter) <= 9 && level.hasChunkAt(iter) && CampfireBlock.isLitCampfire(level.getBlockState(iter))) {
                ambient = Math.max(ambient,300);
                break;
            }
        }
        return new MedApi.Conditions(Math.clamp(ambient,220,340),humidity);
    }

    private static void adjustMovement(ServerPlayer player,MedState state) {
        var movement = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (movement == null) return;
        double amount = -Math.clamp(MedModel.movementPenalty(state),0,0.85);
        var old = movement.getModifier(IMPAIRMENT);
        if (old != null && old.amount() == amount || old == null && amount == 0) return;
        movement.removeModifier(IMPAIRMENT);
        if (amount != 0) movement.addTransientModifier(new AttributeModifier(IMPAIRMENT,amount,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }

    static void tell(Player player,String key) {
        player.displayClientMessage(Component.translatable("real_med."+key),true);
    }
}
