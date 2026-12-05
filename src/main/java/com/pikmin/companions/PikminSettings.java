package com.pikmin.companions;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;

// ピクミンの設定(プレイヤーごと)。インベントリの「ピクミンの設定」タブの画面(client/PikminSettingsScreen)で変える。
// 中身はプレイヤーのデータ(getPersistentData の SAVE_KEY)に覚え、生き返っても引きつぐ。
// 画面側には SyncPacket で知らせる(画面のボタンに、いまの値を出すため)。
// 中立mob をねらうかどうかは、ピクミン・オッチンの「持ち主」の設定で決まる(マルチプレイでも、人ごとにちがう)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class PikminSettings {

    private static final String SAVE_KEY = "PikminSettings";
    private static final String EXCLUDED_KEY = "NeutralExcluded";

    // ---- on/off の設定(ここに足すと、設定が増える。画面のボタンも、この順に並ぶ) ----
    public enum Option {
        // 攻撃対象に中立mobも含めるか(デフォルト: off)
        ATTACK_NEUTRAL("AttackNeutral", false),
        // 攻撃対象に友好mobも含めるか(デフォルト: off)
        ATTACK_PASSIVE("AttackPassive", false);

        public final String key;
        public final boolean defaultValue;

        Option(String key, boolean defaultValue) {
            this.key = key;
            this.defaultValue = defaultValue;
        }
    }

    // ---- 中立mob の一覧(「攻撃しない」にできるもの。画面にも、この順に並ぶ) ----
    // マイクラの中立mob(NeutralMob)。ほかの MOD の中立mob は、まとめて OTHER_NEUTRAL で決める
    public static final List<String> NEUTRAL_MOBS = List.of(
            "minecraft:wolf", "minecraft:bee", "minecraft:iron_golem",
            "minecraft:polar_bear", "minecraft:enderman", "minecraft:zombified_piglin");
    public static final String OTHER_NEUTRAL = "other";

    // ---- 友好mob のグループ(「攻撃しない」にできる単位。種類が多いので、仲間ごとにまとめる。画面にも、この順に並ぶ) ----
    // 覚えるときの名前は "passive:<グループ>"。どのグループにも入らない友好mob(ほかの MOD など)は PASSIVE_OTHER
    public static final Map<String, List<String>> PASSIVE_GROUPS = new LinkedHashMap<>();
    static {
        PASSIVE_GROUPS.put("passive:livestock", List.of(   // 家畜
                "minecraft:cow", "minecraft:mooshroom", "minecraft:pig", "minecraft:sheep",
                "minecraft:chicken", "minecraft:rabbit", "minecraft:goat"));
        PASSIVE_GROUPS.put("passive:mounts", List.of(      // 乗れる動物
                "minecraft:horse", "minecraft:donkey", "minecraft:mule", "minecraft:skeleton_horse",
                "minecraft:zombie_horse", "minecraft:camel", "minecraft:strider", "minecraft:llama",
                "minecraft:trader_llama"));
        PASSIVE_GROUPS.put("passive:pets", List.of(        // ペットになる動物
                "minecraft:cat", "minecraft:ocelot", "minecraft:parrot", "minecraft:fox", "minecraft:axolotl"));
        PASSIVE_GROUPS.put("passive:aquatic", List.of(     // 水の生き物
                "minecraft:squid", "minecraft:glow_squid", "minecraft:cod", "minecraft:salmon",
                "minecraft:tropical_fish", "minecraft:pufferfish", "minecraft:dolphin", "minecraft:turtle",
                "minecraft:frog", "minecraft:tadpole"));
        PASSIVE_GROUPS.put("passive:villagers", List.of(   // 村人・行商人
                "minecraft:villager", "minecraft:wandering_trader"));
        PASSIVE_GROUPS.put("passive:helpers", List.of(     // スノーゴーレム・アレイ
                "minecraft:snow_golem", "minecraft:allay"));
        PASSIVE_GROUPS.put("passive:wild", List.of(        // 野生の動物
                "minecraft:panda", "minecraft:bat", "minecraft:sniffer"));
    }
    public static final String PASSIVE_OTHER = "passive:other";

    // 「攻撃しない」にできる名前か(へんな名前を、たくさん覚えないように)
    private static boolean isExcludableId(String id) {
        return NEUTRAL_MOBS.contains(id) || OTHER_NEUTRAL.equals(id)
                || PASSIVE_GROUPS.containsKey(id) || PASSIVE_OTHER.equals(id);
    }

    // 画面側が覚えておく、いまの値(サーバーから SyncPacket で届く)
    private static final boolean[] CLIENT_VALUES = new boolean[Option.values().length];
    private static final Set<String> CLIENT_EXCLUDED = new HashSet<>();
    static {
        for (Option o : Option.values()) {
            CLIENT_VALUES[o.ordinal()] = o.defaultValue;
        }
    }

    // ---- サーバー側 ----

    private static CompoundTag data(Player player) {
        return player.getPersistentData().getCompound(SAVE_KEY);
    }

    private static void saveData(Player player, CompoundTag tag) {
        player.getPersistentData().put(SAVE_KEY, tag);
    }

    public static boolean get(Player player, Option option) {
        CompoundTag tag = data(player);
        return tag.contains(option.key) ? tag.getBoolean(option.key) : option.defaultValue;
    }

    public static void set(ServerPlayer player, Option option, boolean value) {
        CompoundTag tag = data(player);
        tag.putBoolean(option.key, value);
        saveData(player, tag);
        sync(player);
    }

    // 「攻撃しない」にしている中立mob(登録名、または OTHER_NEUTRAL)
    public static Set<String> getExcluded(Player player) {
        Set<String> set = new HashSet<>();
        ListTag list = data(player).getList(EXCLUDED_KEY, Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            set.add(list.getString(i));
        }
        return set;
    }

    public static void setExcluded(ServerPlayer player, String id, boolean excluded) {
        Set<String> set = getExcluded(player);
        if (excluded) {
            set.add(id);
        } else {
            set.remove(id);
        }
        ListTag list = new ListTag();
        for (String s : set) {
            list.add(StringTag.valueOf(s));
        }
        CompoundTag tag = data(player);
        tag.put(EXCLUDED_KEY, list);
        saveData(player, tag);
        sync(player);
    }

    // 画面側に、ぜんぶの設定を知らせる
    public static void sync(ServerPlayer player) {
        boolean[] values = new boolean[Option.values().length];
        for (Option o : Option.values()) {
            values[o.ordinal()] = get(player, o);
        }
        PikminNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new SyncPacket(values, getExcluded(player)));
    }

    // ---- 画面側 ----

    public static boolean getClient(Option option) {
        return CLIENT_VALUES[option.ordinal()];
    }

    public static boolean isExcludedClient(String id) {
        return CLIENT_EXCLUDED.contains(id);
    }

    // 画面で変えたとき: すぐ画面に出して、サーバーに知らせる
    public static void changeFromClient(Option option, boolean value) {
        CLIENT_VALUES[option.ordinal()] = value;
        PikminNetwork.CHANNEL.sendToServer(new SetPacket(option, value));
    }

    public static void changeExcludedFromClient(String id, boolean excluded) {
        if (excluded) {
            CLIENT_EXCLUDED.add(id);
        } else {
            CLIENT_EXCLUDED.remove(id);
        }
        PikminNetwork.CHANNEL.sendToServer(new SetExcludedPacket(id, excluded));
    }

    // ---- ねらってよい相手か(ピクミン・オッチン・ロックオンレンズなど、すべてここで決める) ----

    // owner: ピクミン・オッチンの持ち主(ロックオンレンズは、使う人)。いなければ null(中立mob はねらわない)。
    // enemyBase: ふつうの敵を「Enemy(スライム・ガストなどもふくむ)」で見るなら true、「Monster」で見るなら false
    // (今までの、それぞれの機能の見かたに合わせるため)
    public static boolean isTargetFor(@Nullable Player owner, Entity target, boolean enemyBase) {
        if (!(target instanceof LivingEntity living) || !living.isAlive()
                || target instanceof Player || target instanceof PikminEntity || target instanceof OatchiEntity) {
            return false;
        }
        if (target instanceof NeutralMob) {
            return owner != null && allowsNeutral(owner, living);
        }
        if (enemyBase ? target instanceof Enemy : target instanceof Monster) {
            return true;   // ふつうの敵
        }
        // 友好mob(敵ではない生き物)は、持ち主の設定しだい
        if (target instanceof Mob mob && !(target instanceof Enemy)) {
            return owner != null && allowsPassive(owner, mob);
        }
        return false;
    }

    // 友好mob をねらってよいか: 設定が on で、そのグループを「攻撃しない」にしていなくて、
    // だれかのペット・飼いならした馬など(持ち主がいる)ではなく、この MOD の生き物(シザイの塊など)でもない
    private static boolean allowsPassive(Player owner, Mob target) {
        if (!get(owner, Option.ATTACK_PASSIVE)) {
            return false;
        }
        if (target instanceof OwnableEntity pet && pet.getOwnerUUID() != null) {
            return false;
        }
        if (target instanceof AbstractHorse horse && horse.isTamed()) {
            return false;
        }
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(target.getType());
        if (id == null || PikminCompanionsMod.MODID.equals(id.getNamespace())) {
            return false;
        }
        return !getExcluded(owner).contains(passiveGroupOf(id.toString()));
    }

    // その友好mob が入っているグループ(どこにも入らなければ PASSIVE_OTHER)
    private static String passiveGroupOf(String entityId) {
        for (Map.Entry<String, List<String>> e : PASSIVE_GROUPS.entrySet()) {
            if (e.getValue().contains(entityId)) {
                return e.getKey();
            }
        }
        return PASSIVE_OTHER;
    }

    // ピクミンの持ち主の設定で、ねらってよい相手か(ふつうの敵は Monster で見る)
    public static boolean isAttackTarget(PikminEntity pikmin, Entity target) {
        return isTargetFor(pikmin.getOwner(), target, false);
    }

    // 中立mob をねらってよいか: 設定が on で、「攻撃しない」にしていなくて、飼いならされた動物・プレイヤーが作ったアイアンゴーレムではない
    private static boolean allowsNeutral(Player owner, LivingEntity target) {
        if (!get(owner, Option.ATTACK_NEUTRAL)) {
            return false;
        }
        if (target instanceof TamableAnimal pet && pet.isTame()) {
            return false;
        }
        if (target instanceof IronGolem golem && golem.isPlayerCreated()) {
            return false;
        }
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(target.getType());
        String key = id != null && NEUTRAL_MOBS.contains(id.toString()) ? id.toString() : OTHER_NEUTRAL;
        return !getExcluded(owner).contains(key);
    }

    // ---- 生き返ったとき・世界に入ったとき ----

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        CompoundTag old = event.getOriginal().getPersistentData();
        if (old.contains(SAVE_KEY)) {
            event.getEntity().getPersistentData().put(SAVE_KEY, old.getCompound(SAVE_KEY).copy());
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player);
        }
    }

    // ---- 手紙 ----

    // 画面 → サーバー: on/off の設定を変えた
    public static class SetPacket {
        private final int option;
        private final boolean value;

        public SetPacket(Option option, boolean value) {
            this(option.ordinal(), value);
        }

        private SetPacket(int option, boolean value) {
            this.option = option;
            this.value = value;
        }

        public void encode(FriendlyByteBuf buf) {
            buf.writeVarInt(this.option);
            buf.writeBoolean(this.value);
        }

        public static SetPacket decode(FriendlyByteBuf buf) {
            return new SetPacket(buf.readVarInt(), buf.readBoolean());
        }

        public static void handle(SetPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                ServerPlayer player = ctx.get().getSender();
                if (player != null && msg.option >= 0 && msg.option < Option.values().length) {
                    set(player, Option.values()[msg.option], msg.value);
                }
            });
            ctx.get().setPacketHandled(true);
        }
    }

    // 画面 → サーバー: 中立mob を「攻撃しない」にした・やめた
    public static class SetExcludedPacket {
        private final String id;
        private final boolean excluded;

        public SetExcludedPacket(String id, boolean excluded) {
            this.id = id;
            this.excluded = excluded;
        }

        public void encode(FriendlyByteBuf buf) {
            buf.writeUtf(this.id);
            buf.writeBoolean(this.excluded);
        }

        public static SetExcludedPacket decode(FriendlyByteBuf buf) {
            return new SetExcludedPacket(buf.readUtf(), buf.readBoolean());
        }

        public static void handle(SetExcludedPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                ServerPlayer player = ctx.get().getSender();
                // 一覧にあるものだけ受けつける(へんな名前を、たくさん覚えないように)
                if (player != null && isExcludableId(msg.id)) {
                    setExcluded(player, msg.id, msg.excluded);
                }
            });
            ctx.get().setPacketHandled(true);
        }
    }

    // サーバー → 画面: いまの設定
    public static class SyncPacket {
        private final boolean[] values;
        private final Set<String> excluded;

        public SyncPacket(boolean[] values, Set<String> excluded) {
            this.values = values;
            this.excluded = excluded;
        }

        public void encode(FriendlyByteBuf buf) {
            buf.writeVarInt(this.values.length);
            for (boolean v : this.values) {
                buf.writeBoolean(v);
            }
            buf.writeVarInt(this.excluded.size());
            for (String s : this.excluded) {
                buf.writeUtf(s);
            }
        }

        public static SyncPacket decode(FriendlyByteBuf buf) {
            boolean[] values = new boolean[buf.readVarInt()];
            for (int i = 0; i < values.length; i++) {
                values[i] = buf.readBoolean();
            }
            Set<String> excluded = new HashSet<>();
            int n = buf.readVarInt();
            for (int i = 0; i < n; i++) {
                excluded.add(buf.readUtf());
            }
            return new SyncPacket(values, excluded);
        }

        public static void handle(SyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                for (int i = 0; i < msg.values.length && i < CLIENT_VALUES.length; i++) {
                    CLIENT_VALUES[i] = msg.values[i];
                }
                CLIENT_EXCLUDED.clear();
                CLIENT_EXCLUDED.addAll(msg.excluded);
            });
            ctx.get().setPacketHandled(true);
        }
    }
}
