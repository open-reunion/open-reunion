package org.openreunion.desktop;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.DiplomacyView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.ui.hit.PackedHitRect;
import org.openreunion.ui.screen.toolbar.ScreenHotspot;

/** Pure projection helper resolving zoomed Star Map orbital fleet tabs without renderer dependencies. */
final class StarMapOrbitalTabs {
    private StarMapOrbitalTabs() {}

    record ZoomedFleetTab(
            int slotIndex,
            int kind,
            String caption,
            PlayerFleetView playerFleet,
            DiplomacyView.VisibleForeignFleetView foreignFleet) {}

    static List<ZoomedFleetTab> zoomedOrbitalTabs(
            DefinitionCatalogue catalogue, CampaignView.Active active, String zoomBodyId) {
        return zoomedOrbitalTabs(catalogue, active, zoomBodyId, TextCatalogueLoader.loadEnglish());
    }

    static List<ZoomedFleetTab> zoomedOrbitalTabs(
            DefinitionCatalogue catalogue, CampaignView.Active active, String zoomBodyId, TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        if (zoomBodyId == null || zoomBodyId.isEmpty()) {
            return List.of();
        }
        boolean hasBase = hasZoomedBase(catalogue, active, zoomBodyId);
        return buildZoomedOrbitalTabs(active.economy(), hasBase, zoomBodyMatcher(catalogue, zoomBodyId), textCatalogue);
    }

    static boolean hasZoomedBase(DefinitionCatalogue catalogue, CampaignView.Active active, String zoomBodyId) {
        Objects.requireNonNull(catalogue, "catalogue");
        if (isBodyWithVisibleBase(active.economy(), zoomBodyId)) {
            return true;
        }
        for (var b : catalogue.bodies()) {
            if (b.location().isMoon()
                    && b.parent().map(p -> p.value().equals(zoomBodyId)).orElse(false)
                    && isBodyWithVisibleBase(active.economy(), b.id().value())) {
                return true;
            }
        }
        return false;
    }

    static boolean hasZoomedGroups(DefinitionCatalogue catalogue, CampaignView.Active active, String zoomBodyId) {
        if (zoomBodyId == null || zoomBodyId.isEmpty()) {
            return false;
        }
        return hasZoomedGroups(active.economy(), zoomBodyMatcher(catalogue, zoomBodyId));
    }

    private static boolean hasZoomedGroups(ColonyEconomyView eco, Predicate<String> matchesZoomBody) {
        for (PlayerFleetView pf : eco.fleets().playerFleets()) {
            if (!pf.status().isTravelling() && matchesZoomBody.test(pf.targetBodyId())) {
                return true;
            }
        }
        for (var body : eco.bodies()) {
            if (body.hasZoomedAlliedForce() && matchesZoomBody.test(body.bodyId())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isBodyWithVisibleBase(ColonyEconomyView eco, String bodyId) {
        var body = eco.body(bodyId).orElse(null);
        return body != null && body.hasZoomedVisibleBase();
    }

    private static Predicate<String> zoomBodyMatcher(DefinitionCatalogue catalogue, String zoomBodyId) {
        Objects.requireNonNull(catalogue, "catalogue");
        return bodyId ->
                DesktopWorldTextCatalogue.resolveZoomPlanetId(catalogue, bodyId).equals(zoomBodyId);
    }

    private static List<ZoomedFleetTab> buildZoomedOrbitalTabs(
            ColonyEconomyView eco, boolean hasBase, Predicate<String> matchesZoomBody, TextCatalogue textCatalogue) {
        var out = new ArrayList<ZoomedFleetTab>(18);
        int slot = 1;
        for (PlayerFleetView pf : eco.fleets().playerFleets()) {
            if (!pf.status().isTravelling() && matchesZoomBody.test(pf.targetBodyId())) {
                int kind = Math.clamp(pf.kind().kindNumber(), 1, 4);
                out.add(new ZoomedFleetTab(slot, kind, pf.name(), pf, null));
                slot++;
                if (slot > 18) {
                    return List.copyOf(out);
                }
            }
        }
        if (!hasBase && !hasZoomedGroups(eco, matchesZoomBody)) {
            return List.copyOf(out);
        }
        var foreignMatching = new ArrayList<DiplomacyView.VisibleForeignFleetView>();
        for (var vf : eco.diplomacy().visibleForeignFleets()) {
            if (matchesZoomBody.test(vf.bodyId())) {
                foreignMatching.add(vf);
            }
        }
        foreignMatching.sort(Comparator.comparingInt(DiplomacyView.VisibleForeignFleetView::factionOrdinal));
        int prevOrdinal = -1;
        for (var vf : foreignMatching) {
            if (vf.factionOrdinal() != prevOrdinal) {
                prevOrdinal = vf.factionOrdinal();
                if ((slot & 1) == 0) {
                    slot++;
                }
            }
            if (slot > 18) {
                break;
            }
            int kind = vf.factionOrdinal() + 3;
            String factionName = DesktopWorldTextCatalogue.resolveFactionSingularName(
                    vf.factionId(), textCatalogue.format(vf.factionDisplayName()), textCatalogue);
            String caption = textCatalogue.format(
                    TextKey.FLEET_FOREIGN_CAPTION, Map.of("faction", factionName, "number", vf.forceNumber()));
            out.add(new ZoomedFleetTab(slot, kind, caption, null, vf));
            slot++;
        }
        return List.copyOf(out);
    }

    static List<ScreenHotspot> zoomedFleetTabHotspots(
            DefinitionCatalogue catalogue, CampaignView.Active active, String zoomBodyId, TextCatalogue textCatalogue) {
        List<ZoomedFleetTab> tabs = zoomedOrbitalTabs(catalogue, active, zoomBodyId, textCatalogue);
        var out = new ArrayList<ScreenHotspot>(tabs.size());
        for (ZoomedFleetTab tab : tabs) {
            int i = tab.slotIndex();
            int r = (i - 1) / 2;
            boolean rightCol = (i % 2) == 0;
            int x = rightCol ? 289 : 257;
            int w = rightCol ? 31 : 32;
            out.add(new ScreenHotspot(i, PackedHitRect.of(x, 50 + (r * 16), w, 16), tab.caption(), 0, false));
        }
        return out;
    }
}
