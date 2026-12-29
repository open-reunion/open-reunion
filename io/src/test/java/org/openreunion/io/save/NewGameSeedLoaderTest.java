package org.openreunion.io.save;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityKind;
import org.openreunion.forces.Forces;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.politics.Politics;
import org.openreunion.time.GameDate;

class NewGameSeedLoaderTest {
    @Test
    @DisplayName("Standard seed has ordered holdings, faction capabilities, starting forces, and dormant rows")
    void admitsQualifiedOpeningFacts() {
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var seed = NewGameSeedLoader.loadStandard(catalogue);
        assertThat(seed.date()).isEqualTo(new GameDate(2927, 8, 13, 23));
        assertThat(seed.credits()).isEqualTo(120_000);
        assertThat(seed.universe().bodies()).hasSize(142);
        assertThat(seed.politics().ownership()).hasSize(34);
        assertThat(seed.politics().ownership())
                .contains(new Politics.Holding(BodyRef.parseTaggedKey("amnesty.p5"), new Politics.Player(), true));
        assertThat(seed.politics().factions())
                .extracting(row -> row.id().value())
                .containsExactly(
                        "jaanosian",
                        "morgrul",
                        "kall",
                        "phelonian",
                        "eran",
                        "lisonian",
                        "undorling",
                        "hirachi",
                        "druedian",
                        "syonian",
                        "earthling");
        assertThat(seed.politics().factions()).allSatisfy(row -> {
            assertThat(row.alive()).isTrue();
            assertThat(row.currentHome()).isPresent();
            assertThat(row.intelligenceReportLevel()).isEqualTo(IntelligenceReportLevel.NONE);
        });
        var scopes =
                seed.politics().factions().stream().map(Politics.Faction::id).toList();
        var forces = seed.forces().instantiate(scopes);
        assertThat(forces.localForces()).singleElement().satisfies(row -> {
            assertThat(row.id().kind()).isEqualTo(EntityKind.LOCAL_FORCE);
            assertThat(row.id().sequence()).isEqualTo(1);
            assertThat(row.value().body()).isEqualTo(BodyRef.parseTaggedKey("amnesty.p5"));
            assertThat(row.value().name()).isEqualTo("New Earth forces");
            assertThat(row.value().capacityThousands()).isZero();
            assertThat(row.value().units().counts().values()).containsOnly(0);
            assertThat(row.value().weapons()).isEqualTo(Forces.UnitWeapons.zero());
        });
        assertThat(forces.garrisons()).hasSize(33);
        assertThat(forces.foreignForces()).hasSize(34);
        assertThat(forces.foreignForces().stream()
                        .filter(row -> row.value().activity() == ForeignForceActivity.DORMANT)
                        .map(row -> row.id().ownerScope() + "/" + row.id().sequenceDecimal())
                        .toList())
                .containsExactly(
                        "morgrul/6",
                        "morgrul/7",
                        "kall/3",
                        "phelonian/2",
                        "druedian/2",
                        "earthling/3",
                        "earthling/6",
                        "earthling/7");
        assertThat(forces.foreignForces().get(2).value().location()).contains(BodyRef.parseTaggedKey("mirach.p3.m1"));
        assertThat(forces.foreignAllocators()).containsEntry(new FactionId("morgrul"), 7L);
        assertThat(seed.records().items()).containsEntry("miner-droid", 1);
        assertThat(seed.records().candidateMemory())
                .filteredOn(row -> row.candidate().equals("thomas-dempsey"))
                .singleElement()
                .satisfies(row -> assertThat(row.skills()).containsEntry("electronics", 4));
    }

    @Test
    @DisplayName(
            "Standard seed refuses incompatible identity, missing ownership, save-only fields, and dangling force bodies")
    void rejectsMalformedSeeds() throws IOException {
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        String original;
        try (var input = getClass().getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            original = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        String[] malformed = {
            original.replace("\"seedVersion\": 1", "\"seedVersion\": 2"),
            original.replace(catalogue.semanticFingerprint(), "0".repeat(64)),
            original.replaceFirst("(?s)\"ownership\": \\[.*?\\],", "\"ownership\": [],"),
            original.replace("\"seedVersion\": 1,", "\"seedVersion\": 1, \"hero\": \"hero-1\","),
            original.replace("\"grade\": 1", "\"grade\": 1, \"sampledDeadline\": 6000"),
            original.replace("\"location\": \"mirach.p3.m1\"", "\"location\": \"mirach.p3.m99\""),
            original.replace("\"capacityThousands\": 0", "\"capacityThousands\": 0, \"id\": \"1\""),
            original.replace("\"playerGroups\": []", "\"playerGroups\": [0]"),
            original.replace("\"name\": \"New Earth forces\",", "\"name\": \"Bad!Name\","),
            original.replace("\"hunter\": [0, 0, 0, 0]", "\"hunter\": [0, 0, 0]"),
            original.replace(
                    "\"hazard\": { \"kind\": \"none\" },",
                    "\"hazard\": { \"kind\": \"none\" }, \"growthRemainder\": 0,"),
            original.replace("\"starterTasks\": []", "\"retainedCounts\": [],\n      \"starterTasks\": []"),
            original.replace("\"activeQuote\": {", "\"loan\": {"),
            original.replace("\"amnesty\": \"explored\"", "\"amnesty\": 1"),
            original.replace("\"amnesty.p7\": \"discoverable-observatory\"", "\"amnesty.p7\": -3"),
            original.replace("\"relation\": \"uncontacted\"", "\"relation\": 0"),
            original.replace("\"hazard\": { \"kind\": \"none\" },", "\"diseaseProgress\": -1,"),
            original.replace(
                    "\"hazard\": { \"kind\": \"none\" },",
                    "\"hazard\": { \"kind\": \"active-disease\", \"daysRemaining\": 100 },"),
            original.replace("\"satellite\": { \"kind\": \"none\" }", "\"satellite\": 0"),
            original.replace(
                    "\"satellite\": { \"kind\": \"none\" }",
                    "\"satellite\": { \"kind\": \"theft-cooldown\", \"remainingPoints\": 129 }"),
            original.replace(
                    "\"localFlags\": []",
                    "\"localFlags\": [false,false,false,false,false,false,false,false,false,false,false,false]"),
            original.replace("\"localFlags\": []", "\"localFlags\": [\"spy-contacted\"]"),
            original.replace("\"localFlags\": []", "\"localFlags\": [null]"),
            original.replace("\"localFlags\": []", "\"localFlags\": [1]"),
            original.replace("\"jobs\": []", "\"jobs\": [{\"kind\": \"bounty-hunt\", \"remainingHours\": 10}]"),
            original.replace("\"mission\": \"assault\"", "\"mission\": 2"),
            original.replace("\"activity\": \"stationed\"", "\"activity\": 1"),
            original.replace("\"nextMission\": \"none\"", "\"nextMission\": 0"),
            original.replace("\"mission\": \"assault\"", "\"mission\": \"raid\"")
        };
        for (String mutation : malformed) {
            assertThat(mutation).isNotEqualTo(original);
            assertThatThrownBy(() -> NewGameSeedLoader.decode(mutation.getBytes(StandardCharsets.UTF_8), catalogue))
                    .isInstanceOf(StrictJsonException.class);
        }
    }
}
