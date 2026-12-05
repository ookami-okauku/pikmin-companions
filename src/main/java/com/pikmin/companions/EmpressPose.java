package com.pikmin.companions;

// クイーンチャッピーの、アニメでの体の曲がり具合(当たり判定の箱を、アニメに合わせて動かすため)。
// サーバーではアニメのファイルを読めないので、当たり判定に効く骨の「横の向き(yaw)」だけを、
// animations/empress_bulblax.animation.json から写してある(アニメを直したら、ここも直す)。
// 上下の傾き(pitch)や、回転攻撃の転がり(体の長い軸まわり)は、当たり判定にはほとんど効かないので、使わない
public final class EmpressPose {

    private EmpressPose() {
    }

    // 骨
    public static final int FRONT = 0;    // front_abdomen(おなかの前・胴体・頭がついている)
    public static final int NECK = 1;     // abdomen_1(胴体・頭がついている)
    public static final int BACK = 2;     // back_abdomen(おなかの後ろ・おしりがついている)
    public static final int TAIL = 3;     // abdomen_5(おしり)

    // 骨の回る中心(体の真ん中から前への距離。ブロック = モデルの z ÷ 16 の符号を変えたもの × 大きさの倍率)
    public static final double[] PIVOT = {
            -0.03125D * EmpressBulblaxEntity.SCALE,
            2.125D * EmpressBulblaxEntity.SCALE,
            -2.09375D * EmpressBulblaxEntity.SCALE,
            -4.3125D * EmpressBulblaxEntity.SCALE};

    // キーフレーム: {時間(秒), 角度(度)} の並び。1つだけなら、ずっとその角度
    private static final double[][] SLEEP_FRONT = {{0, -57.5}};
    private static final double[][] SLEEP_NECK = {{0, -45}};
    private static final double[][] SLEEP_BACK = {{0, 57.5}};
    private static final double[][] SLEEP_TAIL = {{0, 45}};

    private static final double[][] WAKE_FRONT = {{0, -57.5}, {0.9583, -57.5}, {1.75, 0}};
    private static final double[][] WAKE_NECK = {{0, -45}, {0.5, -45}, {0.5833, -20.6222}, {0.6667, -59.2929},
            {0.75, -20.6222}, {0.8333, -59.2929}, {1.375, -59.2929}, {1.75, 0}};
    private static final double[][] WAKE_BACK = {{0, 57.5}, {0.9583, 57.5}, {1.75, 0}};
    private static final double[][] WAKE_TAIL = {{0, 45}, {0.9583, 45}, {1.75, 0}};

    private static final double[][] DAMAGE_FRONT = {{0, -15}, {0.25, -10}, {0.5, -20}, {0.75, -20}, {1.0, -15}};
    private static final double[][] DAMAGE_BACK = {{0, 15}, {0.25, 10}, {0.5, 20}, {0.75, 20}, {1.0, 15}};

    private static final double[][] SHAKE_FRONT = {{0, 0}, {0.25, 45}, {0.5, 0}, {0.75, -45}, {1.0, 0}, {1.25, 45}, {1.5, 0}};
    private static final double[][] SHAKE_BACK = {{0, 0}, {0.25, -45}, {0.5, 0}, {0.75, 45}, {1.0, 0}, {1.25, -45}, {1.5, 0}};

    // その状態の、その時間(tick)での、骨の横の向き(度)
    public static double yaw(EmpressBulblaxEntity.State state, int ticks, int bone) {
        double t = ticks / 20.0D;
        double[][] keys = switch (state) {
            case SLEEP -> pick(bone, SLEEP_FRONT, SLEEP_NECK, SLEEP_BACK, SLEEP_TAIL);
            case WAKE_UP -> pick(bone, WAKE_FRONT, WAKE_NECK, WAKE_BACK, WAKE_TAIL);
            case HURT -> pick(bone, DAMAGE_FRONT, null, DAMAGE_BACK, null);
            case SHAKE_OFF -> pick(bone, SHAKE_FRONT, null, SHAKE_BACK, null);
            default -> null;
        };
        return keys == null ? 0.0D : sample(keys, t);
    }

    private static double[][] pick(int bone, double[][] front, double[][] neck, double[][] back, double[][] tail) {
        return switch (bone) {
            case FRONT -> front;
            case NECK -> neck;
            case BACK -> back;
            default -> tail;
        };
    }

    // キーフレームの間は、まっすぐつなぐ。最後のキーフレームより後は、最後の角度のまま(PlayAndHold と同じ)
    private static double sample(double[][] keys, double t) {
        if (t <= keys[0][0] || keys.length == 1) {
            return keys[0][1];
        }
        for (int i = 1; i < keys.length; i++) {
            if (t <= keys[i][0]) {
                double t0 = keys[i - 1][0];
                double t1 = keys[i][0];
                double r = (t - t0) / (t1 - t0);
                return keys[i - 1][1] + (keys[i][1] - keys[i - 1][1]) * r;
            }
        }
        return keys[keys.length - 1][1];
    }
}
