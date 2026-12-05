package com.pikmin.companions;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.entity.PartEntity;

// ダマグモインフェルノの体の一部の当たり判定(0 = 頭、1から = 足にそって並べた箱。GroovyLongLegsEntity.boxAt)。
// 当たると本体にダメージ(足の箱なら、本体がダメージを減らす)。使っていない箱(眠っている間の足など)は当たらない
public class GroovyLongLegsPart extends PartEntity<GroovyLongLegsEntity> {

    private final int boxIndex;

    public GroovyLongLegsPart(GroovyLongLegsEntity parent, int boxIndex) {
        super(parent);
        this.boxIndex = boxIndex;
        this.refreshBox();
    }

    // 本体の位置・形に合わせて、当たり判定を置き直す
    public void refreshBox() {
        GroovyLongLegsEntity parent = this.getParent();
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
        GroovyLongLegsEntity parent = this.getParent();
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

    // ここに当たったら、本体にダメージ(どの箱に当たったかを伝える)
    @Override
    public boolean hurt(DamageSource source, float amount) {
        return !this.isInvulnerableTo(source) && this.getParent().isBoxActive(this.boxIndex)
                && this.getParent().hurtFromPart(this.boxIndex, source, amount);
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
