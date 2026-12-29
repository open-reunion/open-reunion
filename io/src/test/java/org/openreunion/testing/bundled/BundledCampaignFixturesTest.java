package org.openreunion.testing.bundled;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;

class BundledCampaignFixturesTest {
    @Test
    @DisplayName("BundledCampaignFixtures caches default catalogue/seed and mutates + reloads slot 1 via Save v1 codec")
    void bundledFixturesMutateAndReloadThroughNativeSaveCodec() {
        var catalogue = BundledCampaignFixtures.catalogue();
        var seed = BundledCampaignFixtures.standardSeed();
        assertThat(catalogue).isSameAs(BundledCampaignFixtures.catalogue());
        assertThat(seed).isSameAs(BundledCampaignFixtures.standardSeed());

        var storage = new InMemorySaveStorage();
        PlaySession session = PlaySession.forRandomTesting(catalogue, seed, 42L, storage, () -> 42L);
        BundledCampaignFixtures.dispatchApplied(session, new GameCommand.OpenNewGameSetup());
        BundledCampaignFixtures.dispatchApplied(session, new GameCommand.AdvanceFromNewGameSetup());
        BundledCampaignFixtures.dispatchApplied(session, new GameCommand.SelectHero(HeroId.HERO_ONE));

        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                "fixture-round-trip",
                fx -> fx.credits(333_000L)
                        .markBodyKnown("antares.p2", 25)
                        .markInventionsDone(List.of("satellite"))
                        .setFactionRelation("morgrul", "mirach.p3", true, FactionRelation.HOSTILE)
                        .unlockAllFleetAccess(1L, "1")
                        .upsertArmyFleet(
                                "1", "Vanguard", FleetStatus.ORBITING, "amnesty.p5", 0, Map.of(UnitClass.HUNTER, 5)));

        assertThat(storage.hasSlot(new SaveSlot.ManualSlot(1))).isTrue();
        var active = (CampaignView.Active) session.projection().campaign();
        assertThat(active.resources().credits()).isEqualTo(333_000L);
        assertThat(active.economy().fleets().playerFleets()).hasSize(1);
    }
}
