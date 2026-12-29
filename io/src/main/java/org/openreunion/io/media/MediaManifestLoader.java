package org.openreunion.io.media;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.asset.MediaAssetPath;
import org.openreunion.media.asset.MediaAssetPaths;

/**
 * Loads and validates the closed-schema original-media admission manifests from bundled classpath resources.
 *
 * <p>Decodes {@code base.json} and per-edition overlay JSON documents strictly via {@link StrictJson} into
 * package-private wire DTOs, then validates canonical paths, SHA-256 digests, overlay integrity, cross-edition recipe
 * metadata consistency, and exact 1-to-1 coverage against {@link MediaAssetPaths#allPlayableComplete()}. Official
 * admission manifests load strictly from bundled classpath resources inside {@code :io}.
 */
public final class MediaManifestLoader {
    public static final int SUPPORTED_SCHEMA_VERSION = 1;
    public static final String BASE_MANIFEST_ID = "media.base";
    public static final String EDITION_MANIFEST_ID = "media.edition";

    private static final String BASE_RESOURCE = "/org/openreunion/media/base.json";
    private static final List<String> EDITION_RESOURCES = List.of(
            "/org/openreunion/media/editions/english-floppy.json", "/org/openreunion/media/editions/english-cd.json");
    private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");
    private static final Set<String> EXPECTED_PATHS = collectExpectedPaths();

    private static volatile MediaRecipe cachedDefault;

    private MediaManifestLoader() {}

    /** Returns the cached immutable {@link MediaRecipe} loaded strictly from bundled classpath manifests. */
    public static MediaRecipe loadDefault() {
        MediaRecipe recipe = cachedDefault;
        if (recipe != null) {
            return recipe;
        }
        synchronized (MediaManifestLoader.class) {
            recipe = cachedDefault;
            if (recipe == null) {
                byte[] baseBytes = readClasspathResource(BASE_RESOURCE);
                var editionBytes = new ArrayList<byte[]>(EDITION_RESOURCES.size());
                for (String resourcePath : EDITION_RESOURCES) {
                    editionBytes.add(readClasspathResource(resourcePath));
                }
                recipe = load(baseBytes, editionBytes);
                cachedDefault = recipe;
            }
        }
        return recipe;
    }

    /** Parses and validates a base manifest and one or more edition overlays from UTF-8 JSON strings. */
    public static MediaRecipe load(String baseJson, List<String> editionJsons) {
        Objects.requireNonNull(baseJson, "baseJson");
        Objects.requireNonNull(editionJsons, "editionJsons");
        if (editionJsons.isEmpty()) {
            throw new MediaManifestException("At least one edition overlay manifest is required");
        }
        BaseManifestDto baseDoc = decodeString(baseJson, "base", BaseManifestDto.class);
        var editionDocs = new ArrayList<EditionOverlayDto>(editionJsons.size());
        for (int i = 0; i < editionJsons.size(); i++) {
            String editionJson = editionJsons.get(i);
            if (editionJson == null) {
                throw new MediaManifestException("editionJsons[" + i + "] must not be null");
            }
            editionDocs.add(decodeString(editionJson, "editions[" + i + "]", EditionOverlayDto.class));
        }
        return validateAndBuild(baseDoc, editionDocs);
    }

    /** Parses and validates a base manifest and one or more edition overlays from raw UTF-8 JSON bytes. */
    public static MediaRecipe load(byte[] baseUtf8Bytes, List<byte[]> editionUtf8Bytes) {
        Objects.requireNonNull(baseUtf8Bytes, "baseUtf8Bytes");
        Objects.requireNonNull(editionUtf8Bytes, "editionUtf8Bytes");
        if (editionUtf8Bytes.isEmpty()) {
            throw new MediaManifestException("At least one edition overlay manifest is required");
        }
        BaseManifestDto baseDoc = decodeBytes(baseUtf8Bytes, "base", BaseManifestDto.class);
        var editionDocs = new ArrayList<EditionOverlayDto>(editionUtf8Bytes.size());
        for (int i = 0; i < editionUtf8Bytes.size(); i++) {
            byte[] editionBytes = editionUtf8Bytes.get(i);
            if (editionBytes == null) {
                throw new MediaManifestException("editionUtf8Bytes[" + i + "] must not be null");
            }
            editionDocs.add(decodeBytes(editionBytes, "editions[" + i + "]", EditionOverlayDto.class));
        }
        return validateAndBuild(baseDoc, editionDocs);
    }

