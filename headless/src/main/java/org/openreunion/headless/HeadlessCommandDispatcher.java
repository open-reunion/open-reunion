package org.openreunion.headless;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import org.openreunion.diagnostics.OperationalFailure;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.io.preferences.PreferencesException;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreKind;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionId;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.command.RevisionExpectation;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;

/** Parses and dispatches bounded JSON Lines commands against {@link PlaySession}. */
final class HeadlessCommandDispatcher {
    private static final int MAX_ADVANCE_HOURS = 24;
    private static final int MAX_ADVANCE_OPPORTUNITIES = 2_424;
    private static final Logger LOG = LoggerFactory.getLogger(HeadlessCommandDispatcher.class);

    private HeadlessCommandDispatcher() {}

    record LineResult(
            CommandOutcome outcome,
            ApplicationPreferences updatedPreferences,
            HeadlessProjectionSerialiser.AdvanceSummary advance,
            List<HeadlessProjectionSerialiser.SaveSlotSummaryDto> saveSlotSummaries) {
        LineResult(CommandOutcome outcome, ApplicationPreferences updatedPreferences) {
            this(outcome, updatedPreferences, null, null);
        }

        LineResult(
                CommandOutcome outcome,
                ApplicationPreferences updatedPreferences,
                HeadlessProjectionSerialiser.AdvanceSummary advance) {
            this(outcome, updatedPreferences, advance, null);
        }
    }

