package org.openreunion.desktop.cutscene.classic;

import java.util.List;
import java.util.Objects;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.AnimAsset;
import org.openreunion.media.asset.PictureAsset;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;

/** Internal visual-asset lookup seam enabling pure in-memory cutscene playback tests. */
interface CutsceneAssetSource {
    IndexedPicture readIndexedPicture(PictureAsset asset);

    byte[] readCutscenePalette(PictureAsset asset);

    List<IndexedPicture> decodeAnimFrames(AnimAsset asset, boolean firstFrameComposition);

    List<IndexedPicture> decodeAnimFramesRange(
            AnimAsset asset, int startFrameInclusive, int endFrameExclusive, boolean accumulateBeforeStart);

    static CutsceneAssetSource from(MediaRoleRepository repository, AdmittedMediaSet mediaSet) {
        Objects.requireNonNull(repository, "repository");
        Objects.requireNonNull(mediaSet, "mediaSet");
        return new CutsceneAssetSource() {
            @Override
            public IndexedPicture readIndexedPicture(PictureAsset asset) {
                return repository.readIndexedPicture(mediaSet, asset);
            }

            @Override
            public byte[] readCutscenePalette(PictureAsset asset) {
                return repository.readCutscenePalette(mediaSet, asset);
            }

            @Override
            public List<IndexedPicture> decodeAnimFrames(AnimAsset asset, boolean firstFrameComposition) {
                return repository.decodeAnimFramesUncached(mediaSet, asset, firstFrameComposition);
            }

            @Override
            public List<IndexedPicture> decodeAnimFramesRange(
                    AnimAsset asset, int startFrameInclusive, int endFrameExclusive, boolean accumulateBeforeStart) {
                return repository.decodeAnimFramesRangeUncached(
                        mediaSet, asset, startFrameInclusive, endFrameExclusive, accumulateBeforeStart);
            }
        };
    }
}
