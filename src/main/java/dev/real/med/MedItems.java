package dev.real.med;

import dev.real.med.api.Treatment;
import java.util.Locale;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

final class MedItems {
    private MedItems() {}

    static final class Medicine extends Item {
        private final Treatment treatment;
        Medicine(Properties props,Treatment treatment) {
            super(props);
            this.treatment = treatment;
        }

        @Override public InteractionResultHolder<ItemStack> use(Level level,Player player,InteractionHand hand) {
            var stack = player.getItemInHand(hand);
            if (player instanceof ServerPlayer server) {
                boolean applied = MedService.treat(server,treatment);
                if (applied && !player.getAbilities().instabuild) stack.shrink(1);
                MedService.tell(player,applied ? "treated" : "nothing_to_treat");
            }
            return InteractionResultHolder.sidedSuccess(stack,level.isClientSide);
        }
    }

    static final class Kit extends Item {
        Kit(Properties props) { super(props); }

        @Override public InteractionResultHolder<ItemStack> use(Level level,Player player,InteractionHand hand) {
            if (player instanceof ServerPlayer server) {
                inspect(server);
                if (player.isShiftKeyDown()) {
                    for (var wound : MedService.state(player).wounds()) {
                        player.sendSystemMessage(Component.translatable("real_med.wound",
                                Component.translatable("real_med.type."+wound.type().name().toLowerCase(Locale.ROOT)),
                                Component.translatable("real_med.part."+wound.part().name().toLowerCase(Locale.ROOT)),
                                percent(wound.severity()), Component.translatable(wound.infected() ? "real_med.infection" : "real_med.monitor")));
                    }
                }
            }
            return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand),level.isClientSide);
        }
    }

    static void inspect(ServerPlayer player) {
        var state = MedService.state(player);
        player.displayClientMessage(Component.translatable("real_med.status",state.wounds().size(),
                number(state.bloodLoss()*100), number(MedService.coreTemperatureK(player)-273.15),number(MedService.feverK(player)),
                number(state.toxin()*100)),true);
    }

    private static int percent(double value) { return (int)Math.round(100*value); }
    private static String number(double value) { return String.format(Locale.ROOT,"%.1f",value); }

    static final class MedicalBed extends Block {
        private static final MapCodec<MedicalBed> CODEC = simpleCodec(MedicalBed::new);
        private static final VoxelShape SHAPE = box(0,0,0,16,9,16);
        MedicalBed(Properties props) { super(props); }
        @Override protected MapCodec<MedicalBed> codec() { return CODEC; }
        @Override protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context) { return SHAPE; }

        @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit) {
            if (player instanceof ServerPlayer) MedService.tell(player,"rested");
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
    }
}
