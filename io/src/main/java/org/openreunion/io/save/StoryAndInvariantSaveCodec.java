package org.openreunion.io.save;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.StandardCampaignKeys.Factions;
import org.openreunion.definitions.StandardCampaignKeys.Inventions;
import org.openreunion.definitions.StandardCampaignKeys.Items;
import org.openreunion.definitions.StandardCampaignKeys.Systems;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.facilities.ColonySetupTask;
import org.openreunion.forces.Forces;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.TradeRoute;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.LocalActor;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.CampaignSnapshot.FacilityEntry;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.OpeningRecords.Colony;
import org.openreunion.persistence.OpeningRecords.Deployment;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.ColonyDetail;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.stores.StorageAlertState;

/** Codec for story clock flags/timers and cross-domain Alien Talk and Antares destruction invariants. */
final class StoryAndInvariantSaveCodec {
    private StoryAndInvariantSaveCodec() {}

    static StoryClockState parseStoryClocks(SavedStoryDto story) {
        boolean meeting1Done = SaveCodecSupport.required(story.jaanosianMeeting1Done(), "story.jaanosianMeeting1Done");
        int meeting1Timer =
                SaveCodecSupport.requireStoryTimer(story.jaanosianMeeting1Timer(), "story.jaanosianMeeting1Timer");
        boolean meeting2Done = SaveCodecSupport.required(story.jaanosianMeeting2Done(), "story.jaanosianMeeting2Done");
        int meeting2Timer =
                SaveCodecSupport.requireStoryTimer(story.jaanosianMeeting2Timer(), "story.jaanosianMeeting2Timer");
        boolean sosDone = SaveCodecSupport.required(story.jaanosianSosDone(), "story.jaanosianSosDone");
        int sosTimer = SaveCodecSupport.requireStoryTimer(story.jaanosianSosTimer(), "story.jaanosianSosTimer");
        boolean fallDone = SaveCodecSupport.required(story.jaanosianFallDone(), "story.jaanosianFallDone");
        int fallTimer = SaveCodecSupport.requireStoryTimer(story.jaanosianFallTimer(), "story.jaanosianFallTimer");
        boolean morgrul1Done = SaveCodecSupport.required(story.morgrulAttack1Done(), "story.morgrulAttack1Done");
        int morgrul1Timer =
                SaveCodecSupport.requireStoryTimer(story.morgrulAttack1Timer(), "story.morgrulAttack1Timer");
        boolean morgrul2Done = SaveCodecSupport.required(story.morgrulAttack2Done(), "story.morgrulAttack2Done");
        int morgrul2Timer =
                SaveCodecSupport.requireStoryTimer(story.morgrulAttack2Timer(), "story.morgrulAttack2Timer");
        boolean deviceRevealed = SaveCodecSupport.required(story.deviceRevealed(), "story.deviceRevealed");
        int deviceRevealTimer =
                SaveCodecSupport.requireStoryTimer(story.deviceRevealTimer(), "story.deviceRevealTimer");
        boolean firstJumpSeen = SaveCodecSupport.required(story.firstJumpSeen(), "story.firstJumpSeen");
        boolean morgrul2Open = SaveCodecSupport.required(story.morgrulAttack2Open(), "story.morgrulAttack2Open");
        boolean morgrul3Done = SaveCodecSupport.required(story.morgrulAttack3Done(), "story.morgrulAttack3Done");
        int morgrul3Timer =
                SaveCodecSupport.requireStoryTimer(story.morgrulAttack3Timer(), "story.morgrulAttack3Timer");
        boolean morgrul3Open = SaveCodecSupport.required(story.morgrulAttack3Open(), "story.morgrulAttack3Open");
        boolean morgrulWave3FollowUpDone =
                SaveCodecSupport.required(story.morgrulWave3FollowUpDone(), "story.morgrulWave3FollowUpDone");
        int morgrulWave3FollowUpTimer = SaveCodecSupport.requireStoryTimer(
                story.morgrulWave3FollowUpTimer(), "story.morgrulWave3FollowUpTimer");
        boolean driftingShipDone = SaveCodecSupport.required(story.driftingShipDone(), "story.driftingShipDone");
        int driftingShipTimer =
                SaveCodecSupport.requireStoryTimer(story.driftingShipTimer(), "story.driftingShipTimer");
        boolean driftingShipArmed = SaveCodecSupport.required(story.driftingShipArmed(), "story.driftingShipArmed");
        boolean kallFirstDone = SaveCodecSupport.required(story.kallFirstClockDone(), "story.kallFirstClockDone");
        int kallFirstTimer =
                SaveCodecSupport.requireStoryTimer(story.kallFirstClockTimer(), "story.kallFirstClockTimer");
        boolean kallReinforcementSent =
                SaveCodecSupport.required(story.kallReinforcementSent(), "story.kallReinforcementSent");
        boolean kallTurnDone = SaveCodecSupport.required(story.kallTurnDone(), "story.kallTurnDone");
        int kallTurnTimer = SaveCodecSupport.requireStoryTimer(story.kallTurnTimer(), "story.kallTurnTimer");
        boolean kallTurnCancelled = SaveCodecSupport.required(story.kallTurnCancelled(), "story.kallTurnCancelled");
        boolean kallJointDone = SaveCodecSupport.required(story.kallJointAttackDone(), "story.kallJointAttackDone");
        int kallJointTimer =
                SaveCodecSupport.requireStoryTimer(story.kallJointAttackTimer(), "story.kallJointAttackTimer");
        boolean firstBattleWon = SaveCodecSupport.required(story.firstBattleWon(), "story.firstBattleWon");
        boolean morgrul3Won = SaveCodecSupport.required(story.morgrulAttack3Won(), "story.morgrulAttack3Won");
        boolean phelonianTalkDone = SaveCodecSupport.required(story.phelonianTalkDone(), "story.phelonianTalkDone");
        int phelonianTalkTimer =
                SaveCodecSupport.requireStoryTimer(story.phelonianTalkTimer(), "story.phelonianTalkTimer");
        int mirachRevealTimer =
                SaveCodecSupport.requireStoryTimer(story.mirachRevealTimer(), "story.mirachRevealTimer");
        boolean morgrulBeaten = SaveCodecSupport.required(story.morgrulBeaten(), "story.morgrulBeaten");
        boolean antaresWarned = SaveCodecSupport.required(story.antaresWarned(), "story.antaresWarned");
        int antaresWarnTimer = SaveCodecSupport.requireStoryTimer(story.antaresWarnTimer(), "story.antaresWarnTimer");
        boolean antaresRescueTalkArmed =
                SaveCodecSupport.required(story.antaresRescueTalkArmed(), "story.antaresRescueTalkArmed");
        boolean antaresDestroyed = SaveCodecSupport.required(story.antaresDestroyed(), "story.antaresDestroyed");
        int antaresDestroyTimer =
                SaveCodecSupport.requireStoryTimer(story.antaresDestroyTimer(), "story.antaresDestroyTimer");
        boolean leagueFirstAttackDone =
                SaveCodecSupport.required(story.leagueFirstAttackDone(), "story.leagueFirstAttackDone");
        int leagueFirstAttackTimer =
                SaveCodecSupport.requireStoryTimer(story.leagueFirstAttackTimer(), "story.leagueFirstAttackTimer");
        return StoryClockState.builder()
                .jaanosianMeeting1Done(meeting1Done)
                .jaanosianMeeting1Timer(meeting1Timer)
                .jaanosianMeeting2Done(meeting2Done)
                .jaanosianMeeting2Timer(meeting2Timer)
                .jaanosianSosDone(sosDone)
                .jaanosianSosTimer(sosTimer)
                .jaanosianFallDone(fallDone)
                .jaanosianFallTimer(fallTimer)
                .morgrulAttack1Done(morgrul1Done)
                .morgrulAttack1Timer(morgrul1Timer)
                .morgrulAttack2Done(morgrul2Done)
                .morgrulAttack2Timer(morgrul2Timer)
                .deviceRevealed(deviceRevealed)
                .deviceRevealTimer(deviceRevealTimer)
                .firstJumpSeen(firstJumpSeen)
                .morgrulAttack2Open(morgrul2Open)
                .morgrulAttack3Done(morgrul3Done)
                .morgrulAttack3Timer(morgrul3Timer)
                .morgrulAttack3Open(morgrul3Open)
                .morgrulWave3FollowUpDone(morgrulWave3FollowUpDone)
                .morgrulWave3FollowUpTimer(morgrulWave3FollowUpTimer)
                .driftingShipDone(driftingShipDone)
                .driftingShipTimer(driftingShipTimer)
                .driftingShipArmed(driftingShipArmed)
                .kallFirstClockDone(kallFirstDone)
                .kallFirstClockTimer(kallFirstTimer)
                .kallReinforcementSent(kallReinforcementSent)
                .kallTurnDone(kallTurnDone)
                .kallTurnTimer(kallTurnTimer)
                .kallTurnCancelled(kallTurnCancelled)
                .kallJointAttackDone(kallJointDone)
                .kallJointAttackTimer(kallJointTimer)
                .firstBattleWon(firstBattleWon)
                .morgrulAttack3Won(morgrul3Won)
                .phelonianTalkDone(phelonianTalkDone)
                .phelonianTalkTimer(phelonianTalkTimer)
                .mirachRevealTimer(mirachRevealTimer)
                .morgrulBeaten(morgrulBeaten)
                .antaresWarned(antaresWarned)
                .antaresWarnTimer(antaresWarnTimer)
                .antaresRescueTalkArmed(antaresRescueTalkArmed)
                .antaresDestroyed(antaresDestroyed)
                .antaresDestroyTimer(antaresDestroyTimer)
                .leagueFirstAttackDone(leagueFirstAttackDone)
                .leagueFirstAttackTimer(leagueFirstAttackTimer)
                .build();
    }

