package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.FleetRosterView;
import org.openreunion.session.projection.FleetRosterView.DestinationPickerView;
import org.openreunion.session.projection.FleetRosterView.NewFleetEditorView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;

class TradeRouteInspectorRendererTest {
    @Test
    @DisplayName(
            "VgaDac loadPanelChromeRamp programs 0x3C..0x3F without disturbing protected, green, scene, or font slots")
    void loadPanelChromeRampProgramsOnlySlots3CTo3F() {
        var dac = new VgaDac();
        var chromePic = syntheticPicture(320, 151, (byte) 0x10);
        dac.initialiseSharedChrome(chromePic, chromePic);
        dac.loadScenePaletteRange(chromePic, 0x40, 177);
        dac.loadGreenAccentRamp();

        byte[] protectedBefore = dac.snapshotSixBitRange(0x00, 0x36);
        byte[] greenBefore = dac.snapshotSixBitRange(0x38, 0x3B);
        byte[] sceneBefore = dac.snapshotSixBitRange(0x40, 0xF0);
        byte[] fontBefore = dac.snapshotSixBitRange(0xF1, 0xFE);

        dac.loadPanelChromeRamp();

        assertThat(dac.snapshotSixBitRange(0x00, 0x36)).isEqualTo(protectedBefore);
        assertThat(dac.snapshotSixBitRange(0x38, 0x3B)).isEqualTo(greenBefore);
        assertThat(dac.snapshotSixBitRange(0x40, 0xF0)).isEqualTo(sceneBefore);
        assertThat(dac.snapshotSixBitRange(0xF1, 0xFE)).isEqualTo(fontBefore);

        assertSlotSixBit(dac, 0x3C, 5, 7, 11);
        assertSlotSixBit(dac, 0x3D, 9, 12, 18);
        assertSlotSixBit(dac, 0x3E, 18, 23, 32);
        assertSlotSixBit(dac, 0x3F, 2, 3, 6);
    }

