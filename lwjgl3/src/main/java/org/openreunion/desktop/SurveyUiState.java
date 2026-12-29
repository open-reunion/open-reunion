package org.openreunion.desktop;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.openreunion.media.presentation.InfoBuyViewport;
import org.openreunion.model.OreKind;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.ManufacturingView.ManufacturingEntryView;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;

/**
 * Isolated transient desktop presentation state for Research-Design (`3`), Info-Buy (`5`/`14`/`15`), Star Map (`7`),
 * Credits (`10`), Messages Log (`11`), and the `SZATELIT.PIC`/`SAT1..4.PIC` launch overlay, folded directly into
 * {@link DesktopUiState#visualSnapshot()} cache keys.
 */
final class SurveyUiState {
    static final int SATELLITE_ANIM_STEPS = 74;
    static final int SATELLITE_TICKS_PER_STEP = 2;
    static final int SATELLITE_END_HOLD_TICKS = 60;
    static final int SATELLITE_TOTAL_TICKS =
            (SATELLITE_ANIM_STEPS * SATELLITE_TICKS_PER_STEP) + SATELLITE_END_HOLD_TICKS;

    static final int INFO_BUY_ORE_FLASH_TICKS = 8;

    private int researchSelectedSlot = 0;
    private int researchProgressTick;
    private static final int DRAWER_TICKS = 33;
    private static final int COMPLETED_DRAWER = 20;
    private List<Drawer> drawers = List.of();
    private int drawerTick;

    private record Drawer(int slot, int base, boolean inward) {
        int frame(int tick) {
            // Hold each sheet column for three ticks and repeat the last column.
            int column = Math.min(9, tick / 3);
            int position = inward ? column : 9 - column;
            // The unlit drawer row has a question mark on its two fully exposed disc frames.
            if (base == COMPLETED_DRAWER && position < 2) {
                return position;
            }
            return base + position;
        }
    }

    void inspectCompleted(int slot) {
        drawers = List.of(new Drawer(slot, COMPLETED_DRAWER, false), new Drawer(slot, COMPLETED_DRAWER, true));
        drawerTick = 0;
    }

    void animateResearchChange(List<ResearchProjectView> before, int slot, boolean stopping) {
        drawerTick = 0;
        int base = drawerBase(before.get(slot - 1));
        if (stopping) {
            drawers = List.of(new Drawer(slot, base, false));
            return;
        }
        resetResearchSpin();
        var incoming = new Drawer(slot, base, true);
        for (int i = 0; i < before.size(); i++) {
            var prior = before.get(i);
            if (prior.knowledge() == ResearchKnowledge.DEVELOPING || prior.knowledge() == ResearchKnowledge.ANALYSING) {
                drawers = List.of(new Drawer(i + 1, drawerBase(prior), false), incoming);
                return;
            }
        }
        drawers = List.of(incoming);
    }

    private static int drawerBase(ResearchProjectView project) {
        return switch (project.knowledge()) {
            case FOR_ANALYSIS, ANALYSING -> 30;
            case AVAILABLE, DEVELOPING -> 10;
            case DONE -> COMPLETED_DRAWER;
            default -> 0;
        };
    }

    void clearDrawers() {
        drawers = List.of();
        drawerTick = 0;
    }

    static boolean canProgress(ResearchProjectView project) {
        int limit = 10_000 - 10_000 / (project.skillShortfall() + 1);
        return project.remainingWork() > limit;
    }

    int researchTileFrame(int slot, ResearchProjectView project, boolean developerAvailable) {
        int base = drawerBase(project);
        for (var drawer : drawers) {
            if (drawer.slot() == slot && drawer.base() == base) {
                return drawer.frame(drawer == drawers.getFirst() ? drawerTick : 0);
            }
        }
        if (project.knowledge() == ResearchKnowledge.DEVELOPING || project.knowledge() == ResearchKnowledge.ANALYSING) {
            if (developerAvailable && canProgress(project)) {
                return 40 + researchSpinFrameIndex();
            }
            return base + 9;
        }
        return base == COMPLETED_DRAWER ? base + 9 : base;
    }

    private int researchDotTick;

    enum ResearchMarker {
        RESET,
        BRIGHT,
        DIM
    }

    private int infoBuySelectedIndex;
    private boolean infoBuyListMode;
    private boolean infoBuyShowPicture;
    private int infoBuyListTop;
    private int infoBuyScrollHoldTick;
    private int infoBuyOreFlashMask;
    private int infoBuyOreFlashTicks;
    private int vecSpinTick;
    private boolean wireframe;

    private final InfoBuyViewport viewport = new InfoBuyViewport();
    private List<ResearchProjectView> projects = List.of();
    private List<ManufacturingEntryView> entries = List.of();
    private List<ManufacturingEntryView> available = List.of();

