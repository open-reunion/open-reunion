package org.openreunion.session.projection;

import java.util.List;
import java.util.Objects;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.model.MainComputerMode;

/** Player-visible Ship's Main Computer filter mode and sorted planet/moon directory rows. */
public record MainComputerView(MainComputerMode mode, List<MainComputerRowView> rows) {

    public MainComputerView {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(rows, "rows");
        rows = List.copyOf(rows);
    }

    /** Returns an empty Main Computer directory defaulted to {@link MainComputerMode#OWNED}. */
    public static MainComputerView empty() {
        return new MainComputerView(MainComputerMode.OWNED, List.of());
    }

    /** Classification category for a Ship's Main Computer body directory entry. */
    public enum MainComputerRowKind {
        OWNED_COLONY,
        OWNED_MINER_STATION,
        USEFUL_COLONISABLE,
        USEFUL_MINEABLE,
        ALIEN_PRESENCE,
        ALIEN_ENEMY_COLONY,
        ALIEN_FRIENDLY_COLONY
    }

    /** Single entry rendered inside the Ship's Main Computer planet directory. */
    public record MainComputerRowView(
            MainComputerRowKind kind, LocalisedText prefix, String bodyId, LocalisedText bodyName, boolean moon) {
        public MainComputerRowView {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(prefix, "prefix");
            Objects.requireNonNull(bodyId, "bodyId");
            Objects.requireNonNull(bodyName, "bodyName");
        }
    }
}
