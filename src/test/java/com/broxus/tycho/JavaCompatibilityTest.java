package com.broxus.tycho;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class JavaCompatibilityTest {
    @Test
    void publicApiIsCallableFromJava21() {
        var address = Address.of(0, new byte[32]);
        assertEquals(address, Address.parse(address.toBase64()));

        try (var cell = Cell.empty(); var decoded = Cell.fromBoc(cell.toBoc())) {
            assertArrayEquals(cell.getRepresentationHash(), decoded.getRepresentationHash());
        }

        try (var keyPair = KeyPair.fromSecretKey(filledSecret())) {
            var data = "java4tycho".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            var signature = keyPair.sign(data);
            assertTrue(keyPair.verify(data, signature));
            assertFalse(Tycho.verify(keyPair.getPublicKey(), new byte[] {1}, signature));
        }

        assertEquals("0.1.0", Tycho.version());
        assertEquals(java.time.Duration.ofSeconds(3), RpcClientOptions.defaults().getRequestTimeout());
    }

    private static byte[] filledSecret() {
        var value = new byte[32];
        java.util.Arrays.fill(value, (byte) 7);
        return value;
    }
}
