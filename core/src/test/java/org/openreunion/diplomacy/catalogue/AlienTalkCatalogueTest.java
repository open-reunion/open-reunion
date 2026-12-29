package org.openreunion.diplomacy.catalogue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.diplomacy.eran.EranRescueTalk;
import org.openreunion.diplomacy.jaanosian.DistressHelpTalk;
import org.openreunion.diplomacy.jaanosian.HyperspaceDeviceTalk;
import org.openreunion.diplomacy.jaanosian.ScientistLoanTalk;
import org.openreunion.diplomacy.kall.StarfighterGiftTalk;
import org.openreunion.diplomacy.morgrul.PrisonerTalk;
import org.openreunion.diplomacy.phelonian.PhelonianTradeTalk;
import org.openreunion.diplomacy.syonian.SyonianTalk;

/** Tests for {@link AlienTalkCatalogue}. */
class AlienTalkCatalogueTest {
    @Test
    @DisplayName("Catalogue indexes Talks 2 through 7, 9, and 10 by talk ID and rejects unsupported IDs")
    void indexesSupportedTalksAndRejectsUnknownIds() {
        assertThat(AlienTalkCatalogue.isSupportedTalk(2)).isTrue();
        assertThat(AlienTalkCatalogue.isSupportedTalk(3)).isTrue();
        assertThat(AlienTalkCatalogue.isSupportedTalk(4)).isTrue();
        assertThat(AlienTalkCatalogue.isSupportedTalk(5)).isTrue();
        assertThat(AlienTalkCatalogue.isSupportedTalk(6)).isTrue();
        assertThat(AlienTalkCatalogue.isSupportedTalk(7)).isTrue();
        assertThat(AlienTalkCatalogue.isSupportedTalk(9)).isTrue();
        assertThat(AlienTalkCatalogue.isSupportedTalk(10)).isTrue();
        assertThat(AlienTalkCatalogue.isSupportedTalk(0)).isFalse();
        assertThat(AlienTalkCatalogue.isSupportedTalk(-1)).isFalse();
        assertThat(AlienTalkCatalogue.isSupportedTalk(1)).isFalse();
        assertThat(AlienTalkCatalogue.isSupportedTalk(8)).isFalse();

        assertThat(AlienTalkCatalogue.require(2)).isSameAs(ScientistLoanTalk.TABLE);
        assertThat(AlienTalkCatalogue.require(3)).isSameAs(HyperspaceDeviceTalk.TABLE);
        assertThat(AlienTalkCatalogue.require(4)).isSameAs(DistressHelpTalk.TABLE);
        assertThat(AlienTalkCatalogue.require(5)).isSameAs(StarfighterGiftTalk.TABLE);
        assertThat(AlienTalkCatalogue.require(6)).isSameAs(PrisonerTalk.TABLE);
        assertThat(AlienTalkCatalogue.require(7)).isSameAs(PhelonianTradeTalk.TABLE);
        assertThat(AlienTalkCatalogue.require(9)).isSameAs(EranRescueTalk.TABLE);
        assertThat(AlienTalkCatalogue.require(10)).isSameAs(SyonianTalk.TABLE);

        assertThatIllegalArgumentException().isThrownBy(() -> AlienTalkCatalogue.require(0));
        assertThatIllegalArgumentException().isThrownBy(() -> AlienTalkCatalogue.require(-1));
        assertThatIllegalArgumentException().isThrownBy(() -> AlienTalkCatalogue.require(1));
        assertThatIllegalArgumentException().isThrownBy(() -> AlienTalkCatalogue.require(8));
    }

