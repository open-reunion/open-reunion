package org.openreunion.desktop;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.MessageLogEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;

/**
 * Composites {@code 320x200} Star Map, Messages Log, Credits, and {@code SZATELIT.PIC}/{@code SAT1..4.PIC} launch
 * overlay layers onto {@link IndexedCanvas}.
 */
final class StarMapMessagesAndCreditsRenderer {
    static final double MOON_ORBIT_RADIANS_PER_SPEED_TICK = 0.00072;
    private static final int MAP_CENTRE_X = 160;
    private static final int MAP_CENTRE_Y = 124;

    private static final int[][] AMNESTY_PLANET_ORBITS = {
        {44, 23, 20},
        {58, 28, 16},
        {70, 35, 13},
        {90, 45, 9},
        {80, 50, 6},
        {114, 45, 5},
        {125, 60, 3}
    };
    private static final int[] APOLLO_MOON_ORBIT = {83, 47, 20};

    /** Computed screen position and sprite frame index for one step of the satellite launch arc. */
    record SatelliteLaunchPose(int x, int y, int frameIndex) {}

    /**
     * Computes the analytic satellite launch trajectory across steps {@code 0..73}: a quadratic Bezier drop from
     * {@code (122, 135)} to {@code (130, 165)}, a cubic ease-out cruise to {@code (228, 165)}, and stationary recession
     * across sprite frames {@code 2..11}.
     */
    static SatelliteLaunchPose computeSatelliteLaunchPose(int step) {
        int clamped = Math.clamp(step, 0, SurveyUiState.SATELLITE_ANIM_STEPS - 1);
        if (clamped <= 29) {
            double t = clamped / 29.0;
            double oneMinusT = 1.0 - t;
            int x = (int) Math.round((oneMinusT * oneMinusT * 122.0) + (2.0 * oneMinusT * t * 122.0) + (t * t * 130.0));
            int y = (int) Math.round((oneMinusT * oneMinusT * 135.0) + (2.0 * oneMinusT * t * 165.0) + (t * t * 165.0));
            return new SatelliteLaunchPose(x, y, 0);
        }
        if (clamped <= 59) {
            double u = (clamped - 30) / 29.0;
            double ease = 1.0 - Math.pow(1.0 - u, 3.0);
            int x = (int) Math.round(130.0 + ((228.0 - 130.0) * ease));
            int frameIndex;
            if (u < 0.65) {
                frameIndex = 0;
            } else if (u < 0.95) {
                frameIndex = 1;
            } else {
                frameIndex = 2;
            }
            return new SatelliteLaunchPose(x, 165, frameIndex);
        }
        int recession = Math.min(9, (int) Math.round(((clamped - 60) * 9.0) / 13.0));
        return new SatelliteLaunchPose(228, 165, 2 + recession);
    }

    private record IndexedStarBody(String bodyId, int ordinal) {}

    private StarMapMessagesAndCreditsRenderer() {}

