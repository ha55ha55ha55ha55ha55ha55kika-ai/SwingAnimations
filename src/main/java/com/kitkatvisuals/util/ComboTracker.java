package com.kitkatvisuals.util;

/** Счётчик комбо: чистая логика. Комбо сбрасывается после паузы дольше timeout или когда ударили самого игрока. */
public final class ComboTracker {
    private int count;
    private long lastHit;

    public void hit(long now, long timeout) {
        count = count > 0 && now - lastHit <= timeout ? count + 1 : 1;
        lastHit = now;
    }

    public void reset() { count = 0; }

    public int count(long now, long timeout) {
        if (count > 0 && now - lastHit > timeout) count = 0;
        return count;
    }

    public long lastHit() { return lastHit; }
}
