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
 * Deterministic unit tests for {@link ConfigWatcher#waitMillis(long, boolean, long, long)},
 * covering {@link System#nanoTime()} wraparound, the {@link Long#MAX_VALUE} timestamp edge, and
 * rounding up without overflow.
 */
class ConfigWatcherTest {

    @Test
    @DisplayName("waits for the directory check alone when no debounce is running")
    void withoutADebounceOnlyTheCheckCounts() {
        long now = 10_000_000L;

        // The debounce deadline is earlier, and stale: nothing is pending.
        assertThat(ConfigWatcher.waitMillis(
                now, false, now + 1_000_000L, now + 7_000_000L)).isEqualTo(7L);
        assertThat(ConfigWatcher.waitMillis(
                now, false, now - 1_000_000L, now + 7_000_000L)).isEqualTo(7L);
    }

    @Test
    @DisplayName("picks the earlier of the debounce and the directory check")
    void aRunningDebouncePicksTheEarlierDeadline() {
        long now = 10_000_000L;

        assertThat(ConfigWatcher.waitMillis(
                now, true, now + 3_000_000L, now + 9_000_000L)).isEqualTo(3L);
        assertThat(ConfigWatcher.waitMillis(
                now, true, now + 9_000_000L, now + 4_000_000L)).isEqualTo(4L);
    }

    @Test
    @DisplayName("an expired or due deadline returns 1 ms so WatchService.poll never spins on 0")
    void expiredDeadlineReturnsOne() {
        long now = 50_000_000L;
        long later = now + 10_000_000L;

        assertThat(ConfigWatcher.waitMillis(now, true, now, later)).isEqualTo(1L);
        assertThat(ConfigWatcher.waitMillis(now, true, now - 1L, later)).isEqualTo(1L);
        assertThat(ConfigWatcher.waitMillis(now, true, now - 5_000_000L, later)).isEqualTo(1L);
        assertThat(ConfigWatcher.waitMillis(now, false, 0L, now)).isEqualTo(1L);
        assertThat(ConfigWatcher.waitMillis(now, true, later, now - 1L)).isEqualTo(1L);
        assertThat(ConfigWatcher.waitMillis(0L, true, Long.MIN_VALUE, 1_000L)).isEqualTo(1L);
    }

    @Test
    @DisplayName("rounds positive nanosecond remainders up to whole milliseconds")
    void positiveRemainderRoundsUp() {
        long now = 1_000_000_000L;

        assertThat(ConfigWatcher.waitMillis(now, false, 0L, now + 1L)).isEqualTo(1L);
        assertThat(ConfigWatcher.waitMillis(now, false, 0L, now + 999_999L)).isEqualTo(1L);
        assertThat(ConfigWatcher.waitMillis(now, false, 0L, now + 1_000_000L)).isEqualTo(1L);
        assertThat(ConfigWatcher.waitMillis(now, false, 0L, now + 1_000_001L)).isEqualTo(2L);
        assertThat(ConfigWatcher.waitMillis(now, false, 0L, now + 2_000_000L)).isEqualTo(2L);
        assertThat(ConfigWatcher.waitMillis(now, false, 0L, now + 2_000_001L)).isEqualTo(3L);
    }

    @Test
    @DisplayName("handles System.nanoTime() wraparound across Long.MAX_VALUE to Long.MIN_VALUE")
    void wraparoundComparesSignedRemainingDuration() {
        long now = Long.MAX_VALUE - 5_000_000L;
        long laterWrapped = now + 10_000_000L;
        long earlierPositive = now + 2_000_000L;
        assertThat(laterWrapped).isNegative();
        assertThat(earlierPositive).isPositive();

        // Debounce wrapped negative (10 ms away), check still positive (2 ms away): must pick
        // the check, not the numerically smaller wrapped timestamp.
        assertThat(ConfigWatcher.waitMillis(
                now, true, laterWrapped, earlierPositive)).isEqualTo(2L);

        // Converse: check wrapped negative (10 ms away), debounce still positive (2 ms away).
        assertThat(ConfigWatcher.waitMillis(
                now, true, earlierPositive, laterWrapped)).isEqualTo(2L);

        // A single wrapped deadline keeps its true positive remaining duration.
        assertThat(ConfigWatcher.waitMillis(now, false, 0L, laterWrapped)).isEqualTo(10L);
    }

    @Test
    @DisplayName("a deadline equal to Long.MAX_VALUE is waited on like any other")
    void deadlineEqualToLongMaxValueIsNotSpecial() {
        long now = Long.MAX_VALUE - 3_000_000L;

        assertThat(ConfigWatcher.waitMillis(now, false, 0L, Long.MAX_VALUE)).isEqualTo(3L);
        assertThat(ConfigWatcher.waitMillis(
                now, true, Long.MAX_VALUE, Long.MAX_VALUE)).isEqualTo(3L);
    }

    @Test
    @DisplayName("a debounce near Long.MAX_VALUE nanoseconds neither overflows nor hides the"
            + " directory check")
    void maxLongRemainingDoesNotOverflow() {
        // Duration.ofNanos(Long.MAX_VALUE) is accepted by debounce validation, so remaining can
        // reach Long.MAX_VALUE. Adding 999_999 before dividing overflowed to a negative value.
        assertThat(ConfigWatcher.waitMillis(0L, true, Long.MAX_VALUE, Long.MAX_VALUE))
                .isEqualTo(9_223_372_036_855L);
        assertThat(ConfigWatcher.waitMillis(
                0L, true, Long.MAX_VALUE - 999_998L, Long.MAX_VALUE))
                .isEqualTo(9_223_372_036_854L);
        assertThat(ConfigWatcher.waitMillis(0L, true, Long.MAX_VALUE, 2_000_000L))
                .isEqualTo(2L);
    }
}
