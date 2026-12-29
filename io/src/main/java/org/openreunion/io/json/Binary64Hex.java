package org.openreunion.io.json;

import java.util.HexFormat;
import java.util.Objects;

/**
 * Encodes and decodes finite IEEE 754 binary64 floating-point values as 16 lowercase hexadecimal digits.
 *
 * <p>Preserves exact raw bits including {@code -0.0}, {@code +0.0}, subnormals, and extreme finite magnitudes while
 * rejecting {@code NaN} and infinities.
 */
public final class Binary64Hex {
    private static final HexFormat HEX = HexFormat.of();
    private static final int HEX_LENGTH = 16;

    private Binary64Hex() {}

    /** Encodes a finite {@code double} into its 16-character lowercase IEEE 754 hexadecimal bit representation. */
    public static String encode(double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Binary64 hex encoding requires a finite value: " + value);
        }
        return HEX.toHexDigits(Double.doubleToRawLongBits(value));
    }

    /**
     * Decodes a 16-character lowercase IEEE 754 hexadecimal string into a finite {@code double}.
     *
     * <p>Rejects uppercase hex digits, wrong lengths, and {@code NaN} or infinite bit patterns.
     */
    public static double decode(String hex) {
        Objects.requireNonNull(hex, "hex");
        if (hex.length() != HEX_LENGTH) {
            throw new IllegalArgumentException(
                    "Binary64 hex string must have length " + HEX_LENGTH + ": '" + hex + "'");
        }
        for (int i = 0; i < HEX_LENGTH; i++) {
            char c = hex.charAt(i);
            boolean isDigit = c >= '0' && c <= '9';
            boolean isLowerHex = c >= 'a' && c <= 'f';
            if (!isDigit && !isLowerHex) {
                throw new IllegalArgumentException(
                        "Binary64 hex string must use lowercase hex digits only: '" + hex + "'");
            }
        }
        long bits = Long.parseUnsignedLong(hex, 16);
        double decoded = Double.longBitsToDouble(bits);
        if (!Double.isFinite(decoded)) {
            throw new IllegalArgumentException("Binary64 hex bit pattern is non-finite: '" + hex + "'");
        }
        return decoded;
    }
}
