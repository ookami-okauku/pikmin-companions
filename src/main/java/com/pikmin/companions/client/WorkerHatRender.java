package com.pikmin.companions.client;

import java.util.EnumMap;
import java.util.Map;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pikmin.companions.PikminColor;
import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.PikminEntity;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

import software.bernie.geckolib.cache.GeckoLibCache;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.cache.object.GeoCube;
import software.bernie.geckolib.cache.object.GeoQuad;
import software.bernie.geckolib.cache.object.GeoVertex;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.util.RenderUtils;

// 係のピクミンの帽子(ユーザーの指定: 畑=麦わら帽子・牧場=カウボーイハット・木こり=赤いニット帽。仮のモデルはこちらで作った
// geo/straw_hat・cowboy_hat・knit_cap と textures/entity/同じ名前.png。Blockbench で直してよい。アニメはなし)。
// 帽子は、葉っぱの茎(leaf_stem)の付け根 = 頭のてっぺんに置く。茎は揺れるので、茎の親の骨の動きについていく。
// 位置は、モデルを描くのと同じ計算で出す: 呼ぶ側(PikminRenderer・GlowPikminRenderer)が体の向き(applyRotations)を
// かけてから render を呼び、ここで一番上の骨から茎の親の骨までの動き(RenderUtils.prepMatrixForBone)をかける。
// (前は GeckoLib の「matrix を記録する」しくみを使ったが、帽子が頭の後ろにずれて、角度によって見えなくなった)
// 葉っぱ・つぼみ・花は帽子の上から出る。色ごとに頭の大きさ・てっぺんの高さがちがうので、HAT_FIT で大きさと高さを合わせる
public final class WorkerHatRender {

    private static final String STEM_BONE = "leaf_stem";

    private static final ResourceLocation FARM_MODEL = geo("straw_hat");
    private static final ResourceLocation PASTURE_MODEL = geo("cowboy_hat");
    private static final ResourceLocation LUMBER_MODEL = geo("knit_cap");
    private static final ResourceLocation FARM_TEXTURE = texture("straw_hat");
    private static final ResourceLocation PASTURE_TEXTURE = texture("cowboy_hat");
    private static final ResourceLocation LUMBER_TEXTURE = texture("knit_cap");

    // ★色ごとの帽子の大きさ(赤 = 1.0。頭の幅に合わせる)と、茎の付け根から下げる高さ(px。頭のてっぺんが茎の付け根より低い色)
    private static final Map<PikminColor, float[]> HAT_FIT = new EnumMap<>(PikminColor.class);

    static {
        HAT_FIT.put(PikminColor.RED, new float[]{1.0F, 0.0F});
        HAT_FIT.put(PikminColor.YELLOW, new float[]{1.0F, 0.0F});
        HAT_FIT.put(PikminColor.BLUE, new float[]{1.0F, 0.0F});
        HAT_FIT.put(PikminColor.PURPLE, new float[]{1.2F, 0.4F});
        HAT_FIT.put(PikminColor.ICE, new float[]{0.85F, 0.45F});
        HAT_FIT.put(PikminColor.WHITE, new float[]{0.8F, 0.4F});
        HAT_FIT.put(PikminColor.WING, new float[]{0.7F, 0.45F});
        HAT_FIT.put(PikminColor.GLOW, new float[]{0.7F, 0.45F});
        HAT_FIT.put(PikminColor.ROCK, new float[]{0.9F, 0.4F});
    }

    // ★帽子のいちばん高い所(px。帽子の大きさを掛ける前。運んでいるアイテムをこの上にのせる)
    private static final float STRAW_TOP_PX = 3.5F;
    private static final float COWBOY_TOP_PX = 4.0F;
    private static final float KNIT_TOP_PX = 3.2F;

    // かぶっている帽子のいちばん高い所(px)
    public static float hatTopPx(PikminEntity pikmin) {
        return switch (pikmin.getWorkKind()) {
            case PikminEntity.WORK_PASTURE -> COWBOY_TOP_PX;
            case PikminEntity.WORK_LUMBER -> KNIT_TOP_PX;
            default -> STRAW_TOP_PX;
        };
    }

    private WorkerHatRender() {
    }

    // 色ごとの帽子の大きさ・下げる高さ(px) {大きさ, 下げる高さ}
    public static float[] fitOf(PikminColor color) {
        return HAT_FIT.getOrDefault(color, new float[]{1.0F, 0.0F});
    }

    private static ResourceLocation geo(String name) {
        return new ResourceLocation(PikminCompanionsMod.MODID, "geo/" + name + ".geo.json");
    }

