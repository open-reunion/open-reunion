package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.headless.CampaignLandmark;
import org.openreunion.headless.CampaignPlaythroughPolicy;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NativeSaveCodec;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.MessageLogEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class EndToEndCampaignPlaythroughTest {
    private static final String JADE = "amnesty.p7";
    private static final String JAANOSIAN = "jaanosian";
    private static final String HOME = "amnesty.p5";
    private static final int BUDGET = 30_000;
    private static final long SEED = 808L;
    private static final long LOAD_ENTROPY = 404L;
    private static final MediaRecipe RECIPE = MediaManifestLoader.loadDefault();

    @Test
    @DisplayName(
            "Ordinary Hero One New Game reaches Jade, researches the Communicator, loans and recovers the Developer, buys the alien device, answers distress in Talk 4, reloads at settled and in-interaction boundaries and exits with landmark parity on Floppy and English CD and a resource-free control")
    void fundedNewGameThroughAlienDeviceAndExit(@TempDir Path temp) {
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var roots = MediaEditionSupport.mediaRoots();
        var report = PlaythroughSuiteRunner.run(
                List.of(scenario(PlaythroughMediaMode.SYNTHETIC), scenario(PlaythroughMediaMode.DUAL_EDITION)),
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                temp,
                roots);

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        long expectedPasses = MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION) ? 2 : 1;
        assertThat(report.passedCount()).isEqualTo(expectedPasses);
        assertThat(report.skippedCount()).isEqualTo(2 - expectedPasses);
    }

    private static PlaythroughScenario scenario(PlaythroughMediaMode mode) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "natural-campaign-" + mode.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public String description() {
                return "natural-new-game / forward-natural through the alien device purchase, "
                        + CampaignPlaythroughPolicy.POLICY_ID + ", with in-run save-differential checkpoints";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return mode;
            }

            @Override
            public long seed() {
                return SEED;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
                if (context.mediaBinding() instanceof MediaBinding.DualDirectories dual) {
                    var floppy = new Journey(edition(context, dual.floppyRoot(), PlaythroughMediaMode.FLOPPY));
                    var cd = new Journey(edition(context, dual.englishCdRoot(), PlaythroughMediaMode.ENGLISH_CD));
                    floppy.play();
                    cd.play();
                    assertThat(cd.observations)
                            .usingRecursiveComparison()
                            .ignoringFieldsMatchingRegexes(
                                    ".*(sessionId|mediaState|campaignId|lastCommandElapsedHours|saveRequestStatus)")
                            .isEqualTo(floppy.observations);
                    return PlaythroughScenarioResult.verifiedVictory(
                            this,
                            floppy.steps + cd.steps,
                            floppy.checkpoints + cd.checkpoints,
                            "Both editions settled all thirteen landmarks and matched public observations");
                }
                var synthetic = new Journey(context);
                synthetic.play();
                return PlaythroughScenarioResult.verifiedVictory(
                        this,
                        synthetic.steps,
                        synthetic.checkpoints,
                        "Resource-free campaign settled all thirteen landmarks");
            }
        };
    }

    private static PlaythroughScenarioContext edition(
            PlaythroughScenarioContext context, Path root, PlaythroughMediaMode mode) {
        var work = context.createIsolatedDir(mode.name());
        return new PlaythroughScenarioContext(
                context.catalogue(),
                context.seed(),
                work,
                work.resolve("saves"),
                new MediaBinding.AdmittedDirectory(root, mode));
    }

    private static final class Journey {
        private final PlaythroughScenarioContext context;
        private final InMemorySaveStorage storage;
        private final PlaySession session;
        private final CampaignPlaythroughPolicy policy = new CampaignPlaythroughPolicy();
        private final List<SessionProjection> observations = new ArrayList<>();
        private int steps;
        private int checkpoints;

        Journey(PlaythroughScenarioContext context) {
            this.context = context;
            storage = new InMemorySaveStorage();
            if (context.mediaBinding() instanceof MediaBinding.Synthetic) {
                session = context.createSyntheticLoadSession(SEED, storage, () -> LOAD_ENTROPY);
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenNewGameSetup());
                for (Improvement improvement : Improvement.values()) {
                    CampaignPlaythroughStages.apply(session, new GameCommand.SetImprovement(improvement, false));
                }
                CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToEntryMenu());
            } else {
                session = context.createMediaSession(
                        ImprovementSelections.allOff(), RECIPE, SEED, storage, () -> LOAD_ENTROPY);
            }
        }

        void play() {
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            assertThat(projection().campaignCreated()).isFalse();
            pause(CampaignLandmark.FIRST_HOUR, a -> a.elapsedHours() == 0);
            assertThat(active().resources().credits()).isEqualTo(120_000);
            reach(CampaignLandmark.FIRST_HOUR);
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(projection().campaignCreated()).isTrue();
            assertThat(projection().improvementSelections()).isEqualTo(ImprovementSelections.allOff());
            assertThat(active().hero()).isEqualTo(HeroId.HERO_ONE);
            assertThat(active().elapsedHours()).isEqualTo(1);
            assertThat(active().economy().fleets().playerFleets()).isEmpty();
            assertThat(active().economy().homeItemStock()).doesNotContainKeys("satellite", "transfer-ship");
            assertThat(active().knownBodies()).noneMatch(body -> JADE.equals(body.bodyId()));

            reach(CampaignLandmark.PAID_HOME_ECONOMY);
            assertThat(active().economy().personnel().appointments().values())
                    .contains("thomas-dempsey", "bruce-jordan", "arwen-nielson");
            assertThat(active().resources().credits()).isLessThan(120_000);
            assertThat(active().economy().body(HOME).orElseThrow().deployedDroids())
                    .isEqualTo(3);
            assertThat(active().economy().facilities())
                    .anyMatch(f -> HOME.equals(f.bodyId()) && "mine".equals(f.typeId()))
                    .anyMatch(f -> HOME.equals(f.bodyId()) && "observatory".equals(f.typeId()) && f.powered());

            reach(CampaignLandmark.APOLLO_SURVEY);
            assertThat(CampaignPlaythroughStages.findKnownBody(active(), "amnesty.p5.m1")
                            .infoLevel())
                    .isGreaterThanOrEqualTo(10);
            assertThat(active().economy().recon().bodySatellites()).containsKey("amnesty.p5.m1");
            assertThat(CampaignPlaythroughStages.findResearch(active(), "satellite")
                            .knowledge())
                    .isEqualTo(ResearchKnowledge.DONE);

            verifyMinerStationAdvisory();
            reach(CampaignLandmark.LOCAL_FLIGHT_READY);
            assertThat(CampaignPlaythroughStages.findResearch(active(), "transfer-ship")
                            .knowledge())
                    .isEqualTo(ResearchKnowledge.DONE);
            assertThat(active().economy().homeItemStock()).containsEntry("transfer-ship", 1);

            pause(
                    CampaignLandmark.JADE_DISCOVERED,
                    a -> a.pendingNotice() instanceof PendingNoticeView.DiscoveryPrompt p && JADE.equals(p.bodyId()));
            assertThat(active().pendingNotice())
                    .isInstanceOfSatisfying(
                            PendingNoticeView.DiscoveryPrompt.class,
                            prompt -> assertThat(prompt.route()).isEqualTo(DiscoveryRoute.OBSERVATORY));
            reach(CampaignLandmark.JADE_DISCOVERED);
            assertPreContactJade(active());

            verifyPreTravelCheckpoints();
            verifyArrivalNotices();
            verifyInspection();
            verifyPostContactCheckpoint();
            verifyDiplomacyPrefix();
            verifyDistressAndAnswer();

            reach(CampaignLandmark.CLEAN_EXIT);
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
        }

        private void verifyMinerStationAdvisory() {
            pause(
                    CampaignLandmark.LOCAL_FLIGHT_READY,
                    a -> a.pendingNotice() instanceof PendingNoticeView.ResearchCompleted n
                            && "miner-station".equals(n.inventionId()));
            var completion = (PendingNoticeView.ResearchCompleted) active().pendingNotice();
            apply(new GameCommand.AcknowledgeNotice(completion.noticeId()));
            assertThat(active().pendingNotice())
                    .isInstanceOfSatisfying(PendingNoticeView.ResearchAdvisory.class, advisory -> {
                        assertThat(advisory.inventionId()).isEqualTo("miner-station");
                        assertThat(advisory.messageLine()).isEqualTo(3);
                        assertNoLineThree();
                        assertThat(CampaignPlaythroughStages.findResearch(active(), "transfer-ship")
                                        .knowledge())
                                .isEqualTo(ResearchKnowledge.UNKNOWN);
                    });
            observations.add(projection());
            apply(new GameCommand.AcknowledgeNotice(
                    ((PendingNoticeView.ResearchAdvisory) active().pendingNotice()).noticeId()));
            assertNoLineThree();
        }

        private void assertNoLineThree() {
            assertThat(active().economy().messages()).noneMatch(m -> line(m, 3));
        }

        private void verifyPreTravelCheckpoints() {
            checkpoint(1, "jade-pre-launch")
                    .boundary(a -> {
                        assertPreContactJade(a);
                        assertThat(a.economy().fleets().playerFleets()).isEmpty();
                    })
                    .matchedContinuation((reference, restored) -> {
                        advanceToHomeOrbit(reference);
                        advanceToHomeOrbit(restored);
                        assertCampaignParity(reference, restored);
                    })
                    .freshEntropy(restored -> {
                        var beforeLaunch = CampaignPlaythroughStages.activeCampaign(restored);
                        assertPreContactJade(beforeLaunch);
                        assertThat(beforeLaunch.economy().fleets().playerFleets())
                                .isEmpty();
                        var result = new CampaignPlaythroughPolicy()
                                .advanceTo(restored, CampaignLandmark.JADE_FIRST_CONTACT, BUDGET);
                        assertThat(result.stopped()).as(result.detail()).isTrue();
                        var afterArrival = CampaignPlaythroughStages.activeCampaign(restored);
                        assertThat(CampaignPlaythroughStages.findKnownBody(afterArrival, JADE)
                                        .visited())
                                .isTrue();
                        assertThat(afterArrival.economy().diplomacy().contactedFactions())
                                .singleElement()
                                .satisfies(faction -> {
                                    assertThat(faction.factionId()).isEqualTo(JAANOSIAN);
                                    assertThat(faction.relation()).isEqualTo(FactionRelation.NEUTRAL);
                                });
                        assertThat(restored.campaignDiagnostics().orElseThrow().sampledDeadline())
                                .isEqualTo(6141);
                    })
                    .verify();

            // Retain the former checkpoint at the launch-complete boundary as a second Slot 1 capture.
            checkpoint(1, "jade-pre-move")
                    .boundary(a -> {
                        assertPreContactJade(a);
                        assertThat(a.economy().fleets().playerFleets())
                                .singleElement()
                                .satisfies(f -> {
                                    assertThat(f.status()).isEqualTo(FleetStatus.ORBITING);
                                    assertThat(f.targetBodyId()).isEqualTo(HOME);
                                    assertThat(f.hasFlightCapableShip()).isTrue();
                                });
                    })
                    .matchedContinuation((reference, restored) -> {
                        advanceEnRoute(reference);
                        advanceEnRoute(restored);
                        assertCampaignParity(reference, restored);
                        assertThat(restored.campaignDiagnostics().orElseThrow().sampledDeadline())
                                .isEqualTo(reference
                                        .campaignDiagnostics()
                                        .orElseThrow()
                                        .sampledDeadline());
                    })
                    .verify();
        }

        private void verifyArrivalNotices() {
            pause(
                    CampaignLandmark.JADE_FIRST_CONTACT,
                    a -> a.pendingNotice() instanceof PendingNoticeView.MoonExploration);
            var moon = (PendingNoticeView.MoonExploration) active().pendingNotice();
            assertThat(moon.bodyId()).isEqualTo(JADE);
            assertThat(moon.byCarrier()).isFalse();
            assertBlockedAndDefer("moon-exploration");
            apply(new GameCommand.AcknowledgeNotice(moon.noticeId()));

            assertThat(active().pendingNotice()).isInstanceOf(PendingNoticeView.FirstContact.class);
            var contact = (PendingNoticeView.FirstContact) active().pendingNotice();
            assertThat(contact.factionId()).isEqualTo(JAANOSIAN);
            assertThat(contact.factionName()).isEqualTo(LocalisedText.of(TextKey.FACTION_PLURAL_JAANOSIAN));
            assertThat(contact.systemName()).isEqualTo("Amnesty");
            assertThat(contact.bodyId()).isEqualTo(JADE);
            assertThat(active().economy().diplomacy().contactedFactions()).isEmpty();
            assertThat(session.campaignDiagnostics()
                            .orElseThrow()
                            .strategic()
                            .politics()
                            .factions())
                    .filteredOn(f -> JAANOSIAN.equals(f.id().value()))
                    .singleElement()
                    .satisfies(f -> assertThat(f.relation()).isEqualTo(FactionRelation.UNCONTACTED));
            renewDeferredSave("moon-exploration");
            assertBlockedAndDefer("first-contact");
            reject(new GameCommand.AcknowledgeNotice(moon.noticeId()), RejectionReason.INVALID_TARGET);
            apply(new GameCommand.AcknowledgeNotice(contact.noticeId()));

            assertThat(active().pendingNotice()).isInstanceOf(PendingNoticeView.StoryMessageLine.class);
            var language = (PendingNoticeView.StoryMessageLine) active().pendingNotice();
            assertThat(language.lineNumber()).isEqualTo(5);
            assertThat(language.subjectId()).isEqualTo(JAANOSIAN);
            assertThat(active().economy().diplomacy().contactedFactions())
                    .singleElement()
                    .satisfies(f -> {
                        assertThat(f.factionId()).isEqualTo(JAANOSIAN);
                        assertThat(f.relation()).isEqualTo(FactionRelation.NEUTRAL);
                        assertThat(f.alive()).isTrue();
                    });
            assertUntranslated();
            var clocks = session.campaignDiagnostics()
                    .orElseThrow()
                    .strategic()
                    .economy()
                    .storyClocks();
            assertThat(clocks.jaanosianMeeting1Timer()).isZero();
            assertThat(clocks.jaanosianMeeting2Timer()).isZero();
            // Opening pressure is already running before contact-specific deadlines are armed.
            assertThat(clocks.jaanosianSosTimer()).isEqualTo(6141 - active().elapsedHours());
            assertThat(clocks.jaanosianFallTimer()).isZero();
            renewDeferredSave("first-contact");
            assertBlockedAndDefer("language");
            apply(new GameCommand.AcknowledgeNotice(language.noticeId()));

            assertThat(projection().saveRequestStatus())
                    .isInstanceOfSatisfying(SaveRequestStatus.Written.class, written -> {
                        assertThat(written.slotIndex()).isEqualTo(2);
                        assertThat(written.requestId()).isEqualTo("language");
                    });
            var snapshot = NativeSaveCodec.decode(
                            storage.rawBytes(new SaveSlot.ManualSlot(2)).orElseThrow(), context.catalogue())
                    .snapshot();
            assertThat(snapshot.inventions())
                    .filteredOn(entry -> "communicator".equals(entry.id().value()))
                    .singleElement()
                    .satisfies(entry -> assertThat(entry.ideaHours()).isPositive());
            reject(new GameCommand.AcknowledgeNotice(language.noticeId()), RejectionReason.WRONG_PHASE);
            reach(CampaignLandmark.JADE_FIRST_CONTACT);
            assertThat(active().pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
            assertThat(fleet().status()).isEqualTo(FleetStatus.ORBITING);
            assertThat(fleet().targetBodyId()).isEqualTo(JADE);
            assertUntranslated();
            assertThat(CampaignPlaythroughStages.findKnownBody(active(), JADE).visited())
                    .isTrue();

            var diagnostics = session.campaignDiagnostics().orElseThrow();
            assertThat(diagnostics.sampledDeadline()).isEqualTo(6141);
            var initialised = diagnostics.strategic().economy().storyClocks();
            int first = initialised.jaanosianMeeting1Timer();
            int second = initialised.jaanosianMeeting2Timer();
            int sos = initialised.jaanosianSosTimer();
            assertThat(first).isBetween(650, 719);
            assertThat(second - first).isBetween(720, 769);
            assertThat(sos - second).isBetween(1220, 1319);
            assertThat(initialised.jaanosianFallTimer() - sos).isBetween(100, 119);
        }

        private void renewDeferredSave(String previousRequest) {
            assertThat(projection().saveRequestStatus())
                    .isInstanceOfSatisfying(
                            SaveRequestStatus.Deferred.class,
                            deferred -> assertThat(deferred.requestId()).isEqualTo(previousRequest));
            reject(new GameCommand.RequestSave(2, "concurrent-request"), RejectionReason.SAVE_PENDING);
            assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isFalse();
            apply(new GameCommand.CancelSave(previousRequest));
        }

        private void assertBlockedAndDefer(String requestId) {
            observations.add(projection());
            reject(new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED), RejectionReason.WRONG_PHASE);
            reject(new GameCommand.AdvanceOpportunity(Phase.WAITING), RejectionReason.WRONG_PHASE);
            apply(new GameCommand.RequestSave(2, requestId));
            assertThat(projection().saveRequestStatus())
                    .isInstanceOfSatisfying(SaveRequestStatus.Deferred.class, deferred -> {
                        assertThat(deferred.requestId()).isEqualTo(requestId);
                        assertThat(deferred.slotIndex()).isEqualTo(2);
                    });
            assertThat(storage.hasSlot(new SaveSlot.ManualSlot(2))).isFalse();
        }

        private void assertUntranslated() {
            assertThat(CampaignPlaythroughStages.findResearch(active(), "communicator")
                            .knowledge())
                    .isEqualTo(ResearchKnowledge.UNKNOWN);
        }

        private void verifyInspection() {
            var inspecting = CampaignLandmark.JADE_POST_CONTACT_INSPECTED;
            pause(inspecting, _ -> fleet().status() == FleetStatus.DOCKED);
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);
            assertThat(active().economy().body(JADE).orElseThrow().cockpitRestrictedArea())
                    .isFalse();
            pause(inspecting, _ -> projection().activeScreen() == NavigationScreen.STAR_MAP);
            assertThat(fleet().status()).isEqualTo(FleetStatus.ORBITING);
            assertThat(active().economy().diplomacy().visibleForeignFleets())
                    .anyMatch(f -> JAANOSIAN.equals(f.factionId())
                            && f.factionOrdinal() == 2
                            && f.forceNumber() == 1
                            && JADE.equals(f.bodyId()));
            String foreignFleetId =
                    session.campaignDiagnostics().orElseThrow().strategic().forces().foreignForces().stream()
                            .filter(f -> JAANOSIAN.equals(f.id().ownerScope()))
                            .findFirst()
                            .orElseThrow()
                            .id()
                            .toString();
            reject(new GameCommand.SelectFleetGroup(foreignFleetId), RejectionReason.INVALID_TARGET);
            apply(new GameCommand.OpenFleetControl());
            apply(new GameCommand.OpenDestinationPicker());
            reject(new GameCommand.OrderFleetMove(foreignFleetId, HOME), RejectionReason.INVALID_TARGET);
            apply(new GameCommand.CancelDestinationPicker());
            apply(new GameCommand.OpenStarMap());

            pause(inspecting, _ -> projection().activeScreen() == NavigationScreen.COLONY_SURFACE);
            assertThat(active().economy().selectedBodyId()).isEqualTo(JADE);
            assertThat(CampaignPlaythroughStages.findKnownBody(active(), JADE).infoLevel())
                    .isLessThan(30);
            assertColonisable("amnesty.p7.m4", "icy", true);
            assertColonisable("amnesty.p7.m8", "desert", true);
            assertColonisable("amnesty.p5.m1", "desert", true);
            assertColonisable("amnesty.p6", "swampy", false);
            var body = active().economy().body(JADE).orElseThrow();
            assertThat(body.ownedByPlayer()).isFalse();
            assertThat(body.hasAlienSurfaceOverlay()).isTrue();
            assertThat(body.alienColonyVisible()).isFalse();
            assertThat(body.alienMinerStationVisible()).isFalse();
            assertThat(body.visibleOwnerOrdinal()).isZero();
            assertThat(body.visibleOwnerDisplayName()).isEqualTo(LocalisedText.NONE);
            assertThat(body.starMapOwnerFlag()).isZero();
            assertThat(body.visibleAlienGarrison()).isEmpty();

            pause(inspecting, _ -> projection().activeScreen() == NavigationScreen.COLONY_INFO);
            assertThat(active().economy().selectedBodyId()).isEqualTo(JADE);
            assertThat(active().economy().body(JADE)).contains(body);
            pause(inspecting, _ -> projection().activeScreen() == NavigationScreen.SHIP_INFO);
            PlayerFleetView selected = fleet();
            assertThat(active().economy().fleets().selectedMobileFleetId()).isEqualTo(selected.id());
            assertThat(selected.targetBodyId()).isEqualTo(JADE);
            assertThat(selected.status()).isEqualTo(FleetStatus.ORBITING);
            reach(inspecting);
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.MESSAGES_LOG);
            assertThat(active().economy().messages().stream()
                            .filter(m -> ("FLEET_ARRIVED".equals(m.kind()) || "FIRST_CONTACT".equals(m.kind()))
                                            && JADE.equals(m.bodyId())
                                    || line(m, 5) && JAANOSIAN.equals(m.subjectId()))
                            .map(MessageLogEntryView::kind))
                    .containsExactly("FLEET_ARRIVED", "FIRST_CONTACT", "MESSAGE_LINE");
        }

        private void assertColonisable(String bodyId, String surface, boolean colonisable) {
            var definition = context.catalogue().bodyByTaggedKey(bodyId);
            assertThat(definition.surfaceProfile().value()).isEqualTo(surface);
            assertThat(context.catalogue()
                            .surfaceProfile(definition.surfaceProfile())
                            .colonisable())
                    .isEqualTo(colonisable);
        }

        private void verifyPostContactCheckpoint() {
            int hour = active().elapsedHours();
            int deadline = session.campaignDiagnostics().orElseThrow().sampledDeadline();
            apply(new GameCommand.ReturnToCommandRoom());
            var saved = active();
            assertThat(saved.pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
            long capturedEntropy = session.campaignDiagnostics().orElseThrow().randomState();
            assertThat(capturedEntropy).isNotEqualTo(LOAD_ENTROPY);
            checkpoint(2, "jade-post-contact")
                    .matchedContinuation((reference, restored) -> {
                        verifyQuietResume(reference, hour, deadline);
                        verifyQuietResume(restored, hour, deadline);
                        assertCampaignParity(reference, restored);
                    })
                    .freshEntropy(restored -> verifyQuietResume(restored, hour, deadline))
                    .verify();
            apply(new GameCommand.OpenCampaignDisk());
            apply(new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
            assertThat(session.campaignDiagnostics().orElseThrow().randomState())
                    .isEqualTo(LOAD_ENTROPY);
            assertThat(active())
                    .usingRecursiveComparison()
                    .ignoringFields(
                            "lastCommandElapsedHours",
                            "economy.research.commandRoomHologramCue",
                            "economy.research.commandRoomHologramVecOrdinal")
                    .isEqualTo(saved);
            verifyQuietResume(session, hour, deadline);
        }

        private void verifyDiplomacyPrefix() {
            int contactHour = active().elapsedHours();
            reach(CampaignLandmark.COMMUNICATOR_RESEARCHED);
            assertThat(active().elapsedHours()).isGreaterThan(contactHour);
            assertThat(research("communicator")).isEqualTo(ResearchKnowledge.DONE);
            assertThat(research("trade-ship")).isEqualTo(ResearchKnowledge.UNKNOWN);
            assertThat(active().economy().research().developerAvailable()).isTrue();
            assertThat(active().economy().diplomacy().interaction()).isInstanceOf(ActiveInteractionView.None.class);

            var settled = policy.copy();
            checkpoint(1, "communicator-researched")
                    .matchedContinuation((reference, restored) -> {
                        drive(policy, reference, CampaignLandmark.DEVELOPER_LOANED, a -> isTalk(a, 2, 1, false));
                        drive(settled, restored, CampaignLandmark.DEVELOPER_LOANED, a -> isTalk(a, 2, 1, false));
                        assertCampaignParity(reference, restored);
                    })
                    .verify();
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(active().elapsedHours() - contactHour).isBetween(650, 719);
            assertThat(active().economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(2, 1, List.of(1), false, 0, 0));

            var offer = policy.copy();
            checkpoint(2, "loan-offer-choice-ready")
                    .inInteraction()
                    .matchedContinuation((reference, restored) -> {
                        drive(policy, reference, CampaignLandmark.DEVELOPER_LOANED, a -> isTalk(a, 2, 4, true));
                        drive(offer, restored, CampaignLandmark.DEVELOPER_LOANED, a -> isTalk(a, 2, 4, true));
                        assertCampaignParity(reference, restored);
                    })
                    .verify();
            assertThat(savedInteraction(2)).isEqualTo(new SettledInteraction.AlienTalk(2, 1, false, 0, 0, 0));
            assertThat(active().economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(2, 4, List.of(4, 5), true, 5, 0));

            var accepted = policy.copy();
            checkpoint(3, "loan-accepted-reply")
                    .inInteraction()
                    .matchedContinuation((reference, restored) -> {
                        drive(policy, reference, CampaignLandmark.DEVELOPER_LOANED, _ -> false);
                        drive(accepted, restored, CampaignLandmark.DEVELOPER_LOANED, _ -> false);
                        assertCampaignParity(reference, restored);
                    })
                    .verify();
            assertThat(savedInteraction(3)).isEqualTo(new SettledInteraction.AlienTalk(2, 4, true, 4, 5, 0));
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(active().economy().research().developerAvailable()).isFalse();
            assertThat(research("trade-ship")).isEqualTo(ResearchKnowledge.UNKNOWN);
            assertThat(active().economy().homeItemStock()).doesNotContainKey("trade-ship");

            var away = policy.copy();
            checkpoint(1, "developer-away")
                    .matchedContinuation((reference, restored) -> {
                        drive(policy, reference, CampaignLandmark.TRADE_SHIP_GRANTED, a -> isLine(a, 8));
                        drive(away, restored, CampaignLandmark.TRADE_SHIP_GRANTED, a -> isLine(a, 8));
                        assertThat(research(reference, "trade-ship")).isEqualTo(ResearchKnowledge.UNKNOWN);
                        assertThat(research(restored, "trade-ship")).isEqualTo(ResearchKnowledge.UNKNOWN);
                        drive(policy, reference, CampaignLandmark.TRADE_SHIP_GRANTED, _ -> false);
                        drive(away, restored, CampaignLandmark.TRADE_SHIP_GRANTED, _ -> false);
                        assertCampaignParity(reference, restored);
                        // The cue counter is a non-persisted presentation edge trigger, so only its effect is compared.
                        for (var branch : List.of(reference, restored)) {
                            var research = CampaignPlaythroughStages.activeCampaign(branch)
                                    .economy()
                                    .research();
                            assertThat(research.commandRoomHologramCue()).isPositive();
                            assertThat(research.commandRoomHologramVecOrdinal()).isEqualTo(9);
                        }
                    })
                    .verify();
            assertThat(research("trade-ship")).isEqualTo(ResearchKnowledge.DONE);
            assertThat(active().economy().research().developerAvailable()).isTrue();
            assertThat(active().economy().homeItemStock()).doesNotContainKey("trade-ship");
            assertThat(active().economy().research().commandRoomHologramCue()).isPositive();

            drive(policy, session, CampaignLandmark.ALIEN_DEVICE_PURCHASED, a -> isLine(a, 9));
            drive(policy, session, CampaignLandmark.ALIEN_DEVICE_PURCHASED, a -> isTalk(a, 3, 4, false));
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(active().elapsedHours() - contactHour).isBetween(1370, 1490);
            assertThat(active().economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(3, 4, List.of(6, 7), false, 0, 0));
            long creditsAtOffer = active().resources().credits();

            var deviceOffer = policy.copy();
            checkpoint(2, "device-offer-choice-ready")
                    .inInteraction()
                    .matchedContinuation((reference, restored) -> {
                        drive(policy, reference, CampaignLandmark.ALIEN_DEVICE_PURCHASED, a -> isTalk(a, 3, 4, true));
                        drive(
                                deviceOffer,
                                restored,
                                CampaignLandmark.ALIEN_DEVICE_PURCHASED,
                                a -> isTalk(a, 3, 4, true));
                        assertCampaignParity(reference, restored);
                    })
                    .freshEntropy(this::verifyDeviceDeclineControl)
                    .verify();
            assertThat(savedInteraction(2)).isEqualTo(new SettledInteraction.AlienTalk(3, 4, false, 0, 0, 0));

            long chargedCredits = creditsAtOffer - 16_000L;
            CampaignPlaythroughPolicy purchased = policy.copy();
            checkpoint(4, "device-purchase-reply")
                    .inInteraction()
                    .boundary(active -> {
                        assertThat(active.economy().diplomacy().interaction())
                                .isEqualTo(new ActiveInteractionView.AlienTalk(3, 4, List.of(6, 7), true, 6, 0));
                        assertDevicePurchase(active, chargedCredits);
                    })
                    .matchedContinuation((reference, restored) -> {
                        drive(policy, reference, CampaignLandmark.ALIEN_DEVICE_PURCHASED, _ -> false);
                        drive(purchased, restored, CampaignLandmark.ALIEN_DEVICE_PURCHASED, _ -> false);
                        assertCampaignParity(reference, restored);
                    })
                    .freshEntropy(restored -> verifyRestoredDevicePurchase(restored, chargedCredits))
                    .verify();
            assertThat(savedInteraction(4)).isEqualTo(new SettledInteraction.AlienTalk(3, 4, true, 6, 6, 0));
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(active().economy().diplomacy().interaction()).isInstanceOf(ActiveInteractionView.None.class);
            assertDevicePurchase(active(), chargedCredits);

            int purchaseHour = active().elapsedHours();
            checkpoint(3, "device-purchased")
                    .matchedContinuation((reference, restored) -> {
                        quietHours(reference, purchaseHour + 15);
                        quietHours(restored, purchaseHour + 15);
                        assertCampaignParity(reference, restored);
                    })
                    .verify();
            observations.add(projection());
        }

        private void verifyDistressAndAnswer() {
            assertThat(research("hunter")).isEqualTo(ResearchKnowledge.UNKNOWN);
            assertThat(research("laser-cannon")).isEqualTo(ResearchKnowledge.UNKNOWN);
            assertThat(active().economy().fleets().groupKindPermissions().getFirst())
                    .isFalse();

            drive(policy, session, CampaignLandmark.JAANOSIAN_DISTRESS_ANSWERED, a -> isLine(a, 10));
            drive(policy, session, CampaignLandmark.JAANOSIAN_DISTRESS_ANSWERED, a -> isTalk(a, 4, 1, false));
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(active().economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(4, 1, List.of(1), false, 0, 0));

            var talk4Start = policy.copy();
            checkpoint(1, "talk4-menu1-choice-ready")
                    .inInteraction()
                    .matchedContinuation((reference, restored) -> {
                        drive(
                                policy,
                                reference,
                                CampaignLandmark.JAANOSIAN_DISTRESS_ANSWERED,
                                a -> isTalk(a, 4, 4, false));
                        drive(
                                talk4Start,
                                restored,
                                CampaignLandmark.JAANOSIAN_DISTRESS_ANSWERED,
                                a -> isTalk(a, 4, 4, false));
                        assertCampaignParity(reference, restored);
                    })
                    .verify();

            var talk4Offer = policy.copy();
            checkpoint(2, "talk4-help-choice-ready")
                    .inInteraction()
                    .matchedContinuation((reference, restored) -> {
                        drive(
                                policy,
                                reference,
                                CampaignLandmark.JAANOSIAN_DISTRESS_ANSWERED,
                                a -> isTalk(a, 4, 4, true));
                        drive(
                                talk4Offer,
                                restored,
                                CampaignLandmark.JAANOSIAN_DISTRESS_ANSWERED,
                                a -> isTalk(a, 4, 4, true));
                        assertCampaignParity(reference, restored);
                    })
                    .verify();
            assertThat(active().economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(4, 4, List.of(4, 5, 6), true, 6, 0));
            assertThat(research("hunter")).isEqualTo(ResearchKnowledge.DONE);
            assertThat(research("laser-cannon")).isEqualTo(ResearchKnowledge.DONE);
            assertThat(active().economy().fleets().groupKindPermissions().getFirst())
                    .isTrue();

            reach(CampaignLandmark.JAANOSIAN_DISTRESS_ANSWERED);
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            observations.add(projection());
        }

        private void verifyDeviceDeclineControl(PlaySession restored) {
            var offered = CampaignPlaythroughStages.activeCampaign(restored);
            assertThat(offered.economy().diplomacy().interaction()).isInstanceOf(ActiveInteractionView.AlienTalk.class);
            long credits = offered.resources().credits();
            CampaignPlaythroughStages.apply(restored, new GameCommand.AnswerAlienTalk(7));
            CampaignPlaythroughStages.apply(restored, new GameCommand.AcknowledgeAlienTalkReply());
            var declined = CampaignPlaythroughStages.activeCampaign(restored);
            assertThat(declined.resources().credits()).isEqualTo(credits);
            assertThat(research(restored, "hyperspace-drive")).isEqualTo(ResearchKnowledge.UNKNOWN);
            assertThat(restored.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        }

        private static void verifyRestoredDevicePurchase(PlaySession restored, long chargedCredits) {
            CampaignView.Active locked = CampaignPlaythroughStages.activeCampaign(restored);
            assertThat(locked.economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(3, 4, List.of(6, 7), true, 6, 0));
            assertDevicePurchase(locked, chargedCredits);
            long randomState = restored.campaignDiagnostics().orElseThrow().randomState();
            CommandOutcome duplicatePurchase =
                    CampaignPlaythroughStages.submitRaw(restored, new GameCommand.AnswerAlienTalk(6));
            assertThat(duplicatePurchase.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(duplicatePurchase.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
            CampaignPlaythroughStages.apply(restored, new GameCommand.AcknowledgeAlienTalkReply());
            assertThat(restored.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            CampaignView.Active settled = CampaignPlaythroughStages.activeCampaign(restored);
            assertThat(settled.economy().diplomacy().interaction()).isInstanceOf(ActiveInteractionView.None.class);
            assertThat(settled.elapsedHours()).isEqualTo(locked.elapsedHours());
            assertThat(restored.campaignDiagnostics().orElseThrow().randomState())
                    .isEqualTo(randomState);
            assertDevicePurchase(settled, chargedCredits);
        }

        private static void assertDevicePurchase(CampaignView.Active active, long chargedCredits) {
            assertThat(active.resources().credits()).isEqualTo(chargedCredits);
            assertThat(CampaignPlaythroughStages.findResearch(active, "hyperspace-drive")
                            .knowledge())
                    .isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
            assertThat(active.economy().research().deviceRevealed()).isFalse();
            assertThat(active.pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        }

        private void drive(
                CampaignPlaythroughPolicy actor,
                PlaySession target,
                CampaignLandmark landmark,
                Predicate<CampaignView.Active> stop) {
            var run = actor.advanceUntil(
                    target, landmark, p -> p.campaign() instanceof CampaignView.Active a && stop.test(a), BUDGET);
            assertThat(run.stopped()).as(run.detail()).isTrue();
            assertThat(run.projection().health()).isEqualTo(SessionHealth.HEALTHY);
            steps += run.steps();
            if (target == session) {
                observations.add(run.projection());
            }
        }

        private static void quietHours(PlaySession target, int hour) {
            CampaignPlaythroughStages.advanceHoursUntil(
                    target,
                    40,
                    a -> a.elapsedHours() == hour && a.pendingNotice() instanceof PendingNoticeView.None,
                    (_, _) -> Decision.ACKNOWLEDGE,
                    new ArrayList<>());
        }

        private SettledInteraction savedInteraction(int slot) {
            return NativeSaveCodec.decode(
                            storage.rawBytes(new SaveSlot.ManualSlot(slot)).orElseThrow(), context.catalogue())
                    .snapshot()
                    .strategic()
                    .economy()
                    .interaction();
        }

        private ResearchKnowledge research(String inventionId) {
            return research(session, inventionId);
        }

        private static ResearchKnowledge research(PlaySession target, String inventionId) {
            return CampaignPlaythroughStages.findResearch(CampaignPlaythroughStages.activeCampaign(target), inventionId)
                    .knowledge();
        }

        private static boolean isTalk(CampaignView.Active a, int talkId, int menu, boolean locked) {
            return a.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk talk
                    && talk.talkId() == talkId
                    && talk.menuNumber() == menu
                    && talk.locked() == locked;
        }

        private static boolean isLine(CampaignView.Active a, int line) {
            return a.pendingNotice() instanceof PendingNoticeView.StoryMessageLine notice
                    && notice.lineNumber() == line;
        }

        private SaveCheckpoint checkpoint(int slot, String label) {
            checkpoints++;
            return SaveCheckpoint.on(session, storage, context, label)
                    .slot(slot)
                    .mediaRecipe(RECIPE);
        }

        private void reach(CampaignLandmark landmark) {
            record(policy.advanceTo(session, landmark, BUDGET));
        }

        private void pause(CampaignLandmark target, Predicate<CampaignView.Active> condition) {
            record(policy.advanceUntil(
                    session, target, p -> p.campaign() instanceof CampaignView.Active a && condition.test(a), BUDGET));
            assertThat(condition.test(active()))
                    .as("Expected intermediate observation before %s", target)
                    .isTrue();
        }

        private void record(CampaignPlaythroughPolicy.RunResult run) {
            assertThat(run.stopped()).as(run.detail()).isTrue();
            assertThat(run.projection().health()).isEqualTo(SessionHealth.HEALTHY);
            observations.add(run.projection());
            steps += run.steps();
        }

        private void reject(GameCommand command, RejectionReason reason) {
            var before = projection();
            var outcome = CampaignPlaythroughStages.submitRaw(session, command);
            steps++;
            assertThat(outcome.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(outcome.reason()).isEqualTo(reason);
            assertThat(projection())
                    .usingRecursiveComparison()
                    .ignoringFields(
                            "campaign.lastCommandElapsedHours",
                            "campaign.economy.research.commandRoomHologramCue",
                            "campaign.economy.research.commandRoomHologramVecOrdinal")
                    .isEqualTo(before);
        }

        private void apply(GameCommand command) {
            CampaignPlaythroughStages.apply(session, command);
            steps++;
        }

        private CampaignView.Active active() {
            return CampaignPlaythroughStages.activeCampaign(session);
        }

        private SessionProjection projection() {
            return session.gateway().readProjection();
        }

        private PlayerFleetView fleet() {
            return active().economy().fleets().playerFleets().getFirst();
        }
    }

    private static void assertPreContactJade(CampaignView.Active active) {
        var known = CampaignPlaythroughStages.findKnownBody(active, JADE);
        assertThat(known.surveyed()).isTrue();
        assertThat(known.visited()).isFalse();
        assertThat(active.economy().diplomacy().contactedFactions()).isEmpty();
        assertThat(active.economy().diplomacy().visibleForeignFleets()).noneMatch(fleet -> JADE.equals(fleet.bodyId()));
    }

    private static boolean line(MessageLogEntryView message, int number) {
        return "MESSAGE_LINE".equals(message.kind()) && message.messageLine() == number;
    }

    private static void advanceToHomeOrbit(PlaySession session) {
        var result = new CampaignPlaythroughPolicy()
                .advanceUntil(
                        session,
                        CampaignLandmark.JADE_FIRST_CONTACT,
                        p -> p.campaign() instanceof CampaignView.Active a
                                && a.economy().fleets().playerFleets().stream()
                                        .anyMatch(f ->
                                                f.status() == FleetStatus.ORBITING && HOME.equals(f.targetBodyId())),
                        BUDGET);
        assertThat(result.stopped()).as(result.detail()).isTrue();
        assertThat(CampaignPlaythroughStages.activeCampaign(session)
                        .economy()
                        .fleets()
                        .playerFleets())
                .singleElement()
                .satisfies(fleet -> assertThat(fleet.status()).isEqualTo(FleetStatus.ORBITING));
    }

    private static void advanceEnRoute(PlaySession session) {
        int startHour = CampaignPlaythroughStages.activeCampaign(session).elapsedHours();
        var result = new CampaignPlaythroughPolicy()
                .advanceUntil(
                        session,
                        CampaignLandmark.JADE_FIRST_CONTACT,
                        p -> p.campaign() instanceof CampaignView.Active a
                                && a.elapsedHours() > startHour
                                && a.economy().fleets().playerFleets().stream()
                                        .anyMatch(fleet -> fleet.status() == FleetStatus.IN_TRANSIT
                                                && JADE.equals(fleet.targetBodyId())),
                        BUDGET);
        assertThat(result.stopped()).as(result.detail()).isTrue();
        assertThat(CampaignPlaythroughStages.activeCampaign(session)
                        .economy()
                        .fleets()
                        .playerFleets())
                .singleElement()
                .satisfies(fleet -> assertThat(fleet.status()).isEqualTo(FleetStatus.IN_TRANSIT));
    }

    private static void verifyQuietResume(PlaySession session, int hour, int deadline) {
        var notices = new ArrayList<PendingNoticeView>();
        CampaignPlaythroughStages.advanceHoursUntil(
                session,
                20,
                a -> a.elapsedHours() == hour + 15 && a.pendingNotice() instanceof PendingNoticeView.None,
                (_, _) -> Decision.ACKNOWLEDGE,
                notices);
        assertThat(notices)
                .noneMatch(PendingNoticeView.FirstContact.class::isInstance)
                .noneMatch(PendingNoticeView.StoryMessageLine.class::isInstance);
        assertThat(session.campaignDiagnostics().orElseThrow().sampledDeadline())
                .isEqualTo(deadline);
    }

    private static void assertCampaignParity(PlaySession reference, PlaySession restored) {
        assertThat(restored.gateway().readProjection())
                .usingRecursiveComparison()
                .ignoringFields(
                        "sessionId",
                        "revision",
                        "saveRequestStatus",
                        "campaign.lastCommandElapsedHours",
                        "campaign.economy.research.commandRoomHologramCue",
                        "campaign.economy.research.commandRoomHologramVecOrdinal")
                .isEqualTo(reference.gateway().readProjection());
    }
}
