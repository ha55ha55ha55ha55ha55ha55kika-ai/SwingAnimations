package com.kitkatvisuals.phone;

import java.util.Random;

/** 2048: чистая логика без Minecraft. Поле 4x4, индекс = row * 4 + col. */
public final class Game2048 {
    private final int[] cells = new int[16];
    private final Random random;
    private int score;

    public Game2048(Random random) {
        this.random = random;
        reset();
    }

    public void reset() {
        for (int i = 0; i < 16; i++) cells[i] = 0;
        score = 0;
        spawn();
        spawn();
    }

    /** Ход: (dx, dy) одно из (-1,0), (1,0), (0,-1), (0,1). true, если поле изменилось. */
    public boolean move(int dx, int dy) {
        boolean changed = false;
        for (int line = 0; line < 4; line++) {
            int[] idx = new int[4];
            for (int i = 0; i < 4; i++) {
                int pos = (dx > 0 || dy > 0) ? 3 - i : i;          // с той стороны, куда двигаем
                idx[i] = dx != 0 ? line * 4 + pos : pos * 4 + line;
            }
            int[] out = new int[4];
            int n = 0;
            boolean merged = false;
            for (int i = 0; i < 4; i++) {
                int v = cells[idx[i]];
                if (v == 0) continue;
                if (n > 0 && out[n - 1] == v && !merged) {
                    out[n - 1] = v * 2;
                    score += v * 2;
                    merged = true;
                } else {
                    out[n++] = v;
                    merged = false;
                }
            }
            for (int i = 0; i < 4; i++) {
                if (cells[idx[i]] != out[i]) changed = true;
                cells[idx[i]] = out[i];
            }
        }
        if (changed) spawn();
        return changed;
    }

    private void spawn() {
        int free = 0;
        for (int v : cells) if (v == 0) free++;
        if (free == 0) return;
        int n = random.nextInt(free);
        for (int i = 0; i < 16; i++) {
            if (cells[i] != 0) continue;
            if (n-- == 0) {
                cells[i] = random.nextInt(10) == 0 ? 4 : 2;
                return;
            }
        }
    }

    public boolean over() {
        for (int i = 0; i < 16; i++) {
            if (cells[i] == 0) return false;
            if (i % 4 < 3 && cells[i] == cells[i + 1]) return false;
            if (i < 12 && cells[i] == cells[i + 4]) return false;
        }
        return true;
    }

    public int cell(int i) { return cells[i]; }

    /** Только для проверок. */
    void set(int[] values) { System.arraycopy(values, 0, cells, 0, 16); }

    public int score() { return score; }
}