    private static ResourceLocation texture(String name) {
        return new ResourceLocation(PikminCompanionsMod.MODID, "textures/entity/" + name + ".png");
    }

    // 係の帽子を描くか(呼ぶ側が、体の向きをかける前に見る)
    public static boolean hasHat(PikminEntity pikmin) {
        byte kind = pikmin.getWorkKind();
        return !pikmin.isInvisible() && (kind == PikminEntity.WORK_FARM || kind == PikminEntity.WORK_PASTURE
                || kind == PikminEntity.WORK_LUMBER);
    }

    // モデルを描いたあと: 係なら帽子を描く(poseStack には、呼ぶ側で体の向きをかけてある)
    public static <T extends PikminEntity> void render(T pikmin, GeoModel<T> model, PoseStack poseStack,
                                                       MultiBufferSource buffer, int packedLight) {
        ResourceLocation modelId;
        ResourceLocation textureId;
        switch (pikmin.getWorkKind()) {
            case PikminEntity.WORK_FARM -> {
                modelId = FARM_MODEL;
                textureId = FARM_TEXTURE;
            }
            case PikminEntity.WORK_PASTURE -> {
                modelId = PASTURE_MODEL;
                textureId = PASTURE_TEXTURE;
            }
            case PikminEntity.WORK_LUMBER -> {
                modelId = LUMBER_MODEL;
                textureId = LUMBER_TEXTURE;
            }
            default -> {
                return;
            }
        }
        if (pikmin.isInvisible()) {
            return;
        }
        BakedGeoModel hat = GeckoLibCache.getBakedModels().get(modelId);
        GeoBone stem = model.getBone(STEM_BONE).orElse(null);
        GeoBone anchor = stem == null ? null : stem.getParent();
        if (hat == null || anchor == null) {
            return;
        }
        float[] fit = HAT_FIT.getOrDefault(pikmin.getPikminColor(), new float[]{1.0F, 0.0F});
        poseStack.pushPose();
        // 一番上の骨から茎の親の骨まで、いまのアニメの動きをかける(GeckoLib がモデルを描くときと同じ)
        java.util.ArrayDeque<GeoBone> chain = new java.util.ArrayDeque<>();
        for (GeoBone b = anchor; b != null; b = b.getParent()) {
            chain.push(b);
        }
        for (GeoBone b : chain) {
            RenderUtils.prepMatrixForBone(poseStack, b);
        }
        // 茎の付け根(頭のてっぺん)へ。prepMatrixForBone のあとはモデルの座標(1マス = 1/16ブロック)
        poseStack.translate(stem.getPivotX() / 16.0F, (stem.getPivotY() - fit[1]) / 16.0F, stem.getPivotZ() / 16.0F);
        poseStack.scale(fit[0], fit[0], fit[0]);
        VertexConsumer consumer = buffer.getBuffer(RenderType.entityCutoutNoCull(textureId));
        for (GeoBone bone : hat.topLevelBones()) {
            renderBone(bone, poseStack, consumer, packedLight);
        }
        poseStack.popPose();
    }

    private static void renderBone(GeoBone bone, PoseStack poseStack, VertexConsumer consumer, int light) {
        poseStack.pushPose();
        RenderUtils.prepMatrixForBone(poseStack, bone);
        for (GeoCube cube : bone.getCubes()) {
            poseStack.pushPose();
            RenderUtils.translateToPivotPoint(poseStack, cube);
            RenderUtils.rotateMatrixAroundCube(poseStack, cube);
            RenderUtils.translateAwayFromPivotPoint(poseStack, cube);
            Matrix4f pose = poseStack.last().pose();
            Matrix3f normalMatrix = poseStack.last().normal();
            for (GeoQuad quad : cube.quads()) {
                if (quad == null) {
                    continue;
                }
                Vector3f normal = normalMatrix.transform(new Vector3f(quad.normal()));
                for (GeoVertex vertex : quad.vertices()) {
                    Vector3f p = vertex.position();
                    Vector4f pos = pose.transform(new Vector4f(p.x(), p.y(), p.z(), 1.0F));
                    consumer.vertex(pos.x(), pos.y(), pos.z(), 1.0F, 1.0F, 1.0F, 1.0F, vertex.texU(), vertex.texV(),
                            OverlayTexture.NO_OVERLAY, light, normal.x(), normal.y(), normal.z());
                }
            }
            poseStack.popPose();
        }
        for (GeoBone child : bone.getChildBones()) {
            renderBone(child, poseStack, consumer, light);
        }
        poseStack.popPose();
    }
}
