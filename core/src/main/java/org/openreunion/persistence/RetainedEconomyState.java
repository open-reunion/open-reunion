package org.openreunion.persistence;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.colonies.CivilNoticeEpisode;
import org.openreunion.colonies.ColonyState;
import org.openreunion.colonies.ReconnaissanceState;
import org.openreunion.definitions.DefinitionKey.ItemId;
import org.openreunion.definitions.StandardCampaignKeys.Bodies;
import org.openreunion.definitions.StandardCampaignKeys.Systems;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.facilities.ColonySetupTask;
import org.openreunion.facilities.ColonyStarterCatalogue;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.model.CivilCondition;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.StaffRole;
import org.openreunion.personnel.CandidateProfile;
import org.openreunion.personnel.CourseQuote;
import org.openreunion.personnel.CourseSlot;
import org.openreunion.personnel.PersonnelCatalogue;
import org.openreunion.personnel.PersonnelState;
import org.openreunion.spacelocal.ActiveLocalJob;
import org.openreunion.spacelocal.PendingLocalOffer;
import org.openreunion.spacelocal.PirateDealCatalogue;
import org.openreunion.spacelocal.PirateDealWindow;
import org.openreunion.spacelocal.SpaceLocalState;
import org.openreunion.stores.OreStock;
import org.openreunion.stores.StorageAlertState;
import org.openreunion.stores.Stores;
import org.openreunion.time.GameDate;
import org.openreunion.treasury.Treasury;

