package com.jnapanam.sportszone.security;

/** Shared counter abstraction for security throttling. */
@FunctionalInterface
public interface RateLimitCounterStore {
    Integer increment(String hashedBucketKey);

    /** Expired-row cleanup is opportunistic and must not affect request authorization. */
    default void cleanupExpired() {}
}
