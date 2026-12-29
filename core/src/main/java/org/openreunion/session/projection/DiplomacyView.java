package org.openreunion.session.projection;

import java.util.List;
import java.util.Objects;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.IntelligenceReportLevel;

/** Player-visible diplomacy, visible foreign fleets, active dialogue interaction, and alien scene state. */
public record DiplomacyView(
        List<ContactedFactionView> contactedFactions,
        List<VisibleForeignFleetView> visibleForeignFleets,
        ActiveInteractionView interaction,
        int activeAlienScene) {

    public DiplomacyView {
        Objects.requireNonNull(contactedFactions, "contactedFactions");
        Objects.requireNonNull(visibleForeignFleets, "visibleForeignFleets");
        Objects.requireNonNull(interaction, "interaction");
        if (activeAlienScene < 0) {
            throw new IllegalArgumentException("activeAlienScene cannot be negative: " + activeAlienScene);
        }
        contactedFactions = List.copyOf(contactedFactions);
        visibleForeignFleets = List.copyOf(visibleForeignFleets);
    }

    /** Returns an empty diplomacy projection with no contacted factions, foreign fleets, or active interaction. */
    public static DiplomacyView empty() {
        return new DiplomacyView(List.of(), List.of(), new ActiveInteractionView.None(), 0);
    }

    /** Redacted public summary of a faction whose relation status has progressed past initial uncontacted state. */
    public record ContactedFactionView(
            String factionId,
            LocalisedText displayName,
            FactionRelation relation,
            boolean alive,
            IntelligenceReportLevel intelligenceReportLevel) {
        public ContactedFactionView {
            Objects.requireNonNull(factionId, "factionId");
            Objects.requireNonNull(displayName, "displayName");
            Objects.requireNonNull(relation, "relation");
            Objects.requireNonNull(intelligenceReportLevel, "intelligenceReportLevel");
        }
    }

    /** Player-visible stationed alien fleet tab exposed on zoomed Star Map planet views. */
    public record VisibleForeignFleetView(
            String factionId,
            LocalisedText factionDisplayName,
            int factionOrdinal,
            int forceNumber,
            String bodyId,
            FactionRelation relation) {
        public VisibleForeignFleetView {
            Objects.requireNonNull(factionId, "factionId");
            Objects.requireNonNull(factionDisplayName, "factionDisplayName");
            Objects.requireNonNull(bodyId, "bodyId");
            Objects.requireNonNull(relation, "relation");
        }
    }
}
