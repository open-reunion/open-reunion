package org.openreunion.testing;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetDestination;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.Forces.UnitWeapons;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.TradeRoute;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.FacilityEntry;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate;

/**
 * Typed, immutable-output fixture DSL for mutating {@link CampaignSnapshot} values without raw JSON map patching or
 * legacy integer code shims.
 *
 * <p>All public methods accepting canonical string IDs and {@code org.openreunion.model} enums stay compatible with
 * {@code :lwjgl3} and {@code :headless} {@code import-control.xml} boundaries while delegating full invariant checks to
 * {@link CampaignSnapshot.Builder#build()}.
 */
public final class CampaignSnapshotFixture {
    private static final int CARGO_ITEM_SLOTS = 13;
    private static final List<UnitClass> UNIT_ORDER = List.of(
            UnitClass.HUNTER,
            UnitClass.STARFIGHTER,
            UnitClass.DESTROYER,
            UnitClass.CRUISER,
            UnitClass.TROOPER,
            UnitClass.BATTLE_TANK,
            UnitClass.AIRCRAFT,
            UnitClass.MISSILE_LAUNCHER);

    private CampaignSnapshot.Builder snapshot;

    private CampaignSnapshotFixture(CampaignSnapshot base) {
        this.snapshot = Objects.requireNonNull(base, "base").toBuilder();
    }

    /** Creates a new fixture DSL seeded from an existing {@link CampaignSnapshot}. */
    public static CampaignSnapshotFixture from(CampaignSnapshot base) {
        return new CampaignSnapshotFixture(base);
    }

    /** Applies {@code mutator} to a fixture starting from {@code base} and returns the validated snapshot. */
    public static CampaignSnapshot mutate(CampaignSnapshot base, Consumer<CampaignSnapshotFixture> mutator) {
        Objects.requireNonNull(mutator, "mutator");
        var fixture = from(base);
        mutator.accept(fixture);
        return fixture.build();
    }

    /** Returns an immutable {@link CampaignSnapshot} validated by {@link CampaignSnapshot}'s constructor. */
    public CampaignSnapshot build() {
        return snapshot.build();
    }

    // ------------------------------------------------------------------
    // Top-level campaign fields
    // ------------------------------------------------------------------

    public CampaignSnapshotFixture date(GameDate date) {
        snapshot.date(date);
        return this;
    }

    public CampaignSnapshotFixture credits(long credits) {
        snapshot.credits(credits);
        return this;
    }

    public CampaignSnapshotFixture homeOres(OreAmounts ores) {
        snapshot.homeOres(ores);
        return this;
    }

    public CampaignSnapshotFixture homeOresUniform(int amount) {
        return homeOres(new OreAmounts(amount, amount, amount, amount, amount, amount));
    }

    public CampaignSnapshotFixture opportunityCounter(int counter) {
        snapshot.opportunityCounter(counter);
        return this;
    }

    public CampaignSnapshotFixture elapsedHours(int hours) {
        snapshot.elapsedHours(hours);
        return this;
    }

    public CampaignSnapshotFixture storyGrade(int grade) {
        snapshot.storyGrade(grade);
        return this;
    }

    public CampaignSnapshotFixture sampledDeadline(int deadline) {
        snapshot.sampledDeadline(deadline);
        return this;
    }

    public CampaignSnapshotFixture productionRate(int rate) {
        snapshot.productionRate(rate);
        return this;
    }

    public CampaignSnapshotFixture heroId(String heroId) {
        snapshot.heroId(heroId);
        return this;
    }

    public CampaignSnapshotFixture improvements(ImprovementSelections improvements) {
        snapshot.improvements(improvements);
        return this;
    }

    public CampaignSnapshotFixture capturedRevision(long revision) {
        snapshot.capturedRevision(revision);
        return this;
    }

    public CampaignSnapshotFixture activeScreen(String screen, OpportunityGate.Context context) {
        snapshot.activeScreen(screen).admittedContext(context);
        return this;
    }

    public CampaignSnapshotFixture activeScreenRunning(String screen) {
        return activeScreen(screen, OpportunityGate.Context.RUNNING);
    }

    public CampaignSnapshotFixture continuation(ContinuationKind continuation) {
        snapshot.continuation(continuation);
        return this;
    }

    public CampaignSnapshotFixture admittedPhase(OpportunityGate.Phase phase) {
        snapshot.admittedPhase(phase);
        return this;
    }

    public CampaignSnapshotFixture facilityAllocatorLastSequence(long seq) {
        snapshot.facilityAllocatorLastSequence(seq);
        return this;
    }

    public CampaignSnapshotFixture noticeAllocatorLastSequence(long seq) {
        snapshot.noticeAllocatorLastSequence(seq);
        return this;
    }

    // ------------------------------------------------------------------
    // Universe knowledge
    // ------------------------------------------------------------------

    public CampaignSnapshotFixture markBodyKnown(String bodyKey, int minInfoLevel) {
        return markBodyKnown(bodyKey, minInfoLevel, false);
    }

    public CampaignSnapshotFixture markBodyKnown(String bodyKey, int minInfoLevel, boolean miningReady) {
        BodyRef ref = BodyRef.parseTaggedKey(bodyKey);
        BodyRef.Planet parent = ref.parentRef().orElseGet(() -> (BodyRef.Planet) ref);
        return editUniverse(u -> {
            var systems = new LinkedHashMap<>(u.systems());
            systems.put(ref.system(), SystemKnowledge.EXPLORED);
            var planets = new LinkedHashMap<>(u.planets());
            planets.put(parent, PlanetKnowledge.EXPLORED);
            var bodies = new ArrayList<>(u.bodies());
            boolean updated = false;
            for (int i = 0; i < bodies.size(); i++) {
                BodyKnowledge bk = bodies.get(i);
                if (bk.body().equals(ref)) {
                    bodies.set(
                            i,
                            new BodyKnowledge(
                                    ref,
                                    true,
                                    Math.max(minInfoLevel, bk.infoLevel()),
                                    miningReady || bk.miningReady()));
                    updated = true;
                    break;
                }
            }
            if (!updated) {
                bodies.add(new BodyKnowledge(ref, true, minInfoLevel, miningReady));
            }
            return u.toBuilder()
                    .systems(systems)
                    .planets(planets)
                    .bodies(bodies)
                    .build();
        });
    }

    public CampaignSnapshotFixture setBodyKnowledge(
            String bodyKey, boolean surveyed, int infoLevel, boolean miningReady) {
        BodyRef ref = BodyRef.parseTaggedKey(bodyKey);
        return editUniverse(u -> {
            var bodies = new ArrayList<>(u.bodies());
            boolean found = false;
            for (int i = 0; i < bodies.size(); i++) {
                if (bodies.get(i).body().equals(ref)) {
                    bodies.set(i, new BodyKnowledge(ref, surveyed, infoLevel, miningReady));
                    found = true;
                    break;
                }
            }
            if (!found) {
                bodies.add(new BodyKnowledge(ref, surveyed, infoLevel, miningReady));
            }
            return u.toBuilder().bodies(bodies).build();
        });
    }

