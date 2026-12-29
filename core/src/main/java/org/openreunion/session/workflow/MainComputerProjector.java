package org.openreunion.session.workflow;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import org.openreunion.colonies.ColonyState;
import org.openreunion.colonies.ReconnaissanceState;
import org.openreunion.colonies.ReconnaissanceState.BodyReconRecord;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.StandardCampaignKeys.Systems;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.SystemDefinition;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.MainComputerMode;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.politics.Politics;
import org.openreunion.session.projection.MainComputerView;
import org.openreunion.session.projection.MainComputerView.MainComputerRowKind;
import org.openreunion.session.projection.MainComputerView.MainComputerRowView;

/** Pure read-only projector building the Ship's Main Computer planet/moon directory view. */
final class MainComputerProjector {
    private MainComputerProjector() {}

    static MainComputerView projectMainComputer(
            MainComputerMode mode,
            DefinitionCatalogue catalogue,
            Map<SystemId, SystemKnowledge> systemKnowledge,
            List<BodyKnowledge> knownBodies,
            Politics politics,
            Map<BodyRef, ColonyState> colonies,
            ReconnaissanceState reconnaissance,
            Map<BodyRef, Integer> bodyDroids,
            Function<String, String> bodyNameLookup,
            boolean antaresDestroyed) {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(catalogue, "catalogue");
        if (catalogue.systems().isEmpty()) {
            return new MainComputerView(mode, List.of());
        }
        Map<BodyRef, BodyKnowledge> knownBodyMap = Map.of();
        if (reconnaissance == null) {
            var built = new LinkedHashMap<BodyRef, BodyKnowledge>(knownBodies.size());
            for (BodyKnowledge kb : knownBodies) {
                built.put(kb.body(), kb);
            }
            knownBodyMap = built;
        }
        var rows = new ArrayList<MainComputerRowView>();
        for (SystemDefinition sys : catalogue.systems()) {
            if (!systemKnowledge.getOrDefault(sys.id(), SystemKnowledge.HIDDEN).isOpen()
                    || (antaresDestroyed && Systems.ANTARES.equals(sys.id()))) {
                continue;
            }
            String sysDisplayName = capitaliseSystemId(sys.id().value());
            for (BodyRef.Planet planet : sys.planets()) {
                appendMainComputerBodyRows(
                        rows,
                        mode,
                        sysDisplayName,
                        planet,
                        planet,
                        false,
                        catalogue,
                        knownBodyMap,
                        politics,
                        colonies,
                        reconnaissance,
                        bodyDroids,
                        bodyNameLookup);
                for (BodyRef moon : catalogue.moonsOf(planet)) {
                    appendMainComputerBodyRows(
                            rows,
                            mode,
                            sysDisplayName,
                            planet,
                            moon,
                            true,
                            catalogue,
                            knownBodyMap,
                            politics,
                            colonies,
                            reconnaissance,
                            bodyDroids,
                            bodyNameLookup);
                }
            }
        }
        return new MainComputerView(mode, rows);
    }

    private static void appendMainComputerBodyRows(
            List<MainComputerRowView> rows,
            MainComputerMode mode,
            String sysDisplayName,
            BodyRef.Planet parentPlanet,
            BodyRef body,
            boolean isMoon,
            DefinitionCatalogue catalogue,
            Map<BodyRef, BodyKnowledge> knownBodyMap,
            Politics politics,
            Map<BodyRef, ColonyState> colonies,
            ReconnaissanceState reconnaissance,
            Map<BodyRef, Integer> bodyDroids,
            Function<String, String> bodyNameLookup) {
        Optional<MainComputerRowKind> classification = classifyMainComputerBody(
                mode, body, catalogue, knownBodyMap, politics, colonies, reconnaissance, bodyDroids);
        if (classification.isEmpty()) {
            return;
        }
        MainComputerRowKind rowKind = classification.get();
        LocalisedText prefix = mainComputerPrefix(rowKind);
        String parentName = resolveBodyDisplay(bodyNameLookup, parentPlanet);
        LocalisedText locationLine = isMoon
                ? LocalisedText.of(
                        TextKey.MAIN_COMPUTER_BODY_MOON_PARENT, Map.of("system", sysDisplayName, "body", parentName))
                : LocalisedText.of(
                        TextKey.MAIN_COMPUTER_BODY_PLANET, Map.of("system", sysDisplayName, "body", parentName));
        String bodyKey = body.taggedKey();
        rows.add(new MainComputerRowView(rowKind, prefix, bodyKey, locationLine, false));
        if (isMoon) {
            String moonName = resolveBodyDisplay(bodyNameLookup, body);
            LocalisedText moonLine = LocalisedText.of(TextKey.MAIN_COMPUTER_BODY_MOON, Map.of("moon", moonName));
            rows.add(new MainComputerRowView(rowKind, prefix, bodyKey, moonLine, true));
        }
    }

