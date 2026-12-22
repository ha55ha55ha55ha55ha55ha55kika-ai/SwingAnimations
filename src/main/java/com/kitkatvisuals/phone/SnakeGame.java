package com.kitkatvisuals.phone;

import java.util.ArrayDeque;
import java.util.Random;

/** Змейка: чистая логика без Minecraft. Клетка кодируется как y * size + x. */
public final class SnakeGame {
    public final int size;
    private final Random random;
    private final ArrayDeque<Integer> body = new ArrayDeque<>();
    private int dx = 1;
    private int dy = 0;
    private int lastDx = 1;
    private int lastDy = 0;
    private int food = -1;
    private int score;
    private boolean over;

    public SnakeGame(int size, Random random) {
        this.size = size;
        this.random = random;
        reset();
    }

    public void reset() {
        body.clear();
        int y = size / 2;
        for (int x = 2; x >= 0; x--) body.addLast(y * size + x);
        dx = lastDx = 1;
        dy = lastDy = 0;
        score = 0;
        over = false;
        placeFood();
    }

    /** Разворот на 180 градусов относительно последнего сделанного шага запрещён. */
    public void turn(int ndx, int ndy) {
        if (ndx == -lastDx && ndy == -lastDy) return;
        dx = ndx;
        dy = ndy;
    }

    public void step() {
        if (over) return;
        int head = body.peekFirst();
        int x = head % size + dx;
        int y = head / size + dy;
        lastDx = dx;
        lastDy = dy;
        if (x < 0 || y < 0 || x >= size || y >= size) {
            over = true;
            return;
        }
        int next = y * size + x;
        boolean eat = next == food;
        int tail = body.peekLast();
        if (body.contains(next) && (eat || next != tail)) {   // в клетку уходящего хвоста заходить можно
            over = true;
            return;
        }
        if (!eat) body.removeLast();
        body.addFirst(next);
        if (eat) {
            score++;
            placeFood();
        }
    }

    private void placeFood() {
        int free = size * size - body.size();
        if (free <= 0) {
            food = -1;
            over = true;
            return;
        }
        int n = random.nextInt(free);
        for (int c = 0; c < size * size; c++) {
            if (body.contains(c)) continue;
            if (n-- == 0) {
                food = c;
                return;
            }
        }
    }

    public Iterable<Integer> body() { return body; }

    public int food() { return food; }

    public int score() { return score; }

    public boolean over() { return over; }
}
