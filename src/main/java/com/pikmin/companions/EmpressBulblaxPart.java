package com.pikmin.companions;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.entity.PartEntity;

// クイーンチャッピーの体の一部(頭・胴体・おなかの前・おなかの後ろ・おしり)の当たり判定。
// 形は本体(EmpressBulblaxEntity.boxAt)が決める。ここに当たったダメージは、本体のHPが減る
public class EmpressBulblaxPart extends PartEntity<EmpressBulblaxEntity> {

    private final int boxIndex;   // EmpressBulblaxEntity.BODY_BOXES の何番目か

    public EmpressBulblaxPart(EmpressBulblaxEntity parent, int boxIndex) {
        super(parent);
        this.boxIndex = boxIndex;
        this.refreshBox();
    }

    // 本体の位置・向きに合わせて、当たり判定を置き直す
    public void refreshBox() {
        EmpressBulblaxEntity parent = this.getParent();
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
        this.setBoundingBox(parent.boxAt(this.boxIndex, parent.position()));
    }

    // コンストラクタの途中(本体がまだないとき)は、標準の形
    @Override
    protected AABB makeBoundingBox() {
        EmpressBulblaxEntity parent = this.getParent();
        if (parent == null) {
            return super.makeBoundingBox();
        }
        return parent.boxAt(this.boxIndex, this.position());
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
        return true;
    }

    @Override
    public ItemStack getPickResult() {
        return this.getParent().getPickResult();
    }

    // ここに当たったら、本体にダメージ
    @Override
    public boolean hurt(DamageSource source, float amount) {
        return !this.isInvulnerableTo(source) && this.getParent().hurt(source, amount);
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
