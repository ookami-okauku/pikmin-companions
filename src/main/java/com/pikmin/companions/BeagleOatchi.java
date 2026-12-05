package com.pikmin.companions;

import java.util.List;
import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.entity.EntityTypeTest;

// ビーグル号から、オッチンを出す・入れる
public class BeagleOatchi {
    public static final String FROM_BEAGLE = "FromBeagle";   // ビーグル号で出したオッチンの目印
    private static final long COOLDOWN_TICKS = 3600L;        // 倒れたあとの、クールタイム(3600tick = 3分)
    private static final double STORE_RANGE = 16.0D;         // この距離以内のオッチンを、入れられる

    // しゃがみ右クリック: 近くにオッチンがいれば入れる。いなければ出す
    public static void summon(ServerPlayer player, BlockPos lowerPos) {
        ServerLevel level = player.serverLevel();
        BeagleData data = BeagleData.get(level);

        // 近くに自分のオッチンがいる → ビーグル号に入れる
        OatchiEntity near = findNearest(player);
        if (near != null) {
            store(near, player, true);
            return;
        }

        // 遠くにいる(読み込まれている場所に、生きている)
        if (hasLivingOatchi(player)) {
            message(player, PikminText.msg("beagle_far"));
            return;
        }

        // クールタイム中
        long now = level.getServer().overworld().getGameTime();
        long end = data.getCooldownEnd(player.getUUID());
        if (now < end) {
            long seconds = (end - now + 19L) / 20L;
            message(player, PikminText.msg("beagle_cooldown", seconds));
            return;
        }

        // 出す(入っていれば、その状態で。なければ、新しく)
        OatchiEntity oatchi = null;
        CompoundTag stored = data.getStored(player.getUUID());
        if (stored != null) {
            Entity e = EntityType.create(stored, level).orElse(null);
            if (e instanceof OatchiEntity o) {
                o.setUUID(UUID.randomUUID());
                o.getPersistentData().remove(BeagleReturn.WAIT_KEY);
                oatchi = o;
            }
        }
        if (oatchi == null) {
            oatchi = PikminEntities.OATCHI.get().create(level);
        }
        if (oatchi == null) {
            return;
        }

        double x = lowerPos.getX() + 0.5D;
        double y = lowerPos.getY();
        double z = lowerPos.getZ() + 0.5D;
        oatchi.moveTo(x, y, z, player.getYRot() + 180.0F, 0.0F);
        oatchi.setupFromBeagle(player);   // 持ち主を決めて、連れ歩き状態にする
        level.addFreshEntity(oatchi);

        data.setStored(player.getUUID(), null);
        data.setOatchi(player.getUUID(), oatchi.getUUID());

        level.sendParticles(ParticleTypes.END_ROD, x, y + 0.6D, z, 16, 0.5D, 0.4D, 0.5D, 0.03D);
        level.playSound(null, x, y, z, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 0.8F, 1.2F);
        message(player, PikminText.msg("beagle_out"));
    }

    // ビーグル号に入れる(manual: プレイヤーが入れた / false: 自動で戻った)
    public static boolean store(OatchiEntity oatchi, @Nullable ServerPlayer messageTo, boolean manual) {
        UUID owner = oatchi.getBeagleOwnerId();
        if (owner == null || !(oatchi.level() instanceof ServerLevel level)) {
            return false;
        }
        BeagleData data = BeagleData.get(level);

        if (data.hasStored(owner)) {
            message(messageTo, PikminText.msg("beagle_already"));
            return false;
        }
        if (oatchi.hasPassenger(p -> p instanceof Player)) {
            message(messageTo, PikminText.msg("beagle_riding"));
            return false;
        }

        oatchi.ejectPassengers();   // 乗っているピクミンを降ろす
        CompoundTag tag = new CompoundTag();
        if (!oatchi.save(tag)) {
            return false;
        }
        tag.remove("Passengers");
        data.setStored(owner, tag);
        data.setOatchi(owner, null);

        level.sendParticles(ParticleTypes.END_ROD, oatchi.getX(), oatchi.getY() + 0.6D, oatchi.getZ(),
                16, 0.5D, 0.4D, 0.5D, 0.03D);
        level.playSound(null, oatchi.getX(), oatchi.getY(), oatchi.getZ(),
                SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 0.8F, 1.2F);
        oatchi.discard();

        message(messageTo, PikminText.msg(manual ? "beagle_stored" : "beagle_returned"));
        return true;
    }

    // いちばん近い、自分のオッチン
    @Nullable
    private static OatchiEntity findNearest(ServerPlayer player) {
        List<OatchiEntity> list = player.serverLevel().getEntitiesOfClass(OatchiEntity.class,
                player.getBoundingBox().inflate(STORE_RANGE),
                o -> o.isAlive() && o.isOwnedBy(player));
        OatchiEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (OatchiEntity o : list) {
            double d = o.distanceToSqr(player);
            if (d < bestDist) {
                bestDist = d;
                best = o;
            }
        }
        return best;
    }

    // どこかのディメンションで、自分のオッチンが、生きているか(読み込まれている場所だけ)
    private static boolean hasLivingOatchi(ServerPlayer player) {
        for (ServerLevel l : player.getServer().getAllLevels()) {
            if (!l.getEntities(EntityTypeTest.forClass(OatchiEntity.class),
                    o -> o.isAlive() && o.isOwnedBy(player)).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    // オッチンが倒れた: ビーグル号で出したものは、アイテムごとビーグル号に戻して、クールタイムを始める
    public static void onOatchiDeath(ServerLevel level, OatchiEntity oatchi) {
        BeagleData data = BeagleData.get(level);
        UUID owner = oatchi.getBeagleOwnerId();

        if (owner != null && oatchi.getUUID().equals(data.getOatchi(owner)) && !data.hasStored(owner)) {
            oatchi.ejectPassengers();   // 乗っているピクミンを降ろす
            CompoundTag tag = new CompoundTag();
            if (oatchi.save(tag)) {
                // 倒れた状態を消して、体力を満タンにして、保存する
                tag.remove("Passengers");
                tag.remove("DeathTime");
                tag.remove("HurtTime");
                tag.remove("HurtByTimestamp");
                tag.remove("ActiveEffects");
                tag.remove("Fire");
                tag.putFloat("Health", oatchi.getMaxHealth());
                data.setStored(owner, tag);
                oatchi.setKeepBagOnDeath(true);   // バッグの中身を、落とさない

                ServerPlayer player = level.getServer().getPlayerList().getPlayer(owner);
                message(player, PikminText.msg("beagle_fainted"));
            }
        }

        long now = level.getServer().overworld().getGameTime();
        data.onOatchiDeath(oatchi.getUUID(), now + COOLDOWN_TICKS);
    }

    private static void message(@Nullable ServerPlayer player, Component text) {
        if (player != null) {
            player.displayClientMessage(text, true);
        }
    }
}