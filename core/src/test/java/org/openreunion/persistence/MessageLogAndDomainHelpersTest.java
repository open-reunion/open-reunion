package org.openreunion.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.colonies.ColonyState;
import org.openreunion.colonies.ReconnaissanceState.BodyReconRecord;
import org.openreunion.colonies.ReconnaissanceState.DateSamples;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.RetainedEconomyState.MessageLogEntry;
import org.openreunion.politics.Politics;
import org.openreunion.session.projection.MessageLogEntryView;
import org.openreunion.time.GameDate;

class MessageLogAndDomainHelpersTest {

    @Test
    @DisplayName(
            "MessageLogEntry and MessageLogEntryView require explicit messageLine matching MESSAGE_LINE kind and non-null LocalisedText detail")
    void storyMessageLineAndExplicitLineNumberValidation() {
        var date = new GameDate(2927, 8, 16, 12);
        MessageLogEntry entry = MessageLogEntry.storyMessageLine(date, "amnesty.p5.m1", "miner-station", 42);
        assertThat(entry.kind()).isEqualTo("MESSAGE_LINE");
        assertThat(entry.detail()).isEqualTo(LocalisedText.NONE);
        assertThat(entry.messageLine()).isEqualTo(42);
        assertThat(entry.messageLineNumber()).hasValue(42);

        MessageLogEntry nonStory = new MessageLogEntry(
                2927, 8, 16, 12, "FIRST_CONTACT", "amnesty.p7", "jaanosian", new LocalisedText.Plain("Jade"), 0);
        assertThat(nonStory.messageLine()).isZero();
        assertThat(nonStory.messageLineNumber()).isEmpty();

        assertThatThrownBy(() -> MessageLogEntry.storyMessageLine(date, "", "subject", 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new MessageLogEntry(2927, 8, 16, 12, "MESSAGE_LINE", "", "subject", LocalisedText.NONE, -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new MessageLogEntry(2927, 8, 16, 12, "MESSAGE_LINE", "", "subject", LocalisedText.NONE, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new MessageLogEntry(2927, 8, 16, 12, "FIRST_CONTACT", "", "subject", LocalisedText.NONE, 5))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MessageLogEntry(2927, 8, 16, 12, "MESSAGE_LINE", "", "subject", null, 1))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("detail");
        assertThatThrownBy(() -> new MessageLogEntryView(2927, 8, 16, 12, "MESSAGE_LINE", "", "subject", null, 1))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("detail");
        assertThatThrownBy(() ->
                        new MessageLogEntryView(2927, 8, 16, 12, "MESSAGE_LINE", "", "subject", LocalisedText.NONE, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new MessageLogEntryView(2927, 8, 16, 12, "FIRST_CONTACT", "", "subject", LocalisedText.NONE, 3))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("UniverseKnowledge, ColonyState, ReconnaissanceState, and Politics expose typed sentinel helpers")
    void domainHelpersMatchUnderlyingCodes() {
        var amnesty = new SystemId("amnesty");
        var mirach = new SystemId("mirach");
        var home = BodyRef.planet(amnesty, 5);
        var unknownPlanet = BodyRef.planet(mirach, 3);
        var uk = new UniverseKnowledge(
                Map.of(),
                Map.of(amnesty, SystemKnowledge.EXPLORED, mirach, SystemKnowledge.DISCOVERED),
                Map.of(home, PlanetKnowledge.DISCOVERED, unknownPlanet, PlanetKnowledge.HIDDEN),
                List.of());
        assertThat(uk.isSystemOpen(amnesty)).isTrue();
        assertThat(uk.isSystemOpen(mirach)).isFalse();
        assertThat(uk.isPlanetKnown(home)).isTrue();
        assertThat(uk.isPlanetKnown(unknownPlanet)).isFalse();

        ColonyState clear = ColonyState.unfounded(ColonyHazardState.NONE);
        assertThat(clear.isDiseaseClear()).isTrue();
        assertThat(clear.isMeteorCapable()).isFalse();
        assertThat(clear.hazard()).isEqualTo(ColonyHazardState.NONE);

        ColonyState meteor = ColonyState.unfounded(ColonyHazardState.METEOR_CAPABLE);
        assertThat(meteor.isDiseaseClear()).isFalse();
        assertThat(meteor.isMeteorCapable()).isTrue();
        assertThat(meteor.hazard()).isEqualTo(ColonyHazardState.METEOR_CAPABLE);

        var activeSat = new BodyReconRecord(home, false, 10, false, 0, SatelliteState.REGULAR, new DateSamples.Empty());
        assertThat(activeSat.hasActiveSatellite()).isTrue();
        assertThat(activeSat.isSatelliteInTheftCooldown()).isFalse();
        var cooldownSat = new BodyReconRecord(
                home, false, 10, false, 0, new SatelliteState.TheftCooldown(20), new DateSamples.Empty());
        assertThat(cooldownSat.hasActiveSatellite()).isFalse();
        assertThat(cooldownSat.isSatelliteInTheftCooldown()).isTrue();

        var jaanosian = new FactionId("jaanosian");
        var politics = new Politics(
                List.of(),
                List.of(new Politics.Faction(
                        jaanosian,
                        Optional.of(home),
                        true,
                        FactionRelation.UNCONTACTED,
                        50,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE)));
        Politics allied = politics.withRelation(jaanosian, FactionRelation.ALLIED);
        assertThat(allied.faction(jaanosian).orElseThrow().relation()).isEqualTo(FactionRelation.ALLIED);
    }
}