    /** Renders the Star Map ({@code HATTER1/2.PIC}, {@code HATTER3/4.PIC}, {@code NAPR*.PIC}, and side tabs). */
    static void renderStarMap(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            DesktopUiState ui) {
        SurveyUiState survey = ui.survey();
        String zoomBodyId = survey.starMapZoomedBodyId();
        boolean zoomed = !zoomBodyId.isEmpty();

        IndexedPicture bgPic = repo.readIndexedPicture(mediaSet, PlanetPictureAsset.backdrop(zoomed ? 2 : 1));
        dac.loadScenePaletteRange(bgPic, 0x40, 177);
        canvas.blitOpaque(bgPic, 0, 0, 320, 151, 0, 49, 0x40);

        IndexedPicture hatter3 = repo.readIndexedPicture(mediaSet, PlanetPictureAsset.backdrop(3));
        IndexedPicture hatter4 = repo.readIndexedPicture(mediaSet, PlanetPictureAsset.backdrop(4));

        String activeSys = active.economy().starMap().selectedSystemId();
        String fallbackSys = !survey.starMapSystemId().isEmpty()
                ? survey.starMapSystemId()
                : (activeSys != null ? activeSys : "amnesty");
        String sysId = zoomed ? resolveSystemIdForBody(catalogue, zoomBodyId, fallbackSys) : fallbackSys;
        int sysOrd = systemOrdinal1To8(catalogue, sysId);
        IndexedPicture naprPic = repo.readIndexedPicture(mediaSet, PlanetPictureAsset.starSystem(sysOrd));
        dac.loadScenePaletteRange(naprPic, 0x80, 112);

        List<SurveyScreenHotspots.StarMapBodyPlacement> placements =
                computeStarMapPlacements(catalogue, active, survey);

        // Far pass behind central anchor (placements are ordered [farPass reversed -> centre -> nearPass forward])
        for (SurveyScreenHotspots.StarMapBodyPlacement p : placements) {
            if (p.farPass() && !(zoomed && p.logicalId() == 19)) {
                drawOrbitSprite(canvas, hatter4, naprPic, catalogue, active, p);
            }
        }

        boolean hiddenAntares =
                "antares".equals(sysId) && active.economy().starMap().antaresDestroyed();

        // Centre anchor (star 64x64 or zoomed planet 32x32 + HATTER4 owner insignia at (144,108))
        if (zoomed) {
            if (!hiddenAntares) {
                var centreDesc = DesktopWorldTextCatalogue.describeBodySurface(catalogue, zoomBodyId);
                int px = ((Math.max(1, centreDesc.planetOrdinal()) - 1) * 32) + 64;
                canvas.blitKeyed(naprPic, px, 1, 32, 32, 144, 108, 0x80, 0x80);
                int centreFlag = resolveBodyOwnerFlag(active, zoomBodyId);
                if (centreFlag != 0) {
                    canvas.blitKeyed(hatter4, 1 + ((centreFlag - 1) * 8), 34, 7, 7, 144, 108, 0x40, 0x40);
                }
            }
        } else if (!hiddenAntares) {
            canvas.blitKeyed(naprPic, 0, 1, 64, 64, 128, 92, 0x80, 0x80);
        }

        // Near pass in front of central anchor
        for (SurveyScreenHotspots.StarMapBodyPlacement p : placements) {
            if (!p.farPass() && !(zoomed && p.logicalId() == 19)) {
                drawOrbitSprite(canvas, hatter4, naprPic, catalogue, active, p);
            }
        }

        // Right-hand panel overlay: empty-orbit indicator only when !hasBase && !hasGroups, else orbital fleet tabs
        if (zoomed) {
            boolean hasBase = StarMapOrbitalTabs.hasZoomedBase(catalogue, active, zoomBodyId);
            boolean hasGroups = StarMapOrbitalTabs.hasZoomedGroups(catalogue, active, zoomBodyId);
            List<StarMapOrbitalTabs.ZoomedFleetTab> zoomedTabs =
                    StarMapOrbitalTabs.zoomedOrbitalTabs(catalogue, active, zoomBodyId, ui.textCatalogue());
            KnownBodyView kb = DesktopInputSupport.findKnownBody(active, zoomBodyId);
            boolean unvisited = kb == null || !kb.visited();
            if (unvisited) {
                canvas.blitKeyed(hatter4, 194, 18, 33, 9, 270, 54, 0x40, 0x40);
            } else if (!hasBase && !hasGroups) {
                canvas.blitKeyed(hatter4, 194, 28, 33, 9, 270, 54, 0x40, 0x40);
            }
            if (hasBase || hasGroups) {
                for (StarMapOrbitalTabs.ZoomedFleetTab tab : zoomedTabs) {
                    int i = tab.slotIndex();
                    int kind = tab.kind();
                    int r = (i - 1) / 2;
                    int c = (i - 1) % 2;
                    int srcX = (((kind - 1) % 10) * 32) + 1;
                    int srcY = (((kind - 1) / 10) * 16) + 1;
                    canvas.blitKeyed(hatter4, srcX, srcY, 31, 15, 257 + (c * 32), 50 + (r * 16), 0x40, 0x40);
                }
                int sel = ui.lastScreen() == NavigationScreen.STAR_MAP ? survey.starMapSelectedFleetIdx() : 0;
                boolean selValid = zoomedTabs.stream().anyMatch(t -> t.slotIndex() == sel);
                if (selValid) {
                    int r = (sel - 1) / 2;
                    int c = (sel - 1) % 2;
                    canvas.blitKeyed(hatter4, 161, 17, 31, 15, 257 + (c * 31), 50 + (r * 16), 0x40, 0x40);
                }
            }
        } else if (hasInterstellarAccess(active.economy())) {
            List<String> knownSystems = active.economy().starMap().knownSystemIds();
            var systems = catalogue.systems();
            int maxTabs = Math.min(8, systems.size());
            for (int k = 0; k < maxTabs; k++) {
                String tabSysId = systems.get(k).id().value();
                if (!knownSystems.contains(tabSysId)) {
                    continue;
                }
                int dstY = 49 + (k * 19);
                if (tabSysId.equals(sysId)) {
                    canvas.fillRect(256, dstY, 64, 19, 0x48);
                }
                int srcCol = k % 4;
                int srcRow = k / 4;
                canvas.blitKeyed(hatter3, srcCol * 64, srcRow * 19, 64, 19, 256, dstY, 0x40, 0x40);
            }
        }
        dac.restoreSceneFontRamps();
    }

