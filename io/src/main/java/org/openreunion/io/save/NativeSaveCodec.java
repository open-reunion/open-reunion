package org.openreunion.io.save;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.facilities.ColonySetupTask;
import org.openreunion.forces.Forces;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.io.save.ColonyEconomySaveCodec.FacilitiesDto;
import org.openreunion.io.save.ColonyEconomySaveCodec.ManufacturingDto;
import org.openreunion.io.save.ColonyEconomySaveCodec.ParsedColonies;
import org.openreunion.io.save.ColonyEconomySaveCodec.SavedColonyDto;
import org.openreunion.io.save.ColonyEconomySaveCodec.SavedStoresDto;
import org.openreunion.io.save.ColonyEconomySaveCodec.TreasuryDto;
import org.openreunion.io.save.PersonnelAndSpaceLocalSaveCodec.SavedPersonnelDto;
import org.openreunion.io.save.PersonnelAndSpaceLocalSaveCodec.SavedSpaceLocalDto;
import org.openreunion.io.save.SaveCodecSupport.DateDto;
import org.openreunion.io.save.StoryAndInvariantSaveCodec.SavedStoryDto;
import org.openreunion.io.save.StrategicStateCodec.ForcesDto;
import org.openreunion.io.save.StrategicStateCodec.PoliticsDto;
import org.openreunion.io.save.UniverseAndTechnologySaveCodec.SavedTechnologyDto;
import org.openreunion.io.save.UniverseAndTechnologySaveCodec.SavedUniverseDto;
import org.openreunion.io.save.UniverseAndTechnologySaveCodec.TechnologyDto;
import org.openreunion.io.save.UniverseAndTechnologySaveCodec.UniverseDto;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.FacilityEntry;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.MessageLogEntry;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.ReconDetail;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.stores.OreStock;
import org.openreunion.stores.StorageAlertState;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;

/** Encodes and detached-validates {@link CampaignSnapshot} payloads inside {@link NativeSaveEnvelope}. */
public final class NativeSaveCodec {
    private NativeSaveCodec() {}

    /** Integrity-checked and semantically validated native save decode result. */
    public record DecodedSave(SaveKind kind, CampaignSnapshot snapshot, String sha256) {}