    public CampaignSnapshotFixture revealAllBodiesMinInfo(
            int defaultMinInfo, Map<String, Integer> exactOverrides, boolean miningReady) {
        Objects.requireNonNull(exactOverrides, "exactOverrides");
        return editUniverse(u -> {
            var planets = new LinkedHashMap<>(u.planets());
            var bodies = new ArrayList<BodyKnowledge>(u.bodies().size());
            for (BodyKnowledge bk : u.bodies()) {
                BodyRef ref = bk.body();
                BodyRef.Planet parent = ref.parentRef().orElseGet(() -> (BodyRef.Planet) ref);
                planets.put(parent, PlanetKnowledge.EXPLORED);
                int info = exactOverrides.getOrDefault(ref.taggedKey(), Math.max(defaultMinInfo, bk.infoLevel()));
                bodies.add(new BodyKnowledge(ref, true, info, miningReady));
            }
            return u.toBuilder().planets(planets).bodies(bodies).build();
        });
    }

    public CampaignSnapshotFixture resetSystemKnowledge(
            String systemId,
            SystemKnowledge systemState,
            PlanetKnowledge planetState,
            boolean surveyed,
            int infoLevel,
            boolean miningReady) {
        Objects.requireNonNull(systemId, "systemId");
        Objects.requireNonNull(systemState, "systemState");
        Objects.requireNonNull(planetState, "planetState");
        String prefix = systemId + ".";
        return editUniverse(u -> {
            var systems = new LinkedHashMap<>(u.systems());
            systems.put(new SystemId(systemId), systemState);
            var planets = new LinkedHashMap<>(u.planets());
            planets.replaceAll((p, cur) -> p.taggedKey().startsWith(prefix) ? planetState : cur);
            var bodies = new ArrayList<BodyKnowledge>(u.bodies().size());
            for (BodyKnowledge bk : u.bodies()) {
                if (bk.body().taggedKey().startsWith(prefix)) {
                    bodies.add(new BodyKnowledge(bk.body(), surveyed, infoLevel, miningReady));
                } else {
                    bodies.add(bk);
                }
            }
            return u.toBuilder()
                    .systems(systems)
                    .planets(planets)
                    .bodies(bodies)
                    .build();
        });
    }

    public CampaignSnapshotFixture setSystemKnowledge(String systemId, SystemKnowledge state) {
        var sys = new SystemId(systemId);
        Objects.requireNonNull(state, "state");
        return editUniverse(u -> {
            var systems = new LinkedHashMap<>(u.systems());
            systems.put(sys, state);
            return u.toBuilder().systems(systems).build();
        });
    }

    public CampaignSnapshotFixture setPlanetKnowledge(String planetKey, PlanetKnowledge state) {
        BodyRef ref = BodyRef.parseTaggedKey(planetKey);
        if (!(ref instanceof BodyRef.Planet planet)) {
            throw new IllegalArgumentException("Expected planet key, got: " + planetKey);
        }
        Objects.requireNonNull(state, "state");
        return editUniverse(u -> {
            var planets = new LinkedHashMap<>(u.planets());
            planets.put(planet, state);
            return u.toBuilder().planets(planets).build();
        });
    }

    /** Sets planet knowledge to {@code state} only if currently absent or {@link PlanetKnowledge#HIDDEN}. */
    public CampaignSnapshotFixture revealPlanetIfHidden(String planetKey, PlanetKnowledge state) {
        BodyRef ref = BodyRef.parseTaggedKey(planetKey);
        if (!(ref instanceof BodyRef.Planet planet)) {
            throw new IllegalArgumentException("Expected planet key, got: " + planetKey);
        }
        Objects.requireNonNull(state, "state");
        return editUniverse(u -> {
            var planets = new LinkedHashMap<>(u.planets());
            PlanetKnowledge current = planets.get(planet);
            if (current == null || current == PlanetKnowledge.HIDDEN) {
                planets.put(planet, state);
            }
            return u.toBuilder().planets(planets).build();
        });
    }

    public CampaignSnapshotFixture setBodyName(String bodyKey, String displayName) {
        BodyRef ref = BodyRef.parseTaggedKey(bodyKey);
        Objects.requireNonNull(displayName, "displayName");
        return editUniverse(u -> {
            var names = new LinkedHashMap<>(u.names());
            names.put(ref, displayName);
            return u.toBuilder().names(names).build();
        });
    }

    // ------------------------------------------------------------------
    // Technology & manufacturing
    // ------------------------------------------------------------------

    public CampaignSnapshotFixture markInventionsDone(List<String> inventionIds) {
        Objects.requireNonNull(inventionIds, "inventionIds");
        var idSet = Set.copyOf(inventionIds);
        CampaignSnapshot cur = snapshot.build();
        var updatedInvs = new ArrayList<InventionEntry>(cur.inventions().size());
        for (InventionEntry entry : cur.inventions()) {
            if (idSet.contains(entry.id().value())) {
                updatedInvs.add(new InventionEntry(entry.id(), ResearchKnowledge.DONE, -1));
            } else {
                updatedInvs.add(entry);
            }
        }
        snapshot.inventions(updatedInvs);
        return editOpeningRecords(rec -> {
            var work = new LinkedHashMap<>(rec.researchWork());
            for (String id : inventionIds) {
                work.put(id, 0);
            }
            return rec.toBuilder().researchWork(work).build();
        });
    }

    public CampaignSnapshotFixture markInvention(String inventionId, ResearchKnowledge knowledge, int ideaHours) {
        var target = new InventionId(inventionId);
        Objects.requireNonNull(knowledge, "knowledge");
        CampaignSnapshot cur = snapshot.build();
        var updated = new ArrayList<InventionEntry>(cur.inventions().size());
        boolean found = false;
        for (InventionEntry entry : cur.inventions()) {
            if (entry.id().equals(target)) {
                updated.add(new InventionEntry(target, knowledge, ideaHours));
                found = true;
            } else {
                updated.add(entry);
            }
        }
        if (!found) {
            updated.add(new InventionEntry(target, knowledge, ideaHours));
        }
        snapshot.inventions(updated);
        return this;
    }

    public CampaignSnapshotFixture setActiveResearch(String inventionId) {
        Objects.requireNonNull(inventionId, "inventionId");
        return editEconomy(e -> e.toBuilder().activeResearchId(inventionId).build());
    }

    public CampaignSnapshotFixture setResearchWork(String inventionId, int remainingWork) {
        Objects.requireNonNull(inventionId, "inventionId");
        return editOpeningRecords(rec -> {
            var work = new LinkedHashMap<>(rec.researchWork());
            work.put(inventionId, remainingWork);
            return rec.toBuilder().researchWork(work).build();
        });
    }

    public CampaignSnapshotFixture setManufacturingRate(int rate) {
        snapshot.productionRate(rate);
        return this;
    }

    public CampaignSnapshotFixture clearManufacturingQueue() {
        return editOpeningRecords(
                rec -> rec.toBuilder().queue(Map.of()).pieceWork(Map.of()).build());
    }

    public CampaignSnapshotFixture setManufacturingQueue(String recipeId, int queueCount, int pieceWork) {
        Objects.requireNonNull(recipeId, "recipeId");
        return editOpeningRecords(rec -> {
            var q = new LinkedHashMap<>(rec.queue());
            var pw = new LinkedHashMap<>(rec.pieceWork());
            q.put(recipeId, queueCount);
            pw.put(recipeId, pieceWork);
            return rec.toBuilder().queue(q).pieceWork(pw).build();
        });
    }

    // ------------------------------------------------------------------
    // Facilities
    // ------------------------------------------------------------------

    public CampaignSnapshotFixture addHomeFacility(String facilityTypeId, int x, int y) {
        return addFacility(RetainedEconomyState.HOME_BODY.taggedKey(), facilityTypeId, x, y, 0, 0);
    }

    public CampaignSnapshotFixture addFacility(
            String bodyKey, String facilityTypeId, int x, int y, int remainingWork, int output) {
        return addFacility(bodyKey, facilityTypeId, x, y, remainingWork, output, true, 0, 0, 100);
    }

