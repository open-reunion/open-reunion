package org.openreunion.desktop;

import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.VgaDac;

/** Classic {@code 320x200} indexed implementation of {@link VictoryEndingPresentation}. */
final class ClassicVictoryEndingView implements VictoryEndingPresentation {
    @Override
    public boolean rendersToIndexedCanvas() {
        return true;
    }

    @Override
    public void verifyAllResources(MediaRoleRepository repo, AdmittedMediaSet mediaSet) {
        VictoryEndingRenderer.verifyAllResources(repo, mediaSet);
    }

    @Override
    public void renderToIndexedCanvas(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            VictoryEndingUiView ui) {
        VictoryEndingRenderer.renderVictoryEnding(canvas, dac, repo, mediaSet, ui);
    }

    @Override
    public void reset() {}

    @Override
    public void dispose() {}
}
