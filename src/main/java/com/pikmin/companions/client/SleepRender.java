package com.pikmin.companions.client;

import org.joml.Matrix4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.pikmin.companions.PikminEntity;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;

import software.bernie.geckolib.core.animatable.model.CoreGeoBone;
import software.bernie.geckolib.core.animation.AnimationProcessor;

// 生活リズムの見た目(ユーザーの指定: 寝る・のびのアニメはこちらでプログラムで作る仮の動き):
// ・applySleepPose: 眠っているときは横向きに寝て、ゆっくり息をする(PikminRenderer・GlowPikminRenderer の applyRotations)
// ・renderZzz: 頭の上に「Z」が3つ、ふわふわ上がって消える
// ・applyStretch: 朝、起きたときに、両手を上げてのびをする(PikminModel.setCustomAnimations)
public final class SleepRender {

    // ★寝るとき: 地面から浮かせる高さ(ブロック)・息をする速さ(tick で1回)・ふくらみ
    private static final double SLEEP_LIFT = 0.12D;
    private static final float BREATH_TICKS = 50.0F;
    private static final float BREATH_SCALE = 0.04F;
    // ★Zzz: 1つの Z が上がりきるまで(tick)・上がる高さ(ブロック)・文字の大きさ・色
    private static final float ZZZ_TICKS = 45.0F;
    private static final float ZZZ_RISE = 0.7F;
    private static final float ZZZ_SCALE_MIN = 0.012F;
    private static final float ZZZ_SCALE_ADD = 0.01F;
    private static final int ZZZ_COLOR = 0xDDEEFF;
    // ★Zzz を出す頭の位置(背の高さに対する割合。寝ると頭は横のこの距離)
    private static final float ZZZ_HEAD_RATIO = 0.8F;
    // ★のび: 腕を上げる角度(度)・体を伸ばす量
    private static final float STRETCH_ARM_DEGREES = 170.0F;

    private SleepRender() {
    }

    // ★日なたぼっこで、両手を少し外へ広げる角度(度)。体はそらさない(ユーザーの指定: Tの字・そった姿が変だった)
    // (GeckoLib はモデルの左右(x)を反対にして描くので、左腕は +Z・右腕は -Z で外がわへ開く。前は逆で、腕が体と頭の中に埋まっていた)
    private static final float SUNBATHE_ARM_SPREAD = 20.0F;
    // ★座る: 体を下げる高さ(ブロック。足の長さ2px)・足を前へ出す角度(度。プラスが前。-90 だと足がうしろの地面へ埋まった)
    private static final double SIT_DROP = 2.0D / 16.0D;
    private static final float SIT_LEG_DEGREES = 90.0F;
    // ★手を振る: 腕を上げる角度(度)・左右にふる角度(度)・ふる速さ
    private static final float WAVE_ARM_DEGREES = 150.0F;
    private static final float WAVE_SWING_DEGREES = 25.0F;
    private static final float WAVE_SPEED = 0.6F;
    // ★うたげの踊り: 両腕を上げる角度(度)・左右にふる角度(度)・ふる速さ
    private static final float PARTY_ARM_DEGREES = 160.0F;
    private static final float PARTY_SWING_DEGREES = 30.0F;
    private static final float PARTY_SPEED = 0.35F;
    private static final String[] LEG_BONES = {"left_leg", "right_leg", "leg"};

    // 寝る・昼寝(横向き)の姿勢(どれでもなければ何もしない)
    public static void applyRelaxPose(PikminEntity pikmin, PoseStack poseStack, float ageInTicks) {
        byte pose = pikmin.getRelaxPose();
        if (pikmin.isPikminSleeping() || pose == PikminEntity.RELAX_NAP) {
            applySleepPose(pikmin, poseStack, ageInTicks);
        } else if (pose == PikminEntity.RELAX_SIT) {
            poseStack.translate(0.0D, -SIT_DROP, 0.0D);   // おしりを地面につける
        }
    }

    // 日なたぼっこの腕(true なら、ほかの腕の動きはしない)
    public static boolean applyRelaxArms(AnimationProcessor<?> processor, PikminEntity pikmin) {
        if (pikmin.getRelaxPose() == PikminEntity.RELAX_WAVE) {
            // 手を振る: 右手を上げて、左右にふる
            float t = pikmin.tickCount + Minecraft.getInstance().getFrameTime();
            CoreGeoBone right = processor.getBone("right_arm");
            if (right != null) {
                right.setRotX((float) Math.toRadians(WAVE_ARM_DEGREES));
                right.setRotZ((float) Math.toRadians(WAVE_SWING_DEGREES) * Mth.sin(t * WAVE_SPEED));
            }
            return true;
        }
        if (pikmin.getRelaxPose() == PikminEntity.RELAX_PARTY) {
            // うたげ: 両手を上げて、左右にゆらす(左右の腕でずらす)
            float t = pikmin.tickCount + Minecraft.getInstance().getFrameTime() + pikmin.getId() * 3.0F;
            float swing = (float) Math.toRadians(PARTY_SWING_DEGREES) * Mth.sin(t * PARTY_SPEED);
            float up = (float) Math.toRadians(PARTY_ARM_DEGREES);
            CoreGeoBone left = processor.getBone("left_arm");
            CoreGeoBone right = processor.getBone("right_arm");
            if (left != null) {
                left.setRotX(up);
                left.setRotZ(swing);
            }
            if (right != null) {
                right.setRotX(up);
                right.setRotZ(swing);
            }
            return true;
        }
        if (pikmin.getRelaxPose() == PikminEntity.RELAX_SIT) {
            // 座る: 足を前へ投げ出す(ヒカリは足が1本 "leg")
            setLegs(processor, (float) Math.toRadians(SIT_LEG_DEGREES));
            return false;
        }
        if (pikmin.isLyingDown()) {
            // 寝ている・昼寝: 足を止める(羽ピクミンの待機のアニメは足をぶらぶらさせるので、寝ながらバタバタして見えた)
            setLegs(processor, 0.0F);
            return false;
        }
        if (pikmin.getRelaxPose() != PikminEntity.RELAX_SUNBATHE) {
            return false;
        }
        CoreGeoBone left = processor.getBone("left_arm");
        CoreGeoBone right = processor.getBone("right_arm");
        float spread = (float) Math.toRadians(SUNBATHE_ARM_SPREAD);
        if (left != null) {
            left.setRotX(0.0F);
            left.setRotZ(spread);
        }
        if (right != null) {
            right.setRotX(0.0F);
            right.setRotZ(-spread);
        }
        return true;
    }

