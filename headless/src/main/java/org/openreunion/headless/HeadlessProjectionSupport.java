package org.openreunion.headless;

import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.model.SatelliteState;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.NavigationScreen;

/** Shared DTO primitives and frozen wire-token helpers used by headless projection serialisers. */
final class HeadlessProjectionSupport {
    private HeadlessProjectionSupport() {}

    static String wireReasonName(RejectionReason reason) {
        return reason == RejectionReason.ASSAULT_NOT_AUTHORISED ? "ASSAULT_NOT_AUTHORIZED" : reason.name();
    }

    static String wireScreenName(NavigationScreen screen) {
        return screen == NavigationScreen.COLONISATION ? "COLONIZATION" : screen.name();
    }

    static String echo(LocalisedText text) {
        return TextCatalogue.keyEcho().format(text);
    }

    static SatelliteStateDto toSatelliteDto(SatelliteState satellite) {
        return switch (satellite) {
            case SatelliteState.None _ -> new SatelliteStateDto("none", null);
            case SatelliteState.Regular _ -> new SatelliteStateDto("regular", null);
            case SatelliteState.Spy _ -> new SatelliteStateDto("spy", null);
            case SatelliteState.TheftCooldown(int remainingPoints) ->
                new SatelliteStateDto("theft-cooldown", remainingPoints);
        };
    }

    record GameDateDto(int year, int month, int day, int hour) {}

    record SatelliteStateDto(String kind, Integer remainingPoints) {}
}
