package com.uobkh.notification.delivery;

import java.time.Duration;

/** Exponential backoff: initial, 2x, 4x, … capped at max. {@code attempt} is 1-based. */
final class Backoff {
    private Backoff() { }

    static Duration after(int attempt, Duration initial, Duration max) {
        int exponent = Math.min(Math.max(attempt - 1, 0), 30);
        Duration delay = initial.multipliedBy(1L << exponent);
        return delay.compareTo(max) > 0 ? max : delay;
    }
}
