package org.openreunion.collections;

import java.util.AbstractSet;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.Objects;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Immutable, null-hostile {@link Set} implementation backed by a private {@link EnumSet}.
 *
 * <p>Iteration follows canonical enum declaration order. Both regular ({@code <= 64} constants) and jumbo ({@code > 64}
 * constants) enums are supported via {@link EnumSet}. Passing an existing {@code UnmodifiableEnumSet} of the same
 * {@link #elementType()} to {@link #copyOf(Class, Collection)} returns it directly without copying.
 *
 * <p>Null semantics match {@link Set#copyOf(Collection)}: {@code null} sources and elements are rejected on
 * construction, and {@code contains(null)} and {@code containsAll} with a {@code null} element throw
 * {@link NullPointerException}, even when the set is empty. Every mutator throws {@link UnsupportedOperationException}.
 *
 * @param <E> the enum element type
 */
public final class UnmodifiableEnumSet<E extends Enum<E>> extends AbstractSet<E> {
    private static final ClassValue<UnmodifiableEnumSet<?>> EMPTY_SETS = new ClassValue<>() {
        @Override
        protected UnmodifiableEnumSet<?> computeValue(Class<?> type) {
            requireEnumType(type);
            return createEmpty(type);
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private static UnmodifiableEnumSet<?> createEmpty(Class<?> type) {
            return new UnmodifiableEnumSet(type, EnumSet.noneOf((Class) type));
        }
    };

    private static final ClassValue<UnmodifiableEnumSet<?>> ALL_SETS = new ClassValue<>() {
        @Override
        protected UnmodifiableEnumSet<?> computeValue(Class<?> type) {
            requireEnumType(type);
            if (type.getEnumConstants().length == 0) {
                return EMPTY_SETS.get(type);
            }
            return createAll(type);
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private static UnmodifiableEnumSet<?> createAll(Class<?> type) {
            return new UnmodifiableEnumSet(type, EnumSet.allOf((Class) type));
        }
    };

    private final Class<E> elementType;
    private final EnumSet<E> backing;

    private UnmodifiableEnumSet(Class<E> elementType, EnumSet<E> backing) {
        this.elementType = elementType;
        this.backing = backing;
    }

    /** Returns the cached empty immutable enum set for {@code elementType}. */
    @SuppressWarnings("unchecked")
    public static <E extends Enum<E>> UnmodifiableEnumSet<E> empty(Class<E> elementType) {
        Objects.requireNonNull(elementType, "elementType");
        return (UnmodifiableEnumSet<E>) EMPTY_SETS.get(elementType);
    }

    /** Returns the cached immutable enum set containing every constant of {@code elementType}. */
    @SuppressWarnings("unchecked")
    public static <E extends Enum<E>> UnmodifiableEnumSet<E> allOf(Class<E> elementType) {
        Objects.requireNonNull(elementType, "elementType");
        return (UnmodifiableEnumSet<E>) ALL_SETS.get(elementType);
    }

    /** Returns a single-element immutable enum set containing {@code element}. */
    public static <E extends Enum<E>> UnmodifiableEnumSet<E> of(E element) {
        Objects.requireNonNull(element, "element");
        Class<E> elementType = element.getDeclaringClass();
        return new UnmodifiableEnumSet<>(elementType, EnumSet.of(element));
    }

    /** Returns a new mutable builder that transfers ownership into an immutable set on {@link Builder#build()}. */
    public static <E extends Enum<E>> Builder<E> builder(Class<E> elementType) {
        Objects.requireNonNull(elementType, "elementType");
        requireEnumType(elementType);
        return new Builder<>(elementType);
    }

    /**
     * Returns an immutable enum set containing all elements from {@code source}.
     *
     * <p>If {@code source} is already an {@code UnmodifiableEnumSet} with the same {@code elementType}, it is returned
     * directly without copying. Empty sources return the cached {@link #empty(Class)} instance. Null elements and
     * elements that are not instances of {@code elementType} are rejected.
     */
    @SuppressWarnings("unchecked")
    public static <E extends Enum<E>> UnmodifiableEnumSet<E> copyOf(
            Class<E> elementType, Collection<? extends E> source) {
        Objects.requireNonNull(elementType, "elementType");
        Objects.requireNonNull(source, "source");
        requireEnumType(elementType);
        if (source instanceof UnmodifiableEnumSet<?> existing && existing.elementType == elementType) {
            return (UnmodifiableEnumSet<E>) existing;
        }
        if (source.isEmpty()) {
            return empty(elementType);
        }
        EnumSet<E> copy = EnumSet.noneOf(elementType);
        if (source instanceof EnumSet<?>) {
            copy.addAll(source);
        } else {
            for (E element : source) {
                copy.add(elementType.cast(Objects.requireNonNull(element, "element")));
            }
        }
        return new UnmodifiableEnumSet<>(elementType, copy);
    }

    /**
     * Null-hostile builder for {@link UnmodifiableEnumSet} that writes directly into a backing {@link EnumSet}.
     *
     * <p>Calling {@link #build()} transfers ownership without an extra copy. Further mutations on the same builder
     * after {@link #build()} detach via copy-on-write, leaving previously built sets unchanged.
     */
    public static final class Builder<E extends Enum<E>> {
        private final Class<E> elementType;
        private EnumSet<E> backing;
        private boolean built;

        private Builder(Class<E> elementType) {
            this.elementType = elementType;
        }

        /** Adds {@code element}, rejecting {@code null} or wrong-enum values. */
        public Builder<E> add(E element) {
            E checked = elementType.cast(Objects.requireNonNull(element, "element"));
            ensureMutable();
            backing.add(checked);
            return this;
        }

        /** Adds every element from {@code elements}, rejecting {@code null} collections or elements. */
        @SuppressWarnings("unchecked")
        public Builder<E> addAll(Collection<? extends E> elements) {
            Objects.requireNonNull(elements, "elements");
            if (elements.isEmpty()) {
                return this;
            }
            if (elements instanceof UnmodifiableEnumSet<?> other && other.elementType == elementType) {
                ensureMutable();
                backing.addAll((EnumSet<E>) other.backing);
                return this;
            }
            if (elements instanceof EnumSet<?>) {
                ensureMutable();
                backing.addAll(elements);
                return this;
            }
            for (E element : elements) {
                E checked = elementType.cast(Objects.requireNonNull(element, "element"));
                ensureMutable();
                backing.add(checked);
            }
            return this;
        }

        /** Removes {@code element} if present, rejecting {@code null} or wrong-enum values. */
        public Builder<E> remove(E element) {
            E checked = elementType.cast(Objects.requireNonNull(element, "element"));
            if (backing != null && backing.contains(checked)) {
                ensureMutable();
                backing.remove(checked);
            }
            return this;
        }

        /** Returns {@code true} if {@code element} is currently staged in this builder. */
        public boolean contains(E element) {
            Objects.requireNonNull(element, "element");
            return backing != null && backing.contains(element);
        }

        /** Returns the number of elements currently staged in this builder. */
        public int size() {
            return backing == null ? 0 : backing.size();
        }

        /** Returns {@code true} when no elements are currently staged in this builder. */
        public boolean isEmpty() {
            return backing == null || backing.isEmpty();
        }

        /** Returns an immutable enum set containing all staged elements without an extra copy. */
        public UnmodifiableEnumSet<E> build() {
            if (backing == null || backing.isEmpty()) {
                return empty(elementType);
            }
            built = true;
            return new UnmodifiableEnumSet<>(elementType, backing);
        }

        private void ensureMutable() {
            if (backing == null) {
                backing = EnumSet.noneOf(elementType);
            } else if (built) {
                backing = backing.clone();
                built = false;
            }
        }
    }

    private static void requireEnumType(Class<?> type) {
        if (!type.isEnum()) {
            throw new IllegalArgumentException("Element type is not an enum: " + type.getName());
        }
    }

    /** Returns the enum element class backing this set. */
    public Class<E> elementType() {
        return elementType;
    }

    @Override
    public int size() {
        return backing.size();
    }

    @Override
    public boolean isEmpty() {
        return backing.isEmpty();
    }

    @Override
    public boolean contains(Object o) {
        Objects.requireNonNull(o, "element");
        return backing.contains(o);
    }

    @Override
    public boolean containsAll(Collection<?> c) {
        Objects.requireNonNull(c, "collection");
        if (c instanceof UnmodifiableEnumSet<?> other && other.elementType == elementType) {
            return backing.containsAll(other.backing);
        }
        if (c instanceof EnumSet<?>) {
            return backing.containsAll(c);
        }
        for (Object element : c) {
            if (!contains(element)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public Spliterator<E> spliterator() {
        return Spliterators.spliterator(
                this, Spliterator.DISTINCT | Spliterator.IMMUTABLE | Spliterator.NONNULL | Spliterator.ORDERED);
    }

    @Override
    public Iterator<E> iterator() {
        Iterator<E> delegate = backing.iterator();
        return new Iterator<>() {
            @Override
            public boolean hasNext() {
                return delegate.hasNext();
            }

            @Override
            public E next() {
                return delegate.next();
            }

            @Override
            public void remove() {
                throw new UnsupportedOperationException("UnmodifiableEnumSet cannot be modified");
            }
        };
    }

    @Override
    public void forEach(Consumer<? super E> action) {
        Objects.requireNonNull(action, "action");
        backing.forEach(action);
    }

    @Override
    public Object[] toArray() {
        return backing.toArray();
    }

    @Override
    public <T> T[] toArray(T[] a) {
        return backing.toArray(a);
    }

    @Override
    public boolean equals(Object o) {
        if (o == this) {
            return true;
        }
        if (o instanceof UnmodifiableEnumSet<?> other) {
            return backing.equals(other.backing);
        }
        return backing.equals(o);
    }

    @Override
    public int hashCode() {
        return backing.hashCode();
    }

    @Override
    public boolean add(E e) {
        throw new UnsupportedOperationException("UnmodifiableEnumSet cannot be modified");
    }

    @Override
    public boolean remove(Object o) {
        throw new UnsupportedOperationException("UnmodifiableEnumSet cannot be modified");
    }

    @Override
    public boolean addAll(Collection<? extends E> c) {
        throw new UnsupportedOperationException("UnmodifiableEnumSet cannot be modified");
    }

    @Override
    public boolean retainAll(Collection<?> c) {
        throw new UnsupportedOperationException("UnmodifiableEnumSet cannot be modified");
    }

    @Override
    public boolean removeAll(Collection<?> c) {
        throw new UnsupportedOperationException("UnmodifiableEnumSet cannot be modified");
    }

    @Override
    public boolean removeIf(Predicate<? super E> filter) {
        throw new UnsupportedOperationException("UnmodifiableEnumSet cannot be modified");
    }

    @Override
    public void clear() {
        throw new UnsupportedOperationException("UnmodifiableEnumSet cannot be modified");
    }
}
