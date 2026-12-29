package org.openreunion.collections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.Spliterator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class UnmodifiableEnumCollectionsTest {
    private enum SmallEnum {
        ALPHA,
        BETA,
        GAMMA,
        DELTA
    }

    private enum OtherEnum {
        ONE,
        TWO
    }

    private enum EmptyEnum {}

    private enum PolymorphicEnum {
        FIRST {
            @Override
            int code() {
                return 1;
            }
        },
        SECOND {
            @Override
            int code() {
                return 2;
            }
        };

        abstract int code();
    }

    private enum JumboEnum {
        E00,
        E01,
        E02,
        E03,
        E04,
        E05,
        E06,
        E07,
        E08,
        E09,
        E10,
        E11,
        E12,
        E13,
        E14,
        E15,
        E16,
        E17,
        E18,
        E19,
        E20,
        E21,
        E22,
        E23,
        E24,
        E25,
        E26,
        E27,
        E28,
        E29,
        E30,
        E31,
        E32,
        E33,
        E34,
        E35,
        E36,
        E37,
        E38,
        E39,
        E40,
        E41,
        E42,
        E43,
        E44,
        E45,
        E46,
        E47,
        E48,
        E49,
        E50,
        E51,
        E52,
        E53,
        E54,
        E55,
        E56,
        E57,
        E58,
        E59,
        E60,
        E61,
        E62,
        E63,
        E64,
        E65,
        E66,
        E67,
        E68,
        E69
    }

    @Test
    @DisplayName("UnmodifiableEnumMap empty, of, and copyOf preserve caching, identity, and defensive isolation")
    void mapFactoriesPreserveCachingIdentityAndIsolation() {
        UnmodifiableEnumMap<SmallEnum, Integer> empty1 = UnmodifiableEnumMap.empty(SmallEnum.class);
        UnmodifiableEnumMap<SmallEnum, Integer> empty2 = UnmodifiableEnumMap.empty(SmallEnum.class);
        assertThat(empty1).isSameAs(empty2).isEmpty();
        assertThat(empty1.size()).isZero();
        assertThat(empty1.keyType()).isEqualTo(SmallEnum.class);
        assertThat(UnmodifiableEnumMap.copyOf(SmallEnum.class, Map.of())).isSameAs(empty1);
        assertThat(UnmodifiableEnumMap.copyOf(SmallEnum.class, new HashMap<>())).isSameAs(empty1);

        UnmodifiableEnumMap<SmallEnum, Integer> single = UnmodifiableEnumMap.of(SmallEnum.GAMMA, 42);
        assertThat(single).containsExactly(Map.entry(SmallEnum.GAMMA, 42));
        assertThat(UnmodifiableEnumMap.copyOf(SmallEnum.class, single)).isSameAs(single);

        var mutable = new EnumMap<SmallEnum, Integer>(SmallEnum.class);
        mutable.put(SmallEnum.DELTA, 7);
        mutable.put(SmallEnum.ALPHA, 3);
        UnmodifiableEnumMap<SmallEnum, Integer> copy = UnmodifiableEnumMap.copyOf(SmallEnum.class, mutable);
        mutable.put(SmallEnum.BETA, 9);
        mutable.clear();

        assertThat(copy).containsExactly(Map.entry(SmallEnum.ALPHA, 3), Map.entry(SmallEnum.DELTA, 7));
        assertThat(UnmodifiableEnumMap.copyOf(SmallEnum.class, copy)).isSameAs(copy);

        UnmodifiableEnumMap<SmallEnum, Integer> fromOtherEmpty =
                UnmodifiableEnumMap.copyOf(SmallEnum.class, emptyOtherMap());
        assertThat(fromOtherEmpty).isSameAs(empty1);
        assertThat(fromOtherEmpty.keyType()).isEqualTo(SmallEnum.class);
    }

    @Test
    @DisplayName("UnmodifiableEnumMap iterates in canonical enum declaration order for regular and jumbo enums")
    void mapIteratesInCanonicalDeclarationOrder() {
        var insertion = new LinkedHashMap<SmallEnum, String>();
        SmallEnum[] constants = SmallEnum.values();
        for (int i = constants.length - 1; i >= 0; i--) {
            insertion.put(constants[i], constants[i].name());
        }
        UnmodifiableEnumMap<SmallEnum, String> smallMap = UnmodifiableEnumMap.copyOf(SmallEnum.class, insertion);
        assertThat(new ArrayList<>(smallMap.keySet())).containsExactly(constants);
        assertThat(new ArrayList<>(smallMap.values())).containsExactly("ALPHA", "BETA", "GAMMA", "DELTA");
        assertThat(smallMap.toString()).isEqualTo("{ALPHA=ALPHA, BETA=BETA, GAMMA=GAMMA, DELTA=DELTA}");
        assertThat(UnmodifiableEnumMap.empty(SmallEnum.class).toString()).isEqualTo("{}");

        var forEachKeys = new ArrayList<SmallEnum>();
        smallMap.forEach((k, _) -> forEachKeys.add(k));
        assertThat(forEachKeys).containsExactly(constants);

        JumboEnum[] allJumbo = JumboEnum.values();
        assertThat(allJumbo).hasSize(70);
        UnmodifiableEnumMap<JumboEnum, Integer> jumboMap = UnmodifiableEnumMap.<JumboEnum, Integer>builder(
                        JumboEnum.class)
                .put(JumboEnum.E69, 4)
                .put(JumboEnum.E00, 1)
                .put(JumboEnum.E64, 3)
                .put(JumboEnum.E63, 2)
                .build();
        assertThat(new ArrayList<>(jumboMap.keySet()))
                .containsExactly(JumboEnum.E00, JumboEnum.E63, JumboEnum.E64, JumboEnum.E69);
        assertThat(new ArrayList<>(jumboMap.values())).containsExactly(1, 2, 3, 4);
    }

    @Test
    @DisplayName("UnmodifiableEnumMap builder transfers cleanly and isolates post-build mutations via copy-on-write")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void mapBuilderSupportsChainingOverwriteAndCopyOnWrite() {
        UnmodifiableEnumMap.Builder<SmallEnum, Integer> emptyBuilder = UnmodifiableEnumMap.builder(SmallEnum.class);
        assertThat(emptyBuilder.isEmpty()).isTrue();
        assertThat(emptyBuilder.size()).isZero();
        assertThat(emptyBuilder.containsKey(SmallEnum.ALPHA)).isFalse();
        assertThat(emptyBuilder.build()).isSameAs(UnmodifiableEnumMap.empty(SmallEnum.class));
        assertThat(emptyBuilder.putAll(Map.of())).isSameAs(emptyBuilder);
        assertThat(emptyBuilder.build()).isSameAs(UnmodifiableEnumMap.empty(SmallEnum.class));

        UnmodifiableEnumMap.Builder<SmallEnum, Integer> builder = UnmodifiableEnumMap.builder(SmallEnum.class);
        builder.put(SmallEnum.GAMMA, 10)
                .put(SmallEnum.ALPHA, 1)
                .put(SmallEnum.GAMMA, 20)
                .putAll(Map.of(SmallEnum.DELTA, 30));
        assertThat(builder.size()).isEqualTo(3);
        assertThat(builder.isEmpty()).isFalse();
        assertThat(builder.containsKey(SmallEnum.GAMMA)).isTrue();
        assertThat(builder.containsKey(SmallEnum.BETA)).isFalse();

        UnmodifiableEnumMap<SmallEnum, Integer> first = builder.build();
        UnmodifiableEnumMap<SmallEnum, Integer> second = builder.build();
        assertThat(first)
                .containsExactly(
                        Map.entry(SmallEnum.ALPHA, 1), Map.entry(SmallEnum.GAMMA, 20), Map.entry(SmallEnum.DELTA, 30));
        assertThat(second).isEqualTo(first);

        builder.put(SmallEnum.BETA, 2).put(SmallEnum.ALPHA, 99);
        UnmodifiableEnumMap<SmallEnum, Integer> third = builder.build();
        assertThat(first)
                .containsExactly(
                        Map.entry(SmallEnum.ALPHA, 1), Map.entry(SmallEnum.GAMMA, 20), Map.entry(SmallEnum.DELTA, 30));
        assertThat(third)
                .containsExactly(
                        Map.entry(SmallEnum.ALPHA, 99),
                        Map.entry(SmallEnum.BETA, 2),
                        Map.entry(SmallEnum.GAMMA, 20),
                        Map.entry(SmallEnum.DELTA, 30));

        assertThatThrownBy(() -> builder.put(null, 1)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.put(SmallEnum.ALPHA, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.putAll(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.containsKey(null)).isInstanceOf(NullPointerException.class);

        var nullKeyMap = new HashMap<SmallEnum, Integer>();
        nullKeyMap.put(null, 1);
        assertThatThrownBy(() -> builder.putAll(nullKeyMap)).isInstanceOf(NullPointerException.class);

        var nullValMap = new HashMap<SmallEnum, Integer>();
        nullValMap.put(SmallEnum.ALPHA, null);
        assertThatThrownBy(() -> builder.putAll(nullValMap)).isInstanceOf(NullPointerException.class);

        UnmodifiableEnumMap.Builder rawBuilder = UnmodifiableEnumMap.builder(SmallEnum.class);
        assertThatThrownBy(() -> rawBuilder.put(OtherEnum.ONE, 1)).isInstanceOf(ClassCastException.class);
        assertThatThrownBy(() -> rawBuilder.putAll(Map.of(OtherEnum.ONE, 1))).isInstanceOf(ClassCastException.class);
    }

    @Test
    @DisplayName("UnmodifiableEnumMap and UnmodifiableEnumSet handle zero-constant, polymorphic, and non-enum classes")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void handlesZeroConstantPolymorphicAndNonEnumClasses() {
        UnmodifiableEnumMap<EmptyEnum, String> emptyMap = UnmodifiableEnumMap.empty(EmptyEnum.class);
        assertThat(emptyMap).isEmpty();
        assertThat(emptyMap).isEqualTo(Map.of());
        assertThat(UnmodifiableEnumMap.<EmptyEnum, String>builder(EmptyEnum.class)
                        .build())
                .isSameAs(emptyMap);
        assertThat(emptyMap.keySet().iterator().hasNext()).isFalse();
        assertThatThrownBy(() -> emptyMap.keySet().iterator().next()).isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> emptyMap.get(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> emptyMap.containsKey(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> emptyMap.containsValue(null)).isInstanceOf(NullPointerException.class);

        UnmodifiableEnumSet<EmptyEnum> emptySet = UnmodifiableEnumSet.empty(EmptyEnum.class);
        assertThat(emptySet).isEmpty();
        assertThat(emptySet).isEqualTo(Set.of());
        assertThat(UnmodifiableEnumSet.allOf(EmptyEnum.class)).isSameAs(emptySet);
        assertThat(UnmodifiableEnumSet.builder(EmptyEnum.class).build()).isSameAs(emptySet);
        assertThat(emptySet.iterator().hasNext()).isFalse();
        assertThatThrownBy(() -> emptySet.iterator().next()).isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> emptySet.contains(null)).isInstanceOf(NullPointerException.class);

        UnmodifiableEnumMap<PolymorphicEnum, Integer> polyMap =
                UnmodifiableEnumMap.of(PolymorphicEnum.FIRST, PolymorphicEnum.FIRST.code());
        assertThat(polyMap.keyType()).isEqualTo(PolymorphicEnum.class);
        assertThat(polyMap.get(PolymorphicEnum.FIRST)).isEqualTo(1);
        assertThat(polyMap.containsKey(PolymorphicEnum.SECOND)).isFalse();
        UnmodifiableEnumMap<PolymorphicEnum, Integer> polyBuilt = UnmodifiableEnumMap.<PolymorphicEnum, Integer>builder(
                        PolymorphicEnum.class)
                .put(PolymorphicEnum.SECOND, PolymorphicEnum.SECOND.code())
                .putAll(polyMap)
                .build();
        assertThat(polyBuilt)
                .containsExactly(Map.entry(PolymorphicEnum.FIRST, 1), Map.entry(PolymorphicEnum.SECOND, 2));

        UnmodifiableEnumSet<PolymorphicEnum> polySet = UnmodifiableEnumSet.of(PolymorphicEnum.FIRST);
        assertThat(polySet.elementType()).isEqualTo(PolymorphicEnum.class);
        assertThat(polySet).containsExactly(PolymorphicEnum.FIRST);

        Class anonClass = PolymorphicEnum.FIRST.getClass();
        Map emptyRawMap = Map.of();
        Set emptyRawSet = Set.of();
        assertThat(anonClass.isEnum()).isFalse();
        assertThatThrownBy(() -> UnmodifiableEnumMap.empty(anonClass)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UnmodifiableEnumMap.builder(anonClass)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UnmodifiableEnumMap.copyOf(anonClass, emptyRawMap))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UnmodifiableEnumSet.empty(anonClass)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UnmodifiableEnumSet.allOf(anonClass)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UnmodifiableEnumSet.builder(anonClass)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UnmodifiableEnumSet.copyOf(anonClass, emptyRawSet))
                .isInstanceOf(IllegalArgumentException.class);

        Class nonEnum = String.class;
        assertThatThrownBy(() -> UnmodifiableEnumMap.empty(nonEnum)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UnmodifiableEnumMap.builder(nonEnum)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UnmodifiableEnumMap.copyOf(nonEnum, emptyRawMap))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UnmodifiableEnumSet.empty(nonEnum)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UnmodifiableEnumSet.allOf(nonEnum)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UnmodifiableEnumSet.builder(nonEnum)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UnmodifiableEnumSet.copyOf(nonEnum, emptyRawSet))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("UnmodifiableEnumMap enforces full null-hostility on construction and queries, including empty maps")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void mapEnforcesFullNullHostility() {
        assertThatThrownBy(() -> UnmodifiableEnumMap.empty(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> UnmodifiableEnumMap.builder(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> UnmodifiableEnumMap.of(null, 1)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> UnmodifiableEnumMap.of(SmallEnum.ALPHA, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> UnmodifiableEnumMap.copyOf(null, Map.<SmallEnum, Integer>of()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> UnmodifiableEnumMap.copyOf(SmallEnum.class, null))
                .isInstanceOf(NullPointerException.class);

        var nullKeyMap = new HashMap<SmallEnum, Integer>();
        nullKeyMap.put(null, 1);
        assertThatThrownBy(() -> UnmodifiableEnumMap.copyOf(SmallEnum.class, nullKeyMap))
                .isInstanceOf(NullPointerException.class);

        var nullValueMap = new HashMap<SmallEnum, Integer>();
        nullValueMap.put(SmallEnum.ALPHA, null);
        assertThatThrownBy(() -> UnmodifiableEnumMap.copyOf(SmallEnum.class, nullValueMap))
                .isInstanceOf(NullPointerException.class);

        var wrongEnumSource = new HashMap();
        wrongEnumSource.put(OtherEnum.ONE, 1);
        assertThatThrownBy(() -> UnmodifiableEnumMap.copyOf(SmallEnum.class, wrongEnumSource))
                .isInstanceOf(ClassCastException.class);

        var jumboWrongSource = new HashMap();
        jumboWrongSource.put(JumboEnum.E65, 1);
        assertThatThrownBy(() -> UnmodifiableEnumMap.copyOf(SmallEnum.class, jumboWrongSource))
                .isInstanceOf(ClassCastException.class);

        for (UnmodifiableEnumMap<SmallEnum, Integer> map : List.of(
                UnmodifiableEnumMap.<SmallEnum, Integer>empty(SmallEnum.class),
                UnmodifiableEnumMap.of(SmallEnum.ALPHA, 5))) {
            assertThatThrownBy(() -> map.get(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> map.getOrDefault(null, 0)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> map.containsKey(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> map.containsValue(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> map.forEach(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> map.keySet().contains(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> map.keySet().containsAll(Collections.singletonList(null)))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> map.values().contains(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> map.values().containsAll(Collections.singletonList(null)))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> map.entrySet().contains(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> map.entrySet().containsAll(Collections.singletonList(null)))
                    .isInstanceOf(NullPointerException.class);

            assertThat(map.getOrDefault(SmallEnum.BETA, null)).isNull();
            assertThat(map.entrySet().contains(new AbstractMap.SimpleEntry<>(null, 5)))
                    .isFalse();
            assertThat(map.entrySet().contains(new AbstractMap.SimpleEntry<>(SmallEnum.ALPHA, null)))
                    .isFalse();
            assertThat(map.entrySet().contains("not-an-entry")).isFalse();
            assertThat(map.entrySet().equals(Collections.singleton(null))).isFalse();
            assertThat(map.keySet().equals(Collections.singleton(null))).isFalse();
            assertThat(map.get(OtherEnum.ONE)).isNull();
            assertThat(map.containsKey(OtherEnum.ONE)).isFalse();
        }
    }

    @Test
    @DisplayName("UnmodifiableEnumMap rejects every mutator on maps, views, entries, and iterators")
    void mapRejectsAllMutations() {
        for (UnmodifiableEnumMap<SmallEnum, Integer> map : List.of(
                UnmodifiableEnumMap.<SmallEnum, Integer>empty(SmallEnum.class),
                UnmodifiableEnumMap.of(SmallEnum.ALPHA, 5))) {
            assertThatThrownBy(() -> map.put(SmallEnum.BETA, 1)).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> map.remove(SmallEnum.ALPHA)).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> map.putAll(Map.of(SmallEnum.BETA, 1)))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(map::clear).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> map.putIfAbsent(SmallEnum.BETA, 1))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> map.remove(SmallEnum.ALPHA, 5)).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> map.replace(SmallEnum.ALPHA, 6)).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> map.replace(SmallEnum.ALPHA, 5, 6))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> map.replaceAll((_, v) -> v + 1)).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> map.computeIfAbsent(SmallEnum.BETA, _ -> 1))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> map.computeIfPresent(SmallEnum.ALPHA, (_, v) -> v + 1))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> map.compute(SmallEnum.ALPHA, (_, _) -> 1))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> map.merge(SmallEnum.ALPHA, 1, Integer::sum))
                    .isInstanceOf(UnsupportedOperationException.class);

            Set<SmallEnum> keys = map.keySet();
            assertThatThrownBy(() -> keys.add(SmallEnum.BETA)).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> keys.remove(SmallEnum.ALPHA)).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> keys.addAll(List.of(SmallEnum.BETA)))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> keys.retainAll(List.of())).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> keys.removeAll(List.of(SmallEnum.ALPHA)))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> keys.removeIf(_ -> true)).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(keys::clear).isInstanceOf(UnsupportedOperationException.class);

            var values = map.values();
            assertThatThrownBy(() -> values.add(1)).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> values.remove(5)).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> values.addAll(List.of(1))).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> values.retainAll(List.of())).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> values.removeAll(List.of(5))).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> values.removeIf(_ -> true)).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(values::clear).isInstanceOf(UnsupportedOperationException.class);

            Set<Map.Entry<SmallEnum, Integer>> entries = map.entrySet();
            assertThatThrownBy(() -> entries.add(Map.entry(SmallEnum.BETA, 1)))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> entries.remove(Map.entry(SmallEnum.ALPHA, 5)))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> entries.addAll(List.of(Map.entry(SmallEnum.BETA, 1))))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> entries.retainAll(List.of())).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> entries.removeAll(List.of(Map.entry(SmallEnum.ALPHA, 5))))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> entries.removeIf(_ -> true)).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(entries::clear).isInstanceOf(UnsupportedOperationException.class);

            if (!map.isEmpty()) {
                Iterator<SmallEnum> kit = keys.iterator();
                kit.next();
                assertThatThrownBy(kit::remove).isInstanceOf(UnsupportedOperationException.class);
                assertThatThrownBy(kit::next).isInstanceOf(NoSuchElementException.class);

                Iterator<Integer> vit = values.iterator();
                vit.next();
                assertThatThrownBy(vit::remove).isInstanceOf(UnsupportedOperationException.class);
                assertThatThrownBy(vit::next).isInstanceOf(NoSuchElementException.class);

                Iterator<Map.Entry<SmallEnum, Integer>> eit = entries.iterator();
                Map.Entry<SmallEnum, Integer> entry = eit.next();
                assertThatThrownBy(() -> entry.setValue(9)).isInstanceOf(UnsupportedOperationException.class);
                assertThatThrownBy(eit::remove).isInstanceOf(UnsupportedOperationException.class);
                assertThatThrownBy(eit::next).isInstanceOf(NoSuchElementException.class);
            }
        }
    }

    @Test
    @DisplayName("UnmodifiableEnumMap equals, hashCode, and view spliterators satisfy contract across Map types")
    void mapEqualsHashCodeAndSpliterators() {
        var reference = Map.of(SmallEnum.ALPHA, 10, SmallEnum.DELTA, 20);
        UnmodifiableEnumMap<SmallEnum, Integer> map = UnmodifiableEnumMap.copyOf(SmallEnum.class, reference);
        UnmodifiableEnumMap<SmallEnum, Integer> sameBuilt = UnmodifiableEnumMap.<SmallEnum, Integer>builder(
                        SmallEnum.class)
                .put(SmallEnum.DELTA, 20)
                .put(SmallEnum.ALPHA, 10)
                .build();
        UnmodifiableEnumMap<SmallEnum, Integer> differentValue = UnmodifiableEnumMap.<SmallEnum, Integer>builder(
                        SmallEnum.class)
                .put(SmallEnum.ALPHA, 10)
                .put(SmallEnum.DELTA, 99)
                .build();
        var enumMap = new EnumMap<>(reference);

        assertThat(map.equals(null)).isFalse();
        assertThat(map.equals(map)).isTrue();
        assertThat(map.equals(sameBuilt)).isTrue();
        assertThat(map.equals(differentValue)).isFalse();
        assertThat(map.equals(UnmodifiableEnumMap.of(SmallEnum.ALPHA, 10))).isFalse();
        assertThat(map).isEqualTo(reference).isEqualTo(enumMap).isEqualTo(new HashMap<>(reference));
        assertThat(map.hashCode()).isEqualTo(reference.hashCode()).isEqualTo(enumMap.hashCode());

        var withNullValue = new HashMap<SmallEnum, Integer>();
        withNullValue.put(SmallEnum.ALPHA, 10);
        withNullValue.put(SmallEnum.DELTA, null);
        assertThat(map.equals(withNullValue)).isFalse();

        var withNullKey = new HashMap<SmallEnum, Integer>();
        withNullKey.put(SmallEnum.ALPHA, 10);
        withNullKey.put(null, 20);
        assertThat(map.equals(withNullKey)).isFalse();

        assertThat(UnmodifiableEnumMap.<SmallEnum, Integer>empty(SmallEnum.class))
                .isEqualTo(UnmodifiableEnumMap.<OtherEnum, Integer>empty(OtherEnum.class))
                .isEqualTo(Map.of());

        int expectedSetFlags = Spliterator.DISTINCT | Spliterator.IMMUTABLE | Spliterator.NONNULL | Spliterator.ORDERED;
        assertThat(map.keySet().spliterator().hasCharacteristics(expectedSetFlags))
                .isTrue();
        assertThat(map.entrySet().spliterator().hasCharacteristics(expectedSetFlags))
                .isTrue();
        assertThat(map.values()
                        .spliterator()
                        .hasCharacteristics(Spliterator.IMMUTABLE | Spliterator.NONNULL | Spliterator.ORDERED))
                .isTrue();
    }

    @Test
    @DisplayName("UnmodifiableEnumSet empty, allOf, of, and copyOf preserve caching, identity, and isolation")
    void setFactoriesPreserveCachingIdentityAndIsolation() {
        UnmodifiableEnumSet<SmallEnum> empty1 = UnmodifiableEnumSet.empty(SmallEnum.class);
        UnmodifiableEnumSet<SmallEnum> empty2 = UnmodifiableEnumSet.empty(SmallEnum.class);
        assertThat(empty1).isSameAs(empty2).isEmpty();
        assertThat(empty1.elementType()).isEqualTo(SmallEnum.class);
        assertThat(UnmodifiableEnumSet.copyOf(SmallEnum.class, Set.of())).isSameAs(empty1);
        assertThat(UnmodifiableEnumSet.copyOf(SmallEnum.class, List.of())).isSameAs(empty1);
        assertThat(UnmodifiableEnumSet.copyOf(SmallEnum.class, emptyOtherSet())).isSameAs(empty1);

        UnmodifiableEnumSet<SmallEnum> all1 = UnmodifiableEnumSet.allOf(SmallEnum.class);
        UnmodifiableEnumSet<SmallEnum> all2 = UnmodifiableEnumSet.allOf(SmallEnum.class);
        assertThat(all1).isSameAs(all2).containsExactly(SmallEnum.values());

        UnmodifiableEnumSet<SmallEnum> single = UnmodifiableEnumSet.of(SmallEnum.DELTA);
        assertThat(single).containsExactly(SmallEnum.DELTA);
        assertThat(UnmodifiableEnumSet.copyOf(SmallEnum.class, single)).isSameAs(single);

        EnumSet<SmallEnum> mutable = EnumSet.of(SmallEnum.DELTA, SmallEnum.ALPHA);
        UnmodifiableEnumSet<SmallEnum> copy = UnmodifiableEnumSet.copyOf(SmallEnum.class, mutable);
        mutable.add(SmallEnum.BETA);
        mutable.clear();

        assertThat(copy).containsExactly(SmallEnum.ALPHA, SmallEnum.DELTA);
        assertThat(UnmodifiableEnumSet.copyOf(SmallEnum.class, copy)).isSameAs(copy);

        JumboEnum[] allJumbo = JumboEnum.values();
        UnmodifiableEnumSet<JumboEnum> jumboAll = UnmodifiableEnumSet.allOf(JumboEnum.class);
        assertThat(jumboAll).hasSize(allJumbo.length).containsExactly(allJumbo);
        UnmodifiableEnumSet<JumboEnum> jumboCopy = UnmodifiableEnumSet.copyOf(
                JumboEnum.class, List.of(JumboEnum.E69, JumboEnum.E00, JumboEnum.E64, JumboEnum.E63));
        assertThat(jumboCopy).containsExactly(JumboEnum.E00, JumboEnum.E63, JumboEnum.E64, JumboEnum.E69);
    }

    @Test
    @DisplayName("UnmodifiableEnumSet builder supports add, addAll, remove, empty collapsing, and copy-on-write")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void setBuilderSupportsMutationAndCopyOnWrite() {
        UnmodifiableEnumSet.Builder<SmallEnum> builder = UnmodifiableEnumSet.builder(SmallEnum.class);
        assertThat(builder.isEmpty()).isTrue();
        assertThat(builder.size()).isZero();
        assertThat(builder.contains(SmallEnum.ALPHA)).isFalse();
        assertThat(builder.remove(SmallEnum.ALPHA)).isSameAs(builder);
        assertThat(builder.addAll(List.of())).isSameAs(builder);
        assertThat(builder.build()).isSameAs(UnmodifiableEnumSet.empty(SmallEnum.class));

        builder.add(SmallEnum.DELTA)
                .addAll(UnmodifiableEnumSet.of(SmallEnum.ALPHA))
                .addAll(EnumSet.of(SmallEnum.BETA))
                .addAll(List.of(SmallEnum.GAMMA));
        assertThat(builder.size()).isEqualTo(4);
        assertThat(builder.isEmpty()).isFalse();
        assertThat(builder.contains(SmallEnum.BETA)).isTrue();

        UnmodifiableEnumSet<SmallEnum> full = builder.build();
        assertThat(full).containsExactly(SmallEnum.values());

        builder.remove(SmallEnum.BETA).remove(SmallEnum.GAMMA);
        UnmodifiableEnumSet<SmallEnum> reduced = builder.build();
        assertThat(full).containsExactly(SmallEnum.values());
        assertThat(reduced).containsExactly(SmallEnum.ALPHA, SmallEnum.DELTA);

        builder.remove(SmallEnum.ALPHA).remove(SmallEnum.DELTA);
        assertThat(builder.build()).isSameAs(UnmodifiableEnumSet.empty(SmallEnum.class));
        assertThat(reduced).containsExactly(SmallEnum.ALPHA, SmallEnum.DELTA);

        assertThatThrownBy(() -> builder.add(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.addAll(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.addAll(Collections.singletonList(null)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.remove(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.contains(null)).isInstanceOf(NullPointerException.class);

        UnmodifiableEnumSet.Builder rawBuilder = UnmodifiableEnumSet.builder(SmallEnum.class);
        assertThatThrownBy(() -> rawBuilder.add(OtherEnum.ONE)).isInstanceOf(ClassCastException.class);
        assertThatThrownBy(() -> rawBuilder.addAll(EnumSet.of(OtherEnum.ONE))).isInstanceOf(ClassCastException.class);
        assertThatThrownBy(() -> rawBuilder.addAll(List.of(JumboEnum.E65))).isInstanceOf(ClassCastException.class);
        assertThatThrownBy(() -> rawBuilder.remove(OtherEnum.ONE)).isInstanceOf(ClassCastException.class);
    }

    @Test
    @DisplayName(
            "UnmodifiableEnumSet enforces full null-hostility, immutability, toArray, spliterator, and equality parity")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void setEnforcesNullHostilityImmutabilityArraysAndEquality() {
        assertThatThrownBy(() -> UnmodifiableEnumSet.empty(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> UnmodifiableEnumSet.allOf(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> UnmodifiableEnumSet.builder(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> UnmodifiableEnumSet.of(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> UnmodifiableEnumSet.copyOf(null, Set.<SmallEnum>of()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> UnmodifiableEnumSet.copyOf(SmallEnum.class, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> UnmodifiableEnumSet.copyOf(SmallEnum.class, Collections.singletonList(null)))
                .isInstanceOf(NullPointerException.class);

        List wrongEnumList = List.of(OtherEnum.ONE);
        assertThatThrownBy(() -> UnmodifiableEnumSet.copyOf(SmallEnum.class, wrongEnumList))
                .isInstanceOf(ClassCastException.class);
        EnumSet wrongEnumSet = EnumSet.of(OtherEnum.ONE);
        assertThatThrownBy(() -> UnmodifiableEnumSet.copyOf(SmallEnum.class, wrongEnumSet))
                .isInstanceOf(ClassCastException.class);
        EnumSet jumboWrongEnumSet = EnumSet.of(JumboEnum.E68);
        assertThatThrownBy(() -> UnmodifiableEnumSet.copyOf(SmallEnum.class, jumboWrongEnumSet))
                .isInstanceOf(ClassCastException.class);

        for (UnmodifiableEnumSet<SmallEnum> set :
                List.of(UnmodifiableEnumSet.empty(SmallEnum.class), UnmodifiableEnumSet.of(SmallEnum.ALPHA))) {
            assertThatThrownBy(() -> set.contains(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> set.containsAll(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> set.containsAll(Collections.singletonList(null)))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> set.forEach(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> set.toArray((SmallEnum[]) null)).isInstanceOf(NullPointerException.class);

            assertThatThrownBy(() -> set.add(SmallEnum.BETA)).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> set.remove(SmallEnum.ALPHA)).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> set.addAll(List.of(SmallEnum.BETA)))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> set.retainAll(List.of())).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> set.removeAll(List.of(SmallEnum.ALPHA)))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> set.removeIf(_ -> true)).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(set::clear).isInstanceOf(UnsupportedOperationException.class);

            assertThat(set.contains(OtherEnum.ONE)).isFalse();
            assertThat(set.containsAll(EnumSet.of(OtherEnum.ONE))).isFalse();
            assertThat(set.containsAll(EnumSet.noneOf(OtherEnum.class))).isTrue();
            assertThat(set.equals(null)).isFalse();
            var withNull = new HashSet<SmallEnum>();
            withNull.add(SmallEnum.ALPHA);
            withNull.add(null);
            assertThat(set.equals(withNull)).isFalse();
        }

        UnmodifiableEnumSet<SmallEnum> populated =
                UnmodifiableEnumSet.copyOf(SmallEnum.class, List.of(SmallEnum.ALPHA, SmallEnum.GAMMA));
        Set<SmallEnum> jdkSet = Set.of(SmallEnum.ALPHA, SmallEnum.GAMMA);
        EnumSet<SmallEnum> enumSet = EnumSet.of(SmallEnum.ALPHA, SmallEnum.GAMMA);
        assertThat(populated).isEqualTo(jdkSet).isEqualTo(enumSet);
        assertThat(populated.hashCode()).isEqualTo(jdkSet.hashCode()).isEqualTo(enumSet.hashCode());
        assertThat(populated.toString()).isEqualTo("[ALPHA, GAMMA]");
        assertThat(UnmodifiableEnumSet.empty(SmallEnum.class).toString()).isEqualTo("[]");
        assertThat(populated.containsAll(UnmodifiableEnumSet.of(SmallEnum.ALPHA)))
                .isTrue();
        assertThat(populated.containsAll(EnumSet.of(SmallEnum.ALPHA, SmallEnum.BETA)))
                .isFalse();
        assertThat(UnmodifiableEnumSet.empty(SmallEnum.class))
                .isEqualTo(UnmodifiableEnumSet.empty(OtherEnum.class))
                .isEqualTo(Set.of());

        Object[] objects = populated.toArray();
        assertThat(objects).containsExactly(SmallEnum.ALPHA, SmallEnum.GAMMA);
        objects[0] = null;
        assertThat(populated).containsExactly(SmallEnum.ALPHA, SmallEnum.GAMMA);

        assertThat(populated.toArray(new SmallEnum[0])).containsExactly(SmallEnum.ALPHA, SmallEnum.GAMMA);
        var oversized = new SmallEnum[4];
        Arrays.fill(oversized, SmallEnum.DELTA);
        SmallEnum[] filled = populated.toArray(oversized);
        assertThat(filled).isSameAs(oversized);
        assertThat(filled).containsExactly(SmallEnum.ALPHA, SmallEnum.GAMMA, null, SmallEnum.DELTA);

        int expectedFlags = Spliterator.DISTINCT | Spliterator.IMMUTABLE | Spliterator.NONNULL | Spliterator.ORDERED;
        assertThat(populated.spliterator().hasCharacteristics(expectedFlags)).isTrue();

        Iterator<SmallEnum> it = populated.iterator();
        assertThat(it.next()).isEqualTo(SmallEnum.ALPHA);
        assertThatThrownBy(it::remove).isInstanceOf(UnsupportedOperationException.class);
        assertThat(it.next()).isEqualTo(SmallEnum.GAMMA);
        assertThatThrownBy(it::next).isInstanceOf(NoSuchElementException.class);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Map<SmallEnum, Integer> emptyOtherMap() {
        return (Map) UnmodifiableEnumMap.empty(OtherEnum.class);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Set<SmallEnum> emptyOtherSet() {
        return (Set) UnmodifiableEnumSet.empty(OtherEnum.class);
    }
}
