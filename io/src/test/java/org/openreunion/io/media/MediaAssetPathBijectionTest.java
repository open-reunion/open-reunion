package org.openreunion.io.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.asset.MediaAssetPath;
import org.openreunion.media.asset.MediaAssetPaths;
import org.openreunion.media.asset.UiScreenPictureAsset;

class MediaAssetPathBijectionTest {
    @Test
    @DisplayName(
            "MediaAssetPaths.allPlayableComplete forms an exact 867-entry 1-to-1 bijection with every loaded manifest edition variant")
    void allPlayableCompleteMatchesEveryEditionVariantOneToOne() {
        MediaRecipe loaded = MediaManifestLoader.loadDefault();
        List<MediaAssetPath> all = MediaAssetPaths.allPlayableComplete();
        assertThat(all).hasSize(867);

        Set<String> handlePaths = new HashSet<>(all.size() * 2);
        for (MediaAssetPath asset : all) {
            handlePaths.add(asset.canonicalRelativePath());
        }

        List<MediaRecipe.EditionVariant> variants = loaded.editionVariants();
        assertThat(variants).hasSizeGreaterThanOrEqualTo(2);
        for (MediaRecipe.EditionVariant variant : variants) {
            Set<String> recipePaths = new HashSet<>(variant.requiredMembers().size() * 2);
            for (MediaRecipe.RequiredMember member : variant.requiredMembers()) {
                recipePaths.add(member.canonicalRelativePath());
            }
            assertThat(handlePaths)
                    .as("Bijection mismatch for edition %s", variant.editionLabel())
                    .isEqualTo(recipePaths);
        }

        assertThat(loaded.findMember(UiScreenPictureAsset.CHARSET1)).isPresent();
        assertThatThrownBy(() -> loaded.findMember((MediaAssetPath) null)).isInstanceOf(NullPointerException.class);
    }
}