    /** Computes deterministic Z-ordered planet/moon placements shared with Star Map hotspots. */
    static List<SurveyScreenHotspots.StarMapBodyPlacement> computeStarMapPlacements(
            DefinitionCatalogue catalogue, CampaignView.Active active, SurveyUiState survey) {
        String zoomBodyId = survey.starMapZoomedBodyId();
        boolean zoomed = !zoomBodyId.isEmpty();
        String activeSys = active.economy().starMap().selectedSystemId();
        String fallbackSys = !survey.starMapSystemId().isEmpty()
                ? survey.starMapSystemId()
                : (activeSys != null ? activeSys : "amnesty");
        String sysId = zoomed ? resolveSystemIdForBody(catalogue, zoomBodyId, fallbackSys) : fallbackSys;
        if ("antares".equals(sysId) && active.economy().starMap().antaresDestroyed()) {
            return List.of();
        }
        var knownMap = new HashMap<String, KnownBodyView>();
        for (KnownBodyView kb : active.knownBodies()) {
            knownMap.put(kb.bodyId(), kb);
        }
        int tick = survey.starMapOrbitTick();
        var farList = new ArrayList<SurveyScreenHotspots.StarMapBodyPlacement>();
        var nearList = new ArrayList<SurveyScreenHotspots.StarMapBodyPlacement>();
        SurveyScreenHotspots.StarMapBodyPlacement centreAnchor = null;

        if (zoomed) {
            KnownBodyView centreKb = knownMap.get(zoomBodyId);
            String centreName = centreKb != null ? centreKb.displayName() : zoomBodyId;
            centreAnchor =
                    new SurveyScreenHotspots.StarMapBodyPlacement(zoomBodyId, 19, 144, 108, 32, false, centreName);
            var moons = new ArrayList<IndexedStarBody>();
            if (centreKb != null && centreKb.visited()) {
                for (var b : catalogue.bodies()) {
                    var loc = b.location();
                    if (loc.isMoon()
                            && b.parent().map(p -> p.value().equals(zoomBodyId)).orElse(false)
                            && (knownMap.containsKey(b.id().value())
                                    || active.economy()
                                            .body(b.id().value())
                                            .map(BodyEconomyView::ownedByPlayer)
                                            .orElse(false))) {
                        moons.add(new IndexedStarBody(
                                b.id().value(), loc.moonOrdinal().orElse(moons.size() + 1)));
                    }
                }
            }
            for (int m = 0; m < moons.size(); m++) {
                IndexedStarBody moon = moons.get(m);
                int moonOrd = moon.ordinal();
                int[] orbit = moonOrbitParams(zoomBodyId, moonOrd, m);
                double rx = orbit[0];
                double ry = orbit[1];
                int orbitSpeed = orbit[2];
                double angle =
                        ((moonOrd * 0.95) + (tick * orbitSpeed * MOON_ORBIT_RADIANS_PER_SPEED_TICK)) % (Math.PI * 2.0);
                double sinVal = Math.sin(angle);
                int rawY = (int) Math.round(MAP_CENTRE_Y + (sinVal * ry));
                boolean farPass = (rawY + 8) < MAP_CENTRE_Y;
                int sz = (int) Math.round(sinVal * 67.0) + 67;
                int size = (sz >> 4) + 8;
                int cx =
                        Math.clamp((int) Math.round(MAP_CENTRE_X + (Math.cos(angle) * rx)) - (size / 2), 2, 246 - size);
                int cy = Math.clamp(rawY - (size / 2), 51, 196 - size);
                String mId = moon.bodyId();
                String name = knownMap.containsKey(mId) ? knownMap.get(mId).displayName() : mId;
                var placement =
                        new SurveyScreenHotspots.StarMapBodyPlacement(mId, 19 + moonOrd, cx, cy, size, farPass, name);
                if (farPass) {
                    farList.add(placement);
                } else {
                    nearList.add(placement);
                }
            }
        } else if (active.economy()
                .starMap()
                .systemKnowledge()
                .getOrDefault(sysId, SystemKnowledge.EXPLORED)
                .isOpen()) {
            var planets = new ArrayList<IndexedStarBody>();
            for (var b : catalogue.bodies()) {
                var loc = b.location();
                if (!loc.isMoon()
                        && loc.system().value().equals(sysId)
                        && (knownMap.containsKey(b.id().value())
                                || active.economy()
                                        .body(b.id().value())
                                        .map(BodyEconomyView::ownedByPlayer)
                                        .orElse(false))) {
                    planets.add(new IndexedStarBody(b.id().value(), loc.planetOrdinal()));
                }
            }
            for (int i = 0; i < planets.size(); i++) {
                IndexedStarBody planet = planets.get(i);
                int planetOrd = planet.ordinal();
                double[] orbit = planetOrbitParams(sysId, planetOrd, i);
                double rx = orbit[0];
                double ry = orbit[1];
                double orbitSpeed = orbit[2];
                double angle = ((planetOrd * 1.15) + (tick * orbitSpeed * 0.0006)) % (Math.PI * 2.0);
                double sinVal = Math.sin(angle);
                int rawY = (int) Math.round(MAP_CENTRE_Y + (sinVal * ry));
                boolean farPass = rawY < MAP_CENTRE_Y;
                int sz = (int) Math.round(sinVal * 67.0) + 67;
                int size = (sz >> 3) + 16;
                int x = Math.clamp((int) Math.round(MAP_CENTRE_X + (Math.cos(angle) * rx)) - (size / 2), 2, 250 - size);
                int y = Math.clamp(rawY - (size / 2), 51, 196 - size);
                String pId = planet.bodyId();
                String name = knownMap.containsKey(pId) ? knownMap.get(pId).displayName() : pId;
                var placement =
                        new SurveyScreenHotspots.StarMapBodyPlacement(pId, 19 + planetOrd, x, y, size, farPass, name);
                if (farPass) {
                    farList.add(placement);
                } else {
                    nearList.add(placement);
                }
            }
        }
        // Order painter's passes: [farPass reversed -> centre anchor -> nearPass forward]
        // (hotspots reverse this list so nearPass > centreAnchor > farPass wins click tests).
        var out = new ArrayList<SurveyScreenHotspots.StarMapBodyPlacement>(
                farList.size() + nearList.size() + (centreAnchor != null ? 1 : 0));
        for (int i = farList.size() - 1; i >= 0; i--) {
            out.add(farList.get(i));
        }
        if (centreAnchor != null) {
            out.add(centreAnchor);
        }
        out.addAll(nearList);
        return List.copyOf(out);
    }