    private static void setLegs(AnimationProcessor<?> processor, float rotX) {
        for (String name : LEG_BONES) {
            CoreGeoBone b = processor.getBone(name);
            if (b != null) {
                b.setRotX(rotX);
                b.setRotY(0.0F);
                b.setRotZ(0.0F);
            }
        }
    }

    public static void applySleepPose(PikminEntity pikmin, PoseStack poseStack, float ageInTicks) {
        poseStack.translate(0.0D, SLEEP_LIFT, 0.0D);
        poseStack.mulPose(Axis.ZP.rotationDegrees(90.0F));   // 横向きに寝る
        float breath = 1.0F + BREATH_SCALE * Mth.sin(ageInTicks * Mth.TWO_PI / BREATH_TICKS);
        poseStack.scale(1.0F, 1.0F, breath);
    }

    // ★びっくりの「!」: 頭の上の高さ(ブロック)・文字の大きさ・色
    private static final float STARTLE_ABOVE = 0.35F;
    private static final float STARTLE_SCALE = 0.03F;
    private static final int STARTLE_COLOR = 0xFFDD33;

    // 雷でびっくりしているとき、頭の上に「!」(ぴょこぴょこ動く)
    public static void renderStartle(PikminEntity pikmin, float partialTick, PoseStack poseStack, MultiBufferSource buffer, int light) {
        if (!pikmin.isStartled() || pikmin.isInvisible()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        float t = pikmin.tickCount + partialTick;
        float bob = Math.abs(Mth.sin(t * 0.5F)) * 0.12F;
        poseStack.pushPose();
        poseStack.translate(0.0D, pikmin.getBbHeight() + STARTLE_ABOVE + bob, 0.0D);
        poseStack.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
        poseStack.scale(-STARTLE_SCALE, -STARTLE_SCALE, STARTLE_SCALE);
        String s = "!";
        font.drawInBatch(s, -font.width(s) / 2.0F, 0.0F, 0xFF000000 | STARTLE_COLOR, false, poseStack.last().pose(), buffer,
                Font.DisplayMode.SEE_THROUGH, 0, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT);
        poseStack.popPose();
    }

    public static void renderZzz(PikminEntity pikmin, float partialTick, PoseStack poseStack, MultiBufferSource buffer, int light) {
        if (!pikmin.isLyingDown() || pikmin.isInvisible()) {
            return;   // 寝ている・昼寝のときだけ
        }
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        float t = pikmin.tickCount + partialTick + pikmin.getId() * 7.0F;
        // 横向きに寝た頭の位置(applySleepPose と同じ向き: 体の向きで回して、Z で90度倒すと、頭は -x がわの低い所)
        float bodyYaw = Mth.rotLerp(partialTick, pikmin.yBodyRotO, pikmin.yBodyRot);
        org.joml.Vector3f head = new org.joml.Vector3f(-pikmin.getBbHeight() * ZZZ_HEAD_RATIO, (float) SLEEP_LIFT + 0.25F, 0.0F);
        head.rotateY((float) Math.toRadians(180.0F - bodyYaw));
        for (int i = 0; i < 3; i++) {
            float phase = ((t / ZZZ_TICKS) + i / 3.0F) % 1.0F;
            float alpha = 1.0F - phase;
            int a = Math.max(8, (int) (alpha * 255.0F));
            float scale = ZZZ_SCALE_MIN + ZZZ_SCALE_ADD * phase;
            poseStack.pushPose();
            poseStack.translate(head.x() + phase * 0.2D, head.y() + phase * ZZZ_RISE, head.z());
            poseStack.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
            poseStack.scale(-scale, -scale, scale);
            Matrix4f pose = poseStack.last().pose();
            String z = "Z";
            font.drawInBatch(z, -font.width(z) / 2.0F, 0.0F, (a << 24) | ZZZ_COLOR, false, pose, buffer,
                    Font.DisplayMode.NORMAL, 0, light);
            poseStack.popPose();
        }
    }

    // のびをしていたら、両手を上げる(true なら、ほかの腕の動きはしない)
    public static boolean applyStretch(AnimationProcessor<?> processor, PikminEntity pikmin, float partialTick) {
        if (!pikmin.isStretching()) {
            return false;
        }
        float rad = (float) Math.toRadians(STRETCH_ARM_DEGREES);
        CoreGeoBone left = processor.getBone("left_arm");
        CoreGeoBone right = processor.getBone("right_arm");
        if (left != null) {
            left.setRotX(rad);
            left.setRotZ((float) Math.toRadians(-15.0D));
        }
        if (right != null) {
            right.setRotX(rad);
            right.setRotZ((float) Math.toRadians(15.0D));
        }
        return true;
    }
}
