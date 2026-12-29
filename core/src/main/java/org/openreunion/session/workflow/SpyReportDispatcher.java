package org.openreunion.session.workflow;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.colonies.ColonyState;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityIdAllocator;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.LocalActor;
import org.openreunion.model.SpyReportKind;
import org.openreunion.model.UnitClass;
import org.openreunion.politics.Politics;
import org.openreunion.spacelocal.SpaceLocalState;

/**
 * Formats and queues multi-modal espionage report alerts and commits the resulting faction intelligence-level update
 * once the player finishes acknowledging the report sequence.
 */
final class SpyReportDispatcher {
    private static final UnitClass[] SPY_SHIP_ORDER = {
        UnitClass.HUNTER, UnitClass.STARFIGHTER, UnitClass.DESTROYER, UnitClass.CRUISER
    };
    private static final TextKey[] SPY_SHIP_KEYS = {
        TextKey.SPY_SHIP_LABEL_HUNTER,
        TextKey.SPY_SHIP_LABEL_FIGHTER,
        TextKey.SPY_SHIP_LABEL_DESTROYER,
        TextKey.SPY_SHIP_LABEL_CRUISER
    };
    private static final UnitClass[] SPY_GROUND_ORDER = {
        UnitClass.TROOPER, UnitClass.BATTLE_TANK, UnitClass.AIRCRAFT, UnitClass.MISSILE_LAUNCHER
    };
    private static final TextKey[] SPY_GROUND_KEYS = {
        TextKey.SPY_GROUND_LABEL_TROOPER,
        TextKey.SPY_GROUND_LABEL_TANK,
        TextKey.SPY_GROUND_LABEL_AIRCRAFT,
        TextKey.SPY_GROUND_LABEL_MISSILE
    };

    private record PendingSpyReportFinish(int raceIndex, SpyReportKind reportKind) {}

    private final ArrayDeque<HourSequence.CampaignAlertNotification> pendingModals = new ArrayDeque<>();
    private PendingSpyReportFinish pendingFinish;

    void clear() {
        pendingModals.clear();
        pendingFinish = null;
    }

