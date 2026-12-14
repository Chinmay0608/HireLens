package com.hirelens.common.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class HashUtilsTest {

    @Test
    void sha256HexMatchesKnownVectorAndIsDeterministic() {
        String hash1 = HashUtils.sha256Hex("hirelens-resume-fixture");
        String hash2 = HashUtils.sha256Hex("hirelens-resume-fixture");
        String emptyHash = HashUtils.sha256Hex("");

        assertThat(hash1).hasSize(64).isEqualTo(hash2);
        assertThat(emptyHash).isEqualTo("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
    }
}
