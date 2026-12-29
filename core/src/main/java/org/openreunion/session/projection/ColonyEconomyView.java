package org.openreunion.session.projection;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Redacted player-visible economy, colony, personnel, Space Local, fleet, Star Map, diplomacy, and combat state exposed
 * inside {@link CampaignView.Active}.
 *
 * <p>Uses only pure value types without internal domain or RNG details.
 */
public record ColonyEconomyView(
        String selectedBodyId,
        boolean terminalHomeLoss,
        int treasuryCarry,
        List<BodyEconomyView> bodies,
        List<FacilityView> facilities,
        PersonnelView personnel,
        SpaceLocalView spaceLocal,
        Map<String, Integer> homeItemStock,
        ResearchView research,
        ManufacturingView manufacturing,
        ReconSummaryView recon,
        List<MessageLogEntryView> messages,
        FleetRosterView fleets,
        StarMapView starMap,
        DiplomacyView diplomacy,
        boolean stationExpansionEnabled,
        List<StarterTaskView> starterTasks,
        ColonisationEditorView colonisationEditor,
        MainComputerView mainComputer,
        SpaceCombatView spaceCombat,
        GroundCombatView groundCombat,
        TerminalOutcome terminalOutcome) {

    public ColonyEconomyView {
        Objects.requireNonNull(selectedBodyId, "selectedBodyId");
        Objects.requireNonNull(bodies, "bodies");
        Objects.requireNonNull(facilities, "facilities");
        Objects.requireNonNull(personnel, "personnel");
        Objects.requireNonNull(spaceLocal, "spaceLocal");
        Objects.requireNonNull(homeItemStock, "homeItemStock");
        Objects.requireNonNull(research, "research");
        Objects.requireNonNull(manufacturing, "manufacturing");
        Objects.requireNonNull(recon, "recon");
        Objects.requireNonNull(messages, "messages");
        Objects.requireNonNull(fleets, "fleets");
        Objects.requireNonNull(starMap, "starMap");
        Objects.requireNonNull(diplomacy, "diplomacy");
        Objects.requireNonNull(starterTasks, "starterTasks");
        Objects.requireNonNull(colonisationEditor, "colonisationEditor");
        Objects.requireNonNull(mainComputer, "mainComputer");
        Objects.requireNonNull(spaceCombat, "spaceCombat");
        Objects.requireNonNull(groundCombat, "groundCombat");
        Objects.requireNonNull(terminalOutcome, "terminalOutcome");
        if (terminalHomeLoss && !(terminalOutcome instanceof TerminalOutcome.Defeat)) {
            throw new IllegalArgumentException(
                    "terminalHomeLoss=true requires TerminalOutcome.Defeat, got " + terminalOutcome);
        }
        if (!terminalHomeLoss && terminalOutcome instanceof TerminalOutcome.Defeat) {
            throw new IllegalArgumentException("TerminalOutcome.Defeat requires terminalHomeLoss=true");
        }
        bodies = List.copyOf(bodies);
        facilities = List.copyOf(facilities);
        homeItemStock = Map.copyOf(homeItemStock);
        messages = List.copyOf(messages);
        starterTasks = List.copyOf(starterTasks);
    }

    /** Creates a mutable builder initialised with {@link #empty()} defaults. */
    public static Builder builder() {
        return new Builder();
    }

    /** Creates a mutable builder pre-populated with this view's values. */
    public Builder toBuilder() {
        return new Builder(this);
    }

    /** Returns an empty placeholder view when no detailed economy snapshot is attached. */
    public static ColonyEconomyView empty() {
        return builder().build();
    }

    /** Looks up a single body summary by canonical body key (for example {@code "amnesty.p5"}). */
    public Optional<BodyEconomyView> body(String bodyId) {
        Objects.requireNonNull(bodyId, "bodyId");
        return bodies.stream().filter(b -> b.bodyId().equals(bodyId)).findFirst();
    }

    /** Validated builder for {@link ColonyEconomyView} grouped along domain projection boundaries. */
    public static final class Builder {
        private String selectedBodyId = "";
        private boolean terminalHomeLoss;
        private int treasuryCarry;
        private List<BodyEconomyView> bodies = List.of();
        private List<FacilityView> facilities = List.of();
        private PersonnelView personnel = PersonnelView.empty();
        private SpaceLocalView spaceLocal = SpaceLocalView.empty();
        private Map<String, Integer> homeItemStock = Map.of();
        private ResearchView research = ResearchView.empty();
        private ManufacturingView manufacturing = ManufacturingView.empty();
        private ReconSummaryView recon = ReconSummaryView.empty();
        private List<MessageLogEntryView> messages = List.of();
        private FleetRosterView fleets = FleetRosterView.empty();
        private StarMapView starMap = StarMapView.empty();
        private DiplomacyView diplomacy = DiplomacyView.empty();
        private boolean stationExpansionEnabled;
        private List<StarterTaskView> starterTasks = List.of();
        private ColonisationEditorView colonisationEditor = ColonisationEditorView.closed();
        private MainComputerView mainComputer = MainComputerView.empty();
        private SpaceCombatView spaceCombat = SpaceCombatView.inactive();
        private GroundCombatView groundCombat = GroundCombatView.inactive();
        private TerminalOutcome terminalOutcome = new TerminalOutcome.None();

        private Builder() {}

        private Builder(ColonyEconomyView src) {
            this.selectedBodyId = src.selectedBodyId;
            this.terminalHomeLoss = src.terminalHomeLoss;
            this.treasuryCarry = src.treasuryCarry;
            this.bodies = src.bodies;
            this.facilities = src.facilities;
            this.personnel = src.personnel;
            this.spaceLocal = src.spaceLocal;
            this.homeItemStock = src.homeItemStock;
            this.research = src.research;
            this.manufacturing = src.manufacturing;
            this.recon = src.recon;
            this.messages = src.messages;
            this.fleets = src.fleets;
            this.starMap = src.starMap;
            this.diplomacy = src.diplomacy;
            this.stationExpansionEnabled = src.stationExpansionEnabled;
            this.starterTasks = src.starterTasks;
            this.colonisationEditor = src.colonisationEditor;
            this.mainComputer = src.mainComputer;
            this.spaceCombat = src.spaceCombat;
            this.groundCombat = src.groundCombat;
            this.terminalOutcome = src.terminalOutcome;
        }

        public Builder selectedBodyId(String value) {
            this.selectedBodyId = Objects.requireNonNull(value, "selectedBodyId");
            return this;
        }

        public Builder terminalHomeLoss(boolean value) {
            this.terminalHomeLoss = value;
            return this;
        }

        public Builder treasuryCarry(int value) {
            this.treasuryCarry = value;
            return this;
        }

        public Builder bodies(List<BodyEconomyView> value) {
            this.bodies = Objects.requireNonNull(value, "bodies");
            return this;
        }

        public Builder facilities(List<FacilityView> value) {
            this.facilities = Objects.requireNonNull(value, "facilities");
            return this;
        }

        public Builder personnel(PersonnelView value) {
            this.personnel = Objects.requireNonNull(value, "personnel");
            return this;
        }

        public Builder spaceLocal(SpaceLocalView value) {
            this.spaceLocal = Objects.requireNonNull(value, "spaceLocal");
            return this;
        }

        public Builder homeItemStock(Map<String, Integer> value) {
            this.homeItemStock = Objects.requireNonNull(value, "homeItemStock");
            return this;
        }

        public Builder research(ResearchView value) {
            this.research = Objects.requireNonNull(value, "research");
            return this;
        }

        public Builder manufacturing(ManufacturingView value) {
            this.manufacturing = Objects.requireNonNull(value, "manufacturing");
            return this;
        }

        public Builder recon(ReconSummaryView value) {
            this.recon = Objects.requireNonNull(value, "recon");
            return this;
        }

        public Builder messages(List<MessageLogEntryView> value) {
            this.messages = Objects.requireNonNull(value, "messages");
            return this;
        }

        public Builder fleets(FleetRosterView value) {
            this.fleets = Objects.requireNonNull(value, "fleets");
            return this;
        }

        public Builder starMap(StarMapView value) {
            this.starMap = Objects.requireNonNull(value, "starMap");
            return this;
        }

        public Builder diplomacy(DiplomacyView value) {
            this.diplomacy = Objects.requireNonNull(value, "diplomacy");
            return this;
        }

        public Builder stationExpansionEnabled(boolean value) {
            this.stationExpansionEnabled = value;
            return this;
        }

        public Builder starterTasks(List<StarterTaskView> value) {
            this.starterTasks = Objects.requireNonNull(value, "starterTasks");
            return this;
        }

        public Builder colonisationEditor(ColonisationEditorView value) {
            this.colonisationEditor = Objects.requireNonNull(value, "colonisationEditor");
            return this;
        }

        public Builder mainComputer(MainComputerView value) {
            this.mainComputer = Objects.requireNonNull(value, "mainComputer");
            return this;
        }

        public Builder spaceCombat(SpaceCombatView value) {
            this.spaceCombat = Objects.requireNonNull(value, "spaceCombat");
            return this;
        }

        public Builder groundCombat(GroundCombatView value) {
            this.groundCombat = Objects.requireNonNull(value, "groundCombat");
            return this;
        }

        public Builder terminalOutcome(TerminalOutcome value) {
            this.terminalOutcome = Objects.requireNonNull(value, "terminalOutcome");
            return this;
        }

        /** Validates invariants and constructs the immutable {@link ColonyEconomyView}. */
        public ColonyEconomyView build() {
            return new ColonyEconomyView(
                    selectedBodyId,
                    terminalHomeLoss,
                    treasuryCarry,
                    bodies,
                    facilities,
                    personnel,
                    spaceLocal,
                    homeItemStock,
                    research,
                    manufacturing,
                    recon,
                    messages,
                    fleets,
                    starMap,
                    diplomacy,
                    stationExpansionEnabled,
                    starterTasks,
                    colonisationEditor,
                    mainComputer,
                    spaceCombat,
                    groundCombat,
                    terminalOutcome);
        }
    }
}
