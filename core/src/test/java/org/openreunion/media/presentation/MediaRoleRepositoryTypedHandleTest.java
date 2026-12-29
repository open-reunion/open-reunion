package org.openreunion.media.presentation;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.asset.AdlibTrackAsset;
import org.openreunion.media.asset.CutsceneAnimAsset;
import org.openreunion.media.asset.CutsceneStillAsset;
import org.openreunion.media.asset.RawTextTableAsset;
import org.openreunion.media.asset.SoundtrackModuleAsset;
import org.openreunion.media.asset.SurfaceMapAsset;
import org.openreunion.media.asset.TextTableAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.asset.UiSfxAsset;
import org.openreunion.media.asset.VectorAsset;

class MediaRoleRepositoryTypedHandleTest {
    @Test
    @DisplayName("Typed MediaRoleRepository overloads reject null asset handles")
    void typedOverloadsRejectNullHandles() {
        var repo = new MediaRoleRepository();
        var emptySet = new AdmittedMediaSet("synthetic-test", 1, "synthetic-edition", Path.of("."), Map.of(), 1);
        var syntheticRecipe = new MediaRecipe(
                "synthetic-test",
                1,
                "synthetic-edition",
                4,
                List.of(new MediaRecipe.RequiredMember(
                        "font.charset-one",
                        UiScreenPictureAsset.CHARSET1.canonicalRelativePath(),
                        1L,
                        "0".repeat(64))));

        assertThatThrownBy(() -> repo.readIndexedPicture(emptySet, (UiScreenPictureAsset) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repo.readAnimFrames(emptySet, (CutsceneAnimAsset) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repo.readAnimFramesFirstFrame(emptySet, (CutsceneAnimAsset) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repo.decodeAnimFramesUncached(emptySet, (CutsceneAnimAsset) null, false))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repo.decodeAnimFramesRangeUncached(emptySet, (CutsceneAnimAsset) null, 0, 1, false))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repo.readCutscenePalette(emptySet, (CutsceneStillAsset) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repo.prepareSfxClip(emptySet, (UiSfxAsset) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repo.openMusicTrack(emptySet, (SoundtrackModuleAsset) null, 44_100))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repo.readModModule(emptySet, (SoundtrackModuleAsset) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repo.openAdlibMusicTrack(emptySet, (AdlibTrackAsset) null, 44_100))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repo.readAdlibTune(emptySet, (AdlibTrackAsset) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repo.prepareVecModel(emptySet, (VectorAsset) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repo.prepareInfoBuyModel(emptySet, (VectorAsset) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repo.readRawSlots(emptySet, (RawTextTableAsset) null, 20))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repo.readSurfaceMap(emptySet, (SurfaceMapAsset) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> repo.readTextLines(emptySet, (TextTableAsset) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> emptySet.findMember((UiScreenPictureAsset) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> syntheticRecipe.findMember((UiScreenPictureAsset) null))
                .isInstanceOf(NullPointerException.class);
    }
}
