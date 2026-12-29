package org.openreunion.media.presentation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.AdmittedMember;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.media.admission.MediaVerificationException;
import org.openreunion.media.asset.AdlibTrackAsset;
import org.openreunion.media.asset.AnimAsset;
import org.openreunion.media.asset.BinaryDataAsset;
import org.openreunion.media.asset.CombatPictureAsset;
import org.openreunion.media.asset.CutsceneMusicAsset;
import org.openreunion.media.asset.ModuleMusicAsset;
import org.openreunion.media.asset.PictureAsset;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.asset.RawTextTableAsset;
import org.openreunion.media.asset.SfxAsset;
import org.openreunion.media.asset.SurfaceMapAsset;
import org.openreunion.media.asset.TransformedTextAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.asset.VectorAsset;
import org.openreunion.media.format.adlib.AdlibFormatException;
import org.openreunion.media.format.adlib.AdlibMusicPlayer;
import org.openreunion.media.format.adlib.AdlibTune;
import org.openreunion.media.format.adlib.AdlibTuneDecoder;
import org.openreunion.media.format.icon.IconAllDecoder;
import org.openreunion.media.format.icon.IconAllFormatException;
import org.openreunion.media.format.icon.IconSprite;
import org.openreunion.media.format.map.MapDecoder;
import org.openreunion.media.format.map.MapFormatException;
import org.openreunion.media.format.map.SurfaceMap;
import org.openreunion.media.format.mod.ModDecoder;
import org.openreunion.media.format.mod.ModFormatException;
import org.openreunion.media.format.mod.ModModule;
import org.openreunion.media.format.mod.ProTrackerMixer;
import org.openreunion.media.format.pic.PicDecoder;
import org.openreunion.media.format.pic.PicFormatException;
import org.openreunion.media.format.pic.PicImage;
import org.openreunion.media.format.pic.SpidyAnimDecoder;
import org.openreunion.media.format.smp.SmpClip;
import org.openreunion.media.format.smp.SmpDecoder;
import org.openreunion.media.format.smp.SmpFormatException;
import org.openreunion.media.format.text.RawTextSlots;
import org.openreunion.media.format.text.TextFormatException;
import org.openreunion.media.format.text.TextTransform;
import org.openreunion.media.format.vec.VecDecoder;
import org.openreunion.media.format.vec.VecFormatException;
import org.openreunion.media.format.vec.VecModel;

/**
 * Bounded CPU decoding and role-preparation repository separating raw indexed image decoding from consumer-specific
 * palette, mask, and crop composition.
 *
 * <p>Decodes retained session bytes on demand, preserves immutable raw indices for independent repalettisation, and
 * consumes zero gameplay RNG.
 */
public final class MediaRoleRepository {
    private static final int DEFAULT_MAX_ENTRIES = 128;
    private static final String CHARSET_ROLE_ID = "font.charset-one";
    private static final String INTRO2_MOD_PATH = CutsceneMusicAsset.INTRO_2.canonicalRelativePath();
    private static final String INTRO2_MOD_SHA256 = "ec38705500e53d583d3e5d6d5d2081f5155ee9791361885141bd4484a8de6879";
    /** Known trailing sample-byte deficit in the canonical admitted {@code INTRO/INTRO2.MOD} asset. */
    public static final int INTRO2_MOD_FINAL_SAMPLE_DEFICIT_BYTES = 202;

    private final Map<DecodedCacheKey, PicImage> decodedCache;
    private final Map<String, PreparedSurfaceMap> mapCache;
    private final Map<String, List<String>> textCache;
    private final Map<String, IndexedPicture> indexedPictureCache;
    private final Map<String, List<IndexedIcon>> toolbarIconCache;
    private final Map<String, CharsetGlyphSheet> glyphSheetCache;
    private final Map<String, List<IndexedPicture>> animFrameCache;
    private final Map<String, WarAnimScriptTable> warAnimDefCache;
    private final Map<String, List<RawCommanderBio>> commanderBioCache;
    private final Map<String, List<String>> rawSlotsCache;
    private final Map<String, PreparedSfxClip> smpCache;
    private final Map<String, ModModule> modCache;
    private final Map<String, AdlibTune> adlibCache;
    private final Map<String, PreparedVecModel> vecCache;
    private final Map<String, byte[]> cutscenePaletteCache;
    private final Map<String, PicMask> picMaskCache;
    private long mapCacheHits;
    private long textCacheHits;
    private long smpCacheHits;
    private long smpCacheMisses;
    private long modCacheHits;
    private long modCacheMisses;
    private long adlibCacheHits;
    private long adlibCacheMisses;
    private long vecCacheHits;
    private long vecCacheMisses;

    private record DecodedCacheKey(String sourceSha256, String decoderId, int decoderRevision) {}

