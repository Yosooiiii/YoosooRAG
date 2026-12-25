package com.yosoo.rag.common.security;

import com.yosoo.rag.common.config.YosooProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * 无状态 JWT 令牌签发与解析工具
 */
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
        Date now = new Date();
        Date expiry = new Date(now.getTime() + properties.getJwt().getExpirationMs());
        return Jwts.builder()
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
                .build();
    }
}
