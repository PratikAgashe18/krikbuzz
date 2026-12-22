package com.krikbuzz.live.unit;

import com.krikbuzz.live.auth.EmailNormalizer;
import com.krikbuzz.live.auth.PasswordPolicy;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordPolicyAndEmailTest {

    @Test
    void normalizesEmailByTrimmingAndLowercasing() {
        assertThat(EmailNormalizer.normalize("  Virat.Kohli@Example.COM \t"))
                .isEqualTo("virat.kohli@example.com");
    }

    @Test
    void enforcesMinLengthAnd72Utf8ByteMax() {
        assertThat(PasswordPolicy.validate("short7!")).isNotNull();
        assertThat(PasswordPolicy.validate("validPass1")).isNull();
        assertThat(PasswordPolicy.validate("a".repeat(72))).isNull();
        assertThat(PasswordPolicy.validate("a".repeat(73))).isNotNull();
        // 20 4-byte emojis = 40 Java chars (< 72) but 80 UTF-8 bytes (> 72).
        String eightyByteUtf8 = "\uD83C\uDFCF".repeat(20);
        assertThat(PasswordPolicy.validate(eightyByteUtf8)).isNotNull();
    }
}