    private static Optional<MainComputerRowKind> classifyMainComputerBody(
            MainComputerMode mode,
            BodyRef body,
            DefinitionCatalogue catalogue,
            Map<BodyRef, BodyKnowledge> knownBodyMap,
            Politics politics,
            Map<BodyRef, ColonyState> colonies,
            ReconnaissanceState reconnaissance,
            Map<BodyRef, Integer> bodyDroids) {
        Politics.Owner rawOwner = politics.ownerOf(body).orElse(null);
        boolean owned = rawOwner instanceof Politics.Player;
        FactionId foreignFaction = rawOwner instanceof Politics.Foreign(var fid) ? fid : null;
        ColonyState colony = colonies.get(body);
        boolean founded = colony != null && colony.founded();
        boolean foundingPending = colony != null && colony.foundingPending();
        int droids = bodyDroids.getOrDefault(body, 0);
        BodyReconRecord reconRec = reconnaissance != null ? reconnaissance.body(body) : null;
        BodyKnowledge fallbackKb = reconRec == null ? knownBodyMap.get(body) : null;
        int infoLevel;
        if (reconRec != null) {
            infoLevel = reconRec.infoLevel();
        } else if (fallbackKb != null) {
            infoLevel = fallbackKb.infoLevel();
        } else {
            infoLevel = 0;
        }
        boolean surveyed = reconRec != null ? reconRec.surveyed() : (fallbackKb != null && fallbackKb.surveyed());
        boolean miningReady =
                reconRec != null ? reconRec.miningReady() : (fallbackKb != null && fallbackKb.miningReady());

        return switch (mode) {
            case OWNED -> {
                if (!owned) {
                    yield Optional.empty();
                }
                if (!founded && droids > 0) {
                    yield Optional.of(MainComputerRowKind.OWNED_MINER_STATION);
                }
                if (founded) {
                    yield Optional.of(MainComputerRowKind.OWNED_COLONY);
                }
                yield Optional.empty();
            }
            case USEFUL -> {
                if (founded || foundingPending) {
                    yield Optional.empty();
                }
                boolean colonisable = infoLevel > 29
                        && surveyed
                        && foreignFaction == null
                        && FacilityManager.isColonisableSurface(catalogue, body);
                if (colonisable) {
                    yield Optional.of(MainComputerRowKind.USEFUL_COLONISABLE);
                }
                if (rawOwner == null && droids == 0 && infoLevel > 9 && miningReady) {
                    yield Optional.of(MainComputerRowKind.USEFUL_MINEABLE);
                }
                yield Optional.empty();
            }
            case ALIEN -> classifyForeignMainComputerBody(foreignFaction, infoLevel, politics);
        };
    }

    private static Optional<MainComputerRowKind> classifyForeignMainComputerBody(
            FactionId foreignFaction, int infoLevel, Politics politics) {
        if (foreignFaction == null) {
            return Optional.empty();
        }
        FactionRelation relation = politics.relationOf(foreignFaction);
        boolean known = relation.isContacted() || infoLevel >= 40;
        if (known && relation.isAllied()) {
            return Optional.of(MainComputerRowKind.ALIEN_FRIENDLY_COLONY);
        }
        if (known && relation.isHostile()) {
            return Optional.of(MainComputerRowKind.ALIEN_ENEMY_COLONY);
        }
        if ((known && relation.isNeutral()) || (!known && infoLevel >= 30)) {
            return Optional.of(MainComputerRowKind.ALIEN_PRESENCE);
        }
        return Optional.empty();
    }

    private static String resolveBodyDisplay(Function<String, String> lookup, BodyRef body) {
        String key = body.taggedKey();
        String name = lookup != null ? lookup.apply(key) : key;
        return (name != null && !name.isBlank()) ? name : key;
    }

    private static LocalisedText mainComputerPrefix(MainComputerRowKind kind) {
        TextKey key = switch (kind) {
            case OWNED_MINER_STATION -> TextKey.MAIN_COMPUTER_OWNED_MINER_STATION;
            case OWNED_COLONY -> TextKey.MAIN_COMPUTER_OWNED_COLONY;
            case USEFUL_MINEABLE -> TextKey.MAIN_COMPUTER_USEFUL_MINEABLE;
            case USEFUL_COLONISABLE -> TextKey.MAIN_COMPUTER_USEFUL_COLONISABLE;
            case ALIEN_FRIENDLY_COLONY -> TextKey.MAIN_COMPUTER_ALIEN_FRIENDLY;
            case ALIEN_ENEMY_COLONY -> TextKey.MAIN_COMPUTER_ALIEN_ENEMY;
            case ALIEN_PRESENCE -> TextKey.MAIN_COMPUTER_ALIEN_PRESENCE;
        };
        return LocalisedText.of(key);
    }

    private static String capitaliseSystemId(String rawSystemId) {
        if (rawSystemId == null || rawSystemId.isEmpty()) {
            return "";
        }
        return Character.toUpperCase(rawSystemId.charAt(0))
                + rawSystemId.substring(1).toLowerCase(Locale.ROOT);
    }
}
