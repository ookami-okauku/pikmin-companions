package com.pikmin.companions;

// 洞窟のギミックのうち、ピクミンが攻撃して壊すもの(壊す壁・電気の壁・火を吹く穴・毒を吹き出す穴)。
// ピクミンは、投げて当てる・トツゲキ笛の突進で触れると攻撃する。解散中も、どの色でも自分からねらう(ユーザーの指定)
public interface PikminObstacle {

    boolean isAlive();

    // このピクミンが、近づいても平気か(電気の壁は黄・火の穴は赤・毒の穴は白だけ。いまは説明用)
    boolean isSafeFor(PikminEntity pikmin);
}