    public CampaignSnapshotFixture addFacility(
            String bodyKey,
            String facilityTypeId,
            int x,
            int y,
            int remainingWork,
            int output,
            boolean powered,
            int workersAssigned,
            int energyAssigned,
            int efficiency) {
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        var typeId = new FacilityTypeId(facilityTypeId);
        CampaignSnapshot cur = snapshot.build();
        long nextSeq = cur.facilityAllocatorLastSequence() + 1L;
        var list = new ArrayList<FacilityEntry>(cur.facilities());
        list.add(new FacilityEntry(
                nextSeq,
                new FacilityInstallation(
                        typeId,
                        new FacilityInstallation.Site(body, x, y),
                        new FacilityInstallation.Work(remainingWork, output),
                        new FacilityInstallation.Operation(powered, workersAssigned, energyAssigned, efficiency))));
        snapshot.facilities(list).facilityAllocatorLastSequence(nextSeq);
        return this;
    }

    public CampaignSnapshotFixture removeFacilitiesOn(String bodyKey) {
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        CampaignSnapshot cur = snapshot.build();
        var filtered = cur.facilities().stream()
                .filter(fe -> !fe.installation().site().body().equals(body))
                .toList();
        snapshot.facilities(filtered);
        return this;
    }

    public CampaignSnapshotFixture addFacilityIfAbsent(String bodyKey, String facilityTypeId, int x, int y) {
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        var typeId = new FacilityTypeId(facilityTypeId);
        CampaignSnapshot cur = snapshot.build();
        boolean exists = cur.facilities().stream()
                .anyMatch(fe -> fe.installation().site().body().equals(body)
                        && fe.installation().type().equals(typeId));
        if (!exists) {
            return addFacility(bodyKey, facilityTypeId, x, y, 0, 0);
        }
        return this;
    }

    public CampaignSnapshotFixture removeFacilitiesInSystem(String systemId) {
        String prefix = systemId + ".";
        CampaignSnapshot cur = snapshot.build();
        var filtered = cur.facilities().stream()
                .filter(fe -> !fe.installation().site().body().taggedKey().startsWith(prefix))
                .toList();
        snapshot.facilities(filtered);
        return this;
    }

    // ------------------------------------------------------------------
    // Stores & items
    // ------------------------------------------------------------------

    /**
     * Merges {@code itemsToPut} into home item stock and sets home ores to {@code 5_000} uniform across all ore kinds
     * as a convenience preset for deployment and military scenarios.
     */
    public CampaignSnapshotFixture stockHomeItems(Map<String, Integer> itemsToPut) {
        Objects.requireNonNull(itemsToPut, "itemsToPut");
        editOpeningRecords(rec -> {
            var items = new LinkedHashMap<>(rec.items());
            items.putAll(itemsToPut);
            return rec.toBuilder().items(items).build();
        });
        return homeOresUniform(5_000);
    }

    public CampaignSnapshotFixture setHomeItem(String itemId, int count) {
        Objects.requireNonNull(itemId, "itemId");
        return editOpeningRecords(rec -> {
            var items = new LinkedHashMap<>(rec.items());
            items.put(itemId, count);
            return rec.toBuilder().items(items).build();
        });
    }

    // ------------------------------------------------------------------
    // Personnel & Space Local
    // ------------------------------------------------------------------

    public CampaignSnapshotFixture appointRole(StaffRole role, String candidateId, int experience) {
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(candidateId, "candidateId");
        return editEconomy(e -> {
            PersonnelSnapshot p = e.personnel();
            var apps = new EnumMap<StaffRole, String>(StaffRole.class);
            apps.putAll(p.appointments());
            apps.put(role, candidateId);
            var exp = new EnumMap<StaffRole, Integer>(StaffRole.class);
            exp.putAll(p.currentExperience());
            exp.put(role, experience);
            return e.toBuilder()
                    .personnel(p.toBuilder()
                            .appointments(apps)
                            .currentExperience(exp)
                            .build())
                    .build();
        });
    }

    public CampaignSnapshotFixture removeAppointment(StaffRole role) {
        Objects.requireNonNull(role, "role");
        return editEconomy(e -> {
            PersonnelSnapshot p = e.personnel();
            var apps = new EnumMap<StaffRole, String>(StaffRole.class);
            apps.putAll(p.appointments());
            apps.remove(role);
            var courses = p.courses().stream().filter(c -> c.role() != role).toList();
            var quote = p.activeQuote().filter(q -> q.role() != role);
            var pb = p.toBuilder().appointments(apps).courses(courses);
            if (quote.isPresent()) {
                pb.activeQuote(quote.get());
            } else {
                pb.clearActiveQuote();
            }
            return e.toBuilder().personnel(pb.build()).build();
        });
    }

    public CampaignSnapshotFixture currentSkills(DisciplineLevels skills) {
        Objects.requireNonNull(skills, "skills");
        return editEconomy(e -> e.toBuilder()
                .personnel(e.personnel().toBuilder().currentSkills(skills).build())
                .build());
    }

    public CampaignSnapshotFixture setLocalFlags(Set<SpaceLocalFlag> flags) {
        Objects.requireNonNull(flags, "flags");
        return editEconomy(e -> e.toBuilder()
                .spaceLocal(e.spaceLocal().toBuilder().localFlags(flags).build())
                .build());
    }

    public CampaignSnapshotFixture addLocalFlags(SpaceLocalFlag... flags) {
        Objects.requireNonNull(flags, "flags");
        return editEconomy(e -> {
            SpaceLocalSnapshot sl = e.spaceLocal();
            var updated = EnumSet.noneOf(SpaceLocalFlag.class);
            updated.addAll(sl.localFlags());
            for (SpaceLocalFlag flag : flags) {
                updated.add(Objects.requireNonNull(flag, "flag"));
            }
            return e.toBuilder()
                    .spaceLocal(sl.toBuilder().localFlags(updated).build())
                    .build();
        });
    }

    public CampaignSnapshotFixture clearLocalJobs() {
        return editEconomy(e -> e.toBuilder()
                .spaceLocal(e.spaceLocal().toBuilder().jobs(List.of()).build())
                .build());
    }

    public CampaignSnapshotFixture setAllLocalJobHours(int remainingHours) {
        return editEconomy(e -> {
            var updated = e.spaceLocal().jobs().stream()
                    .map(job -> job.withTimerHours(remainingHours))
                    .toList();
            return e.toBuilder()
                    .spaceLocal(e.spaceLocal().toBuilder().jobs(updated).build())
                    .build();
        });
    }

    public CampaignSnapshotFixture setLocalAvailability(LocalActor actor, int availability) {
        Objects.requireNonNull(actor, "actor");
        return editOpeningRecords(rec -> {
            var map = new EnumMap<LocalActor, Integer>(LocalActor.class);
            map.putAll(rec.localAvailability());
            map.put(actor, availability);
            return rec.toBuilder().localAvailability(map).build();
        });
    }

    // ------------------------------------------------------------------
    // Politics
    // ------------------------------------------------------------------

