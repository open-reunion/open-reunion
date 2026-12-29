package org.openreunion.io.json;

/**
 * Bounded resource limits enforced during pre-allocation lexical JSON scanning and envelope validation.
 *
 * <p>Root container depth is counted as {@code 1}. Tokens include punctuation, and string lengths count decoded Unicode
 * scalars. All bounds must be strictly positive.
 */
public record JsonBudget(int maxBytes, int maxDepth, int maxTokens, int maxStringChars, int maxContainerEntries) {

    /** Conservative schema budget covering closed-world definition catalogues. */
    public static final JsonBudget CATALOGUE = new JsonBudget(2 * 1024 * 1024, 16, 250_000, 1024, 4096);

    /** Conservative schema budget covering localised UI text catalogue bundles. */
    public static final JsonBudget TEXT_CATALOGUE = new JsonBudget(2 * 1024 * 1024, 8, 100_000, 2048, 8192);

    /** Conservative schema budget covering bundled original-media admission manifests. */
    public static final JsonBudget MEDIA_MANIFEST = new JsonBudget(2 * 1024 * 1024, 8, 65_536, 512, 2048);

    /** Conservative budget for user-local application preferences. */
    public static final JsonBudget PREFERENCES = new JsonBudget(64 * 1024, 8, 4096, 4096, 256);

    /** Conservative budget for single-line headless JSON Lines command envelopes. */
    public static final JsonBudget COMMAND_LINE = new JsonBudget(64 * 1024, 8, 4096, 4096, 256);

    /** Bounded budget for single-line headless JSON Lines projection responses. */
    public static final JsonBudget COMMAND_RESPONSE = new JsonBudget(1024 * 1024, 12, 65_536, 4096, 2048);

    /** Schema budget for native campaign saves under the standard 1,000-facility schema. */
    public static final JsonBudget NATIVE_SAVE_STANDARD = deriveNativeSaveBudget(1_000);

    /** Schema budget for native campaign saves enforcing an independent 50,000-entry DoS ceiling. */
    public static final JsonBudget NATIVE_SAVE = deriveNativeSaveBudget(50_000);

    private static JsonBudget deriveNativeSaveBudget(int maxFacilityInstances) {
        int maxDepth = 11;
        int maxStringChars = 1024;
        int tokensPerFacility = 50;
        int facilityArrayTokens = Math.addExact(Math.multiplyExact(maxFacilityInstances, tokensPerFacility), 1);
        int boundedRemainingTokens = 200_000;
        int maxTokens = Math.addExact(facilityArrayTokens, boundedRemainingTokens);

        int escapedFacilityBytes = 2_153;
        int facilityArrayBytes = Math.addExact(2, Math.multiplyExact(maxFacilityInstances, escapedFacilityBytes));
        int boundedRemainingBytes = 16_000_000;
        int maxNonLayoutBytes = Math.addExact(facilityArrayBytes, boundedRemainingBytes);

        int layoutBytesPerTokenBoundary = Math.addExact(2, Math.multiplyExact(4, Math.addExact(maxDepth, 1)));
        int layoutAllowance = Math.multiplyExact(Math.addExact(maxTokens, 1), layoutBytesPerTokenBoundary);
        int maxBytes = Math.addExact(maxNonLayoutBytes, layoutAllowance);
        return new JsonBudget(maxBytes, maxDepth, maxTokens, maxStringChars, maxFacilityInstances);
    }

    public JsonBudget {
        requirePositive(maxBytes, "maxBytes");
        requirePositive(maxDepth, "maxDepth");
        requirePositive(maxTokens, "maxTokens");
        requirePositive(maxStringChars, "maxStringChars");
        requirePositive(maxContainerEntries, "maxContainerEntries");
    }

    private static void requirePositive(int value, String label) {
        if (value <= 0) {
            throw new IllegalArgumentException(label + " must be positive: " + value);
        }
    }

    record LexicalMetrics(int utf8Bytes, int maxDepth, int tokenCount, int maxStringChars, int maxContainerEntries) {
        void verifyAgainst(JsonBudget budget) {
            if (utf8Bytes > budget.maxBytes()) {
                throw new StrictJsonException(
                        "JSON document size " + utf8Bytes + " exceeds budget " + budget.maxBytes());
            }
            if (maxDepth > budget.maxDepth()) {
                throw new StrictJsonException(
                        "JSON nesting depth " + maxDepth + " exceeds budget " + budget.maxDepth());
            }
            if (tokenCount > budget.maxTokens()) {
                throw new StrictJsonException(
                        "JSON token count " + tokenCount + " exceeds budget " + budget.maxTokens());
            }
            if (maxStringChars > budget.maxStringChars()) {
                throw new StrictJsonException(
                        "JSON string length " + maxStringChars + " exceeds budget " + budget.maxStringChars());
            }
            if (maxContainerEntries > budget.maxContainerEntries()) {
                throw new StrictJsonException("JSON container entry count " + maxContainerEntries + " exceeds budget "
                        + budget.maxContainerEntries());
            }
        }
    }
}
