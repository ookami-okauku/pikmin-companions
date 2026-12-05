package com.pikmin.companions;

import net.minecraft.world.phys.AABB;

// 体がいくつもの箱でできている大きな敵(クイーンチャッピー・ダマグモインフェルノ)。
// ピクミン・オッチンの当たり(EmpressBulblaxEntity.hitsIn・touches)は、本体の箱ではなく、この箱で見る
public interface MultiBoxBody {

    // ★体の箱をさがすとき、本体の箱から広げる距離(ブロック)。体の箱が本体の箱からいちばん離れている所より大きくする
    // (クイーンチャッピーは横 約10.5、ダマグモインフェルノは眠っている間の頭が上へ 約17.5)
    double SEARCH_MARGIN_XZ = 11.0D;
    double SEARCH_MARGIN_Y = 20.0D;

    // その範囲に、体の箱のどれかが触れているか
    boolean bodyIntersects(AABB area);
}