    static Map<String, Object> encodeStory(
            int storyGrade,
            int sampledDeadline,
            boolean satelliteTheftDone,
            int satelliteTheftTimer,
            StoryClockState clocks) {
        var story = new LinkedHashMap<String, Object>();
        story.put("grade", storyGrade);
        story.put("sampledDeadline", sampledDeadline);
        story.put("satelliteTheftDone", satelliteTheftDone);
        story.put("satelliteTheftTimer", satelliteTheftTimer);
        story.put("jaanosianMeeting1Done", clocks.jaanosianMeeting1Done());
        story.put("jaanosianMeeting1Timer", clocks.jaanosianMeeting1Timer());
        story.put("jaanosianMeeting2Done", clocks.jaanosianMeeting2Done());
        story.put("jaanosianMeeting2Timer", clocks.jaanosianMeeting2Timer());
        story.put("jaanosianSosDone", clocks.jaanosianSosDone());
        story.put("jaanosianSosTimer", clocks.jaanosianSosTimer());
        story.put("jaanosianFallDone", clocks.jaanosianFallDone());
        story.put("jaanosianFallTimer", clocks.jaanosianFallTimer());
        story.put("morgrulAttack1Done", clocks.morgrulAttack1Done());
        story.put("morgrulAttack1Timer", clocks.morgrulAttack1Timer());
        story.put("morgrulAttack2Done", clocks.morgrulAttack2Done());
        story.put("morgrulAttack2Timer", clocks.morgrulAttack2Timer());
        story.put("deviceRevealed", clocks.deviceRevealed());
        story.put("deviceRevealTimer", clocks.deviceRevealTimer());
        story.put("firstJumpSeen", clocks.firstJumpSeen());
        story.put("morgrulAttack2Open", clocks.morgrulAttack2Open());
        story.put("morgrulAttack3Done", clocks.morgrulAttack3Done());
        story.put("morgrulAttack3Timer", clocks.morgrulAttack3Timer());
        story.put("morgrulAttack3Open", clocks.morgrulAttack3Open());
        story.put("morgrulWave3FollowUpDone", clocks.morgrulWave3FollowUpDone());
        story.put("morgrulWave3FollowUpTimer", clocks.morgrulWave3FollowUpTimer());
        story.put("driftingShipDone", clocks.driftingShipDone());
        story.put("driftingShipTimer", clocks.driftingShipTimer());
        story.put("driftingShipArmed", clocks.driftingShipArmed());
        story.put("kallFirstClockDone", clocks.kallFirstClockDone());
        story.put("kallFirstClockTimer", clocks.kallFirstClockTimer());
        story.put("kallReinforcementSent", clocks.kallReinforcementSent());
        story.put("kallTurnDone", clocks.kallTurnDone());
        story.put("kallTurnTimer", clocks.kallTurnTimer());
        story.put("kallTurnCancelled", clocks.kallTurnCancelled());
        story.put("kallJointAttackDone", clocks.kallJointAttackDone());
        story.put("kallJointAttackTimer", clocks.kallJointAttackTimer());
        story.put("firstBattleWon", clocks.firstBattleWon());
        story.put("morgrulAttack3Won", clocks.morgrulAttack3Won());
        story.put("phelonianTalkDone", clocks.phelonianTalkDone());
        story.put("phelonianTalkTimer", clocks.phelonianTalkTimer());
        story.put("mirachRevealTimer", clocks.mirachRevealTimer());
        story.put("morgrulBeaten", clocks.morgrulBeaten());
        story.put("antaresWarned", clocks.antaresWarned());
        story.put("antaresWarnTimer", clocks.antaresWarnTimer());
        story.put("antaresRescueTalkArmed", clocks.antaresRescueTalkArmed());
        story.put("antaresDestroyed", clocks.antaresDestroyed());
        story.put("antaresDestroyTimer", clocks.antaresDestroyTimer());
        story.put("leagueFirstAttackDone", clocks.leagueFirstAttackDone());
        story.put("leagueFirstAttackTimer", clocks.leagueFirstAttackTimer());
        return story;
    }

