package com.pikmin.companions;

import java.util.EnumSet;
import javax.annotation.Nullable;

import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

// 違う色のオニヨンを2個以上並べると、色が合わさった合体オニヨンができるレシピ
public class OnionMergeRecipe extends CustomRecipe {

    public OnionMergeRecipe(ResourceLocation id, CraftingBookCategory category) {
        super(id, category);
    }

    @Override
    public boolean matches(CraftingContainer container, Level level) {
        return findMergedColors(container) != null;
    }

    @Override
    public ItemStack assemble(CraftingContainer container, RegistryAccess registryAccess) {
        EnumSet<PikminColor> merged = findMergedColors(container);
        if (merged == null) {
            return ItemStack.EMPTY;
        }
        return OnionBlockItem.withColors(PikminOnions.ONION_ITEM.get(),
                merged.toArray(new PikminColor[0]));
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= 2;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return PikminOnions.ONION_MERGE_SERIALIZER.get();
    }

    // 並んでいるものがすべてオニヨンで、色が重ならず、2個以上なら、合わさった色を返す。
    // 条件に合わなければ null
    @Nullable
    private static EnumSet<PikminColor> findMergedColors(CraftingContainer container) {
        EnumSet<PikminColor> merged = EnumSet.noneOf(PikminColor.class);
        int onionCount = 0;

        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            if (!stack.is(PikminOnions.ONION_ITEM.get())) {
                return null;   // オニヨン以外が混ざっている
            }
            for (PikminColor color : OnionBlockItem.readColors(stack)) {
                if (!merged.add(color)) {
                    return null;   // 同じ色が重なっている
                }
            }
            onionCount++;
        }
        return onionCount >= 2 ? merged : null;
    }
}