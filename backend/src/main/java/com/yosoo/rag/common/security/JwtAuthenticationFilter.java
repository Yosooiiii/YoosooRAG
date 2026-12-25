package com.yosoo.rag.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider jwtTokenProvider;
    private final ObjectProvider<SessionAuthorityProvider> sessionAuthorityProvider;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (StringUtils.hasText(header) && header.startsWith("Bearer ")) {
            String token = header.substring(7);
            try {
                LoginUser loginUser = jwtTokenProvider.parseToken(token);
                SessionAuthorityProvider provider = sessionAuthorityProvider.getIfAvailable();

                if (provider != null && loginUser.getTokenId() != null
                        && provider.isTokenRevoked(loginUser.getTokenId())) {
                    SecurityContextHolder.clearContext();
                    filterChain.doFilter(request, response);
                    return;
                }

                Set<String> perms = provider != null ? provider.loadPermissions(loginUser.getRoleCode()) : Set.of();
                if (perms == null) {
                    perms = Set.of();
                }
                loginUser.setPermissions(perms);

                List<SimpleGrantedAuthority> authorities = new ArrayList<>(perms.size() + 1);
                if (StringUtils.hasText(loginUser.getRoleCode())) {
                    authorities.add(new SimpleGrantedAuthority("ROLE_" + loginUser.getRoleCode()));
                }
                for (String perm : perms) {
                    if (StringUtils.hasText(perm)) {
                        authorities.add(new SimpleGrantedAuthority(perm));
                    }
                }

                var auth = new UsernamePasswordAuthenticationToken(loginUser, null, authorities);
                SecurityContextHolder.getContext().setAuthentication(auth);

                if (provider != null && loginUser.getTokenId() != null) {
                    try {
                        provider.touchSession(loginUser.getTokenId());
                    } catch (Exception ex) {
                        log.debug("更新会话活跃时间失败: {}", ex.getMessage());
                    }
                }
            } catch (Exception ex) {
                log.debug("JWT 解析失败: {}", ex.getMessage());
                SecurityContextHolder.clearContext();
            }
        }
        filterChain.doFilter(request, response);
    }
}
