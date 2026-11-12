/*
 * JitForge - Enterprise Runtime Bytecode & JIT Compilation Engine
 *
 * Copyright (c) 2024-2026 Vivek Umrao
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.ervivekumrao.jitforge.hash;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HashingTest {

    @Test
    @DisplayName("sha256 string input produces deterministic 64-character lowercase hex digest")
    void sha256StringShouldBeDeterministicAndValidLength() {
        String input = "public class HelloWorld {}";
        String hash1 = Hashing.sha256(input);
        String hash2 = Hashing.sha256(input);

        assertThat(hash1).isNotNull().hasSize(64).isEqualTo(hash2);
        assertThat(hash1).matches("^[a-f0-9]{64}$");
    }

    @Test
    @DisplayName("sha256 byte array input matches string input digest")
    void sha256BytesShouldMatchStringDigest() {
        String input = "public class BytecodePayload {}";
        byte[] bytes = input.getBytes(StandardCharsets.UTF_8);

        String fromStr = Hashing.sha256(input);
        String fromBytes = Hashing.sha256(bytes);
        byte[] rawBytes = Hashing.sha256Bytes(bytes);

        assertThat(fromBytes).isEqualTo(fromStr);
        assertThat(rawBytes).hasSize(32);
    }

    @Test
    @DisplayName("sha256Composite produces deterministic delimiter-separated hash")
    void sha256CompositeShouldBeDeterministic() {
        String key1 = Hashing.sha256Composite("com.example.Service", "public class Service {}");
        String key2 = Hashing.sha256Composite("com.example.Service", "public class Service {}");
        String keyDifferent = Hashing.sha256Composite("com.example.Other", "public class Service {}");

        assertThat(key1).hasSize(64).isEqualTo(key2);
        assertThat(key1).isNotEqualTo(keyDifferent);
    }

    @Test
    @DisplayName("sha256Multi with varargs handles multiple segments")
    void sha256MultiVarargsShouldHashAllSegments() {
        String hash = Hashing.sha256Multi(":", "tier1", "com.example.App", "v1.0.0");
        assertThat(hash).hasSize(64);
    }

    @Test
    @DisplayName("sha512 produces deterministic 128-character lowercase hex digest")
    void sha512ShouldProduce128CharHex() {
        String input = "secure-bytecode-entropy";
        String hash = Hashing.sha512(input);

        assertThat(hash).hasSize(128);
        assertThat(hash).matches("^[a-f0-9]{128}$");
    }

    @Test
    @DisplayName("hash with HashAlgorithm enum dispatches correctly")
    void hashWithAlgorithmEnum() {
        String input = "JitForge Enterprise Runtime";
        byte[] bytes = input.getBytes(StandardCharsets.UTF_8);

        String sha256Hex = Hashing.hashHex(HashAlgorithm.SHA_256, bytes);
        String sha384Hex = Hashing.hashHex(HashAlgorithm.SHA_384, bytes);
        String sha512Hex = Hashing.hashHex(HashAlgorithm.SHA_512, bytes);

        assertThat(sha256Hex).hasSize(64);
        assertThat(sha384Hex).hasSize(96);
        assertThat(sha512Hex).hasSize(128);
    }

    @Test
    @DisplayName("isEqual and isEqualHex perform constant-time comparisons accurately")
    void constantTimeEquality() {
        String h1 = Hashing.sha256("test-a");
        String h2 = Hashing.sha256("test-a");
        String h3 = Hashing.sha256("test-b");

        assertThat(Hashing.isEqualHex(h1, h2)).isTrue();
        assertThat(Hashing.isEqualHex(h1, h3)).isFalse();
        assertThat(Hashing.isEqualHex(null, null)).isTrue();
        assertThat(Hashing.isEqualHex(h1, null)).isFalse();

        assertThat(Hashing.isEqual(h1.getBytes(StandardCharsets.UTF_8), h2.getBytes(StandardCharsets.UTF_8))).isTrue();
        assertThat(Hashing.isEqual(h1.getBytes(StandardCharsets.UTF_8), h3.getBytes(StandardCharsets.UTF_8))).isFalse();
    }

    @Test
    @DisplayName("null checks throw NullPointerException with descriptive messages")
    void nullInputsShouldThrowException() {
        assertThatThrownBy(() -> Hashing.sha256((String) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Hashing.sha256((byte[]) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Hashing.sha256Composite(null, "code"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Hashing.sha256Composite("class", (String) null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("Algorithm-Agnostic Hashing: switching default algorithm to SHA-512 updates all callers without call-site changes")
    void algorithmAgnosticSwitchingToSha512() {
        HashAlgorithm original = Hashing.getDefaultAlgorithm();
        try {
            // Default is SHA-256 (64 hex characters)
            Hashing.setDefaultAlgorithm(HashAlgorithm.SHA_256);
            String hash256 = Hashing.hash("public class Demo {}");
            String composite256 = Hashing.hashComposite("com.example.Demo", "public class Demo {}");
            String cacheKey256 = io.github.ervivekumrao.jitforge.cache.LruCompilationCache.computeKey("com.example.Demo", "public class Demo {}");

            assertThat(hash256).hasSize(64);
            assertThat(composite256).hasSize(64);
            assertThat(cacheKey256).hasSize(64);

            // Dynamically switch default algorithm to SHA-512
            Hashing.setDefaultAlgorithm(HashAlgorithm.SHA_512);
            assertThat(Hashing.getDefaultAlgorithm()).isEqualTo(HashAlgorithm.SHA_512);

            // Zero call-site code change: same methods now output SHA-512 (128 hex characters)
            String hash512 = Hashing.hash("public class Demo {}");
            String composite512 = Hashing.hashComposite("com.example.Demo", "public class Demo {}");
            String cacheKey512 = io.github.ervivekumrao.jitforge.cache.LruCompilationCache.computeKey("com.example.Demo", "public class Demo {}");

            assertThat(hash512).hasSize(128).matches("^[a-f0-9]{128}$");
            assertThat(composite512).hasSize(128).matches("^[a-f0-9]{128}$");
            assertThat(cacheKey512).hasSize(128).matches("^[a-f0-9]{128}$");
        } finally {
            Hashing.setDefaultAlgorithm(original);
        }
    }

    @Test
    @DisplayName("HashAlgorithm.fromString handles standard names and case variations")
    void hashAlgorithmFromStringParsing() {
        assertThat(HashAlgorithm.fromString("SHA-256")).isEqualTo(HashAlgorithm.SHA_256);
        assertThat(HashAlgorithm.fromString("sha-256")).isEqualTo(HashAlgorithm.SHA_256);
        assertThat(HashAlgorithm.fromString("SHA_256")).isEqualTo(HashAlgorithm.SHA_256);
        assertThat(HashAlgorithm.fromString("SHA-512")).isEqualTo(HashAlgorithm.SHA_512);
        assertThat(HashAlgorithm.fromString("sha-512")).isEqualTo(HashAlgorithm.SHA_512);
        assertThat(HashAlgorithm.fromString("SHA_512")).isEqualTo(HashAlgorithm.SHA_512);
        assertThat(HashAlgorithm.fromString("SHA-384")).isEqualTo(HashAlgorithm.SHA_384);
        assertThat(HashAlgorithm.fromString("unknown")).isEqualTo(HashAlgorithm.SHA_256);
        assertThat(HashAlgorithm.fromString(null)).isEqualTo(HashAlgorithm.SHA_256);
    }

    @Test
    @DisplayName("resolveDefaultAlgorithm correctly handles system property, environment variable, and fallback")
    void resolveDefaultAlgorithmBranches() {
        // Direct testing of resolution priority logic
        assertThat(Hashing.resolveDefaultAlgorithm("SHA-512", null)).isEqualTo(HashAlgorithm.SHA_512);
        assertThat(Hashing.resolveDefaultAlgorithm("   ", "SHA-384")).isEqualTo(HashAlgorithm.SHA_384);
        assertThat(Hashing.resolveDefaultAlgorithm(null, "SHA-512")).isEqualTo(HashAlgorithm.SHA_512);
        assertThat(Hashing.resolveDefaultAlgorithm(null, null)).isEqualTo(HashAlgorithm.SHA_256);
        assertThat(Hashing.resolveDefaultAlgorithm("", "")).isEqualTo(HashAlgorithm.SHA_256);

        // System property lifecycle test
        String prev = System.getProperty("jitforge.hash.algorithm");
        try {
            System.setProperty("jitforge.hash.algorithm", "SHA-512");
            assertThat(Hashing.resolveDefaultAlgorithm()).isEqualTo(HashAlgorithm.SHA_512);
        } finally {
            if (prev != null) {
                System.setProperty("jitforge.hash.algorithm", prev);
            } else {
                System.clearProperty("jitforge.hash.algorithm");
            }
        }
    }

    @Test
    @DisplayName("Algorithm-agnostic raw byte hashing methods hash() and hashHex() work as expected")
    void algorithmAgnosticByteHashing() {
        byte[] input = "byte-payload-test".getBytes(StandardCharsets.UTF_8);
        byte[] digestBytes = Hashing.hash(input);
        String digestHex = Hashing.hashHex(input);

        assertThat(digestBytes).isNotNull().hasSize(32);
        assertThat(digestHex).isNotNull().hasSize(64);
    }

    @Test
    @DisplayName("Algorithm-agnostic hashMulti handles multiple segments with custom delimiter")
    void algorithmAgnosticHashMulti() {
        String result = Hashing.hashMulti("::", "pkg", "Class", "code");
        assertThat(result).isNotNull().hasSize(64);
    }

    @Test
    @DisplayName("setDefaultAlgorithm with null falls back to SHA-256")
    void setDefaultAlgorithmNullFallback() {
        HashAlgorithm orig = Hashing.getDefaultAlgorithm();
        try {
            Hashing.setDefaultAlgorithm(null);
            assertThat(Hashing.getDefaultAlgorithm()).isEqualTo(HashAlgorithm.SHA_256);
        } finally {
            Hashing.setDefaultAlgorithm(orig);
        }
    }

    @Test
    @DisplayName("HashAlgorithm getHexLength returns expected length for all enum values")
    void hashAlgorithmGetHexLength() {
        assertThat(HashAlgorithm.SHA_256.getHexLength()).isEqualTo(64);
        assertThat(HashAlgorithm.SHA_512.getHexLength()).isEqualTo(128);
        assertThat(HashAlgorithm.SHA_384.getHexLength()).isEqualTo(96);
        assertThat(HashAlgorithm.MD5.getHexLength()).isEqualTo(32);
    }

    @Test
    @DisplayName("isEqual handles null byte arrays properly")
    void isEqualNullEdgeCases() {
        byte[] arr = "test".getBytes(StandardCharsets.UTF_8);
        assertThat(Hashing.isEqual(arr, null)).isFalse();
        assertThat(Hashing.isEqual(null, arr)).isFalse();
        assertThat(Hashing.isEqual(null, null)).isTrue();
    }

    @Test
    @DisplayName("Private constructor can be invoked via reflection for utility class coverage")
    void utilityClassConstructorCoverage() throws Exception {
        var constructor = Hashing.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        Object instance = constructor.newInstance();
        assertThat(instance).isNotNull();
    }
}