    private String starMapSystemId = "amnesty";
    private String lastCoreStarMapSystemId = "amnesty";
    private String starMapZoomedBodyId = "";
    private int starMapSelectedFleetIdx;
    private int starMapOrbitTick;

    private boolean creditsSubscreenActive;

    private String deferredLossId = "";
    private boolean satelliteAnimActive;
    private int satelliteAnimTick;
    private int satelliteAnimKind = 1;
    private String satelliteTargetBodyId = "";

    record SurveyVisualSnapshot(
            int researchSelectedSlot,
            int researchSpinFrame,
            int drawerSlot,
            int drawerFrame,
            ResearchMarker marker,
            int infoBuySelectedIndex,
            boolean infoBuyListMode,
            boolean infoBuyShowPicture,
            int infoBuyListTop,
            int activeInfoBuyOreFlashMask,
            int vecSpinTick,
            boolean wireframe,
            String starMapSystemId,
            String starMapZoomedBodyId,
            int starMapSelectedFleetIdx,
            boolean creditsSubscreenActive,
            boolean satelliteAnimActive,
            int satelliteAnimStep,
            int satelliteAnimKind,
            String satelliteTargetBodyId) {}

    SurveyVisualSnapshot snapshot(boolean researchVisible) {
        return new SurveyVisualSnapshot(
                researchSelectedSlot,
                researchSpinFrameIndex(),
                drawers.isEmpty() ? 0 : drawers.getFirst().slot(),
                drawers.isEmpty() ? 0 : drawers.getFirst().frame(drawerTick),
                researchVisible ? researchMarker() : ResearchMarker.RESET,
                infoBuySelectedIndex,
                infoBuyListMode,
                infoBuyShowPicture,
                infoBuyListTop,
                activeInfoBuyOreFlashMask(),
                vecSpinTick,
                wireframe,
                starMapSystemId,
                starMapZoomedBodyId,
                starMapSelectedFleetIdx,
                creditsSubscreenActive,
                satelliteAnimActive,
                satelliteAnimStep(),
                satelliteAnimKind,
                satelliteTargetBodyId);
    }

    void resetAll() {
        clearDrawers();
        researchSelectedSlot = 0;
        researchProgressTick = 0;
        researchDotTick = 0;
        infoBuySelectedIndex = 0;
        infoBuyListMode = false;
        infoBuyShowPicture = false;
        infoBuyListTop = 0;
        infoBuyScrollHoldTick = 0;
        infoBuyOreFlashMask = 0;
        infoBuyOreFlashTicks = 0;
        resetModel();
        projects = List.of();
        entries = List.of();
        available = List.of();
        wireframe = false;
        starMapSystemId = "amnesty";
        lastCoreStarMapSystemId = "amnesty";
        starMapZoomedBodyId = "";
        starMapSelectedFleetIdx = 0;
        starMapOrbitTick = 0;
        creditsSubscreenActive = false;
        deferredLossId = "";
        satelliteAnimActive = false;
        satelliteAnimTick = 0;
        satelliteAnimKind = 1;
        satelliteTargetBodyId = "";
    }

    void advanceOneTick(boolean researchSpinning, boolean vecSpinning, boolean starMapOrbiting) {
        if (researchSpinning && (drawers.isEmpty() || drawers.getFirst().base() == COMPLETED_DRAWER)) {
            researchProgressTick = (researchProgressTick + 1) % 45;
        }
        if (!drawers.isEmpty() && ++drawerTick == DRAWER_TICKS) {
            drawerTick = 0;
            drawers = drawers.subList(1, drawers.size());
            if (drawers.isEmpty()) {
                researchDotTick = 0;
            }
        }
        if (vecSpinning) {
            vecSpinTick = (vecSpinTick + 1) % 1080;
        }
        if (infoBuyOreFlashTicks > 0) {
            infoBuyOreFlashTicks--;
            if (infoBuyOreFlashTicks == 0) {
                infoBuyOreFlashMask = 0;
            }
        }
        if (starMapOrbiting) {
            starMapOrbitTick++;
        }
        if (satelliteAnimActive) {
            satelliteAnimTick++;
            if (satelliteAnimTick >= SATELLITE_TOTAL_TICKS) {
                dismissSatelliteLaunchOverlay();
            }
        }
    }

    int researchSelectedSlot() {
        return researchSelectedSlot;
    }

    void enterResearch(ColonyEconomyView economy, boolean fromInfoBuy) {
        var research = economy.research();
        String selected = research.activeInventionId();
        if (fromInfoBuy) {
            var items = availableProducts(economy);
            if (infoBuySelectedIndex < items.size()) {
                selected = items.get(infoBuySelectedIndex).inventionId();
            }
        }
        for (int i = 0; i < research.projects().size(); i++) {
            if (research.projects().get(i).inventionId().equals(selected)) {
                setResearchSelectedSlot(i + 1);
                return;
            }
        }
        researchSelectedSlot = 0;
        researchDotTick = 0;
    }

