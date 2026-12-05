package com.pikmin.companions;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

// ヘッドランプ(頭の装備。演奏の証をビーグル号に渡すと交換できる。ユーザーの指定)。
// 装備している間、まわりを明るく照らす(HeadlampLight が、頭の位置に見えない光源ブロックを置いて、動きに合わせて動かす)。
// こわれない(耐久なし)。見た目は textures/models/armor/headlamp_layer_1.png(頭にベルトとライト)
public class HeadlampItem extends ArmorItem {

    // ★防御力(ふつうの革の帽子と同じくらい)
    private static final int DEFENSE = 1;

    public static final ArmorMaterial MATERIAL = new ArmorMaterial() {
        @Override
        public int getDurabilityForType(Type type) {
            return 0;   // 0 = こわれない
        }

        @Override
        public int getDefenseForType(Type type) {
            return DEFENSE;
        }

        @Override
        public int getEnchantmentValue() {
            return 10;
        }

        @Override
        public SoundEvent getEquipSound() {
            return SoundEvents.ARMOR_EQUIP_IRON;
        }

        @Override
        public Ingredient getRepairIngredient() {
            return Ingredient.EMPTY;
        }

        @Override
        public String getName() {
            return PikminCompanionsMod.MODID + ":headlamp";   // 見た目の絵 textures/models/armor/headlamp_layer_1.png
        }

        @Override
        public float getToughness() {
            return 0.0F;
        }

        @Override
        public float getKnockbackResistance() {
            return 0.0F;
        }
    };

    public HeadlampItem(Properties properties) {
        super(MATERIAL, Type.HELMET, properties);
    }

    // プレイヤーがヘッドランプを頭に付けているか
    public static boolean isWearing(Player player) {
        ItemStack head = player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
        return head.getItem() instanceof HeadlampItem;
    }
}