    @Test
    @DisplayName(
            "Table and footer panels render dark-slate bevel chrome, row indicators, depot bars, and no rock-clone patch")
    void rendersBevelledPanelsIndicatorsDepotBarsWithoutRockClonePatch(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        CampaignView.Active baseActive = createBaseActive(catalogue, tempDir);

        var route = new TradeRouteAssignment.Active(
                List.of("amnesty.p5", "amnesty.p5.m1", "amnesty.p1", "amnesty.p2", "amnesty.p3"),
                1,
                1,
                TradeRoutePhase.FLYING,
                0,
                false);
        var tradeFleet = new PlayerFleetView(
                "fleet-trade-1",
                "Hauler One",
                FleetKind.TRADE,
                FleetStatus.ORBITING,
                "amnesty.p5",
                "amnesty",
                false,
                false,
                0,
                0,
                0,
                6,
                List.of(),
                new CampaignResources(0, 0, 0, 0, 0, 0, 0, 0),
                List.of(),
                10_000L,
                0L,
                true,
                true,
                route);
        var bodies = replaceStopCapacities(
                baseActive.economy().bodies(),
                List.of(
                        new StopFill("amnesty.p5", 50, 100),
                        new StopFill("amnesty.p5.m1", 85, 100),
                        new StopFill("amnesty.p1", 95, 100),
                        new StopFill("amnesty.p2", 0, 100),
                        new StopFill("amnesty.p3", 1, 100)));
        CampaignView.Active active = withBodiesAndFleets(baseActive, bodies, List.of(tradeFleet), "fleet-trade-1");

        // Stamp a distinct marker inside (65, 114, 61, 11) where the legacy renderer cloned rock onto the footer.
        byte[] bgPixels = new byte[320 * 151];
        Arrays.fill(bgPixels, (byte) 0x05);
        for (int y = 114; y < 125; y++) {
            for (int x = 65; x < 126; x++) {
                bgPixels[(y * 320) + x] = (byte) 0x22;
            }
        }
        var backdrop = new IndexedPicture(320, 151, bgPixels, new byte[768], "bg");
        var arrows = syntheticPicture(64, 16, (byte) 0x07);
        var charset = blankCharsetSheet();
        var canvas = new IndexedCanvas();
        var dac = new VgaDac();

        TradeRouteInspectorRenderer.renderWithPictures(
                canvas, dac, backdrop, arrows, catalogue, charset, active, TextCatalogueLoader.loadEnglish());

        // Backdrop border strip x=312..317, y=85..154 remains untouched (0x05 shifted by 0x40 -> 0x45).
        for (int y = 85; y < 155; y++) {
            for (int x = 312; x < 318; x++) {
                assertThat(canvas.pixelAt(x, y))
                        .as("right backdrop border preserved at (%d, %d)", x, y)
                        .isEqualTo(0x45);
            }
        }

        // Protected chrome table borders: top/left 0x3E, bottom/right 0x3F.
        assertHorizontalSpan(canvas, 8, 311, 80, 0x3E);
        assertVerticalSpan(canvas, 8, 80, 158, 0x3E);
        assertHorizontalSpan(canvas, 8, 311, 159, 0x3F);
        assertVerticalSpan(canvas, 311, 81, 159, 0x3F);
        assertThat(canvas.pixelAt(12, 82)).isEqualTo(0x3D);
        assertHorizontalSpan(canvas, 9, 310, 94, 0x3F);
        assertThat(canvas.pixelAt(100, 100)).isEqualTo(0x3C);
        assertThat(canvas.pixelAt(100, 107)).isEqualTo(0x3D);
        assertThat(canvas.pixelAt(100, 119)).isEqualTo(0x3D);
        assertThat(canvas.pixelAt(100, 131)).isEqualTo(0x3D);
        assertThat(canvas.pixelAt(100, 143)).isEqualTo(0x3D);

        // 2px left indicator bars: hub-full crimson, current-stop green, >=95% crimson, idle slate, min-fill idle
        // slate.
        assertRectColour(canvas, 11, 97, 2, 9, 0xFD);
        assertRectColour(canvas, 11, 109, 2, 9, 0x39);
        assertRectColour(canvas, 11, 121, 2, 9, 0xFD);
        assertRectColour(canvas, 11, 133, 2, 9, 0x3D);
        assertRectColour(canvas, 11, 145, 2, 9, 0x3D);

        // 16x5 mini storage bars: border 0x3F, fill widths and threshold colours.
        assertDepotBar(canvas, 99, 7, 0x39);
        assertDepotBar(canvas, 111, 11, 0xFA);
        assertDepotBar(canvas, 123, 13, 0xFD);
        assertDepotBar(canvas, 135, 0, 0x40);
        assertDepotBar(canvas, 147, 1, 0x39);

        // Footer bevel panel overwrites legacy rock-clone destination (2..62, 163..173) with no marker index 0x62.
        assertHorizontalSpan(canvas, 2, 317, 162, 0x3E);
        assertVerticalSpan(canvas, 2, 162, 195, 0x3E);
        assertHorizontalSpan(canvas, 2, 317, 196, 0x3F);
        assertVerticalSpan(canvas, 317, 163, 196, 0x3F);
        assertHorizontalSpan(canvas, 3, 316, 173, 0x3F);
        assertThat(canvas.pixelAt(4, 165)).isEqualTo(0x3D);
        assertThat(canvas.pixelAt(4, 180)).isEqualTo(0x3C);
        for (int y = 163; y <= 173; y++) {
            for (int x = 2; x <= 62; x++) {
                assertThat(canvas.pixelAt(x, y))
                        .as("legacy rock-clone marker leaked at (%d, %d)", x, y)
                        .isNotEqualTo(0x62);
            }
        }
        assertSlotSixBit(dac, 0x3C, 5, 7, 11);
        assertSlotSixBit(dac, 0x3F, 2, 3, 6);
    }