    static LineResult processLine(
            String line,
            PlaySession session,
            PreferencesPersistence preferencesPersistence,
            ApplicationPreferences preferences) {
        ParsedJsonObject obj;
        try {
            obj = StrictJson.parseObject(line, JsonBudget.COMMAND_LINE, NullPolicy.FORBID_ALL);
        } catch (StrictJsonException ex) {
            return new LineResult(
                    syntheticRejection(
                            session, RejectionReason.INVALID_TARGET, "Malformed JSON line: " + ex.getMessage()),
                    null);
        }
        if (!obj.isString("command") || obj.requireString("command").isBlank()) {
            return new LineResult(
                    syntheticRejection(session, RejectionReason.INVALID_TARGET, "Missing string 'command' field"),
                    null);
        }
        String commandName = obj.requireString("command");

        SessionId targetSession = session.sessionId();
        if (obj.has("sessionId")) {
            if (!obj.isString("sessionId")) {
                return new LineResult(
                        syntheticRejection(session, RejectionReason.WRONG_SESSION, "sessionId must be a UUID string"),
                        null);
            }
            try {
                targetSession = SessionId.parse(obj.requireString("sessionId"));
            } catch (IllegalArgumentException _) {
                return new LineResult(
                        syntheticRejection(session, RejectionReason.WRONG_SESSION, "Invalid sessionId UUID"), null);
            }
        }

        RevisionExpectation expectation = new RevisionExpectation.Any();
        if (obj.has("expectedRevision")) {
            if (!obj.isLong("expectedRevision")) {
                return new LineResult(
                        syntheticRejection(
                                session, RejectionReason.INVALID_TARGET, "expectedRevision must be an integer"),
                        null);
            }
            long expected = obj.requireLong("expectedRevision");
            if (expected < 0L) {
                return new LineResult(
                        syntheticRejection(
                                session, RejectionReason.INVALID_TARGET, "expectedRevision cannot be negative"),
                        null);
            }
            expectation = new RevisionExpectation.Exact(expected);
        }

        if ("setTestRandomTape".equals(commandName) || "testControl".equals(commandName)) {
            return new LineResult(
                    syntheticRejection(
                            session,
                            RejectionReason.TEST_CONTROL_UNAVAILABLE,
                            "Test RNG controls are unavailable through the production runner"),
                    null);
        }

        GameCommand command;
        switch (commandName) {
            case "inspect" -> {
                try {
                    obj.bind(HeadlessCommandDtos.BaseCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                return handleReadQuery(session, targetSession, expectation, "Current session state", false);
            }
            case "listSaveSlots" -> {
                try {
                    obj.bind(HeadlessCommandDtos.BaseCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                return handleReadQuery(session, targetSession, expectation, "Save slot summaries", true);
            }
            case "selectMediaDirectory" -> {
                HeadlessCommandDtos.SelectMediaCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.SelectMediaCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.directory() == null || dto.directory().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "selectMediaDirectory requires non-blank string 'directory'"),
                            null);
                }
                Path dirPath;
                try {
                    dirPath = Path.of(dto.directory());
                } catch (InvalidPathException _) {
                    return new LineResult(
                            syntheticRejection(
                                    session, RejectionReason.INVALID_TARGET, "Invalid media directory path syntax"),
                            null);
                }
                command = new GameCommand.SelectMediaDirectory(dirPath);
            }
            case "setImprovement" -> {
                HeadlessCommandDtos.SetImprovementCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.SetImprovementCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.improvement() == null || dto.enabled() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "setImprovement requires string 'improvement' and boolean 'enabled'"),
                            null);
                }
                Optional<Improvement> resolved = Improvement.fromId(dto.improvement());
                if (resolved.isEmpty()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.UNKNOWN_IMPROVEMENT,
                                    "Unsupported Improvement identifier: '" + dto.improvement() + "'"),
                            null);
                }
                command = new GameCommand.SetImprovement(resolved.get(), dto.enabled());
            }
            case "attemptEntryDiskLoad" -> {
                HeadlessCommandDtos.AttemptEntryDiskLoadCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.AttemptEntryDiskLoadCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.slot() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "attemptEntryDiskLoad requires integer 'slot'"),
                            null);
                }
                try {
                    command = new GameCommand.LoadSave(new SaveSlot.ManualSlot(dto.slot()));
                } catch (IllegalArgumentException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
            }
            case "selectHero" -> {
                HeadlessCommandDtos.SelectHeroCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.SelectHeroCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.hero() == null || dto.hero().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session, RejectionReason.INVALID_TARGET, "selectHero requires string 'hero'"),
                            null);
                }
                Optional<HeroId> resolvedHero = HeroId.fromId(dto.hero());
                if (resolvedHero.isEmpty()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "Unknown Hero identifier: '" + dto.hero() + "'"),
                            null);
                }
                command = new GameCommand.SelectHero(resolvedHero.get());
            }
            case "boostClock" -> {
                HeadlessCommandDtos.BoostClockCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.BoostClockCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.gesture() == null || dto.gesture().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session, RejectionReason.INVALID_TARGET, "boostClock requires string 'gesture'"),
                            null);
                }
                ClockGesture gesture;
                try {
                    gesture = ClockGesture.valueOf(dto.gesture());
                } catch (IllegalArgumentException _) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "Unknown clock gesture: '" + dto.gesture() + "'"),
                            null);
                }
                command = new GameCommand.BoostClock(gesture);
            }
            case "advanceHours" -> {
                HeadlessCommandDtos.AdvanceHoursCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.AdvanceHoursCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.phase() == null || dto.phase().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session, RejectionReason.INVALID_TARGET, "advanceHours requires string 'phase'"),
                            null);
                }
                Phase phase;
                try {
                    phase = Phase.valueOf(dto.phase());
                } catch (IllegalArgumentException _) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "Unknown opportunity phase: '" + dto.phase() + "'"),
                            null);
                }
                if (dto.hours() == null
                        || dto.hours() < 1
                        || dto.hours() > MAX_ADVANCE_HOURS
                        || dto.opportunities() == null
                        || dto.opportunities() < 1
                        || dto.opportunities() > MAX_ADVANCE_OPPORTUNITIES) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "advanceHours requires hours in 1..24 and opportunities in 1..2424"),
                            null);
                }
                return advanceHours(session, targetSession, expectation, phase, dto.hours(), dto.opportunities());
            }
            case "advanceOpportunity" -> {
                HeadlessCommandDtos.AdvanceOpportunityCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.AdvanceOpportunityCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.phase() == null || dto.phase().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "advanceOpportunity requires string 'phase'"),
                            null);
                }
                Phase phase;
                try {
                    phase = Phase.valueOf(dto.phase());
                } catch (IllegalArgumentException _) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "Unknown opportunity phase: '" + dto.phase() + "'"),
                            null);
                }
                command = new GameCommand.AdvanceOpportunity(phase);
            }
            case "acknowledgeNotice" -> {
                HeadlessCommandDtos.AcknowledgeNoticeCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.AcknowledgeNoticeCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.noticeId() == null || dto.noticeId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "acknowledgeNotice requires non-blank string 'noticeId'"),
                            null);
                }
                command = new GameCommand.AcknowledgeNotice(dto.noticeId());
            }
            case "requestSave" -> {
                HeadlessCommandDtos.RequestSaveCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.RequestSaveCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.slot() == null
                        || dto.requestId() == null
                        || dto.requestId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "requestSave requires integer 'slot' and non-blank string 'requestId'"),
                            null);
                }
                command = new GameCommand.RequestSave(dto.slot(), dto.requestId());
            }
            case "cancelSave" -> {
                HeadlessCommandDtos.CancelSaveCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.CancelSaveCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.requestId() == null || dto.requestId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "cancelSave requires non-blank string 'requestId'"),
                            null);
                }
                command = new GameCommand.CancelSave(dto.requestId());
            }
            case "loadSave" -> {
                HeadlessCommandDtos.LoadSaveCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.LoadSaveCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if ("rolling".equals(dto.slotKind())) {
                    if (dto.slot() != null) {
                        return new LineResult(
                                syntheticRejection(
                                        session,
                                        RejectionReason.INVALID_TARGET,
                                        "loadSave with 'slotKind':'rolling' does not accept 'slot'"),
                                null);
                    }
                    command = new GameCommand.LoadSave(new SaveSlot.RollingSlot());
                } else if (dto.slot() != null && (dto.slotKind() == null || "manual".equals(dto.slotKind()))) {
                    try {
                        command = new GameCommand.LoadSave(new SaveSlot.ManualSlot(dto.slot()));
                    } catch (IllegalArgumentException ex) {
                        return new LineResult(
                                syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                    }
                } else {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "loadSave requires integer 'slot' (1..12) or 'slotKind':'rolling'"),
                            null);
                }
            }
            case "acknowledgeDiscoveryNaming" -> {
                HeadlessCommandDtos.AcknowledgeDiscoveryNamingCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.AcknowledgeDiscoveryNamingCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.noticeId() == null || dto.noticeId().isBlank() || dto.chosenName() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "acknowledgeDiscoveryNaming requires string 'noticeId' and 'chosenName'"),
                            null);
                }
                command = new GameCommand.AcknowledgeDiscoveryNaming(dto.noticeId(), dto.chosenName());
            }
            case "selectBody" -> {
                HeadlessCommandDtos.SelectBodyCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.SelectBodyCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.bodyId() == null || dto.bodyId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "selectBody requires non-blank string 'bodyId'"),
                            null);
                }
                command = new GameCommand.SelectBody(dto.bodyId());
            }
            case "hireCandidate" -> {
                HeadlessCommandDtos.HireCandidateCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.HireCandidateCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.candidateId() == null || dto.candidateId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "hireCandidate requires non-blank string 'candidateId'"),
                            null);
                }
                command = new GameCommand.HireCandidate(dto.candidateId());
            }
            case "requestCourseQuote" -> {
                HeadlessCommandDtos.RequestCourseQuoteCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.RequestCourseQuoteCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.role() == null || dto.role().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "requestCourseQuote requires non-blank string 'role'"),
                            null);
                }
                StaffRole role =
                        HeadlessWireSchema.parseTolerantStaffRole(dto.role()).orElse(null);
                if (role == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session, RejectionReason.INVALID_TARGET, "Unknown staff role: " + dto.role()),
                            null);
                }
                int devCourse = dto.developerCourse() != null ? dto.developerCourse() : 0;
                command = new GameCommand.RequestCourseQuote(role, devCourse);
            }
            case "placeFacility" -> {
                HeadlessCommandDtos.PlaceFacilityCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.PlaceFacilityCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.facilityTypeId() == null
                        || dto.facilityTypeId().isBlank()
                        || dto.bodyId() == null
                        || dto.bodyId().isBlank()
                        || dto.column() == null
                        || dto.row() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "placeFacility requires facilityTypeId, bodyId, column, and row"),
                            null);
                }
                command = new GameCommand.PlaceFacility(
                        dto.facilityTypeId(),
                        dto.bodyId(),
                        dto.column(),
                        dto.row(),
                        Boolean.TRUE.equals(dto.shiftHeld()));
            }
            case "demolishFacility" -> {
                HeadlessCommandDtos.DemolishFacilityCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.DemolishFacilityCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.facilityId() == null
                        || dto.facilityId().isBlank()
                        || dto.bodyId() == null
                        || dto.bodyId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "demolishFacility requires facilityId and bodyId"),
                            null);
                }
                command = new GameCommand.DemolishFacility(dto.facilityId(), dto.bodyId());
            }
            case "deployMinerDroid" -> {
                HeadlessCommandDtos.DeployMinerDroidCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.DeployMinerDroidCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.bodyId() == null || dto.bodyId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "deployMinerDroid requires non-blank string 'bodyId'"),
                            null);
                }
                command = new GameCommand.DeployMinerDroid(dto.bodyId());
            }
            case "setColonyTax" -> {
                HeadlessCommandDtos.SetColonyTaxCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.SetColonyTaxCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.bodyId() == null || dto.bodyId().isBlank() || dto.taxRate() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "setColonyTax requires bodyId and taxRate"),
                            null);
                }
                command = new GameCommand.SetColonyTax(dto.bodyId(), dto.taxRate());
            }
            case "openLocalActor" -> {
                HeadlessCommandDtos.OpenLocalActorCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.OpenLocalActorCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.actor() == null || dto.actor().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "openLocalActor requires non-blank string 'actor'"),
                            null);
                }
                LocalActor actor =
                        HeadlessWireSchema.parseTolerantLocalActor(dto.actor()).orElse(null);
                if (actor == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "Unknown Space Local actor: " + dto.actor()),
                            null);
                }
                command = new GameCommand.OpenLocalActor(actor);
            }
            case "chooseLocalQuestion" -> {
                HeadlessCommandDtos.ChooseLocalQuestionCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.ChooseLocalQuestionCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.questionId() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "chooseLocalQuestion requires integer 'questionId'"),
                            null);
                }
                command = new GameCommand.ChooseLocalQuestion(dto.questionId());
            }
            case "toggleResearch" -> {
                HeadlessCommandDtos.ToggleResearchCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.ToggleResearchCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.inventionId() == null || dto.inventionId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "toggleResearch requires non-blank string 'inventionId'"),
                            null);
                }
                command = new GameCommand.ToggleResearch(dto.inventionId());
            }
            case "openManufacturingEditor" -> {
                HeadlessCommandDtos.OpenManufacturingEditorCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.OpenManufacturingEditorCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.recipeId() == null || dto.recipeId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "openManufacturingEditor requires non-blank string 'recipeId'"),
                            null);
                }
                command = new GameCommand.OpenManufacturingEditor(dto.recipeId());
            }
            case "adjustManufacturingQuantity" -> {
                HeadlessCommandDtos.AdjustManufacturingQuantityCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.AdjustManufacturingQuantityCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.delta() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "adjustManufacturingQuantity requires integer 'delta'"),
                            null);
                }
                command = new GameCommand.AdjustManufacturingQuantity(dto.delta());
            }
            case "deployStockSatellite",
                    "deployCarriedSatellite",
                    "deploySpySatellite",
                    "deploySpyShip",
                    "deploySolarSatellite" -> {
                HeadlessCommandDtos.DeployStockSatelliteCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.DeployStockSatelliteCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.bodyId() == null || dto.bodyId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    commandName + " requires non-blank string 'bodyId'"),
                            null);
                }
                command = switch (commandName) {
                    case "deployStockSatellite" -> new GameCommand.DeployStockSatellite(dto.bodyId());
                    case "deployCarriedSatellite" -> new GameCommand.DeployCarriedSatellite(dto.bodyId());
                    case "deploySpySatellite" -> new GameCommand.DeploySpySatellite(dto.bodyId());
                    case "deploySpyShip" -> new GameCommand.DeploySpyShip(dto.bodyId());
                    case "deploySolarSatellite" -> new GameCommand.DeploySolarSatellite(dto.bodyId());
                    default -> throw new AssertionError(commandName);
                };
            }
            case "openGroupComposition" -> {
                HeadlessCommandDtos.OpenGroupCompositionCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.OpenGroupCompositionCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                command = new GameCommand.OpenGroupComposition(Boolean.TRUE.equals(dto.planetForceMode()));
            }
            case "selectFleetListMode" -> {
                HeadlessCommandDtos.SelectFleetListModeCommandDto dto;
                try {
                    dto = HeadlessWireSchema.COMMAND_BINDER.bind(
                            obj, HeadlessCommandDtos.SelectFleetListModeCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.listMode() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "selectFleetListMode requires non-blank string 'listMode'"),
                            null);
                }
                command = new GameCommand.SelectFleetListMode(dto.listMode());
            }
            case "selectFleetGroup" -> {
                HeadlessCommandDtos.FleetActionCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.FleetActionCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.fleetId() == null || dto.fleetId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "selectFleetGroup requires non-blank string 'fleetId'"),
                            null);
                }
                command = new GameCommand.SelectFleetGroup(dto.fleetId());
            }
            case "setNewFleetEditorName" -> {
                HeadlessCommandDtos.SetNewFleetEditorNameCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.SetNewFleetEditorNameCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.name() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "setNewFleetEditorName requires string 'name'"),
                            null);
                }
                command = new GameCommand.SetNewFleetEditorName(dto.name());
            }
            case "renameFleetGroup" -> {
                HeadlessCommandDtos.RenameFleetGroupCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.RenameFleetGroupCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.fleetId() == null || dto.fleetId().isBlank() || dto.newName() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "renameFleetGroup requires fleetId and newName"),
                            null);
                }
                command = new GameCommand.RenameFleetGroup(dto.fleetId(), dto.newName());
            }
            case "adjustGroupUnit" -> {
                HeadlessCommandDtos.AdjustGroupUnitCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.AdjustGroupUnitCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.fleetId() == null
                        || dto.fleetId().isBlank()
                        || dto.category() == null
                        || dto.shipSlot() == null
                        || dto.delta() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "adjustGroupUnit requires fleetId, category, shipSlot, and delta"),
                            null);
                }
                try {
                    FleetEquipmentCategory category = parseFleetEquipmentCategory(dto.category());
                    command = new GameCommand.AdjustGroupUnit(dto.fleetId(), category, dto.shipSlot(), dto.delta());
                } catch (IllegalArgumentException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
            }
            case "adjustGroupAttachment" -> {
                HeadlessCommandDtos.AdjustGroupAttachmentCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.AdjustGroupAttachmentCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.fleetId() == null
                        || dto.fleetId().isBlank()
                        || dto.category() == null
                        || dto.shipSlot() == null
                        || dto.weaponSlot() == null
                        || dto.delta() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "adjustGroupAttachment requires fleetId, category, shipSlot, weaponSlot, and delta"),
                            null);
                }
                try {
                    FleetEquipmentCategory category = parseFleetEquipmentCategory(dto.category());
                    command = new GameCommand.AdjustGroupAttachment(
                            dto.fleetId(), category, dto.shipSlot(), dto.weaponSlot(), dto.delta());
                } catch (IllegalArgumentException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
            }
            case "disbandFleetGroup" -> {
                HeadlessCommandDtos.FleetActionCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.FleetActionCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.fleetId() == null || dto.fleetId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "disbandFleetGroup requires non-blank string 'fleetId'"),
                            null);
                }
                command = new GameCommand.DisbandFleetGroup(dto.fleetId());
            }
            case "toggleFleetLaunchOrDock" -> {
                HeadlessCommandDtos.FleetActionCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.FleetActionCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.fleetId() == null || dto.fleetId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "toggleFleetLaunchOrDock requires non-blank string 'fleetId'"),
                            null);
                }
                command = new GameCommand.ToggleFleetLaunchOrDock(dto.fleetId());
            }
            case "orderFleetMove" -> {
                HeadlessCommandDtos.OrderFleetMoveCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.OrderFleetMoveCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.fleetId() == null
                        || dto.fleetId().isBlank()
                        || dto.targetBodyId() == null
                        || dto.targetBodyId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "orderFleetMove requires fleetId and targetBodyId"),
                            null);
                }
                command = new GameCommand.OrderFleetMove(dto.fleetId(), dto.targetBodyId());
            }
            case "deployMinerStation" -> {
                HeadlessCommandDtos.DeployMinerStationCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.DeployMinerStationCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.bodyId() == null || dto.bodyId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "deployMinerStation requires non-blank string 'bodyId'"),
                            null);
                }
                command = new GameCommand.DeployMinerStation(dto.bodyId());
            }
            case "openColonization" -> {
                HeadlessCommandDtos.OpenColonisationCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.OpenColonisationCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.bodyId() == null || dto.bodyId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "openColonization requires non-blank string 'bodyId'"),
                            null);
                }
                command = new GameCommand.OpenColonisation(dto.bodyId());
            }
            case "toggleColonizationStarter" -> {
                HeadlessCommandDtos.ToggleColonisationStarterCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.ToggleColonisationStarterCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.slotIndex() == null || dto.slotIndex() < 1 || dto.slotIndex() > 6) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "toggleColonizationStarter requires integer 'slotIndex' in 1..6"),
                            null);
                }
                command = new GameCommand.ToggleColonisationStarter(dto.slotIndex());
            }
            case "transferCargoOre" -> {
                HeadlessCommandDtos.TransferCargoOreCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.TransferCargoOreCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.fleetId() == null
                        || dto.fleetId().isBlank()
                        || dto.oreKind() == null
                        || dto.oreKind().isBlank()
                        || dto.toPlanet() == null
                        || dto.heldLeft() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "transferCargoOre requires fleetId, oreKind, toPlanet, and heldLeft"),
                            null);
                }
                OreKind oreKind =
                        HeadlessWireSchema.parseTolerantOreKind(dto.oreKind()).orElse(null);
                if (oreKind == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session, RejectionReason.INVALID_TARGET, "Unknown ore kind: " + dto.oreKind()),
                            null);
                }
                command = new GameCommand.TransferCargoOre(dto.fleetId(), oreKind, dto.toPlanet(), dto.heldLeft());
            }
            case "transferCargoItem" -> {
                HeadlessCommandDtos.TransferCargoItemCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.TransferCargoItemCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.fleetId() == null
                        || dto.fleetId().isBlank()
                        || dto.itemSlotIndex() == null
                        || dto.itemSlotIndex() < 0
                        || dto.itemSlotIndex() > 12
                        || dto.toPlanet() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "transferCargoItem requires fleetId, itemSlotIndex (0..12), and toPlanet"),
                            null);
                }
                command = new GameCommand.TransferCargoItem(dto.fleetId(), dto.itemSlotIndex(), dto.toPlanet());
            }
            case "answerAlienTalk" -> {
                HeadlessCommandDtos.AnswerAlienTalkCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.AnswerAlienTalkCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.questionId() == null || dto.questionId() <= 0) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "answerAlienTalk requires positive integer 'questionId'"),
                            null);
                }
                command = new GameCommand.AnswerAlienTalk(dto.questionId());
            }
            case "openAdvisorDialogue" -> {
                HeadlessCommandDtos.OpenAdvisorDialogueCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.OpenAdvisorDialogueCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.role() == null || dto.role().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "openAdvisorDialogue requires non-blank string 'role'"),
                            null);
                }
                StaffRole role =
                        HeadlessWireSchema.parseTolerantStaffRole(dto.role()).orElse(null);
                if (role == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session, RejectionReason.INVALID_TARGET, "Unknown staff role: " + dto.role()),
                            null);
                }
                command = new GameCommand.OpenAdvisorDialogue(role);
            }
            case "selectAdvisorMenu" -> {
                HeadlessCommandDtos.SelectAdvisorMenuCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.SelectAdvisorMenuCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.menuNumber() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "selectAdvisorMenu requires integer 'menuNumber'"),
                            null);
                }
                try {
                    command = new GameCommand.SelectAdvisorMenu(dto.menuNumber());
                } catch (IllegalArgumentException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
            }
            case "showAdvisorReply" -> {
                HeadlessCommandDtos.ShowAdvisorReplyCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.ShowAdvisorReplyCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.menuNumber() == null || dto.replyLine() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "showAdvisorReply requires integers 'menuNumber' and 'replyLine'"),
                            null);
                }
                try {
                    command = new GameCommand.ShowAdvisorReply(dto.menuNumber(), dto.replyLine());
                } catch (IllegalArgumentException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
            }
            case "switchStarMapSystem" -> {
                HeadlessCommandDtos.SwitchStarMapSystemCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.SwitchStarMapSystemCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.systemId() == null || dto.systemId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "switchStarMapSystem requires non-blank string 'systemId'"),
                            null);
                }
                command = new GameCommand.SwitchStarMapSystem(dto.systemId());
            }
            case "selectMainComputerMode" -> {
                HeadlessCommandDtos.SelectMainComputerModeCommandDto dto;
                try {
                    dto = HeadlessWireSchema.COMMAND_BINDER.bind(
                            obj, HeadlessCommandDtos.SelectMainComputerModeCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.mode() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "selectMainComputerMode requires non-blank string 'mode'"),
                            null);
                }
                command = new GameCommand.SelectMainComputerMode(dto.mode());
            }
            case "orderFleetInterstellarMove" -> {
                HeadlessCommandDtos.OrderFleetInterstellarMoveCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.OrderFleetInterstellarMoveCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.fleetId() == null
                        || dto.fleetId().isBlank()
                        || dto.systemId() == null
                        || dto.systemId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "orderFleetInterstellarMove requires non-blank strings 'fleetId' and 'systemId'"),
                            null);
                }
                command = new GameCommand.OrderFleetInterstellarMove(dto.fleetId(), dto.systemId());
            }
            case "createTradeRoute" -> {
                HeadlessCommandDtos.CreateTradeRouteCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.CreateTradeRouteCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.fleetId() == null || dto.fleetId().isBlank() || dto.stopBodyIds() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "createTradeRoute requires string 'fleetId' and array 'stopBodyIds'"),
                            null);
                }
                try {
                    command = new GameCommand.CreateTradeRoute(dto.fleetId(), dto.stopBodyIds());
                } catch (IllegalArgumentException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
            }
            case "deleteTradeRoute" -> {
                HeadlessCommandDtos.FleetActionCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.FleetActionCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.fleetId() == null || dto.fleetId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "deleteTradeRoute requires non-blank string 'fleetId'"),
                            null);
                }
                command = new GameCommand.DeleteTradeRoute(dto.fleetId());
            }
            case "initiateSpaceAttack" -> {
                HeadlessCommandDtos.InitiateSpaceAttackCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.InitiateSpaceAttackCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.targetBodyId() == null
                        || dto.targetBodyId().isBlank()
                        || dto.factionId() == null
                        || dto.factionId().isBlank()
                        || dto.forceNumber() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "initiateSpaceAttack requires 'targetBodyId', 'factionId', and integer 'forceNumber'"),
                            null);
                }
                try {
                    command =
                            new GameCommand.InitiateSpaceAttack(dto.targetBodyId(), dto.factionId(), dto.forceNumber());
                } catch (IllegalArgumentException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
            }
            case "initiateGroundAssault" -> {
                HeadlessCommandDtos.InitiateGroundAssaultCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.InitiateGroundAssaultCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.fleetId() == null
                        || dto.fleetId().isBlank()
                        || dto.targetBodyId() == null
                        || dto.targetBodyId().isBlank()) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "initiateGroundAssault requires non-blank strings 'fleetId' and 'targetBodyId'"),
                            null);
                }
                command = new GameCommand.InitiateGroundAssault(dto.fleetId(), dto.targetBodyId());
            }
            case "stepSpaceCombat" -> {
                HeadlessCommandDtos.StepSpaceCombatCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.StepSpaceCombatCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.ticks() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "stepSpaceCombat requires integer 'ticks'"),
                            null);
                }
                try {
                    command = new GameCommand.StepSpaceCombat(dto.ticks());
                } catch (IllegalArgumentException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
            }
            case "endSpaceBattle" -> {
                HeadlessCommandDtos.EndSpaceBattleCommandDto dto;
                try {
                    dto = obj.bind(HeadlessCommandDtos.EndSpaceBattleCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                if (dto.battleId() == null || dto.resultId() == null) {
                    return new LineResult(
                            syntheticRejection(
                                    session,
                                    RejectionReason.INVALID_TARGET,
                                    "endSpaceBattle requires positive integers 'battleId' and 'resultId'"),
                            null);
                }
                try {
                    command = new GameCommand.EndSpaceBattle(dto.battleId(), dto.resultId());
                } catch (IllegalArgumentException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
            }
            case "assignGroundUnitSlot",
                    "removeGroundUnitSlot",
                    "adjustGroundUnitSlot",
                    "stepGroundCombat",
                    "selectGroundUnit",
                    "issueGroundMoveOrder",
                    "issueGroundAttackOrder",
                    "toggleGroundCombatPause",
                    "endGroundBattle" -> {
                try {
                    command = parseGroundCommand(commandName, obj);
                } catch (StrictJsonException | IllegalArgumentException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
            }
            case "retryMedia",
                    "cancelMediaSelection",
                    "openMediaSelection",
                    "openNewGameSetup",
                    "openEntryDisk",
                    "advanceFromNewGameSetup",
                    "returnToEntryMenu",
                    "returnToNewGameSetup",
                    "openCampaignDisk",
                    "openColonySurface",
                    "openColonyInfo",
                    "openPersonnel",
                    "openSpaceLocal",
                    "openResearch",
                    "openInfoBuy",
                    "openStarMap",
                    "openShipInfo",
                    "openMainComputer",
                    "openMessagesLog",
                    "openPlanetForces",
                    "retreatFromSpaceCombat",
                    "cancelGroundAttack",
                    "startGroundBattle",
                    "retreatFromGroundCombat",
                    "openFleetControl",
                    "openCargoManifest",
                    "openNewFleetEditor",
                    "cancelNewFleetEditor",
                    "openDestinationPicker",
                    "cancelDestinationPicker",
                    "openTradeRouteBuilder",
                    "openTradeRouteInspector",
                    "cycleNewFleetEditorKind",
                    "commitNewFleetGroup",
                    "beginGroupRename",
                    "endGroupRename",
                    "confirmCourseQuote",
                    "cancelCourseQuote",
                    "acknowledgeAdvisorReply",
                    "acknowledgeLocalReply",
                    "closeLocalDialogue",
                    "acknowledgeAlienTalkReply",
                    "dismissAlienScene",
                    "confirmManufacturingOrder",
                    "cancelManufacturingOrder",
                    "confirmColonization",
                    "cancelColonization",
                    "returnToCommandRoom",
                    "quickSave",
                    "requestExit" -> {
                try {
                    obj.bind(HeadlessCommandDtos.BaseCommandDto.class);
                } catch (StrictJsonException ex) {
                    return new LineResult(
                            syntheticRejection(session, RejectionReason.INVALID_TARGET, ex.getMessage()), null);
                }
                command = toSimpleCommand(commandName);
            }
            default -> {
                return new LineResult(
                        syntheticRejection(
                                session, RejectionReason.UNKNOWN_COMMAND, "Unknown command: '" + commandName + "'"),
                        null);
            }
        }

        CommandOutcome outcome = session.gateway()
                .submit(new CommandEnvelope(targetSession, expectation, CommandSource.HEADLESS, command));
        ApplicationPreferences updatedPrefs = null;
        if (outcome.status() == CommandStatus.APPLIED
                && command instanceof GameCommand.SelectMediaDirectory(Path directory)) {
            try {
                updatedPrefs = preferences.withMediaDirectory(directory);
                preferencesPersistence.save(updatedPrefs);
            } catch (PreferencesException ex) {
                OperationalFailure.report(LOG, Level.WARN, "Admitted media, but failed saving preferences", ex);
                updatedPrefs = null;
            }
        }
        return new LineResult(outcome, updatedPrefs);
    }

    private static LineResult advanceHours(
            PlaySession session,
            SessionId targetSession,
            RevisionExpectation expectation,
            Phase phase,
            int hours,
            int opportunityLimit) {
        var gateway = session.gateway();
        var opportunity = new GameCommand.AdvanceOpportunity(phase);
        var before = gateway.readProjection();
        int beforeHours = elapsedHours(before);
        int elapsed = 0;
        int evaluated = 0;
        var changed = new LinkedHashSet<String>();
        RevisionExpectation nextRevision = expectation instanceof RevisionExpectation.Any
                ? new RevisionExpectation.Exact(before.revision())
                : expectation;
        CommandOutcome outcome;
        HeadlessProjectionSerialiser.AdvanceStop stop;
        while (true) {
            outcome = gateway.submit(
                    new CommandEnvelope(targetSession, nextRevision, CommandSource.HEADLESS, opportunity));
            if (outcome.status() != CommandStatus.APPLIED) {
                stop = outcome.reason() == RejectionReason.WRONG_PHASE && hasNotice(outcome.projection())
                        ? HeadlessProjectionSerialiser.AdvanceStop.BLOCKING_NOTICE
                        : HeadlessProjectionSerialiser.AdvanceStop.COMMAND_STOPPED;
                break;
            }
            changed.addAll(outcome.changedIdentities());
            evaluated++;
            elapsed = elapsedHours(outcome.projection()) - beforeHours;
            if (hasNotice(outcome.projection())) {
                stop = HeadlessProjectionSerialiser.AdvanceStop.BLOCKING_NOTICE;
                break;
            }
            if (elapsed >= hours) {
                stop = HeadlessProjectionSerialiser.AdvanceStop.HOUR_LIMIT;
                break;
            }
            if (evaluated == opportunityLimit) {
                stop = HeadlessProjectionSerialiser.AdvanceStop.OPPORTUNITY_LIMIT;
                break;
            }
            nextRevision = new RevisionExpectation.Exact(outcome.revision());
        }
        changed.addAll(outcome.changedIdentities());
        String detail = evaluated > 0
                ? "Evaluated " + evaluated + " opportunities (" + elapsed + " hours elapsed; stopped: " + stop.name()
                        + ")"
                : outcome.detail();
        var aggregate = new CommandOutcome(
                outcome.status(),
                outcome.reason(),
                detail,
                outcome.sessionId(),
                outcome.revision(),
                List.copyOf(changed),
                outcome.projection(),
                LocalisedText.NONE);
        return new LineResult(
                aggregate, null, new HeadlessProjectionSerialiser.AdvanceSummary(elapsed, evaluated, stop));
    }

    private static int elapsedHours(SessionProjection projection) {
        return projection.campaign() instanceof CampaignView.Active active ? active.elapsedHours() : 0;
    }

    private static boolean hasNotice(SessionProjection projection) {
        return projection.campaign() instanceof CampaignView.Active active
                && !(active.pendingNotice() instanceof PendingNoticeView.None);
    }

    private static LineResult handleReadQuery(
            PlaySession session,
            SessionId targetSession,
            RevisionExpectation expectation,
            String okDetail,
            boolean includeSaveSlots) {
        PlaySession.ReadQueryResult query = session.readQuery(targetSession, expectation, includeSaveSlots, okDetail);
        List<HeadlessProjectionSerialiser.SaveSlotSummaryDto> summaries =
                (includeSaveSlots && query.outcome().status() == CommandStatus.APPLIED)
                        ? toSaveSlotSummaryDtos(query.saveSlotSummaries())
                        : null;
        return new LineResult(query.outcome(), null, null, summaries);
    }

    private static List<HeadlessProjectionSerialiser.SaveSlotSummaryDto> toSaveSlotSummaryDtos(
            List<SaveSlotSummary> summaries) {
        return summaries.stream()
                .map(summary -> switch (summary) {
                    case SaveSlotSummary.Occupied occupied -> {
                        String slotKind = slotKindName(occupied.slot());
                        int slotIndex = slotIndexValue(occupied.slot());
                        GameDate d = occupied.date();
                        yield new HeadlessProjectionSerialiser.SaveSlotSummaryDto(
                                slotKind,
                                slotIndex,
                                "OCCUPIED",
                                occupied.kind().name(),
                                occupied.heroId(),
                                new HeadlessProjectionSupport.GameDateDto(d.year(), d.month(), d.day(), d.hour()),
                                occupied.credits(),
                                occupied.capturedRevision(),
                                occupied.activeScreen(),
                                null);
                    }
                    case SaveSlotSummary.Empty empty ->
                        new HeadlessProjectionSerialiser.SaveSlotSummaryDto(
                                slotKindName(empty.slot()),
                                slotIndexValue(empty.slot()),
                                "EMPTY",
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null);
                    case SaveSlotSummary.Corrupt corrupt ->
                        new HeadlessProjectionSerialiser.SaveSlotSummaryDto(
                                slotKindName(corrupt.slot()),
                                slotIndexValue(corrupt.slot()),
                                "CORRUPT",
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                corrupt.detail());
                })
                .toList();
    }

    private static String slotKindName(SaveSlot slot) {
        return switch (slot) {
            case SaveSlot.ManualSlot _ -> "MANUAL";
            case SaveSlot.RollingSlot _ -> "ROLLING";
        };
    }

    private static int slotIndexValue(SaveSlot slot) {
        return switch (slot) {
            case SaveSlot.ManualSlot(int slotIndex) -> slotIndex;
            case SaveSlot.RollingSlot() -> 0;
        };
    }

    private static GameCommand toSimpleCommand(String commandName) {
        return switch (commandName) {
            case "retryMedia" -> new GameCommand.RetryMedia();
            case "cancelMediaSelection" -> new GameCommand.CancelMediaSelection();
            case "openMediaSelection" -> new GameCommand.OpenMediaSelection();
            case "openNewGameSetup" -> new GameCommand.OpenNewGameSetup();
            case "openEntryDisk" -> new GameCommand.OpenEntryDisk();
            case "advanceFromNewGameSetup" -> new GameCommand.AdvanceFromNewGameSetup();
            case "returnToEntryMenu" -> new GameCommand.ReturnToEntryMenu();
            case "returnToNewGameSetup" -> new GameCommand.ReturnToNewGameSetup();
            case "openCampaignDisk" -> new GameCommand.OpenCampaignDisk();
            case "openColonySurface" -> new GameCommand.OpenColonySurface();
            case "openColonyInfo" -> new GameCommand.OpenColonyInfo();
            case "openPersonnel" -> new GameCommand.OpenPersonnel();
            case "openSpaceLocal" -> new GameCommand.OpenSpaceLocal();
            case "openResearch" -> new GameCommand.OpenResearch();
            case "openInfoBuy" -> new GameCommand.OpenInfoBuy();
            case "openStarMap" -> new GameCommand.OpenStarMap();
            case "openShipInfo" -> new GameCommand.OpenShipInfo();
            case "openMainComputer" -> new GameCommand.OpenMainComputer();
            case "openMessagesLog" -> new GameCommand.OpenMessagesLog();
            case "openPlanetForces" -> new GameCommand.OpenPlanetForces();
            case "retreatFromSpaceCombat" -> new GameCommand.RetreatFromSpaceCombat();
            case "cancelGroundAttack" -> new GameCommand.CancelGroundAttack();
            case "startGroundBattle" -> new GameCommand.StartGroundBattle();
            case "retreatFromGroundCombat" -> new GameCommand.RetreatFromGroundCombat();
            case "openFleetControl" -> new GameCommand.OpenFleetControl();
            case "openCargoManifest" -> new GameCommand.OpenCargoManifest();
            case "openNewFleetEditor" -> new GameCommand.OpenNewFleetEditor();
            case "cancelNewFleetEditor" -> new GameCommand.CancelNewFleetEditor();
            case "openDestinationPicker" -> new GameCommand.OpenDestinationPicker();
            case "cancelDestinationPicker" -> new GameCommand.CancelDestinationPicker();
            case "openTradeRouteBuilder" -> new GameCommand.OpenTradeRouteBuilder();
            case "openTradeRouteInspector" -> new GameCommand.OpenTradeRouteInspector();
            case "cycleNewFleetEditorKind" -> new GameCommand.CycleNewFleetEditorKind();
            case "commitNewFleetGroup" -> new GameCommand.CommitNewFleetGroup();
            case "beginGroupRename" -> new GameCommand.BeginGroupRename();
            case "endGroupRename" -> new GameCommand.EndGroupRename();
            case "confirmCourseQuote" -> new GameCommand.ConfirmCourseQuote();
            case "cancelCourseQuote" -> new GameCommand.CancelCourseQuote();
            case "acknowledgeAdvisorReply" -> new GameCommand.AcknowledgeAdvisorReply();
            case "acknowledgeLocalReply" -> new GameCommand.AcknowledgeLocalReply();
            case "closeLocalDialogue" -> new GameCommand.CloseLocalDialogue();
            case "acknowledgeAlienTalkReply" -> new GameCommand.AcknowledgeAlienTalkReply();
            case "dismissAlienScene" -> new GameCommand.DismissAlienScene();
            case "confirmManufacturingOrder" -> new GameCommand.ConfirmManufacturingOrder();
            case "cancelManufacturingOrder" -> new GameCommand.CancelManufacturingOrder();
            case "confirmColonization" -> new GameCommand.ConfirmColonisation();
            case "cancelColonization" -> new GameCommand.CancelColonisation();
            case "returnToCommandRoom" -> new GameCommand.ReturnToCommandRoom();
            case "quickSave" -> new GameCommand.QuickSave();
            case "requestExit" -> new GameCommand.RequestExit();
            default -> throw new IllegalStateException("Unexpected simple command: " + commandName);
        };
    }

    static CommandOutcome syntheticRejection(PlaySession session, RejectionReason reason, String detail) {
        SessionProjection projection = session.gateway().readProjection();
        return new CommandOutcome(
                CommandStatus.REJECTED,
                reason,
                detail,
                projection.sessionId(),
                projection.revision(),
                List.of(),
                projection,
                LocalisedText.NONE);
    }

    private static FleetEquipmentCategory parseFleetEquipmentCategory(int categoryNumber) {
        return switch (categoryNumber) {
            case 1 -> FleetEquipmentCategory.SPACE_SHIPS;
            case 2 -> FleetEquipmentCategory.TRADE_SHIPS;
            case 3 -> FleetEquipmentCategory.GROUND_UNITS;
            case 4 -> FleetEquipmentCategory.SATELLITE_CARRIER;
            default -> throw new IllegalArgumentException("Unknown fleet equipment category: " + categoryNumber);
        };
    }

    private static GroundUnitType parseGroundUnitType(int index) {
        return switch (index) {
            case 0 -> GroundUnitType.TROOPER;
            case 1 -> GroundUnitType.BATTLE_TANK;
            case 2 -> GroundUnitType.AIRCRAFT;
            case 3 -> GroundUnitType.MISSILE_LAUNCHER;
            default -> throw new IllegalArgumentException("Unknown ground unit type index: " + index);
        };
    }

    private static GameCommand parseGroundCommand(String commandName, ParsedJsonObject obj) {
        return switch (commandName) {
            case "assignGroundUnitSlot" -> {
                var dto = obj.bind(HeadlessCommandDtos.AssignGroundUnitSlotCommandDto.class);
                if (dto.unitType() == null) {
                    throw new IllegalArgumentException("assignGroundUnitSlot requires integer 'unitType' in 0..3");
                }
                yield new GameCommand.AssignGroundUnitSlot(parseGroundUnitType(dto.unitType()));
            }
            case "removeGroundUnitSlot" -> {
                var dto = obj.bind(HeadlessCommandDtos.GroundSlotCommandDto.class);
                if (dto.slotIndex() == null) {
                    throw new IllegalArgumentException("removeGroundUnitSlot requires integer 'slotIndex' in 1..20");
                }
                yield new GameCommand.RemoveGroundUnitSlot(dto.slotIndex());
            }
            case "adjustGroundUnitSlot" -> {
                var dto = obj.bind(HeadlessCommandDtos.AdjustGroundUnitSlotCommandDto.class);
                if (dto.slotIndex() == null || dto.delta() == null) {
                    throw new IllegalArgumentException(
                            "adjustGroundUnitSlot requires integer 'slotIndex' in 1..20 and 'delta' in {-1, 1}");
                }
                yield new GameCommand.AdjustGroundUnitSlot(dto.slotIndex(), dto.delta());
            }
            case "stepGroundCombat" -> {
                var dto = obj.bind(HeadlessCommandDtos.StepSpaceCombatCommandDto.class);
                if (dto.ticks() == null) {
                    throw new IllegalArgumentException("stepGroundCombat requires integer 'ticks' in 1..10000");
                }
                yield new GameCommand.StepGroundCombat(dto.ticks());
            }
            case "selectGroundUnit" -> {
                var dto = obj.bind(HeadlessCommandDtos.SelectGroundUnitCommandDto.class);
                if (dto.ownSide() == null || dto.slotIndex() == null) {
                    throw new IllegalArgumentException(
                            "selectGroundUnit requires boolean 'ownSide' and integer 'slotIndex' in 0..21");
                }
                yield new GameCommand.SelectGroundUnit(dto.ownSide(), dto.slotIndex());
            }
            case "issueGroundMoveOrder" -> {
                var dto = obj.bind(HeadlessCommandDtos.IssueGroundMoveOrderCommandDto.class);
                if (dto.slotIndex() == null || dto.targetX() == null || dto.targetY() == null) {
                    throw new IllegalArgumentException(
                            "issueGroundMoveOrder requires integer 'slotIndex', 'targetX', and 'targetY'");
                }
                yield new GameCommand.IssueGroundMoveOrder(dto.slotIndex(), dto.targetX(), dto.targetY());
            }
            case "issueGroundAttackOrder" -> {
                var dto = obj.bind(HeadlessCommandDtos.IssueGroundAttackOrderCommandDto.class);
                if (dto.slotIndex() == null || dto.targetSlotIndex() == null) {
                    throw new IllegalArgumentException(
                            "issueGroundAttackOrder requires integer 'slotIndex' and 'targetSlotIndex'");
                }
                yield new GameCommand.IssueGroundAttackOrder(dto.slotIndex(), dto.targetSlotIndex());
            }
            case "toggleGroundCombatPause" -> {
                var dto = obj.bind(HeadlessCommandDtos.ToggleGroundCombatPauseCommandDto.class);
                if (dto.paused() == null) {
                    throw new IllegalArgumentException("toggleGroundCombatPause requires boolean 'paused'");
                }
                yield new GameCommand.ToggleGroundCombatPause(dto.paused());
            }
            case "endGroundBattle" -> {
                var dto = obj.bind(HeadlessCommandDtos.EndSpaceBattleCommandDto.class);
                if (dto.battleId() == null || dto.resultId() == null) {
                    throw new IllegalArgumentException(
                            "endGroundBattle requires positive integers 'battleId' and 'resultId'");
                }
                yield new GameCommand.EndGroundBattle(dto.battleId(), dto.resultId());
            }
            default -> throw new AssertionError(commandName);
        };
    }
}
