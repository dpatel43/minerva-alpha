package com.minerva.alpha.auth.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;

import org.junit.jupiter.api.Test;
import org.springframework.security.converter.RsaKeyConverters;

/** Test keys in src/test/resources/keys: one throwaway key in PKCS#8, PKCS#1 and public form. */
class PemRsaKeysTest {

    private static String resource(String name) throws IOException {
        try (InputStream in = PemRsaKeysTest.class.getResourceAsStream("/keys/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.US_ASCII);
        }
    }

    @Test
    void readsPkcs8AndPkcs1AsTheSameKey() throws IOException {
        RSAPrivateKey pkcs8 = PemRsaKeys.readPrivateKey(resource("test-pkcs8.pem"));
        RSAPrivateKey pkcs1 = PemRsaKeys.readPrivateKey(resource("test-pkcs1.pem"));

        assertThat(pkcs1.getModulus()).isEqualTo(pkcs8.getModulus());
        assertThat(pkcs1.getPrivateExponent()).isEqualTo(pkcs8.getPrivateExponent());
        assertThat(pkcs1.getEncoded()).isEqualTo(pkcs8.getEncoded());
    }

    @Test
    void derivesThePublicKey() throws IOException {
        RSAPublicKey expected = RsaKeyConverters.x509().convert(
                PemRsaKeysTest.class.getResourceAsStream("/keys/test-public.pem"));

        RSAPublicKey derived = PemRsaKeys.publicKeyOf(PemRsaKeys.readPrivateKey(resource("test-pkcs1.pem")));

        assertThat(derived.getEncoded()).isEqualTo(expected.getEncoded());
    }

    @Test
    void rejectsOtherPem() throws IOException {
        assertThatThrownBy(() -> PemRsaKeys.readPrivateKey(resource("test-public.pem")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Not a PEM RSA private key");
    }
}