    static void validateAlienTalkInvariants(
            SettledInteraction interaction,
            UniverseKnowledge universe,
            List<InventionEntry> inventions,
            Politics politics,
            Forces forces,
            Map<String, Integer> items,
            PersonnelSnapshot personnel,
            StoryClockState clocks,
            Map<LocalActor, Integer> availByActor) {
        if (!(interaction instanceof SettledInteraction.AlienTalk talk)) {
            return;
        }
        switch (talk.talkId()) {
            case 2 -> {
                requireLiveContactedFaction(politics, Factions.JAANOSIAN, FactionRelation.NEUTRAL, "Talk 2");
                if (inventionKnowledge(inventions, Inventions.COMMUNICATOR) != ResearchKnowledge.DONE) {
                    throw new StrictJsonException("Talk 2 requires DONE communicator");
                }
                if (!personnel.appointments().containsKey(StaffRole.DEVELOPER)
                        || personnel.courses().stream().anyMatch(c -> c.role() == StaffRole.DEVELOPER)) {
                    throw new StrictJsonException("Talk 2 requires hired available Developer");
                }
                if (talk.locked() && talk.selectedQuestion() == 4) {
                    if (!clocks.jaanosianMeeting1Done() || personnel.scientistLoanTimer() <= 0) {
                        throw new StrictJsonException(
                                "Locked Talk 2 loan accept requires jaanosianMeeting1Done and positive scientistLoanTimer");
                    }
                } else if ((talk.locked() && (talk.selectedQuestion() == 5 || talk.selectedQuestion() == 6))
                        || (!talk.locked() && talk.menuNumber() == 5)) {
                    if (!clocks.jaanosianMeeting1Done() || personnel.scientistLoanTimer() != 0) {
                        throw new StrictJsonException(
                                "Talk 2 loan refusal branch requires jaanosianMeeting1Done and zero scientistLoanTimer");
                    }
                } else if (clocks.jaanosianMeeting1Done() || personnel.scientistLoanTimer() != 0) {
                    throw new StrictJsonException(
                            "Pre-decision Talk 2 requires !jaanosianMeeting1Done and zero scientistLoanTimer");
                }
            }
            case 3 -> {
                requireLiveContactedFaction(politics, Factions.JAANOSIAN, FactionRelation.NEUTRAL, "Talk 3");
                if (inventionKnowledge(inventions, Inventions.COMMUNICATOR) != ResearchKnowledge.DONE) {
                    throw new StrictJsonException("Talk 3 requires DONE communicator");
                }
                if (!clocks.jaanosianMeeting2Done()) {
                    throw new StrictJsonException("Talk 3 requires jaanosianMeeting2Done");
                }
                ResearchKnowledge drive = inventionKnowledge(inventions, Inventions.HYPERSPACE_DRIVE);
                if (talk.locked() && talk.menuNumber() == 4 && talk.selectedQuestion() == 6) {
                    if (drive == ResearchKnowledge.UNKNOWN) {
                        throw new StrictJsonException("Locked Talk 3 q6 requires discovered hyperspace-drive");
                    }
                } else if (drive != ResearchKnowledge.UNKNOWN) {
                    throw new StrictJsonException("Talk 3 before q6 purchase requires UNKNOWN hyperspace-drive");
                }
            }
            case 4 -> {
                requireLiveContactedFaction(politics, Factions.JAANOSIAN, FactionRelation.NEUTRAL, "Talk 4");
                if (inventionKnowledge(inventions, Inventions.COMMUNICATOR) != ResearchKnowledge.DONE) {
                    throw new StrictJsonException("Talk 4 requires DONE communicator");
                }
                if (!clocks.jaanosianSosDone() || clocks.jaanosianFallDone()) {
                    throw new StrictJsonException("Talk 4 requires jaanosianSosDone and !jaanosianFallDone");
                }
                ResearchKnowledge hunter = inventionKnowledge(inventions, Inventions.HUNTER);
                ResearchKnowledge laserCannon = inventionKnowledge(inventions, Inventions.LASER_CANNON);
                boolean armyUnlocked =
                        Boolean.TRUE.equals(forces.groupKindPermissions().getFirst());
                if (talk.locked()
                        && (talk.menuNumber() == 3 || talk.menuNumber() == 4)
                        && (talk.selectedQuestion() == 4 || talk.selectedQuestion() == 5)) {
                    if (hunter != ResearchKnowledge.DONE || laserCannon != ResearchKnowledge.DONE || !armyUnlocked) {
                        throw new StrictJsonException(
                                "Locked Talk 4 help reply requires DONE hunter/laser-cannon and unlocked Army access");
                    }
                } else if (hunter != ResearchKnowledge.UNKNOWN || laserCannon != ResearchKnowledge.UNKNOWN) {
                    throw new StrictJsonException(
                            "Talk 4 before help acceptance requires UNKNOWN hunter and laser-cannon");
                }
            }
            case 5 -> {
                requireLiveContactedFaction(politics, Factions.KALL, FactionRelation.HOSTILE, "Talk 5");
                ResearchKnowledge starfighter = inventionKnowledge(inventions, Inventions.STARFIGHTER);
                if (talk.locked() && talk.menuNumber() == 4 && talk.selectedQuestion() == 4) {
                    if (starfighter == ResearchKnowledge.UNKNOWN) {
                        throw new StrictJsonException(
                                "Locked Talk 5 starfighter gift requires discovered starfighter invention");
                    }
                    if (items.getOrDefault(Items.STARFIGHTER.value(), 0) < 10) {
                        throw new StrictJsonException(
                                "Locked Talk 5 starfighter gift requires at least 10 starfighters");
                    }
                } else if (starfighter != ResearchKnowledge.UNKNOWN) {
                    throw new StrictJsonException("Talk 5 before q4 gift requires UNKNOWN starfighter invention");
                }
            }
            case 6 -> {
                requireLiveContactedFaction(politics, Factions.MORGRUL, FactionRelation.HOSTILE, "Talk 6");
                if (clocks.morgrulBeaten() || !clocks.driftingShipDone() || clocks.driftingShipArmed()) {
                    throw new StrictJsonException(
                            "Talk 6 requires !morgrulBeaten, driftingShipDone, and !driftingShipArmed");
                }
                if (inventionKnowledge(inventions, Inventions.PIRATE_SHIP) == ResearchKnowledge.UNKNOWN) {
                    throw new StrictJsonException("Talk 6 requires discovered pirate-ship invention");
                }
                boolean postInterrogation = (talk.locked() && talk.menuNumber() == 1 && talk.selectedQuestion() == 2)
                        || talk.menuNumber() == 2
                        || talk.menuNumber() == 3;
                if (postInterrogation) {
                    if (!clocks.kallTurnCancelled() || clocks.kallTurnTimer() != 0) {
                        throw new StrictJsonException(
                                "Talk 6 interrogation branch requires kallTurnCancelled and zero kallTurnTimer");
                    }
                    if (talk.locked()
                            && talk.menuNumber() == 3
                            && talk.selectedQuestion() == 5
                            && !clocks.morgrulAttack3Done()
                            && clocks.morgrulAttack3Timer() > 0
                            && clocks.morgrulAttack3Timer() <= 250) {
                        throw new StrictJsonException(
                                "Locked Talk 6 q5 prisoner release requires +250 delayed morgrulAttack3Timer");
                    }
                } else if (clocks.kallTurnCancelled()) {
                    throw new StrictJsonException("Pre-interrogation Talk 6 requires !kallTurnCancelled");
                }
            }
            case 7 -> {
                requireLiveContactedFaction(politics, Factions.PHELONIAN, FactionRelation.NEUTRAL, "Talk 7");
                if (!clocks.phelonianTalkDone() || clocks.phelonianTalkTimer() != 0) {
                    throw new StrictJsonException("Talk 7 requires phelonianTalkDone and zero phelonianTalkTimer");
                }
                ResearchKnowledge battleTank = inventionKnowledge(inventions, Inventions.BATTLE_TANK);
                if (talk.locked() && talk.menuNumber() == 5 && talk.selectedQuestion() == 9) {
                    if (battleTank != ResearchKnowledge.DONE) {
                        throw new StrictJsonException("Locked Talk 7 q9 requires DONE battle-tank");
                    }
                } else if (battleTank != ResearchKnowledge.UNKNOWN) {
                    throw new StrictJsonException("Talk 7 before q9 barter requires UNKNOWN battle-tank");
                }
            }
            case 9 -> {
                if (!clocks.antaresWarned()
                        || clocks.antaresRescueTalkArmed()
                        || clocks.antaresDestroyed()
                        || clocks.antaresDestroyTimer() <= 0) {
                    throw new StrictJsonException(
                            "Talk 9 requires antaresWarned, !antaresRescueTalkArmed, !antaresDestroyed, and positive antaresDestroyTimer");
                }
                // Arriving at Antares via a Carrier can open Talk 9 while ERAN is still uncontacted;
                // only locked q3 rescue requires ERAN allied and exposed (availability 2).
                requireLiveContactedFaction(politics, Factions.ERAN, FactionRelation.UNCONTACTED, "Talk 9");
                FactionRelation eranRelation = politics.relationOf(Factions.ERAN);
                int eranAvail = availByActor.getOrDefault(LocalActor.ERAN, 0);
                if (talk.locked() && talk.menuNumber() == 3 && talk.selectedQuestion() == 3) {
                    if (!eranRelation.isAllied()) {
                        throw new StrictJsonException("Locked Talk 9 rescue reply requires allied Erans");
                    }
                    if (eranAvail != 2) {
                        throw new StrictJsonException("Locked Talk 9 rescue reply requires ERAN availability 2");
                    }
                } else if (eranRelation.isAllied() || eranAvail == 2) {
                    throw new StrictJsonException("Pre-rescue or declined Talk 9 cannot already ally or expose Erans");
                }
            }
            case 10 -> {
                requireLiveContactedFaction(politics, Factions.SYONIAN, FactionRelation.HOSTILE, "Talk 10");
                SystemKnowledge sunKnown = universe.systems().getOrDefault(Systems.SUN, SystemKnowledge.HIDDEN);
                ResearchKnowledge shield = inventionKnowledge(inventions, Inventions.ENERGY_SHIELD);
                int bountyAvail = availByActor.getOrDefault(LocalActor.BOUNTY_HUNTER, 0);
                if (talk.locked() && talk.menuNumber() == 6 && talk.selectedQuestion() == 6) {
                    if (sunKnown == SystemKnowledge.HIDDEN) {
                        throw new StrictJsonException("Locked Talk 10 q6 requires known Sol system");
                    }
                    if (shield != ResearchKnowledge.DONE) {
                        throw new StrictJsonException("Locked Talk 10 q6 requires DONE energy-shield");
                    }
                    if (bountyAvail != 2) {
                        throw new StrictJsonException("Locked Talk 10 q6 requires BOUNTY_HUNTER availability 2");
                    }
                } else if (sunKnown != SystemKnowledge.HIDDEN
                        || shield != ResearchKnowledge.UNKNOWN
                        || bountyAvail == 2) {
                    throw new StrictJsonException(
                            "Talk 10 before q6 cannot already reveal Sol, unlock energy-shield, or expose BOUNTY_HUNTER");
                }
            }
            default -> throw new StrictJsonException("Unsupported AlienTalk id: " + talk.talkId());
        }
    }

