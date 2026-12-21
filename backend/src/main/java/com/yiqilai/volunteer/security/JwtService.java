package com.yiqilai.volunteer.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.yiqilai.volunteer.common.JsonUtil;
import com.yiqilai.volunteer.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class JwtService {
    private static final Logger log = LoggerFactory.getLogger(JwtService.class);
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64D = Base64.getUrlDecoder();

    private final PrivateKey privateKey;
    private final PublicKey publicKey;
    private final AppProperties props;
    private final Clock clock;

    public static class JwtException extends RuntimeException {
        private final boolean expired;
        public JwtException(String message, boolean expired) { super(message); this.expired = expired; }
        public boolean expired() { return expired; }
    }

    public record JwtClaims(long userId, List<String> roles, String jti, Instant expiresAt) {}

    public JwtService(AppProperties props, Clock clock) {
        this.props = props;
        this.clock = clock;
        String priv = props.getSecurity().getJwtPrivateKey();
        String pub = props.getSecurity().getJwtPublicKey();
        try {
            if (priv != null && !priv.isBlank() && pub != null && !pub.isBlank()) {
                KeyFactory kf = KeyFactory.getInstance("RSA");
                this.privateKey = kf.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(priv.trim())));
                this.publicKey = kf.generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(pub.trim())));
            } else {
                KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
                gen.initialize(2048);
                KeyPair pair = gen.generateKeyPair();
                this.privateKey = pair.getPrivate();
                this.publicKey = pair.getPublic();
                log.warn("JWT key pair not configured; generated an ephemeral RSA key pair for this process");
            }
        } catch (Exception e) {
            throw new IllegalStateException("Failed to initialize JWT keys", e);
        }
    }

    public long accessTokenTtlSeconds() {
        return props.getSecurity().getAccessTokenTtl().toSeconds();
    }

    public String issue(AuthPrincipal principal) {
        Instant now = clock.instant();
        long iat = now.getEpochSecond();
        long exp = iat + accessTokenTtlSeconds();
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("alg", "RS256");
        header.put("typ", "JWT");
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", props.getSecurity().getIssuer());
        claims.put("aud", "yiqilai-web");
        claims.put("sub", String.valueOf(principal.userId()));
        claims.put("roles", principal.roles());
        claims.put("jti", UUID.randomUUID().toString());
        claims.put("iat", iat);
        claims.put("exp", exp);
        try {
            String signingInput = B64.encodeToString(JsonUtil.toJson(header).getBytes(StandardCharsets.UTF_8))
                    + "." + B64.encodeToString(JsonUtil.toJson(claims).getBytes(StandardCharsets.UTF_8));
            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(privateKey);
            signer.update(signingInput.getBytes(StandardCharsets.UTF_8));
            return signingInput + "." + B64.encodeToString(signer.sign());
        } catch (Exception e) {
            throw new IllegalStateException("Failed to issue access token", e);
        }
    }

    public JwtClaims parse(String token) {
        if (token == null) throw new JwtException("missing token", false);
        String[] parts = token.split("\\.");
        if (parts.length != 3) throw new JwtException("malformed token", false);
        try {
            JsonNode header = JsonUtil.mapper().readTree(B64D.decode(parts[0]));
            if (!"RS256".equals(header.path("alg").asText())) throw new JwtException("unsupported alg", false);
            Signature verifier = Signature.getInstance("SHA256withRSA");
            verifier.initVerify(publicKey);
            verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8));
            if (!verifier.verify(B64D.decode(parts[2]))) throw new JwtException("bad signature", false);
            JsonNode claims = JsonUtil.mapper().readTree(B64D.decode(parts[1]));
            if (!props.getSecurity().getIssuer().equals(claims.path("iss").asText())) throw new JwtException("bad issuer", false);
            if (!"yiqilai-web".equals(claims.path("aud").asText())) throw new JwtException("bad audience", false);
            long exp = claims.path("exp").asLong(0);
            if (clock.instant().getEpochSecond() >= exp) throw new JwtException("token expired", true);
            long userId = Long.parseLong(claims.path("sub").asText());
            List<String> roles = new java.util.ArrayList<>();
            claims.path("roles").forEach(n -> roles.add(n.asText()));
            return new JwtClaims(userId, roles, claims.path("jti").asText(), Instant.ofEpochSecond(exp));
        } catch (JwtException e) {
            throw e;
        } catch (Exception e) {
            throw new JwtException("invalid token", false);
        }
    }
}
