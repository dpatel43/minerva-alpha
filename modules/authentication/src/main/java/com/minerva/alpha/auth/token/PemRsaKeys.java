package com.minerva.alpha.auth.token;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Reads RSA private keys from PEM text in either common format:
 * <ul>
 *   <li>PKCS#8 ({@code -----BEGIN PRIVATE KEY-----}), e.g. from {@code openssl genpkey};</li>
 *   <li>PKCS#1 ({@code -----BEGIN RSA PRIVATE KEY-----}), e.g. from Helm's {@code genPrivateKey "rsa"}.</li>
 * </ul>
 * A PKCS#1 key is wrapped in the PKCS#8 structure that Java's {@link KeyFactory} reads.
 */
final class PemRsaKeys {

    private static final String PKCS8 = "PRIVATE KEY";
    private static final String PKCS1 = "RSA PRIVATE KEY";

    /** DER for {@code AlgorithmIdentifier { rsaEncryption (1.2.840.113549.1.1.1), NULL }}. */
    private static final byte[] RSA_ALGORITHM = HexFormat.of().parseHex("300d06092a864886f70d0101010500");

    private PemRsaKeys() {
    }

    static RSAPrivateKey readPrivateKey(String pem) {
        byte[] der;
        if (pem.contains("-----BEGIN " + PKCS1 + "-----")) {
            der = pkcs1ToPkcs8(decode(pem, PKCS1));
        } else if (pem.contains("-----BEGIN " + PKCS8 + "-----")) {
            der = decode(pem, PKCS8);
        } else {
            throw new IllegalArgumentException(
                    "Not a PEM RSA private key: expected BEGIN PRIVATE KEY or BEGIN RSA PRIVATE KEY");
        }
        try {
            return (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("Invalid RSA private key", e);
        }
    }

    /** The public half of a private key that carries its CRT parameters (every key from openssl or Helm does). */
    static RSAPublicKey publicKeyOf(RSAPrivateKey privateKey) {
        if (!(privateKey instanceof RSAPrivateCrtKey crt)) {
            throw new IllegalArgumentException("The private key has no public exponent; configure the public key too");
        }
        try {
            return (RSAPublicKey) KeyFactory.getInstance("RSA")
                    .generatePublic(new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("Invalid RSA key", e);
        }
    }

    private static byte[] decode(String pem, String type) {
        int start = pem.indexOf("-----BEGIN " + type + "-----") + ("-----BEGIN " + type + "-----").length();
        int end = pem.indexOf("-----END " + type + "-----", start);
        if (end < 0) {
            throw new IllegalArgumentException("PEM has no END " + type + " line");
        }
        return Base64.getMimeDecoder().decode(pem.substring(start, end));
    }

    /** {@code PrivateKeyInfo ::= SEQUENCE { INTEGER 0, AlgorithmIdentifier, OCTET STRING pkcs1 }}. */
    private static byte[] pkcs1ToPkcs8(byte[] pkcs1) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(new byte[] {0x02, 0x01, 0x00});
        body.writeBytes(RSA_ALGORITHM);
        body.writeBytes(tagged(0x04, pkcs1));
        return tagged(0x30, body.toByteArray());
    }

    private static byte[] tagged(int tag, byte[] content) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        int length = content.length;
        if (length < 0x80) {
            out.write(length);
        } else {
            byte[] lengthBytes = BigInteger.valueOf(length).toByteArray();
            int skip = lengthBytes[0] == 0 ? 1 : 0;
            out.write(0x80 | (lengthBytes.length - skip));
            out.write(lengthBytes, skip, lengthBytes.length - skip);
        }
        out.writeBytes(content);
        return out.toByteArray();
    }
}
