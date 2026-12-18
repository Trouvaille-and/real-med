package dev.real.med;

import dev.real.med.api.MedState;
import dev.real.med.api.Treatment;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

@Mod(RealMed.ID)
public final class RealMed {
    public static final String ID = "real_med";
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES,ID);

    static final Supplier<AttachmentType<MedState>> STATE = ATTACHMENTS.register("medical_state",() ->
            AttachmentType.builder(() -> MedState.INITIAL).serialize(MedState.CODEC)
                    .sync((holder,recipient) -> holder == recipient, ByteBufCodecs.fromCodecWithRegistries(MedState.CODEC)).build());
    static final Supplier<Block> BED = BLOCKS.register("medical_bed",() ->
            new MedItems.MedicalBed(BlockBehaviour.Properties.of().strength(1).noOcclusion()));

    public RealMed(IEventBus bus) {
        ITEMS.registerSimpleBlockItem("medical_bed",BED);
        for (var treatment : Map.of("bandage",Treatment.BANDAGE,"splint",Treatment.SPLINT,
                "disinfectant",Treatment.DISINFECT,"herbal_salve",Treatment.HERBAL_SALVE,"warm_drink",Treatment.WARM_DRINK).entrySet()) {
            ITEMS.registerItem(treatment.getKey(),props -> new MedItems.Medicine(props,treatment.getValue()));
        }
        ITEMS.registerItem("medical_kit",props -> new MedItems.Kit(props.stacksTo(1)));
        ITEMS.register(bus);
        BLOCKS.register(bus);
        ATTACHMENTS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) ITEMS.getEntries().forEach(item -> event.accept(item.get()));
        });
        NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post event) -> {
            if (event.getEntity() instanceof ServerPlayer player) MedService.damage(player,event.getSource(),event.getNewDamage());
        });
        NeoForge.EVENT_BUS.addListener((LivingEntityUseItemEvent.Finish event) -> {
            if (event.getEntity() instanceof ServerPlayer player) MedService.ate(player,event.getItem());
        });
        NeoForge.EVENT_BUS.addListener((PlayerTickEvent.Post event) -> {
            if (event.getEntity() instanceof ServerPlayer player && player.tickCount%20==0) MedService.tick(player);
        });
    }
}