    /** Creates a repository with default bounded capacity. */
    public MediaRoleRepository() {
        this(DEFAULT_MAX_ENTRIES);
    }

    /** Creates a repository caching up to {@code maxEntries} decoded and prepared entries using LRU eviction. */
    public MediaRoleRepository(int maxEntries) {
        if (maxEntries < 1) {
            throw new IllegalArgumentException("maxEntries must be positive: " + maxEntries);
        }
        this.decodedCache = boundedLruMap(maxEntries);
        this.mapCache = boundedLruMap(maxEntries);
        this.textCache = boundedLruMap(maxEntries);
        this.indexedPictureCache = boundedLruMap(maxEntries);
        this.toolbarIconCache = boundedLruMap(16);
        this.glyphSheetCache = boundedLruMap(16);
        this.animFrameCache = boundedLruMap(64);
        this.warAnimDefCache = boundedLruMap(4);
        this.commanderBioCache = boundedLruMap(8);
        this.rawSlotsCache = boundedLruMap(16);
        this.smpCache = boundedLruMap(Math.min(maxEntries, 96));
        this.modCache = boundedLruMap(Math.min(maxEntries, 16));
        this.adlibCache = boundedLruMap(Math.min(maxEntries, 16));
        this.vecCache = boundedLruMap(Math.min(maxEntries, 36));
        this.cutscenePaletteCache = boundedLruMap(32);
        this.picMaskCache = boundedLruMap(8);
    }

    /** Decodes and caches a raw indexed {@link IndexedPicture} from {@code asset}, stripping even-stride pad. */
    public IndexedPicture readIndexedPicture(AdmittedMediaSet mediaSet, PictureAsset asset) {
        Objects.requireNonNull(asset, "asset");
        return readIndexedPicture(mediaSet, asset.canonicalRelativePath());
    }

