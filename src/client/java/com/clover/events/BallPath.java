package com.clover.events;

import java.util.ArrayList;
import java.util.List;

/**
 * Where a bouncing ball is heading, worked out from where it has been since its last bounce.
 *
 * Its fall is fitted rather than assumed, as the server moves the ball by rules of its own. Early
 * in a flight there is too little to fit, so the pull learned from earlier flights fills in.
 */
final class BallPath {
    /** Position at a client tick. */
    private record Point(long tick, double x, double y, double z) { }
    /** Where the ball will be, and in how many ticks. */
    record Landing(double x, double z, double ticks) { }

    private static final int NEEDED = 3, FEW = 5;
    /** In ticks: how far back sideways speed is read, and how long a flight says something of its pull or its slowing. */
    private static final int SIDEWAYS = 12, LEARNED = 14, SLOWS = 12, STILL = 10;
    /** How many blocks a tick, each tick, counts for a real movement up or down. */
    private static final double MOVING = .02;
    /** How firmly a short flight is held to the learned pull. */
    private static final double HOLD = 2;
    /** Blocks per tick per tick, a guess until a ball has been watched. */
    private static double pull = -.05;

    private final List<Point> flight = new ArrayList<>();
    private boolean falling;

    void add(long tick, double x, double y, double z) {
        Point now = new Point(tick, x, y, z);
        if (!flight.isEmpty()) {
            Point last = flight.getLast();
            // The server speaks every few ticks at most, and silence is not standing still.
            if (x == last.x && y == last.y && z == last.z) {
                if (tick - last.tick > STILL) flight.clear();
                return;
            }
            if (tick <= last.tick) flight.removeLast();
            else {
                double rise = (y - last.y) / (tick - last.tick);
                // It bounced, and nothing from before says where it goes now. Not even the last
                // point, as the bounce came somewhere after it.
                if (falling && rise > MOVING) flight.clear();
                if (Math.abs(rise) > MOVING) falling = rise < 0;
            }
        }
        flight.add(now);
        if (flight.size() > 200) flight.removeFirst();
    }

    /** Where the ball comes down to this height, or null while there is nothing to go on yet. */
    Landing landing(double height) {
        int n = flight.size();
        if (n < NEEDED) return null;
        double[] fall = fall();
        double y = fall[0], speed = fall[1], down = fall[2];
        double inside = speed * speed - 2 * down * (y - height);
        // It never gets that high, or is already there.
        if (inside < 0) return null;
        double ticks = Math.max(0, (-speed - Math.sqrt(inside)) / down);
        Point last = flight.getLast();
        double keeps = keeps(), reach = keeps == 1 ? ticks : (1 - Math.pow(keeps, ticks)) * keeps / (1 - keeps);
        int from = n - 2;
        while (from > 0 && last.tick - flight.get(from - 1).tick <= SIDEWAYS) from--;
        // The slope is that of the middle of the points, so what was lost since comes off.
        if (keeps < 1) reach *= Math.pow(keeps, (last.tick - flight.get(from).tick) / 2.0);
        return new Landing(last.x + slope(from, n, true) * reach, last.z + slope(from, n, false) * reach, ticks);
    }

    /** Height, speed and pull at the last point: a least squares parabola, leaning on the learned pull. */
    private double[] fall() {
        long end = flight.getLast().tick;
        double[][] m = new double[3][4];
        for (Point p : flight) {
            double t = p.tick - end;
            double[] by = {1, t, t * t / 2};
            for (int r = 0; r < 3; r++) {
                for (int c = 0; c < 3; c++) m[r][c] += by[r] * by[c];
                m[r][3] += by[r] * p.y;
            }
        }
        m[2][2] += HOLD;
        m[2][3] += HOLD * pull;
        for (int i = 0; i < 3; i++)
            for (int r = i + 1; r < 3; r++) {
                double f = m[r][i] / m[i][i];
                for (int c = i; c < 4; c++) m[r][c] -= f * m[i][c];
            }
        double down = m[2][3] / m[2][2];
        if (flight.size() >= FEW && end - flight.getFirst().tick >= LEARNED && down < -.01 && down > -.2) pull += (down - pull) * .1;
        down = Math.min(down, -.01);
        double speed = (m[1][3] - m[1][2] * down) / m[1][1];
        return new double[]{(m[0][3] - m[0][2] * down - m[0][1] * speed) / m[0][0], speed, down};
    }

    /** The share of its sideways speed the ball keeps each tick, 1 unless it is plainly slowing. */
    private double keeps() {
        int n = flight.size();
        if (n < FEW || flight.getLast().tick - flight.getFirst().tick < SLOWS) return 1;
        int half = (n + 1) / 2;
        double before = Math.hypot(slope(0, half, true), slope(0, half, false));
        double after = Math.hypot(slope(n - half, n, true), slope(n - half, n, false));
        if (before < .02) return 1;
        double apart = (flight.getLast().tick + flight.get(n - half).tick - flight.get(half - 1).tick - flight.getFirst().tick) / 2.0;
        double keeps = Math.pow(after / before, 1 / apart);
        return keeps > .985 ? 1 : Math.max(.85, keeps);
    }

    /** Blocks a tick along x or z between two points of the flight. */
    private double slope(int from, int to, boolean x) {
        double t = 0, v = 0;
        for (int i = from; i < to; i++) { Point p = flight.get(i); t += p.tick; v += x ? p.x : p.z; }
        t /= to - from;
        v /= to - from;
        double top = 0, under = 0;
        for (int i = from; i < to; i++) {
            Point p = flight.get(i);
            top += (p.tick - t) * ((x ? p.x : p.z) - v);
            under += (p.tick - t) * (p.tick - t);
        }
        return under == 0 ? 0 : top / under;
    }
}