    @Test
    @DisplayName("Empty trade fleet roster renders table and footer panels cleanly without throwing")
    void emptyTradeFleetRosterRendersPanelsCleanly(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        CampaignView.Active baseActive = createBaseActive(catalogue, tempDir);
        CampaignView.Active active =
                withBodiesAndFleets(baseActive, baseActive.economy().bodies(), List.of(), "");

        var backdrop = syntheticPicture(320, 151, (byte) 0x05);
        var arrows = syntheticPicture(64, 16, (byte) 0x07);
        var charset = blankCharsetSheet();
        var canvas = new IndexedCanvas();
        var dac = new VgaDac();

        TradeRouteInspectorRenderer.renderWithPictures(
                canvas, dac, backdrop, arrows, catalogue, charset, active, TextCatalogueLoader.loadEnglish());

        assertHorizontalSpan(canvas, 8, 311, 80, 0x3E);
        assertHorizontalSpan(canvas, 2, 317, 162, 0x3E);
        assertThat(canvas.pixelAt(100, 100)).isEqualTo(0x3C);
        assertThat(canvas.pixelAt(100, 180)).isEqualTo(0x3C);
    }

    @Test
    @DisplayName("renderWithPictures rejects null TextCatalogue")
    void renderWithPicturesRejectsNullTextCatalogue(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        CampaignView.Active baseActive = createBaseActive(catalogue, tempDir);
        var backdrop = syntheticPicture(320, 151, (byte) 0x05);
        var arrows = syntheticPicture(64, 16, (byte) 0x07);
        var charset = blankCharsetSheet();
        var canvas = new IndexedCanvas();
        var dac = new VgaDac();

        assertThatThrownBy(() -> TradeRouteInspectorRenderer.renderWithPictures(
                        canvas, dac, backdrop, arrows, catalogue, charset, baseActive, null))
                .isInstanceOf(NullPointerException.class);
    }

    private record StopFill(String bodyId, long maxOre, long capacity) {}

