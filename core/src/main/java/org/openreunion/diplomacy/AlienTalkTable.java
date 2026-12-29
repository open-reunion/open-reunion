package org.openreunion.diplomacy;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Immutable ordered menus and reply transitions for one alien conversation. */
public final class AlienTalkTable {
    /**
     * Implemented by an encounter's question type to supply its input and text number.
     *
     * <p>Implementations must be immutable value types (such as an {@code enum} or {@code record}) returning a constant
     * positive {@link #questionId()} so {@link Transition} preserves value equality and menu lookups remain consistent
     * after table construction.
     */
    public interface Question {
        int questionId();
    }

    /** Identifies a menu in an alien conversation and constructs its option list. */
    public interface MenuRef {
        int menuNumber();

        default Menu menu(Transition... choices) {
            Objects.requireNonNull(choices, "choices");
            return new Menu(menuNumber(), List.of(choices));
        }

        default Menu menu(List<Transition> choices) {
            return new Menu(menuNumber(), choices);
        }
    }

    /** Domain consequence triggered when the player selects an alien-dialogue question. */
    public enum Effect {
        NONE,
        LEND_SCIENTIST,
        DECLINE_SCIENTIST_LOAN,
        BUY_HYPERSPACE_DEVICE,
        ACCEPT_JAANOSIAN_HELP,
        ACCEPT_KALL_STARFIGHTERS,
        CANCEL_KALL_BETRAYAL,
        DELAY_MORGRUL_THIRD_WAVE,
        SELL_ORE2_AT_10,
        SELL_ORE2_AT_12,
        TRADE_HALF_ORE2_FOR_BATTLE_TANK,
        ALLY_ERANS,
        REVEAL_SOL_AND_SHIELD
    }

    /** Work owed when the player acknowledges the displayed reply. */
    public sealed interface Continuation permits OpenMenu, ReturnToCommandRoom {}

    /** Reopens the conversation at the specified menu. */
    public record OpenMenu(int menuNumber) implements Continuation {
        public OpenMenu {
            if (menuNumber <= 0) {
                throw new IllegalArgumentException("Invalid target menu number: " + menuNumber);
            }
        }
    }

    /** Finishes the conversation and returns to the Command Room. */
    public record ReturnToCommandRoom() implements Continuation {}

    /** The reply text line to show and the continuation awaiting acknowledgement. */
    public record Reply(int line, Continuation continuation) {
        public Reply {
            if (line <= 0) {
                throw new IllegalArgumentException("Invalid reply line: " + line);
            }
            Objects.requireNonNull(continuation, "continuation");
        }
    }

    /** One selectable question, its resulting reply, and any triggered domain effect. */
    public record Transition(Question question, Reply reply, Effect effect) {
        public Transition {
            Objects.requireNonNull(question, "question");
            Objects.requireNonNull(reply, "reply");
            Objects.requireNonNull(effect, "effect");
            if (question.questionId() <= 0) {
                throw new IllegalArgumentException("Invalid question ID: " + question.questionId());
            }
        }

        public int questionId() {
            return question.questionId();
        }

        public static Transition opensMenu(Question question, int replyLine, MenuRef nextMenu) {
            return opensMenu(question, replyLine, nextMenu, Effect.NONE);
        }

        public static Transition opensMenu(Question question, int replyLine, MenuRef nextMenu, Effect effect) {
            Objects.requireNonNull(nextMenu, "nextMenu");
            return opensMenu(question, replyLine, nextMenu.menuNumber(), effect);
        }

        public static Transition opensMenu(Question question, int replyLine, int nextMenuNumber) {
            return opensMenu(question, replyLine, nextMenuNumber, Effect.NONE);
        }

        public static Transition opensMenu(Question question, int replyLine, int nextMenuNumber, Effect effect) {
            return new Transition(question, new Reply(replyLine, new OpenMenu(nextMenuNumber)), effect);
        }

        public static Transition returnsToCommand(Question question, int replyLine) {
            return returnsToCommand(question, replyLine, Effect.NONE);
        }

        public static Transition returnsToCommand(Question question, int replyLine, Effect effect) {
            return new Transition(question, new Reply(replyLine, new ReturnToCommandRoom()), effect);
        }
    }

