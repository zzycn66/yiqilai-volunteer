package com.yiqilai.volunteer.security;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.yiqilai.volunteer.common.ErrorCode;
import com.yiqilai.volunteer.entity.SysUser;
import com.yiqilai.volunteer.mapper.SysUserMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
public class JwtAuthFilter extends OncePerRequestFilter {
    private final JwtService jwtService;
    private final SysUserMapper userMapper;
    private final SecurityErrorWriter errorWriter;

    public JwtAuthFilter(JwtService jwtService, SysUserMapper userMapper, SecurityErrorWriter errorWriter) {
        this.jwtService = jwtService;
        this.userMapper = userMapper;
        this.errorWriter = errorWriter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7).trim();
            try {
                JwtService.JwtClaims claims = jwtService.parse(token);
                SysUser user = userMapper.selectById(claims.userId());
                if (user == null || !"ACTIVE".equals(user.getStatus())) {
                    errorWriter.write(response, ErrorCode.AUTH_REQUIRED, ErrorCode.AUTH_REQUIRED.message());
                    return;
                }
                List<String> roles = userMapper.selectRoleCodes(user.getId());
                AuthPrincipal principal = new AuthPrincipal(user.getId(), user.getUsername(), user.getDisplayName(), roles);
                var authorities = roles.stream().map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList();
                var auth = new UsernamePasswordAuthenticationToken(principal, null, authorities);
                SecurityContextHolder.getContext().setAuthentication(auth);
                MDC.put("userId", String.valueOf(user.getId()));
            } catch (JwtService.JwtException e) {
                SecurityContextHolder.clearContext();
                if (e.expired()) {
                    errorWriter.write(response, ErrorCode.AUTH_TOKEN_EXPIRED, ErrorCode.AUTH_TOKEN_EXPIRED.message());
                } else {
                    errorWriter.write(response, ErrorCode.AUTH_REQUIRED, "登录状态无效，请重新登录");
                }
                return;
            }
        }
        try {
            chain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