    private static CampaignView.Active createBaseActive(DefinitionCatalogue catalogue, Path tempDir) {
        PlaySession session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                101L,
                new FileSaveStorage(tempDir));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectHero(HeroId.HERO_ONE)));
        return (CampaignView.Active) session.projection().campaign();
    }

    private static List<BodyEconomyView> replaceStopCapacities(
            List<BodyEconomyView> existing, List<StopFill> overrides) {
        var result = new ArrayList<BodyEconomyView>(existing);
        for (StopFill fill : overrides) {
            int matchIdx = -1;
            for (int i = 0; i < result.size(); i++) {
                if (result.get(i).bodyId().equals(fill.bodyId())) {
                    matchIdx = i;
                    break;
                }
            }
            var ores = new CampaignResources(0, fill.maxOre(), 0, 0, 0, 0, 0, 0);
            if (matchIdx >= 0) {
                BodyEconomyView old = result.get(matchIdx);
                result.set(matchIdx, copyWithOres(old, fill.bodyId(), ores, fill.capacity()));
            } else {
                result.add(copyWithOres(result.getFirst(), fill.bodyId(), ores, fill.capacity()));
            }
        }
        return result;
    }

    private static BodyEconomyView copyWithOres(
            BodyEconomyView template, String bodyId, CampaignResources ores, long capacity) {
        return new BodyEconomyView(
                bodyId,
                template.ownedByPlayer(),
                template.founded(),
                template.foundingHoursRemaining(),
                template.population(),
                template.growthRemainder(),
                template.hospitalRemainder(),
                template.development(),
                template.taxRate(),
                template.morale(),
                template.moraleTarget(),
                template.livingCapacity(),
                template.foodCapacity(),
                template.hospitalCapacity(),
                template.foodShortage(),
                template.housingShortage(),
                template.hospitalShortage(),
                template.medicineShortage(),
                template.stadiumShortage(),
                template.universityShortage(),
                template.diseaseActive(),
                template.hazard(),
                template.lowMoraleHours(),
                template.episodes(),
                template.constructionPower(),
                template.solarSatellites(),
                template.deployedDroids(),
                ores,
                capacity,
                template.storageAlertArmed(),
                template.storageFullOres(),
                template.cockpitRestrictedArea(),
                template.visibleOwnerOrdinal(),
                template.visibleOwnerDisplayName(),
                template.alienColonyVisible(),
                template.alienMinerStationVisible(),
                template.hasAlienSurfaceOverlay(),
                template.starMapOwnerFlag(),
                template.hasZoomedVisibleBase(),
                template.visibleAlienGarrison(),
                template.satellite(),
                template.spyShips(),
                template.hasZoomedAlliedForce(),
                template.foundingPending());
    }

    private static CampaignView.Active withBodiesAndFleets(
            CampaignView.Active base,
            List<BodyEconomyView> bodies,
            List<PlayerFleetView> playerFleets,
            String selectedFleetId) {
        ColonyEconomyView eco = base.economy();
        var roster = new FleetRosterView(
                true,
                List.of(true, true, true, true),
                FleetListMode.MOBILE,
                selectedFleetId,
                "",
                playerFleets,
                new NewFleetEditorView.None(),
                new DestinationPickerView.None(),
                false);
        var updatedEco = eco.toBuilder().bodies(bodies).fleets(roster).build();
        return new CampaignView.Active(
                base.campaignId(),
                base.hero(),
                base.date(),
                base.opportunityCounter(),
                base.resources(),
                base.facilityCount(),
                base.storyGrade(),
                base.elapsedHours(),
                base.lastCommandElapsedHours(),
                base.owedHourPending(),
                base.knownBodies(),
                base.localForces(),
                base.pendingNotice(),
                updatedEco);
    }

    private static IndexedPicture syntheticPicture(int width, int height, byte fill) {
        byte[] pixels = new byte[width * height];
        Arrays.fill(pixels, fill);
        return new IndexedPicture(width, height, pixels, new byte[768], "src");
    }

    private static CharsetGlyphSheet blankCharsetSheet() {
        return new CharsetGlyphSheet(
                false, new byte[CharsetGlyphSheet.SHEET_WIDTH * CharsetGlyphSheet.SHEET_HEIGHT], "c");
    }

    private static void assertSlotSixBit(VgaDac dac, int slot, int r, int g, int b) {
        assertThat(dac.sixBitChannel(slot, 0)).isEqualTo(r);
        assertThat(dac.sixBitChannel(slot, 1)).isEqualTo(g);
        assertThat(dac.sixBitChannel(slot, 2)).isEqualTo(b);
    }

    private static void assertHorizontalSpan(IndexedCanvas canvas, int x1, int x2, int y, int expectedColour) {
        for (int x = x1; x <= x2; x++) {
            assertThat(canvas.pixelAt(x, y)).as("pixel (%d, %d)", x, y).isEqualTo(expectedColour);
        }
    }

    private static void assertVerticalSpan(IndexedCanvas canvas, int x, int y1, int y2, int expectedColour) {
        for (int y = y1; y <= y2; y++) {
            assertThat(canvas.pixelAt(x, y)).as("pixel (%d, %d)", x, y).isEqualTo(expectedColour);
        }
    }

    private static void assertRectColour(IndexedCanvas canvas, int x, int y, int w, int h, int expectedColour) {
        for (int py = y; py < y + h; py++) {
            for (int px = x; px < x + w; px++) {
                assertThat(canvas.pixelAt(px, py)).as("pixel (%d, %d)", px, py).isEqualTo(expectedColour);
            }
        }
    }

    private static void assertDepotBar(IndexedCanvas canvas, int barTopY, int expectedFillWidth, int fillColour) {
        assertHorizontalSpan(canvas, 244, 259, barTopY, 0x3F);
        assertHorizontalSpan(canvas, 244, 259, barTopY + 4, 0x3F);
        assertVerticalSpan(canvas, 244, barTopY, barTopY + 4, 0x3F);
        assertVerticalSpan(canvas, 259, barTopY, barTopY + 4, 0x3F);
        for (int dy = 1; dy <= 3; dy++) {
            for (int dx = 0; dx < 14; dx++) {
                int expected = dx < expectedFillWidth ? fillColour : 0x40;
                assertThat(canvas.pixelAt(245 + dx, barTopY + dy))
                        .as("depot bar pixel at dx=%d dy=%d topY=%d", dx, dy, barTopY)
                        .isEqualTo(expected);
            }
        }
    }
}
