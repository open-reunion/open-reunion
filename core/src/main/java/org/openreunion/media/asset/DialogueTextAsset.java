package org.openreunion.media.asset;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Validated handle for indexed Space Local ({@code .LOC}) and Alien Talk ({@code .AT}) dialogue text files. */
public record DialogueTextAsset(Kind kind, int index) implements TransformedTextAsset {
    private static final List<DialogueTextAsset> ALL = buildAll();

    /** Dialogue script family and extension. */
    public enum Kind {
        SPACE_LOCAL_QUESTIONS("KERDES", ".LOC", new int[] {1, 2, 3, 4, 5, 6, 7, 9, 10}),
        SPACE_LOCAL_REPLIES("VALASZ", ".LOC", new int[] {1, 2, 3, 4, 5, 6, 7, 9, 10}),
        ALIEN_TALK_QUESTIONS("KERDES", ".AT", new int[] {2, 3, 4, 5, 6, 7, 9, 10}),
        ALIEN_TALK_REPLIES("VALASZ", ".AT", new int[] {2, 3, 4, 5, 6, 7, 9, 10});

        private final String prefix;
        private final String extension;
        private final int[] validIndices;

        Kind(String prefix, String extension, int[] validIndices) {
            this.prefix = prefix;
            this.extension = extension;
            this.validIndices = validIndices;
        }

        boolean supportsIndex(int index) {
            for (int candidate : validIndices) {
                if (candidate == index) {
                    return true;
                }
            }
            return false;
        }
    }

    public DialogueTextAsset {
        Objects.requireNonNull(kind, "kind");
        if (!kind.supportsIndex(index)) {
            throw new IllegalArgumentException("Unsupported dialogue text index " + index + " for " + kind);
        }
    }

    /** Returns the validated dialogue text asset for {@code (kind, index)}. */
    public static DialogueTextAsset of(Kind kind, int index) {
        return new DialogueTextAsset(kind, index);
    }

    /** Returns the dialogue text asset for {@code (kind, index)} when admitted, or empty otherwise. */
    public static Optional<DialogueTextAsset> tryOf(Kind kind, int index) {
        Objects.requireNonNull(kind, "kind");
        if (!kind.supportsIndex(index)) {
            return Optional.empty();
        }
        return Optional.of(new DialogueTextAsset(kind, index));
    }

    public static DialogueTextAsset spaceLocalQuestions(int actorIndex) {
        return of(Kind.SPACE_LOCAL_QUESTIONS, actorIndex);
    }

    public static Optional<DialogueTextAsset> trySpaceLocalQuestions(int actorIndex) {
        return tryOf(Kind.SPACE_LOCAL_QUESTIONS, actorIndex);
    }

    public static DialogueTextAsset spaceLocalReplies(int actorIndex) {
        return of(Kind.SPACE_LOCAL_REPLIES, actorIndex);
    }

    public static DialogueTextAsset alienTalkQuestions(int talkId) {
        return of(Kind.ALIEN_TALK_QUESTIONS, talkId);
    }

    public static Optional<DialogueTextAsset> tryAlienTalkQuestions(int talkId) {
        return tryOf(Kind.ALIEN_TALK_QUESTIONS, talkId);
    }

    public static DialogueTextAsset alienTalkReplies(int talkId) {
        return of(Kind.ALIEN_TALK_REPLIES, talkId);
    }

    public static Optional<DialogueTextAsset> tryAlienTalkReplies(int talkId) {
        return tryOf(Kind.ALIEN_TALK_REPLIES, talkId);
    }

    /** Returns all 34 admitted dialogue text assets in deterministic order. */
    public static List<DialogueTextAsset> all() {
        return ALL;
    }

    @Override
    public String canonicalRelativePath() {
        return "TEXT/" + kind.prefix + index + kind.extension;
    }

    private static List<DialogueTextAsset> buildAll() {
        var list = new ArrayList<DialogueTextAsset>(34);
        for (Kind kind : Kind.values()) {
            for (int idx : kind.validIndices) {
                list.add(new DialogueTextAsset(kind, idx));
            }
        }
        return List.copyOf(list);
    }
}