    void setResearchSelectedSlot(int slot1To35) {
        this.researchSelectedSlot = Math.clamp(slot1To35, 1, 35);
        researchDotTick = 0;
    }

    void resetResearchSpin() {
        researchProgressTick = 0;
    }

    int researchSpinFrameIndex() {
        return researchProgressTick / 5;
    }

    void advanceResearchMarker() {
        if (researchSelectedSlot != 0) {
            researchDotTick = researchDotTick % 41 + 1;
        }
    }

    ResearchMarker researchMarker() {
        if (researchDotTick == 0) {
            return ResearchMarker.RESET;
        }
        return researchDotTick <= 21 ? ResearchMarker.BRIGHT : ResearchMarker.DIM;
    }

    boolean wireframe() {
        return wireframe;
    }

    void setWireframe(boolean enabled) {
        wireframe = enabled;
    }

    int vecSpinTick() {
        return vecSpinTick;
    }

    // Both source lists are immutable projection snapshots. Share the result across animation and drawing.
    List<ManufacturingEntryView> availableProducts(ColonyEconomyView economy) {
        if (projects != economy.research().projects()
                || entries != economy.manufacturing().entries()) {
            available = List.copyOf(unlockedEntries(economy));
            projects = economy.research().projects();
            entries = economy.manufacturing().entries();
        }
        return available;
    }

    /** Returns unlocked producible manufacturing entries whose owning invention has reached {@code DONE}. */
    static List<ManufacturingEntryView> unlockedEntries(ColonyEconomyView eco) {
        var doneInventions = new HashSet<String>();
        for (ResearchProjectView proj : eco.research().projects()) {
            if (proj.knowledge() == ResearchKnowledge.DONE) {
                doneInventions.add(proj.inventionId());
            }
        }
        var out = new ArrayList<ManufacturingEntryView>();
        for (ManufacturingEntryView e : eco.manufacturing().entries()) {
            if (doneInventions.contains(e.inventionId())) {
                out.add(e);
            }
        }
        return out;
    }

    InfoBuyViewport viewport() {
        return viewport;
    }

    void resetModel() {
        vecSpinTick = 0;
        viewport.reset();
    }

    int infoBuySelectedIndex() {
        return infoBuySelectedIndex;
    }

    void setInfoBuySelectedIndex(int idx, int totalEntries) {
        int selected = totalEntries <= 0 ? 0 : Math.clamp(idx, 0, totalEntries - 1);
        if (infoBuySelectedIndex != selected) {
            resetModel();
        }
        infoBuySelectedIndex = selected;
        if (totalEntries <= 0) {
            infoBuyListTop = 0;
            return;
        }

        if (infoBuySelectedIndex < infoBuyListTop) {
            infoBuyListTop = infoBuySelectedIndex;
        } else if (infoBuySelectedIndex >= infoBuyListTop + 13) {
            infoBuyListTop = infoBuySelectedIndex - 12;
        }
    }

    boolean isInfoBuyListMode() {
        return infoBuyListMode;
    }

    void setInfoBuyListMode(boolean listMode) {
        this.infoBuyListMode = listMode;
    }

    boolean isInfoBuyShowPicture() {
        return infoBuyShowPicture;
    }

    void setInfoBuyShowPicture(boolean showPicture) {
        this.infoBuyShowPicture = showPicture;
    }

    int infoBuyListTop() {
        return infoBuyListTop;
    }

    void scrollInfoBuyList(int delta, int totalEntries) {
        int maxTop = Math.max(0, totalEntries - 13);
        infoBuyListTop = Math.clamp(infoBuyListTop + delta, 0, maxTop);
    }

    void beginInfoBuyScrollHold(int delta, int totalEntries) {
        infoBuyScrollHoldTick = 0;
        scrollInfoBuyList(delta, totalEntries);
    }

    void stepInfoBuyScrollHold(int delta, int totalEntries) {
        infoBuyScrollHoldTick++;
        if (infoBuyScrollHoldTick >= 6 && infoBuyScrollHoldTick % 4 == 2) {
            scrollInfoBuyList(delta, totalEntries);
        }
    }

    void triggerInfoBuyOreShortFlash(Set<OreKind> shortOres) {
        Objects.requireNonNull(shortOres, "shortOres");
        int mask = 0;
        for (OreKind ore : shortOres) {
            mask |= oreBit(ore);
        }
        if (mask == 0) {
            clearInfoBuyOreShortFlash();
            return;
        }
        this.infoBuyOreFlashMask = mask;
        this.infoBuyOreFlashTicks = INFO_BUY_ORE_FLASH_TICKS;
    }

    void clearInfoBuyOreShortFlash() {
        this.infoBuyOreFlashMask = 0;
        this.infoBuyOreFlashTicks = 0;
    }

