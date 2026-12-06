package io.github.cnewbywa.platform.data;

import java.security.SecureRandom;
import java.util.UUID;

/** Time-ordered UUIDs (version 7, RFC 9562): they index well and sort by creation time. */
public final class Uuid7 {

  private static final SecureRandom RANDOM = new SecureRandom();

  private Uuid7() {}

  /** A new UUIDv7 using the current time. */
  public static UUID next() {
    return at(System.currentTimeMillis());
  }

  /** A new UUIDv7 for the given Unix time in milliseconds. */
  public static UUID at(long epochMillis) {
    var randomA = RANDOM.nextInt(1 << 12);
    var randomB = RANDOM.nextLong();
    var high = (epochMillis << 16) | (0x7L << 12) | randomA;
    var low = (randomB & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;
    return new UUID(high, low);
  }

  /** The creation time, in Unix milliseconds, encoded in a UUIDv7. */
  public static long epochMillis(UUID uuid) {
    if (uuid.version() != 7) {
      throw new IllegalArgumentException("not a UUIDv7: " + uuid);
    }
    return uuid.getMostSignificantBits() >>> 16;
  }
}
