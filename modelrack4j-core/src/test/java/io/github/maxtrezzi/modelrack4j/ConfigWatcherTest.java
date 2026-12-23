/*
 * Copyright 2026 maxtrezzi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.maxtrezzi.modelrack4j;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Deterministic unit tests for {@link ConfigWatcher#waitMillis(long, boolean, long, boolean, long)},
 * covering {@link System#nanoTime()} wraparound, the {@link Long#MAX_VALUE} timestamp edge, and
 * rounding up without overflow.
 */
class ConfigWatcherTest {

    @Test
    @DisplayName("returns -1 when neither debounce nor re-registration retry is active")
    void noActiveDeadlinesReturnsMinusOne() {
        assertThat(ConfigWatcher.waitMillis(1_000L, false, 0L, false, 0L)).isEqualTo(-1L);
        assertThat(ConfigWatcher.waitMillis(1_000L, false, 500L, false, 500L)).isEqualTo(-1L);
        assertThat(ConfigWatcher.waitMillis(
                Long.MAX_VALUE, false, Long.MIN_VALUE, false, Long.MAX_VALUE)).isEqualTo(-1L);
    }

    @Test
    @DisplayName("uses only the active deadline when just one of debounce or retry is scheduled")
    void singleActiveDeadlineIgnoresInactiveOne() {
        long now = 10_000_000L;

        // retryAt is earlier than debounceDeadline, but hasLost is false.
        assertThat(ConfigWatcher.waitMillis(
                now, true, now + 5_000_000L, false, now + 1_000_000L)).isEqualTo(5L);

        // debounceDeadline is earlier than retryAt, but pending is false.
        assertThat(ConfigWatcher.waitMillis(
                now, false, now + 1_000_000L, true, now + 7_000_000L)).isEqualTo(7L);
    }

    @Test
    @DisplayName("picks the earlier remaining duration when both debounce and retry are active")
    void bothActivePicksEarlierDeadline() {
        long now = 10_000_000L;

        assertThat(ConfigWatcher.waitMillis(
                now, true, now + 3_000_000L, true, now + 9_000_000L)).isEqualTo(3L);
        assertThat(ConfigWatcher.waitMillis(
                now, true, now + 9_000_000L, true, now + 4_000_000L)).isEqualTo(4L);
    }

    @Test
    @DisplayName("an expired or due deadline returns 1 ms so WatchService.poll never spins on 0")
    void expiredDeadlineReturnsOne() {
        long now = 50_000_000L;

        assertThat(ConfigWatcher.waitMillis(now, true, now, false, 0L)).isEqualTo(1L);
        assertThat(ConfigWatcher.waitMillis(now, false, 0L, true, now)).isEqualTo(1L);
        assertThat(ConfigWatcher.waitMillis(now, true, now - 1L, false, 0L)).isEqualTo(1L);
        assertThat(ConfigWatcher.waitMillis(now, true, now - 5_000_000L, false, 0L)).isEqualTo(1L);
        assertThat(ConfigWatcher.waitMillis(
                now, true, now + 10_000_000L, true, now - 1L)).isEqualTo(1L);
        assertThat(ConfigWatcher.waitMillis(0L, true, Long.MIN_VALUE, false, 0L)).isEqualTo(1L);
    }

    @Test
    @DisplayName("rounds positive nanosecond remainders up to whole milliseconds")
    void positiveRemainderRoundsUp() {
        long now = 1_000_000_000L;

        assertThat(ConfigWatcher.waitMillis(now, true, now + 1L, false, 0L)).isEqualTo(1L);
        assertThat(ConfigWatcher.waitMillis(now, true, now + 999_999L, false, 0L)).isEqualTo(1L);
        assertThat(ConfigWatcher.waitMillis(now, true, now + 1_000_000L, false, 0L)).isEqualTo(1L);
        assertThat(ConfigWatcher.waitMillis(now, true, now + 1_000_001L, false, 0L)).isEqualTo(2L);
        assertThat(ConfigWatcher.waitMillis(now, true, now + 2_000_000L, false, 0L)).isEqualTo(2L);
        assertThat(ConfigWatcher.waitMillis(now, true, now + 2_000_001L, false, 0L)).isEqualTo(3L);
    }

    @Test
    @DisplayName("handles System.nanoTime() wraparound across Long.MAX_VALUE to Long.MIN_VALUE")
    void wraparoundComparesSignedRemainingDuration() {
        long now = Long.MAX_VALUE - 5_000_000L;
        long laterWrapped = now + 10_000_000L;
        long earlierPositive = now + 2_000_000L;
        assertThat(laterWrapped).isNegative();
        assertThat(earlierPositive).isPositive();

        // Debounce wrapped negative (10 ms away), retry still positive (2 ms away): must pick
        // retry (2 ms), not the numerically smaller wrapped timestamp.
        assertThat(ConfigWatcher.waitMillis(
                now, true, laterWrapped, true, earlierPositive)).isEqualTo(2L);

        // Converse: retry wrapped negative (10 ms away), debounce still positive (2 ms away).
        assertThat(ConfigWatcher.waitMillis(
                now, true, earlierPositive, true, laterWrapped)).isEqualTo(2L);

        // Single wrapped deadline computes its true positive remaining duration.
        assertThat(ConfigWatcher.waitMillis(now, true, laterWrapped, false, 0L)).isEqualTo(10L);
        assertThat(ConfigWatcher.waitMillis(now, false, 0L, true, laterWrapped)).isEqualTo(10L);
    }

    @Test
    @DisplayName("a valid deadline equal to Long.MAX_VALUE is waited on rather than treated as"
            + " absent")
    void deadlineEqualToLongMaxValueIsNotASentinel() {
        long now = Long.MAX_VALUE - 3_000_000L;

        assertThat(ConfigWatcher.waitMillis(now, true, Long.MAX_VALUE, false, 0L)).isEqualTo(3L);
        assertThat(ConfigWatcher.waitMillis(now, false, 0L, true, Long.MAX_VALUE)).isEqualTo(3L);
        assertThat(ConfigWatcher.waitMillis(
                now, true, Long.MAX_VALUE, true, Long.MAX_VALUE)).isEqualTo(3L);
    }

    @Test
    @DisplayName("rounding up a remaining duration near Long.MAX_VALUE does not overflow")
    void maxLongRemainingDoesNotOverflow() {
        // Duration.ofNanos(Long.MAX_VALUE) is accepted by debounce validation, so remaining can
        // reach Long.MAX_VALUE. Adding 999_999 before dividing overflowed to a negative value.
        assertThat(ConfigWatcher.waitMillis(0L, true, Long.MAX_VALUE, false, 0L))
                .isEqualTo(9_223_372_036_855L);
        assertThat(ConfigWatcher.waitMillis(0L, true, Long.MAX_VALUE - 999_998L, false, 0L))
                .isEqualTo(9_223_372_036_854L);
        assertThat(ConfigWatcher.waitMillis(0L, true, Long.MAX_VALUE, true, 2_000_000L))
                .isEqualTo(2L);
    }
}
