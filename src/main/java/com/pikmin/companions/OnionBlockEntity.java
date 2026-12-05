package com.pikmin.companions;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;

// オニヨンの中身: 使える色の一覧(ピクミンの数は、プレイヤーごとにOnionStorageが持つ)
public class OnionBlockEntity extends BlockEntity implements GeoBlockEntity {

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    // ★追加: ふわふわ浮くアニメーション(ループ)
    private static final RawAnimation FLOAT_ANIM =
            RawAnimation.begin().thenLoop("animation.onion.float");

    private final EnumSet<PikminColor> colors = EnumSet.noneOf(PikminColor.class);

    // 色を、オニヨンの並び順で並べたもの(帯への割り当てに使う)
    private List<PikminColor> sortedColors = List.of();

    // ★まわりに芽が埋まれる場所があるかを調べる間かく(tick)
    private static final int SPROUT_ROOM_CHECK_INTERVAL = 40;
    // ★アイテムになったことを知らせる、まわりのプレイヤーの範囲(ブロック)
    private static final double POP_NOTICE_RANGE = 16.0D;

    public OnionBlockEntity(BlockPos pos, BlockState state) {
        super(PikminOnions.ONION_BLOCK_ENTITY.get(), pos, state);
    }

    // 置いたあとで、まわりに芽が埋まれる場所が足りなくなったら(PikminSprouts.hasRoomForSprouts)、
    // オニヨンはアイテムになって、その場に落ちる(ユーザーの指定)。まわりのチャンクが読みこまれていないときは調べない
    public static void serverTick(Level level, BlockPos pos, BlockState state, OnionBlockEntity onion) {
        if ((level.getGameTime() + pos.hashCode()) % SPROUT_ROOM_CHECK_INTERVAL != 0) {
            return;
        }
        if (!level.hasChunksAt(pos.offset(-3, 0, -3), pos.offset(3, 0, 3))) {
            return;
        }
        if (PikminSprouts.hasRoomForSprouts(level, pos)) {
            return;
        }
        Block.popResource(level, pos, OnionBlockItem.withColors(
                PikminOnions.ONION_ITEM.get(), onion.getColors().toArray(new PikminColor[0])));
        for (int dy = 2; dy >= 0; dy--) {   // 上・中・土台を消す
            BlockPos part = pos.above(dy);
            if (level.getBlockState(part).is(PikminOnions.ONION.get())) {
                level.setBlock(part, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
        if (level instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.POOF, pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D,
                    20, 0.4D, 0.8D, 0.4D, 0.03D);
            level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 1.0F, 0.6F);
            for (Player player : serverLevel.players()) {
                if (player.distanceToSqr(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D) <= POP_NOTICE_RANGE * POP_NOTICE_RANGE) {
                    player.displayClientMessage(PikminText.msg("onion_popped_no_room"), false);
                }
            }
        }
    }

    // 使える色の一覧(コピーを返す)
    public EnumSet<PikminColor> getColors() {
        return EnumSet.copyOf(this.colors);
    }

    public boolean hasColor(PikminColor color) {
        return this.colors.contains(color);
    }

    // 置いたときに、使える色をまとめて設定する
    public void setColors(Collection<PikminColor> newColors) {
        this.colors.clear();
        this.colors.addAll(newColors);
        this.refreshSortedColors();
        this.setChanged();
        // ★追加: 画面側にも、色の変更を送る
        if (this.level != null && !this.level.isClientSide) {
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), Block.UPDATE_ALL);
        }
    }

    // ★追加: 帯の番号に対応する色(割り当てがなければ null)
    @Nullable
    public PikminColor getBandColor(int band) {
        return OnionBands.colorOfBand(this.sortedColors, band);
    }

    private void refreshSortedColors() {
        List<PikminColor> list = new ArrayList<>(this.colors);
        list.sort(Comparator.comparingInt(PikminColor::getOnionOrder));
        this.sortedColors = list;
    }

    // モデルが3ブロックの高さ・横に広いので、描く範囲を広げる(ブロックの外に出ても消えないように)
    @Override
    public AABB getRenderBoundingBox() {
        return new AABB(this.worldPosition)
                .inflate(3.0D, 0.0D, 3.0D)
                .expandTowards(0.0D, 3.5D, 0.0D);
    }

    // ★追加: 画面側へ送るデータ(色の一覧)
    @Override
    public CompoundTag getUpdateTag() {
        return this.saveWithoutMetadata();
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    // アニメーションは、あとのステップで足す
    // ★変更: ふわふわ浮くアニメーションを、いつも再生する
    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "float_controller", 0,
                state -> state.setAndContinue(FLOAT_ANIM)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);

        ListTag colorList = new ListTag();
        for (PikminColor color : this.colors) {
            colorList.add(StringTag.valueOf(color.getId()));
        }
        tag.put("Colors", colorList);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);

        this.colors.clear();
        ListTag colorList = tag.getList("Colors", Tag.TAG_STRING);
        for (int i = 0; i < colorList.size(); i++) {
            PikminColor color = PikminColor.fromId(colorList.getString(i));
            if (color != null) {
                this.colors.add(color);
            }
        }
        this.refreshSortedColors();
    }
}