package com.pikmin.companions;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.entity.PartEntity;

// ダマグモキャノンの頭の当たり判定(ユーザーの指定: 頭だけに当たる。ManAtLegsEntity.boxAt)。
// 当たると本体にダメージ。倒されたあとは当たらない
public class ManAtLegsPart extends PartEntity<ManAtLegsEntity> {

    private final int boxIndex;

    public ManAtLegsPart(ManAtLegsEntity parent, int boxIndex) {
        super(parent);
        this.boxIndex = boxIndex;
        this.refreshBox();
    }

    // 本体の位置・形に合わせて、当たり判定を置き直す
    public void refreshBox() {
        ManAtLegsEntity parent = this.getParent();
        if (parent == null) {
            return;
        }
        this.setPosRaw(parent.getX(), parent.getY(), parent.getZ());
        this.xo = parent.getX();
        this.yo = parent.getY();
        this.zo = parent.getZ();
        this.xOld = parent.getX();
        this.yOld = parent.getY();
        this.zOld = parent.getZ();
        AABB box = parent.boxAt(this.boxIndex);
        this.setBoundingBox(box != null ? box : new AABB(parent.position(), parent.position()));
    }

    @Override
    protected AABB makeBoundingBox() {
        ManAtLegsEntity parent = this.getParent();
        AABB box = parent == null ? null : parent.boxAt(this.boxIndex);
        return box != null ? box : super.makeBoundingBox();
    }

    @Override
    protected void defineSynchedData() {
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    public boolean isPickable() {
        return this.getParent().isBoxActive(this.boxIndex);
    }

    @Override
    public ItemStack getPickResult() {
        return this.getParent().getPickResult();
    }

    // ここに当たったら、本体にダメージ
    @Override
    public boolean hurt(DamageSource source, float amount) {
        return !this.isInvulnerableTo(source) && this.getParent().isBoxActive(this.boxIndex)
                && this.getParent().hurt(source, amount);
    }

    @Override
    public boolean is(Entity entity) {
        return this == entity || this.getParent() == entity;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }
}