    private static MediaRecipe validateAndBuild(BaseManifestDto baseDoc, List<EditionOverlayDto> editionDocs) {
        validateHeader(baseDoc.schemaVersion(), baseDoc.id(), BASE_MANIFEST_ID, "base");
        List<MemberDto> baseDtos = requireField(baseDoc.members(), "base.members");
        var baseMembers = new LinkedHashMap<String, MediaRecipe.RequiredMember>(baseDtos.size() * 2);
        var baseRoles = new HashSet<String>(baseDtos.size() * 2);
        for (int i = 0; i < baseDtos.size(); i++) {
            MediaRecipe.RequiredMember member = validateMember(baseDtos.get(i), "base.members[" + i + "]");
            if (baseMembers.putIfAbsent(member.canonicalRelativePath(), member) != null) {
                throw new MediaManifestException(
                        "Duplicate member path in base manifest: " + member.canonicalRelativePath());
            }
            if (!baseRoles.add(member.role())) {
                throw new MediaManifestException("Duplicate member role in base manifest: " + member.role());
            }
        }

        String recipeId = null;
        int recipeRevision = 0;
        int maxTraversalEntries = 0;
        var variants = new ArrayList<MediaRecipe.EditionVariant>(editionDocs.size());

        for (int e = 0; e < editionDocs.size(); e++) {
            String context = "editions[" + e + "]";
            EditionOverlayDto overlay = editionDocs.get(e);
            validateHeader(overlay.schemaVersion(), overlay.id(), EDITION_MANIFEST_ID, context);
            String editionLabel = requireNonBlank(overlay.editionLabel(), context + ".editionLabel");
            String overlayRecipeId = requireNonBlank(overlay.recipeId(), context + ".recipeId");
            int overlayRevision = requirePositive(overlay.recipeRevision(), context + ".recipeRevision");
            int overlayMaxEntries = requirePositive(overlay.maxTraversalEntries(), context + ".maxTraversalEntries");

            if (recipeId == null) {
                recipeId = overlayRecipeId;
                recipeRevision = overlayRevision;
                maxTraversalEntries = overlayMaxEntries;
            } else {
                if (!recipeId.equals(overlayRecipeId)) {
                    throw new MediaManifestException(
                            context + ".recipeId '" + overlayRecipeId + "' does not match '" + recipeId + "'");
                }
                if (recipeRevision != overlayRevision) {
                    throw new MediaManifestException(
                            context + ".recipeRevision " + overlayRevision + " does not match " + recipeRevision);
                }
                if (maxTraversalEntries != overlayMaxEntries) {
                    throw new MediaManifestException(context
                            + ".maxTraversalEntries "
                            + overlayMaxEntries
                            + " does not match "
                            + maxTraversalEntries);
                }
            }

            List<MemberDto> overrides = requireField(overlay.overrides(), context + ".overrides");
            List<MemberDto> additions = requireField(overlay.additions(), context + ".additions");

            var resolved = new LinkedHashMap<>(baseMembers);
            var resolvedRoles = new HashSet<>(baseRoles);
            var seenOverrides = new HashSet<String>(overrides.size() * 2);
            for (int i = 0; i < overrides.size(); i++) {
                MediaRecipe.RequiredMember override =
                        validateMember(overrides.get(i), context + ".overrides[" + i + "]");
                String path = override.canonicalRelativePath();
                if (!seenOverrides.add(path)) {
                    throw new MediaManifestException(context + " has duplicate override path: " + path);
                }
                MediaRecipe.RequiredMember existing = baseMembers.get(path);
                if (existing == null) {
                    throw new MediaManifestException(
                            context + " override targets path absent from base manifest: " + path);
                }
                if (!existing.role().equals(override.role())) {
                    throw new MediaManifestException(context
                            + " override must preserve role '"
                            + existing.role()
                            + "' for path '"
                            + path
                            + "' (got '"
                            + override.role()
                            + "')");
                }
                resolved.put(path, override);
            }

            var seenAdditions = new HashSet<String>(additions.size() * 2);
            for (int i = 0; i < additions.size(); i++) {
                MediaRecipe.RequiredMember addition =
                        validateMember(additions.get(i), context + ".additions[" + i + "]");
                String path = addition.canonicalRelativePath();
                if (!seenAdditions.add(path)) {
                    throw new MediaManifestException(context + " has duplicate addition path: " + path);
                }
                if (baseMembers.containsKey(path)) {
                    throw new MediaManifestException(
                            context + " addition collides with existing base manifest path: " + path);
                }
                if (!resolvedRoles.add(addition.role())) {
                    throw new MediaManifestException(
                            context + " addition introduces duplicate role: " + addition.role());
                }
                resolved.put(path, addition);
            }

            if (!resolved.keySet().equals(EXPECTED_PATHS)) {
                throw new MediaManifestException(context
                        + " resolved path set does not match MediaAssetPaths.allPlayableComplete() ("
                        + resolved.size()
                        + " vs "
                        + EXPECTED_PATHS.size()
                        + ")");
            }

            try {
                variants.add(new MediaRecipe.EditionVariant(editionLabel, List.copyOf(resolved.values())));
            } catch (IllegalArgumentException ex) {
                throw new MediaManifestException(
                        "Invalid edition variant '" + editionLabel + "': " + ex.getMessage(), ex);
            }
        }

        try {
            return new MediaRecipe(recipeId, recipeRevision, maxTraversalEntries, variants);
        } catch (IllegalArgumentException ex) {
            throw new MediaManifestException("Invalid media manifest recipe: " + ex.getMessage(), ex);
        }
    }