    Optional<HourSequence.CampaignAlertNotification> beginReport(
            int raceIndex,
            SpyReportKind reportKind,
            DefinitionCatalogue catalogue,
            Politics politics,
            Map<BodyRef, ColonyState> colonies,
            Forces forces,
            EntityIdAllocator noticeIds,
            Function<BodyRef, LocalisedText> bodyLongNameFormatter) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(reportKind, "reportKind");
        Objects.requireNonNull(noticeIds, "noticeIds");
        Objects.requireNonNull(bodyLongNameFormatter, "bodyLongNameFormatter");
        pendingModals.clear();
        pendingFinish = new PendingSpyReportFinish(raceIndex, reportKind);
        int zeroIdx = raceIndex - 2;
        if (zeroIdx < 0 || zeroIdx >= catalogue.factions().size()) {
            return Optional.empty();
        }
        FactionId fid = catalogue.factions().get(zeroIdx).id();
        LocalisedText factionName = LocalisedText.of(FactionPresentationCatalogue.pluralNameKey(fid));
        switch (reportKind) {
            case POLITICAL, GARRISON -> {
                if (colonies != null) {
                    enqueueColonyReports(
                            fid,
                            factionName,
                            reportKind,
                            catalogue,
                            politics,
                            colonies,
                            forces,
                            noticeIds,
                            bodyLongNameFormatter);
                }
            }
            case ARMY -> {
                if (forces != null) {
                    enqueueForceReports(fid, factionName, forces, noticeIds);
                }
            }
            case WEAPONS -> {
                if (politics != null) {
                    enqueueCapabilityReport(fid, factionName, politics, noticeIds);
                }
            }
        }
        return pollNextModal();
    }

    Optional<HourSequence.CampaignAlertNotification> pollNextModal() {
        return Optional.ofNullable(pendingModals.pollFirst());
    }

    Politics commitFinish(DefinitionCatalogue catalogue, Politics politics, SpaceLocalState spaceLocal) {
        if (pendingFinish == null) {
            return politics;
        }
        int raceIdx = pendingFinish.raceIndex();
        SpyReportKind reportKind = pendingFinish.reportKind();
        pendingFinish = null;
        Objects.requireNonNull(catalogue, "catalogue");
        Politics updated = politics;
        int zeroIdx = raceIdx - 2;
        if (updated != null && zeroIdx >= 0 && zeroIdx < catalogue.factions().size()) {
            FactionId fid = catalogue.factions().get(zeroIdx).id();
            IntelligenceReportLevel current = updated.factions().get(zeroIdx).intelligenceReportLevel();
            if (reportKind == SpyReportKind.POLITICAL && current != IntelligenceReportLevel.MILITARY) {
                updated = updated.withReportLevel(fid, IntelligenceReportLevel.POLITICAL);
            } else if (reportKind == SpyReportKind.GARRISON) {
                updated = updated.withReportLevel(fid, IntelligenceReportLevel.MILITARY);
            }
        }
        if (spaceLocal != null) {
            spaceLocal.clearActiveJob(LocalActor.SPY);
        }
        return updated;
    }

    private void enqueueColonyReports(
            FactionId fid,
            LocalisedText factionName,
            SpyReportKind reportKind,
            DefinitionCatalogue catalogue,
            Politics politics,
            Map<BodyRef, ColonyState> colonies,
            Forces forces,
            EntityIdAllocator noticeIds,
            Function<BodyRef, LocalisedText> bodyLongNameFormatter) {
        for (BodyDefinition bodyDef : catalogue.bodies()) {
            BodyRef body = bodyDef.location();
            Optional<Politics.Holding> holdingOpt = holdingOf(politics, body);
            if (holdingOpt.isEmpty()) {
                continue;
            }
            Politics.Holding holding = holdingOpt.get();
            if (!(holding.owner() instanceof Politics.Foreign(var heldBy)) || !heldBy.equals(fid)) {
                continue;
            }
            ColonyState colony = colonies.get(body);
            if (colony == null || !colony.founded()) {
                continue;
            }
            LocalisedText title = bodyLongNameFormatter.apply(body);
            var items = new ArrayList<LocalisedText>(10);
            items.add(LocalisedText.of(TextKey.SPY_HEADER, Map.of("faction", factionName)));
            if (reportKind == SpyReportKind.POLITICAL) {
                TextKey locationKey = holding.principal() ? TextKey.SPY_HOMEWORLD : TextKey.SPY_COLONY;
                items.add(LocalisedText.of(locationKey, Map.of("longBody", title)));
            } else {
                UnitCounts garrison = forces != null
                        ? forces.garrisonAt(body).map(Forces.Garrison::units).orElse(UnitCounts.zero())
                        : UnitCounts.zero();
                items.add(LocalisedText.of(TextKey.SPY_GARRISON_HEADER, Map.of("longBody", title)));
                appendSpyUnitCounts(items, garrison);
            }
            LocalisedText localised = LocalisedText.sequence(items);
            pendingModals.addLast(new HourSequence.CampaignAlertNotification(
                    noticeIds.allocate(), "SPY_REPORT", fid.value(), body.taggedKey(), localised));
        }
    }

    private void enqueueForceReports(
            FactionId fid, LocalisedText factionName, Forces forces, EntityIdAllocator noticeIds) {
        int forceNumber = 0;
        for (OrderedEntityRegistry.Entry<ForeignForce> entry : forces.foreignForces()) {
            if (!fid.value().equals(entry.id().ownerScope())) {
                continue;
            }
            forceNumber++;
            ForeignForce force = entry.value();
            if (force.activity() == ForeignForceActivity.DORMANT || force.mission() == ForeignForceMission.NONE) {
                continue;
            }
            var items = new ArrayList<LocalisedText>(10);
            items.add(LocalisedText.of(TextKey.SPY_HEADER, Map.of("faction", factionName)));
            items.add(LocalisedText.of(TextKey.SPY_FLEET_POWER_HEADER, Map.of("number", forceNumber)));
            appendSpyUnitCounts(items, force.units());
            LocalisedText localised = LocalisedText.sequence(items);
            String targetId = force.location().map(BodyRef::taggedKey).orElse(fid.value());
            pendingModals.addLast(new HourSequence.CampaignAlertNotification(
                    noticeIds.allocate(), "SPY_REPORT", fid.value(), targetId, localised));
        }
    }

    private void enqueueCapabilityReport(
            FactionId fid, LocalisedText factionName, Politics politics, EntityIdAllocator noticeIds) {
        Set<UnitClass> capabilities = politics.faction(fid)
                .map(Politics.Faction::capabilities)
                .orElse(UnmodifiableEnumSet.empty(UnitClass.class));
        var items = new ArrayList<LocalisedText>(10);
        items.add(LocalisedText.of(TextKey.SPY_HEADER, Map.of("faction", factionName)));
        items.add(LocalisedText.of(TextKey.SPY_WEAPONS_HEADER));
        for (int i = 0; i < SPY_SHIP_ORDER.length; i++) {
            if (capabilities.contains(SPY_SHIP_ORDER[i])) {
                items.add(LocalisedText.of(SPY_SHIP_KEYS[i]));
            }
        }
        for (int i = 0; i < SPY_GROUND_ORDER.length; i++) {
            if (capabilities.contains(SPY_GROUND_ORDER[i])) {
                items.add(LocalisedText.of(SPY_GROUND_KEYS[i]));
            }
        }
        LocalisedText localised = LocalisedText.sequence(items);
        pendingModals.addLast(new HourSequence.CampaignAlertNotification(
                noticeIds.allocate(), "SPY_REPORT", fid.value(), fid.value(), localised));
    }

    private static void appendSpyUnitCounts(List<LocalisedText> items, UnitCounts counts) {
        for (int i = 0; i < SPY_SHIP_ORDER.length; i++) {
            int count = counts.counts().get(SPY_SHIP_ORDER[i]) & 0xFFFF;
            items.add(LocalisedText.of(
                    TextKey.SPY_UNIT_COUNT_LINE, Map.of("count", count, "label", LocalisedText.of(SPY_SHIP_KEYS[i]))));
        }
        for (int i = 0; i < SPY_GROUND_ORDER.length; i++) {
            int count = counts.counts().get(SPY_GROUND_ORDER[i]) & 0xFFFF;
            items.add(LocalisedText.of(
                    TextKey.SPY_UNIT_COUNT_LINE,
                    Map.of("count", count, "label", LocalisedText.of(SPY_GROUND_KEYS[i]))));
        }
    }

    private static Optional<Politics.Holding> holdingOf(Politics politics, BodyRef body) {
        if (politics == null) {
            return Optional.empty();
        }
        for (Politics.Holding holding : politics.ownership()) {
            if (holding.body().equals(body)) {
                return Optional.of(holding);
            }
        }
        return Optional.empty();
    }
}