    @Test
    @DisplayName("Catalogue validates menus, reopen replies, and exit replies without failing on non-positive inputs")
    void validatesMenusAndRepliesSafely() {
        assertThat(AlienTalkCatalogue.hasMenu(2, 1)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenu(2, 5)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenu(5, 4)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenu(6, 1)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenu(6, 2)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenu(6, 3)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenu(7, 1)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenu(7, 5)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenu(9, 1)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenu(9, 3)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenu(9, 4)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenu(10, 1)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenu(10, 6)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenu(10, 7)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenu(2, 0)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenu(2, 6)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenu(6, 4)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenu(7, 6)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenu(0, 1)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenu(-1, 1)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenu(99, 1)).isFalse();

        assertThat(AlienTalkCatalogue.hasMenuReply(2, 1, 2, 2)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenuReply(5, 3, 3, 4)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenuReply(6, 1, 3, 2)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenuReply(6, 2, 4, 3)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenuReply(9, 1, 2, 2)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenuReply(9, 2, 3, 3)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenuReply(9, 1, 3, 2)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenuReply(10, 1, 2, 2)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenuReply(10, 5, 6, 6)).isTrue();
        assertThat(AlienTalkCatalogue.hasMenuReply(10, 6, 7, 6)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenuReply(10, 1, 3, 2)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenuReply(2, 1, 3, 2)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenuReply(2, 1, 2, 3)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenuReply(6, 1, 3, 3)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenuReply(6, 1, 2, 2)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenuReply(2, 1, 0, 2)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenuReply(2, 1, 2, 0)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenuReply(2, 1, -1, -1)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenuReply(0, 1, 2, 2)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenuReply(-1, 1, 2, 2)).isFalse();
        assertThat(AlienTalkCatalogue.hasMenuReply(99, 1, 2, 2)).isFalse();

        assertThat(AlienTalkCatalogue.hasExitReply(3, 3, 5)).isTrue();
        assertThat(AlienTalkCatalogue.hasExitReply(5, 4, 5)).isTrue();
        assertThat(AlienTalkCatalogue.hasExitReply(6, 1, 2)).isTrue();
        assertThat(AlienTalkCatalogue.hasExitReply(6, 1, 5)).isTrue();
        assertThat(AlienTalkCatalogue.hasExitReply(6, 3, 2)).isTrue();
        assertThat(AlienTalkCatalogue.hasExitReply(6, 3, 5)).isTrue();
        assertThat(AlienTalkCatalogue.hasExitReply(9, 3, 4)).isTrue();
        assertThat(AlienTalkCatalogue.hasExitReply(9, 3, 5)).isTrue();
        assertThat(AlienTalkCatalogue.hasExitReply(9, 1, 2)).isFalse();
        assertThat(AlienTalkCatalogue.hasExitReply(10, 6, 7)).isTrue();
        assertThat(AlienTalkCatalogue.hasExitReply(10, 5, 6)).isFalse();
        assertThat(AlienTalkCatalogue.hasExitReply(10, 6, 6)).isFalse();
        assertThat(AlienTalkCatalogue.hasExitReply(3, 3, 4)).isFalse();
        assertThat(AlienTalkCatalogue.hasExitReply(5, 1, 2)).isFalse();
        assertThat(AlienTalkCatalogue.hasExitReply(6, 2, 4)).isFalse();
        assertThat(AlienTalkCatalogue.hasExitReply(6, 1, 3)).isFalse();
        assertThat(AlienTalkCatalogue.hasExitReply(3, 3, 0)).isFalse();
        assertThat(AlienTalkCatalogue.hasExitReply(3, 3, -1)).isFalse();
        assertThat(AlienTalkCatalogue.hasExitReply(0, 3, 5)).isFalse();
        assertThat(AlienTalkCatalogue.hasExitReply(-1, 3, 5)).isFalse();
        assertThat(AlienTalkCatalogue.hasExitReply(99, 3, 5)).isFalse();

        assertThat(AlienTalkCatalogue.hasLockedTransition(3, 3, 3, 5, 0)).isTrue();
        assertThat(AlienTalkCatalogue.hasLockedTransition(3, 3, 4, 5, 0)).isTrue();
        assertThat(AlienTalkCatalogue.hasLockedTransition(3, 3, 5, 4, 4)).isTrue();
        assertThat(AlienTalkCatalogue.hasLockedTransition(3, 3, 3, 4, 0)).isFalse();
        assertThat(AlienTalkCatalogue.hasLockedTransition(3, 3, 5, 5, 0)).isFalse();
        assertThat(AlienTalkCatalogue.hasLockedTransition(3, 3, 0, 5, 0)).isFalse();
        assertThat(AlienTalkCatalogue.hasLockedTransition(10, 6, 6, 7, 0)).isTrue();
        assertThat(AlienTalkCatalogue.hasLockedTransition(10, 6, 1, 7, 0)).isFalse();
        assertThat(AlienTalkCatalogue.hasLockedTransition(99, 1, 1, 2, 2)).isFalse();
    }
}
