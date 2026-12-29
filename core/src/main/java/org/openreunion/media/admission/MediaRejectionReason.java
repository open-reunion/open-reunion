package org.openreunion.media.admission;

/** Classifies actionable reasons why user-supplied media directory selection, admission, or decoding failed. */
public enum MediaRejectionReason {
    CANCELLED,
    MISSING_DIRECTORY,
    NOT_A_DIRECTORY,
    UNREADABLE,
    SYMLINK_REJECTED,
    UNSAFE_FILE_TYPE,
    ENTRY_LIMIT_EXCEEDED,
    CASE_COLLISION,
    MISSING_REQUIRED_MEMBER,
    MEMBER_SIZE_MISMATCH,
    MEMBER_DIGEST_MISMATCH,
    MEMBER_FORMAT_INVALID,
    MEMBER_UNREADABLE
}
