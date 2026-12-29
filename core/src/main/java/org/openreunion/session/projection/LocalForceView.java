package org.openreunion.session.projection;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.model.UnitClass;

/** Player-owned force stationed at a known body. */
public record LocalForceView(
        String id,
        String bodyId,
        String name,
        int capacityThousands,
        Map<UnitClass, Integer> units,
        Map<UnitClass, List<Integer>> weapons,
        List<Integer> items) {

    public static final List<Integer> ZERO_ITEMS = List.of(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);

    public LocalForceView {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(bodyId, "bodyId");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(units, "units");
        Objects.requireNonNull(weapons, "weapons");
        Objects.requireNonNull(items, "items");
        units = UnmodifiableEnumMap.copyOf(UnitClass.class, units);
        var weaponsCopy = UnmodifiableEnumMap.<UnitClass, List<Integer>>builder(UnitClass.class);
        for (Map.Entry<UnitClass, List<Integer>> entry : weapons.entrySet()) {
            UnitClass key = Objects.requireNonNull(entry.getKey(), "weapons key");
            List<Integer> list = Objects.requireNonNull(entry.getValue(), "weapons list");
            weaponsCopy.put(key, List.copyOf(list));
        }
        weapons = weaponsCopy.build();
        items = List.copyOf(items);
    }
}
