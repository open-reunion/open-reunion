package org.openreunion.collections;

import java.util.AbstractCollection;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Immutable, null-hostile {@link Map} implementation keyed by a single enum type and backed by an ordinal-indexed
 * array.
 *
 * <p>Iteration over keys, values, entries, and {@link #forEach(BiConsumer)} follows canonical enum declaration order.
 * Passing an existing {@code UnmodifiableEnumMap} of the same {@link #keyType()} to {@link #copyOf(Class, Map)} returns
 * it directly without copying.
 *
 * <p>Null semantics match {@link Map#copyOf(Map)}: {@code null} sources, keys, and values are rejected on construction,
 * and {@code get(null)}, {@code getOrDefault(null, ...)}, {@code containsKey(null)}, {@code containsValue(null)}, and
 * view {@code contains(null)} throw {@link NullPointerException}, even when the map is empty. Every mutator throws
 * {@link UnsupportedOperationException}.
 *
 * @param <K> the enum key type
 * @param <V> the mapped value type
 */
public final class UnmodifiableEnumMap<K extends Enum<K>, V> extends AbstractMap<K, V> {
    private static final Object[] EMPTY_VALUES = new Object[0];

    private static final ClassValue<Enum<?>[]> UNIVERSE_CACHE = new ClassValue<>() {
        @Override
        protected Enum<?>[] computeValue(Class<?> type) {
            if (!type.isEnum()) {
                throw new IllegalArgumentException("Key type is not an enum: " + type.getName());
            }
            return (Enum<?>[]) type.getEnumConstants();
        }
    };

    private static final ClassValue<UnmodifiableEnumMap<?, ?>> EMPTY_MAPS = new ClassValue<>() {
        @Override
        protected UnmodifiableEnumMap<?, ?> computeValue(Class<?> type) {
            Enum<?>[] universe = UNIVERSE_CACHE.get(type);
            return createEmpty(type, universe);
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private static UnmodifiableEnumMap<?, ?> createEmpty(Class<?> type, Enum<?>[] universe) {
            return new UnmodifiableEnumMap(type, universe, EMPTY_VALUES, 0);
        }
    };

    private final Class<K> keyType;
    private final K[] universe;
    private final Object[] values;
    private final int size;

    private UnmodifiableEnumMap(Class<K> keyType, K[] universe, Object[] values, int size) {
        this.keyType = keyType;
        this.universe = universe;
        this.values = values;
        this.size = size;
    }

    /** Returns the cached empty immutable enum map for {@code keyType}. */
    @SuppressWarnings("unchecked")
    public static <K extends Enum<K>, V> UnmodifiableEnumMap<K, V> empty(Class<K> keyType) {
        Objects.requireNonNull(keyType, "keyType");
        return (UnmodifiableEnumMap<K, V>) EMPTY_MAPS.get(keyType);
    }

    /** Returns a single-entry immutable enum map binding {@code key} to {@code value}. */
    public static <K extends Enum<K>, V> UnmodifiableEnumMap<K, V> of(K key, V value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        Class<K> keyType = key.getDeclaringClass();
        K[] universe = universeFor(keyType);
        var values = new Object[universe.length];
        values[key.ordinal()] = value;
        return new UnmodifiableEnumMap<>(keyType, universe, values, 1);
    }

    /** Returns a new mutable builder that transfers ownership into an immutable map on {@link Builder#build()}. */
    public static <K extends Enum<K>, V> Builder<K, V> builder(Class<K> keyType) {
        Objects.requireNonNull(keyType, "keyType");
        return new Builder<>(keyType, universeFor(keyType));
    }

    /**
     * Returns an immutable enum map containing all entries from {@code source}.
     *
     * <p>If {@code source} is already an {@code UnmodifiableEnumMap} with the same {@code keyType}, it is returned
     * directly without copying. Empty sources return the cached {@link #empty(Class)} instance. Null keys, null values,
     * and keys that are not instances of {@code keyType} are rejected.
     */
    @SuppressWarnings("unchecked")
    public static <K extends Enum<K>, V> UnmodifiableEnumMap<K, V> copyOf(
            Class<K> keyType, Map<? extends K, ? extends V> source) {
        Objects.requireNonNull(keyType, "keyType");
        Objects.requireNonNull(source, "source");
        if (source instanceof UnmodifiableEnumMap<?, ?> existing && existing.keyType == keyType) {
            return (UnmodifiableEnumMap<K, V>) existing;
        }
        if (source.isEmpty()) {
            return empty(keyType);
        }
        K[] universe = universeFor(keyType);
        var values = new Object[universe.length];
        int count = 0;
        for (Map.Entry<? extends K, ? extends V> entry : source.entrySet()) {
            Objects.requireNonNull(entry, "entry");
            K key = keyType.cast(Objects.requireNonNull(entry.getKey(), "key"));
            V value = Objects.requireNonNull(entry.getValue(), "value");
            int ordinal = key.ordinal();
            if (values[ordinal] == null) {
                count++;
            }
            values[ordinal] = value;
        }
        return new UnmodifiableEnumMap<>(keyType, universe, values, count);
    }

    /**
     * Null-hostile builder for {@link UnmodifiableEnumMap} that writes directly into the backing ordinal array.
     *
     * <p>Calling {@link #build()} transfers ownership without an extra copy. Further mutations on the same builder
     * after {@link #build()} detach via copy-on-write, leaving previously built maps unchanged.
     */
    public static final class Builder<K extends Enum<K>, V> {
        private final Class<K> keyType;
        private final K[] universe;
        private Object[] values;
        private int size;
        private boolean built;

        private Builder(Class<K> keyType, K[] universe) {
            this.keyType = keyType;
            this.universe = universe;
        }

        /** Binds {@code key} to {@code value}, rejecting {@code null} or wrong-enum keys. */
        public Builder<K, V> put(K key, V value) {
            K checkedKey = keyType.cast(Objects.requireNonNull(key, "key"));
            Objects.requireNonNull(value, "value");
            ensureMutable();
            int ordinal = checkedKey.ordinal();
            if (values[ordinal] == null) {
                size++;
            }
            values[ordinal] = value;
            return this;
        }

        /** Copies every entry from {@code source}, rejecting {@code null} sources, entries, keys, or values. */
        public Builder<K, V> putAll(Map<? extends K, ? extends V> source) {
            Objects.requireNonNull(source, "source");
            if (source.isEmpty()) {
                return this;
            }
            for (Map.Entry<? extends K, ? extends V> entry : source.entrySet()) {
                Objects.requireNonNull(entry, "entry");
                put(entry.getKey(), entry.getValue());
            }
            return this;
        }

        /** Returns {@code true} if {@code key} currently has a binding in this builder. */
        public boolean containsKey(K key) {
            Objects.requireNonNull(key, "key");
            return values != null && keyType.isInstance(key) && values[key.ordinal()] != null;
        }

        /** Returns the number of distinct bindings currently staged in this builder. */
        public int size() {
            return size;
        }

        /** Returns {@code true} when no bindings are currently staged in this builder. */
        public boolean isEmpty() {
            return size == 0;
        }

        /** Returns an immutable enum map containing all staged bindings without an extra copy. */
        public UnmodifiableEnumMap<K, V> build() {
            if (size == 0) {
                return empty(keyType);
            }
            built = true;
            return new UnmodifiableEnumMap<>(keyType, universe, values, size);
        }

        private void ensureMutable() {
            if (values == null) {
                values = new Object[universe.length];
            } else if (built) {
                values = values.clone();
                built = false;
            }
        }
    }

    /** Returns the enum key class backing this map. */
    public Class<K> keyType() {
        return keyType;
    }

    @Override
    public int size() {
        return size;
    }

    @Override
    public boolean isEmpty() {
        return size == 0;
    }

    @Override
    @SuppressWarnings("unchecked")
    public V get(Object key) {
        Objects.requireNonNull(key, "key");
        if (size == 0 || !keyType.isInstance(key)) {
            return null;
        }
        return (V) values[((Enum<?>) key).ordinal()];
    }

    @Override
    public V getOrDefault(Object key, V defaultValue) {
        V value = get(key);
        return value != null ? value : defaultValue;
    }

    @Override
    public boolean containsKey(Object key) {
        Objects.requireNonNull(key, "key");
        return size > 0 && keyType.isInstance(key) && values[((Enum<?>) key).ordinal()] != null;
    }

    @Override
    public boolean containsValue(Object value) {
        Objects.requireNonNull(value, "value");
        if (size == 0) {
            return false;
        }
        for (Object candidate : values) {
            if (candidate != null && value.equals(candidate)) {
                return true;
            }
        }
        return false;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void forEach(BiConsumer<? super K, ? super V> action) {
        Objects.requireNonNull(action, "action");
        if (size == 0) {
            return;
        }
        for (int i = 0; i < values.length; i++) {
            Object value = values[i];
            if (value != null) {
                action.accept(universe[i], (V) value);
            }
        }
    }

    @Override
    public Set<K> keySet() {
        return new KeySetView();
    }

    @Override
    public Collection<V> values() {
        return new ValuesView();
    }

    @Override
    public Set<Map.Entry<K, V>> entrySet() {
        return new EntrySetView();
    }

    @Override
    public boolean equals(Object o) {
        if (o == this) {
            return true;
        }
        if (!(o instanceof Map<?, ?> other) || other.size() != size) {
            return false;
        }
        if (size == 0) {
            return true;
        }
        if (other instanceof UnmodifiableEnumMap<?, ?> otherEnum && keyType == otherEnum.keyType) {
            return Arrays.equals(values, otherEnum.values);
        }
        for (int i = 0; i < values.length; i++) {
            Object expected = values[i];
            if (expected != null) {
                try {
                    if (!expected.equals(other.get(universe[i]))) {
                        return false;
                    }
                } catch (ClassCastException | NullPointerException _) {
                    return false;
                }
            }
        }
        return true;
    }

    @Override
    public int hashCode() {
        if (size == 0) {
            return 0;
        }
        int hash = 0;
        for (int i = 0; i < values.length; i++) {
            Object value = values[i];
            if (value != null) {
                hash += universe[i].hashCode() ^ value.hashCode();
            }
        }
        return hash;
    }

    @Override
    public V put(K key, V value) {
        throw new UnsupportedOperationException("UnmodifiableEnumMap cannot be modified");
    }

    @Override
    public V remove(Object key) {
        throw new UnsupportedOperationException("UnmodifiableEnumMap cannot be modified");
    }

    @Override
    public void putAll(Map<? extends K, ? extends V> m) {
        throw new UnsupportedOperationException("UnmodifiableEnumMap cannot be modified");
    }

    @Override
    public void clear() {
        throw new UnsupportedOperationException("UnmodifiableEnumMap cannot be modified");
    }

    @Override
    public V putIfAbsent(K key, V value) {
        throw new UnsupportedOperationException("UnmodifiableEnumMap cannot be modified");
    }

    @Override
    public boolean remove(Object key, Object value) {
        throw new UnsupportedOperationException("UnmodifiableEnumMap cannot be modified");
    }

    @Override
    public boolean replace(K key, V oldValue, V newValue) {
        throw new UnsupportedOperationException("UnmodifiableEnumMap cannot be modified");
    }

    @Override
    public V replace(K key, V value) {
        throw new UnsupportedOperationException("UnmodifiableEnumMap cannot be modified");
    }

    @Override
    public void replaceAll(BiFunction<? super K, ? super V, ? extends V> function) {
        throw new UnsupportedOperationException("UnmodifiableEnumMap cannot be modified");
    }

    @Override
    public V computeIfAbsent(K key, Function<? super K, ? extends V> mappingFunction) {
        throw new UnsupportedOperationException("UnmodifiableEnumMap cannot be modified");
    }

    @Override
    public V computeIfPresent(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
        throw new UnsupportedOperationException("UnmodifiableEnumMap cannot be modified");
    }

    @Override
    public V compute(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
        throw new UnsupportedOperationException("UnmodifiableEnumMap cannot be modified");
    }

    @Override
    public V merge(K key, V value, BiFunction<? super V, ? super V, ? extends V> remappingFunction) {
        throw new UnsupportedOperationException("UnmodifiableEnumMap cannot be modified");
    }

    @SuppressWarnings("unchecked")
    private static <K extends Enum<K>> K[] universeFor(Class<K> keyType) {
        return (K[]) UNIVERSE_CACHE.get(keyType);
    }

    private int nextIndex(int from) {
        int i = from;
        while (i < values.length && values[i] == null) {
            i++;
        }
        return i;
    }

    private final class KeySetView extends AbstractSet<K> {
        @Override
        public int size() {
            return size;
        }

        @Override
        public boolean isEmpty() {
            return size == 0;
        }

        @Override
        public boolean contains(Object o) {
            return UnmodifiableEnumMap.this.containsKey(o);
        }

        @Override
        public boolean containsAll(Collection<?> c) {
            Objects.requireNonNull(c, "collection");
            for (Object element : c) {
                if (!contains(element)) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public Spliterator<K> spliterator() {
            return Spliterators.spliterator(
                    this, Spliterator.DISTINCT | Spliterator.IMMUTABLE | Spliterator.NONNULL | Spliterator.ORDERED);
        }

        @Override
        public Iterator<K> iterator() {
            return new Iterator<>() {
                private int index = nextIndex(0);

                @Override
                public boolean hasNext() {
                    return index < values.length;
                }

                @Override
                public K next() {
                    if (index >= values.length) {
                        throw new NoSuchElementException();
                    }
                    K key = universe[index];
                    index = nextIndex(index + 1);
                    return key;
                }

                @Override
                public void remove() {
                    throw new UnsupportedOperationException("UnmodifiableEnumMap keySet cannot be modified");
                }
            };
        }

        @Override
        public boolean add(K k) {
            throw new UnsupportedOperationException("UnmodifiableEnumMap keySet cannot be modified");
        }

        @Override
        public boolean remove(Object o) {
            throw new UnsupportedOperationException("UnmodifiableEnumMap keySet cannot be modified");
        }

        @Override
        public boolean addAll(Collection<? extends K> c) {
            throw new UnsupportedOperationException("UnmodifiableEnumMap keySet cannot be modified");
        }

        @Override
        public boolean retainAll(Collection<?> c) {
            throw new UnsupportedOperationException("UnmodifiableEnumMap keySet cannot be modified");
        }

        @Override
        public boolean removeAll(Collection<?> c) {
            throw new UnsupportedOperationException("UnmodifiableEnumMap keySet cannot be modified");
        }

        @Override
        public boolean removeIf(Predicate<? super K> filter) {
            throw new UnsupportedOperationException("UnmodifiableEnumMap keySet cannot be modified");
        }

        @Override
        public void clear() {
            throw new UnsupportedOperationException("UnmodifiableEnumMap keySet cannot be modified");
        }
    }

    private final class ValuesView extends AbstractCollection<V> {
        @Override
        public int size() {
            return size;
        }

        @Override
        public boolean isEmpty() {
            return size == 0;
        }

        @Override
        public boolean contains(Object o) {
            return UnmodifiableEnumMap.this.containsValue(o);
        }

        @Override
        public boolean containsAll(Collection<?> c) {
            Objects.requireNonNull(c, "collection");
            for (Object element : c) {
                if (!contains(element)) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public Spliterator<V> spliterator() {
            return Spliterators.spliterator(this, Spliterator.IMMUTABLE | Spliterator.NONNULL | Spliterator.ORDERED);
        }

        @Override
        public Iterator<V> iterator() {
            return new Iterator<>() {
                private int index = nextIndex(0);

                @Override
                public boolean hasNext() {
                    return index < values.length;
                }

                @Override
                @SuppressWarnings("unchecked")
                public V next() {
                    if (index >= values.length) {
                        throw new NoSuchElementException();
                    }
                    V value = (V) values[index];
                    index = nextIndex(index + 1);
                    return value;
                }

                @Override
                public void remove() {
                    throw new UnsupportedOperationException("UnmodifiableEnumMap values cannot be modified");
                }
            };
        }

        @Override
        public boolean add(V v) {
            throw new UnsupportedOperationException("UnmodifiableEnumMap values cannot be modified");
        }

        @Override
        public boolean remove(Object o) {
            throw new UnsupportedOperationException("UnmodifiableEnumMap values cannot be modified");
        }

        @Override
        public boolean addAll(Collection<? extends V> c) {
            throw new UnsupportedOperationException("UnmodifiableEnumMap values cannot be modified");
        }

        @Override
        public boolean retainAll(Collection<?> c) {
            throw new UnsupportedOperationException("UnmodifiableEnumMap values cannot be modified");
        }

        @Override
        public boolean removeAll(Collection<?> c) {
            throw new UnsupportedOperationException("UnmodifiableEnumMap values cannot be modified");
        }

        @Override
        public boolean removeIf(Predicate<? super V> filter) {
            throw new UnsupportedOperationException("UnmodifiableEnumMap values cannot be modified");
        }

        @Override
        public void clear() {
            throw new UnsupportedOperationException("UnmodifiableEnumMap values cannot be modified");
        }
    }

    private final class EntrySetView extends AbstractSet<Map.Entry<K, V>> {
        @Override
        public int size() {
            return size;
        }

        @Override
        public boolean isEmpty() {
            return size == 0;
        }

        @Override
        public boolean contains(Object o) {
            Objects.requireNonNull(o, "entry");
            if (!(o instanceof Map.Entry<?, ?> entry)) {
                return false;
            }
            Object key = entry.getKey();
            Object value = entry.getValue();
            if (key == null || value == null) {
                return false;
            }
            return value.equals(UnmodifiableEnumMap.this.get(key));
        }

        @Override
        public boolean containsAll(Collection<?> c) {
            Objects.requireNonNull(c, "collection");
            for (Object element : c) {
                if (!contains(element)) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public Spliterator<Map.Entry<K, V>> spliterator() {
            return Spliterators.spliterator(
                    this, Spliterator.DISTINCT | Spliterator.IMMUTABLE | Spliterator.NONNULL | Spliterator.ORDERED);
        }

        @Override
        public Iterator<Map.Entry<K, V>> iterator() {
            return new Iterator<>() {
                private int index = nextIndex(0);

                @Override
                public boolean hasNext() {
                    return index < values.length;
                }

                @Override
                @SuppressWarnings("unchecked")
                public Map.Entry<K, V> next() {
                    if (index >= values.length) {
                        throw new NoSuchElementException();
                    }
                    Map.Entry<K, V> entry = Map.entry(universe[index], (V) values[index]);
                    index = nextIndex(index + 1);
                    return entry;
                }

                @Override
                public void remove() {
                    throw new UnsupportedOperationException("UnmodifiableEnumMap entrySet cannot be modified");
                }
            };
        }

        @Override
        public boolean add(Map.Entry<K, V> entry) {
            throw new UnsupportedOperationException("UnmodifiableEnumMap entrySet cannot be modified");
        }

        @Override
        public boolean remove(Object o) {
            throw new UnsupportedOperationException("UnmodifiableEnumMap entrySet cannot be modified");
        }

        @Override
        public boolean addAll(Collection<? extends Map.Entry<K, V>> c) {
            throw new UnsupportedOperationException("UnmodifiableEnumMap entrySet cannot be modified");
        }

        @Override
        public boolean retainAll(Collection<?> c) {
            throw new UnsupportedOperationException("UnmodifiableEnumMap entrySet cannot be modified");
        }

        @Override
        public boolean removeAll(Collection<?> c) {
            throw new UnsupportedOperationException("UnmodifiableEnumMap entrySet cannot be modified");
        }

        @Override
        public boolean removeIf(Predicate<? super Map.Entry<K, V>> filter) {
            throw new UnsupportedOperationException("UnmodifiableEnumMap entrySet cannot be modified");
        }

        @Override
        public void clear() {
            throw new UnsupportedOperationException("UnmodifiableEnumMap entrySet cannot be modified");
        }
    }
}