    static void validateDestroyedAntaresInvariants(
            BodyRef selectedBody,
            Politics politics,
            Forces forces,
            List<FacilityEntry> facilities,
            OpeningRecords records,
            RetainedEconomyState economy,
            ImprovementSelections improvements,
            DefinitionCatalogue catalogue) {
        if (Systems.ANTARES.equals(selectedBody.system())) {
            throw new StrictJsonException("Destroyed Antares cannot remain selectedBody: " + selectedBody);
        }
        for (Politics.Holding holding : politics.ownership()) {
            if (Systems.ANTARES.equals(holding.body().system())) {
                throw new StrictJsonException("Destroyed Antares cannot retain ownership: " + holding.body());
            }
        }
        for (Politics.Faction faction : politics.factions()) {
            if (faction.currentHome().isPresent()
                    && Systems.ANTARES.equals(faction.currentHome().get().system())) {
                throw new StrictJsonException("Destroyed Antares cannot remain faction currentHome: " + faction.id());
            }
        }
        for (FacilityEntry entry : facilities) {
            BodyRef siteBody = entry.installation().site().body();
            if (Systems.ANTARES.equals(siteBody.system())) {
                throw new StrictJsonException("Destroyed Antares cannot retain facility on " + siteBody);
            }
        }
        for (ColonySetupTask task : economy.starterTasks()) {
            if (Systems.ANTARES.equals(task.body().system())) {
                throw new StrictJsonException("Destroyed Antares cannot retain starter task on " + task.body());
            }
        }
        for (BodyRef body : economy.remoteOres().keySet()) {
            if (Systems.ANTARES.equals(body.system())) {
                throw new StrictJsonException("Destroyed Antares cannot retain remote ores on " + body);
            }
        }
        for (StorageAlertState.Entry alert : economy.storageAlertState()) {
            if (Systems.ANTARES.equals(alert.body().system())) {
                throw new StrictJsonException("Destroyed Antares cannot retain storage alerts on " + alert.body());
            }
        }
        for (Deployment d : records.deployments()) {
            BodyRef body = SaveCodecSupport.body(catalogue, d.body());
            if (Systems.ANTARES.equals(body.system())
                    && (d.droids() != 0
                            || d.solar() != 0
                            || !(d.satellite() instanceof SatelliteState.None)
                            || d.spyShips() != 0)) {
                throw new StrictJsonException("Destroyed Antares cannot retain active deployments on " + body);
            }
        }
        for (Map.Entry<String, Integer> entry :
                records.retainedConstructionPower().entrySet()) {
            BodyRef body = SaveCodecSupport.body(catalogue, entry.getKey());
            if (Systems.ANTARES.equals(body.system()) && entry.getValue() != 0) {
                throw new StrictJsonException("Destroyed Antares cannot retain construction power on " + body);
            }
        }
        for (Colony col : records.colonies()) {
            BodyRef body = SaveCodecSupport.body(catalogue, col.body());
            if (Systems.ANTARES.equals(body.system())
                    && (col.founded()
                            || col.population() != 0
                            || col.development() != 0
                            || col.tax() != 0
                            || !"0000000000000000".equals(col.morale())
                            || col.foundingDays() != 0)) {
                throw new StrictJsonException("Destroyed Antares cannot retain live colony fields on " + body);
            }
        }
        for (ColonyDetail detail : economy.colonyDetails()) {
            if (Systems.ANTARES.equals(detail.body().system())
                    && (detail.foundingPending()
                            || detail.growthRemainder() != 0
                            || detail.hospitalRemainder() != 0
                            || detail.developmentHourInWindow() != 0
                            || detail.developmentGainedInWindow()
                            || detail.lowMoraleHours() != 0
                            || !detail.episodes().isEmpty())) {
                throw new StrictJsonException(
                        "Destroyed Antares cannot retain active colony detail state on " + detail.body());
            }
        }
        for (OrderedEntityRegistry.Entry<Forces.LocalForce> entry : forces.localForces()) {
            if (Systems.ANTARES.equals(entry.value().body().system())) {
                throw new StrictJsonException("Destroyed Antares cannot retain local force on "
                        + entry.value().body());
            }
        }
        for (Forces.Garrison garrison : forces.garrisons()) {
            if (Systems.ANTARES.equals(garrison.body().system())) {
                throw new StrictJsonException("Destroyed Antares cannot retain garrison on " + garrison.body());
            }
        }
        for (OrderedEntityRegistry.Entry<Forces.ForeignForce> entry : forces.foreignForces()) {
            if (entry.value().location().isPresent()
                    && Systems.ANTARES.equals(entry.value().location().get().system())) {
                throw new StrictJsonException("Destroyed Antares cannot retain located foreign force: " + entry.id());
            }
        }
        for (OrderedEntityRegistry.Entry<PlayerFleet> entry : forces.playerFleets()) {
            if (Systems.ANTARES.equals(entry.value().targetSystem())) {
                throw new StrictJsonException(
                        "Destroyed Antares cannot retain player group targeting Antares: " + entry.id());
            }
        }
        if (improvements.isEnabled(Improvement.TRADE_ROUTES)) {
            for (TradeRoute route : forces.tradeRoutes()) {
                for (BodyRef stop : route.stops()) {
                    if (Systems.ANTARES.equals(stop.system())) {
                        throw new StrictJsonException(
                                "Destroyed Antares cannot retain active trade route stopping at " + stop);
                    }
                }
            }
        }
        if (economy.interaction() instanceof SettledInteraction.AlienTalk talk && talk.talkId() == 9) {
            throw new StrictJsonException("Destroyed Antares cannot retain active Talk 9 interaction");
        }
        StoryClockState clocks = economy.storyClocks();
        if (clocks.antaresRescueTalkArmed()) {
            throw new StrictJsonException("Destroyed Antares cannot retain armed antaresRescueTalkArmed");
        }
        if (clocks.antaresWarnTimer() > 0) {
            throw new StrictJsonException(
                    "Destroyed Antares cannot retain positive antaresWarnTimer: " + clocks.antaresWarnTimer());
        }
        if (clocks.antaresDestroyTimer() > 0) {
            throw new StrictJsonException(
                    "Destroyed Antares cannot retain positive antaresDestroyTimer: " + clocks.antaresDestroyTimer());
        }
    }