    /** Decodes and caches a raw indexed {@link IndexedPicture} from {@code relativePath}, stripping even-stride pad. */
    private synchronized IndexedPicture readIndexedPicture(AdmittedMediaSet mediaSet, String relativePath) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        Objects.requireNonNull(relativePath, "relativePath");
        AdmittedMember member = requireMemberPath(mediaSet, "picture.indexed", relativePath);
        String key = member.sha256() + ":" + member.canonicalRelativePath();
        IndexedPicture cached = indexedPictureCache.get(key);
        if (cached != null) {
            return cached;
        }
        PicImage pic = decodePicMember(mediaSet, member);
        byte[] visible = extractVisibleIndices(pic);
        var indexed = new IndexedPicture(pic.width(), pic.height(), visible, pic.paletteBytes(), member.sha256());
        indexedPictureCache.put(key, indexed);
        return indexed;
    }

    /**
     * Decodes all 68 {@code ICON/ICON.ALL} toolbar sprites cropped strictly to {@code 39x24} with {@code (raw + 2) &
     * 0xFF} index transformation ({@code 255 -> 0x01}, {@code 0..31 -> 0x02..0x21}).
     */
    public synchronized List<IndexedIcon> readToolbarIcons(AdmittedMediaSet mediaSet) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        AdmittedMember iconMember = requireMemberPath(
                mediaSet, "sprite.toolbar-icons", BinaryDataAsset.TOOLBAR_ICONS.canonicalRelativePath());
        String cacheKey = iconMember.sha256();
        List<IndexedIcon> cached = toolbarIconCache.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        byte[] iconBytes = MediaAdmission.readVerifiedBytes(mediaSet, iconMember);
        List<IconSprite> sprites;
        try {
            sprites = IconAllDecoder.decodeAll(iconBytes);
        } catch (IconAllFormatException ex) {
            throw formatInvalid(mediaSet, iconMember, ex);
        }
        var cropped = new ArrayList<IndexedIcon>(sprites.size());
        for (int i = 0; i < sprites.size(); i++) {
            IconSprite sprite = sprites.get(i);
            byte[] dst = new byte[IndexedIcon.PIXEL_COUNT];
            for (int row = 0; row < IndexedIcon.HEIGHT; row++) {
                for (int col = 0; col < IndexedIcon.WIDTH; col++) {
                    dst[(row * IndexedIcon.WIDTH) + col] = (byte) ((sprite.indexAt(col, row) + 2) & 0xFF);
                }
            }
            cropped.add(new IndexedIcon(i, dst));
        }
        List<IndexedIcon> immutable = List.copyOf(cropped);
        toolbarIconCache.put(cacheKey, immutable);
        return immutable;
    }

    /** Decodes {@code GRAFIKA/CHARSET1.PIC} preserving raw {@code {0, 1, 2}} indices for live DAC recolouring. */
    public synchronized CharsetGlyphSheet readCharsetSheet(AdmittedMediaSet mediaSet) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        boolean compactCdLayout = MediaRecipe.ENGLISH_CD_EDITION.equals(mediaSet.editionLabel());
        AdmittedMember member =
                requireMemberPath(mediaSet, CHARSET_ROLE_ID, UiScreenPictureAsset.CHARSET1.canonicalRelativePath());
        String key = compactCdLayout + ":" + member.sha256();
        CharsetGlyphSheet cached = glyphSheetCache.get(key);
        if (cached != null) {
            return cached;
        }
        IndexedPicture rawPic = readIndexedPicture(mediaSet, UiScreenPictureAsset.CHARSET1);
        if (rawPic.width() != CharsetGlyphSheet.SHEET_WIDTH || rawPic.height() != CharsetGlyphSheet.SHEET_HEIGHT) {
            throw new MediaVerificationException(new MediaRejection(
                    MediaRejectionReason.MEMBER_SIZE_MISMATCH,
                    CHARSET_ROLE_ID,
                    member.canonicalRelativePath(),
                    mediaSet.recipeId(),
                    mediaSet.recipeRevision(),
                    "Expected 320x32 CHARSET1.PIC, got " + rawPic.width() + "x" + rawPic.height()));
        }
        var sheet = new CharsetGlyphSheet(compactCdLayout, rawPic.visibleIndices(), member.sha256());
        glyphSheetCache.put(key, sheet);
        return sheet;
    }

    /** Decodes a multi-frame {@code SpidyAnim} stream using previous-frame delta composition. */
    public List<IndexedPicture> readAnimFrames(AdmittedMediaSet mediaSet, AnimAsset asset) {
        Objects.requireNonNull(asset, "asset");
        return readAnimFrames(mediaSet, asset.canonicalRelativePath(), false);
    }

    /** Decodes a multi-frame {@code SpidyAnim} stream using fixed first-frame delta composition. */
    public List<IndexedPicture> readAnimFramesFirstFrame(AdmittedMediaSet mediaSet, AnimAsset asset) {
        Objects.requireNonNull(asset, "asset");
        return readAnimFrames(mediaSet, asset.canonicalRelativePath(), true);
    }

    private synchronized List<IndexedPicture> readAnimFrames(
            AdmittedMediaSet mediaSet, String relativePath, boolean firstFrameComposition) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        Objects.requireNonNull(relativePath, "relativePath");
        AdmittedMember member = requireMemberPath(mediaSet, "anim.spidy", relativePath);
        String key =
                (firstFrameComposition ? "first:" : "prev:") + member.sha256() + ":" + member.canonicalRelativePath();
        List<IndexedPicture> cached = animFrameCache.get(key);
        if (cached != null) {
            return cached;
        }
        byte[] bytes = MediaAdmission.readVerifiedBytes(mediaSet, member);
        List<SpidyAnimDecoder.Frame> decodedFrames;
        try {
            decodedFrames = firstFrameComposition
                    ? SpidyAnimDecoder.decodeFirstFrame(bytes)
                    : SpidyAnimDecoder.decodePreviousFrame(bytes);
        } catch (PicFormatException ex) {
            throw formatInvalid(mediaSet, member, ex);
        }
        List<IndexedPicture> result = toAnimPictures(member, decodedFrames);
        animFrameCache.put(key, result);
        return result;
    }

    /**
     * Decodes a multi-frame {@code SpidyAnim} stream without reading from or storing into the bounded animation cache.
     *
     * <p>Use for one-shot cutscene animations so decoded frames can be released immediately after playback.
     */
    public List<IndexedPicture> decodeAnimFramesUncached(
            AdmittedMediaSet mediaSet, AnimAsset asset, boolean firstFrameComposition) {
        Objects.requireNonNull(asset, "asset");
        return decodeAnimFramesUncached(mediaSet, asset.canonicalRelativePath(), firstFrameComposition);
    }

    /**
     * Decodes a multi-frame {@code SpidyAnim} stream without reading from or storing into the bounded animation cache.
     *
     * <p>Use for one-shot cutscene animations so decoded frames can be released immediately after playback.
     */
    private List<IndexedPicture> decodeAnimFramesUncached(
            AdmittedMediaSet mediaSet, String relativePath, boolean firstFrameComposition) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        Objects.requireNonNull(relativePath, "relativePath");
        AdmittedMember member = requireMemberPath(mediaSet, "anim.spidy", relativePath);
        byte[] bytes = MediaAdmission.readVerifiedBytes(mediaSet, member);
        List<SpidyAnimDecoder.Frame> decodedFrames;
        try {
            decodedFrames = firstFrameComposition
                    ? SpidyAnimDecoder.decodeFirstFrame(bytes)
                    : SpidyAnimDecoder.decodePreviousFrame(bytes);
        } catch (PicFormatException ex) {
            throw formatInvalid(mediaSet, member, ex);
        }
        return toAnimPictures(member, decodedFrames);
    }

    /**
     * Decodes a half-open previous-frame {@code SpidyAnim} range {@code [startFrameInclusive, endFrameExclusive)}
     * without retaining frames outside that range or caching the result.
     */
    public List<IndexedPicture> decodeAnimFramesRangeUncached(
            AdmittedMediaSet mediaSet,
            AnimAsset asset,
            int startFrameInclusive,
            int endFrameExclusive,
            boolean accumulateBeforeStart) {
        Objects.requireNonNull(asset, "asset");
        return decodeAnimFramesRangeUncached(
                mediaSet, asset.canonicalRelativePath(), startFrameInclusive, endFrameExclusive, accumulateBeforeStart);
    }

    /**
     * Decodes a half-open previous-frame {@code SpidyAnim} range {@code [startFrameInclusive, endFrameExclusive)}
     * without retaining frames outside that range or caching the result.
     */
    private List<IndexedPicture> decodeAnimFramesRangeUncached(
            AdmittedMediaSet mediaSet,
            String relativePath,
            int startFrameInclusive,
            int endFrameExclusive,
            boolean accumulateBeforeStart) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        Objects.requireNonNull(relativePath, "relativePath");
        AdmittedMember member = requireMemberPath(mediaSet, "anim.spidy", relativePath);
        byte[] bytes = MediaAdmission.readVerifiedBytes(mediaSet, member);
        List<SpidyAnimDecoder.Frame> decodedFrames;
        try {
            decodedFrames = SpidyAnimDecoder.decodePreviousFrameSubrange(
                    bytes, startFrameInclusive, endFrameExclusive, accumulateBeforeStart);
        } catch (PicFormatException ex) {
            throw formatInvalid(mediaSet, member, ex);
        }
        return toAnimPictures(member, decodedFrames);
    }

    /**
     * Reads a 768-byte cutscene palette from either a raw 8-bit palette file or a {@code SpidyGfx} picture trailer and
     * converts it to 6-bit VGA DAC values ({@code 0..63}).
     */
    public byte[] readCutscenePalette(AdmittedMediaSet mediaSet, PictureAsset asset) {
        Objects.requireNonNull(asset, "asset");
        return readCutscenePalette(mediaSet, asset.canonicalRelativePath());
    }

    /**
     * Reads a 768-byte cutscene palette from either a raw 8-bit palette file or a {@code SpidyGfx} picture trailer and
     * converts it to 6-bit VGA DAC values ({@code 0..63}).
     */
    private synchronized byte[] readCutscenePalette(AdmittedMediaSet mediaSet, String relativePath) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        Objects.requireNonNull(relativePath, "relativePath");
        AdmittedMember member = requireMemberPath(mediaSet, "picture.indexed", relativePath);
        String key = member.sha256() + ":" + member.canonicalRelativePath();
        byte[] cached = cutscenePaletteCache.get(key);
        if (cached != null) {
            return cached.clone();
        }
        byte[] rawPalette;
        if (member.sizeBytes() == IndexedPicture.PALETTE_BYTES) {
            rawPalette = MediaAdmission.readVerifiedBytes(mediaSet, member);
            if (rawPalette.length != IndexedPicture.PALETTE_BYTES) {
                throw formatInvalid(
                        mediaSet,
                        member,
                        new PicFormatException(
                                rawPalette.length,
                                "Cutscene raw palette length must be 768 bytes: " + rawPalette.length));
            }
        } else {
            rawPalette = decodePicMember(mediaSet, member).paletteBytes();
        }
        var sixBit = new byte[IndexedPicture.PALETTE_BYTES];
        for (int i = 0; i < IndexedPicture.PALETTE_BYTES; i++) {
            sixBit[i] = (byte) (Byte.toUnsignedInt(rawPalette[i]) >>> 2);
        }
        cutscenePaletteCache.put(key, sixBit);
        return sixBit.clone();
    }

    /** Extracts and caches the left-pane circular radar cutout mask from {@code WAR/SPWAR.PIC}. */
    public synchronized PicMask readSpaceCombatRadarMask(AdmittedMediaSet mediaSet) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        IndexedPicture spwar = readIndexedPicture(mediaSet, CombatPictureAsset.SPWAR);
        String key = "radar:" + spwar.sourceSha256();
        PicMask cached = picMaskCache.get(key);
        if (cached != null) {
            return cached;
        }
        PicMask extracted = PicMaskExtractor.extractSpaceCombatRadar(spwar);
        picMaskCache.put(key, extracted);
        return extracted;
    }

    /** Extracts and caches the seven-pane cockpit windscreen cutout mask from {@code PLANETS/MUSZI.PIC}. */
    public synchronized PicMask readCockpitWindscreenMask(AdmittedMediaSet mediaSet) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        IndexedPicture muszi = readIndexedPicture(mediaSet, PlanetPictureAsset.COCKPIT_FRAME);
        String key = "windscreen:" + muszi.sourceSha256();
        PicMask cached = picMaskCache.get(key);
        if (cached != null) {
            return cached;
        }
        PicMask extracted = PicMaskExtractor.extractCockpitWindscreen(muszi);
        picMaskCache.put(key, extracted);
        return extracted;
    }

    private static List<IndexedPicture> toAnimPictures(
            AdmittedMember member, List<SpidyAnimDecoder.Frame> decodedFrames) {
        byte[] emptyPalette = new byte[IndexedPicture.PALETTE_BYTES];
        var pictures = new ArrayList<IndexedPicture>(decodedFrames.size());
        for (SpidyAnimDecoder.Frame frame : decodedFrames) {
            pictures.add(
                    new IndexedPicture(frame.width(), frame.height(), frame.indices(), emptyPalette, member.sha256()));
        }
        return List.copyOf(pictures);
    }

    /** Parses and caches the 25-script war cinema table from {@code WAR/ANIM/ANIM.DEF}. */
    public synchronized WarAnimScriptTable readWarAnimDef(AdmittedMediaSet mediaSet) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        AdmittedMember member = requireMemberPath(
                mediaSet, "table.war-anim-def", BinaryDataAsset.WAR_ANIM_SCRIPTS.canonicalRelativePath());
        String key = member.sha256() + ":" + member.canonicalRelativePath();
        WarAnimScriptTable cached = warAnimDefCache.get(key);
        if (cached != null) {
            return cached;
        }
        byte[] bytes = MediaAdmission.readVerifiedBytes(mediaSet, member);
        WarAnimScriptTable parsed;
        try {
            parsed = WarAnimScriptTable.parse(bytes);
        } catch (IllegalArgumentException ex) {
            throw formatInvalid(mediaSet, member, ex);
        }
        warAnimDefCache.put(key, parsed);
        return parsed;
    }

    /** Decodes and caches an immutable {@link PreparedSfxClip} sound effect from {@code asset}. */
    public PreparedSfxClip prepareSfxClip(AdmittedMediaSet mediaSet, SfxAsset asset) {
        Objects.requireNonNull(asset, "asset");
        return prepareSfxClip(mediaSet, asset.canonicalRelativePath());
    }

    /** Decodes and caches an immutable {@link PreparedSfxClip} sound effect from {@code relativePath}. */
    private synchronized PreparedSfxClip prepareSfxClip(AdmittedMediaSet mediaSet, String relativePath) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        Objects.requireNonNull(relativePath, "relativePath");
        AdmittedMember member = requireMemberPath(mediaSet, "audio.sfx", relativePath);
        String key = member.sha256() + ":" + SmpDecoder.DECODER_ID + ":" + SmpDecoder.DECODER_REVISION;
        PreparedSfxClip cached = smpCache.get(key);
        if (cached != null) {
            smpCacheHits++;
            return cached;
        }
        smpCacheMisses++;
        byte[] bytes = MediaAdmission.readVerifiedBytes(mediaSet, member);
        SmpClip clip;
        try {
            clip = SmpDecoder.decode(bytes);
        } catch (SmpFormatException ex) {
            throw formatInvalid(mediaSet, member, ex);
        }
        var prepared = new PreparedSfxClip(clip.sampleRateHz(), clip.unsignedSamples());
        smpCache.put(key, prepared);
        return prepared;
    }

    ModModule readModModule(AdmittedMediaSet mediaSet, ModuleMusicAsset asset) {
        Objects.requireNonNull(asset, "asset");
        return readModModule(mediaSet, asset.canonicalRelativePath());
    }

    private synchronized ModModule readModModule(AdmittedMediaSet mediaSet, String relativePath) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        Objects.requireNonNull(relativePath, "relativePath");
        AdmittedMember member = requireMemberPath(mediaSet, "audio.music", relativePath);
        String key = member.sha256() + ":" + ModDecoder.DECODER_ID + ":" + ModDecoder.DECODER_REVISION;
        ModModule cached = modCache.get(key);
        if (cached != null) {
            modCacheHits++;
            return cached;
        }
        modCacheMisses++;
        byte[] bytes = MediaAdmission.readVerifiedBytes(mediaSet, member);
        ModModule module;
        try {
            if (INTRO2_MOD_PATH.equals(member.canonicalRelativePath()) && INTRO2_MOD_SHA256.equals(member.sha256())) {
                module = ModDecoder.decodeWithFinalSampleDeficit(bytes, INTRO2_MOD_FINAL_SAMPLE_DEFICIT_BYTES);
            } else {
                module = ModDecoder.decode(bytes);
            }
        } catch (ModFormatException ex) {
            throw formatInvalid(mediaSet, member, ex);
        }
        modCache.put(key, module);
        return module;
    }

    /**
     * Opens a fresh stateful streaming {@link StreamingMusicTrack} over an admitted module at
     * {@code outputSampleRateHz}.
     */
    public StreamingMusicTrack openMusicTrack(
            AdmittedMediaSet mediaSet, ModuleMusicAsset asset, int outputSampleRateHz) {
        Objects.requireNonNull(asset, "asset");
        return openMusicTrack(mediaSet, asset.canonicalRelativePath(), outputSampleRateHz);
    }

    /**
     * Opens a fresh stateful streaming {@link StreamingMusicTrack} over an admitted module at
     * {@code outputSampleRateHz}.
     */
    private StreamingMusicTrack openMusicTrack(AdmittedMediaSet mediaSet, String relativePath, int outputSampleRateHz) {
        return new StreamingMusicTrack(new ProTrackerMixer(readModModule(mediaSet, relativePath), outputSampleRateHz));
    }

    AdlibTune readAdlibTune(AdmittedMediaSet mediaSet, AdlibTrackAsset asset) {
        Objects.requireNonNull(asset, "asset");
        return readAdlibTune(mediaSet, asset.canonicalRelativePath());
    }

    private synchronized AdlibTune readAdlibTune(AdmittedMediaSet mediaSet, String relativePath) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        Objects.requireNonNull(relativePath, "relativePath");
        AdmittedMember member = requireMemberPath(mediaSet, "audio.adlib", relativePath);
        String key = member.sha256() + ":" + AdlibTuneDecoder.DECODER_ID + ":" + AdlibTuneDecoder.DECODER_REVISION;
        AdlibTune cached = adlibCache.get(key);
        if (cached != null) {
            adlibCacheHits++;
            return cached;
        }
        adlibCacheMisses++;
        byte[] bytes = MediaAdmission.readVerifiedBytes(mediaSet, member);
        AdlibTune tune;
        try {
            tune = AdlibTuneDecoder.decode(bytes);
        } catch (AdlibFormatException ex) {
            throw formatInvalid(mediaSet, member, ex);
        }
        adlibCache.put(key, tune);
        return tune;
    }

    /**
     * Opens a fresh stateful streaming {@link StreamingMusicTrack} over an admitted AdLib FM tune at
     * {@code outputSampleRateHz}.
     */
    public StreamingMusicTrack openAdlibMusicTrack(
            AdmittedMediaSet mediaSet, AdlibTrackAsset asset, int outputSampleRateHz) {
        Objects.requireNonNull(asset, "asset");
        return openAdlibMusicTrack(mediaSet, asset.canonicalRelativePath(), outputSampleRateHz);
    }

    /**
     * Opens a fresh stateful streaming {@link StreamingMusicTrack} over an admitted AdLib FM tune at
     * {@code outputSampleRateHz}.
     */
    private StreamingMusicTrack openAdlibMusicTrack(
            AdmittedMediaSet mediaSet, String relativePath, int outputSampleRateHz) {
        return new StreamingMusicTrack(new AdlibMusicPlayer(readAdlibTune(mediaSet, relativePath), outputSampleRateHz));
    }

    /** Prepares polygon geometry for Info-Buy without requiring polygon data for wireframe consumers. */
    public PreparedVecModel prepareInfoBuyModel(AdmittedMediaSet mediaSet, VectorAsset asset) {
        Objects.requireNonNull(asset, "asset");
        return prepareInfoBuyModel(mediaSet, asset.canonicalRelativePath());
    }

    /** Prepares polygon geometry for Info-Buy without requiring polygon data for wireframe consumers. */
    private PreparedVecModel prepareInfoBuyModel(AdmittedMediaSet mediaSet, String relativePath) {
        PreparedVecModel model = prepareVecModel(mediaSet, relativePath);
        try {
            model.solidParts();
        } catch (IllegalArgumentException ex) {
            throw formatInvalid(mediaSet, requireMemberPath(mediaSet, "vec.model", relativePath), ex);
        }
        return model;
    }

    /** Decodes and caches an immutable 3D {@link PreparedVecModel} from {@code asset}. */
    public PreparedVecModel prepareVecModel(AdmittedMediaSet mediaSet, VectorAsset asset) {
        Objects.requireNonNull(asset, "asset");
        return prepareVecModel(mediaSet, asset.canonicalRelativePath());
    }

    /** Decodes and caches an immutable 3D {@link PreparedVecModel} from {@code relativePath}. */
    private synchronized PreparedVecModel prepareVecModel(AdmittedMediaSet mediaSet, String relativePath) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        Objects.requireNonNull(relativePath, "relativePath");
        AdmittedMember member = requireMemberPath(mediaSet, "vec.model", relativePath);
        String key = member.sha256() + ":" + VecDecoder.DECODER_ID + ":" + VecDecoder.DECODER_REVISION;
        PreparedVecModel cached = vecCache.get(key);
        if (cached != null) {
            vecCacheHits++;
            return cached;
        }
        vecCacheMisses++;
        byte[] bytes = MediaAdmission.readVerifiedBytes(mediaSet, member);
        VecModel model;
        try {
            model = VecDecoder.decode(bytes);
        } catch (VecFormatException ex) {
            throw formatInvalid(mediaSet, member, ex);
        }
        var prepared = new PreparedVecModel(model);
        vecCache.put(key, prepared);
        return prepared;
    }

    /** Reads all 12 commander bio records from {@code TEXT/SZ_FACE.RAW} via {@link RawTextSlots}. */
    public synchronized List<RawCommanderBio> readCommanderBios(AdmittedMediaSet mediaSet) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        AdmittedMember member =
                requireMemberPath(mediaSet, "text.raw-faces", RawTextTableAsset.COMMANDER_BIOS.canonicalRelativePath());
        String key = member.sha256();
        List<RawCommanderBio> cached = commanderBioCache.get(key);
        if (cached != null) {
            return cached;
        }
        byte[] bytes = MediaAdmission.readVerifiedBytes(mediaSet, member);
        List<List<String>> rows;
        try {
            rows = RawTextSlots.decodeMixedRecordFields(bytes, 40, 81, 40);
        } catch (TextFormatException ex) {
            throw formatInvalid(mediaSet, member, ex);
        }
        var bios = new ArrayList<RawCommanderBio>(rows.size());
        for (List<String> fields : rows) {
            bios.add(new RawCommanderBio(fields.get(0), fields.get(1), fields.get(2)));
        }
        List<RawCommanderBio> result = List.copyOf(bios);
        commanderBioCache.put(key, result);
        return result;
    }

    /** Reads fixed-stride ASCII strings from a {@code TEXT/*.RAW} table with {@code capacity} bytes per string. */
    public List<String> readRawSlots(AdmittedMediaSet mediaSet, RawTextTableAsset asset, int capacity) {
        Objects.requireNonNull(asset, "asset");
        return readRawSlots(mediaSet, asset.canonicalRelativePath(), capacity);
    }

    /** Reads fixed-stride ASCII strings from a {@code TEXT/*.RAW} table with {@code capacity} bytes per string. */
    private synchronized List<String> readRawSlots(AdmittedMediaSet mediaSet, String relativePath, int capacity) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        Objects.requireNonNull(relativePath, "relativePath");
        AdmittedMember member = requireMemberPath(mediaSet, "text.raw-slots", relativePath);
        String key = member.sha256() + ":" + capacity;
        List<String> cached = rawSlotsCache.get(key);
        if (cached != null) {
            return cached;
        }
        byte[] bytes = MediaAdmission.readVerifiedBytes(mediaSet, member);
        RawTextSlots slots;
        try {
            slots = RawTextSlots.decode(bytes, capacity);
        } catch (TextFormatException ex) {
            throw formatInvalid(mediaSet, member, ex);
        }
        var out = new ArrayList<String>(slots.slotCount());
        for (int i = 0; i < slots.slotCount(); i++) {
            out.add(slots.contentAscii(i));
        }
        List<String> result = List.copyOf(out);
        rawSlotsCache.put(key, result);
        return result;
    }

    /**
     * Reads and validates a planetary surface {@code .MAP} grid through the presentation boundary, with LRU caching.
     */
    public PreparedSurfaceMap readSurfaceMap(AdmittedMediaSet mediaSet, SurfaceMapAsset asset) {
        Objects.requireNonNull(asset, "asset");
        return readSurfaceMap(mediaSet, asset.canonicalRelativePath());
    }

    /**
     * Reads and validates a planetary surface {@code .MAP} grid through the presentation boundary, with LRU caching.
     */
    private synchronized PreparedSurfaceMap readSurfaceMap(AdmittedMediaSet mediaSet, String relativePath) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        Objects.requireNonNull(relativePath, "relativePath");
        AdmittedMember member = requireMemberPath(mediaSet, "map.surface", relativePath);
        String cacheKey = member.sha256() + ":" + member.canonicalRelativePath();
        PreparedSurfaceMap cached = mapCache.get(cacheKey);
        if (cached != null) {
            mapCacheHits++;
            return cached;
        }
        byte[] bytes = MediaAdmission.readVerifiedBytes(mediaSet, member);
        try {
            SurfaceMap map = MapDecoder.decode(bytes);
            var prepared = new PreparedSurfaceMap(map.width(), map.height(), map.tiles());
            mapCache.put(cacheKey, prepared);
            return prepared;
        } catch (MapFormatException ex) {
            throw formatInvalid(mediaSet, member, ex);
        }
    }

    /**
     * Reads and decodes a transformed {@code TEXT/*} resource into lines through the presentation boundary, with LRU
     * caching.
     */
    public List<String> readTextLines(AdmittedMediaSet mediaSet, TransformedTextAsset asset) {
        Objects.requireNonNull(asset, "asset");
        return readTextLines(mediaSet, asset.canonicalRelativePath());
    }

    /**
     * Reads and decodes a transformed {@code TEXT/*} resource into lines through the presentation boundary, with LRU
     * caching.
     */
    private synchronized List<String> readTextLines(AdmittedMediaSet mediaSet, String relativePath) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        Objects.requireNonNull(relativePath, "relativePath");
        AdmittedMember member = requireMemberPath(mediaSet, "text.resource", relativePath);
        String cacheKey = member.sha256() + ":" + member.canonicalRelativePath();
        List<String> cached = textCache.get(cacheKey);
        if (cached != null) {
            textCacheHits++;
            return cached;
        }
        byte[] bytes = MediaAdmission.readVerifiedBytes(mediaSet, member);
        try {
            List<String> decoded = List.copyOf(TextTransform.decodeLines(bytes));
            textCache.put(cacheKey, decoded);
            return decoded;
        } catch (TextFormatException ex) {
            throw formatInvalid(mediaSet, member, ex);
        }
    }

    private PicImage decodePicMember(AdmittedMediaSet mediaSet, AdmittedMember member) {
        var key = new DecodedCacheKey(member.sha256(), PicDecoder.DECODER_ID, PicDecoder.DECODER_REVISION);
        PicImage cached = decodedCache.get(key);
        if (cached != null) {
            return cached;
        }
        byte[] verifiedBytes = MediaAdmission.readVerifiedBytes(mediaSet, member);
        PicImage decoded;
        try {
            decoded = PicDecoder.decode(verifiedBytes);
        } catch (PicFormatException ex) {
            throw formatInvalid(mediaSet, member, ex);
        }
        decodedCache.put(key, decoded);
        return decoded;
    }

    private static byte[] extractVisibleIndices(PicImage pic) {
        int width = pic.width();
        int height = pic.height();
        byte[] stored = pic.storedIndices();
        if (pic.stride() == width) {
            return stored;
        }
        byte[] visible = new byte[Math.multiplyExact(width, height)];
        int stride = pic.stride();
        for (int row = 0; row < height; row++) {
            System.arraycopy(stored, row * stride, visible, row * width, width);
        }
        return visible;
    }

    private static MediaVerificationException formatInvalid(
            AdmittedMediaSet mediaSet, AdmittedMember member, Exception ex) {
        return new MediaVerificationException(
                new MediaRejection(
                        MediaRejectionReason.MEMBER_FORMAT_INVALID,
                        member.role(),
                        member.canonicalRelativePath(),
                        mediaSet.recipeId(),
                        mediaSet.recipeRevision(),
                        ex.getMessage()),
                ex);
    }

    private static AdmittedMember requireMemberPath(AdmittedMediaSet mediaSet, String roleId, String relativePath) {
        return mediaSet.findMember(relativePath)
                .orElseThrow(() -> new MediaVerificationException(new MediaRejection(
                        MediaRejectionReason.MISSING_REQUIRED_MEMBER,
                        roleId,
                        relativePath,
                        mediaSet.recipeId(),
                        mediaSet.recipeRevision(),
                        "Role '" + roleId + "' requires missing member '" + relativePath + "'")));
    }

    /** Clears all decoded and prepared CPU caches without altering any media or gameplay state. */
    public synchronized void evictAll() {
        decodedCache.clear();
        mapCache.clear();
        textCache.clear();
        indexedPictureCache.clear();
        toolbarIconCache.clear();
        glyphSheetCache.clear();
        animFrameCache.clear();
        warAnimDefCache.clear();
        commanderBioCache.clear();
        rawSlotsCache.clear();
        smpCache.clear();
        modCache.clear();
        adlibCache.clear();
        vecCache.clear();
        cutscenePaletteCache.clear();
        picMaskCache.clear();
    }

    public synchronized long mapCacheHits() {
        return mapCacheHits;
    }

    public synchronized long textCacheHits() {
        return textCacheHits;
    }

    public synchronized long smpCacheHits() {
        return smpCacheHits;
    }

    public synchronized long smpCacheMisses() {
        return smpCacheMisses;
    }

    public synchronized long modCacheHits() {
        return modCacheHits;
    }

    public synchronized long modCacheMisses() {
        return modCacheMisses;
    }

    public synchronized long adlibCacheHits() {
        return adlibCacheHits;
    }

    public synchronized long adlibCacheMisses() {
        return adlibCacheMisses;
    }

    public synchronized long vecCacheHits() {
        return vecCacheHits;
    }

    public synchronized long vecCacheMisses() {
        return vecCacheMisses;
    }

    private static <K, V> Map<K, V> boundedLruMap(int maxSize) {
        return new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
                return size() > maxSize;
            }
        };
    }
}
