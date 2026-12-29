package org.openreunion.desktop.cutscene;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.openreunion.media.asset.MediaAssetPath;
import org.openreunion.media.asset.PictureAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;

/**
 * Complete declarative opening cutscene timeline partitioned into the {@code CREDITS} chapter and ordered {@code INTRO}
 * chapters.
 *
 * <p>Computes the canonical set of required media asset paths directly from chapter tracks and timeline events.
 */
public record OpeningTimeline(CutsceneChapter credits, List<CutsceneChapter> introChapters) {
    /** Nominal VGA Mode 13h vertical retrace period used for cutscene timing ({@code 1 / 70.086 s}). */
    public static final double RETRACE_SECONDS = 1.0 / 70.086;

    /** Validates chapter uniqueness and copies {@code introChapters} immutably. */
    public OpeningTimeline {
        Objects.requireNonNull(credits, "credits");
        Objects.requireNonNull(introChapters, "introChapters");
        introChapters = List.copyOf(introChapters);
        if (introChapters.isEmpty()) {
            throw new IllegalArgumentException("introChapters must not be empty");
        }
        var seenIds = new HashSet<String>();
        seenIds.add(credits.id());
        for (CutsceneChapter chapter : introChapters) {
            if (!seenIds.add(chapter.id())) {
                throw new IllegalArgumentException("Duplicate chapter id: " + chapter.id());
            }
        }
    }

    /** Returns the standard {@code CREDITS} followed by 11-chapter {@code INTRO} opening sequence. */
    public static OpeningTimeline standard() {
        return OpeningSequenceCatalogue.buildStandardTimeline();
    }

    /** Returns an immutable list containing {@code credits} followed by {@code introChapters} in playback order. */
    public List<CutsceneChapter> allChapters() {
        var combined = new ArrayList<CutsceneChapter>(1 + introChapters.size());
        combined.add(credits);
        combined.addAll(introChapters);
        return List.copyOf(combined);
    }

    /** Finds a chapter by exact {@code id} across both {@code credits} and {@code introChapters}. */
    public Optional<CutsceneChapter> findChapter(String id) {
        Objects.requireNonNull(id, "id");
        if (credits.id().equals(id)) {
            return Optional.of(credits);
        }
        for (CutsceneChapter chapter : introChapters) {
            if (chapter.id().equals(id)) {
                return Optional.of(chapter);
            }
        }
        return Optional.empty();
    }

    /** Returns every typed media asset handle referenced by this timeline and its overlay. */
    public Set<MediaAssetPath> requiredAssets() {
        var assets = new LinkedHashSet<MediaAssetPath>();
        assets.add(UiScreenPictureAsset.CHARSET1);
        assets.add(UiScreenPictureAsset.ICON_MAIN);
        for (CutsceneChapter chapter : allChapters()) {
            assets.add(chapter.musicTrack());
            for (TimelineEvent event : chapter.events()) {
                collectEventAssets(event, assets);
            }
        }
        return Set.copyOf(assets);
    }

    /** Returns every canonical uppercase asset path referenced by this timeline and its overlay. */
    public Set<String> requiredAssetPaths() {
        var paths = new LinkedHashSet<String>();
        for (MediaAssetPath asset : requiredAssets()) {
            paths.add(asset.canonicalRelativePath());
        }
        return Set.copyOf(paths);
    }

    private static void collectEventAssets(TimelineEvent event, Set<MediaAssetPath> assets) {
        switch (event) {
            case TimelineEvent.ShowStill still -> {
                if (still.source() instanceof TimelineEvent.ShowStill.StillSource.Picture(PictureAsset asset)) {
                    assets.add(asset);
                }
            }
            case TimelineEvent.ShowMode12Slide slide -> assets.addAll(slide.stripAssets());
            case TimelineEvent.ScrollStill scroll -> assets.add(scroll.asset());
            case TimelineEvent.PlayFlyby _ -> {
                assets.add(TimelineEvent.PlayFlyby.PLANET_ASSET);
                assets.add(TimelineEvent.PlayFlyby.SHIP_ASSET);
            }
            case TimelineEvent.PlayAnimation anim -> {
                assets.add(anim.anim());
                anim.paletteAsset().ifPresent(assets::add);
            }
            case TimelineEvent.SwitchVideoMode _ -> {}
            case TimelineEvent.Wait _ -> {}
            case TimelineEvent.WaitRetraces _ -> {}
            case TimelineEvent.PaletteFade _ -> {}
            case TimelineEvent.WhitenessRamp _ -> {}
            case TimelineEvent.CameraShake _ -> {}
        }
    }
}
