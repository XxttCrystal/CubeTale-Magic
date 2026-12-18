package com.xxttcrystal.cube_magic_content.dummy;

import com.xxttcrystal.cube_magic_content.registry.ContentEntities;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Places a training dummy like an armor stand (snapped to 45 degrees, facing the player). A picked-up dummy keeps
 * its configuration in the item's custom data.
 */
public class TrainingDummyItem extends Item {
    public static final String CONFIG_KEY = "DummyConfig";

    public TrainingDummyItem(Properties properties) { super(properties); }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (context.getClickedFace() == Direction.DOWN) return InteractionResult.FAIL;
        Level level = context.getLevel();
        BlockPos pos = new BlockPlaceContext(context).getClickedPos();
        ItemStack stack = context.getItemInHand();
        Vec3 bottom = Vec3.atBottomCenterOf(pos);
        AABB box = ContentEntities.TRAINING_DUMMY.get().getDimensions().makeBoundingBox(bottom.x, bottom.y, bottom.z);
        if (!level.noCollision(null, box) || !level.getEntities(null, box).isEmpty()) return InteractionResult.FAIL;
        if (level instanceof ServerLevel server) {
            TrainingDummy dummy = ContentEntities.TRAINING_DUMMY.get().create(server,
                    net.minecraft.world.entity.EntityType.createDefaultStackConfig(server, stack, context.getPlayer()),
                    pos, MobSpawnType.SPAWN_EGG, true, true);
            if (dummy == null) return InteractionResult.FAIL;
            CustomData data = stack.get(DataComponents.CUSTOM_DATA);
            if (data != null && data.contains(CONFIG_KEY)) dummy.loadConfig(DummyConfig.load(data.copyTag().getCompound(CONFIG_KEY)));
            float yaw = Mth.floor((Mth.wrapDegrees(context.getRotation() - 180) + 22.5f) / 45) * 45f;
            dummy.moveTo(dummy.getX(), dummy.getY(), dummy.getZ(), yaw, 0);
            dummy.setYBodyRot(yaw);
            dummy.applyConfig();
            server.addFreshEntityWithPassengers(dummy);
            level.playSound(null, dummy.getX(), dummy.getY(), dummy.getZ(), SoundEvents.ARMOR_STAND_PLACE, SoundSource.BLOCKS, 0.75f, 0.8f);
            dummy.gameEvent(GameEvent.ENTITY_PLACE, context.getPlayer());
        }
        stack.shrink(1);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.cube_magic_content.training_dummy.desc").withStyle(ChatFormatting.GRAY));
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data != null && data.contains(CONFIG_KEY))
            tooltip.add(Component.translatable("item.cube_magic_content.training_dummy.configured").withStyle(ChatFormatting.DARK_GREEN));
    }
}