    /** Returns {@code true} when hyperspace drive or galleon research has reached {@code DONE}. */
    static boolean hasInterstellarAccess(ColonyEconomyView eco) {
        for (var p : eco.research().projects()) {
            if (("hyperspace-drive".equals(p.inventionId()) || "galleon".equals(p.inventionId()))
                    && p.knowledge() == ResearchKnowledge.DONE) {
                return true;
            }
        }
        return false;
    }

    /**
     * Renders the Messages Log ({@code GRAFIKA/UZENET.PIC} with 15 wrapped rows using {@code 0xFC} unread and
     * {@code 0xF9} read colouring).
     */
    static void renderMessagesLog(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            DesktopUiState ui) {
        IndexedPicture uzenetPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.UZENET);
        dac.loadScenePaletteRange(uzenetPic, 0x40, 177);
        dac.restoreSceneFontRamps();
        canvas.blitOpaque(uzenetPic, 0, 0, 320, 151, 0, 49, 0x40);

        List<MessageLogEntryView> all = active.economy().messages();
        ui.recordMessagesViewed(all);
        int readCutoff = ui.messagesReadCutoff(all);
        TextCatalogue textCatalogue = ui.textCatalogue();
        int row = 0;
        for (int msgIdx = all.size() - 1; msgIdx >= 0 && row < 15; msgIdx--) {
            int colour = msgIdx >= readCutoff ? 0xFC : 0xF9;
            List<DesktopResearchAndLogTextCatalogue.MessageLogLine> lines =
                    DesktopResearchAndLogTextCatalogue.formatMessageLogTypedLines(
                            repo, mediaSet, catalogue, active, all.get(msgIdx), textCatalogue);
            for (DesktopResearchAndLogTextCatalogue.MessageLogLine line : lines) {
                if (row >= 15) {
                    break;
                }
                if (line.cp437()) {
                    CharsetBlitter.drawCp437Text6x8(canvas, charset, 10, 57 + (row * 9), 50, line.text(), colour);
                } else {
                    CharsetBlitter.drawText6x8(canvas, charset, 10, 57 + (row * 9), 50, line.text(), colour);
                }
                row++;
            }
        }
    }

    /** Renders the localised Open Reunion Credits card over {@code 0x40} fill inside {@code (0, 49, 320, 151)}. */
    static void renderCredits(IndexedCanvas canvas, VgaDac dac, CharsetGlyphSheet charset, DesktopUiState ui) {
        renderCredits(canvas, dac, charset, ui, ui.textCatalogue());
    }

    /** Renders the localised Open Reunion Credits card using {@code catalogue}. */
    static void renderCredits(
            IndexedCanvas canvas,
            VgaDac dac,
            CharsetGlyphSheet charset,
            DesktopUiState ui,
            TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        canvas.fillRect(0, 49, 320, 151, 0x40);
        dac.restoreSceneFontRamps();

        String title = textCatalogue.get(TextKey.CREDITS_TITLE);
        List<String> body = textCatalogue.getLines(TextKey.CREDITS_BODY);
        var textLines = new ArrayList<String>(1 + body.size());
        var combinedText = new StringBuilder(title);
        textLines.add(title);
        for (String line : body) {
            textLines.add(line);
            combinedText.append(line);
        }
        ui.syncTypewriter("credits:v2:" + textCatalogue.locale(), combinedText.toString());
        List<String> revealed = ui.sliceTypewriterLines(textLines);

        String shownTitle = revealed.getFirst();
        if (!shownTitle.isEmpty()) {
            int titleLen = Math.min(40, title.length());
            int titleX = Math.max(0, (IndexedCanvas.WIDTH - (titleLen * 6)) / 2);
            CharsetBlitter.drawTransparentText6x8(
                    canvas, charset, titleX, 53, Math.min(40, shownTitle.length()), shownTitle, 0xFC);
        }
        for (int i = 0; i < body.size(); i++) {
            int y = 71 + (i * 9);
            if (y > 195) {
                break;
            }
            String txt = revealed.get(i + 1);
            if (!txt.isEmpty()) {
                int fullLen = Math.min(50, body.get(i).length());
                int x = Math.max(10, (IndexedCanvas.WIDTH - (fullLen * 6)) / 2);
                CharsetBlitter.drawTransparentText6x8(canvas, charset, x, y, Math.min(50, txt.length()), txt, 0xF9);
            }
        }
    }

    /**
     * Composites the {@code SZATELIT.PIC}/{@code SAT1..4.PIC} satellite launch overlay over the active viewport
     * {@code (0, 49, 320, 151)} without touching top chrome, tracking the 74-step analytic trajectory until dismissed
     * or completed.
     */
    static void renderSatelliteLaunchOverlay(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            int satelliteKind,
            int step) {
        int satNo = Math.clamp(satelliteKind, 1, 4);
        IndexedPicture szatelit = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.SZATELIT);
        dac.loadScenePaletteRange(szatelit, 0x40, 177);
        canvas.blitOpaque(szatelit, 0, 0, 320, 151, 0, 49, 0x40);

        if (step >= 0 && step < SurveyUiState.SATELLITE_ANIM_STEPS) {
            IndexedPicture satPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.satellitePicture(satNo));
            SatelliteLaunchPose pose = computeSatelliteLaunchPose(step);
            int dstX = pose.x();
            int dstY = pose.y();
            int frameIdx = pose.frameIndex();
            int row = frameIdx / 10;
            int col = frameIdx % 10;
            int srcX = (col * 32) + 1;
            int srcY = (row * 13) + (satPic.height() > 26 ? 1 : 0);
            if (srcX + 23 <= satPic.width() && srcY + 12 <= satPic.height()) {
                for (int dy = 0; dy < 12; dy++) {
                    int cy = dstY + dy;
                    if (cy < 49 || cy >= IndexedCanvas.HEIGHT) {
                        continue;
                    }
                    for (int dx = 0; dx < 23; dx++) {
                        int cx = dstX + dx;
                        if (cx < 0 || cx >= IndexedCanvas.WIDTH) {
                            continue;
                        }
                        int srcRaw = satPic.indexAt(srcX + dx, srcY + dy);
                        if (srcRaw != 0 && canvas.pixelAt(cx, cy) < 0x60) {
                            canvas.setPixel(cx, cy, (srcRaw + 0x40) & 0xFF);
                        }
                    }
                }
            }
        }
        dac.restoreSceneFontRamps();
    }

    private static void drawOrbitSprite(
            IndexedCanvas canvas,
            IndexedPicture hatter4,
            IndexedPicture naprPic,
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            SurveyScreenHotspots.StarMapBodyPlacement placement) {
        var desc = DesktopWorldTextCatalogue.describeBodySurface(catalogue, placement.bodyId());
        int targetSize = Math.max(1, placement.size());
        int srcSize = desc.moon() ? 16 : 32;
        int srcBaseX;
        int srcBaseY;
        if (desc.moon()) {
            int mIdx = Math.max(0, desc.moonSystemOrdinal() - 1);
            srcBaseX = 66 + ((mIdx % 14) * 17);
            srcBaseY = 34 + ((mIdx / 14) * 17);
        } else {
            srcBaseX = ((Math.max(1, desc.planetOrdinal()) - 1) * 32) + 64;
            srcBaseY = 1;
        }
        for (int dy = 0; dy < targetSize; dy++) {
            int cy = placement.y() + dy;
            if (cy < 49 || cy >= IndexedCanvas.HEIGHT) {
                continue;
            }
            int sy = srcBaseY + ((dy * srcSize) / targetSize);
            for (int dx = 0; dx < targetSize; dx++) {
                int cx = placement.x() + dx;
                if (cx < 0 || cx >= 256) {
                    continue;
                }
                int sx = srcBaseX + ((dx * srcSize) / targetSize);
                int out = (naprPic.indexAt(sx, sy) + 0x80) & 0xFF;
                if (out != 0x80) {
                    canvas.setPixel(cx, cy, out);
                }
            }
        }
        if (desc.moon()) {
            int moonFlag = resolveBodyOwnerFlag(active, placement.bodyId());
            if (moonFlag != 0) {
                int flagX = Math.clamp(placement.x() - 3, 0, 249);
                int flagY = Math.max(49, placement.y() - 3);
                canvas.blitKeyed(hatter4, 1 + ((moonFlag - 1) * 8), 34, 7, 7, flagX, flagY, 0x40, 0x40);
            }
        }
    }

    private static double[] planetOrbitParams(String systemId, int planetOrd, int listIndex) {
        if ("amnesty".equals(systemId) && planetOrd >= 1 && planetOrd <= AMNESTY_PLANET_ORBITS.length) {
            int[] entry = AMNESTY_PLANET_ORBITS[planetOrd - 1];
            return new double[] {entry[0], entry[1], entry[2]};
        }
        return new double[] {42.0 + (listIndex * 11.0), 20.0 + (listIndex * 6.5), Math.max(3, 20 - (listIndex * 3))};
    }

    private static int[] moonOrbitParams(String parentBodyId, int moonOrd, int listIndex) {
        if ("amnesty.p5".equals(parentBodyId) && moonOrd == 1) {
            return APOLLO_MOON_ORBIT;
        }
        return new int[] {38 + (listIndex * 14), 18 + (listIndex * 8), Math.max(3, 20 - (listIndex * 4))};
    }

    private static int resolveBodyOwnerFlag(CampaignView.Active active, String bodyId) {
        return active.economy()
                .body(bodyId)
                .map(BodyEconomyView::starMapOwnerFlag)
                .orElse(0);
    }

    private static String resolveSystemIdForBody(DefinitionCatalogue catalogue, String bodyId, String fallback) {
        for (var b : catalogue.bodies()) {
            if (b.id().value().equals(bodyId)) {
                return b.location().system().value();
            }
        }
        return fallback;
    }

    static int systemOrdinal1To8(DefinitionCatalogue catalogue, String systemId) {
        var systems = catalogue.systems();
        for (int i = 0; i < systems.size(); i++) {
            if (systems.get(i).id().value().equals(systemId)) {
                return i + 1;
            }
        }
        return 1;
    }
}