    public CampaignSnapshotFixture setFactionRelation(
            String factionId, String homeBodyKey, boolean alive, FactionRelation relation) {
        var fid = new FactionId(factionId);
        Optional<BodyRef> home = homeBodyKey == null || homeBodyKey.isEmpty()
                ? Optional.empty()
                : Optional.of(BodyRef.parseTaggedKey(homeBodyKey));
        Objects.requireNonNull(relation, "relation");
        return editPolitics(p -> {
            var factions = new ArrayList<>(p.factions());
            boolean updated = false;
            for (int i = 0; i < factions.size(); i++) {
                Politics.Faction existing = factions.get(i);
                if (existing.id().equals(fid)) {
                    factions.set(
                            i,
                            new Politics.Faction(
                                    fid,
                                    home,
                                    alive,
                                    relation,
                                    existing.speed(),
                                    existing.capabilities(),
                                    existing.credits(),
                                    existing.intelligenceReportLevel()));
                    updated = true;
                    break;
                }
            }
            if (!updated) {
                factions.add(new Politics.Faction(
                        fid, home, alive, relation, 10, Set.of(), 0, IntelligenceReportLevel.NONE));
            }
            return new Politics(p.ownership(), factions);
        });
    }

    public CampaignSnapshotFixture setFactionCapabilities(String factionId, Set<UnitClass> capabilities) {
        var fid = new FactionId(factionId);
        Objects.requireNonNull(capabilities, "capabilities");
        Set<UnitClass> copied = UnmodifiableEnumSet.copyOf(UnitClass.class, capabilities);
        return editPolitics(p -> {
            var factions = new ArrayList<>(p.factions());
            for (int i = 0; i < factions.size(); i++) {
                Politics.Faction existing = factions.get(i);
                if (existing.id().equals(fid)) {
                    factions.set(
                            i,
                            new Politics.Faction(
                                    fid,
                                    existing.currentHome(),
                                    existing.alive(),
                                    existing.relation(),
                                    existing.speed(),
                                    copied,
                                    existing.credits(),
                                    existing.intelligenceReportLevel()));
                    return new Politics(p.ownership(), factions);
                }
            }
            throw new IllegalArgumentException("Faction not found: " + factionId);
        });
    }

    public CampaignSnapshotFixture setFactionIntelligence(String factionId, IntelligenceReportLevel level) {
        return editPolitics(p -> p.withReportLevel(new FactionId(factionId), level));
    }

    public CampaignSnapshotFixture setPlayerHolding(String bodyKey, boolean principal) {
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        return editPolitics(p -> {
            var holdings = new ArrayList<>(p.ownership());
            holdings.removeIf(h -> h.body().equals(body));
            holdings.add(new Politics.Holding(body, new Politics.Player(), principal));
            return new Politics(holdings, p.factions());
        });
    }

    public CampaignSnapshotFixture setForeignHolding(String bodyKey, String factionId, boolean principal) {
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        var fid = new FactionId(factionId);
        return editPolitics(p -> {
            var holdings = new ArrayList<>(p.ownership());
            holdings.removeIf(h -> h.body().equals(body));
            holdings.add(new Politics.Holding(body, new Politics.Foreign(fid), principal));
            return new Politics(holdings, p.factions());
        });
    }

    public CampaignSnapshotFixture clearHolding(String bodyKey) {
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        return editPolitics(p -> p.withoutHolding(body));
    }

    public CampaignSnapshotFixture removeHoldingsInSystem(String systemId) {
        String prefix = systemId + ".";
        return editPolitics(p -> {
            var filtered = p.ownership().stream()
                    .filter(h -> !h.body().taggedKey().startsWith(prefix))
                    .toList();
            return new Politics(filtered, p.factions());
        });
    }

    public CampaignSnapshotFixture eliminateFactionsExcept(Set<String> aliveFactionIds) {
        Objects.requireNonNull(aliveFactionIds, "aliveFactionIds");
        return editPolitics(p -> {
            var updated = p.factions().stream()
                    .map(f -> {
                        if (aliveFactionIds.contains(f.id().value())) {
                            return f;
                        }
                        return new Politics.Faction(
                                f.id(),
                                Optional.empty(),
                                false,
                                FactionRelation.ELIMINATED,
                                f.speed(),
                                f.capabilities(),
                                f.credits(),
                                f.intelligenceReportLevel());
                    })
                    .toList();
            return new Politics(p.ownership(), updated);
        });
    }

