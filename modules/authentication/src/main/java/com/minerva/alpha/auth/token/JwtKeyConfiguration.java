package com.minerva.alpha.auth.token;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.minerva.alpha.auth.AuthProperties;

/**
 * Signing keys for Minerva Alpha's own access tokens, plus the {@link JwtEncoder} that issues them and the
 * {@link JwtDecoder} that the resource server uses to validate them.
 */
@Configuration(proxyBeanMethods = false)
public class JwtKeyConfiguration {

    private static final Logger log = LoggerFactory.getLogger(JwtKeyConfiguration.class);

    @Bean
    RSAKey minervaAlphaSigningKey(AuthProperties properties) {
        AuthProperties.Jwt jwt = properties.jwt();
        if (jwt.privateKeyLocation() != null) {
            RSAPrivateKey privateKey = readPrivateKey(jwt.privateKeyLocation());
            // Without a public key file, derive it from the private key (e.g. a single Kubernetes Secret)
            RSAPublicKey publicKey = jwt.publicKeyLocation() != null
                    ? readPublicKey(jwt.publicKeyLocation())
                    : PemRsaKeys.publicKeyOf(privateKey);
            return new RSAKey.Builder(publicKey).privateKey(privateKey).keyID(jwt.keyId()).build();
        }
        if (!jwt.allowEphemeralKeys()) {
            throw new IllegalStateException("""
                    No JWT signing key configured. Set minerva-alpha.auth.jwt.private-key-location (PEM file; \
                    public-key-location is optional), or minerva-alpha.auth.jwt.allow-ephemeral-keys=true for local \
                    development.""");
        }
        log.warn("Using an ephemeral JWT signing key: issued tokens become invalid when the app restarts");
        KeyPair pair = generateRsaKeyPair();
        return new RSAKey.Builder((RSAPublicKey) pair.getPublic())
                .privateKey((RSAPrivateKey) pair.getPrivate())
                .keyID(jwt.keyId())
                .build();
    }

    @Bean
    JwtEncoder jwtEncoder(RSAKey minervaAlphaSigningKey) {
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(minervaAlphaSigningKey)));
    }

    @Bean
    JwtDecoder jwtDecoder(RSAKey minervaAlphaSigningKey, AuthProperties properties) throws Exception {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(minervaAlphaSigningKey.toRSAPublicKey()).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(properties.issuer()));
        return decoder;
    }

    private static RSAPublicKey readPublicKey(Resource resource) {
        try (InputStream in = resource.getInputStream()) {
            return RsaKeyConverters.x509().convert(in);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read JWT public key from " + resource, e);
        }
    }

    private static RSAPrivateKey readPrivateKey(Resource resource) {
        try (InputStream in = resource.getInputStream()) {
            return PemRsaKeys.readPrivateKey(new String(in.readAllBytes(), StandardCharsets.US_ASCII));
        } catch (IOException | IllegalArgumentException e) {
            throw new IllegalStateException("Cannot read JWT private key from " + resource, e);
        }
    }

    private static KeyPair generateRsaKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
