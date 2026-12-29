package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.HeroId;
import org.openreunion.model.StaffRole;
import org.openreunion.personnel.PersonnelCatalogue;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.DiplomacyView;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView;
import org.openreunion.session.projection.PersonnelView.ActiveCourseQuoteView;
import org.openreunion.session.projection.PersonnelView.CandidateView;
import org.openreunion.time.GameDate;

class ColonySceneRendererTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "renderCommandersHiring preserves (0,50), blits strip rows opaquely, leaves row 159 outside portrait borders untouched, and highlights selected frame")
    void blitsCandidatePortraitStripWithExactBoundsAndSelectionFrames() throws IOException {
        byte[] bgPixels = filledPattern(320, 151, (x, y) -> 0x30 + ((x + y) % 0x20));
        byte[] stripPixels = filledPattern(320, 110, (x, y) -> {
            if ((y == 1 && x == 10) || (y == 20 && x == 20)) {
                // Raw index 0 must write 0x40 opaquely over non-0x40 background on both top row and body blit.
                return 0;
            }
            return 1 + ((x * 3 + y * 5) % 0x60);
        });
        AdmittedMediaSet mediaSet = admitSyntheticFiles(
                "hiring-320x110",
                Map.of(
                        "GRAFIKA/FACES.PIC", encodePic(320, 151, bgPixels),
                        "GRAFIKA/FACES1.PIC", encodePic(320, 110, stripPixels)));
        var repo = new MediaRoleRepository();
        var charset = new CharsetGlyphSheet(
                false, new byte[CharsetGlyphSheet.SHEET_WIDTH * CharsetGlyphSheet.SHEET_HEIGHT], "a".repeat(64));
        var candidates = List.of(
                new CandidateView("bruce-jordan", StaffRole.PILOT, 1, 4500, 10, 30, false, false),
                new CandidateView("jack-benson", StaffRole.PILOT, 2, 25000, 20, 70, false, false),
                new CandidateView("julie-anne-roxford", StaffRole.PILOT, 3, 120000, 40, 90, false, false));
        CampaignView.Active active = activeWithPersonnel(new PersonnelView(
                Map.of(), Map.of(), Map.of(), List.of(), new ActiveCourseQuoteView.None(), candidates, 0));

        var ui = new DesktopUiState();
        ui.setSelectedHireRole(StaffRole.PILOT);
        ui.setSelectedCandidateId("jack-benson");
        ui.setHireStatusReply("Ready");

        var canvas = new IndexedCanvas();
        canvas.clear(0);
        CommandRoomAndPersonnelRenderer.renderCommandersHiring(
                canvas, new VgaDac(), repo, mediaSet, charset, active, ui);

        // (0, 50) must come from FACES.PIC (0, 1), never from FACES1.PIC.
        assertThat(canvas.pixelAt(0, 50)).isEqualTo((Byte.toUnsignedInt(bgPixels[320]) + 0x40) & 0xFF);
        // (1..319, 50) must come from FACES1.PIC row 1, avoiding outline columns 4, 104, 109, 209, 215, 315.
        for (int x = 1; x < 320; x++) {
            if (x == 4 || x == 104 || x == 109 || x == 209 || x == 215 || x == 315) {
                continue;
            }
            int expected = (Byte.toUnsignedInt(stripPixels[320 + x]) + 0x40) & 0xFF;
            assertThat(canvas.pixelAt(x, 50)).as("top row x=%d", x).isEqualTo(expected);
        }
        assertThat(canvas.pixelAt(10, 50)).isEqualTo(0x40);

        // Rows 51..158 including column x=0, interior, and right edge x=319 must come from FACES1.PIC rows 2..109.
        for (int dstY = 51; dstY <= 158; dstY++) {
            int srcY = dstY - 49;
            assertThat(canvas.pixelAt(0, dstY))
                    .as("column 0 at dstY=%d", dstY)
                    .isEqualTo((Byte.toUnsignedInt(stripPixels[srcY * 320]) + 0x40) & 0xFF);
            assertThat(canvas.pixelAt(50, dstY))
                    .as("interior column 50 at dstY=%d", dstY)
                    .isEqualTo((Byte.toUnsignedInt(stripPixels[(srcY * 320) + 50]) + 0x40) & 0xFF);
            assertThat(canvas.pixelAt(319, dstY))
                    .as("right edge column 319 at dstY=%d", dstY)
                    .isEqualTo((Byte.toUnsignedInt(stripPixels[(srcY * 320) + 319]) + 0x40) & 0xFF);
        }
        // Raw index 0 on body row (src 20,20 -> dst 20,69) must write 0x40 opaquely over non-0x40 background.
        assertThat(canvas.pixelAt(20, 69)).isEqualTo(0x40);

        // Row 159 outside the three candidate outline borders must remain untouched from FACES.PIC.
        for (int x : new int[] {0, 3, 105, 108, 210, 214, 316, 319}) {
            int bgIdx = Byte.toUnsignedInt(bgPixels[(110 * 320) + x]);
            assertThat(canvas.pixelAt(x, 159)).as("row 159 background x=%d", x).isEqualTo((bgIdx + 0x40) & 0xFF);
        }

        // Verify all 4 corners of all 3 frames across selectedIdx = -1, 0, 1, 2.
        int[][] frames = {{4, 49, 104, 159}, {109, 49, 209, 159}, {215, 49, 315, 159}};
        assertCandidateFrameColours(canvas, frames, 1);

        String[] candidateIds = {"", "bruce-jordan", "jack-benson", "julie-anne-roxford"};
        for (int sel = 0; sel < candidateIds.length; sel++) {
            ui.setSelectedCandidateId(candidateIds[sel]);
            ui.setHireStatusReply("Ready");
            var frameCanvas = new IndexedCanvas();
            frameCanvas.clear(0);
            CommandRoomAndPersonnelRenderer.renderCommandersHiring(
                    frameCanvas, new VgaDac(), repo, mediaSet, charset, active, ui);
            assertCandidateFrameColours(frameCanvas, frames, sel - 1);
        }
    }

    @Test
    @DisplayName(
            "renderCommandersHiring handles short, narrow, and 320x111 portrait strips without throwing or overflowing row 159")
    void handlesShortNarrowAndTallPortraitStrips() throws IOException {
        byte[] bgPixels = filledPattern(320, 151, (x, y) -> 0x20 + ((x + y) % 0x10));
        var charset = new CharsetGlyphSheet(
                false, new byte[CharsetGlyphSheet.SHEET_WIDTH * CharsetGlyphSheet.SHEET_HEIGHT], "a".repeat(64));
        CampaignView.Active active =
                activeWithPersonnel(ColonyEconomyView.empty().personnel());
        var ui = new DesktopUiState();
        ui.setSelectedHireRole(StaffRole.PILOT);
        ui.setHireStatusReply("None");

        // 320x1: no row 1 or body rows copied.
        IndexedCanvas c1 = renderWithStrip("strip-320x1", bgPixels, 320, 1, 0x55, charset, active, ui);
        assertThat(c1.pixelAt(0, 50)).isEqualTo((Byte.toUnsignedInt(bgPixels[320]) + 0x40) & 0xFF);
        assertThat(c1.pixelAt(10, 50)).isEqualTo((Byte.toUnsignedInt(bgPixels[330]) + 0x40) & 0xFF);
        assertThat(c1.pixelAt(0, 51)).isEqualTo((Byte.toUnsignedInt(bgPixels[640]) + 0x40) & 0xFF);

        // 320x2: only top row (1..319, 50) copied; row 51 remains FACES.PIC.
        IndexedCanvas c2 = renderWithStrip("strip-320x2", bgPixels, 320, 2, 0x55, charset, active, ui);
        assertThat(c2.pixelAt(0, 50)).isEqualTo((Byte.toUnsignedInt(bgPixels[320]) + 0x40) & 0xFF);
        assertThat(c2.pixelAt(1, 50)).isEqualTo(0x95);
        assertThat(c2.pixelAt(10, 50)).isEqualTo(0x95);
        assertThat(c2.pixelAt(319, 50)).isEqualTo(0x95);
        assertThat(c2.pixelAt(0, 51)).isEqualTo((Byte.toUnsignedInt(bgPixels[640]) + 0x40) & 0xFF);

        // 2x4: top row copies only (1, 50); body rows copy cols 0..1 on rows 51..52, leaving col 2 and row 53 intact.
        IndexedCanvas cWidth2 = renderWithStrip("strip-2x4", bgPixels, 2, 4, 0x55, charset, active, ui);
        assertThat(cWidth2.pixelAt(0, 50)).isEqualTo((Byte.toUnsignedInt(bgPixels[320]) + 0x40) & 0xFF);
        assertThat(cWidth2.pixelAt(1, 50)).isEqualTo(0x95);
        assertThat(cWidth2.pixelAt(2, 50)).isEqualTo((Byte.toUnsignedInt(bgPixels[322]) + 0x40) & 0xFF);
        assertThat(cWidth2.pixelAt(0, 51)).isEqualTo(0x95);
        assertThat(cWidth2.pixelAt(1, 51)).isEqualTo(0x95);
        assertThat(cWidth2.pixelAt(2, 51)).isEqualTo((Byte.toUnsignedInt(bgPixels[642]) + 0x40) & 0xFF);
        assertThat(cWidth2.pixelAt(0, 52)).isEqualTo(0x95);
        assertThat(cWidth2.pixelAt(0, 53)).isEqualTo((Byte.toUnsignedInt(bgPixels[4 * 320]) + 0x40) & 0xFF);

        // 1x10: top row width is 0 so row 50 stays FACES.PIC; column 0 rows 51..58 copied, row 59 untouched.
        IndexedCanvas cNarrow = renderWithStrip("strip-1x10", bgPixels, 1, 10, 0x55, charset, active, ui);
        assertThat(cNarrow.pixelAt(0, 50)).isEqualTo((Byte.toUnsignedInt(bgPixels[320]) + 0x40) & 0xFF);
        assertThat(cNarrow.pixelAt(1, 50)).isEqualTo((Byte.toUnsignedInt(bgPixels[321]) + 0x40) & 0xFF);
        assertThat(cNarrow.pixelAt(0, 51)).isEqualTo(0x95);
        assertThat(cNarrow.pixelAt(0, 58)).isEqualTo(0x95);
        assertThat(cNarrow.pixelAt(0, 59)).isEqualTo((Byte.toUnsignedInt(bgPixels[10 * 320]) + 0x40) & 0xFF);

        // 320x111: rows 50..158 copied, (0, 159) stays FACES.PIC instead of wrapping row 110.
        IndexedCanvas cTall = renderWithStrip("strip-320x111", bgPixels, 320, 111, 0x55, charset, active, ui);
        assertThat(cTall.pixelAt(0, 158)).isEqualTo(0x95);
        assertThat(cTall.pixelAt(0, 159)).isEqualTo((Byte.toUnsignedInt(bgPixels[110 * 320]) + 0x40) & 0xFF);
    }

    @Test
    @DisplayName(
            "renderCommandRoom blits all four advisor sprites via hoisted specs across ranks 1..3 and skips transparent key 0x40")
    void rendersAllFourAdvisorsWithTransparencyKeying() throws IOException {
        byte[] mainBg = filledPattern(320, 151, (_, _) -> 0x22);
        byte[] heroesPx = new byte[140 * 64];
        byte[] mainFacePx = new byte[320 * 200];

        int[][] pilotCoords = {{152, 1, 50, 97, 245, 103}, {203, 1, 50, 97, 245, 103}, {254, 1, 50, 97, 245, 103}};
        int[][] builderCoords = {
            {175, 100, 46, 65, 200, 100}, {222, 100, 46, 65, 200, 100}, {269, 100, 46, 65, 200, 100}
        };
        int[][] fighterCoords = {{1, 100, 57, 84, 77, 87}, {59, 100, 57, 84, 77, 87}, {117, 100, 57, 84, 77, 87}};
        int[][] devCoords = {{1, 1, 49, 95, 43, 105}, {51, 1, 49, 95, 43, 105}, {101, 1, 49, 95, 43, 105}};
        int[][][] allCoords = {pilotCoords, builderCoords, fighterCoords, devCoords};

        for (int kindIdx = 0; kindIdx < 4; kindIdx++) {
            for (int rankIdx = 0; rankIdx < 3; rankIdx++) {
                int[] spec = allCoords[kindIdx][rankIdx];
                // Pixel (0,0) stays raw 0 (transparent key 0x40); (1,1) and bottom-right corner carry distinct ink.
                int ink = 0x10 + (kindIdx * 0x10) + (rankIdx + 1);
                mainFacePx[((spec[1] + 1) * 320) + (spec[0] + 1)] = (byte) ink;
                mainFacePx[((spec[1] + spec[3] - 1) * 320) + (spec[0] + spec[2] - 1)] = (byte) (ink + 0x40);
            }
        }

        AdmittedMediaSet mediaSet = admitSyntheticFiles(
                "command-room-advisors",
                Map.of(
                        "GRAFIKA/MAIN.PIC", encodePic(320, 151, mainBg),
                        "GRAFIKA/HEROES.PIC", encodePic(140, 64, heroesPx),
                        "GRAFIKA/MAINFACE.PIC", encodePic(320, 200, mainFacePx)));
        var repo = new MediaRoleRepository();
        var ui = new DesktopUiState();

        StaffRole[] roles = {StaffRole.PILOT, StaffRole.BUILDER, StaffRole.FIGHTER, StaffRole.DEVELOPER};
        for (int rank = 1; rank <= 3; rank++) {
            int expectedRank = rank;
            var appointments = new LinkedHashMap<StaffRole, String>();
            for (StaffRole role : roles) {
                String id = PersonnelCatalogue.candidatesForRole(role).stream()
                        .filter(c -> c.grade() == expectedRank)
                        .findFirst()
                        .orElseThrow()
                        .id();
                appointments.put(role, id);
            }
            CampaignView.Active active = activeWithPersonnel(new PersonnelView(
                    appointments, Map.of(), Map.of(), List.of(), new ActiveCourseQuoteView.None(), List.of(), 0));
            var canvas = new IndexedCanvas();
            canvas.clear(0);
            CommandRoomAndPersonnelRenderer.renderCommandRoom(canvas, new VgaDac(), repo, mediaSet, active, ui);

            for (int kindIdx = 0; kindIdx < 4; kindIdx++) {
                int[] spec = allCoords[kindIdx][rank - 1];
                int expectedInk = (0x10 + (kindIdx * 0x10) + rank + 0x40) & 0xFF;
                assertThat(canvas.pixelAt(spec[4], spec[5]))
                        .as("kind %d rank %d transparent corner must keep MAIN.PIC", kindIdx + 1, rank)
                        .isEqualTo(0x62);
                int expectedCornerInk = (0x10 + (kindIdx * 0x10) + rank + 0x40 + 0x40) & 0xFF;
                assertThat(canvas.pixelAt(spec[4] + 1, spec[5] + 1))
                        .as("kind %d rank %d opaque pixel", kindIdx + 1, rank)
                        .isEqualTo(expectedInk);
                assertThat(canvas.pixelAt(spec[4] + spec[2] - 1, spec[5] + spec[3] - 1))
                        .as("kind %d rank %d bottom-right corner", kindIdx + 1, rank)
                        .isEqualTo(expectedCornerInk);
            }
            // Adjacent pixels just outside each sprite's non-overlapping edges must remain MAIN.PIC (0x62).
            int[][] outsideProbes = {
                {295, 103},
                {250, 102},
                {199, 100},
                {246, 100},
                {200, 99},
                {200, 165},
                {76, 87},
                {134, 87},
                {77, 86},
                {77, 171},
                {42, 105},
                {92, 175},
                {43, 104}
            };
            for (int[] probe : outsideProbes) {
                assertThat(canvas.pixelAt(probe[0], probe[1]))
                        .as("rank %d outside sprite probe (%d,%d)", rank, probe[0], probe[1])
                        .isEqualTo(0x62);
            }
        }
    }

    private static void assertCandidateFrameColours(IndexedCanvas canvas, int[][] frames, int selectedIdx) {
        for (int i = 0; i < frames.length; i++) {
            int expected = i == selectedIdx ? 0xE9 : 0xE8;
            int[] f = frames[i];
            assertThat(canvas.pixelAt(f[0], f[1])).as("frame %d top-left", i).isEqualTo(expected);
            assertThat(canvas.pixelAt(f[2], f[1])).as("frame %d top-right", i).isEqualTo(expected);
            assertThat(canvas.pixelAt(f[0], f[3])).as("frame %d bottom-left", i).isEqualTo(expected);
            assertThat(canvas.pixelAt(f[2], f[3]))
                    .as("frame %d bottom-right", i)
                    .isEqualTo(expected);
        }
    }

    private IndexedCanvas renderWithStrip(
            String dirName,
            byte[] bgPixels,
            int stripWidth,
            int stripHeight,
            int fillValue,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            DesktopUiState ui)
            throws IOException {
        byte[] stripPixels = new byte[stripWidth * stripHeight];
        for (int i = 0; i < stripPixels.length; i++) {
            stripPixels[i] = (byte) fillValue;
        }
        AdmittedMediaSet mediaSet = admitSyntheticFiles(
                dirName,
                Map.of(
                        "GRAFIKA/FACES.PIC", encodePic(320, 151, bgPixels),
                        "GRAFIKA/FACES1.PIC", encodePic(stripWidth, stripHeight, stripPixels)));
        var canvas = new IndexedCanvas();
        canvas.clear(0);
        CommandRoomAndPersonnelRenderer.renderCommandersHiring(
                canvas, new VgaDac(), new MediaRoleRepository(), mediaSet, charset, active, ui);
        return canvas;
    }

    private AdmittedMediaSet admitSyntheticFiles(String dirName, Map<String, byte[]> filesByRelPath)
            throws IOException {
        Path root = tempDir.resolve(dirName);
        var members = new ArrayList<MediaRecipe.RequiredMember>();
        for (var entry : filesByRelPath.entrySet()) {
            Path target = root.resolve(entry.getKey());
            Files.createDirectories(target.getParent());
            Files.write(target, entry.getValue());
            members.add(new MediaRecipe.RequiredMember(
                    "picture.indexed",
                    entry.getKey(),
                    entry.getValue().length,
                    MediaAdmission.sha256Hex(entry.getValue())));
        }
        var recipe = new MediaRecipe("synthetic-" + dirName, 1, "test", 32, members);
        MediaAdmissionResult result = MediaAdmission.admit(root, recipe);
        assertThat(result).isInstanceOf(MediaAdmissionResult.Admitted.class);
        return ((MediaAdmissionResult.Admitted) result).mediaSet();
    }

    private static CampaignView.Active activeWithPersonnel(PersonnelView personnel) {
        var resources = new CampaignResources(0, 0, 0, 0, 0, 0, 0, 0);
        ColonyEconomyView empty = ColonyEconomyView.empty();
        var economy = ColonyEconomyView.builder()
                .selectedBodyId("amnesty.p5")
                .terminalHomeLoss(false)
                .treasuryCarry(0)
                .bodies(empty.bodies())
                .facilities(empty.facilities())
                .personnel(personnel)
                .spaceLocal(empty.spaceLocal())
                .homeItemStock(Map.of())
                .research(empty.research())
                .manufacturing(empty.manufacturing())
                .recon(empty.recon())
                .messages(List.of())
                .fleets(empty.fleets())
                .diplomacy(DiplomacyView.empty())
                .build();
        return new CampaignView.Active(
                "camp-1",
                HeroId.HERO_ONE,
                new GameDate(2927, 1, 1, 0),
                0,
                resources,
                0,
                0,
                0,
                0,
                false,
                List.of(),
                List.of(),
                new PendingNoticeView.None(),
                economy);
    }

    @FunctionalInterface
    private interface PixelFn {
        int valueAt(int x, int y);
    }

    private static byte[] filledPattern(int width, int height, PixelFn fn) {
        byte[] out = new byte[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                out[(y * width) + x] = (byte) fn.valueAt(x, y);
            }
        }
        return out;
    }

    private static byte[] encodePic(int width, int height, byte[] pixels) {
        int stride = width + (width & 1);
        var out = new ByteArrayOutputStream();
        out.writeBytes("SpidyGfx".getBytes(StandardCharsets.US_ASCII));
        out.write(width & 0xFF);
        out.write((width >>> 8) & 0xFF);
        out.write(height & 0xFF);
        out.write((height >>> 8) & 0xFF);
        for (int y = 0; y < height; y++) {
            int rowStart = y * width;
            int col = 0;
            while (col < stride) {
                int raw = col < width ? Byte.toUnsignedInt(pixels[rowStart + col]) : 0;
                int run = 1;
                while (col + run < stride && run < 63) {
                    int next = (col + run) < width ? Byte.toUnsignedInt(pixels[rowStart + col + run]) : 0;
                    if (next != raw) {
                        break;
                    }
                    run++;
                }
                if (run > 1 || raw >= 0xC0) {
                    out.write(0xC0 | run);
                    out.write(raw);
                } else {
                    out.write(raw);
                }
                col += run;
            }
        }
        out.write(0x0C);
        out.writeBytes(new byte[768]);
        return out.toByteArray();
    }
}
