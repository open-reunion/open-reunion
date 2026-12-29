package org.openreunion.desktop;

import org.openreunion.i18n.TextCatalogue;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.session.projection.GroundCombatView.PendingGroundEncounterView;

/**
 * Swappable presentation seam owning tactical {@code GROUND_COMBAT} rendering, battle lifecycle callbacks, and arena
 * pointer interaction while keeping simulation rules and {@link GroundCombatActions} command dispatch shared.
 */
interface GroundCombatPresentation {
    /** Returns {@code true} when this view composites into the {@code 320x200} indexed canvas. */
    boolean rendersToIndexedCanvas();

    /** Synchronises view-local battle state (such as portrait playback) with the active encounter. */
    void syncBattle(PendingGroundEncounterView encounter, MediaRoleRepository repo, AdmittedMediaSet mediaSet);

    /** Advances view-local animations alongside one tactical simulation tick. */
    void onSimulationTick(PendingGroundEncounterView encounter, MediaRoleRepository repo, AdmittedMediaSet mediaSet);

    /** Composites the active tactical ground battle scene into the indexed {@code 320x200} canvas. */
    void renderToIndexedCanvas(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            CharsetGlyphSheet charset,
            PendingGroundEncounterView encounter);

    /** Translates a tactical ground combat screen hotspot click into orders, selection, or order-mode changes. */
    void handleScreenClick(
            PendingGroundEncounterView encounter,
            GroundCombatUiView ui,
            GroundCombatActions actions,
            int hotspotId,
            int activeButtons,
            int sceneX,
            int sceneY);

    /** Returns an opaque stamp that changes whenever view-owned visual animation state advances. */
    long visualStateStamp();

    /** Resets transient battle presentation state after exit, retreat, or completion. */
    void reset();

    /** Updates the localised {@link TextCatalogue} used for tactical unit cards. */
    default void setTextCatalogue(TextCatalogue textCatalogue) {}

    /** Releases any resources owned by this tactical presentation view. */
    void dispose();
}
