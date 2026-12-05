package com.pikmin.companions.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.pikmin.companions.GlowPelletEntity;
import com.pikmin.companions.PikminColor;
import com.pikmin.companions.PikminOnions;

import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

// ヒカリペレットのアイテムを、回しながら、浮かせて表示する
public class GlowPelletRenderer extends EntityRenderer<GlowPelletEntity> {
    private final ItemRenderer itemRenderer;

    public GlowPelletRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.itemRenderer = context.getItemRenderer();
        this.shadowRadius = 0.15F;
        this.shadowStrength = 0.5F;
    }

    @Override
    public void render(GlowPelletEntity entity, float yaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffer, int light) {
        ItemStack stack = new ItemStack(PikminOnions.PELLETS.get(PikminColor.GLOW).get());
        float age = entity.tickCount + partialTick;

        poseStack.pushPose();
        poseStack.translate(0.0D, 0.3D + Math.sin(age * 0.1F) * 0.05D, 0.0D);
        poseStack.mulPose(Axis.YP.rotationDegrees(age * 3.0F));
        poseStack.scale(1.3F, 1.3F, 1.3F);
        this.itemRenderer.renderStatic(stack, ItemDisplayContext.GROUND, LightTexture.FULL_BRIGHT,
                OverlayTexture.NO_OVERLAY, poseStack, buffer, entity.level(), entity.getId());
        poseStack.popPose();

        super.render(entity, yaw, partialTick, poseStack, buffer, light);
    }

    @Override
    public ResourceLocation getTextureLocation(GlowPelletEntity entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}