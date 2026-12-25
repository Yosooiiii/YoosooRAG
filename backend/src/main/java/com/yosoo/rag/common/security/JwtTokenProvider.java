package com.yosoo.rag.common.security;

import com.yosoo.rag.common.config.YosooProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.UUID;

@Component
public class JwtTokenProvider {

    private final YosooProperties properties;

    public JwtTokenProvider(YosooProperties properties) {
        this.properties = properties;
    }

    private SecretKey signingKey() {
        return Keys.hmacShaKeyFor(properties.getJwt().getSecret().getBytes(StandardCharsets.UTF_8));
    }

    public String generateToken(LoginUser user) {
        String tokenId = StringUtils.hasText(user.getTokenId())
                ? user.getTokenId()
                : UUID.randomUUID().toString().replace("-", "");
        user.setTokenId(tokenId);

        Date now = new Date();
        Date expiry = new Date(now.getTime() + properties.getJwt().getExpirationMs());
        return Jwts.builder()
                .id(tokenId)
                .subject(user.getUsername())
                .claim("uid", user.getUserId())
                .claim("nick", user.getNickname())
                .claim("deptId", user.getDeptId())
                .claim("role", user.getRoleCode())
                .issuedAt(now)
                .expiration(expiry)
                .signWith(signingKey())
                .compact();
    }

    public LoginUser parseToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
        return LoginUser.builder()
                .userId(claims.get("uid", Long.class))
                .username(claims.getSubject())
                .nickname(claims.get("nick", String.class))
                .deptId(claims.get("deptId", Long.class))
                .roleCode(claims.get("role", String.class))
                .tokenId(claims.getId())
                .build();
    }

    public LocalDateTime calculateExpiry() {
        return LocalDateTime.now().plus(Duration.ofMillis(properties.getJwt().getExpirationMs()));
    }
}
