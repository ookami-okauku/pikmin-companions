package com.pikmin.companions;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;

import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;

import javax.annotation.Nullable;

// ウジンコ♀。おとなしくて、攻撃しない(噛まない・ピクミンを挟まない)。
// 地面の下にいて、近くに誰かが来ると出てくる・5秒誰もいないと潜る・音・体力・オッチンの突進で一撃、などは
// ♂(SheargrubMaleEntity)と同じなので、♂のクラスを土台にして、違うところだけ書き換えている
public class SheargrubFemaleEntity extends SheargrubMaleEntity {

    public SheargrubFemaleEntity(EntityType<? extends SheargrubFemaleEntity> type, Level level) {
        super(type, level);
    }

    // 行動: うろうろ歩く・まわりを見るだけ(襲う相手は、決めない)
    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(1, new FloatGoal(this));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8D));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 6.0F));
        this.goalSelector.addGoal(7, new RandomLookAroundGoal(this));
    }

    // 自然に出現できる場所: ♂と同じ(明るさ・時間は関係なし、平和な難易度ではない)
    public static boolean checkFemaleSpawnRules(EntityType<SheargrubFemaleEntity> type, ServerLevelAccessor level,
                                                MobSpawnType spawnType, BlockPos pos, RandomSource random) {
        return level.getDifficulty() != Difficulty.PEACEFUL
                && Mob.checkMobSpawnRules(type, level, spawnType, pos, random);
    }

    // ★1回の出現での、♀の群れの最大数(数の範囲は sheargrub_female_spawns.json の minCount・maxCount)
    @Override
    public int getMaxSpawnClusterSize() {
        return 5;
    }

    // ---- ♀の群れといっしょに、♂も出る ----
    // ウジンコの自然な出現は、♀の群れ(1〜5匹)が中心。群れの最初の1匹が出たときに、
    // 近くに♂を 0〜5匹 出す(♂の数は、♀の数とは関係なく決まる)
    private static final int MALE_MIN = 0;            // ★♂の数(いちばん少ないとき)
    private static final int MALE_MAX = 5;            // ★♂の数(いちばん多いとき)
    private static final int MALE_SPAWN_RADIUS = 4;   // ♂が出る、♀からの距離(ブロック)
    private static final int MALE_SPAWN_TRIES = 8;    // 1匹ごとに、出られる場所を探す回数

    // 「この群れの♂は、もう出した」という印(同じ群れの、2匹目以降の♀に渡される)
    private static class GroupStarted implements SpawnGroupData {
    }

    @Override
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason,
                                        @Nullable SpawnGroupData data, @Nullable CompoundTag tag) {
        SpawnGroupData result = super.finalizeSpawn(level, difficulty, reason, data, tag);
        if (reason != MobSpawnType.NATURAL && reason != MobSpawnType.CHUNK_GENERATION) {
            return result;   // スポーンエッグなどのときは、♂は出さない
        }
        if (data instanceof GroupStarted) {
            return data;     // 同じ群れの、2匹目以降
        }
        int count = MALE_MIN + this.random.nextInt(MALE_MAX - MALE_MIN + 1);
        for (int i = 0; i < count; i++) {
            spawnMaleNearby(level, difficulty, reason);
        }
        return new GroupStarted();
    }

    // ♀の近くの、立てる場所(空いていて、足元が固い・水の中ではない)に♂を1匹出す
    private void spawnMaleNearby(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason) {
        SheargrubMaleEntity male = Sheargrubs.SHEARGRUB_MALE.get().create(level.getLevel());
        if (male == null) return;
        BlockPos base = this.blockPosition();
        for (int i = 0; i < MALE_SPAWN_TRIES; i++) {
            int dx = this.random.nextInt(MALE_SPAWN_RADIUS * 2 + 1) - MALE_SPAWN_RADIUS;
            int dz = this.random.nextInt(MALE_SPAWN_RADIUS * 2 + 1) - MALE_SPAWN_RADIUS;
            for (int dy = 1; dy >= -1; dy--) {
                BlockPos pos = base.offset(dx, dy, dz);
                if (!level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) {
                    continue;
                }
                male.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, this.random.nextFloat() * 360.0F, 0.0F);
                if (level.noCollision(male) && !level.containsAnyLiquid(male.getBoundingBox())) {
                    male.finalizeSpawn(level, difficulty, reason, null, null);
                    level.addFreshEntity(male);
                    return;
                }
            }
        }
    }

    // ---- アニメ(♀には、噛む・食べるのアニメはない) ----

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        RawAnimation underground = RawAnimation.begin().thenLoop("animation.sheargrub_female.underground");
        RawAnimation rumble = RawAnimation.begin().thenLoop("animation.sheargrub_female.rumble");
        RawAnimation emerge = RawAnimation.begin().thenPlayAndHold("animation.sheargrub_female.emerge");
        RawAnimation burrow = RawAnimation.begin().thenPlayAndHold("animation.sheargrub_female.burrow");
        RawAnimation walk = RawAnimation.begin().thenLoop("animation.sheargrub_female.walk");
        RawAnimation idle = RawAnimation.begin().thenLoop("animation.sheargrub_female.idle");

        // 切り替わるときの補間は0(ぐるっと回る見た目の崩れを防ぐ)
        controllers.add(new AnimationController<>(this, "move_controller", 0, state -> {
            SheargrubFemaleEntity e = state.getAnimatable();
            return switch (e.getState()) {
                case STATE_UNDERGROUND -> state.setAndContinue(underground);
                case STATE_RUMBLE -> state.setAndContinue(rumble);
                case STATE_EMERGE -> state.setAndContinue(emerge);
                case STATE_BURROW -> state.setAndContinue(burrow);
                default -> state.isMoving() ? state.setAndContinue(walk) : state.setAndContinue(idle);
            };
        }));
    }
}