/** Retained economic, civil, personnel, research, manufacturing, reconnaissance, and Space Local runtime state. */
public record RetainedEconomyState(
        int treasuryCarry,
        Map<BodyRef, OreStock> remoteOres,
        List<StorageAlertState.Entry> storageAlertState,
        List<ColonyDetail> colonyDetails,
        PersonnelSnapshot personnel,
        SpaceLocalSnapshot spaceLocal,
        Optional<GameDate> lastDiscoveryDate,
        BodyRef selectedBody,
        String activeResearchId,
        boolean satelliteTheftDone,
        int satelliteTheftTimer,
        List<ReconDetail> reconDetails,
        List<MessageLogEntry> messages,
        FleetListMode activeFleetListMode,
        String selectedMobileFleetId,
        String selectedPlanetForceId,
        StoryClockState storyClocks,
        SettledInteraction interaction,
        String selectedStarMapSystemId,
        List<ColonySetupTask> starterTasks) {

    public static final BodyRef HOME_BODY = Bodies.NEW_EARTH;
    public static final int MAX_MESSAGES = 100;
    private static final int CARRY_LIMIT = Treasury.CARRY_DENOMINATOR - 1;

    public RetainedEconomyState {
        if (treasuryCarry < -CARRY_LIMIT || treasuryCarry > CARRY_LIMIT) {
            throw new IllegalArgumentException("treasuryCarry out of range: " + treasuryCarry);
        }
        Objects.requireNonNull(remoteOres, "remoteOres");
        var copiedOres = new LinkedHashMap<BodyRef, OreStock>(remoteOres.size());
        remoteOres.forEach((body, stock) -> {
            Objects.requireNonNull(body, "remoteOres body");
            Objects.requireNonNull(stock, "remoteOres stock");
            if (HOME_BODY.equals(body)) {
                throw new IllegalArgumentException("Home body cannot appear inside remoteOres");
            }
            if (OreStock.ZERO.equals(stock)) {
                throw new IllegalArgumentException("Zero stock cannot be stored in remoteOres for " + body);
            }
            copiedOres.put(body, stock);
        });
        remoteOres = Collections.unmodifiableMap(copiedOres);

        Objects.requireNonNull(storageAlertState, "storageAlertState");
        var alertBodies = new HashSet<BodyRef>(storageAlertState.size());
        for (StorageAlertState.Entry entry : storageAlertState) {
            Objects.requireNonNull(entry, "storageAlertState entry");
            if (!alertBodies.add(entry.body())) {
                throw new IllegalArgumentException("Duplicate storage alert state for " + entry.body());
            }
        }
        storageAlertState = List.copyOf(storageAlertState);

        Objects.requireNonNull(colonyDetails, "colonyDetails");
        var detailBodies = new HashSet<BodyRef>(colonyDetails.size());
        for (ColonyDetail detail : colonyDetails) {
            Objects.requireNonNull(detail, "colonyDetails entry");
            if (!detailBodies.add(detail.body())) {
                throw new IllegalArgumentException("Duplicate colony detail for " + detail.body());
            }
        }
        colonyDetails = List.copyOf(colonyDetails);

        Objects.requireNonNull(personnel, "personnel");
        Objects.requireNonNull(spaceLocal, "spaceLocal");
        Objects.requireNonNull(lastDiscoveryDate, "lastDiscoveryDate");
        Objects.requireNonNull(selectedBody, "selectedBody");
        Objects.requireNonNull(activeResearchId, "activeResearchId");
        if (satelliteTheftTimer < 0 || satelliteTheftTimer > Short.MAX_VALUE) {
            throw new IllegalArgumentException("satelliteTheftTimer out of range: " + satelliteTheftTimer);
        }
        Objects.requireNonNull(reconDetails, "reconDetails");
        var reconBodies = new HashSet<BodyRef>(reconDetails.size());
        for (ReconDetail detail : reconDetails) {
            Objects.requireNonNull(detail, "reconDetails entry");
            if (!reconBodies.add(detail.body())) {
                throw new IllegalArgumentException("Duplicate recon detail for " + detail.body());
            }
        }
        reconDetails = List.copyOf(reconDetails);

        Objects.requireNonNull(messages, "messages");
        if (messages.size() > MAX_MESSAGES) {
            throw new IllegalArgumentException("Message log exceeds maximum entries: " + messages.size());
        }
        for (MessageLogEntry entry : messages) {
            Objects.requireNonNull(entry, "messages entry");
        }
        messages = List.copyOf(messages);

        Objects.requireNonNull(activeFleetListMode, "activeFleetListMode");
        Objects.requireNonNull(selectedMobileFleetId, "selectedMobileFleetId");
        validateOptionalSelectionId(selectedMobileFleetId, "selectedMobileFleetId");
        Objects.requireNonNull(selectedPlanetForceId, "selectedPlanetForceId");
        validateOptionalSelectionId(selectedPlanetForceId, "selectedPlanetForceId");
        Objects.requireNonNull(storyClocks, "storyClocks");
        Objects.requireNonNull(interaction, "interaction");
        if (interaction instanceof SettledInteraction.SpaceLocal(boolean locked)) {
            PendingLocalOffer offer = spaceLocal.pendingOffer().orElse(null);
            if (offer == null || offer.replied() != locked) {
                throw new IllegalArgumentException("SpaceLocal SettledInteraction must match active pendingOffer");
            }
        } else if (spaceLocal.pendingOffer().isPresent()) {
            throw new IllegalArgumentException("pendingOffer requires SettledInteraction.SpaceLocal");
        }
        Objects.requireNonNull(selectedStarMapSystemId, "selectedStarMapSystemId");
        if (selectedStarMapSystemId.isBlank()) {
            throw new IllegalArgumentException("selectedStarMapSystemId must be non-blank");
        }
        Objects.requireNonNull(starterTasks, "starterTasks");
        if (starterTasks.size() > ColonyStarterCatalogue.MAX_PENDING_SETUPS) {
            throw new IllegalArgumentException("starterTasks exceeds limit 10: " + starterTasks.size());
        }
        var starterBodies = new HashSet<BodyRef>(starterTasks.size());
        for (ColonySetupTask task : starterTasks) {
            Objects.requireNonNull(task, "starterTask");
            if (!starterBodies.add(task.body())) {
                throw new IllegalArgumentException("Duplicate starterTask for body: " + task.body());
            }
        }
        starterTasks = List.copyOf(starterTasks);
    }

    /** Creates a mutable builder initialised with opening-boundary default values. */
    public static Builder builder() {
        return new Builder();
    }

    /** Creates a mutable builder pre-populated with this state's values. */
    public Builder toBuilder() {
        return new Builder(this);
    }

    private static void validateOptionalSelectionId(String value, String field) {
        if (value.isEmpty()) {
            return;
        }
        if ("0".equals(value) || value.startsWith("0") || value.startsWith("+")) {
            throw new IllegalArgumentException("Invalid canonical " + field + ": '" + value + "'");
        }
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch < '0' || ch > '9') {
                throw new IllegalArgumentException("Invalid canonical " + field + ": '" + value + "'");
            }
        }
        Long.parseUnsignedLong(value);
    }

    /** Empty opening-boundary economy state matching New Game seed defaults. */
    public static RetainedEconomyState empty() {
        return emptyWithStoryClocks(StoryClockState.empty());
    }

    /** Empty opening-boundary economy state armed with the provided story clocks. */
    public static RetainedEconomyState emptyWithStoryClocks(StoryClockState storyClocks) {
        return builder().storyClocks(storyClocks).build();
    }

    /** Validated builder for {@link RetainedEconomyState}. */
    public static final class Builder {
        private int treasuryCarry;
        private Map<BodyRef, OreStock> remoteOres = Map.of();
        private List<StorageAlertState.Entry> storageAlertState = List.of();
        private List<ColonyDetail> colonyDetails = List.of();
        private PersonnelSnapshot personnel = PersonnelSnapshot.empty();
        private SpaceLocalSnapshot spaceLocal = SpaceLocalSnapshot.empty();
        private Optional<GameDate> lastDiscoveryDate = Optional.empty();
        private BodyRef selectedBody = HOME_BODY;
        private String activeResearchId = "";
        private boolean satelliteTheftDone;
        private int satelliteTheftTimer;
        private List<ReconDetail> reconDetails = List.of();
        private List<MessageLogEntry> messages = List.of();
        private FleetListMode activeFleetListMode = FleetListMode.MOBILE;
        private String selectedMobileFleetId = "";
        private String selectedPlanetForceId = "";
        private StoryClockState storyClocks = StoryClockState.empty();
        private SettledInteraction interaction = new SettledInteraction.None();
        private String selectedStarMapSystemId = Systems.AMNESTY.value();
        private List<ColonySetupTask> starterTasks = List.of();

        private Builder() {}

        private Builder(RetainedEconomyState src) {
            this.treasuryCarry = src.treasuryCarry;
            this.remoteOres = src.remoteOres;
            this.storageAlertState = src.storageAlertState;
            this.colonyDetails = src.colonyDetails;
            this.personnel = src.personnel;
            this.spaceLocal = src.spaceLocal;
            this.lastDiscoveryDate = src.lastDiscoveryDate;
            this.selectedBody = src.selectedBody;
            this.activeResearchId = src.activeResearchId;
            this.satelliteTheftDone = src.satelliteTheftDone;
            this.satelliteTheftTimer = src.satelliteTheftTimer;
            this.reconDetails = src.reconDetails;
            this.messages = src.messages;
            this.activeFleetListMode = src.activeFleetListMode;
            this.selectedMobileFleetId = src.selectedMobileFleetId;
            this.selectedPlanetForceId = src.selectedPlanetForceId;
            this.storyClocks = src.storyClocks;
            this.interaction = src.interaction;
            this.selectedStarMapSystemId = src.selectedStarMapSystemId;
            this.starterTasks = src.starterTasks;
        }

        public Builder treasuryCarry(int value) {
            this.treasuryCarry = value;
            return this;
        }

        public Builder remoteOres(Map<BodyRef, OreStock> value) {
            this.remoteOres = Objects.requireNonNull(value, "remoteOres");
            return this;
        }

        public Builder storageAlertState(List<StorageAlertState.Entry> value) {
            this.storageAlertState = Objects.requireNonNull(value, "storageAlertState");
            return this;
        }

        public Builder colonyDetails(List<ColonyDetail> value) {
            this.colonyDetails = Objects.requireNonNull(value, "colonyDetails");
            return this;
        }

        public Builder personnel(PersonnelSnapshot value) {
            this.personnel = Objects.requireNonNull(value, "personnel");
            return this;
        }

        public Builder spaceLocal(SpaceLocalSnapshot value) {
            this.spaceLocal = Objects.requireNonNull(value, "spaceLocal");
            return this;
        }

        public Builder lastDiscoveryDate(GameDate value) {
            this.lastDiscoveryDate = Optional.of(Objects.requireNonNull(value, "lastDiscoveryDate"));
            return this;
        }

        public Builder clearLastDiscoveryDate() {
            this.lastDiscoveryDate = Optional.empty();
            return this;
        }

        public Builder selectedBody(BodyRef value) {
            this.selectedBody = Objects.requireNonNull(value, "selectedBody");
            return this;
        }

        public Builder activeResearchId(String value) {
            this.activeResearchId = Objects.requireNonNull(value, "activeResearchId");
            return this;
        }

        public Builder satelliteTheftDone(boolean value) {
            this.satelliteTheftDone = value;
            return this;
        }

        public Builder satelliteTheftTimer(int value) {
            this.satelliteTheftTimer = value;
            return this;
        }

        public Builder reconDetails(List<ReconDetail> value) {
            this.reconDetails = Objects.requireNonNull(value, "reconDetails");
            return this;
        }

        public Builder messages(List<MessageLogEntry> value) {
            this.messages = Objects.requireNonNull(value, "messages");
            return this;
        }

        public Builder activeFleetListMode(FleetListMode value) {
            this.activeFleetListMode = Objects.requireNonNull(value, "activeFleetListMode");
            return this;
        }

        public Builder selectedMobileFleetId(String value) {
            this.selectedMobileFleetId = Objects.requireNonNull(value, "selectedMobileFleetId");
            return this;
        }

        public Builder selectedPlanetForceId(String value) {
            this.selectedPlanetForceId = Objects.requireNonNull(value, "selectedPlanetForceId");
            return this;
        }

        public Builder storyClocks(StoryClockState value) {
            this.storyClocks = Objects.requireNonNull(value, "storyClocks");
            return this;
        }

        public Builder interaction(SettledInteraction value) {
            this.interaction = Objects.requireNonNull(value, "interaction");
            return this;
        }

        public Builder selectedStarMapSystemId(String value) {
            this.selectedStarMapSystemId = Objects.requireNonNull(value, "selectedStarMapSystemId");
            return this;
        }

        public Builder starterTasks(List<ColonySetupTask> value) {
            this.starterTasks = Objects.requireNonNull(value, "starterTasks");
            return this;
        }

        /** Validates invariants and constructs the immutable {@link RetainedEconomyState}. */
        public RetainedEconomyState build() {
            return new RetainedEconomyState(
                    treasuryCarry,
                    remoteOres,
                    storageAlertState,
                    colonyDetails,
                    personnel,
                    spaceLocal,
                    lastDiscoveryDate,
                    selectedBody,
                    activeResearchId,
                    satelliteTheftDone,
                    satelliteTheftTimer,
                    reconDetails,
                    messages,
                    activeFleetListMode,
                    selectedMobileFleetId,
                    selectedPlanetForceId,
                    storyClocks,
                    interaction,
                    selectedStarMapSystemId,
                    starterTasks);
        }
    }

    /** Reconstructs live {@link Stores} from snapshot home ores, opening item keys, and retained remote state. */
    public Stores toStores(OreAmounts homeOres, Map<String, Integer> rawItems) {
        var homeStock = new OreStock(
                homeOres.detoxin(),
                homeOres.energon(),
                homeOres.kremir(),
                homeOres.lepitium(),
                homeOres.raenium(),
                homeOres.texon());
        var items = new LinkedHashMap<ItemId, Integer>(rawItems.size());
        rawItems.forEach((key, val) -> items.put(new ItemId(key), val));
        return new Stores(HOME_BODY, homeStock, remoteOres, items, new StorageAlertState(storageAlertState));
    }

    /** Converts {@link Stores} home ore vector back to {@link OreAmounts}. */
    public static OreAmounts toHomeOreAmounts(Stores stores) {
        OreStock home = stores.homeOres();
        return new OreAmounts(
                home.detoxin(), home.energon(), home.kremir(), home.lepitium(), home.raenium(), home.texon());
    }

    /** Exports manufactured item quantities preserving canonical item keys. */
    public static Map<String, Integer> exportItems(Stores stores, Set<String> knownItemKeys) {
        var out = new LinkedHashMap<String, Integer>(
                Math.max(knownItemKeys.size(), stores.items().size()));
        for (String key : knownItemKeys) {
            out.put(key, stores.itemCount(new ItemId(key)));
        }
        stores.items().forEach((itemId, count) -> out.putIfAbsent(itemId.value(), count));
        return out;
    }

    /** Reconstructs live {@link PersonnelState} from opening candidate memory and retained personnel snapshot. */
    public PersonnelState toPersonnelState(List<OpeningRecords.CandidateMemory> rawMemory) {
        List<PersonnelState.CandidateMemory> memories;
        if (rawMemory.isEmpty()) {
            memories = PersonnelState.initial().candidateMemory();
        } else {
            memories = new ArrayList<>(rawMemory.size());
            for (OpeningRecords.CandidateMemory entry : rawMemory) {
                Map<String, Integer> skillsMap = entry.skills();
                var skills = new DisciplineLevels(
                        skillsMap.getOrDefault("mathematics", 0),
                        skillsMap.getOrDefault("physics", 0),
                        skillsMap.getOrDefault("electronics", 0),
                        skillsMap.getOrDefault("artificialIntelligence", 0));
                memories.add(new PersonnelState.CandidateMemory(entry.candidate(), entry.experience(), skills));
            }
        }
        var courses = new EnumMap<StaffRole, CourseSlot>(StaffRole.class);
        for (CourseSlot slot : personnel.courses()) {
            courses.put(slot.role(), slot);
        }
        return new PersonnelState(
                memories,
                personnel.appointments(),
                personnel.currentExperience(),
                personnel.currentSkills(),
                courses,
                personnel.activeQuote(),
                personnel.scientistLoanTimer());
    }

    /** Captures a {@link PersonnelSnapshot} from live state with active courses in canonical role order. */
    public static PersonnelSnapshot snapshotPersonnel(PersonnelState state) {
        var courses = new ArrayList<CourseSlot>(state.courses().values());
        return new PersonnelSnapshot(
                state.appointments(),
                state.currentExperienceMap(),
                state.currentSkills(),
                courses,
                state.activeQuote(),
                state.scientistLoanTimer());
    }

    /** Exports {@link PersonnelState#candidateMemory()} into persistence records. */
    public static List<OpeningRecords.CandidateMemory> exportCandidateMemory(PersonnelState state) {
        var result = new ArrayList<OpeningRecords.CandidateMemory>(
                state.candidateMemory().size());
        for (PersonnelState.CandidateMemory mem : state.candidateMemory()) {
            var skills = new LinkedHashMap<String, Integer>(4);
            skills.put("mathematics", mem.skills().mathematics());
            skills.put("physics", mem.skills().physics());
            skills.put("electronics", mem.skills().electronics());
            skills.put("artificialIntelligence", mem.skills().artificialIntelligence());
            result.add(new OpeningRecords.CandidateMemory(mem.candidateId(), mem.experience(), skills));
        }
        return List.copyOf(result);
    }

    /** Reconstructs live {@link ColonyState} instances keyed by body from opening colonies and retained details. */
    public Map<BodyRef, ColonyState> toColonyStates(List<OpeningRecords.Colony> rawColonies) {
        var byBody = new LinkedHashMap<BodyRef, ColonyDetail>(colonyDetails.size());
        for (ColonyDetail detail : colonyDetails) {
            byBody.put(detail.body(), detail);
        }
        var result = new LinkedHashMap<BodyRef, ColonyState>(rawColonies.size());
        for (OpeningRecords.Colony col : rawColonies) {
            BodyRef body = BodyRef.parseTaggedKey(col.body());
            double morale = Double.longBitsToDouble(Long.parseUnsignedLong(col.morale(), 16));
            ColonyDetail detail = byBody.get(body);
            if (detail == null) {
                result.put(
                        body,
                        ColonyState.restore(
                                col.founded(),
                                !col.founded() && col.foundingDays() > 0,
                                col.foundingDays(),
                                col.population(),
                                0,
                                0,
                                col.development(),
                                0,
                                false,
                                col.tax(),
                                morale,
                                0,
                                col.hazard(),
                                0,
                                UnmodifiableEnumMap.empty(CivilCondition.class)));
            } else {
                boolean foundingPending = detail.foundingPending() || (!col.founded() && col.foundingDays() > 0);
                if (col.founded() && detail.foundingPending()) {
                    throw new IllegalArgumentException(
                            "Founded colony cannot carry foundingPending in detail for " + body);
                }
                var epMap = new EnumMap<CivilCondition, CivilNoticeEpisode>(CivilCondition.class);
                for (CivilNoticeEpisode ep : detail.episodes()) {
                    epMap.put(ep.condition(), ep);
                }
                result.put(
                        body,
                        ColonyState.restore(
                                col.founded(),
                                foundingPending,
                                col.foundingDays(),
                                col.population(),
                                detail.growthRemainder(),
                                detail.hospitalRemainder(),
                                col.development(),
                                detail.developmentHourInWindow(),
                                detail.developmentGainedInWindow(),
                                col.tax(),
                                morale,
                                detail.lowMoraleHours(),
                                col.hazard(),
                                detail.diseaseEligibleHours(),
                                epMap));
            }
        }
        return result;
    }

    /**
     * Exports live {@link ColonyState} entries to opening colony records plus non-default {@link ColonyDetail} rows.
     */
    public static void exportColonies(
            Map<BodyRef, ColonyState> colonies,
            List<OpeningRecords.Colony> outColonies,
            List<ColonyDetail> outDetails) {
        colonies.forEach((body, st) -> {
            String moraleHex = String.format(Locale.ROOT, "%016x", Double.doubleToRawLongBits(st.morale()));
            outColonies.add(new OpeningRecords.Colony(
                    body.taggedKey(),
                    st.founded(),
                    st.population(),
                    st.development(),
                    st.taxRate(),
                    moraleHex,
                    st.hazard(),
                    st.foundingHoursRemaining()));
            var detail = new ColonyDetail(
                    body,
                    st.growthRemainder(),
                    st.hospitalRemainder(),
                    st.developmentHourInWindow(),
                    st.developmentGainedInWindow(),
                    st.lowMoraleHours(),
                    st.diseaseEligibleHours(),
                    List.copyOf(st.episodes().values()),
                    st.foundingPending());
            if (!detail.isDefault()) {
                outDetails.add(detail);
            }
        });
    }

    /** Reconstructs live {@link SpaceLocalState} from opening availability and retained Space Local snapshot. */
    public SpaceLocalState toSpaceLocalState(Map<LocalActor, Integer> rawAvailability) {
        if (rawAvailability.isEmpty()) {
            return SpaceLocalState.restore(
                    SpaceLocalState.initial().availabilityMap(),
                    spaceLocal.localFlags(),
                    spaceLocal.jobs(),
                    spaceLocal.windowComponentStamps(),
                    spaceLocal.pendingOffer());
        }
        return SpaceLocalState.restore(
                rawAvailability,
                spaceLocal.localFlags(),
                spaceLocal.jobs(),
                spaceLocal.windowComponentStamps(),
                spaceLocal.pendingOffer());
    }

    /** Captures a {@link SpaceLocalSnapshot} from live {@link SpaceLocalState}. */
    public static SpaceLocalSnapshot snapshotSpaceLocal(SpaceLocalState state) {
        return new SpaceLocalSnapshot(
                state.activeJobs(), state.localFlags(), state.pendingOffer(), state.windowComponentStamps());
    }

    /** Converts opening string-keyed retained construction power to {@link BodyRef}-keyed ints. */
    public static Map<BodyRef, Integer> toRetainedConstructionPower(Map<String, Integer> rawPower) {
        var map = new LinkedHashMap<BodyRef, Integer>(rawPower.size());
        rawPower.forEach((key, val) -> map.put(BodyRef.parseTaggedKey(key), val));
        return map;
    }

    /** Exports {@link BodyRef}-keyed retained construction power to wire string keys. */
    public static Map<String, Integer> exportConstructionPower(Map<BodyRef, Integer> power) {
        var map = new LinkedHashMap<String, Integer>(power.size());
        power.forEach((body, val) -> map.put(body.taggedKey(), val));
        return map;
    }

    /** Extracts initial droid counts per body from persisted deployment records. */
    public static Map<BodyRef, Integer> toBodyDroids(List<OpeningRecords.Deployment> deployments) {
        var map = new LinkedHashMap<BodyRef, Integer>(deployments.size());
        for (OpeningRecords.Deployment d : deployments) {
            map.put(BodyRef.parseTaggedKey(d.body()), d.droids());
        }
        return map;
    }

    /** Extracts initial satellite states per body from persisted deployment records. */
    public static Map<BodyRef, SatelliteState> toBodySatellites(List<OpeningRecords.Deployment> deployments) {
        var map = new LinkedHashMap<BodyRef, SatelliteState>(deployments.size());
        for (OpeningRecords.Deployment d : deployments) {
            map.put(BodyRef.parseTaggedKey(d.body()), d.satellite());
        }
        return map;
    }

    /** Extracts initial spy-ship counts per body from persisted deployment records. */
    public static Map<BodyRef, Integer> toBodySpyShips(List<OpeningRecords.Deployment> deployments) {
        var map = new LinkedHashMap<BodyRef, Integer>(deployments.size());
        for (OpeningRecords.Deployment d : deployments) {
            map.put(BodyRef.parseTaggedKey(d.body()), d.spyShips());
        }
        return map;
    }

    /** Extracts initial orbital solar-satellite counts per body from persisted deployment records. */
    public static Map<BodyRef, Integer> toBodySolarSats(List<OpeningRecords.Deployment> deployments) {
        var map = new LinkedHashMap<BodyRef, Integer>(deployments.size());
        for (OpeningRecords.Deployment d : deployments) {
            map.put(BodyRef.parseTaggedKey(d.body()), d.solar());
        }
        return map;
    }

    /** Updates deployment droid and satellite states from live body state while preserving solar/spy deployments. */
    public static List<OpeningRecords.Deployment> exportDeployments(
            List<OpeningRecords.Deployment> baseline,
            Map<BodyRef, Integer> bodyDroids,
            Map<BodyRef, SatelliteState> bodySatellites) {
        return exportDeployments(
                baseline, bodyDroids, bodySatellites, toBodySpyShips(baseline), toBodySolarSats(baseline));
    }

    /** Updates deployment droid, satellite, and spy-ship states from live body state while preserving solar sats. */
    public static List<OpeningRecords.Deployment> exportDeployments(
            List<OpeningRecords.Deployment> baseline,
            Map<BodyRef, Integer> bodyDroids,
            Map<BodyRef, SatelliteState> bodySatellites,
            Map<BodyRef, Integer> bodySpyShips) {
        return exportDeployments(baseline, bodyDroids, bodySatellites, bodySpyShips, toBodySolarSats(baseline));
    }

    /** Updates deployment droid, satellite, spy-ship, and orbital solar-satellite counts from live body state. */
    public static List<OpeningRecords.Deployment> exportDeployments(
            List<OpeningRecords.Deployment> baseline,
            Map<BodyRef, Integer> bodyDroids,
            Map<BodyRef, SatelliteState> bodySatellites,
            Map<BodyRef, Integer> bodySpyShips,
            Map<BodyRef, Integer> bodySolarSats) {
        var remainingDroids = new LinkedHashMap<BodyRef, Integer>(bodyDroids);
        var remainingSatellites = new LinkedHashMap<BodyRef, SatelliteState>(bodySatellites);
        var remainingSpyShips = new LinkedHashMap<BodyRef, Integer>(bodySpyShips);
        var remainingSolar = new LinkedHashMap<BodyRef, Integer>(bodySolarSats);
        var out = new ArrayList<OpeningRecords.Deployment>(baseline.size());
        for (OpeningRecords.Deployment d : baseline) {
            BodyRef body = BodyRef.parseTaggedKey(d.body());
            Integer updatedDroids = remainingDroids.remove(body);
            SatelliteState updatedSatellite = remainingSatellites.remove(body);
            Integer updatedSpyShips = remainingSpyShips.remove(body);
            Integer updatedSolar = remainingSolar.remove(body);
            int droids = updatedDroids != null ? updatedDroids : 0;
            SatelliteState satellite = updatedSatellite != null ? updatedSatellite : SatelliteState.NONE;
            int spyShips = updatedSpyShips != null ? updatedSpyShips : 0;
            int solar = updatedSolar != null ? updatedSolar : d.solar();
            out.add(new OpeningRecords.Deployment(d.body(), droids, solar, satellite, spyShips));
        }
        var extraBodies = new HashSet<BodyRef>();
        remainingDroids.forEach((body, count) -> {
            SatelliteState sat = remainingSatellites.getOrDefault(body, SatelliteState.NONE);
            int spy = remainingSpyShips.getOrDefault(body, 0);
            int solar = remainingSolar.getOrDefault(body, 0);
            if (count > 0 || !(sat instanceof SatelliteState.None) || spy > 0 || solar > 0) {
                extraBodies.add(body);
                out.add(new OpeningRecords.Deployment(body.taggedKey(), count, solar, sat, spy));
            }
        });
        remainingSatellites.forEach((body, sat) -> {
            int spy = remainingSpyShips.getOrDefault(body, 0);
            int solar = remainingSolar.getOrDefault(body, 0);
            if (!extraBodies.contains(body) && (!(sat instanceof SatelliteState.None) || spy > 0 || solar > 0)) {
                extraBodies.add(body);
                out.add(new OpeningRecords.Deployment(body.taggedKey(), 0, solar, sat, spy));
            }
        });
        remainingSpyShips.forEach((body, spy) -> {
            int solar = remainingSolar.getOrDefault(body, 0);
            if (!extraBodies.contains(body) && (spy > 0 || solar > 0)) {
                extraBodies.add(body);
                out.add(new OpeningRecords.Deployment(body.taggedKey(), 0, solar, SatelliteState.NONE, spy));
            }
        });
        remainingSolar.forEach((body, solar) -> {
            if (!extraBodies.contains(body) && solar > 0) {
                out.add(new OpeningRecords.Deployment(body.taggedKey(), 0, solar, SatelliteState.NONE, 0));
            }
        });
        return List.copyOf(out);
    }

    /** Sparse per-body reconnaissance fractional remainder and active same-date sample cache. */
    public record ReconDetail(BodyRef body, int infoRemainder, ReconnaissanceState.DateSamples dateSamples) {
        public ReconDetail {
            Objects.requireNonNull(body, "body");
            if (infoRemainder < 0 || infoRemainder >= ReconnaissanceState.CARRY_DENOMINATOR) {
                throw new IllegalArgumentException("infoRemainder out of range: " + infoRemainder);
            }
            Objects.requireNonNull(dateSamples, "dateSamples");
        }

        public boolean isDefault() {
            return infoRemainder == 0 && dateSamples instanceof ReconnaissanceState.DateSamples.Empty;
        }
    }

    /**
     * Timestamped entry persisted for the campaign Messages Log ordered oldest to newest.
     *
     * <p>{@code MESSAGE_LINE} entries require a positive 1-based {@code messageLine}; all other kinds require
     * {@code messageLine == 0}.
     */
    public record MessageLogEntry(
            int year,
            int month,
            int day,
            int hour,
            String kind,
            String bodyId,
            String subjectId,
            LocalisedText detail,
            int messageLine) {

        public MessageLogEntry {
            new GameDate(year, month, day, hour);
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(bodyId, "bodyId");
            Objects.requireNonNull(subjectId, "subjectId");
            Objects.requireNonNull(detail, "detail");
            if (kind.isBlank()) {
                throw new IllegalArgumentException("Message log entry kind must be non-blank");
            }
            if (messageLine < 0) {
                throw new IllegalArgumentException("Message log entry messageLine cannot be negative: " + messageLine);
            }
            if ("MESSAGE_LINE".equals(kind) && messageLine < 1) {
                throw new IllegalArgumentException(
                        "MESSAGE_LINE entry requires positive messageLine, got " + messageLine);
            }
            if (!"MESSAGE_LINE".equals(kind) && messageLine != 0) {
                throw new IllegalArgumentException(
                        "Non-MESSAGE_LINE entry must have messageLine == 0, got " + messageLine);
            }
        }

        /** Creates a {@code MESSAGE_LINE} entry with an explicit 1-based {@code MESSAGES.TXT} line number. */
        public static MessageLogEntry storyMessageLine(GameDate date, String bodyId, String subjectId, int lineNumber) {
            Objects.requireNonNull(date, "date");
            if (lineNumber < 1) {
                throw new IllegalArgumentException("Story message lineNumber must be positive: " + lineNumber);
            }
            return new MessageLogEntry(
                    date.year(),
                    date.month(),
                    date.day(),
                    date.hour(),
                    "MESSAGE_LINE",
                    bodyId,
                    subjectId,
                    LocalisedText.NONE,
                    lineNumber);
        }

        /** Returns the 1-based {@code MESSAGES.TXT} line number when this entry carries one. */
        public OptionalInt messageLineNumber() {
            return messageLine >= 1 ? OptionalInt.of(messageLine) : OptionalInt.empty();
        }
    }

    /** Retained intra-lifetime civil remainders, windows, low-morale exposure, active episodes, and pending flag. */
    public record ColonyDetail(
            BodyRef body,
            int growthRemainder,
            int hospitalRemainder,
            int developmentHourInWindow,
            boolean developmentGainedInWindow,
            int lowMoraleHours,
            int diseaseEligibleHours,
            List<CivilNoticeEpisode> episodes,
            boolean foundingPending) {

        public ColonyDetail {
            Objects.requireNonNull(body, "body");
            if (Math.abs(growthRemainder) >= ColonyState.CARRY_DENOMINATOR) {
                throw new IllegalArgumentException("growthRemainder out of range: " + growthRemainder);
            }
            if (Math.abs(hospitalRemainder) >= ColonyState.CARRY_DENOMINATOR) {
                throw new IllegalArgumentException("hospitalRemainder out of range: " + hospitalRemainder);
            }
            if (developmentHourInWindow < 0 || developmentHourInWindow >= ColonyState.CARRY_DENOMINATOR) {
                throw new IllegalArgumentException("developmentHourInWindow out of range: " + developmentHourInWindow);
            }
            if (lowMoraleHours < 0) {
                throw new IllegalArgumentException("lowMoraleHours cannot be negative: " + lowMoraleHours);
            }
            if (diseaseEligibleHours < 0 || diseaseEligibleHours >= ColonyState.CARRY_DENOMINATOR) {
                throw new IllegalArgumentException("diseaseEligibleHours out of range: " + diseaseEligibleHours);
            }
            Objects.requireNonNull(episodes, "episodes");
            var seen = EnumSet.noneOf(CivilCondition.class);
            for (CivilNoticeEpisode episode : episodes) {
                Objects.requireNonNull(episode, "episode");
                if (!seen.add(episode.condition())) {
                    throw new IllegalArgumentException("Duplicate episode condition " + episode.condition());
                }
            }
            episodes = List.copyOf(episodes);
        }

        /** Returns {@code true} when all extended fields match default opening values. */
        public boolean isDefault() {
            return growthRemainder == 0
                    && hospitalRemainder == 0
                    && developmentHourInWindow == 0
                    && !developmentGainedInWindow
                    && lowMoraleHours == 0
                    && diseaseEligibleHours == 0
                    && episodes.isEmpty()
                    && !foundingPending;
        }
    }

    /** Active advisor appointments, experience, skills, courses, settled university quote, and loan hours. */
    public record PersonnelSnapshot(
            Map<StaffRole, String> appointments,
            Map<StaffRole, Integer> currentExperience,
            DisciplineLevels currentSkills,
            List<CourseSlot> courses,
            Optional<CourseQuote> activeQuote,
            int scientistLoanTimer) {

        public PersonnelSnapshot {
            if (scientistLoanTimer < 0 || scientistLoanTimer > PersonnelState.MAX_SCIENTIST_LOAN_HOURS) {
                throw new IllegalArgumentException("scientistLoanTimer out of range 0..32767: " + scientistLoanTimer);
            }
            Objects.requireNonNull(appointments, "appointments");
            var appBuilder = UnmodifiableEnumMap.<StaffRole, String>builder(StaffRole.class);
            appointments.forEach((role, candidateId) -> {
                Objects.requireNonNull(role, "role");
                CandidateProfile profile = PersonnelCatalogue.candidate(candidateId);
                if (profile.role() != role) {
                    throw new IllegalArgumentException("Candidate " + candidateId + " does not match role " + role);
                }
                appBuilder.put(role, candidateId);
            });
            UnmodifiableEnumMap<StaffRole, String> checkedAppointments = appBuilder.build();
            appointments = checkedAppointments;

            Objects.requireNonNull(currentExperience, "currentExperience");
            var expBuilder = UnmodifiableEnumMap.<StaffRole, Integer>builder(StaffRole.class);
            for (StaffRole role : StaffRole.values()) {
                Integer val = currentExperience.get(role);
                if (val == null || val < 0) {
                    throw new IllegalArgumentException("Missing or invalid experience for role " + role);
                }
                expBuilder.put(role, val);
            }
            currentExperience = expBuilder.build();

            Objects.requireNonNull(currentSkills, "currentSkills");
            Objects.requireNonNull(courses, "courses");
            var courseRoles = EnumSet.noneOf(StaffRole.class);
            for (CourseSlot slot : courses) {
                Objects.requireNonNull(slot, "course slot");
                if (!courseRoles.add(slot.role())) {
                    throw new IllegalArgumentException("Duplicate course slot for " + slot.role());
                }
                if (!checkedAppointments.containsKey(slot.role())) {
                    throw new IllegalArgumentException("Unhired role cannot hold active course: " + slot.role());
                }
            }
            courses = List.copyOf(courses);

            Objects.requireNonNull(activeQuote, "activeQuote");
            activeQuote.ifPresent(quote -> {
                if (!checkedAppointments.containsKey(quote.role())) {
                    throw new IllegalArgumentException("Active course quote requires hired role: " + quote.role());
                }
                if (courseRoles.contains(quote.role())) {
                    throw new IllegalArgumentException(
                            "Role away on course cannot simultaneously hold active quote: " + quote.role());
                }
            });
        }

        public static PersonnelSnapshot empty() {
            var exp = UnmodifiableEnumMap.<StaffRole, Integer>builder(StaffRole.class);
            for (StaffRole role : StaffRole.values()) {
                exp.put(role, 0);
            }
            return new PersonnelSnapshot(
                    UnmodifiableEnumMap.empty(StaffRole.class),
                    exp.build(),
                    DisciplineLevels.ZERO,
                    List.of(),
                    Optional.empty(),
                    0);
        }

        /** Creates a mutable builder initialised with this personnel snapshot. */
        public Builder toBuilder() {
            return new Builder(this);
        }

        /** Validated builder for {@link PersonnelSnapshot}. */
        public static final class Builder {
            private Map<StaffRole, String> appointments;
            private Map<StaffRole, Integer> currentExperience;
            private DisciplineLevels currentSkills;
            private List<CourseSlot> courses;
            private Optional<CourseQuote> activeQuote;
            private int scientistLoanTimer;

            private Builder(PersonnelSnapshot src) {
                this.appointments = src.appointments;
                this.currentExperience = src.currentExperience;
                this.currentSkills = src.currentSkills;
                this.courses = src.courses;
                this.activeQuote = src.activeQuote;
                this.scientistLoanTimer = src.scientistLoanTimer;
            }

            public Builder appointments(Map<StaffRole, String> value) {
                this.appointments = Objects.requireNonNull(value, "appointments");
                return this;
            }

            public Builder currentExperience(Map<StaffRole, Integer> value) {
                this.currentExperience = Objects.requireNonNull(value, "currentExperience");
                return this;
            }

            public Builder currentSkills(DisciplineLevels value) {
                this.currentSkills = Objects.requireNonNull(value, "currentSkills");
                return this;
            }

            public Builder courses(List<CourseSlot> value) {
                this.courses = Objects.requireNonNull(value, "courses");
                return this;
            }

            public Builder activeQuote(CourseQuote value) {
                this.activeQuote = Optional.of(Objects.requireNonNull(value, "activeQuote"));
                return this;
            }

            public Builder clearActiveQuote() {
                this.activeQuote = Optional.empty();
                return this;
            }

            public Builder scientistLoanTimer(int value) {
                this.scientistLoanTimer = value;
                return this;
            }

            /** Validates invariants and constructs the immutable {@link PersonnelSnapshot}. */
            public PersonnelSnapshot build() {
                return new PersonnelSnapshot(
                        appointments, currentExperience, currentSkills, courses, activeQuote, scientistLoanTimer);
            }
        }
    }

    /** Active Space Local job timers, story flags, deal windows, and settled open offer. */
    public record SpaceLocalSnapshot(
            List<ActiveLocalJob> jobs,
            Set<SpaceLocalFlag> localFlags,
            Optional<PendingLocalOffer> pendingOffer,
            List<PirateDealWindow> windowComponentStamps) {

        public SpaceLocalSnapshot {
            Objects.requireNonNull(jobs, "jobs");
            var actors = EnumSet.noneOf(LocalActor.class);
            for (ActiveLocalJob job : jobs) {
                Objects.requireNonNull(job, "active job");
                if (!actors.add(job.actor())) {
                    throw new IllegalArgumentException("Duplicate active job for " + job.actor());
                }
            }
            jobs = List.copyOf(jobs);

            localFlags = UnmodifiableEnumSet.copyOf(SpaceLocalFlag.class, localFlags);

            Objects.requireNonNull(pendingOffer, "pendingOffer");
            Objects.requireNonNull(windowComponentStamps, "windowComponentStamps");
            if (!windowComponentStamps.isEmpty()
                    && windowComponentStamps.size() != PirateDealCatalogue.all().size()) {
                throw new IllegalArgumentException("windowComponentStamps must be empty or contain 10 deal windows");
            }
            for (PirateDealWindow window : windowComponentStamps) {
                Objects.requireNonNull(window, "deal window");
            }
            windowComponentStamps = List.copyOf(windowComponentStamps);
        }

        public static SpaceLocalSnapshot empty() {
            return new SpaceLocalSnapshot(
                    List.of(), UnmodifiableEnumSet.empty(SpaceLocalFlag.class), Optional.empty(), List.of());
        }

        /** Creates a mutable builder initialised with this Space Local snapshot. */
        public Builder toBuilder() {
            return new Builder(this);
        }

        /** Validated builder for {@link SpaceLocalSnapshot}. */
        public static final class Builder {
            private List<ActiveLocalJob> jobs;
            private Set<SpaceLocalFlag> localFlags;
            private Optional<PendingLocalOffer> pendingOffer;
            private List<PirateDealWindow> windowComponentStamps;

            private Builder(SpaceLocalSnapshot src) {
                this.jobs = src.jobs;
                this.localFlags = src.localFlags;
                this.pendingOffer = src.pendingOffer;
                this.windowComponentStamps = src.windowComponentStamps;
            }

            public Builder jobs(List<ActiveLocalJob> value) {
                this.jobs = Objects.requireNonNull(value, "jobs");
                return this;
            }

            public Builder localFlags(Set<SpaceLocalFlag> value) {
                this.localFlags = Objects.requireNonNull(value, "localFlags");
                return this;
            }

            public Builder pendingOffer(PendingLocalOffer value) {
                this.pendingOffer = Optional.of(Objects.requireNonNull(value, "pendingOffer"));
                return this;
            }

            public Builder clearPendingOffer() {
                this.pendingOffer = Optional.empty();
                return this;
            }

            public Builder windowComponentStamps(List<PirateDealWindow> value) {
                this.windowComponentStamps = Objects.requireNonNull(value, "windowComponentStamps");
                return this;
            }

            /** Validates invariants and constructs the immutable {@link SpaceLocalSnapshot}. */
            public SpaceLocalSnapshot build() {
                return new SpaceLocalSnapshot(jobs, localFlags, pendingOffer, windowComponentStamps);
            }
        }
    }
}
