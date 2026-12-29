package org.openreunion.headless;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceLocalView;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class PaidHomeEconomyIntegrationTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();

    @Test
    @DisplayName("Full mining stores log one named message only when enabled and stay quiet after reload")
    void storageAlertsSurviveReload() throws IOException {
        String raw;
        try (var in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        var stocked =
                raw.replace("\"energon\": 0", "\"energon\": 100000").replace("\"kremir\": 0", "\"kremir\": 100000");
        var seed = NewGameSeedLoader.decode(stocked.getBytes(StandardCharsets.UTF_8), CATALOGUE);
        long draws = -1;
        for (boolean enabled : List.of(false, true)) {
            var storage = new InMemorySaveStorage();
            var session = PlaySession.forSyntheticTesting(
                    CATALOGUE,
                    seed,
                    ImprovementSelections.allOff().with(Improvement.STORAGE_ALERTS, enabled),
                    12345L,
                    storage);
            startCampaign(session);
            advanceHours(session, 2);
            var economy = activeCampaign(session).economy();
            assertThat(economy.body("amnesty.p5").orElseThrow().storageFullOres())
                    .isNotEmpty();
            var alerts = economy.messages().stream()
                    .filter(m -> m.kind().equals("STORAGE_FULL"))
                    .toList();
            if (enabled) {
                assertThat(alerts).singleElement().satisfies(m -> {
                    assertThat(m.bodyId()).isEqualTo("amnesty.p5");
                    assertThat(m.detail())
                            .isEqualTo(LocalisedText.of(TextKey.NOTICE_STORAGE_FULL, Map.of("body", "New Earth")));
                });
                assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws())
                        .isEqualTo(draws);
            } else {
                draws = session.campaignDiagnostics().orElseThrow().gameplayDraws();
                assertThat(alerts).isEmpty();
            }
            submit(session, new GameCommand.OpenCampaignDisk());
            submit(session, new GameCommand.RequestSave(4, "mining"));
            var copy = PlaySession.forRandomTesting(CATALOGUE, seed, 1L, storage, () -> 999L);
            submit(copy, new GameCommand.OpenEntryDisk());
            assertThat(submit(copy, new GameCommand.LoadSave(new SaveSlot.ManualSlot(4)))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            advanceHours(copy, 1);
            assertThat(activeCampaign(copy).economy().messages().stream()
                            .filter(m -> m.kind().equals("STORAGE_FULL"))
                            .toList())
                    .isEqualTo(alerts);
        }
    }

    @Test
    @DisplayName(
            "Ordinary New Game drives paid hiring, surface building, tax, mining revenue, courses, Local deals, and headless JSONL parity")
    void drivesFullPaidHomeEconomyLoopAndHeadlessParity() throws IOException {
        var storage = new InMemorySaveStorage();
        var improvements = ImprovementSelections.allOff()
                .with(Improvement.REPEAT_PLACEMENT, true)
                .with(Improvement.STORAGE_ALERTS, true);
        PlaySession session = PlaySession.forSyntheticTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), improvements, 12345L, storage);
        startCampaign(session);

        // 1. Hiring & replacement: Thomas Dempsey costs 15,000, grants 3/3/4/2 skills, Arwen 1,000
        assertThat(submit(session, new GameCommand.OpenPersonnel()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);

        long openingCredits = activeCampaign(session).resources().credits();
        assertThat(openingCredits).isEqualTo(120_000L);
        // Information redaction: known bodies in Amnesty are visible while hidden systems/planets never leak
        assertThat(activeCampaign(session).economy().bodies())
                .extracting(BodyEconomyView::bodyId)
                .contains("amnesty.p5", "amnesty.p5.m1")
                .doesNotContain("amnesty.p7", "phoenix.p1");

        assertThat(submit(session, new GameCommand.HireCandidate("arwen-nielson"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.HireCandidate("thomas-dempsey"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        // Klaatoo costs 250,000 > remaining 104,000 -> rejected cleanly without debit or session fault
        CommandOutcome unaffordableHire = submit(session, new GameCommand.HireCandidate("klaatoo"));
        assertThat(unaffordableHire.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(unaffordableHire.projection().health()).isEqualTo(SessionHealth.HEALTHY);

        CampaignView.Active afterHire = activeCampaign(session);
        assertThat(afterHire.resources().credits()).isEqualTo(openingCredits - 1_000L - 15_000L);
        assertThat(afterHire.economy().personnel().appointments())
                .containsEntry(StaffRole.BUILDER, "arwen-nielson")
                .containsEntry(StaffRole.DEVELOPER, "thomas-dempsey");
        assertThat(afterHire.economy().personnel().developerSkills())
                .containsEntry(ResearchDiscipline.MATHEMATICS, 3)
                .containsEntry(ResearchDiscipline.PHYSICS, 3)
                .containsEntry(ResearchDiscipline.ELECTRONICS, 4)
                .containsEntry(ResearchDiscipline.ARTIFICIAL_INTELLIGENCE, 2);

        // 2. Surface placement, terrain blocking & displayed-body isolation
        assertThat(submit(session, new GameCommand.OpenColonySurface()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);

        // Command Centre is not manually buildable -> zero debit
        CommandOutcome blockedCentre =
                submit(session, new GameCommand.PlaceFacility("command-centre", "amnesty.p5", 20, 20, false));
        assertThat(blockedCentre.status()).isEqualTo(CommandStatus.REJECTED);

        // Occupied cell on existing (1,1) footprint fails without debit
        CommandOutcome occupied = submit(session, new GameCommand.PlaceFacility("housing", "amnesty.p5", 1, 1, false));
        assertThat(occupied.status()).isEqualTo(CommandStatus.REJECTED);

        // Select remote body display (Apollo) while explicitly building on home body (amnesty.p5)
        assertThat(submit(session, new GameCommand.SelectBody("amnesty.p5.m1")).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(activeCampaign(session).economy().selectedBodyId()).isEqualTo("amnesty.p5.m1");

        CommandOutcome placedHousing =
                submit(session, new GameCommand.PlaceFacility("housing", "amnesty.p5", 1, 20, true));
        assertThat(placedHousing.status()).isEqualTo(CommandStatus.APPLIED);
        // Trying to place on Apollo (unfounded) refuses cleanly
        CommandOutcome unfoundedBuild =
                submit(session, new GameCommand.PlaceFacility("housing", "amnesty.p5.m1", 2, 2, false));
        assertThat(unfoundedBuild.status()).isEqualTo(CommandStatus.REJECTED);

        // 3. Colony Info tax control & bounds check
        assertThat(submit(session, new GameCommand.OpenColonyInfo()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.SetColonyTax("amnesty.p5", 2))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.SetColonyTax("amnesty.p5", 8))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);

        // 4. Advance hours via Command Room so construction progresses, taxes settle, and mining outputs accrue
        assertThat(submit(session, new GameCommand.ReturnToCommandRoom()).status())
                .isEqualTo(CommandStatus.APPLIED);
        advanceHours(session, 48);
        CampaignView.Active afterHours = activeCampaign(session);
        assertThat(afterHours.date().hour()).isNotNegative();
        BodyEconomyView earth = afterHours.economy().body("amnesty.p5").orElseThrow();
        assertThat(earth.taxRate()).isEqualTo(2);
        assertThat(earth.livingCapacity()).isGreaterThan(0);

        // 5. University course quote -> confirm -> completion & Demolition
        assertThat(submit(session, new GameCommand.OpenColonySurface()).status())
                .isEqualTo(CommandStatus.APPLIED);
        String commandCentreId = afterHours.economy().facilities().stream()
                .filter(f -> "command-centre".equals(f.typeId()))
                .findFirst()
                .orElseThrow()
                .facilityId();
        assertThat(submit(session, new GameCommand.DemolishFacility(commandCentreId, "amnesty.p5"))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);

        String finishedOtherId = afterHours.economy().facilities().stream()
                .filter(f -> !"command-centre".equals(f.typeId()) && f.remainingWork() == 0)
                .findFirst()
                .orElseThrow()
                .facilityId();
        long creditsBeforeDemolish = activeCampaign(session).resources().credits();
        assertThat(submit(session, new GameCommand.DemolishFacility(finishedOtherId, "amnesty.p5"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(activeCampaign(session).resources().credits()).isEqualTo(creditsBeforeDemolish - 2_000L);

        assertThat(submit(session, new GameCommand.OpenPersonnel()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.RequestCourseQuote(StaffRole.BUILDER, 0))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(activeCampaign(session).economy().personnel().activeQuote())
                .isInstanceOf(PersonnelView.ActiveCourseQuoteView.Quoted.class);
        assertThat(submit(session, new GameCommand.ConfirmCourseQuote()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.ReturnToCommandRoom()).status())
                .isEqualTo(CommandStatus.APPLIED);

        // 6. Headless JSONL runner executes same new commands on live campaign
        var outWriter = new StringWriter();
        String jsonlInput = """
                {"command":"openColonyInfo"}
                {"command":"selectBody","bodyId":"amnesty.p5"}
                {"command":"openSpaceLocal"}
                {"command":"openLocalActor","actor":"BARTENDER"}
                {"command":"chooseLocalQuestion","questionId":1}
                {"command":"acknowledgeLocalReply"}
                {"command":"returnToCommandRoom"}
                """;
        int code = HeadlessCommandRunner.run(
                new BufferedReader(new StringReader(jsonlInput)), new PrintWriter(outWriter), session);
        assertThat(code).isZero();
        List<ParsedJsonObject> responses = parseLines(outWriter.toString());
        assertThat(responses).hasSize(7);
        assertThat(responses.get(0).requireString("status")).isEqualTo("APPLIED");
        assertThat(responses.get(0).requireString("activeScreen")).isEqualTo("COLONY_INFO");
        assertThat(responses.get(2).requireString("activeScreen")).isEqualTo("SPACE_LOCAL");
        assertThat(responses.get(4).requireString("status")).isEqualTo("APPLIED");
        assertThat(responses.get(5).requireString("status")).isEqualTo("APPLIED");
        assertThat(responses.get(6).requireString("activeScreen")).isEqualTo("COMMAND_ROOM");
    }

    @Test
    @DisplayName(
            "In-menu save preserves settled course quotes and Space Local offers without respend, while locked replies defer until ACK")
    void enforcesInMenuSaveAndDeferredLockedReply() {
        var storage = new InMemorySaveStorage();
        var improvements = ImprovementSelections.allOff();
        PlaySession session = PlaySession.forSyntheticTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), improvements, 9001L, storage);
        startCampaign(session);

        // Settled tuition quote on PERSONNEL saves directly in-menu
        assertThat(submit(session, new GameCommand.OpenPersonnel()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.HireCandidate("arwen-nielson"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.RequestCourseQuote(StaffRole.BUILDER, 0))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        var quoted = (PersonnelView.ActiveCourseQuoteView.Quoted)
                activeCampaign(session).economy().personnel().activeQuote();
        long creditsBeforeSave = activeCampaign(session).resources().credits();

        CommandOutcome savedMenu = submit(session, new GameCommand.RequestSave(1, "menu-quote-1"));
        assertThat(savedMenu.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(savedMenu.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);

        // Fresh session loads slot 1 cleanly into PERSONNEL with exact drawn quote and zero spend/draws
        PlaySession restored = PlaySession.forRandomTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), 777L, storage, () -> 111L);
        submit(restored, new GameCommand.OpenEntryDisk());
        CommandOutcome loaded = submit(restored, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
        assertThat(loaded.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(loaded.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
        assertThat(restored.campaignDiagnostics().orElseThrow().gameplayDraws()).isZero();
        assertThat(activeCampaign(restored).resources().credits()).isEqualTo(creditsBeforeSave);
        assertThat(activeCampaign(restored).economy().personnel().activeQuote()).isEqualTo(quoted);

        // Confirming quote after restore spends exact quote once
        assertThat(submit(restored, new GameCommand.ConfirmCourseQuote()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(activeCampaign(restored).resources().credits()).isEqualTo(creditsBeforeSave - quoted.price());

        // Opening-state Informer Q1 produces a locked reply that exits cleanly on ACK without reaching Menu 2/4
        assertThat(submit(restored, new GameCommand.ReturnToCommandRoom()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(restored, new GameCommand.OpenSpaceLocal()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(restored, new GameCommand.OpenLocalActor(LocalActor.INFORMER))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(restored, new GameCommand.ChooseLocalQuestion(1)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(restored, new GameCommand.AcknowledgeLocalReply()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(activeCampaign(restored).economy().spaceLocal().pendingOffer())
                .isInstanceOf(SpaceLocalView.PendingOfferView.None.class);

        // Settled Space Local offer vs locked reply deferral (Bartender menu 1 Q1 locks reply awaiting ACK)
        assertThat(submit(restored, new GameCommand.OpenLocalActor(LocalActor.BARTENDER))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(restored, new GameCommand.ChooseLocalQuestion(1)).status())
                .isEqualTo(CommandStatus.APPLIED);
        CommandOutcome deferred = submit(restored, new GameCommand.RequestSave(2, "locked-reply-save"));
        assertThat(deferred.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(deferred.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);

        // Acknowledging reply settles offer, advances Bartender to menu 5, and triggers pending manual save
        // automatically
        CommandOutcome acked = submit(restored, new GameCommand.AcknowledgeLocalReply());
        assertThat(acked.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(acked.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
        assertThat(submit(restored, new GameCommand.CloseLocalDialogue()).status())
                .isEqualTo(CommandStatus.APPLIED);

        // Unsettled Space Local menu saves directly in-menu & restores actor/menu/questions without redrawing
        assertThat(submit(restored, new GameCommand.OpenLocalActor(LocalActor.BARTENDER))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        CommandOutcome savedLocal = submit(restored, new GameCommand.RequestSave(3, "local-offer-save"));
        assertThat(savedLocal.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(savedLocal.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);

        PlaySession restoredLocal = PlaySession.forRandomTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), 777L, storage, () -> 222L);
        submit(restoredLocal, new GameCommand.OpenEntryDisk());
        CommandOutcome localLoaded = submit(restoredLocal, new GameCommand.LoadSave(new SaveSlot.ManualSlot(3)));
        assertThat(localLoaded.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(localLoaded.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_LOCAL);
        assertThat(restoredLocal.campaignDiagnostics().orElseThrow().gameplayDraws())
                .isZero();
        assertThat(activeCampaign(restoredLocal).economy().spaceLocal().pendingOffer())
                .isInstanceOf(SpaceLocalView.PendingOfferView.Active.class);
        var restoredOffer = (SpaceLocalView.PendingOfferView.Active)
                activeCampaign(restoredLocal).economy().spaceLocal().pendingOffer();
        assertThat(restoredOffer.actor()).isEqualTo(LocalActor.BARTENDER);
        assertThat(restoredOffer.replied()).isFalse();
        assertThat(submit(restoredLocal, new GameCommand.CloseLocalDialogue()).status())
                .isEqualTo(CommandStatus.APPLIED);

        // COLONY_SURFACE in-menu save preserves surface screen and partial build count across fresh restore
        assertThat(submit(restoredLocal, new GameCommand.OpenColonySurface()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(restoredLocal, new GameCommand.PlaceFacility("housing", "amnesty.p5", 1, 20, false))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        int savedSurfaceCount = activeCampaign(restoredLocal).facilityCount();
        long savedSurfaceCredits = activeCampaign(restoredLocal).resources().credits();
        CommandOutcome surfaceSaved = submit(restoredLocal, new GameCommand.RequestSave(6, "surface-save"));
        assertThat(surfaceSaved.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);

        PlaySession surfaceReloaded = PlaySession.forRandomTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), 888L, storage, () -> 333L);
        submit(surfaceReloaded, new GameCommand.OpenEntryDisk());
        CommandOutcome surfaceLoaded = submit(surfaceReloaded, new GameCommand.LoadSave(new SaveSlot.ManualSlot(6)));
        assertThat(surfaceLoaded.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(surfaceLoaded.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
        assertThat(surfaceReloaded.campaignDiagnostics().orElseThrow().gameplayDraws())
                .isZero();
        assertThat(activeCampaign(surfaceReloaded).facilityCount()).isEqualTo(savedSurfaceCount);
        assertThat(activeCampaign(surfaceReloaded).resources().credits()).isEqualTo(savedSurfaceCredits);
    }

    @Test
    @DisplayName(
            "University courses preference enforces finished powered university requirement while civil state round-trips")
    void enforcesUniversityCoursesImprovementAndCivilReloadParity() {
        var storage = new InMemorySaveStorage();
        var univOn = ImprovementSelections.allOff().with(Improvement.UNIVERSITY_COURSES, true);
        PlaySession session = PlaySession.forSyntheticTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), univOn, 555L, storage);
        startCampaign(session);

        submit(session, new GameCommand.OpenPersonnel());
        submit(session, new GameCommand.HireCandidate("arwen-nielson"));
        // 0 universities at game start -> UNIVERSITY_COURSES ON refuses quote without spending RNG
        long drawsBefore = session.campaignDiagnostics().orElseThrow().gameplayDraws();
        CommandOutcome noUniv = submit(session, new GameCommand.RequestCourseQuote(StaffRole.BUILDER, 0));
        assertThat(noUniv.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws()).isEqualTo(drawsBefore);

        // Advance past midnight + tax/growth carries, save, reload in fresh session, verify next-hour parity
        submit(session, new GameCommand.ReturnToCommandRoom());
        advanceHours(session, 25);
        submit(session, new GameCommand.OpenCampaignDisk());
        submit(session, new GameCommand.RequestSave(4, "civil-save"));

        PlaySession copyA = PlaySession.forRandomTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), 1L, storage, () -> 999L);
        PlaySession copyB = PlaySession.forRandomTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), 2L, storage, () -> 999L);
        submit(copyA, new GameCommand.OpenEntryDisk());
        submit(copyB, new GameCommand.OpenEntryDisk());
        submit(copyA, new GameCommand.LoadSave(new SaveSlot.ManualSlot(4)));
        submit(copyB, new GameCommand.LoadSave(new SaveSlot.ManualSlot(4)));
        assertThat(activeCampaign(copyA)).isEqualTo(activeCampaign(copyB));

        advanceHours(copyA, 6);
        advanceHours(copyB, 6);
        assertThat(activeCampaign(copyA)).isEqualTo(activeCampaign(copyB));
    }

    @Test
    @DisplayName(
            "Fault after paid debit latches SESSION_FAULTED while expected insufficient funds stays healthy, and home collapse terminates cleanly")
    void verifiesPaidFaultRecoveryAndTerminalHomeLoss() {
        var storage = new InMemorySaveStorage();
        PlaySession session = PlaySession.forRandomTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), 2025L, storage, () -> 808L);
        submit(session, new GameCommand.OpenNewGameSetup());
        for (Improvement improvement : Improvement.values()) {
            submit(session, new GameCommand.SetImprovement(improvement, false));
        }
        submit(session, new GameCommand.AdvanceFromNewGameSetup());
        CommandOutcome started = submit(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        assertThat(started.status()).isEqualTo(CommandStatus.APPLIED);

        // Establish a verified prior save in slot 1
        assertThat(submit(session, new GameCommand.OpenCampaignDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.RequestSave(1, "baseline")).status())
                .isEqualTo(CommandStatus.APPLIED);

        // Expected insufficient-funds refusal leaves session healthy
        assertThat(submit(session, new GameCommand.OpenPersonnel()).status()).isEqualTo(CommandStatus.APPLIED);
        CommandOutcome expectedRefusal = submit(session, new GameCommand.HireCandidate("klaatoo"));
        assertThat(expectedRefusal.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(expectedRefusal.projection().health()).isEqualTo(SessionHealth.HEALTHY);

        // Injected internal failure after paid debit latches SESSION_FAULTED
        session.armTestFaultAfterPaidDebitForTesting();
        CommandOutcome faulted = submit(session, new GameCommand.HireCandidate("arwen-nielson"));
        assertThat(faulted.status()).isEqualTo(CommandStatus.SESSION_FAULTED);
        assertThat(faulted.projection().health()).isEqualTo(SessionHealth.SESSION_FAULTED);

        // Mutations refuse while faulted; validated prior-slot load recovers into a fresh healthy session
        assertThat(submit(session, new GameCommand.OpenColonySurface()).status())
                .isEqualTo(CommandStatus.SESSION_FAULTED);
        CommandOutcome recovered = submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
        assertThat(recovered.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(recovered.projection().health()).isEqualTo(SessionHealth.HEALTHY);
        assertThat(activeCampaign(session).resources().credits()).isEqualTo(120_000L);

        // Paid-debit fault injection also latches SESSION_FAULTED across course tuition payment and recovers cleanly
        PlaySession tuitionFaultSession = PlaySession.forRandomTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), 2025L, storage, () -> 808L);
        submit(tuitionFaultSession, new GameCommand.OpenEntryDisk());
        submit(tuitionFaultSession, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
        assertThat(submit(tuitionFaultSession, new GameCommand.OpenPersonnel()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(tuitionFaultSession, new GameCommand.HireCandidate("arwen-nielson"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(tuitionFaultSession, new GameCommand.RequestCourseQuote(StaffRole.BUILDER, 0))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        tuitionFaultSession.armTestFaultAfterPaidDebitForTesting();
        CommandOutcome tuitionFaulted = submit(tuitionFaultSession, new GameCommand.ConfirmCourseQuote());
        assertThat(tuitionFaulted.status()).isEqualTo(CommandStatus.SESSION_FAULTED);
        assertThat(tuitionFaulted.projection().health()).isEqualTo(SessionHealth.SESSION_FAULTED);
        assertThat(submit(tuitionFaultSession, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(tuitionFaultSession.gateway().readProjection().health()).isEqualTo(SessionHealth.HEALTHY);
        assertThat(activeCampaign(tuitionFaultSession).resources().credits()).isEqualTo(120_000L);

        // Trigger home colony collapse (demolish services + max tax -> pop < 1000), test fault vs orderly collapse
        assertThat(submit(session, new GameCommand.SetColonyTax("amnesty.p5", 7))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        for (var fac : activeCampaign(session).economy().facilities()) {
            if ("housing".equals(fac.typeId())
                    || "food-resources".equals(fac.typeId())
                    || "hospital".equals(fac.typeId())) {
                submit(session, new GameCommand.DemolishFacility(fac.facilityId(), "amnesty.p5"));
            }
        }
        // Advance until ColonyCollapsed notice appears
        boolean collapsedNoticeSeen = false;
        for (int h = 0; h < 600; h++) {
            submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            CommandOutcome step = submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
            PendingNoticeView pv = ((CampaignView.Active) step.projection().campaign()).pendingNotice();
            if (pv instanceof PendingNoticeView.CivilNotice cn && cn.homeLost()) {
                collapsedNoticeSeen = true;
                // Mid-home-loss fault latches SESSION_FAULTED and recovers cleanly via prior slot 1
                PlaySession faultSession = PlaySession.forRandomTesting(
                        CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), 2025L, storage, () -> 808L);
                submit(faultSession, new GameCommand.OpenEntryDisk());
                submit(faultSession, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
                assertThat(submit(faultSession, new GameCommand.SetColonyTax("amnesty.p5", 7))
                                .status())
                        .isEqualTo(CommandStatus.APPLIED);
                faultSession.armTestFaultMidHomeLossForTesting();
                for (var f : activeCampaign(faultSession).economy().facilities()) {
                    if ("housing".equals(f.typeId())
                            || "food-resources".equals(f.typeId())
                            || "hospital".equals(f.typeId())) {
                        submit(faultSession, new GameCommand.DemolishFacility(f.facilityId(), "amnesty.p5"));
                    }
                }
                CommandOutcome faultOut = null;
                for (int j = 0; j < 600; j++) {
                    submit(faultSession, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
                    faultOut = submit(faultSession, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                    if (faultOut.status() == CommandStatus.SESSION_FAULTED) {
                        break;
                    }
                    PendingNoticeView fpv =
                            ((CampaignView.Active) faultOut.projection().campaign()).pendingNotice();
                    if (!(fpv instanceof PendingNoticeView.None)) {
                        faultOut = submit(faultSession, new GameCommand.AcknowledgeNotice(noticeIdOf(fpv)));
                        if (faultOut.status() == CommandStatus.SESSION_FAULTED) {
                            break;
                        }
                    }
                }
                assertThat(faultOut).isNotNull();
                assertThat(faultOut.status()).isEqualTo(CommandStatus.SESSION_FAULTED);
                assertThat(submit(faultSession, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)))
                                .status())
                        .isEqualTo(CommandStatus.APPLIED);

                // Orderly collapse on original session settles earned treasury once and locks terminalHomeLoss
                CommandOutcome ackCollapsed = submit(session, new GameCommand.AcknowledgeNotice(cn.noticeId()));
                assertThat(ackCollapsed.status()).isEqualTo(CommandStatus.APPLIED);
                assertThat(activeCampaign(session).economy().terminalHomeLoss()).isTrue();
                assertThat(submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED))
                                .status())
                        .isEqualTo(CommandStatus.REJECTED);
                assertThat(submit(session, new GameCommand.HireCandidate("arwen-nielson"))
                                .status())
                        .isEqualTo(CommandStatus.REJECTED);
                break;
            } else if (pv
                    instanceof PendingNoticeView.DiscoveryPrompt(String id, String _, DiscoveryRoute _, String n)) {
                submit(session, new GameCommand.AcknowledgeDiscoveryNaming(id, n));
            } else if (!(pv instanceof PendingNoticeView.None)) {
                submit(session, new GameCommand.AcknowledgeNotice(noticeIdOf(pv)));
            }
        }
        assertThat(collapsedNoticeSeen).isTrue();
    }

    @Test
    @DisplayName(
            "Global discovery at deadline emits DiscoveryPrompt, defers RequestSave during naming, and settles renamed body once")
    void exercisesDiscoveryNamingPromptAndDeferredSave() {
        var storage = new InMemorySaveStorage();
        PlaySession session = PlaySession.forSyntheticTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), ImprovementSelections.allOff(), 4242L, storage);
        startCampaign(session);

        // Advance through Amnesty opening months to hit due Jade discovery (2928-04-01) cleanly
        boolean discovered = false;
        for (int h = 0; h < 6_000; h++) {
            submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            CommandOutcome out = submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
            PendingNoticeView pv = ((CampaignView.Active) out.projection().campaign()).pendingNotice();
            if (pv instanceof PendingNoticeView.DiscoveryPrompt(String id, String bodyId, DiscoveryRoute _, String _)) {
                discovered = true;
                // RequestSave during pending DiscoveryPrompt naming must defer
                CommandOutcome defSave = submit(session, new GameCommand.RequestSave(5, "naming-defer"));
                assertThat(defSave.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);

                // AcknowledgeDiscoveryNaming renames body, settles Treasury tail, and auto-completes pending save
                CommandOutcome named = submit(session, new GameCommand.AcknowledgeDiscoveryNaming(id, "Emerald Jade"));
                assertThat(named.status()).isEqualTo(CommandStatus.APPLIED);
                assertThat(named.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
                assertThat(activeCampaign(session).knownBodies())
                        .anyMatch(kb -> kb.bodyId().equals(bodyId) && "Emerald Jade".equals(kb.displayName()));
                break;
            } else if (!(pv instanceof PendingNoticeView.None)) {
                submit(session, new GameCommand.AcknowledgeNotice(noticeIdOf(pv)));
            }
        }
        assertThat(discovered).isTrue();
    }

    @Test
    @DisplayName(
            "Deploying miner droid on owned colony consumes stock once, enforces mine capacity, draws 0 RNG, and works via headless JSONL")
    void deployMinerDroidEnforcesCapacityStockZeroRngAndHeadlessParity() throws IOException {
        var storage = new InMemorySaveStorage();
        PlaySession session = PlaySession.forSyntheticTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), ImprovementSelections.allOff(), 4242L, storage);
        startCampaign(session);

        BodyEconomyView homeBefore =
                activeCampaign(session).economy().body("amnesty.p5").orElseThrow();
        int initialDroids = homeBefore.deployedDroids();
        int initialStock = activeCampaign(session).economy().homeItemStock().getOrDefault("miner-droid", 0);
        assertThat(initialDroids).isEqualTo(2);
        assertThat(initialStock).isEqualTo(1);

        // No mine capacity yet on synthetic home colony, and Apollo is unfounded -> both reject cleanly
        assertThat(submit(session, new GameCommand.DeployMinerDroid("amnesty.p5"))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);
        assertThat(submit(session, new GameCommand.DeployMinerDroid("amnesty.p5.m1"))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);

        // Hire Grade 3 Builder and place mines on amnesty.p5 up to capacity 3 (exceeding initialDroids=2), plus 1 extra
        assertThat(submit(session, new GameCommand.OpenPersonnel()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.HireCandidate("william-forbs"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.ReturnToCommandRoom()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenColonySurface()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.PlaceFacility("mine", "amnesty.p5", 1, 15, false))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.PlaceFacility("mine", "amnesty.p5", 5, 15, false))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        // With only 2 mines matching initialDroids=2, deployment still rejects on capacity
        assertThat(submit(session, new GameCommand.DeployMinerDroid("amnesty.p5"))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);
        assertThat(submit(session, new GameCommand.PlaceFacility("mine", "amnesty.p5", 9, 15, false))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.PlaceFacility("mine", "amnesty.p5", 13, 15, false))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);

        long drawsBefore = session.campaignDiagnostics().orElseThrow().gameplayDraws();
        var outWriter = new StringWriter();
        String jsonlInput = """
                {"command":"deployMinerDroid","bodyId":"amnesty.p5"}
                {"command":"deployMinerDroid","bodyId":""}
                """;
        int code = HeadlessCommandRunner.run(
                new BufferedReader(new StringReader(jsonlInput)), new PrintWriter(outWriter), session);
        assertThat(code).isZero();
        List<ParsedJsonObject> responses = parseLines(outWriter.toString());
        assertThat(responses).hasSize(2);
        assertThat(responses.get(0).requireString("status")).isEqualTo("APPLIED");
        assertThat(responses.get(1).requireString("status")).isEqualTo("REJECTED");

        BodyEconomyView homeAfter =
                activeCampaign(session).economy().body("amnesty.p5").orElseThrow();
        assertThat(homeAfter.deployedDroids()).isEqualTo(initialDroids + 1);
        assertThat(activeCampaign(session).economy().homeItemStock().getOrDefault("miner-droid", 0))
                .isEqualTo(initialStock - 1);
        assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws()).isEqualTo(drawsBefore);

        // Second deploy refuses because stock is now 0, while session stays healthy
        CommandOutcome depleted = submit(session, new GameCommand.DeployMinerDroid("amnesty.p5"));
        assertThat(depleted.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(depleted.projection().health()).isEqualTo(SessionHealth.HEALTHY);
        assertThat(activeCampaign(session)
                        .economy()
                        .body("amnesty.p5")
                        .orElseThrow()
                        .deployedDroids())
                .isEqualTo(initialDroids + 1);
    }

    @Test
    @DisplayName(
            "Retained course quote under UNIVERSITY_COURSES still confirms after the last finished university is demolished")
    void retainedCourseQuoteConfirmsAfterLastUniversityDemolishedUnderUniversityCourses() {
        var storage = new InMemorySaveStorage();
        var univOn = ImprovementSelections.allOff().with(Improvement.UNIVERSITY_COURSES, true);
        PlaySession session = PlaySession.forSyntheticTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), univOn, 6543L, storage);
        startCampaign(session);

        assertThat(submit(session, new GameCommand.OpenPersonnel()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.HireCandidate("arwen-nielson"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);

        // Build power and a university on amnesty.p5, then finish both so UNIVERSITY_COURSES quote succeeds.
        assertThat(submit(session, new GameCommand.OpenColonySurface()).status())
                .isEqualTo(CommandStatus.APPLIED);
        placeFirstLegalFacility(session, "nuclear-generator");
        assertThat(submit(session, new GameCommand.ReturnToCommandRoom()).status())
                .isEqualTo(CommandStatus.APPLIED);
        advanceUntilFacilityFinishedAndPowered(session, "nuclear-generator");

        assertThat(submit(session, new GameCommand.OpenColonySurface()).status())
                .isEqualTo(CommandStatus.APPLIED);
        placeFirstLegalFacility(session, "university");
        assertThat(submit(session, new GameCommand.ReturnToCommandRoom()).status())
                .isEqualTo(CommandStatus.APPLIED);
        String universityId = advanceUntilFacilityFinishedAndPowered(session, "university");

        // Request and retain the tuition quote while the university is finished and powered.
        assertThat(submit(session, new GameCommand.OpenPersonnel()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.RequestCourseQuote(StaffRole.BUILDER, 0))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        var quoted = (PersonnelView.ActiveCourseQuoteView.Quoted)
                activeCampaign(session).economy().personnel().activeQuote();

        // Demolish the last university between quote and confirmation (0 universities remain).
        assertThat(submit(session, new GameCommand.ReturnToCommandRoom()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenColonySurface()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.DemolishFacility(universityId, "amnesty.p5"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(activeCampaign(session).economy().facilities().stream()
                        .filter(f -> "university".equals(f.typeId()))
                        .count())
                .isZero();

        // Confirmation validates against the retained quote, hired/not-away status, and available credits only.
        assertThat(submit(session, new GameCommand.ReturnToCommandRoom()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenPersonnel()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(activeCampaign(session).economy().diplomacy().interaction())
                .isInstanceOf(ActiveInteractionView.None.class);
        assertThat(activeCampaign(session).economy().personnel().activeQuote()).isEqualTo(quoted);
        long creditsBeforeConfirm = activeCampaign(session).resources().credits();
        assertThat(submit(session, new GameCommand.ConfirmCourseQuote()).status())
                .isEqualTo(CommandStatus.APPLIED);
        CampaignView.Active afterConfirm = activeCampaign(session);
        assertThat(afterConfirm.resources().credits()).isEqualTo(creditsBeforeConfirm - quoted.price());
        assertThat(afterConfirm.economy().personnel().activeQuote())
                .isInstanceOf(PersonnelView.ActiveCourseQuoteView.None.class);
        assertThat(afterConfirm.economy().personnel().courses())
                .singleElement()
                .satisfies(slot -> assertThat(slot.role()).isEqualTo(StaffRole.BUILDER));
    }

    private static void placeFirstLegalFacility(PlaySession session, String typeId) {
        for (int row = 1; row <= 24; row++) {
            for (int col = 1; col <= 24; col++) {
                CommandOutcome outcome =
                        submit(session, new GameCommand.PlaceFacility(typeId, "amnesty.p5", col, row, false));
                if (outcome.status() == CommandStatus.APPLIED) {
                    return;
                }
            }
        }
        throw new AssertionError("No legal tile found on amnesty.p5 for " + typeId);
    }

    private static String advanceUntilFacilityFinishedAndPowered(PlaySession session, String typeId) {
        for (int hour = 0; hour < 200; hour++) {
            String found = activeCampaign(session).economy().facilities().stream()
                    .filter(f -> "amnesty.p5".equals(f.bodyId())
                            && typeId.equals(f.typeId())
                            && f.remainingWork() == 0
                            && f.powered())
                    .map(FacilityView::facilityId)
                    .findFirst()
                    .orElse("");
            if (!found.isEmpty()) {
                return found;
            }
            advanceHours(session, 1);
        }
        throw new AssertionError("Facility did not finish and power within 200 hours: " + typeId);
    }

    private static void startCampaign(PlaySession session) {
        submit(session, new GameCommand.OpenNewGameSetup());
        submit(session, new GameCommand.AdvanceFromNewGameSetup());
        CommandOutcome started = submit(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        assertThat(started.status()).isEqualTo(CommandStatus.APPLIED);
    }

    private static void advanceHours(PlaySession session, int targetHours) {
        int elapsed = 0;
        int guard = 0;
        while (elapsed < targetHours && guard++ < targetHours * 25) {
            submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            CommandOutcome out = submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
            assertThat(out.status()).isEqualTo(CommandStatus.APPLIED);
            if (out.projection().campaign() instanceof CampaignView.Active active) {
                elapsed += active.lastCommandElapsedHours();
                if (active.pendingNotice()
                        instanceof
                        PendingNoticeView.DiscoveryPrompt(String id, String _, DiscoveryRoute _, String name)) {
                    submit(session, new GameCommand.AcknowledgeDiscoveryNaming(id, name));
                } else if (!(active.pendingNotice() instanceof PendingNoticeView.None)) {
                    submit(session, new GameCommand.AcknowledgeNotice(noticeIdOf(active.pendingNotice())));
                }
            }
        }
        assertThat(elapsed).isGreaterThanOrEqualTo(targetHours);
    }

    private static String noticeIdOf(PendingNoticeView view) {
        return switch (view) {
            case PendingNoticeView.None() -> throw new IllegalStateException("Expected blocking notice");
            case PendingNoticeView.IdeaReady(String id, String _) -> id;
            case PendingNoticeView.CourseCompleted(String id, StaffRole _) -> id;
            case PendingNoticeView.CivilNotice(String id, String _, String _, LocalisedText _, boolean _) -> id;
            case PendingNoticeView.DiscoveryPrompt(String id, String _, DiscoveryRoute _, String _) -> id;
            case PendingNoticeView.LocalJobReturned(String id, String _, LocalisedText _) -> id;
            case PendingNoticeView.ResearchCompleted(String id, String _) -> id;
            case PendingNoticeView.ResearchAdvisory(String id, String _, int _) -> id;
            case PendingNoticeView.MoonExploration(String id, String _, boolean _, String _) -> id;
            case PendingNoticeView.ReconNotice(String id, String _, String _, LocalisedText _, String _) -> id;
            case PendingNoticeView.SatelliteTheft(String id, LocalisedText _) -> id;
            case PendingNoticeView.FirstContact(
                    String id,
                    String _,
                    LocalisedText _,
                    String _,
                    String _,
                    LocalisedText _) -> id;
            case PendingNoticeView.StoryMessageLine(String id, int _, String _) -> id;
            case PendingNoticeView.ColonyFounded(String id, String _, String _) -> id;
            case PendingNoticeView.CampaignAlert(String id, String _, String _, String _, LocalisedText _) -> id;
        };
    }

    private static CampaignView.Active activeCampaign(PlaySession session) {
        SessionProjection projection = session.gateway().readProjection();
        return (CampaignView.Active) projection.campaign();
    }

    private static CommandOutcome submit(PlaySession session, GameCommand command) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
    }

    private static List<ParsedJsonObject> parseLines(String stdout) {
        var result = new ArrayList<ParsedJsonObject>();
        for (String line : stdout.split("\\R")) {
            if (!line.isBlank()) {
                result.add(StrictJson.parseObject(line, JsonBudget.COMMAND_RESPONSE, NullPolicy.ALLOW_FIELD_NULLS));
            }
        }
        return result;
    }
}
