package org.openreunion.spacelocal;

import org.openreunion.model.LocalActor;

/** Result of answering one question inside an open Space Local dialogue. */
public record SpaceLocalChoiceResult(
        LocalActor actor,
        int selectedQuestion,
        int replyLine,
        int nextMenuIndex,
        boolean replied,
        long offerPrice,
        int replyVariant) {}