    /**
     * Replaces all political factions with fresh entries matching {@code catalogue}, applying {@code defaultRelation},
     * {@code relationOverrides}, and {@code homeOverrides} (speed {@code 10}, empty capabilities, zero credits,
     * {@link IntelligenceReportLevel#NONE}), and ensures every faction has a foreign allocator entry.
     */
    public CampaignSnapshotFixture resetAllFactions(
            DefinitionCatalogue catalogue,
            FactionRelation defaultRelation,
            Map<String, FactionRelation> relationOverrides,
            Map<String, String> homeOverrides) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(defaultRelation, "defaultRelation");
        Objects.requireNonNull(relationOverrides, "relationOverrides");
        Objects.requireNonNull(homeOverrides, "homeOverrides");
        editPolitics(p -> {
            var factions = new ArrayList<Politics.Faction>(catalogue.factions().size());
            for (var def : catalogue.factions()) {
                FactionId fid = def.id();
                String id = fid.value();
                String homeKey = homeOverrides.get(id);
                Optional<BodyRef> home = homeKey == null || homeKey.isEmpty()
                        ? Optional.empty()
                        : Optional.of(BodyRef.parseTaggedKey(homeKey));
                FactionRelation relation = relationOverrides.getOrDefault(id, defaultRelation);
                factions.add(
                        new Politics.Faction(fid, home, true, relation, 10, Set.of(), 0, IntelligenceReportLevel.NONE));
            }
            return new Politics(p.ownership(), factions);
        });
        return editForces(f -> {
            var allocs = new LinkedHashMap<>(f.foreignAllocators());
            for (var def : catalogue.factions()) {
                allocs.putIfAbsent(def.id(), 0L);
            }
            return f.toBuilder().foreignAllocators(allocs).build();
        });
    }

    public CampaignSnapshotFixture setAllFactionsAliveExcept(
            Set<String> excludedIds,
            FactionRelation defaultRelation,
            Map<String, FactionRelation> relationOverrides,
            Map<String, String> homeOverrides) {
        Objects.requireNonNull(excludedIds, "excludedIds");
        Objects.requireNonNull(defaultRelation, "defaultRelation");
        Objects.requireNonNull(relationOverrides, "relationOverrides");
        Objects.requireNonNull(homeOverrides, "homeOverrides");
        return editPolitics(p -> {
            var updated = p.factions().stream()
                    .map(f -> {
                        String id = f.id().value();
                        if (excludedIds.contains(id)) {
                            return f;
                        }
                        String homeKey = homeOverrides.get(id);
                        Optional<BodyRef> home = homeKey == null
                                ? f.currentHome()
                                : (homeKey.isEmpty() ? Optional.empty() : Optional.of(BodyRef.parseTaggedKey(homeKey)));
                        FactionRelation relation = relationOverrides.getOrDefault(id, defaultRelation);
                        return new Politics.Faction(
                                f.id(),
                                home,
                                true,
                                relation,
                                f.speed(),
                                f.capabilities(),
                                f.credits(),
                                f.intelligenceReportLevel());
                    })
                    .toList();
            return new Politics(p.ownership(), updated);
        });
    }

    // ------------------------------------------------------------------
    // Forces (typed, zero import-control leaks)
    // ------------------------------------------------------------------

    /**
     * Composite preset that enables full fleet access and group permissions, sets {@code playerFleetAllocator} and
     * {@code selectedMobileFleetId}, resets {@code selectedBody} to {@link RetainedEconomyState#HOME_BODY},
     * {@code selectedStarMapSystemId} to {@code "amnesty"}, clears active interaction, and switches to
     * {@code COMMAND_ROOM} ({@code RUNNING}).
     */
    public CampaignSnapshotFixture unlockAllFleetAccess(long playerFleetAllocator, String selectedFleetId) {
        editForces(f -> f.toBuilder()
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, true, true))
                .playerFleetAllocator(playerFleetAllocator)
                .build());
        editEconomy(e -> e.toBuilder()
                .selectedMobileFleetId(Objects.requireNonNull(selectedFleetId, "selectedFleetId"))
                .selectedBody(RetainedEconomyState.HOME_BODY)
                .selectedStarMapSystemId("amnesty")
                .interaction(new SettledInteraction.None())
                .build());
        return activeScreenRunning("COMMAND_ROOM");
    }

    public CampaignSnapshotFixture setFleetAccess(boolean enabled, List<Boolean> groupKindPermissions) {
        return editForces(f -> f.toBuilder()
                .fleetAccess(enabled)
                .groupKindPermissions(groupKindPermissions)
                .build());
    }

    public CampaignSnapshotFixture clearPlayerFleets() {
        return editForces(f -> f.toBuilder().playerFleets(List.of()).build());
    }

    public CampaignSnapshotFixture removePlayerFleet(String fleetId) {
        long seq = Long.parseUnsignedLong(fleetId);
        return editForces(f -> {
            var filtered = f.playerFleets().stream()
                    .filter(e -> e.id().sequence() != seq)
                    .toList();
            return f.toBuilder().playerFleets(filtered).build();
        });
    }

    public CampaignSnapshotFixture upsertArmyFleet(
            String id,
            String name,
            FleetStatus status,
            String bodyKey,
            int leg2Work,
            Map<UnitClass, Integer> unitCounts) {
        return upsertFleet(id, name, FleetKind.ARMY, status, bodyKey, 0, 0, leg2Work, unitCounts);
    }

    public CampaignSnapshotFixture upsertFleet(
            String id,
            String name,
            FleetKind kind,
            FleetStatus status,
            String bodyKey,
            int leg1Work,
            int jumpWork,
            int leg2Work,
            Map<UnitClass, Integer> unitCounts) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(unitCounts, "unitCounts");
        long seq = Long.parseUnsignedLong(id);
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        var slots = new ArrayList<FleetUnitSlot>(UNIT_ORDER.size());
        for (UnitClass unitClass : UNIT_ORDER) {
            slots.add(new FleetUnitSlot(unitCounts.getOrDefault(unitClass, 0), 0, 0, 0, 0));
        }
        var cargo = new FleetCargo(OreAmounts.ZERO, zeroCargoItems());
        var fleet = new PlayerFleet(
                name,
                kind,
                status,
                new FleetDestination.Body(body),
                leg1Work,
                jumpWork,
                leg2Work,
                new FleetComposition(slots),
                cargo);
        return putPlayerFleet(seq, fleet);
    }

    public CampaignSnapshotFixture upsertFleetToSystem(
            String id,
            String name,
            FleetKind kind,
            FleetStatus status,
            String systemId,
            int leg1Work,
            int jumpWork,
            int leg2Work,
            Map<UnitClass, Integer> unitCounts) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(unitCounts, "unitCounts");
        long seq = Long.parseUnsignedLong(id);
        var slots = new ArrayList<FleetUnitSlot>(UNIT_ORDER.size());
        for (UnitClass unitClass : UNIT_ORDER) {
            slots.add(new FleetUnitSlot(unitCounts.getOrDefault(unitClass, 0), 0, 0, 0, 0));
        }
        var cargo = new FleetCargo(OreAmounts.ZERO, zeroCargoItems());
        var fleet = new PlayerFleet(
                name,
                kind,
                status,
                new FleetDestination.SystemStar(new SystemId(systemId)),
                leg1Work,
                jumpWork,
                leg2Work,
                new FleetComposition(slots),
                cargo);
        return putPlayerFleet(seq, fleet);
    }

    private CampaignSnapshotFixture putPlayerFleet(long seq, PlayerFleet fleet) {
        return editForces(f -> {
            var list = new ArrayList<>(f.playerFleets());
            var entry = new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, seq), fleet);
            int idx = -1;
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i).id().sequence() == seq) {
                    idx = i;
                    break;
                }
            }
            if (idx >= 0) {
                list.set(idx, entry);
            } else {
                list.add(entry);
            }
            long alloc = Long.compareUnsigned(seq, f.playerFleetAllocator()) > 0 ? seq : f.playerFleetAllocator();
            return f.toBuilder().playerFleets(list).playerFleetAllocator(alloc).build();
        });
    }

    public CampaignSnapshotFixture upsertForeignForce(
            String id,
            String factionId,
            String locationBodyKey,
            ForeignForceMission mission,
            ForeignForceActivity activity,
            int hunterCount) {
        return upsertForeignForce(
                id,
                factionId,
                locationBodyKey,
                mission,
                ForeignForceMission.NONE,
                activity,
                0,
                0,
                Map.of(UnitClass.HUNTER, hunterCount));
    }

    public CampaignSnapshotFixture upsertForeignForce(
            String id,
            String factionId,
            String locationBodyKey,
            ForeignForceMission mission,
            ForeignForceActivity activity,
            Map<UnitClass, Integer> unitCounts) {
        return upsertForeignForce(
                id, factionId, locationBodyKey, mission, ForeignForceMission.NONE, activity, 0, 0, unitCounts);
    }

    public CampaignSnapshotFixture upsertForeignForce(
            String id,
            String factionId,
            String locationBodyKey,
            ForeignForceMission mission,
            ForeignForceMission nextMission,
            ForeignForceActivity activity,
            int travel,
            int timer,
            Map<UnitClass, Integer> unitCounts) {
        var fid = new FactionId(factionId);
        BodyRef loc = BodyRef.parseTaggedKey(locationBodyKey);
        long seq = Long.parseUnsignedLong(id);
        Objects.requireNonNull(mission, "mission");
        Objects.requireNonNull(nextMission, "nextMission");
        Objects.requireNonNull(activity, "activity");
        Objects.requireNonNull(unitCounts, "unitCounts");
        var counts = toUnitCounts(unitCounts);
        var ff = new ForeignForce(Optional.of(loc), mission, activity, nextMission, travel, timer, counts);
        return putForeignForce(fid, factionId, seq, ff);
    }

    public CampaignSnapshotFixture replacePlayerFleets(List<PlayerFleet> fleets) {
        Objects.requireNonNull(fleets, "fleets");
        var entries = new ArrayList<Entry<PlayerFleet>>(fleets.size());
        for (int i = 0; i < fleets.size(); i++) {
            entries.add(new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, i + 1L), fleets.get(i)));
        }
        return editForces(f -> f.toBuilder()
                .playerFleets(entries)
                .playerFleetAllocator(entries.size())
                .build());
    }

    public CampaignSnapshotFixture addDormantForeignForce(
            String id, String factionId, Map<UnitClass, Integer> unitCounts) {
        var fid = new FactionId(factionId);
        long seq = Long.parseUnsignedLong(id);
        var ff = new ForeignForce(
                Optional.empty(),
                ForeignForceMission.NONE,
                ForeignForceActivity.DORMANT,
                ForeignForceMission.NONE,
                0,
                0,
                toUnitCounts(unitCounts));
        return putForeignForce(fid, factionId, seq, ff);
    }

    private CampaignSnapshotFixture putForeignForce(FactionId fid, String factionId, long seq, ForeignForce ff) {
        return editForces(f -> {
            var list = new ArrayList<>(f.foreignForces());
            var entry = new Entry<>(EntityId.scoped(EntityKind.FOREIGN_FORCE, factionId, seq), ff);
            int idx = -1;
            for (int i = 0; i < list.size(); i++) {
                var existing = list.get(i);
                if (factionId.equals(existing.id().ownerScope())
                        && existing.id().sequence() == seq) {
                    idx = i;
                    break;
                }
            }
            if (idx >= 0) {
                list.set(idx, entry);
            } else {
                list.add(entry);
            }
            var allocs = new LinkedHashMap<>(f.foreignAllocators());
            long prev = allocs.getOrDefault(fid, 0L);
            if (Long.compareUnsigned(seq, prev) > 0) {
                allocs.put(fid, seq);
            } else {
                allocs.putIfAbsent(fid, prev);
            }
            return f.toBuilder().foreignForces(list).foreignAllocators(allocs).build();
        });
    }

    public CampaignSnapshotFixture removeForeignForce(String factionId, String id) {
        long seq = Long.parseUnsignedLong(id);
        return editForces(f -> {
            var filtered = f.foreignForces().stream()
                    .filter(e -> !(factionId.equals(e.id().ownerScope()) && e.id().sequence() == seq))
                    .toList();
            return f.toBuilder().foreignForces(filtered).build();
        });
    }

    public CampaignSnapshotFixture clearForeignForces() {
        return editForces(f -> f.toBuilder().foreignForces(List.of()).build());
    }

    public CampaignSnapshotFixture removeForeignForcesAt(String bodyKey) {
        BodyRef target = BodyRef.parseTaggedKey(bodyKey);
        return editForces(f -> {
            var filtered = f.foreignForces().stream()
                    .filter(e ->
                            e.value().location().map(loc -> !loc.equals(target)).orElse(true))
                    .toList();
            return f.toBuilder().foreignForces(filtered).build();
        });
    }

    public CampaignSnapshotFixture removeForeignForcesInSystem(String systemId) {
        String prefix = systemId + ".";
        return editForces(f -> {
            var filtered = f.foreignForces().stream()
                    .filter(e -> e.value()
                            .location()
                            .map(loc -> !loc.taggedKey().startsWith(prefix))
                            .orElse(true))
                    .toList();
            return f.toBuilder().foreignForces(filtered).build();
        });
    }

    public CampaignSnapshotFixture removeForeignForcesForFaction(String factionId) {
        Objects.requireNonNull(factionId, "factionId");
        return editForces(f -> {
            var filtered = f.foreignForces().stream()
                    .filter(e -> !factionId.equals(e.id().ownerScope()))
                    .toList();
            return f.toBuilder().foreignForces(filtered).build();
        });
    }

    public CampaignSnapshotFixture removeForeignForcesForFactionExceptAt(String factionId, String keepBodyKey) {
        Objects.requireNonNull(factionId, "factionId");
        BodyRef keep = BodyRef.parseTaggedKey(keepBodyKey);
        return editForces(f -> {
            var filtered = f.foreignForces().stream()
                    .filter(e -> !factionId.equals(e.id().ownerScope())
                            || e.value().location().map(keep::equals).orElse(false))
                    .toList();
            return f.toBuilder().foreignForces(filtered).build();
        });
    }

    public CampaignSnapshotFixture updateFleetPosition(String fleetId, FleetStatus status, String bodyKey) {
        long seq = Long.parseUnsignedLong(fleetId);
        Objects.requireNonNull(status, "status");
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        return editForces(f -> {
            var list = new ArrayList<>(f.playerFleets());
            for (int i = 0; i < list.size(); i++) {
                var entry = list.get(i);
                if (entry.id().sequence() == seq) {
                    PlayerFleet pf = entry.value();
                    list.set(
                            i,
                            new Entry<>(
                                    entry.id(),
                                    new PlayerFleet(
                                            pf.name(),
                                            pf.kind(),
                                            status,
                                            new FleetDestination.Body(body),
                                            pf.leg1Work(),
                                            pf.jumpWork(),
                                            pf.leg2Work(),
                                            pf.composition(),
                                            pf.cargo())));
                    return f.toBuilder().playerFleets(list).build();
                }
            }
            throw new IllegalArgumentException("Player fleet not found: " + fleetId);
        });
    }

    public CampaignSnapshotFixture clearLocalForceUnits() {
        UnitCounts zero = toUnitCounts(Map.of());
        return editForces(f -> {
            var list = f.localForces().stream()
                    .map(entry -> new Entry<>(
                            entry.id(), entry.value().toBuilder().units(zero).build()))
                    .toList();
            return f.toBuilder().localForces(list).build();
        });
    }

    public CampaignSnapshotFixture retainGarrisonsOnlyForForeignHoldings() {
        CampaignSnapshot cur = snapshot.build();
        var foreignBodies = new HashSet<BodyRef>();
        for (Politics.Holding h : cur.strategic().politics().ownership()) {
            if (h.owner() instanceof Politics.Foreign) {
                foreignBodies.add(h.body());
            }
        }
        return editForces(f -> {
            var list = f.garrisons().stream()
                    .filter(g -> foreignBodies.contains(g.body()))
                    .toList();
            return f.toBuilder().garrisons(list).build();
        });
    }

    public CampaignSnapshotFixture setForeignForcesActivityAt(String bodyKey, ForeignForceActivity activity) {
        BodyRef target = BodyRef.parseTaggedKey(bodyKey);
        Objects.requireNonNull(activity, "activity");
        return editForces(f -> {
            var list = f.foreignForces().stream()
                    .map(e -> {
                        ForeignForce ff = e.value();
                        if (ff.location().map(target::equals).orElse(false)) {
                            return new Entry<>(
                                    e.id(),
                                    new ForeignForce(
                                            ff.location(),
                                            ff.mission(),
                                            activity,
                                            ff.nextMission(),
                                            ff.travel(),
                                            ff.timer(),
                                            ff.units()));
                        }
                        return e;
                    })
                    .toList();
            return f.toBuilder().foreignForces(list).build();
        });
    }

    public CampaignSnapshotFixture setLocalForceUnit(
            String bodyKey, UnitClass unitClass, int count, int capacityThousands) {
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        Objects.requireNonNull(unitClass, "unitClass");
        return editForces(f -> {
            var list = new ArrayList<>(f.localForces());
            for (int i = 0; i < list.size(); i++) {
                var entry = list.get(i);
                if (entry.value().body().equals(body)) {
                    LocalForce lf = entry.value();
                    var updatedCounts = new EnumMap<UnitClass, Integer>(UnitClass.class);
                    updatedCounts.putAll(lf.units().counts());
                    updatedCounts.put(unitClass, count);
                    list.set(
                            i,
                            new Entry<>(
                                    entry.id(),
                                    lf.toBuilder()
                                            .units(new UnitCounts(updatedCounts))
                                            .capacityThousands(capacityThousands)
                                            .build()));
                    return f.toBuilder().localForces(list).build();
                }
            }
            return f;
        });
    }

    public CampaignSnapshotFixture upsertFleetSlotAttachments(
            String fleetId, UnitClass unitClass, int att0, int att1, int att2, int att3) {
        long seq = Long.parseUnsignedLong(fleetId);
        int slotIdx = UNIT_ORDER.indexOf(Objects.requireNonNull(unitClass, "unitClass"));
        if (slotIdx < 0) {
            throw new IllegalArgumentException("Unsupported unit class: " + unitClass);
        }
        return editForces(f -> {
            var list = new ArrayList<>(f.playerFleets());
            for (int i = 0; i < list.size(); i++) {
                var entry = list.get(i);
                if (entry.id().sequence() == seq) {
                    PlayerFleet pf = entry.value();
                    var slots = new ArrayList<>(pf.composition().slots());
                    FleetUnitSlot old = slots.get(slotIdx);
                    slots.set(slotIdx, new FleetUnitSlot(old.count(), att0, att1, att2, att3));
                    list.set(
                            i,
                            new Entry<>(
                                    entry.id(),
                                    new PlayerFleet(
                                            pf.name(),
                                            pf.kind(),
                                            pf.status(),
                                            pf.target(),
                                            pf.leg1Work(),
                                            pf.jumpWork(),
                                            pf.leg2Work(),
                                            new FleetComposition(slots),
                                            pf.cargo())));
                    return f.toBuilder().playerFleets(list).build();
                }
            }
            throw new IllegalArgumentException("Player fleet not found: " + fleetId);
        });
    }

    public CampaignSnapshotFixture upsertLocalForce(String bodyKey, Map<UnitClass, Integer> unitCounts) {
        return upsertLocalForce(bodyKey, unitCounts, 100);
    }

    public CampaignSnapshotFixture upsertLocalForce(
            String bodyKey, Map<UnitClass, Integer> unitCounts, int capacityThousands) {
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        UnitCounts counts = toUnitCounts(Objects.requireNonNull(unitCounts, "unitCounts"));
        return editForces(f -> {
            var list = new ArrayList<>(f.localForces());
            int idx = -1;
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i).value().body().equals(body)) {
                    idx = i;
                    break;
                }
            }
            long seq = idx >= 0 ? list.get(idx).id().sequence() : f.localAllocator() + 1L;
            var lf = LocalForce.builder(body, counts, capacityThousands).build();
            var entry = new Entry<>(EntityId.of(EntityKind.LOCAL_FORCE, seq), lf);
            if (idx >= 0) {
                list.set(idx, entry);
            } else {
                list.add(entry);
            }
            long alloc = Long.compareUnsigned(seq, f.localAllocator()) > 0 ? seq : f.localAllocator();
            return f.toBuilder().localForces(list).localAllocator(alloc).build();
        });
    }

    public CampaignSnapshotFixture clearLocalForces() {
        return editForces(f -> f.toBuilder().localForces(List.of()).build());
    }

    public CampaignSnapshotFixture setLocalForceWeapons(
            String bodyKey, UnitClass unitClass, int att0, int att1, int att2, int att3) {
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        Objects.requireNonNull(unitClass, "unitClass");
        return editForces(f -> {
            var list = new ArrayList<>(f.localForces());
            for (int i = 0; i < list.size(); i++) {
                var entry = list.get(i);
                if (entry.value().body().equals(body)) {
                    LocalForce lf = entry.value();
                    var weaponsMap = new EnumMap<UnitClass, List<Integer>>(UnitClass.class);
                    weaponsMap.putAll(lf.weapons().weapons());
                    weaponsMap.put(unitClass, List.of(att0, att1, att2, att3));
                    list.set(
                            i,
                            new Entry<>(
                                    entry.id(),
                                    lf.toBuilder()
                                            .weapons(new UnitWeapons(weaponsMap))
                                            .build()));
                    return f.toBuilder().localForces(list).build();
                }
            }
            throw new IllegalArgumentException("Local force not found for body: " + bodyKey);
        });
    }

    public CampaignSnapshotFixture upsertTradeRoute(
            String fleetId,
            List<String> stopBodyKeys,
            int currentStopIndex,
            int resumePickupIndex,
            TradeRoutePhase phase,
            int dwellHours,
            boolean hubFullAlertArmed) {
        long seq = Long.parseUnsignedLong(fleetId);
        EntityId id = EntityId.of(EntityKind.PLAYER_FLEET, seq);
        List<BodyRef> stops = stopBodyKeys.stream().map(BodyRef::parseTaggedKey).toList();
        var route =
                new TradeRoute(id, stops, currentStopIndex, resumePickupIndex, phase, dwellHours, hubFullAlertArmed);
        return editForces(f -> {
            var list = new ArrayList<>(f.tradeRoutes());
            list.removeIf(r -> r.fleetId().equals(id));
            list.add(route);
            return f.toBuilder().tradeRoutes(list).build();
        });
    }

    public CampaignSnapshotFixture clearTradeRoutes() {
        return editForces(f -> f.toBuilder().tradeRoutes(List.of()).build());
    }

    public CampaignSnapshotFixture removeGarrison(String bodyKey) {
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        return editForces(f -> {
            var list =
                    f.garrisons().stream().filter(g -> !g.body().equals(body)).toList();
            return f.toBuilder().garrisons(list).build();
        });
    }

    public CampaignSnapshotFixture removeGarrisonsInSystem(String systemId) {
        String prefix = systemId + ".";
        return editForces(f -> {
            var list = f.garrisons().stream()
                    .filter(g -> !g.body().taggedKey().startsWith(prefix))
                    .toList();
            return f.toBuilder().garrisons(list).build();
        });
    }

    /** Returns the garrison unit counts stored for {@code bodyKey} (all zero if absent). */
    public static Map<UnitClass, Integer> garrisonCounts(CampaignSnapshot snapshot, String bodyKey) {
        Objects.requireNonNull(snapshot, "snapshot");
        BodyRef target = BodyRef.parseTaggedKey(bodyKey);
        var out = new EnumMap<UnitClass, Integer>(UnitClass.class);
        for (UnitClass unitClass : UNIT_ORDER) {
            out.put(unitClass, 0);
        }
        for (Garrison garrison : snapshot.strategic().forces().garrisons()) {
            if (garrison.body().equals(target)) {
                for (UnitClass unitClass : UNIT_ORDER) {
                    out.put(unitClass, garrison.units().counts().getOrDefault(unitClass, 0));
                }
                break;
            }
        }
        return UnmodifiableEnumMap.copyOf(UnitClass.class, out);
    }

    public CampaignSnapshotFixture upsertGarrison(String bodyKey, Map<UnitClass, Integer> unitCounts) {
        BodyRef body = BodyRef.parseTaggedKey(bodyKey);
        var garrison = new Garrison(body, toUnitCounts(unitCounts));
        return editForces(f -> {
            var list = new ArrayList<>(f.garrisons());
            list.removeIf(g -> g.body().equals(body));
            list.add(garrison);
            return f.toBuilder().garrisons(list).build();
        });
    }

    public CampaignSnapshotFixture clearGarrisons() {
        return editForces(f -> f.toBuilder().garrisons(List.of()).build());
    }

    public CampaignSnapshotFixture clearPendingForeignLaunch() {
        return editForces(f ->
                f.toBuilder().pendingLaunch(new PendingForeignLaunch.None()).build());
    }

    // ------------------------------------------------------------------
    // Economy, story clocks, interaction, colonies, deployments
    // ------------------------------------------------------------------

    public CampaignSnapshotFixture selectedBody(String bodyKey) {
        BodyRef ref = BodyRef.parseTaggedKey(bodyKey);
        return editEconomy(e -> e.toBuilder().selectedBody(ref).build());
    }

    public CampaignSnapshotFixture selectedStarMapSystem(String systemId) {
        Objects.requireNonNull(systemId, "systemId");
        return editEconomy(e -> e.toBuilder().selectedStarMapSystemId(systemId).build());
    }

    public CampaignSnapshotFixture selectedMobileFleet(String fleetId) {
        Objects.requireNonNull(fleetId, "fleetId");
        return editEconomy(e -> e.toBuilder().selectedMobileFleetId(fleetId).build());
    }

    public CampaignSnapshotFixture selectedPlanetForce(String forceId) {
        Objects.requireNonNull(forceId, "forceId");
        return editEconomy(e -> e.toBuilder().selectedPlanetForceId(forceId).build());
    }

    public CampaignSnapshotFixture activeFleetListMode(FleetListMode mode) {
        Objects.requireNonNull(mode, "mode");
        return editEconomy(e -> e.toBuilder().activeFleetListMode(mode).build());
    }

    public CampaignSnapshotFixture interaction(SettledInteraction interaction) {
        Objects.requireNonNull(interaction, "interaction");
        return editEconomy(e -> e.toBuilder().interaction(interaction).build());
    }

    public CampaignSnapshotFixture storyClocks(StoryClockState storyClocks) {
        Objects.requireNonNull(storyClocks, "storyClocks");
        return editEconomy(e -> e.toBuilder().storyClocks(storyClocks).build());
    }

    public CampaignSnapshotFixture editStoryClocks(UnaryOperator<StoryClockState> editor) {
        Objects.requireNonNull(editor, "editor");
        return editEconomy(
                e -> e.toBuilder().storyClocks(editor.apply(e.storyClocks())).build());
    }

    public CampaignSnapshotFixture setColonyRecord(
            String bodyKey,
            boolean founded,
            int population,
            int development,
            int taxRate,
            double morale,
            ColonyHazardState hazard,
            int foundingDays) {
        BodyRef ref = BodyRef.parseTaggedKey(bodyKey);
        Objects.requireNonNull(hazard, "hazard");
        String moraleHex = String.format(Locale.ROOT, "%016x", Double.doubleToRawLongBits(morale));
        editStrategic(st -> {
            var cols = new ArrayList<>(st.records().colonies());
            cols.removeIf(c -> bodyKey.equals(c.body()));
            cols.add(new OpeningRecords.Colony(
                    bodyKey, founded, population, development, taxRate, moraleHex, hazard, foundingDays));
            var updatedRecords = st.records().toBuilder().colonies(cols).build();
            RetainedEconomyState eco = st.economy();
            boolean isPlayerOwned = st.politics().ownership().stream()
                    .anyMatch(h -> ref.equals(h.body()) && h.owner() instanceof Politics.Player);
            if (founded && isPlayerOwned) {
                if (eco.colonyDetails().stream().noneMatch(d -> ref.equals(d.body()))) {
                    var details = new ArrayList<>(eco.colonyDetails());
                    details.add(new RetainedEconomyState.ColonyDetail(ref, 0, 0, 0, false, 0, 0, List.of(), false));
                    eco = eco.toBuilder().colonyDetails(details).build();
                }
            } else if (!founded) {
                var details = new ArrayList<>(eco.colonyDetails());
                if (details.removeIf(d -> ref.equals(d.body()))) {
                    eco = eco.toBuilder().colonyDetails(details).build();
                }
            }
            return st.toBuilder().records(updatedRecords).economy(eco).build();
        });
        return this;
    }

    public CampaignSnapshotFixture setDeployment(
            String bodyKey, int droids, int solar, SatelliteState satellite, int spyShips) {
        BodyRef.parseTaggedKey(bodyKey);
        Objects.requireNonNull(satellite, "satellite");
        return editOpeningRecords(rec -> {
            var deps = new ArrayList<>(rec.deployments());
            deps.removeIf(d -> bodyKey.equals(d.body()));
            deps.add(new OpeningRecords.Deployment(bodyKey, droids, solar, satellite, spyShips));
            return rec.toBuilder().deployments(deps).build();
        });
    }

    public CampaignSnapshotFixture setSpyShips(String bodyKey, int spyShips) {
        BodyRef.parseTaggedKey(bodyKey);
        return editOpeningRecords(rec -> {
            var deps = new ArrayList<>(rec.deployments());
            boolean updated = false;
            for (int i = 0; i < deps.size(); i++) {
                OpeningRecords.Deployment d = deps.get(i);
                if (bodyKey.equals(d.body())) {
                    deps.set(
                            i, new OpeningRecords.Deployment(d.body(), d.droids(), d.solar(), d.satellite(), spyShips));
                    updated = true;
                    break;
                }
            }
            if (!updated) {
                deps.add(new OpeningRecords.Deployment(bodyKey, 0, 0, SatelliteState.NONE, spyShips));
            }
            return rec.toBuilder().deployments(deps).build();
        });
    }

    public CampaignSnapshotFixture removeDeploymentsInSystem(String systemId) {
        String prefix = systemId + ".";
        return editOpeningRecords(rec -> {
            var deps = rec.deployments().stream()
                    .filter(d -> !d.body().startsWith(prefix))
                    .toList();
            return rec.toBuilder().deployments(deps).build();
        });
    }

    public CampaignSnapshotFixture clearColoniesInSystem(String systemId) {
        String prefix = systemId + ".";
        return editOpeningRecords(rec -> {
            var cols = rec.colonies().stream()
                    .map(c -> c.body().startsWith(prefix)
                            ? new OpeningRecords.Colony(c.body(), false, 0, 0, 0, "0000000000000000", c.hazard(), 0)
                            : c)
                    .toList();
            return rec.toBuilder().colonies(cols).build();
        });
    }

    // ------------------------------------------------------------------
    // Low-level domain escape hatches (primarily for :core tests)
    // ------------------------------------------------------------------

    public CampaignSnapshotFixture editUniverse(UnaryOperator<UniverseKnowledge> editor) {
        Objects.requireNonNull(editor, "editor");
        CampaignSnapshot cur = snapshot.build();
        snapshot.universe(editor.apply(cur.universe()));
        return this;
    }

    public CampaignSnapshotFixture editStrategic(UnaryOperator<StrategicState> editor) {
        Objects.requireNonNull(editor, "editor");
        CampaignSnapshot cur = snapshot.build();
        snapshot.strategic(editor.apply(cur.strategic()));
        return this;
    }

    public CampaignSnapshotFixture editPolitics(UnaryOperator<Politics> editor) {
        Objects.requireNonNull(editor, "editor");
        return editStrategic(
                s -> s.toBuilder().politics(editor.apply(s.politics())).build());
    }

    public CampaignSnapshotFixture editForces(UnaryOperator<Forces> editor) {
        Objects.requireNonNull(editor, "editor");
        return editStrategic(s -> s.toBuilder().forces(editor.apply(s.forces())).build());
    }

    public CampaignSnapshotFixture editOpeningRecords(UnaryOperator<OpeningRecords> editor) {
        Objects.requireNonNull(editor, "editor");
        return editStrategic(
                s -> s.toBuilder().records(editor.apply(s.records())).build());
    }

    public CampaignSnapshotFixture editEconomy(UnaryOperator<RetainedEconomyState> editor) {
        Objects.requireNonNull(editor, "editor");
        return editStrategic(
                s -> s.toBuilder().economy(editor.apply(s.economy())).build());
    }

    private static UnitCounts toUnitCounts(Map<UnitClass, Integer> raw) {
        var counts = UnmodifiableEnumMap.<UnitClass, Integer>builder(UnitClass.class);
        for (UnitClass unitClass : UNIT_ORDER) {
            counts.put(unitClass, raw.getOrDefault(unitClass, 0));
        }
        return new UnitCounts(counts.build());
    }

    private static List<Integer> zeroCargoItems() {
        var list = new ArrayList<Integer>(CARGO_ITEM_SLOTS);
        for (int i = 0; i < CARGO_ITEM_SLOTS; i++) {
            list.add(0);
        }
        return list;
    }
}
