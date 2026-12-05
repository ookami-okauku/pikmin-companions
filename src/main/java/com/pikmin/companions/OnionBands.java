package com.pikmin.companions;

import java.util.List;
import javax.annotation.Nullable;

// オニヨンの8本の帯(band_0〜band_7)を、混ざっている色の数に応じて、色に割り当てる
public class OnionBands {

    public static final int BAND_COUNT = 8;

    // RANGES[色の数][何番目の色] = {最初の帯, 最後の帯}
    private static final int[][][] RANGES = {
            {},
            {{0, 7}},
            {{0, 3}, {4, 7}},
            {{0, 2}, {3, 5}, {6, 7}},
            {{0, 1}, {2, 3}, {4, 5}, {6, 7}},
            {{0, 1}, {2, 2}, {3, 4}, {5, 5}, {6, 7}},
            {{0, 1}, {2, 2}, {3, 3}, {4, 5}, {6, 6}, {7, 7}},
            {{0, 1}, {2, 2}, {3, 3}, {4, 4}, {5, 5}, {6, 6}, {7, 7}},
            {{0, 0}, {1, 1}, {2, 2}, {3, 3}, {4, 4}, {5, 5}, {6, 6}, {7, 7}}
    };

    // sortedColors: オニヨンの並び順(onionOrder)で並べた、混ざっている色。
    // band: 帯の番号(0〜7)。割り当てがなければ null
    @Nullable
    public static PikminColor colorOfBand(List<PikminColor> sortedColors, int band) {
        int n = Math.min(sortedColors.size(), BAND_COUNT);
        if (n <= 0 || band < 0 || band >= BAND_COUNT) {
            return null;
        }
        int[][] ranges = RANGES[n];
        for (int i = 0; i < n; i++) {
            if (band >= ranges[i][0] && band <= ranges[i][1]) {
                return sortedColors.get(i);
            }
        }
        return null;
    }
}