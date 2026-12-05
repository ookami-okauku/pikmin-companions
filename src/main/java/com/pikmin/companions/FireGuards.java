package com.pikmin.companions;

import java.util.List;
import javax.annotation.Nullable;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// 焚き火ガード(ユーザーの指定: 焚き火にプロテクターを張って、ピクミンが燃えないようにする)。
// ・焚き火ガード(アイテム)で焚き火(ふつう・魂)を右クリック → 金網の囲いのついた「ガードつき焚き火」に変わる(火・向き・のせた食べ物はそのまま)
// ・ガードつき焚き火は、当たり判定が1ブロックの高さの四角なので、上に乗っても燃えない(entityInside も何もしない)。
//   火のつけ消し・料理・煙・明るさは、ふつうの焚き火と同じ(マイクラの焚き火のブロックエンティティをそのまま使う。
//   マイクラの決まりではほかのブロックに焚き火のブロックエンティティを使えないので、mixin/BlockEntityTypeMixin で許す)
// ・素手でしゃがんで右クリック → ガードを外して、ふつうの焚き火に戻す(ガードは手に戻る)
// ・ビーグル号でシザイ10個(ユーザーの指定)
public final class FireGuards {

    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, PikminCompanionsMod.MODID);
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, PikminCompanionsMod.MODID);

    public static final RegistryObject<Block> GUARDED_CAMPFIRE =
            BLOCKS.register("guarded_campfire", () -> new GuardedCampfireBlock(true, 1,
                    BlockBehaviour.Properties.copy(Blocks.CAMPFIRE)));
    public static final RegistryObject<Block> GUARDED_SOUL_CAMPFIRE =
            BLOCKS.register("guarded_soul_campfire", () -> new GuardedCampfireBlock(false, 2,
                    BlockBehaviour.Properties.copy(Blocks.SOUL_CAMPFIRE)));

    public static final RegistryObject<Item> FIRE_GUARD =
            ITEMS.register("fire_guard", () -> new FireGuardItem(new Item.Properties().stacksTo(16)));

    private FireGuards() {
    }

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
    }

    // ガードつき焚き火 ↔ ふつうの焚き火 に変える(火・向き・水・のろし・のせた食べ物はそのまま)
    static void swap(Level level, BlockPos pos, BlockState from, Block to) {
        BlockState next = to.defaultBlockState()
                .setValue(CampfireBlock.LIT, from.getValue(CampfireBlock.LIT))
                .setValue(CampfireBlock.SIGNAL_FIRE, from.getValue(CampfireBlock.SIGNAL_FIRE))
                .setValue(CampfireBlock.WATERLOGGED, from.getValue(CampfireBlock.WATERLOGGED))
                .setValue(CampfireBlock.FACING, from.getValue(CampfireBlock.FACING));
        CompoundTag saved = null;
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof CampfireBlockEntity campfire) {
            saved = campfire.saveWithoutMetadata();
            campfire.getItems().clear();   // 置きかえるときに、のせた食べ物がこぼれないように
        }
        level.setBlock(pos, next, Block.UPDATE_ALL);
        if (saved != null && level.getBlockEntity(pos) instanceof CampfireBlockEntity campfire) {
            campfire.load(saved);
            campfire.setChanged();
            level.sendBlockUpdated(pos, next, next, Block.UPDATE_ALL);
        }
        level.gameEvent(null, GameEvent.BLOCK_CHANGE, pos);
    }

    // ---- ガードつき焚き火 ----
    public static class GuardedCampfireBlock extends CampfireBlock {

        public GuardedCampfireBlock(boolean spawnParticles, int fireDamage, BlockBehaviour.Properties properties) {
            super(spawnParticles, fireDamage, properties);
        }

        // 囲いの形(1ブロックの四角)。上に乗っても焚き火にふれない
        @Override
        public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return Shapes.block();
        }

        @Override
        public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return Shapes.block();
        }

        // ガードがあるので、ふれても燃えない
        @Override
        public void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        }

        @Override
        public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
            // 素手でしゃがんで右クリック: ガードを外す
            if (player.isShiftKeyDown() && player.getItemInHand(hand).isEmpty() && hand == InteractionHand.MAIN_HAND) {
                if (!level.isClientSide) {
                    swap(level, pos, state, this == GUARDED_SOUL_CAMPFIRE.get() ? Blocks.SOUL_CAMPFIRE : Blocks.CAMPFIRE);
                    level.playSound(null, pos, SoundEvents.CHAIN_BREAK, SoundSource.BLOCKS, 0.8F, 1.0F);
                    if (!player.getAbilities().instabuild && !player.addItem(new ItemStack(FIRE_GUARD.get()))) {
                        player.drop(new ItemStack(FIRE_GUARD.get()), false);
                    }
                    player.displayClientMessage(PikminText.msg("fire_guard_removed"), true);
                }
                return InteractionResult.sidedSuccess(level.isClientSide);
            }
            return super.use(state, level, pos, player, hand, hit);
        }

        @Override
        public ItemStack getCloneItemStack(BlockGetter level, BlockPos pos, BlockState state) {
            return new ItemStack(FIRE_GUARD.get());
        }
    }

    // ---- 焚き火ガード(アイテム) ----
    public static class FireGuardItem extends Item {

        public FireGuardItem(Item.Properties properties) {
            super(properties);
        }

        @Override
        public InteractionResult useOn(UseOnContext context) {
            Level level = context.getLevel();
            BlockPos pos = context.getClickedPos();
            BlockState state = level.getBlockState(pos);
            Block to = state.is(Blocks.CAMPFIRE) ? GUARDED_CAMPFIRE.get()
                    : state.is(Blocks.SOUL_CAMPFIRE) ? GUARDED_SOUL_CAMPFIRE.get() : null;
            if (to == null) {
                return InteractionResult.PASS;
            }
            if (!level.isClientSide) {
                swap(level, pos, state, to);
                level.playSound(null, pos, SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, 0.9F, 1.0F);
                Player player = context.getPlayer();
                if (player != null) {
                    if (!player.getAbilities().instabuild) {
                        context.getItemInHand().shrink(1);
                    }
                    player.displayClientMessage(PikminText.msg("fire_guard_attached"), true);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        @Override
        public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
            tooltip.add(Component.translatable("item.pikmin_companions_mod.fire_guard.desc1").withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable("item.pikmin_companions_mod.fire_guard.desc2").withStyle(ChatFormatting.GRAY));
        }
    }
}
