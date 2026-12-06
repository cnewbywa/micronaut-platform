package io.github.cnewbywa.platform.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class Uuid7Test {

  @Test
  @DisplayName("a UUIDv7 has version 7, the RFC variant and carries its creation time")
  void versionVariantAndTime() {
    var before = System.currentTimeMillis();
    var id = Uuid7.next();
    var after = System.currentTimeMillis();

    assertThat(id.version()).isEqualTo(7);
    assertThat(id.variant()).isEqualTo(2);
    assertThat(Uuid7.epochMillis(id)).isBetween(before, after);
  }

  @Test
  @DisplayName("UUIDv7 values sort by time")
  void sortByTime() {
    var earlier = Uuid7.at(1_000);
    var later = Uuid7.at(2_000);

    assertThat(earlier.toString()).isLessThan(later.toString());
  }

  @Test
  @DisplayName("values are unique within one millisecond")
  void unique() {
    assertThat(Uuid7.at(5)).isNotEqualTo(Uuid7.at(5));
  }

  @Test
  @DisplayName("other UUID versions have no creation time")
  void rejectsOtherVersions() {
    assertThatThrownBy(() -> Uuid7.epochMillis(UUID.randomUUID()))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