    /** Encodes {@code snapshot} with {@code kind} into canonical UTF-8 JSON bytes with SHA-256 checksum. */
    public static byte[] encode(SaveKind kind, CampaignSnapshot snapshot) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(snapshot, "snapshot");
        validateCaptureKind(kind, snapshot);
        if (snapshot.facilities().size() > ColonyEconomySaveCodec.MAX_FACILITY_INSTANCES) {
            throw new StrictJsonException(
                    "Facility count exceeds maximum limit " + ColonyEconomySaveCodec.MAX_FACILITY_INSTANCES);
        }
        return NativeSaveEnvelope.write(
                toEnvelopeKind(kind), toPayloadMap(snapshot), SaveWireSchema.BINDER, JsonBudget.NATIVE_SAVE);
    }

    /** Parses, integrity-checks, and detached-validates a native save byte array against {@code catalogue}. */
    public static DecodedSave decode(byte[] bytes, DefinitionCatalogue catalogue) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(catalogue, "catalogue");

        NativeSaveEnvelope.Decoded decoded = NativeSaveEnvelope.read(bytes, JsonBudget.NATIVE_SAVE);
        PayloadDto dto = parsePayloadDto(decoded.payload());
        CampaignSnapshot snapshot = validateAndBuild(decoded.payload(), dto, catalogue);
        SaveKind kind = fromEnvelopeKind(decoded.kind());
        validateCaptureKind(kind, snapshot);
        return new DecodedSave(kind, snapshot, decoded.sha256());
    }

    private static PayloadDto parsePayloadDto(ParsedJsonObject payload) {
        PayloadDto dto = SaveWireSchema.BINDER.bind(payload, PayloadDto.class);
        if (dto.campaignId() == null
                || dto.capturedRevision() == null
                || dto.hero() == null
                || dto.improvements() == null
                || dto.ruleSet() == null
                || dto.catalogueSetId() == null
                || dto.catalogueFingerprint() == null
                || dto.session() == null
                || dto.treasury() == null
                || dto.stores() == null
                || dto.manufacturing() == null
                || dto.story() == null
                || dto.allocators() == null
                || dto.facilities() == null
                || dto.technology() == null
                || dto.universe() == null) {
            throw new StrictJsonException("Native save payload is missing required fields");
        }
        return dto;
    }

    private static void validateCaptureKind(SaveKind kind, CampaignSnapshot snapshot) {
        if (kind != SaveKind.MANUAL && !snapshot.improvements().isEnabled(Improvement.AUTOSAVE)) {
            throw new StrictJsonException("Rolling save requires the Autosave Improvement");
        }
        if (snapshot.continuation() == ContinuationKind.HOUR_READY && kind != SaveKind.AUTOSAVE) {
            throw new StrictJsonException("Hour-ready continuation requires an autosave capture");
        }
        if (kind == SaveKind.QUICK_SAVE
                && (snapshot.admittedContext() != Context.RUNNING || snapshot.admittedPhase() != Phase.WAITING)) {
            throw new StrictJsonException("Quick-save requires a waiting boundary with the clock running");
        }
    }

    private static CampaignSnapshot validateAndBuild(
            ParsedJsonObject payload, PayloadDto dto, DefinitionCatalogue catalogue) {
        try {
            if (!UUID.fromString(dto.campaignId()).toString().equals(dto.campaignId())) {
                throw new IllegalArgumentException("Noncanonical campaign ID");
            }
        } catch (IllegalArgumentException ex) {
            throw new StrictJsonException("Invalid campaignId UUID", ex);
        }
        if (!CampaignSnapshot.RULE_SET_ID.equals(dto.ruleSet().id())
                || dto.ruleSet().revision() == null
                || dto.ruleSet().revision() != CampaignSnapshot.RULE_SET_REVISION) {
            throw new StrictJsonException("Unsupported ruleSet identity or revision");
        }
        if (!catalogue.catalogueSetId().equals(dto.catalogueSetId())
                || !catalogue.semanticFingerprint().equals(dto.catalogueFingerprint())) {
            throw new StrictJsonException("Incompatible catalogue identity or semantic fingerprint");
        }
        if (!"hero-1".equals(dto.hero()) && !"hero-2".equals(dto.hero())) {
            throw new StrictJsonException("Unsupported hero identifier: " + dto.hero());
        }

        ImprovementSelections improvements = parseImprovements(dto.improvements());
        if (!improvements.isEnabled(Improvement.EXTENDED_BUILDINGS)) {
            payload.enforceBudget(JsonBudget.NATIVE_SAVE_STANDARD);
        }
        SavedSessionDto sessionDto = requireSession(dto.session());
        GameDate date = SaveCodecSupport.parseDate(sessionDto.date());
        ContinuationKind continuation = sessionDto.continuation();
        Phase admittedPhase = sessionDto.boundary().inputPhase();
        Context admittedContext = sessionDto.context().clock();
        String activeScreen =
                SaveWireSchema.decodeSavedScreen(sessionDto.context().screen());

        OreAmounts homeOres = SaveCodecSupport.parseHomeOres(dto.stores().homeOres());
        if (dto.treasury().credits() == null
                || dto.treasury().carry() == null
                || dto.manufacturing().rate() == null
                || dto.story() == null
                || dto.story().grade() == null
                || dto.story().sampledDeadline() == null
                || dto.story().satelliteTheftDone() == null
                || dto.story().satelliteTheftTimer() == null) {
            throw new StrictJsonException("Missing required economic or story fields");
        }

        long facilityAllocatorLast = parseAllocatorSequence(dto.allocators().facility(), "facility");
        long noticeAllocatorLast = parseAllocatorSequence(dto.allocators().notice(), "notice");

        List<FacilityEntry> facilities = ColonyEconomySaveCodec.parseFacilities(
                payload, dto.facilities(), catalogue, improvements, facilityAllocatorLast);
        SavedTechnologyDto savedTech = SaveCodecSupport.required(dto.technology(), "technology");
        var plainTech = new TechnologyDto(savedTech.states(), savedTech.work(), savedTech.ideas());
        List<InventionEntry> inventions = UniverseAndTechnologySaveCodec.parseTechnology(plainTech, catalogue);
        SavedUniverseDto savedUniverse = SaveCodecSupport.required(dto.universe(), "universe");
        var plainUniverse = new UniverseDto(
                savedUniverse.names(),
                savedUniverse.systemKnowledge(),
                savedUniverse.planetKnowledge(),
                savedUniverse.bodyKnowledge());
        UniverseKnowledge parsedUniverse = UniverseAndTechnologySaveCodec.parseUniverse(plainUniverse, catalogue);

        try {
            ParsedJsonObject rawSession = payload.requireObject("session");
            BodyRef selectedBody = sessionDto.selectedBody();
            catalogue.bodyByRef(selectedBody);
            Optional<GameDate> lastDiscoveryDate =
                    parseTaggedDate(rawSession.requireObject("lastDiscoveryDate"), sessionDto.lastDiscoveryDate());
            var politics = StrategicStateCodec.politics(payload.requireObject("politics"), dto.politics(), catalogue);
            var forceAllocators = new StrategicStateCodec.AllocatorsDto(
                    dto.allocators().localForce(),
                    dto.allocators().foreignForces(),
                    dto.allocators().playerFleet());
            var forces = StrategicStateCodec.savedForces(
                    payload.requireObject("forces"), dto.forces(), politics, forceAllocators, catalogue);
            FleetListMode fleetListMode = sessionDto.fleetListMode();
            String selectedMobileFleetId = sessionDto.selectedMobileFleetId();
            String selectedPlanetForceId = sessionDto.selectedPlanetForceId();
            validateActiveScreenSelection(
                    activeScreen, forces, fleetListMode, selectedMobileFleetId, selectedPlanetForceId, improvements);
            SystemId selectedSystemId = sessionDto.selectedStarMapSystemId();
            catalogue.system(selectedSystemId);
            String selectedStarMapSystemId = selectedSystemId.value();
            if (parsedUniverse.systems().getOrDefault(selectedSystemId, SystemKnowledge.HIDDEN)
                    == SystemKnowledge.HIDDEN) {
                throw new StrictJsonException("Undiscovered selectedStarMapSystemId: " + selectedStarMapSystemId);
            }
            SettledInteraction interaction =
                    parseSettledInteraction(rawSession.requireObject("interaction"), sessionDto.interaction());
            var parsed = parseSavedStrategic(
                    payload,
                    dto.colonies(),
                    dto.facilities(),
                    dto.personnel(),
                    savedTech,
                    inventions,
                    savedUniverse,
                    dto.story(),
                    sessionDto.messages(),
                    dto.manufacturing(),
                    dto.stores(),
                    dto.treasury().carry(),
                    dto.spaceLocal(),
                    selectedBody,
                    lastDiscoveryDate,
                    fleetListMode,
                    selectedMobileFleetId,
                    selectedPlanetForceId,
                    interaction,
                    selectedStarMapSystemId,
                    improvements,
                    catalogue);
            var localAvail = parsed.records().localAvailability();
            StoryAndInvariantSaveCodec.validateAlienTalkInvariants(
                    interaction,
                    parsedUniverse,
                    inventions,
                    politics,
                    forces,
                    parsed.records().items(),
                    parsed.economy().personnel(),
                    parsed.economy().storyClocks(),
                    localAvail);
            PersonnelAndSpaceLocalSaveCodec.validateSpaceLocalInvariants(
                    parsed.economy().spaceLocal(), localAvail, politics);
            if (parsed.economy().storyClocks().antaresDestroyed()) {
                StoryAndInvariantSaveCodec.validateDestroyedAntaresInvariants(
                        selectedBody,
                        politics,
                        forces,
                        facilities,
                        parsed.records(),
                        parsed.economy(),
                        improvements,
                        catalogue);
            }
            return new CampaignSnapshot(
                    dto.campaignId(),
                    dto.capturedRevision(),
                    dto.hero(),
                    improvements,
                    dto.ruleSet().id(),
                    dto.ruleSet().revision(),
                    dto.catalogueSetId(),
                    dto.catalogueFingerprint(),
                    date,
                    sessionDto.boundary().opportunityCounter(),
                    continuation,
                    admittedPhase,
                    admittedContext,
                    activeScreen,
                    dto.treasury().credits(),
                    homeOres,
                    dto.manufacturing().rate(),
                    dto.story().grade(),
                    dto.story().sampledDeadline(),
                    sessionDto.elapsedHours(),
                    parsedUniverse,
                    facilities,
                    facilityAllocatorLast,
                    inventions,
                    noticeAllocatorLast,
                    new StrategicState(politics, forces, parsed.records(), parsed.economy()));
        } catch (IllegalArgumentException ex) {
            throw new StrictJsonException("Invalid campaign snapshot invariant: " + ex.getMessage(), ex);
        }
    }

    private static void validateActiveScreenSelection(
            String activeScreen,
            Forces forces,
            FleetListMode fleetListMode,
            String selectedMobileFleetId,
            String selectedPlanetForceId,
            ImprovementSelections improvements) {
        if (!selectedMobileFleetId.isEmpty()) {
            EntityId mobileId = EntityId.of(EntityKind.PLAYER_FLEET, EntityId.parseSequence(selectedMobileFleetId));
            if (forces.playerFleet(mobileId).isEmpty()) {
                throw new StrictJsonException("Dangling selectedMobileFleetId: " + selectedMobileFleetId);
            }
        }
        if (!selectedPlanetForceId.isEmpty()) {
            EntityId localId = EntityId.of(EntityKind.LOCAL_FORCE, EntityId.parseSequence(selectedPlanetForceId));
            boolean exists = forces.localForces().stream().anyMatch(e -> e.id().equals(localId));
            if (!exists) {
                throw new StrictJsonException("Dangling selectedPlanetForceId: " + selectedPlanetForceId);
            }
        }
        if (!forces.fleetAccess() && !forces.playerFleets().isEmpty()) {
            throw new StrictJsonException("Saved playerGroups require fleetAccess=true");
        }
        if (("FLEET_CONTROL".equals(activeScreen) || "CARGO_MANIFEST".equals(activeScreen))
                && (!forces.fleetAccess()
                        || fleetListMode != FleetListMode.MOBILE
                        || selectedMobileFleetId.isEmpty())) {
            throw new StrictJsonException("Saved screen " + activeScreen + " requires unlocked mobile fleet selection");
        }
        if ("GROUP_COMPOSITION".equals(activeScreen)) {
            switch (fleetListMode) {
                case MOBILE -> {
                    if (!forces.fleetAccess() || selectedMobileFleetId.isEmpty()) {
                        throw new StrictJsonException(
                                "Saved GROUP_COMPOSITION mobile mode requires unlocked mobile fleet selection");
                    }
                }
                case LOCAL -> {
                    if (selectedPlanetForceId.isEmpty()) {
                        throw new StrictJsonException(
                                "Saved GROUP_COMPOSITION local mode requires selectedPlanetForceId");
                    }
                }
            }
        }
        if ("TRADE_ROUTE_INSPECTOR".equals(activeScreen)) {
            if (!improvements.isEnabled(Improvement.TRADE_ROUTES)) {
                throw new StrictJsonException("Saved TRADE_ROUTE_INSPECTOR requires improvement.trade-routes");
            }
            if (!forces.fleetAccess() || fleetListMode != FleetListMode.MOBILE || selectedMobileFleetId.isEmpty()) {
                throw new StrictJsonException(
                        "Saved TRADE_ROUTE_INSPECTOR requires unlocked mobile TRADE fleet selection");
            }
            EntityId selId = EntityId.of(EntityKind.PLAYER_FLEET, EntityId.parseSequence(selectedMobileFleetId));
            var selFleet = forces.playerFleet(selId)
                    .orElseThrow(() -> new StrictJsonException("Dangling TRADE_ROUTE_INSPECTOR fleet"));
            if (selFleet.value().kind() != FleetKind.TRADE) {
                throw new StrictJsonException("Saved TRADE_ROUTE_INSPECTOR requires a TRADE fleet");
            }
        }
    }

    private static ImprovementSelections parseImprovements(List<String> ids) {
        var selections = ImprovementSelections.allOff();
        var seen = EnumSet.noneOf(Improvement.class);
        for (String id : ids) {
            if (id == null) {
                throw new StrictJsonException("Improvement identifier cannot be null");
            }
            Improvement improvement = Improvement.fromId(id)
                    .orElseThrow(() -> new StrictJsonException("Unsupported Improvement identifier: " + id));
            if (!seen.add(improvement)) {
                throw new StrictJsonException("Duplicate Improvement identifier: " + id);
            }
            selections = selections.with(improvement, true);
        }
        return selections;
    }

    private static SavedSessionDto requireSession(SavedSessionDto session) {
        if (session.date() == null
                || session.continuation() == null
                || session.boundary() == null
                || session.boundary().opportunityCounter() == null
                || session.boundary().inputPhase() == null
                || session.context() == null
                || session.context().clock() == null
                || session.context().screen() == null
                || session.elapsedHours() == null
                || session.selectedBody() == null
                || session.lastDiscoveryDate() == null
                || session.messages() == null
                || session.fleetListMode() == null
                || session.selectedMobileFleetId() == null
                || session.selectedPlanetForceId() == null
                || session.interaction() == null
                || session.selectedStarMapSystemId() == null) {
            throw new StrictJsonException("Missing required session fields");
        }
        return session;
    }

    private static SettledInteraction parseSettledInteraction(ParsedJsonObject raw, InteractionDto dto) {
        String kind = SaveCodecSupport.required(dto.kind(), "interaction.kind");
        return switch (kind) {
            case "none" -> {
                raw.requireFields(Set.of("kind"));
                yield new SettledInteraction.None();
            }
            case "alien-talk" -> {
                boolean locked = parseInteractionPhase(dto.phase());
                int talkId = SaveCodecSupport.required(dto.talkId(), "interaction.talkId");
                int menuNumber = SaveCodecSupport.required(dto.menuNumber(), "interaction.menuNumber");
                if (!locked) {
                    raw.requireFields(Set.of("kind", "phase", "talkId", "menuNumber"));
                    yield new SettledInteraction.AlienTalk(talkId, menuNumber, false, 0, 0, 0);
                }
                raw.requireFields(Set.of(
                        "kind", "phase", "talkId", "menuNumber", "selectedQuestion", "replyLine", "nextMenuNumber"));
                int selectedQuestion =
                        SaveCodecSupport.required(dto.selectedQuestion(), "interaction.selectedQuestion");
                int replyLine = SaveCodecSupport.required(dto.replyLine(), "interaction.replyLine");
                int nextMenuNumber = SaveCodecSupport.required(dto.nextMenuNumber(), "interaction.nextMenuNumber");
                yield new SettledInteraction.AlienTalk(
                        talkId, menuNumber, true, selectedQuestion, replyLine, nextMenuNumber);
            }
            case "advisor" -> {
                boolean locked = parseInteractionPhase(dto.phase());
                StaffRole role = SaveCodecSupport.required(dto.role(), "interaction.role");
                int menuNumber = SaveCodecSupport.required(dto.menuNumber(), "interaction.menuNumber");
                if (!locked) {
                    raw.requireFields(Set.of("kind", "phase", "role", "menuNumber"));
                    yield new SettledInteraction.Advisor(role, menuNumber, false, 0);
                }
                raw.requireFields(Set.of("kind", "phase", "role", "menuNumber", "replyLine"));
                int replyLine = SaveCodecSupport.required(dto.replyLine(), "interaction.replyLine");
                yield new SettledInteraction.Advisor(role, menuNumber, true, replyLine);
            }
            case "space-local" -> {
                boolean locked = parseInteractionPhase(dto.phase());
                raw.requireFields(Set.of("kind", "phase"));
                yield new SettledInteraction.SpaceLocal(locked);
            }
            default -> throw new StrictJsonException("Unsupported session interaction kind: " + kind);
        };
    }

    private static boolean parseInteractionPhase(String rawPhase) {
        String phase = SaveCodecSupport.required(rawPhase, "interaction.phase");
        return switch (phase) {
            case "choice-ready" -> false;
            case "locked-reply" -> true;
            default -> throw new StrictJsonException("Unsupported session interaction phase: " + phase);
        };
    }

    private static Optional<GameDate> parseTaggedDate(ParsedJsonObject raw, TaggedDateDto dto) {
        SaveCodecSupport.required(dto, "lastDiscoveryDate");
        return switch (SaveCodecSupport.required(dto.kind(), "lastDiscoveryDate.kind")) {
            case "none" -> {
                raw.requireFields(Set.of("kind"));
                yield Optional.empty();
            }
            case "date" -> {
                raw.requireFields(Set.of("kind", "year", "month", "day", "hour"));
                yield Optional.of(
                        SaveCodecSupport.parseDate(new DateDto(dto.year(), dto.month(), dto.day(), dto.hour())));
            }
            default -> throw new StrictJsonException("Unsupported lastDiscoveryDate kind: " + dto.kind());
        };
    }

    private record ParsedStrategic(OpeningRecords records, RetainedEconomyState economy) {}

    private static ParsedStrategic parseSavedStrategic(
            ParsedJsonObject payload,
            List<SavedColonyDto> colonyDtos,
            FacilitiesDto facilities,
            SavedPersonnelDto personnel,
            SavedTechnologyDto technology,
            List<InventionEntry> parsedInventions,
            SavedUniverseDto universe,
            SavedStoryDto story,
            List<MessageLogEntryDto> messageDtos,
            ManufacturingDto manufacturing,
            SavedStoresDto stores,
            int treasuryCarry,
            SavedSpaceLocalDto spaceLocal,
            BodyRef selectedBody,
            Optional<GameDate> lastDiscoveryDate,
            FleetListMode fleetListMode,
            String selectedMobileFleetId,
            String selectedPlanetForceId,
            SettledInteraction interaction,
            String selectedStarMapSystemId,
            ImprovementSelections improvements,
            DefinitionCatalogue catalogue) {
        SaveCodecSupport.required(colonyDtos, "colonies");
        SaveCodecSupport.required(facilities, "facilities");
        SaveCodecSupport.required(technology, "technology");
        SaveCodecSupport.required(universe, "universe");
        SaveCodecSupport.required(story, "story");
        SaveCodecSupport.required(messageDtos, "messages");
        SaveCodecSupport.required(manufacturing, "manufacturing");
        SaveCodecSupport.required(stores, "stores");
        SaveCodecSupport.required(personnel, "personnel");
        SaveCodecSupport.required(spaceLocal, "space Local");

        ParsedColonies colonies =
                ColonyEconomySaveCodec.parseSavedColonies(payload.requireObjectList("colonies"), colonyDtos, catalogue);
        List<ColonySetupTask> starterTasks = ColonyEconomySaveCodec.parseStarterTasks(
                facilities.starterTasks(), catalogue, colonies.seedColonies(), colonies.colonyDetails());
        Map<BodyRef, OreStock> remoteOres = ColonyEconomySaveCodec.parseRemoteOres(stores, catalogue);
        List<StorageAlertState.Entry> storageAlerts = ColonyEconomySaveCodec.parseStorageAlerts(stores, catalogue);
        PersonnelSnapshot parsedPersonnel = PersonnelAndSpaceLocalSaveCodec.parseSavedPersonnel(
                payload.requireObject("personnel"), personnel, improvements);
        PersonnelAndSpaceLocalSaveCodec.validateAdvisorInteraction(interaction, parsedPersonnel);
        SpaceLocalSnapshot parsedSpaceLocal =
                PersonnelAndSpaceLocalSaveCodec.parseSavedSpaceLocal(payload.requireObject("spaceLocal"), spaceLocal);
        PersonnelAndSpaceLocalSaveCodec.validateSpaceLocalInteraction(interaction, parsedSpaceLocal);
        String activeResearch = UniverseAndTechnologySaveCodec.validateActiveResearch(technology, parsedInventions);
        boolean satelliteTheftDone = SaveCodecSupport.required(story.satelliteTheftDone(), "story.satelliteTheftDone");
        int satelliteTheftTimer =
                SaveCodecSupport.requireStoryTimer(story.satelliteTheftTimer(), "story.satelliteTheftTimer");
        StoryClockState storyClocks = StoryAndInvariantSaveCodec.parseStoryClocks(story);
        List<ReconDetail> reconDetails =
                UniverseAndTechnologySaveCodec.parseReconDetails(universe.reconDetails(), catalogue);
        List<MessageLogEntry> messages =
                parseMessages(payload.requireObject("session").requireObjectList("messages"), messageDtos);
        List<OpeningRecords.Deployment> parsedDeployments = ColonyEconomySaveCodec.parseDeployments(
                payload.requireObject("facilities").requireObjectList("deployments"), facilities.deployments());
        var records = ColonyEconomySaveCodec.validateCommonOpeningRecords(
                new OpeningRecords(
                        colonies.seedColonies(),
                        parsedDeployments,
                        ColonyEconomySaveCodec.requireSignedShortValues(
                                facilities.retainedConstructionPower(), "retained construction power"),
                        SaveCodecSupport.required(personnel.candidateMemory(), "candidate memory"),
                        ColonyEconomySaveCodec.requireQuantities(technology.work(), "technology work"),
                        ColonyEconomySaveCodec.requireQuantities(manufacturing.queue(), "manufacturing queue"),
                        ColonyEconomySaveCodec.requireQuantities(manufacturing.pieceWork(), "manufacturing piece work"),
                        ColonyEconomySaveCodec.requireQuantities(stores.items(), "item stock"),
                        PersonnelAndSpaceLocalSaveCodec.parseLocalAvailability(spaceLocal.availability())),
                catalogue);
        var economy = new RetainedEconomyState(
                treasuryCarry,
                remoteOres,
                storageAlerts,
                colonies.colonyDetails(),
                parsedPersonnel,
                parsedSpaceLocal,
                lastDiscoveryDate,
                selectedBody,
                activeResearch,
                satelliteTheftDone,
                satelliteTheftTimer,
                reconDetails,
                messages,
                fleetListMode,
                selectedMobileFleetId,
                selectedPlanetForceId,
                storyClocks,
                interaction,
                selectedStarMapSystemId,
                starterTasks);
        return new ParsedStrategic(records, economy);
    }

    private static List<MessageLogEntry> parseMessages(
            List<ParsedJsonObject> rawMessages, List<MessageLogEntryDto> messageDtos) {
        if (messageDtos.size() > RetainedEconomyState.MAX_MESSAGES) {
            throw new StrictJsonException("Session message log exceeds maximum entries");
        }
        if (rawMessages.size() != messageDtos.size()) {
            throw new StrictJsonException("Session message log row count mismatch");
        }
        var out = new ArrayList<MessageLogEntry>(messageDtos.size());
        for (int i = 0; i < messageDtos.size(); i++) {
            MessageLogEntryDto dto = messageDtos.get(i);
            SaveCodecSupport.required(dto, "message log entry");
            String kind = SaveCodecSupport.required(dto.kind(), "message.kind");
            if (kind.isBlank()) {
                throw new StrictJsonException("Blank message.kind");
            }
            ParsedJsonObject rawDetail = rawMessages.get(i).requireObject("detail");
            LocalisedText detail = LocalisedTextCodec.decode(rawDetail);
            int messageLine = SaveCodecSupport.required(dto.messageLine(), "message.messageLine");
            try {
                out.add(new MessageLogEntry(
                        SaveCodecSupport.required(dto.year(), "message.year"),
                        SaveCodecSupport.required(dto.month(), "message.month"),
                        SaveCodecSupport.required(dto.day(), "message.day"),
                        SaveCodecSupport.required(dto.hour(), "message.hour"),
                        kind,
                        SaveCodecSupport.required(dto.bodyId(), "message.bodyId"),
                        SaveCodecSupport.required(dto.subjectId(), "message.subjectId"),
                        detail,
                        messageLine));
            } catch (IllegalArgumentException ex) {
                throw new StrictJsonException("Invalid message log entry: " + ex.getMessage(), ex);
            }
        }
        return out;
    }

    private static long parseAllocatorSequence(String decimal, String label) {
        if (decimal == null) {
            throw new StrictJsonException("Missing allocator sequence for " + label);
        }
        if ("0".equals(decimal)) {
            return 0L;
        }
        try {
            return EntityId.parseSequence(decimal);
        } catch (IllegalArgumentException ex) {
            throw new StrictJsonException("Invalid allocator sequence for " + label, ex);
        }
    }

    private static Map<String, Object> toPayloadMap(CampaignSnapshot s) {
        var payload = new LinkedHashMap<String, Object>();
        payload.put("campaignId", s.campaignId());
        payload.put("capturedRevision", s.capturedRevision());
        payload.put("hero", s.heroId());

        var improvements = new ArrayList<String>();
        for (Improvement imp : Improvement.values()) {
            if (s.improvements().isEnabled(imp)) {
                improvements.add(imp.stableId());
            }
        }
        payload.put("improvements", improvements);

        var ruleSet = new LinkedHashMap<String, Object>();
        ruleSet.put("id", s.ruleSetId());
        ruleSet.put("revision", s.ruleSetRevision());
        payload.put("ruleSet", ruleSet);

        payload.put("catalogueSetId", s.catalogueSetId());
        payload.put("catalogueFingerprint", s.catalogueFingerprint());

        var economy = s.strategic().economy();
        var session = new LinkedHashMap<String, Object>();
        session.put("date", SaveCodecSupport.encodeDate(s.date()));
        session.put("boundary", Map.of("opportunityCounter", s.opportunityCounter(), "inputPhase", s.admittedPhase()));
        session.put("continuation", s.continuation());
        session.put(
                "context",
                Map.of("clock", s.admittedContext(), "screen", SaveWireSchema.encodeSavedScreen(s.activeScreen())));
        session.put("elapsedHours", s.elapsedHours());
        session.put("selectedBody", economy.selectedBody());
        session.put(
                "lastDiscoveryDate",
                economy.lastDiscoveryDate()
                        .<Map<String, Object>>map(d -> Map.of(
                                "kind", "date", "year", d.year(), "month", d.month(), "day", d.day(), "hour", d.hour()))
                        .orElseGet(() -> Map.of("kind", "none")));
        session.put("fleetListMode", economy.activeFleetListMode());
        session.put("selectedMobileFleetId", economy.selectedMobileFleetId());
        session.put("selectedPlanetForceId", economy.selectedPlanetForceId());
        session.put("selectedStarMapSystemId", economy.selectedStarMapSystemId());
        session.put("interaction", encodeInteraction(economy.interaction()));
        payload.put("session", session);

        payload.put("universe", UniverseAndTechnologySaveCodec.encodeUniverse(s.universe(), economy.reconDetails()));
        var strategic = s.strategic();
        var records = strategic.records();
        payload.put("politics", StrategicStateCodec.encode(strategic.politics()));
        payload.put("colonies", ColonyEconomySaveCodec.encodeColonies(records.colonies(), economy.colonyDetails()));
        payload.put(
                "personnel",
                PersonnelAndSpaceLocalSaveCodec.encodePersonnel(economy.personnel(), records.candidateMemory()));
        payload.put("forces", StrategicStateCodec.encode(strategic.forces()));
        payload.put(
                "spaceLocal",
                PersonnelAndSpaceLocalSaveCodec.encodeSpaceLocal(economy.spaceLocal(), records.localAvailability()));
        payload.put("treasury", ColonyEconomySaveCodec.encodeTreasury(s.credits(), economy.treasuryCarry()));
        payload.put(
                "stores",
                ColonyEconomySaveCodec.encodeStores(
                        s.homeOres(), economy.remoteOres(), records.items(), economy.storageAlertState()));
        payload.put(
                "manufacturing",
                ColonyEconomySaveCodec.encodeManufacturing(s.productionRate(), records.queue(), records.pieceWork()));
        payload.put(
                "story",
                StoryAndInvariantSaveCodec.encodeStory(
                        s.storyGrade(),
                        s.sampledDeadline(),
                        economy.satelliteTheftDone(),
                        economy.satelliteTheftTimer(),
                        economy.storyClocks()));

        var allocators = new LinkedHashMap<String, Object>();
        allocators.put("facility", Long.toUnsignedString(s.facilityAllocatorLastSequence()));
        allocators.put("notice", Long.toUnsignedString(s.noticeAllocatorLastSequence()));
        var forceAllocators = StrategicStateCodec.allocators(strategic.forces());
        allocators.put("localForce", forceAllocators.local());
        allocators.put("foreignForces", forceAllocators.foreign());
        allocators.put("playerFleet", forceAllocators.playerFleets());
        payload.put("allocators", allocators);

        payload.put(
                "facilities",
                ColonyEconomySaveCodec.encodeFacilities(
                        s.facilities(),
                        records.deployments(),
                        records.retainedConstructionPower(),
                        economy.starterTasks()));
        payload.put(
                "technology",
                UniverseAndTechnologySaveCodec.encodeTechnology(
                        s.inventions(), records.researchWork(), economy.activeResearchId()));
        session.put("messages", encodeMessages(economy.messages()));
        return payload;
    }

    private static List<Map<String, Object>> encodeMessages(List<MessageLogEntry> messages) {
        var messageList = new ArrayList<Map<String, Object>>(messages.size());
        for (MessageLogEntry m : messages) {
            var mMap = new LinkedHashMap<String, Object>();
            mMap.put("year", m.year());
            mMap.put("month", m.month());
            mMap.put("day", m.day());
            mMap.put("hour", m.hour());
            mMap.put("kind", m.kind());
            mMap.put("bodyId", m.bodyId());
            mMap.put("subjectId", m.subjectId());
            mMap.put("detail", LocalisedTextCodec.encode(m.detail()));
            mMap.put("messageLine", m.messageLine());
            messageList.add(mMap);
        }
        return messageList;
    }

    private static Map<String, Object> encodeInteraction(SettledInteraction interaction) {
        var map = new LinkedHashMap<String, Object>();
        switch (interaction) {
            case SettledInteraction.None() -> map.put("kind", "none");
            case SettledInteraction.AlienTalk talk -> {
                map.put("kind", "alien-talk");
                map.put("phase", talk.locked() ? "locked-reply" : "choice-ready");
                map.put("talkId", talk.talkId());
                map.put("menuNumber", talk.menuNumber());
                if (talk.locked()) {
                    map.put("selectedQuestion", talk.selectedQuestion());
                    map.put("replyLine", talk.replyLine());
                    map.put("nextMenuNumber", talk.nextMenuNumber());
                }
            }
            case SettledInteraction.Advisor advisor -> {
                map.put("kind", "advisor");
                map.put("phase", advisor.locked() ? "locked-reply" : "choice-ready");
                map.put("role", advisor.role());
                map.put("menuNumber", advisor.menuNumber());
                if (advisor.locked()) {
                    map.put("replyLine", advisor.replyLine());
                }
            }
            case SettledInteraction.SpaceLocal spaceLocal -> {
                map.put("kind", "space-local");
                map.put("phase", spaceLocal.locked() ? "locked-reply" : "choice-ready");
            }
        }
        return map;
    }

    private static NativeSaveEnvelope.Kind toEnvelopeKind(SaveKind kind) {
        return switch (kind) {
            case MANUAL -> NativeSaveEnvelope.Kind.MANUAL;
            case AUTOSAVE -> NativeSaveEnvelope.Kind.AUTOSAVE;
            case QUICK_SAVE -> NativeSaveEnvelope.Kind.QUICK_SAVE;
        };
    }

    private static SaveKind fromEnvelopeKind(NativeSaveEnvelope.Kind kind) {
        return switch (kind) {
            case MANUAL -> SaveKind.MANUAL;
            case AUTOSAVE -> SaveKind.AUTOSAVE;
            case QUICK_SAVE -> SaveKind.QUICK_SAVE;
        };
    }

    record PayloadDto(
            String campaignId,
            Long capturedRevision,
            String hero,
            List<String> improvements,
            RuleSetDto ruleSet,
            String catalogueSetId,
            String catalogueFingerprint,
            SavedSessionDto session,
            TreasuryDto treasury,
            SavedStoresDto stores,
            ManufacturingDto manufacturing,
            SavedStoryDto story,
            AllocatorsDto allocators,
            FacilitiesDto facilities,
            SavedTechnologyDto technology,
            SavedUniverseDto universe,
            PoliticsDto politics,
            List<SavedColonyDto> colonies,
            SavedPersonnelDto personnel,
            ForcesDto forces,
            SavedSpaceLocalDto spaceLocal) {}

    record RuleSetDto(String id, Integer revision) {}

    record SavedSessionDto(
            DateDto date,
            BoundaryDto boundary,
            ContextDto context,
            ContinuationKind continuation,
            Integer elapsedHours,
            BodyRef selectedBody,
            TaggedDateDto lastDiscoveryDate,
            List<MessageLogEntryDto> messages,
            FleetListMode fleetListMode,
            String selectedMobileFleetId,
            String selectedPlanetForceId,
            SystemId selectedStarMapSystemId,
            InteractionDto interaction) {}

    record InteractionDto(
            String kind,
            String phase,
            Integer talkId,
            Integer menuNumber,
            Integer selectedQuestion,
            Integer replyLine,
            Integer nextMenuNumber,
            StaffRole role) {}

    record MessageLogEntryDto(
            Integer year,
            Integer month,
            Integer day,
            Integer hour,
            String kind,
            String bodyId,
            String subjectId,
            // Bound here to satisfy FAIL_ON_UNKNOWN_PROPERTIES and reject null/duplicate entries;
            // authoritative decoding reads rawMessages via LocalisedTextCodec.
            Map<String, Object> detail,
            Integer messageLine) {}

    record TaggedDateDto(String kind, Integer year, Integer month, Integer day, Integer hour) {}

    record BoundaryDto(Integer opportunityCounter, Phase inputPhase) {}

    record ContextDto(String screen, Context clock) {}

    record AllocatorsDto(
            String facility,
            String notice,
            String localForce,
            Map<FactionId, String> foreignForces,
            String playerFleet) {}
}
