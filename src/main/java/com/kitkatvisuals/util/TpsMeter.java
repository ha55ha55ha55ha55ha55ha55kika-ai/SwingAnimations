package com.kitkatvisuals.util;

/** Оценка TPS сервера по интервалам между пакетами времени мира (сервер шлёт их раз в 20 тиков). Чистая логика. */
public final class TpsMeter {
    private static long last;
    private static double tps = -1;

    private TpsMeter() {}

    public static void packet(long nowMs) {
        long dt = nowMs - last;
        if (last != 0 && dt > 200 && dt < 30_000) {
            double now = Math.min(20.0, 20_000.0 / dt);
            tps = tps < 0 ? now : tps + (now - tps) * 0.3;
        }
        if (last == 0 || dt > 200) last = nowMs;
    }

    public static void reset() {
        last = 0;
        tps = -1;
    }

    /** -1, пока данных нет. */
    public static double tps() { return tps; }
}
