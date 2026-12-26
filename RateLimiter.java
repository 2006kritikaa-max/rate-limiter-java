package ratelimiter;

import java.util.HashMap;
import java.util.Map;

public class RateLimiter {
    private record Key(String clientId, String endpoint) {}

    private final String strategy;
    private final Object lock = new Object();

    // Generic per-key state store. You may choose any internal representation
    // that preserves the required behavior and return contract.
    private final Map<Key, Object> state = new HashMap<>();

    private long totalAllowed;
    private long totalRejected;

    public RateLimiter(String strategy) {
        if (!strategy.equals("policy_a") && !strategy.equals("policy_b")) {
            throw new IllegalArgumentException("Unknown strategy: " + strategy);
        }
        this.strategy = strategy;
    }

    /**
     * Runs the configured policy and returns the decision.
     *
     * <p>Policy A uses {@code limit} and {@code windowMs}; Policy B uses {@code capacity} and
     * {@code refillRate}.
     *
     * <p>{@code remaining} is the capacity left after the current decision. {@code resetAfterMs} is
     * the number of milliseconds until capacity becomes available again.
     */
    public Decision check(
            String clientId,
            String endpoint,
            int limit,
            long windowMs,
            int capacity,
            double refillRate) {
        synchronized (lock) {
            Decision result =
                    strategy.equals("policy_a")
                            ? policyALimit(clientId, endpoint, limit, windowMs)
                            : policyBLimit(clientId, endpoint, capacity, refillRate);

            if (result.allowed()) {
                totalAllowed++;
            } else {
                totalRejected++;
            }
            return result;
        }
    }

     * recent {@code windowMs} milliseconds.
     */
    private Decision policyALimit(String clientId, String endpoint, int limit, long windowMs) {
    Key key = new Key(clientId, endpoint);
    @SuppressWarnings("unchecked")
    java.util.ArrayDeque<Long> q = (java.util.ArrayDeque<Long>) state.computeIfAbsent(key, k -> new java.util.ArrayDeque<Long>());

    long now = System.nanoTime() / 1_000_000L;

    while (!q.isEmpty() && q.peekFirst() <= now - windowMs) {
        q.pollFirst();
    }

    if (q.size() < limit) {
        q.addLast(now);
        int remaining = limit - q.size();
        long resetAfterMs = Math.max(0, q.peekFirst() + windowMs - now);
        return new Decision(true, remaining, resetAfterMs);
    } else {
        long resetAfterMs = Math.max(0, q.peekFirst() + windowMs - now);
        return new Decision(false, 0, resetAfterMs);
    }
    }  

    /**
     * Policy B: for each (clientId, endpoint), maintain a request budget with maximum size {@code
     * capacity}. The budget increases over time at {@code refillRate} units per second, up to
     * {@code capacity}. Each accepted request consumes 1 unit.
     */
    private Decision policyBLimit(String clientId, String endpoint, int capacity, double refillRate) {
    Key key = new Key(clientId, endpoint);
    // double[0] = tokens, double[1] = last time in nanos
    double[] bucket = (double[]) state.computeIfAbsent(key,
            k -> new double[]{capacity, System.nanoTime()});

    long now = System.nanoTime();
    double elapsedSeconds = (now - bucket[1]) / 1_000_000_000.0;
    if (elapsedSeconds > 0) {
        bucket[0] = Math.min(capacity, bucket[0] + elapsedSeconds * refillRate);
        bucket[1] = now;
    }

    if (bucket[0] >= 1.0 - 1e-9) {
        bucket[0] = Math.max(0, bucket[0] - 1.0);
        int remaining = (int) Math.floor(bucket[0] + 1e-9);
        return new Decision(true, remaining, 0);
    } else {
        if (refillRate == 0) {
            return new Decision(false, 0, 0);
        }
        double needed = 1.0 - bucket[0];
        long resetAfterMs = (long) (needed / refillRate * 1000.0);
        return new Decision(false, 0, Math.max(0, resetAfterMs));
    }
}
/** */
public Stats stats() {
        synchronized (lock) {
            return new Stats(strategy, totalAllowed, totalRejected, state.size());
        }
    }
}