    private static void requireLiveContactedFaction(
            Politics politics, FactionId factionId, FactionRelation minRelation, String context) {
        Politics.Faction faction = politics.faction(factionId)
                .orElseThrow(() -> new StrictJsonException(context + " requires faction " + factionId.value()));
        if (!faction.alive() || !faction.relation().isAtLeast(minRelation)) {
            throw new StrictJsonException(context
                    + " requires live "
                    + factionId.value()
                    + " with relation >= "
                    + SaveWireSchema.wireKey(minRelation));
        }
    }

    private static ResearchKnowledge inventionKnowledge(List<InventionEntry> inventions, InventionId target) {
        for (InventionEntry entry : inventions) {
            if (target.equals(entry.id())) {
                return entry.knowledge();
            }
        }
        return ResearchKnowledge.UNKNOWN;
    }

    record SavedStoryDto(
            Integer grade,
            Integer sampledDeadline,
            Boolean satelliteTheftDone,
            Integer satelliteTheftTimer,
            Boolean jaanosianMeeting1Done,
            Integer jaanosianMeeting1Timer,
            Boolean jaanosianMeeting2Done,
            Integer jaanosianMeeting2Timer,
            Boolean jaanosianSosDone,
            Integer jaanosianSosTimer,
            Boolean jaanosianFallDone,
            Integer jaanosianFallTimer,
            Boolean morgrulAttack1Done,
            Integer morgrulAttack1Timer,
            Boolean morgrulAttack2Done,
            Integer morgrulAttack2Timer,
            Boolean deviceRevealed,
            Integer deviceRevealTimer,
            Boolean firstJumpSeen,
            Boolean morgrulAttack2Open,
            Boolean morgrulAttack3Done,
            Integer morgrulAttack3Timer,
            Boolean morgrulAttack3Open,
            Boolean morgrulWave3FollowUpDone,
            Integer morgrulWave3FollowUpTimer,
            Boolean driftingShipDone,
            Integer driftingShipTimer,
            Boolean driftingShipArmed,
            Boolean kallFirstClockDone,
            Integer kallFirstClockTimer,
            Boolean kallReinforcementSent,
            Boolean kallTurnDone,
            Integer kallTurnTimer,
            Boolean kallTurnCancelled,
            Boolean kallJointAttackDone,
            Integer kallJointAttackTimer,
            Boolean firstBattleWon,
            Boolean morgrulAttack3Won,
            Boolean phelonianTalkDone,
            Integer phelonianTalkTimer,
            Integer mirachRevealTimer,
            Boolean morgrulBeaten,
            Boolean antaresWarned,
            Integer antaresWarnTimer,
            Boolean antaresRescueTalkArmed,
            Boolean antaresDestroyed,
            Integer antaresDestroyTimer,
            Boolean leagueFirstAttackDone,
            Integer leagueFirstAttackTimer) {}
}
