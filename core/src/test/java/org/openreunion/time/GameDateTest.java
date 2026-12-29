package org.openreunion.time;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class GameDateTest {
    @Test
    @DisplayName("A game hour crosses midnight on the 30-day calendar and rolls unsigned year 65535 to zero")
    void rollsCalendar() {
        assertThat(new GameDate(2927, 8, 13, 23).nextHour()).isEqualTo(new GameDate(2927, 8, 14, 0));
        assertThat(new GameDate(2927, 2, 29, 23).nextHour()).isEqualTo(new GameDate(2927, 2, 30, 0));
        assertThat(new GameDate(2927, 2, 30, 23).nextHour()).isEqualTo(new GameDate(2927, 3, 1, 0));
        assertThat(new GameDate(2927, 12, 30, 23).nextHour()).isEqualTo(new GameDate(2928, 1, 1, 0));
        assertThat(new GameDate(65535, 12, 30, 23).nextHour()).isEqualTo(new GameDate(0, 1, 1, 0));
    }

    @Test
    @DisplayName("Calendar admission rejects invalid years, dates and hour components before continuation")
    void rejectsInvalidComponents() {
        assertThatThrownBy(() -> new GameDate(-1, 1, 1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GameDate(65536, 1, 1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GameDate(2927, 13, 1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GameDate(2927, 1, 31, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GameDate(2927, 1, 1, 24)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GameDate(2927, 0, 1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GameDate(2927, 1, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GameDate(2927, 1, 1, -1)).isInstanceOf(IllegalArgumentException.class);
    }
}
