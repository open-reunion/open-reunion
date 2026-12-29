package org.openreunion.session.workflow;

import java.util.Map;
import java.util.Objects;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.StandardCampaignKeys.Factions;
import org.openreunion.i18n.TextKey;

/** Canonical presentation ordinals and localisation keys aligned with authored faction order. */
final class FactionPresentationCatalogue {
    private static final Map<FactionId, TextKey> PLURAL_NAME_KEYS = Map.ofEntries(
            Map.entry(Factions.JAANOSIAN, TextKey.FACTION_PLURAL_JAANOSIAN),
            Map.entry(Factions.MORGRUL, TextKey.FACTION_PLURAL_MORGRUL),
            Map.entry(Factions.KALL, TextKey.FACTION_PLURAL_KALL),
            Map.entry(Factions.PHELONIAN, TextKey.FACTION_PLURAL_PHELONIAN),
            Map.entry(Factions.ERAN, TextKey.FACTION_PLURAL_ERAN),
            Map.entry(Factions.LISONIAN, TextKey.FACTION_PLURAL_LISONIAN),
            Map.entry(Factions.UNDORLING, TextKey.FACTION_PLURAL_UNDORLING),
            Map.entry(Factions.HIRACHI, TextKey.FACTION_PLURAL_HIRACHI),
            Map.entry(Factions.DRUEDIAN, TextKey.FACTION_PLURAL_DRUEDIAN),
            Map.entry(Factions.SYONIAN, TextKey.FACTION_PLURAL_SYONIAN),
            Map.entry(Factions.EARTHLING, TextKey.FACTION_PLURAL_EARTHLING));

    private static final Map<FactionId, TextKey> SINGULAR_NAME_KEYS = Map.ofEntries(
            Map.entry(Factions.JAANOSIAN, TextKey.FACTION_SINGULAR_JAANOSIAN),
            Map.entry(Factions.MORGRUL, TextKey.FACTION_SINGULAR_MORGRUL),
            Map.entry(Factions.KALL, TextKey.FACTION_SINGULAR_KALL),
            Map.entry(Factions.PHELONIAN, TextKey.FACTION_SINGULAR_PHELONIAN),
            Map.entry(Factions.ERAN, TextKey.FACTION_SINGULAR_ERAN),
            Map.entry(Factions.LISONIAN, TextKey.FACTION_SINGULAR_LISONIAN),
            Map.entry(Factions.UNDORLING, TextKey.FACTION_SINGULAR_UNDORLING),
            Map.entry(Factions.HIRACHI, TextKey.FACTION_SINGULAR_HIRACHI),
            Map.entry(Factions.DRUEDIAN, TextKey.FACTION_SINGULAR_DRUEDIAN),
            Map.entry(Factions.SYONIAN, TextKey.FACTION_SINGULAR_SYONIAN),
            Map.entry(Factions.EARTHLING, TextKey.FACTION_SINGULAR_EARTHLING));

    private FactionPresentationCatalogue() {}

    static int ordinalOf(DefinitionCatalogue catalogue, FactionId factionId) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(factionId, "factionId");
        var defs = catalogue.factions();
        for (int i = 0; i < defs.size(); i++) {
            if (defs.get(i).id().equals(factionId)) {
                return i + 2;
            }
        }
        throw new IllegalArgumentException("Unknown faction id in catalogue: " + factionId.value());
    }

    static TextKey pluralNameKey(FactionId factionId) {
        Objects.requireNonNull(factionId, "factionId");
        TextKey key = PLURAL_NAME_KEYS.get(factionId);
        if (key == null) {
            throw new IllegalArgumentException("Unknown faction id: " + factionId.value());
        }
        return key;
    }

    static TextKey singularNameKey(FactionId factionId) {
        Objects.requireNonNull(factionId, "factionId");
        TextKey key = SINGULAR_NAME_KEYS.get(factionId);
        if (key == null) {
            throw new IllegalArgumentException("Unknown faction id: " + factionId.value());
        }
        return key;
    }
}