    int activeInfoBuyOreFlashMask() {
        return infoBuyOreFlashTicks > 0 ? infoBuyOreFlashMask : 0;
    }

    boolean isInfoBuyOreShortFlashing(int oreIndex0To5) {
        if (oreIndex0To5 < 0 || oreIndex0To5 >= 6 || infoBuyOreFlashTicks <= 0) {
            return false;
        }
        return (infoBuyOreFlashMask & (1 << oreIndex0To5)) != 0;
    }

    private static int oreBit(OreKind ore) {
        return switch (ore) {
            case DETOXIN -> 1 << 0;
            case ENERGON -> 1 << 1;
            case KREMIR -> 1 << 2;
            case LEPITIUM -> 1 << 3;
            case RAENIUM -> 1 << 4;
            case TEXON -> 1 << 5;
        };
    }

    double vecYawRadians() {
        return (vecSpinTick * Math.PI * 2.0) / 180.0;
    }

    double vecPitchRadians() {
        return 0.35 + (Math.sin((vecSpinTick * Math.PI * 2.0) / 360.0) * 0.25);
    }

    String starMapSystemId() {
        return starMapSystemId;
    }

    void setStarMapSystemId(String systemId) {
        this.starMapSystemId = Objects.requireNonNull(systemId, "systemId");
        this.starMapZoomedBodyId = "";
        this.starMapSelectedFleetIdx = 0;
    }

    void syncCoreStarMapSystem(String coreSystemId) {
        Objects.requireNonNull(coreSystemId, "coreSystemId");
        if (!coreSystemId.isBlank() && !coreSystemId.equals(lastCoreStarMapSystemId)) {
            this.lastCoreStarMapSystemId = coreSystemId;
            this.starMapSystemId = coreSystemId;
        }
    }

    void focusStarMapBattlePlanet(String coreSystemId, String zoomedPlanetId) {
        Objects.requireNonNull(coreSystemId, "coreSystemId");
        Objects.requireNonNull(zoomedPlanetId, "zoomedPlanetId");
        if (!coreSystemId.isBlank()) {
            this.lastCoreStarMapSystemId = coreSystemId;
            this.starMapSystemId = coreSystemId;
        }
        this.starMapZoomedBodyId = zoomedPlanetId;
        this.starMapSelectedFleetIdx = 0;
    }

    String starMapZoomedBodyId() {
        return starMapZoomedBodyId;
    }

    void setStarMapZoomedBodyId(String bodyId) {
        this.starMapZoomedBodyId = bodyId == null ? "" : bodyId;
        this.starMapSelectedFleetIdx = 0;
    }

    int starMapSelectedFleetIdx() {
        return starMapSelectedFleetIdx;
    }

    void setStarMapSelectedFleetIdx(int idx) {
        this.starMapSelectedFleetIdx = Math.max(0, idx);
    }

    int starMapOrbitTick() {
        return starMapOrbitTick;
    }

    boolean isCreditsSubscreenActive() {
        return creditsSubscreenActive;
    }

    void setCreditsSubscreenActive(boolean creditsSubscreenActive) {
        this.creditsSubscreenActive = creditsSubscreenActive;
    }

    boolean isSatelliteAnimActive() {
        return satelliteAnimActive;
    }

    int satelliteAnimStep() {
        return satelliteAnimTick / SATELLITE_TICKS_PER_STEP;
    }

    int satelliteAnimKind() {
        return satelliteAnimKind;
    }

    void startSatelliteLaunchOverlay(String targetBodyId) {
        startSatelliteLaunchOverlay(targetBodyId, 1);
    }

    void startSatelliteLaunchOverlay(String targetBodyId, int satelliteKind1To4) {
        this.satelliteAnimActive = true;
        this.satelliteAnimTick = 0;
        this.satelliteAnimKind = Math.clamp(satelliteKind1To4, 1, 4);
        this.satelliteTargetBodyId = Objects.requireNonNullElse(targetBodyId, "");
    }

    void deferSatelliteLoss(PendingNoticeView.CampaignAlert loss) {
        startSatelliteLaunchOverlay(loss.targetId());
        deferredLossId = loss.noticeId();
    }

    boolean defersNotice(PendingNoticeView notice) {
        return satelliteAnimActive
                && notice instanceof PendingNoticeView.CampaignAlert alert
                && deferredLossId.equals(alert.noticeId())
                && satelliteTargetBodyId.equals(alert.targetId())
                && "SATELLITE_LOST".equals(alert.kind());
    }

    void dismissSatelliteLaunchOverlay() {
        deferredLossId = "";
        this.satelliteAnimActive = false;
        this.satelliteAnimTick = 0;
        this.satelliteAnimKind = 1;
        this.satelliteTargetBodyId = "";
    }
}