    private static MediaRecipe.RequiredMember validateMember(MemberDto dto, String context) {
        if (dto == null) {
            throw new MediaManifestException(context + " must not be null");
        }
        String role = requireNonBlank(dto.role(), context + ".role");
        String path = requireNonBlank(dto.path(), context + ".path");
        String canonicalCheck = path.replace('\\', '/').toUpperCase(Locale.ROOT);
        if (!path.equals(canonicalCheck)) {
            throw new MediaManifestException(
                    context + ".path must be canonical uppercase with forward slashes: '" + path + "'");
        }
        if (MediaAssetPaths.findByCanonicalPath(path).isEmpty()) {
            throw new MediaManifestException(context + ".path is not registered in MediaAssetPaths: '" + path + "'");
        }
        long bytes = requirePositiveLong(dto.bytes(), context + ".bytes");
        String sha256 = requireNonBlank(dto.sha256(), context + ".sha256");
        if (!SHA256_HEX.matcher(sha256).matches()) {
            throw new MediaManifestException(context + ".sha256 must be 64 lowercase hexadecimal characters");
        }
        return new MediaRecipe.RequiredMember(role, path, bytes, sha256);
    }

    private static void validateHeader(Integer schemaVersion, String id, String expectedId, String context) {
        if (schemaVersion == null) {
            throw new MediaManifestException(context + " is missing required property 'schemaVersion'");
        }
        if (schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            throw new MediaManifestException(context + " has unsupported schemaVersion: " + schemaVersion);
        }
        String actualId = requireNonBlank(id, context + ".id");
        if (!expectedId.equals(actualId)) {
            throw new MediaManifestException(
                    context + " has unexpected id '" + actualId + "' (expected '" + expectedId + "')");
        }
    }

    private static <T> T decodeString(String json, String context, Class<T> dtoType) {
        try {
            return StrictJson.readStrict(json, dtoType, JsonBudget.MEDIA_MANIFEST, NullPolicy.FORBID_ALL);
        } catch (StrictJsonException ex) {
            throw new MediaManifestException(
                    "Malformed media manifest JSON in " + context + ": " + ex.getMessage(), ex);
        }
    }

    private static <T> T decodeBytes(byte[] utf8Bytes, String context, Class<T> dtoType) {
        try {
            return StrictJson.readStrict(utf8Bytes, dtoType, JsonBudget.MEDIA_MANIFEST, NullPolicy.FORBID_ALL);
        } catch (StrictJsonException ex) {
            throw new MediaManifestException(
                    "Malformed media manifest JSON in " + context + ": " + ex.getMessage(), ex);
        }
    }

    private static byte[] readClasspathResource(String resourcePath) {
        int maxBytes = JsonBudget.MEDIA_MANIFEST.maxBytes();
        try (InputStream stream = MediaManifestLoader.class.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new MediaManifestException("Missing bundled media manifest resource: " + resourcePath);
            }
            byte[] bytes = stream.readNBytes(maxBytes + 1);
            if (bytes.length > maxBytes) {
                throw new MediaManifestException(
                        "Bundled media manifest resource exceeds byte budget " + maxBytes + ": " + resourcePath);
            }
            return bytes;
        } catch (IOException ex) {
            throw new MediaManifestException("Failed to read bundled media manifest resource: " + resourcePath, ex);
        }
    }

    private static Set<String> collectExpectedPaths() {
        List<MediaAssetPath> all = MediaAssetPaths.allPlayableComplete();
        var paths = new HashSet<String>(all.size() * 2);
        for (MediaAssetPath asset : all) {
            paths.add(asset.canonicalRelativePath());
        }
        return Set.copyOf(paths);
    }

    private static <T> T requireField(T value, String fieldName) {
        if (value == null) {
            throw new MediaManifestException("Missing required property '" + fieldName + "'");
        }
        return value;
    }

    private static String requireNonBlank(String value, String fieldName) {
        String present = requireField(value, fieldName);
        if (present.isBlank()) {
            throw new MediaManifestException("Property '" + fieldName + "' must be non-blank");
        }
        return present;
    }

    private static int requirePositive(Integer value, String fieldName) {
        int present = requireField(value, fieldName);
        if (present < 1) {
            throw new MediaManifestException("Property '" + fieldName + "' must be positive: " + present);
        }
        return present;
    }

    private static long requirePositiveLong(Long value, String fieldName) {
        long present = requireField(value, fieldName);
        if (present < 1L || present > Integer.MAX_VALUE) {
            throw new MediaManifestException(
                    "Property '" + fieldName + "' must be in 1.." + Integer.MAX_VALUE + ": " + present);
        }
        return present;
    }

    record BaseManifestDto(Integer schemaVersion, String id, List<MemberDto> members) {}

    record EditionOverlayDto(
            Integer schemaVersion,
            String id,
            String editionLabel,
            String recipeId,
            Integer recipeRevision,
            Integer maxTraversalEntries,
            List<MemberDto> overrides,
            List<MemberDto> additions) {}

    record MemberDto(String role, String path, Long bytes, String sha256) {}
}
