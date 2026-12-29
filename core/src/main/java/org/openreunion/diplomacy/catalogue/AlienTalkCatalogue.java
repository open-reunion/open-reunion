package org.openreunion.diplomacy.catalogue;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.openreunion.diplomacy.AlienTalkTable;
import org.openreunion.diplomacy.AlienTalkTable.OpenMenu;
import org.openreunion.diplomacy.AlienTalkTable.Reply;
import org.openreunion.diplomacy.AlienTalkTable.ReturnToCommandRoom;
import org.openreunion.diplomacy.eran.EranRescueTalk;
import org.openreunion.diplomacy.jaanosian.DistressHelpTalk;
import org.openreunion.diplomacy.jaanosian.HyperspaceDeviceTalk;
import org.openreunion.diplomacy.jaanosian.ScientistLoanTalk;
import org.openreunion.diplomacy.kall.StarfighterGiftTalk;
import org.openreunion.diplomacy.morgrul.PrisonerTalk;
import org.openreunion.diplomacy.phelonian.PhelonianTradeTalk;
import org.openreunion.diplomacy.syonian.SyonianTalk;

/** Indexes the supported conversations by their stable talk IDs. */
public final class AlienTalkCatalogue {
    private static final Map<Integer, AlienTalkTable> TALKS = Stream.of(
                    ScientistLoanTalk.TABLE,
                    HyperspaceDeviceTalk.TABLE,
                    DistressHelpTalk.TABLE,
                    StarfighterGiftTalk.TABLE,
                    PrisonerTalk.TABLE,
                    PhelonianTradeTalk.TABLE,
                    EranRescueTalk.TABLE,
                    SyonianTalk.TABLE)
            .collect(Collectors.toUnmodifiableMap(AlienTalkTable::talkId, Function.identity()));

    private AlienTalkCatalogue() {}

    /** Returns {@code true} when {@code talkId} identifies a supported conversation. */
    public static boolean isSupportedTalk(int talkId) {
        return TALKS.containsKey(talkId);
    }

    /** Returns {@code true} when {@code talkId} is supported and contains {@code menuNumber}. */
    public static boolean hasMenu(int talkId, int menuNumber) {
        AlienTalkTable talk = TALKS.get(talkId);
        return talk != null && talk.hasMenu(menuNumber);
    }

    /**
     * Returns {@code true} when {@code menuNumber} in {@code talkId} has an option replying with {@code replyLine} and
     * reopening {@code nextMenuNumber}.
     */
    public static boolean hasMenuReply(int talkId, int menuNumber, int replyLine, int nextMenuNumber) {
        if (replyLine <= 0 || nextMenuNumber <= 0) {
            return false;
        }
        AlienTalkTable talk = TALKS.get(talkId);
        return talk != null && talk.hasReply(menuNumber, new Reply(replyLine, new OpenMenu(nextMenuNumber)));
    }

    /**
     * Returns {@code true} when {@code menuNumber} in {@code talkId} has an option replying with {@code replyLine} and
     * exiting the conversation.
     */
    public static boolean hasExitReply(int talkId, int menuNumber, int replyLine) {
        if (replyLine <= 0) {
            return false;
        }
        AlienTalkTable talk = TALKS.get(talkId);
        return talk != null && talk.hasReply(menuNumber, new Reply(replyLine, new ReturnToCommandRoom()));
    }

    /**
     * Returns {@code true} when {@code menuNumber} and {@code questionId} in {@code talkId} resolve via
     * {@link AlienTalkTable#transition(int, int)} to a reply with {@code replyLine} and {@code nextMenuNumber}
     * ({@code 0} encoding exit to the Command Room).
     */
    public static boolean hasLockedTransition(
            int talkId, int menuNumber, int questionId, int replyLine, int nextMenuNumber) {
        if (questionId <= 0 || replyLine <= 0 || nextMenuNumber < 0) {
            return false;
        }
        AlienTalkTable talk = TALKS.get(talkId);
        if (talk == null) {
            return false;
        }
        return talk.transition(menuNumber, questionId)
                .map(transition -> {
                    Reply reply = transition.reply();
                    if (reply.line() != replyLine) {
                        return false;
                    }
                    int expectedNextMenu = switch (reply.continuation()) {
                        case OpenMenu(int number) -> number;
                        case ReturnToCommandRoom _ -> 0;
                    };
                    return expectedNextMenu == nextMenuNumber;
                })
                .orElse(false);
    }

    /**
     * Returns the supported conversation for {@code talkId}. Throws {@link IllegalArgumentException} when
     * {@code talkId} is unsupported.
     */
    public static AlienTalkTable require(int talkId) {
        AlienTalkTable talk = TALKS.get(talkId);
        if (talk == null) {
            throw new IllegalArgumentException("Unsupported AlienTalk id: " + talkId);
        }
        return talk;
    }
}
