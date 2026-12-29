package org.openreunion.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class EntityIdentityTest {
    @Test
    @DisplayName("Entity allocator preserves unsigned 64-bit sequences past 2^53 and stops at unsigned maximum")
    void enforcesUnsignedSequenceAndExhaustionBounds() {
        long aboveDoubleExact = EntityId.parseSequence("9007199254740993");
        var restored = EntityIdAllocator.restore(
                EntityKind.FACILITY, "", aboveDoubleExact, List.of(EntityId.of(EntityKind.FACILITY, aboveDoubleExact)));
        var next = restored.allocate();
        assertThat(next.sequenceDecimal()).isEqualTo("9007199254740994");

        long unsignedMax = EntityId.parseSequence("18446744073709551615");
        var exhausted = EntityIdAllocator.restore(
                EntityKind.PLAYER_FLEET, "", unsignedMax, List.of(EntityId.of(EntityKind.PLAYER_FLEET, unsignedMax)));
        assertThat(exhausted.isExhausted()).isTrue();
        assertThat(exhausted.lastIssuedDecimal()).isEqualTo("18446744073709551615");
        assertThatThrownBy(exhausted::allocate).isInstanceOf(AllocationExhaustedException.class);

        assertThatThrownBy(() -> EntityId.parseSequence("0")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EntityId.parseSequence("01")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EntityId.parseSequence("18446744073709551616"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Ordered registry preserves remaining order, never reuses removed IDs, and rejects wrong scopes")
    void preservesOrderAndRejectsDanglingOrWrongKindIds() {
        OrderedEntityRegistry<String> registry = OrderedEntityRegistry.create(EntityKind.PLAYER_FLEET);
        var first = registry.create(_ -> "Alpha");
        var second = registry.create(_ -> "Beta");
        var third = registry.create(_ -> "Gamma");

        assertThat(registry.remove(second.id())).isEqualTo("Beta");
        assertThat(registry.orderedIds()).containsExactly(first.id(), third.id());
        assertThat(registry.orderedEntries())
                .extracting(OrderedEntityRegistry.Entry::value)
                .containsExactly("Alpha", "Gamma");

        var fourth = registry.create(_ -> "Delta");
        assertThat(fourth.id().sequence()).isEqualTo(4L);
        assertThat(registry.find(second.id())).isEmpty();
        assertThatThrownBy(() -> registry.require(second.id())).isInstanceOf(IllegalArgumentException.class);

        var wrongKind = EntityId.of(EntityKind.LOCAL_FORCE, 1L);
        assertThatThrownBy(() -> registry.require(wrongKind)).isInstanceOf(IllegalArgumentException.class);

        var foreignScope = EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 1L);
        OrderedEntityRegistry<String> jaaRegistry =
                OrderedEntityRegistry.createScoped(EntityKind.FOREIGN_FORCE, "jaanosian");
        assertThatThrownBy(() -> jaaRegistry.require(foreignScope)).isInstanceOf(IllegalArgumentException.class);
    }
}
