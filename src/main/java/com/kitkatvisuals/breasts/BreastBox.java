package com.kitkatvisuals.breasts;

import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;

/**
 * Коробка 4x5x3 пикселя с UV из скина 64x64. Геометрия и порядок вершин повторяют ModelBox из Female Gender Mod
 * (LGPL-3.0, (c) WildfireRomeo). Грани: EAST, WEST, DOWN, UP, NORTH; квад с нулевыми UV не рисуется.
 */
public final class BreastBox {
    /** UV-прямоугольники {u1, v1, u2, v2} в пикселях скина. null / нули = грань не рисуется. */
    private static final int[][] L_SKIN = {{24, 21, 27, 26}, {16, 21, 20, 26}, {20, 17, 24, 21}, {20, 25, 24, 27}, {20, 21, 24, 26}};
    private static final int[][] R_SKIN = {{28, 21, 32, 26}, {21, 21, 24, 26}, {24, 17, 28, 21}, {24, 25, 28, 27}, {24, 21, 28, 26}};
    private static final int[][] L_WEAR = {{0, 0, 0, 0}, {17, 37, 20, 42}, {20, 34, 24, 37}, {20, 41, 24, 44}, {20, 37, 24, 42}};
    private static final int[][] R_WEAR = {{28, 37, 31, 42}, {0, 0, 0, 0}, {24, 34, 28, 37}, {24, 41, 28, 44}, {24, 37, 28, 42}};
    private static final float[][] NORMALS = {{1, 0, 0}, {-1, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}};

    private final float[][][] quadPos = new float[5][4][3]; // [грань][вершина][x,y,z] в пикселях
    private final float[][][] quadUv = new float[5][4][2];  // [грань][вершина][u,v] нормализованные
    private final boolean[] used = new boolean[5];

    public BreastBox(boolean left, boolean overlay) {
        float x = left ? -4f : 0f, y = 0f, z = 0f;
        float f = x + 4, f1 = y + 5, f2 = z + 3;
        float[][] v = {
                {f, y, z}, {f, f1, z}, {x, f1, z}, {x, y, f2},
                {f, y, f2}, {f, f1, f2}, {x, f1, f2}, {x, y, z}
        };
        int[][] faces = {{4, 0, 1, 5}, {7, 3, 6, 2}, {4, 3, 7, 0}, {1, 2, 6, 5}, {0, 7, 2, 1}};
        int[][] uvs = overlay ? (left ? L_WEAR : R_WEAR) : (left ? L_SKIN : R_SKIN);
        for (int i = 0; i < 5; i++) {
            int[] uv = uvs[i];
            used[i] = !(uv[0] == 0 && uv[1] == 0 && uv[2] == 0 && uv[3] == 0);
            for (int k = 0; k < 4; k++) quadPos[i][k] = v[faces[i][k]];
            float u1 = uv[0], v1 = uv[1], u2 = uv[2], v2 = uv[3];
            quadUv[i][0] = new float[]{u2 / 64f, v1 / 64f};
            quadUv[i][1] = new float[]{u1 / 64f, v1 / 64f};
            quadUv[i][2] = new float[]{u1 / 64f, v2 / 64f};
            quadUv[i][3] = new float[]{u2 / 64f, v2 / 64f};
        }
    }

    public void render(MatrixStack.Entry entry, VertexConsumer vc, int light, int overlay, int argb) {
        int a = argb >>> 24, r = (argb >> 16) & 255, g = (argb >> 8) & 255, b = argb & 255;
        for (int i = 0; i < 5; i++) {
            if (!used[i]) continue;
            float[] n = NORMALS[i];
            for (int k = 0; k < 4; k++) {
                float[] p = quadPos[i][k];
                float[] t = quadUv[i][k];
                vc.vertex(entry, p[0] / 16f, p[1] / 16f, p[2] / 16f)
                        .color(r, g, b, a)
                        .texture(t[0], t[1])
                        .overlay(overlay)
                        .light(light)
                        .normal(entry, n[0], n[1], n[2]);
            }
        }
    }
}