    /** A menu with questions in presentation order. Each question may occur once in this menu. */
    public record Menu(int number, List<Transition> options) {
        public Menu {
            Objects.requireNonNull(options, "options");
            options = List.copyOf(options);
            if (number <= 0 || options.isEmpty()) {
                throw new IllegalArgumentException("Invalid or empty menu: " + number);
            }
            var questions = new HashSet<Integer>();
            for (Transition option : options) {
                int questionId = option.questionId();
                if (!questions.add(questionId)) {
                    throw new IllegalArgumentException("Duplicate question " + questionId + " in menu " + number);
                }
            }
        }
    }

    private final int talkId;
    private final int openingMenuNumber;
    private final Map<Integer, Menu> menus;
    private final Map<Integer, List<Integer>> questionIdsByMenu;
    private final Map<Integer, Map<Integer, Transition>> transitionsByMenu;

    /**
     * Creates a conversation with a designated opening menu and checks the destination of every reply.
     *
     * <p>Throws {@link IllegalArgumentException} when {@code talkId} is non-positive, menu numbers duplicate, or an
     * {@link OpenMenu} destination is missing; throws {@link NullPointerException} when {@code opening},
     * {@code laterMenus}, or any element is {@code null}.
     */
    public AlienTalkTable(int talkId, Menu opening, Menu... laterMenus) {
        if (talkId <= 0) {
            throw new IllegalArgumentException("Invalid AlienTalk id: " + talkId);
        }
        Objects.requireNonNull(opening, "opening");
        Objects.requireNonNull(laterMenus, "laterMenus");
        this.talkId = talkId;
        this.openingMenuNumber = opening.number();

        var byNumber = new HashMap<Integer, Menu>();
        byNumber.put(opening.number(), opening);
        for (Menu menu : laterMenus) {
            Objects.requireNonNull(menu, "laterMenus element");
            if (byNumber.putIfAbsent(menu.number(), menu) != null) {
                throw new IllegalArgumentException("Duplicate menu " + menu.number() + " for AlienTalk " + talkId);
            }
        }
        var idsByMenu = new HashMap<Integer, List<Integer>>();
        var byMenuTransitions = new HashMap<Integer, Map<Integer, Transition>>();
        for (Menu menu : byNumber.values()) {
            var byQuestion = new HashMap<Integer, Transition>();
            for (Transition option : menu.options()) {
                if (option.reply().continuation() instanceof OpenMenu(int target) && !byNumber.containsKey(target)) {
                    throw new IllegalArgumentException("Missing menu " + target + " for AlienTalk " + talkId);
                }
                int questionId = option.questionId();
                if (questionId <= 0) {
                    throw new IllegalArgumentException("Invalid question ID: " + questionId);
                }
                if (byQuestion.putIfAbsent(questionId, option) != null) {
                    throw new IllegalArgumentException(
                            "Duplicate question " + questionId + " in menu " + menu.number());
                }
            }
            byMenuTransitions.put(menu.number(), Map.copyOf(byQuestion));
            idsByMenu.put(
                    menu.number(),
                    menu.options().stream().map(Transition::questionId).toList());
        }
        this.menus = Map.copyOf(byNumber);
        this.questionIdsByMenu = Map.copyOf(idsByMenu);
        this.transitionsByMenu = Map.copyOf(byMenuTransitions);
    }

    public int talkId() {
        return talkId;
    }

    public int openingMenuNumber() {
        return openingMenuNumber;
    }

    public boolean hasMenu(int menuNumber) {
        return menus.containsKey(menuNumber);
    }

    /** Lists the stable question IDs in presentation order. An unknown menu has no questions. */
    public List<Integer> questionIds(int menuNumber) {
        return questionIdsByMenu.getOrDefault(menuNumber, List.of());
    }

    /**
     * Resolves a question in its originating menu. Returns {@link Optional#empty()} when the menu is unknown or the
     * question is absent from that menu.
     */
    public Optional<Transition> transition(int menuNumber, int questionId) {
        Map<Integer, Transition> menuTransitions = transitionsByMenu.get(menuNumber);
        return menuTransitions == null ? Optional.empty() : Optional.ofNullable(menuTransitions.get(questionId));
    }

    /**
     * Returns {@code true} when {@code menuNumber} has at least one option producing {@code reply}. Throws
     * {@link NullPointerException} when {@code reply} is {@code null}.
     */
    public boolean hasReply(int menuNumber, Reply reply) {
        Objects.requireNonNull(reply, "reply");
        return options(menuNumber).stream().anyMatch(option -> option.reply().equals(reply));
    }

    private List<Transition> options(int menuNumber) {
        Menu menu = menus.get(menuNumber);
        return menu == null ? List.of() : menu.options();
    }
}
