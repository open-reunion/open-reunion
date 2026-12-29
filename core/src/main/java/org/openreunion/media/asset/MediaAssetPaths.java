package org.openreunion.media.asset;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Registry and reverse lookup over every format-typed handle in the complete admitted original-media set. */
public final class MediaAssetPaths {
    private static final List<MediaAssetPath> ALL = buildAll();
    private static final Map<String, MediaAssetPath> BY_NORMALISED_PATH = buildIndex(ALL);

    private MediaAssetPaths() {}

    /** Returns an immutable list of all 867 admitted {@link MediaAssetPath} handles with zero duplicates. */
    public static List<MediaAssetPath> allPlayableComplete() {
        return ALL;
    }

    /** Looks up a typed asset handle case-insensitively across forward slashes and backslashes. */
    public static Optional<MediaAssetPath> findByCanonicalPath(String canonicalRelativePath) {
        Objects.requireNonNull(canonicalRelativePath, "canonicalRelativePath");
        String normalised = canonicalRelativePath.replace('\\', '/').toUpperCase(Locale.ROOT);
        return Optional.ofNullable(BY_NORMALISED_PATH.get(normalised));
    }

    private static List<MediaAssetPath> buildAll() {
        var list = new ArrayList<MediaAssetPath>(867);
        list.addAll(BinaryDataAsset.all());
        list.addAll(VectorAsset.all());
        list.addAll(SurfaceMapAsset.all());
        list.addAll(RawTextTableAsset.all());
        list.addAll(TextTableAsset.all());
        list.addAll(DialogueTextAsset.all());
        list.addAll(SoundtrackModuleAsset.all());
        list.addAll(CutsceneMusicAsset.all());
        list.addAll(AdlibTrackAsset.all());
        list.addAll(UiSfxAsset.all());
        list.addAll(SpaceWarSfxAsset.all());
        list.addAll(GroundWarSfxAsset.all());
        list.addAll(CommandRoomAnimAsset.all());
        list.addAll(CutsceneAnimAsset.all());
        list.addAll(CombatAnimAsset.all());
        list.addAll(UiScreenPictureAsset.all());
        list.addAll(FacilityPictureAsset.all());
        list.addAll(InfoPictureAsset.all());
        list.addAll(AlienPictureAsset.all());
        list.addAll(DiplomacyScenePictureAsset.all());
        list.addAll(PlanetPictureAsset.all());
        list.addAll(CombatPictureAsset.all());
        list.addAll(CutsceneStillAsset.all());
        list.addAll(IntroMode12StripAsset.all());
        return List.copyOf(list);
    }

    private static Map<String, MediaAssetPath> buildIndex(List<MediaAssetPath> all) {
        var map = new HashMap<String, MediaAssetPath>(all.size() * 2);
        for (MediaAssetPath asset : all) {
            String key = asset.canonicalRelativePath().replace('\\', '/').toUpperCase(Locale.ROOT);
            MediaAssetPath previous = map.putIfAbsent(key, asset);
            if (previous != null) {
                throw new IllegalStateException(
                        "Duplicate canonical media asset path '" + key + "': " + previous + " and " + asset);
            }
        }
        return Map.copyOf(map);
    }
}
